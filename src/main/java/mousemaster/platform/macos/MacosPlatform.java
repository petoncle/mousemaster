package mousemaster.platform.macos;

import mousemaster.ClipboardWatcher;
import mousemaster.Clock;
import mousemaster.Key;
import mousemaster.KeyEvent;
import mousemaster.KeyRedactor;
import mousemaster.KeyEvent.PressKeyEvent;
import mousemaster.KeyEvent.ReleaseKeyEvent;
import mousemaster.Screen;
import mousemaster.KeyboardLayout;
import mousemaster.HintMeshConfiguration;
import mousemaster.KeyboardManager;
import mousemaster.MacroPlayer;
import mousemaster.Mode;
import mousemaster.ModeMap;
import mousemaster.MouseManager;
import mousemaster.MousePositionListener;
import mousemaster.MousemasterApplication;
import mousemaster.Platform;
import mousemaster.QtManager;
import mousemaster.HintManager;
import mousemaster.IndicatorManager;
import mousemaster.ZoomManager;
import mousemaster.platform.ActiveAppFinder;
import mousemaster.platform.Console;
import mousemaster.platform.KeyboardController;
import mousemaster.platform.MouseController;
import mousemaster.platform.OnnxTextRecognizer;
import mousemaster.platform.Overlay;
import mousemaster.platform.UiAutomation;
import com.sun.jna.Native;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;
import mousemaster.Vision;
import io.qt.core.QPoint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sun.misc.Signal;
import sun.misc.SignalHandler;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class MacosPlatform implements Platform {

    private static final Logger logger = LoggerFactory.getLogger(MacosPlatform.class);

    private static final ObjectiveC objectiveC = ObjectiveC.INSTANCE;
    private static final int ownProcessId = (int) ProcessHandle.current().pid();

    private final MacosKeyboardController keyboard = new MacosKeyboardController();
    private final MacosMouseController mouse = new MacosMouseController();
    private final MacosOverlay overlay = new MacosOverlay(mouse);
    private final Vision vision = new Vision(overlay,
            () -> new OnnxTextRecognizer(MousemasterApplication::resourceStream));
    private final MacosUiAutomation uiAutomation = new MacosUiAutomation();
    private final MacosActiveAppFinder activeAppFinder = new MacosActiveAppFinder();
    private final MacosConsole console = new MacosConsole();
    private static final Instant clockBase = Instant.now();
    private static final long clockBaseNanos = System.nanoTime();
    /** Monotonic: a wall clock correction must not change how long a key looks held. */
    private final Clock clock =
            () -> clockBase.plusNanos(System.nanoTime() - clockBaseNanos);

    private final boolean ignoreInjectedEvents;
    private final String grabbedDeviceProduct;
    private final String simulationKeyEvents;
    /** wait_key blocks on its own thread, so events are handed to the loop thread. */
    private final LinkedBlockingDeque<KeyEvent> keyEventQueue = new LinkedBlockingDeque<>();
    private final ArrayDeque<KeyEvent> injectedKeyEventQueue = new ArrayDeque<>();
    private final Set<Key> injectedPressedModifierKeys = new HashSet<>();
    /** An event no key maps to, a media key for instance, which is passed on as it is. */
    private final LinkedBlockingDeque<Driverkit.DKEvent> unmappedEventQueue =
            new LinkedBlockingDeque<>();
    private final boolean appleIsoKeyboard = detectAppleIsoKeyboard();
    private MouseManager mouseManager;
    private KeyboardManager keyboardManager;
    private MacroPlayer macroPlayer;
    private KeyRedactor keyRedactor;
    private boolean logLastKeyEventsOnExit;
    private List<MousePositionListener> mousePositionListeners;
    private ModeMap modeMap;
    private ZoomManager zoomManager;
    private IndicatorManager indicatorManager;
    private HintManager hintManager;
    private QPoint lastMousePosition;
    private ClipboardWatcher clipboardWatcher;
    private boolean wasPressingPhysicalButton;
    private Pointer autoreleasePool = objectiveC.objc_autoreleasePoolPush();
    private boolean grabPaused;
    private double grabPausedCheckTimer;
    private volatile boolean regrabbed;
    private Thread hidThread;
    private Pointer injectedKeyHook;
    private CoreGraphics.EventTapCallback injectedKeyHookCallback;
    private double injectedKeyHookCheckTimer;
    private Thread simulationThread;
    private volatile boolean grabbed;
    /** Read by the hid thread, which regrabs a released library if it misses the write. */
    private volatile boolean shutdown;
    private volatile boolean killProcessRequested;
    private boolean restartProcessRequested;
    private FileChannel singleInstanceChannel;

    /** A null grabbedDeviceProduct grabs every keyboard but Karabiner's own devices. */
    public MacosPlatform(boolean multipleInstancesAllowed, boolean ignoreInjectedEvents,
                         String grabbedDeviceProduct, String simulationKeyEvents) {
        this.ignoreInjectedEvents = ignoreInjectedEvents;
        this.grabbedDeviceProduct = grabbedDeviceProduct;
        this.simulationKeyEvents = simulationKeyEvents;
        // Before grabbing: a second instance would take the device and fail on that instead.
        if (!multipleInstancesAllowed && !acquireSingleInstanceLock())
            throw new IllegalStateException("Another instance is already running");
        // Without root the driver client retries forever, printing only connect_failed.
        if (!"root".equals(System.getProperty("user.name")))
            throw new IllegalStateException("mousemaster must run as root on macOS");
        if (!Driverkit.INSTANCE.driver_activated())
            throw new IllegalStateException(
                    "The Karabiner VirtualHIDDevice driver is not activated");
        if (!Driverkit.INSTANCE.register_device(grabbedDeviceProduct)) {
            Driverkit.INSTANCE.list_keyboards();
            throw new IllegalStateException("No keyboard to grab" +
                                            (grabbedDeviceProduct == null ? "" :
                                                    " matches '" + grabbedDeviceProduct + "'"));
        }
        int grab = Driverkit.INSTANCE.grab();
        if (grab != 0)
            throw new IllegalStateException("Unable to grab the keyboard, grab returned " +
                                            grab + ". mousemaster must run as root and " +
                                            "have the Input Monitoring permission");
        grabbed = true;
        // The grabbed keyboard reaches the os only through the sink, which takes about a
        // second to come up: keys pressed before that are eaten and never sent on.
        for (int attempt = 0; attempt < 50 && !Driverkit.INSTANCE.is_sink_ready(); attempt++)
            sleepMillis(100);
        Runtime.getRuntime().addShutdownHook(new Thread(this::shutdown));
        handleTerminationSignals();
        handleApplicationTermination();
    }

    /** The JVM exit sequence disposes Qt from the signal thread, under the main thread. */
    private void handleTerminationSignals() {
        SignalHandler handler = signal -> {
            killProcessRequested = true;
            // The process normally dies during this wait, so the warning below means it did not.
            for (int attempt = 0; attempt < 400; attempt++)
                sleepMillis(5);
            logger.warn("Main thread is not responding, killing the process from " + signal);
            killProcess(0);
        };
        Signal.handle(new Signal("INT"), handler);
        Signal.handle(new Signal("TERM"), handler);
    }

    /** AppKit ends a quit with exit, which destroys Qt under its running threads. */
    private void handleApplicationTermination() {
        ObjectiveC.NotificationHandler handler = (block, notification) -> {
            logger.info("macOS requested a quit");
            killProcess(0);
        };
        objectiveC.objc_msgSend(
                objectiveC.objc_msgSend(objectiveC.objc_getClass("NSNotificationCenter"),
                        objectiveC.sel_registerName("defaultCenter")),
                objectiveC.sel_registerName("addObserverForName:object:queue:usingBlock:"),
                NativeLibrary.getInstance("AppKit")
                             .getGlobalVariableAddress("NSApplicationWillTerminateNotification")
                             .getPointer(0),
                null, null, ObjectiveC.block(handler));
    }

    @Override
    public void update(double delta) {
        if (restartProcessRequested)
            restartProcess();
        if (killProcessRequested)
            killProcess(0);
        updateGrabPaused(delta);
        updateInjectedKeyHook(delta);
        updateCapslock();
        for (Driverkit.DKEvent unmapped; (unmapped = unmappedEventQueue.poll()) != null;)
            Driverkit.INSTANCE.send_key(unmapped);
        for (KeyEvent keyEvent; (keyEvent = keyEventQueue.poll()) != null;)
            keyEvent(keyEvent, false);
        for (KeyEvent keyEvent; (keyEvent = injectedKeyEventQueue.poll()) != null;)
            keyEvent(keyEvent, true);
        keyboard.update(delta);
        overlay.update(delta);
    }

    private void updateGrabPaused(double delta) {
        if (regrabbed) {
            regrabbed = false;
            grabPaused = false;
            injectedPressedModifierKeys.clear();
            keyboardManager.reset();
        }
        grabPausedCheckTimer -= delta;
        if (grabPausedCheckTimer > 0)
            return;
        grabPausedCheckTimer = 0.2d;
        if (grabPaused || !MacosSession.grabPaused())
            return;
        grabPaused = true;
        // Released rather than passed through, so a mousemaster that hangs or is killed while
        // the screen is locked cannot leave the keyboard dead. The hid thread takes it back.
        logger.info(
                "Releasing the keyboard: the screen is locked or another user has the console");
        Driverkit.INSTANCE.release_input_only();
        keyboardManager.reset();
    }

    /** The Accessibility permission can come after the start. */
    private void updateInjectedKeyHook(double delta) {
        if (ignoreInjectedEvents || injectedKeyHook != null)
            return;
        injectedKeyHookCheckTimer -= delta;
        if (injectedKeyHookCheckTimer > 0)
            return;
        injectedKeyHookCheckTimer = 0.2d;
        if (!ApplicationServices.INSTANCE.AXIsProcessTrusted())
            return;
        installInjectedKeyHook();
        if (injectedKeyHook != null)
            logger.info("Reading the keys that other apps send");
    }

    /** The press that toggles Caps Lock still reads the old state: the key reaches macOS after. */
    private void updateCapslock() {
        keyboardManager.setCapslockOn(keyboard.capslockOn());
    }

    private void keyEvent(KeyEvent keyEvent, boolean injected) {
        // Whatever was already queued when the keyboard was released still has to reach the os.
        if (!grabPaused) {
            updateCapslock();
            if (keyboardManager.keyEvent(keyEvent))
                return;
        }
        // First the keys that the macros of this event queued: the Ctrl of Ctrl+Tab before the Tab.
        keyboard.sendQueuedMoves();
        keyboard.send(keyEvent.key(), keyEvent.isPress());
        // Released at once: macOS repeats a key that the sink holds, and the app that
        // posted this key already sends its own repeats.
        if (injected && keyEvent.isPress() &&
            !MacosHidUsage.flagMaskByModifierKey.containsKey(keyEvent.key()))
            keyboard.send(keyEvent.key(), false);
    }

    @Override
    public void pumpEvents() {
    }

    @Override
    public void sleep() throws InterruptedException {
        QPoint mousePosition = mouse.findMousePosition();
        if (!mousePosition.equals(lastMousePosition)) {
            lastMousePosition = mousePosition;
            for (MousePositionListener listener : mousePositionListeners)
                listener.mouseMoved(mousePosition.x(), mousePosition.y());
        }
        // Every iteration, not only on a move: the cursor also changes shape where the mouse
        // stands, and an arrow becoming an I-beam moves the center the indicator sits on.
        overlay.repositionIndicator(mousePosition);
        // So that a shift click works while shift is being eaten. The Windows mouse hook
        // does this on the button event; here the button state is polled with the position.
        boolean pressingPhysicalButton = mouse.pressingPhysicalButton();
        if (pressingPhysicalButton && !wasPressingPhysicalButton &&
            keyboardManager.pressingKeys()) {
            logger.info(
                    "Regurgitating pressed keys because physical mouse buttons are being used");
            keyboardManager.regurgitatePressedKeys();
        }
        wasPressingPhysicalButton = pressingPhysicalButton;
        clipboardWatcher.update(pasteboardChangeCount(), clock.now(), this::clipboardText);
        // Qt draws what the iteration changed now, instead of after the wait.
        QtManager.processEvents();
        long sleepMillis =
                overlay.hintTransitionAnimating() || zoomManager.animating() ||
                indicatorManager.animating() || hintManager.waitingForUiElements() ||
                hintManager.hotspotsMoving() || overlay.hintMeshBuildPending() ||
                macroPlayer.playingParallel() ? 1 : 10;
        KeyEvent keyEvent = keyEventQueue.poll(sleepMillis, TimeUnit.MILLISECONDS);
        if (keyEvent != null)
            keyEventQueue.addFirst(keyEvent);
        objectiveC.objc_autoreleasePoolPop(autoreleasePool);
        autoreleasePool = objectiveC.objc_autoreleasePoolPush();
    }

    @Override
    public void reset(MouseManager mouseManager, KeyboardManager keyboardManager,
                      MacroPlayer macroPlayer, KeyRedactor keyRedactor,
                      boolean logLastKeyEventsOnExit,
                      ModeMap newModeMap, ZoomManager zoomManager,
               IndicatorManager indicatorManager,
                      HintManager hintManager,
                      List<MousePositionListener> mousePositionListeners,
                      KeyboardLayout activeKeyboardLayout) {
        // The first call after Qt exists and before any overlay window is shown.
        MacosWindow.makeAccessoryApplication();
        this.mouseManager = mouseManager;
        this.keyboardManager = keyboardManager;
        clipboardWatcher = new ClipboardWatcher(keyboardManager::clipboardTextNeeded,
                keyboardManager::clipboardChanged);
        this.macroPlayer = macroPlayer;
        this.keyRedactor = keyRedactor;
        this.logLastKeyEventsOnExit = logLastKeyEventsOnExit;
        this.zoomManager = zoomManager;
        this.indicatorManager = indicatorManager;
        this.hintManager = hintManager;
        this.mousePositionListeners = mousePositionListeners;
        if (keyboard.activeKeyboardLayout != null &&
            !keyboard.activeKeyboardLayout.equals(activeKeyboardLayout)) {
            keyboardManager.reset();
            keyboard.reset();
        }
        keyboard.activeKeyboardLayout = activeKeyboardLayout;
        keyboard.keyRedactor = keyRedactor;
        Set<HintMeshConfiguration> oldHintMeshConfigurations = modeMap == null ? Set.of() :
                modeMap.modes().stream().map(Mode::hintMesh).collect(Collectors.toSet());
        Set<HintMeshConfiguration> newHintMeshConfigurations =
                newModeMap.modes().stream().map(Mode::hintMesh).collect(Collectors.toSet());
        if (!newHintMeshConfigurations.equals(oldHintMeshConfigurations)) {
            if (modeMap != null) {
                logger.debug(
                        "Flushing overlay cache because the hint mesh configurations have changed");
                overlay.flushCache();
            }
            overlay.preWarmFontsAndWindows(newHintMeshConfigurations);
        }
        this.modeMap = newModeMap;
        QPoint mousePosition = mouse.findMousePosition();
        mousePositionListeners.forEach(
                listener -> listener.mouseMoved(mousePosition.x(), mousePosition.y()));
        overlay.setMessagePump(QtManager::processEvents);
        if (hidThread == null)
            startHidThread();
        if (injectedKeyHookCallback == null && !ignoreInjectedEvents) {
            installInjectedKeyHook();
            if (injectedKeyHook == null)
                logger.info("Unable to read the keys that other apps send, mousemaster needs " +
                            "the Accessibility permission");
        }
        if (simulationKeyEvents != null && simulationThread == null)
            simulationThread = startSimulationThread(simulationKeyEvents, keyEventQueue::add);
    }

    private static void sleepMillis(long millis) {
        try {
            Thread.sleep(millis);
        }
        catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private void startHidThread() {
        hidThread = new Thread(() -> {
            while (!shutdown) {
                readEvents();
                if (shutdown)
                    break;
                // A paused session released the keyboard on purpose, so wait rather than
                // take it straight back.
                while (!shutdown && MacosSession.grabPaused())
                    sleepMillis(200);
                if (shutdown)
                    break;
                // The devices were released, which happens on a sleep or a hotplug.
                // Regrabbing makes a fresh pipe and listener without touching the sink.
                if (!Driverkit.INSTANCE.regrab_input()) {
                    logger.info("The keyboard was released");
                    grabbed = false;
                    break;
                }
                logger.info("Regrabbed the keyboard");
                regrabbed = true;
            }
        });
        hidThread.setName("macos-hid");
        hidThread.setDaemon(true);
        hidThread.start();
    }

    /** Returns once the input is released. */
    private void readEvents() {
        Driverkit.DKEvent event = new Driverkit.DKEvent();
        while (Driverkit.INSTANCE.wait_key(event) != 0) {
            event.read();
            int usageCode = MacosHidUsage.normalizeAppleIsoUsage(
                    event.page, event.code, appleIsoKeyboard);
            Key key = MacosHidUsage.keyFromHidEvent(event.page, usageCode,
                    keyboard.activeKeyboardLayout);
            if (key == null) {
                // Dropping it would be swallowing it: a seized device reaches the os only
                // through the sink.
                Driverkit.DKEvent unmapped = new Driverkit.DKEvent();
                unmapped.value = event.value;
                unmapped.page = event.page;
                unmapped.code = event.code;
                unmappedEventQueue.add(unmapped);
                continue;
            }
            if (!(event.isPress() || event.isRelease()))
                continue;
            Instant time = clock.now();
            keyEventQueue.add(event.isPress() ? new PressKeyEvent(time, key) :
                    new ReleaseKeyEvent(time, key));
        }
    }

    private static boolean detectAppleIsoKeyboard() {
        try {
            Process process = new ProcessBuilder(
                    "/usr/sbin/ioreg", "-r", "-c", "AppleHIDKeyboardEventDriverV2", "-d", "1", "-l")
                    .redirectErrorStream(true)
                    .start();
            try (java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.trim().equals("\"StandardType\" = 1")) {
                        return true;
                    }
                }
            }
            process.waitFor(1, java.util.concurrent.TimeUnit.SECONDS);
        }
        catch (Exception e) {
            logger.debug("Unable to query Apple internal keyboard StandardType", e);
        }
        return false;
    }

    private void installInjectedKeyHook() {
        injectedKeyHookCallback = this::injectedKeyHookCallback;
        injectedKeyHook = CoreGraphics.INSTANCE.CGEventTapCreate(CoreGraphics.sessionEventTap,
                CoreGraphics.headInsertEventTap, CoreGraphics.eventTapOptionDefault,
                1L << CoreGraphics.keyDown | 1L << CoreGraphics.keyUp |
                1L << CoreGraphics.flagsChanged, injectedKeyHookCallback, null);
        if (injectedKeyHook == null)
            return;
        CoreFoundation coreFoundation = CoreFoundation.INSTANCE;
        coreFoundation.CFRunLoopAddSource(coreFoundation.CFRunLoopGetMain(),
                coreFoundation.CFMachPortCreateRunLoopSource(null, injectedKeyHook, 0),
                CoreFoundation.runLoopCommonModes);
    }

    /** Called on the loop thread, while Qt processes events. */
    private Pointer injectedKeyHookCallback(Pointer proxy, int type, Pointer event,
                                            Pointer userInfo) {
        if (type == CoreGraphics.eventTapDisabledByTimeout ||
            type == CoreGraphics.eventTapDisabledByUserInput) {
            CoreGraphics.INSTANCE.CGEventTapEnable(injectedKeyHook, true);
            return event;
        }
        long sourceProcessId = CoreGraphics.INSTANCE.CGEventGetIntegerValueField(event,
                CoreGraphics.eventSourceUnixProcessId);
        // The events of a keyboard, the sink included, have process 0.
        if (grabPaused || sourceProcessId == 0 || sourceProcessId == ownProcessId)
            return event;
        int virtualKeyCode = (int) CoreGraphics.INSTANCE.CGEventGetIntegerValueField(event,
                CoreGraphics.keyboardEventKeycode);
        Key key = MacosHidUsage.keyFromVirtualKeyCode(virtualKeyCode,
                keyboard.activeKeyboardLayout);
        // Caps lock sets its flag for the lock state in some apps: its event passes as it is.
        if (key == null || type == CoreGraphics.flagsChanged &&
                           !MacosHidUsage.flagMaskByModifierKey.containsKey(key))
            return event;
        long flags = CoreGraphics.INSTANCE.CGEventGetFlags(event);
        // An app that types text sets the characters of the event, whatever its key:
        // such an event passes as it is.
        if (type != CoreGraphics.flagsChanged &&
            charactersDifferFromKey(event, virtualKeyCode, flags))
            return event;
        boolean press;
        if (type == CoreGraphics.flagsChanged) {
            // A modifier does not repeat: the event after its press is its release, whatever
            // its flags say.
            press = !injectedPressedModifierKeys.contains(key) &&
                    MacosHidUsage.isModifierFlagSet(key, flags);
            if (press)
                injectedPressedModifierKeys.add(key);
            else
                injectedPressedModifierKeys.remove(key);
        }
        else
            press = type == CoreGraphics.keyDown;
        Instant time = clock.now();
        injectedKeyEventQueue.add(press ? new PressKeyEvent(time, key) :
                new ReleaseKeyEvent(time, key));
        return null;
    }

    private static boolean charactersDifferFromKey(Pointer event, int virtualKeyCode,
                                                   long flags) {
        // An app types text without command or control.
        if ((flags & (CoreGraphics.eventFlagMaskCommand |
                      CoreGraphics.eventFlagMaskControl)) != 0)
            return false;
        int modifierKeyState = 0;
        if ((flags & CoreGraphics.eventFlagMaskShift) != 0)
            modifierKeyState |= Carbon.shiftKeyState;
        if ((flags & CoreGraphics.eventFlagMaskAlphaShift) != 0)
            modifierKeyState |= Carbon.alphaLockKeyState;
        if ((flags & CoreGraphics.eventFlagMaskAlternate) != 0)
            modifierKeyState |= Carbon.optionKeyState;
        String typed = MacosKeyboardLayoutFinder.typedCharacters(virtualKeyCode,
                modifierKeyState);
        long[] length = new long[1];
        char[] characters = new char[8];
        CoreGraphics.INSTANCE.CGEventKeyboardGetUnicodeString(event, characters.length,
                length, characters);
        return typed != null && !typed.equals(new String(characters, 0, (int) length[0]));
    }

    /** The same name Windows gives the single instance mutex. */
    private static final String singleInstanceName =
            "e133df8f8434f57e65f4276f6fc761ab356687b3";

    /** A file lock, so that the kernel drops it however the process dies. */
    private boolean acquireSingleInstanceLock() {
        try {
            singleInstanceChannel = FileChannel.open(
                    Path.of(System.getProperty("java.io.tmpdir"), singleInstanceName),
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            return singleInstanceChannel.tryLock() != null;
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void shutdown() {
        if (shutdown)
            return;
        shutdown = true;
        // Null when the configuration failed to load.
        if (macroPlayer != null) {
            macroPlayer.stopMacros();
            mouseManager.releaseAll();
        }
        if (grabbed) {
            Driverkit.INSTANCE.release();
            logger.info("Released the keyboard");
        }
        if (singleInstanceChannel != null) {
            try {
                singleInstanceChannel.close();
            }
            catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        if (logLastKeyEventsOnExit && keyboardManager != null)
            logger.info("Last key events: " +
                        keyRedactor.keyEventAndEatens(keyboardManager.lastKeyEvents()));
    }

    @Override
    public void killProcess(int exitCode) {
        shutdown();
        MousemasterApplication.stopLogging();
        Libc.INSTANCE._exit(exitCode);
    }

    private void restartProcess() {
        shutdown();
        ProcessHandle.Info info = ProcessHandle.current().info();
        String command = info.command().orElseThrow();
        if (Libc.INSTANCE.execv(command, Stream.concat(Stream.of(command),
                Stream.of(info.arguments().orElseThrow())).toArray(String[]::new)) == -1)
            logger.error("Unable to restart the process (error " + Native.getLastError() + ")");
        killProcess(0);
    }

    @Override
    public void requestKillProcess() {
        killProcessRequested = true;
    }

    @Override
    public void requestRestartProcess() {
        restartProcessRequested = true;
    }

    @Override
    public Clock clock() {
        return clock;
    }

    @Override
    public KeyboardLayout activeKeyboardLayout() {
        return MacosKeyboardLayoutFinder.active();
    }

    @Override
    public KeyboardController keyboard() {
        return keyboard;
    }

    @Override
    public MouseController mouse() {
        return mouse;
    }

    @Override
    public Set<Screen> screens() {
        return MacosScreens.screens();
    }

    @Override
    public Overlay overlay() {
        return overlay;
    }

    @Override
    public UiAutomation uiAutomation() {
        return uiAutomation;
    }

    @Override
    public Vision vision() {
        return vision;
    }

    @Override
    public ActiveAppFinder activeAppFinder() {
        return activeAppFinder;
    }

    @Override
    public Console console() {
        return console;
    }

    @Override
    public void setClipboardText(String text) {
        Pointer pasteboard = generalPasteboard();
        objectiveC.objc_msgSend(pasteboard, objectiveC.sel_registerName("clearContents"));
        Pointer string = MacosAccessibility.string(text);
        objectiveC.objc_msgSend(pasteboard, objectiveC.sel_registerName("setString:forType:"),
                string, NativeLibrary.getInstance("AppKit")
                                     .getGlobalVariableAddress("NSPasteboardTypeString")
                                     .getPointer(0));
        CoreFoundation.INSTANCE.CFRelease(string);
        clipboardWatcher.textCopiedByCommand(pasteboardChangeCount(), text);
    }

    private long pasteboardChangeCount() {
        return Pointer.nativeValue(objectiveC.objc_msgSend(generalPasteboard(),
                objectiveC.sel_registerName("changeCount")));
    }

    private Pointer generalPasteboard() {
        return objectiveC.objc_msgSend(objectiveC.objc_getClass("NSPasteboard"),
                objectiveC.sel_registerName("generalPasteboard"));
    }

    @Override
    public void modeChanged(Mode newMode) {
    }

    @Override
    public void modeTimedOut() {
    }

}
