package mousemaster.platform.linux;

import com.sun.jna.Native;
import mousemaster.Clock;
import mousemaster.MonotonicClock;
import mousemaster.MousemasterApplication;
import mousemaster.hint.HintManager;
import mousemaster.hint.HintMeshConfiguration;
import mousemaster.hint.HintMeshType.HintMeshTypeType;
import mousemaster.indicator.IndicatorManager;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyEvent;
import mousemaster.keyboard.KeyEvent.PressKeyEvent;
import mousemaster.keyboard.KeyEvent.ReleaseKeyEvent;
import mousemaster.keyboard.KeyRedactor;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.keyboard.KeyboardManager;
import mousemaster.macro.MacroPlayer;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeMap;
import mousemaster.mouse.MouseManager;
import mousemaster.mouse.MousePositionListener;
import mousemaster.ocr.OnnxTextRecognizerLibrary;
import mousemaster.platform.ActiveAppFinder;
import mousemaster.platform.Console;
import mousemaster.platform.KeyboardController;
import mousemaster.platform.MouseController;
import mousemaster.platform.Overlay;
import mousemaster.platform.Platform;
import mousemaster.platform.UiAutomation;
import mousemaster.platform.linux.LinuxPhysicalInput.KeyCodeEvent;
import mousemaster.qt.QtManager;
import mousemaster.register.ClipboardWatcher;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import mousemaster.vision.Vision;
import mousemaster.zoom.ZoomManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sun.misc.Signal;
import sun.misc.SignalHandler;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.stream.Collectors;
import java.util.stream.Stream;

final class LinuxPlatform implements Platform {

    private static final Logger logger = LoggerFactory.getLogger(LinuxPlatform.class);

    private final Clock clock = new MonotonicClock();
    private final Console console = new Console() {
    };
    private final LinuxSettingsPortal settingsPortal;
    private LinuxLoginSession loginSession;
    private final String simulationKeyEvents;
    private final LinuxVirtualInputDevice virtualDevice;
    private final LinuxPhysicalInput physicalInput;
    private final LinuxDesktop desktop;
    private final LinuxKeyboardController keyboard;
    private final LinuxMouseController mouse;
    private final LinuxOverlay overlay;
    private final ActiveAppFinder activeAppFinder;
    private final LinuxUiAutomation uiAutomation;
    private final Vision vision;
    private final ConcurrentLinkedQueue<KeyEvent> simulatedKeyEventQueue =
            new ConcurrentLinkedQueue<>();
    private ClipboardWatcher clipboardWatcher;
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
    private Point lastMousePosition;
    private Rectangle lastCursorRectangle;
    private Set<Screen> lastScreens;
    private boolean indicatorEnabled;
    private boolean wasPressingPhysicalButton;
    private double enforceWindowsTopmostTimer;
    private boolean started;
    private boolean grabPaused;
    private volatile boolean shutdown;
    private volatile boolean killProcessRequested;
    private boolean restartProcessRequested;
    private FileChannel singleInstanceChannel;

    LinuxPlatform(boolean multipleInstancesAllowed, String simulationKeyEvents) {
        this.simulationKeyEvents = simulationKeyEvents;
        if (!multipleInstancesAllowed && !acquireSingleInstanceLock())
            throw new IllegalStateException("Another instance is already running");
        settingsPortal = new LinuxSettingsPortal();
        try {
            loginSession = new LinuxLoginSession();
        }
        catch (RuntimeException e) {
            logger.info("The keyboard stays grabbed while the screen is locked: " +
                        e.getMessage());
        }
        X11VirtualDevice x11VirtualDevice =
                WaylandConnection.available() ? null : new X11VirtualDevice();
        virtualDevice = new LinuxVirtualInputDevice();
        // On a computer with no mouse, a Wayland desktop finds no pointer before our device.
        desktop = x11VirtualDevice == null ? createWaylandDesktop(settingsPortal) :
                new X11Desktop(x11VirtualDevice);
        logger.info("Desktop: " + desktop.getClass().getSimpleName() + ", window system: " +
                    desktop.windowSystem().getClass().getSimpleName());
        virtualDevice.setPauseDurationBeforeModifier(desktop.pauseDurationBeforeModifier());
        virtualDevice.setVirtualPointer(desktop.virtualPointer());
        if (desktop.positionCoversOnlyPointerScreen())
            virtualDevice.createRelativeMouse();
        physicalInput = new LinuxPhysicalInput(clock, virtualDevice);
        keyboard = new LinuxKeyboardController(virtualDevice, desktop);
        mouse = new LinuxMouseController(clock, virtualDevice, physicalInput, desktop);
        overlay = new LinuxOverlay(desktop, mouse, settingsPortal, clock);
        activeAppFinder = new LinuxActiveAppFinder(desktop);
        uiAutomation = new LinuxUiAutomation(desktop);
        vision = new Vision(overlay, () -> OnnxTextRecognizerLibrary.textRecognizer(
                Path.of(System.getProperty("java.library.path"), "onnx-text-recognizer.so")));
        Runtime.getRuntime().addShutdownHook(new Thread(this::shutdown));
        handleTerminationSignals();
    }

    private static LinuxDesktop createWaylandDesktop(LinuxSettingsPortal settingsPortal) {
        WaylandConnection connection = new WaylandConnection();
        if (!connection.hasGlobal(WaylandWindowSystem.layerShellInterface))
            return new GnomeDesktop(connection, settingsPortal);
        // A variable of another compositor can stay in the environment after its session.
        if (connection.hasGlobal("hyprland_global_shortcuts_manager_v1"))
            return new HyprlandDesktop(connection);
        if (connection.hasGlobal("zcosmic_toplevel_info_v1"))
            return new CosmicDesktop(connection);
        if ("KDE".equals(System.getenv("XDG_CURRENT_DESKTOP")))
            return new KdeDesktop(connection);
        if (SwayConnection.available())
            return new SwayDesktop(connection);
        if (NiriConnection.available())
            return new NiriDesktop(connection);
        if (WayfireConnection.available())
            return new WayfireDesktop(connection);
        if (UmbrielConnection.available())
            return new UmbrielDesktop(connection);
        return new LayerShellDesktop(connection);
    }

    /** The JVM exit sequence disposes Qt from the signal thread, under the main thread. */
    private void handleTerminationSignals() {
        SignalHandler handler = signal -> {
            killProcessRequested = true;
            try {
                Thread.sleep(Duration.ofSeconds(2));
            }
            catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            logger.warn("Main thread is not responding, killing the process from " + signal);
            killProcess(0);
        };
        Signal.handle(new Signal("INT"), handler);
        Signal.handle(new Signal("TERM"), handler);
        Signal hangup = new Signal("HUP");
        // nohup starts a program that ignores the end of its terminal.
        if (Signal.handle(hangup, handler) == SignalHandler.SIG_IGN)
            Signal.handle(hangup, SignalHandler.SIG_IGN);
        // Ctrl+Z, or the use of the terminal from the background, would stop the process while it
        // grabs the keyboards. No key could then continue it.
        for (String signalName : List.of("TSTP", "TTIN", "TTOU"))
            Signal.handle(new Signal(signalName), SignalHandler.SIG_IGN);
    }

    @Override
    public void update(double delta) {
        if (restartProcessRequested)
            restartProcess();
        if (killProcessRequested)
            killProcess(0);
        physicalInput.updateLastLoopIterationTime();
        if (physicalInput.mainThreadUnresponsive.getAndSet(false))
            releaseKeysAndButtons();
        overlay.clearCapturedImages();
        desktop.update();
        settingsPortal.update();
        if (loginSession != null) {
            loginSession.update();
            if (loginSession.grabPaused() != grabPaused) {
                grabPaused = loginSession.grabPaused();
                logger.info(grabPaused ?
                        "Releasing the keyboard: the screen is locked or another user has " +
                        "the screen" : "Grabbing the keyboard again");
                physicalInput.setGrabPaused(grabPaused);
                releaseKeysAndButtons();
            }
        }
        keyboardManager.setCapslockOn(virtualDevice.capslockOn());
        for (KeyCodeEvent event; (event = physicalInput.poll(Duration.ZERO)) != null; ) {
            Key key = LinuxKeyCode.keyFromKeyCode(event.keyCode(), keyboard.activeKeyboardLayout);
            boolean eaten = key != null && keyboardManager.keyEvent(
                    event.press() ? new PressKeyEvent(event.time(), key) :
                            new ReleaseKeyEvent(event.time(), key));
            if (!eaten)
                virtualDevice.sendKeyInOrder(event.keyCode(), event.press());
            // A desktop opens its launcher when the Windows key is tapped alone. It does not see
            // the key that we eat.
            else if (event.press() && (virtualDevice.keyPressed(LinuxKeyCode.leftwin) ||
                                       virtualDevice.keyPressed(LinuxKeyCode.rightwin)))
                virtualDevice.tapUnusedKey();
        }
        for (KeyEvent keyEvent; (keyEvent = simulatedKeyEventQueue.poll()) != null; )
            if (!keyboardManager.keyEvent(keyEvent))
                keyboard.sendInOrder(keyEvent.key(), keyEvent.isPress());
        enforceWindowsTopmostTimer -= delta;
        if (enforceWindowsTopmostTimer < 0) {
            enforceWindowsTopmostTimer = 0.2;
            overlay.setTopmost();
        }
        overlay.update(delta);
    }

    private void releaseKeysAndButtons() {
        keyboardManager.reset(false);
        keyboard.reset();
        mouseManager.releaseAll();
        mouseManager.reset();
    }

    @Override
    public void pumpEvents() {
    }

    @Override
    public void sleep() {
        updateMousePosition(mouse.findRestingOrLastMousePosition(indicatorEnabled));
        // So that a shift click works while shift is being eaten.
        boolean pressingPhysicalButton = physicalInput.pressingPhysicalButton();
        if (pressingPhysicalButton && !wasPressingPhysicalButton &&
            keyboardManager.pressingKeys()) {
            logger.info(
                    "Regurgitating pressed keys because physical mouse buttons are being used");
            keyboardManager.regurgitatePressedKeys();
        }
        if (pressingPhysicalButton != wasPressingPhysicalButton)
            hintManager.inputSentToApp();
        wasPressingPhysicalButton = pressingPhysicalButton;
        if (physicalInput.mouseWheeled.getAndSet(false))
            hintManager.mouseWheeled();
        clipboardWatcher.update(desktop.clipboard().changeCount(), clock.now(),
                this::clipboardText);
        // Qt paints what the iteration changed now, instead of after the wait.
        QtManager.processEvents();
        Duration sleepDuration = Duration.ofMillis(
                overlay.hintTransitionAnimating() || zoomManager.animating() ||
                indicatorManager.animating() || hintManager.waitingForUiElements() ||
                hintManager.hotspotsMoving() || overlay.hintMeshBuildPending() ||
                macroPlayer.playingParallel() ? 1 : 10);
        KeyCodeEvent event = physicalInput.poll(sleepDuration);
        if (event != null)
            physicalInput.addFirst(event);
    }

    private void updateMousePosition(Point mousePosition) {
        Rectangle cursorRectangle = desktop.cursorRectangle();
        boolean moved = !mousePosition.equals(lastMousePosition);
        lastMousePosition = mousePosition;
        if (moved)
            notifyMouseMoved();
        Set<Screen> screens = desktop.windowSystem().screens();
        if (moved || !Objects.equals(cursorRectangle, lastCursorRectangle) ||
            !screens.equals(lastScreens))
            overlay.repositionIndicator();
        lastCursorRectangle = cursorRectangle;
        lastScreens = screens;
    }

    private void notifyMouseMoved() {
        for (MousePositionListener listener : mousePositionListeners)
            listener.mouseMoved((int) lastMousePosition.x(), (int) lastMousePosition.y());
    }

    @Override
    public void reset(MouseManager mouseManager, KeyboardManager keyboardManager,
                      MacroPlayer macroPlayer, KeyRedactor keyRedactor,
                      boolean logLastKeyEventsOnExit, ModeMap newModeMap,
                      ZoomManager zoomManager, IndicatorManager indicatorManager,
                      HintManager hintManager,
                      List<MousePositionListener> mousePositionListeners,
                      KeyboardLayout activeKeyboardLayout) {
        this.mouseManager = mouseManager;
        this.keyboardManager = keyboardManager;
        clipboardWatcher = new ClipboardWatcher(keyboardManager::clipboardTextNeeded,
                keyboardManager);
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
        Set<HintMeshConfiguration> newHintMeshConfigurations = hintMeshConfigurations(newModeMap);
        if (modeMap == null ||
            !newHintMeshConfigurations.equals(hintMeshConfigurations(modeMap))) {
            if (modeMap != null) {
                logger.debug(
                        "Flushing overlay cache because the hint mesh configurations have changed");
                overlay.flushCache();
            }
            overlay.preWarmFontsAndWindows(newHintMeshConfigurations);
        }
        if (newHintMeshConfigurations.stream().anyMatch(
                configuration -> configuration.type().type() ==
                                 HintMeshTypeType.UI_ACCESSIBILITY))
            uiAutomation.enable();
        modeMap = newModeMap;
        lastMousePosition = mouse.findMousePosition();
        notifyMouseMoved();
        overlay.setMessagePump(QtManager::processEvents);
        if (started)
            return;
        started = true;
        physicalInput.start();
        if (simulationKeyEvents != null)
            startSimulationThread(simulationKeyEvents, simulatedKeyEventQueue::add);
    }

    private static Set<HintMeshConfiguration> hintMeshConfigurations(ModeMap modeMap) {
        return modeMap.modes().stream().map(Mode::hintMesh).collect(Collectors.toSet());
    }

    /** A file lock, so that the kernel drops it however the process dies. */
    private boolean acquireSingleInstanceLock() {
        String directory = System.getenv("XDG_RUNTIME_DIR");
        if (directory == null)
            throw new IllegalStateException(
                    "XDG_RUNTIME_DIR is not set: the process is not in a login session");
        try {
            singleInstanceChannel = FileChannel.open(Path.of(directory, "mousemaster.lock"),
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
        physicalInput.stop();
        virtualDevice.close();
        try {
            uiAutomation.close();
        }
        catch (RuntimeException e) {
            logger.warn("Unable to undo the change to the accessibility", e);
        }
        try {
            desktop.close();
        }
        catch (RuntimeException e) {
            logger.warn("Unable to undo the changes to the desktop", e);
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
        // The kernel adds " (deleted)" when an update replaced the executable.
        String command = info.command().orElseThrow().replace(" (deleted)", "");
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
    public void compactNativeHeap() {
        Libc.INSTANCE.malloc_trim(0);
    }

    @Override
    public KeyboardLayout activeKeyboardLayout() {
        return desktop.activeKeyboardLayout();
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
        return desktop.windowSystem().screens();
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
    public String clipboardText() {
        return desktop.clipboard().text();
    }

    @Override
    public void setClipboardText(String text) {
        desktop.clipboard().setText(text);
        clipboardWatcher.textCopiedByCommand(desktop.clipboard().changeCount(), text);
    }

    @Override
    public void modeChanged(Mode newMode) {
        indicatorEnabled = newMode.indicator().enabled();
        // The first mode change comes before the first reset, which gives us the listeners.
        if (started)
            updateMousePosition(mouse.findMousePosition());
    }

    @Override
    public void modeTimedOut() {
    }

}
