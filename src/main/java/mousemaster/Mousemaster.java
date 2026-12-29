package mousemaster;

import mousemaster.animation.AnimationPlayer;
import mousemaster.combo.Combo;
import mousemaster.combo.ComboWatcher;
import mousemaster.command.CommandRunner;
import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.configuration.PropertiesReader;
import mousemaster.hint.HintManager;
import mousemaster.hint.HintMeshType;
import mousemaster.indicator.IndicatorManager;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyEventClock;
import mousemaster.keyboard.KeyRedactor;
import mousemaster.keyboard.KeyRegurgitator;
import mousemaster.keyboard.KeyRepeat;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.keyboard.KeyboardManager;
import mousemaster.keyboard.KeyboardState;
import mousemaster.macro.MacroPlayer;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeController;
import mousemaster.mode.ModeMap;
import mousemaster.mouse.MouseManager;
import mousemaster.mouse.MouseState;
import mousemaster.platform.Platform;
import mousemaster.qt.QtManager;
import mousemaster.screen.ScreenManager;
import mousemaster.zoom.ZoomManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public class Mousemaster {

    private static final Logger logger = LoggerFactory.getLogger(Mousemaster.class);
    public static final double FRAME_INTERVAL = 0.016;

    private final Path configurationPath;
    private final Platform platform;
    private final KeyEventClock clock;
    private Configuration configuration;
    private MouseManager mouseManager;
    private CommandRunner commandRunner;
    private MacroPlayer macroPlayer;
    private AnimationPlayer animationPlayer;
    private KeyboardManager keyboardManager;
    private IndicatorManager indicatorManager;
    private HintManager hintManager;
    private ZoomManager zoomManager;
    private ModeController modeController;
    private List<String> configurationProperties;
    private KeyboardLayout activeKeyboardLayout;
    private KeyboardLayout forcedActiveKeyboardLayout;
    private final IdleMemoryReleaser idleMemoryReleaser;
    private final boolean preWarmHints;
    private final boolean keyRegurgitationEnabled;
    private boolean logToFileEnabledByConfiguration;
    private boolean consoleHiddenByConfiguration;

    public Mousemaster(Path configurationPath, Platform platform, boolean preWarmHints,
                       boolean keyRegurgitationEnabled)
            throws IOException {
        this.configurationPath = configurationPath;
        this.platform = platform;
        clock = new KeyEventClock(platform.clock());
        idleMemoryReleaser = new IdleMemoryReleaser(clock, platform);
        this.preWarmHints = preWarmHints;
        this.keyRegurgitationEnabled = keyRegurgitationEnabled;
        this.activeKeyboardLayout = platform.activeKeyboardLayout();
        QtManager.initialize();
        loadConfiguration(true);
    }

    public void run() throws IOException, InterruptedException {
        WatchService watchService = FileSystems.getDefault().newWatchService();
        configurationPath.toAbsolutePath()
                         .getParent()
                         .register(watchService, StandardWatchEventKinds.ENTRY_MODIFY);
        long previousIterationBeginTime = System.nanoTime();
        while (true) {
            long iterationBeginTime = System.nanoTime();
            long deltaNanos = iterationBeginTime - previousIterationBeginTime;
            previousIterationBeginTime = iterationBeginTime;
            double delta = deltaNanos / 1e9d;
            animationPlayer.update(iterationBeginTime);
            long timeBeforeOp = iterationBeginTime;
            long pumpEventsNanos = 0;
            updateConfiguration(watchService);
            long timeAfterOp = System.nanoTime();
            long updateConfigurationDuration = (long) ((timeAfterOp - timeBeforeOp) / 1e6);
            platform.pumpEvents();
            timeBeforeOp = System.nanoTime();
            pumpEventsNanos += timeBeforeOp - timeAfterOp;
            updateActiveKeyboardLayout(delta);
            timeAfterOp = System.nanoTime();
            long updateActiveKeyboardLayoutDuration = (long) ((timeAfterOp - timeBeforeOp) / 1e6);
            platform.pumpEvents();
            timeBeforeOp = System.nanoTime();
            pumpEventsNanos += timeBeforeOp - timeAfterOp;
            QtManager.processEvents();
            timeAfterOp = System.nanoTime();
            long qtDuration = (long) ((timeAfterOp - timeBeforeOp) / 1e6);
            timeBeforeOp = timeAfterOp;
            platform.update(delta);
            timeAfterOp = System.nanoTime();
            long platformDuration = (long) ((timeAfterOp - timeBeforeOp) / 1e6);
            platform.pumpEvents();
            timeBeforeOp = System.nanoTime();
            pumpEventsNanos += timeBeforeOp - timeAfterOp;
            hintManager.completePendingUiHintQuery();
            // Macros and timed keys run before what runs at the time of the frame: a move starts
            // and stops at the time of its key.
            macroPlayer.update();
            timeAfterOp = System.nanoTime();
            long macroPlayerDuration = (long) ((timeAfterOp - timeBeforeOp) / 1e6);
            platform.pumpEvents();
            timeBeforeOp = System.nanoTime();
            pumpEventsNanos += timeBeforeOp - timeAfterOp;
            keyboardManager.update(delta);
            timeAfterOp = System.nanoTime();
            long keyboardManagerDuration = (long) ((timeAfterOp - timeBeforeOp) / 1e6);
            platform.pumpEvents();
            timeBeforeOp = System.nanoTime();
            pumpEventsNanos += timeBeforeOp - timeAfterOp;
            keyboardManager.switchModeAfterUnhandledKey();
            modeController.update(delta);
            keyboardManager.runEntryCombos();
            timeAfterOp = System.nanoTime();
            long modeControllerDuration = (long) ((timeAfterOp - timeBeforeOp) / 1e6);
            timeBeforeOp = timeAfterOp;
            mouseManager.update();
            hintManager.update(delta);
            timeAfterOp = System.nanoTime();
            long mouseControllerDuration = (long) ((timeAfterOp - timeBeforeOp) / 1e6);
            platform.pumpEvents();
            timeBeforeOp = System.nanoTime();
            pumpEventsNanos += timeBeforeOp - timeAfterOp;
            modeController.updateBuiltInVirtualKeys();
            indicatorManager.update(delta);
            timeAfterOp = System.nanoTime();
            long indicatorManagerDuration = (long) ((timeAfterOp - timeBeforeOp) / 1e6);
            platform.pumpEvents();
            timeBeforeOp = System.nanoTime();
            pumpEventsNanos += timeBeforeOp - timeAfterOp;
            zoomManager.update(delta);
            timeAfterOp = System.nanoTime();
            long zoomManagerDuration = (long) ((timeAfterOp - timeBeforeOp) / 1e6);
            long iterationEndTime = System.nanoTime();
            long iterationDuration =
                    (long) ((iterationEndTime - iterationBeginTime) / 1e6);
            if (iterationDuration > 20L) {
                logger.debug("Long iteration duration: " + iterationDuration + "ms, " +
                             "updateConfigurationDuration = " + updateConfigurationDuration + "ms, " +
                             "updateActiveKeyboardLayoutDuration = " + updateActiveKeyboardLayoutDuration + "ms, " +
                             "pumpEventsDuration = " + pumpEventsNanos / 1_000_000 + "ms, " +
                             "qtDuration = " + qtDuration + "ms, " +
                             "platformDuration = " + platformDuration + "ms, " +
                             "modeControllerDuration = " + modeControllerDuration + "ms, " +
                             "mouseControllerDuration = " + mouseControllerDuration + "ms, " +
                             "keyboardManagerDuration = " + keyboardManagerDuration + "ms, " +
                             "indicatorManagerDuration = " + indicatorManagerDuration + "ms, " +
                             "zoomManagerDuration = " + zoomManagerDuration + "ms, " +
                             "macroPlayerDuration = " + macroPlayerDuration + "ms");
            }
            idleMemoryReleaser.update(indicatorManager.animating());
            platform.sleep();
        }
    }

    private void updateActiveKeyboardLayout(double delta) {
        if (forcedActiveKeyboardLayout != null)
            return;
        KeyboardLayout newActiveKeyboardLayout = platform.activeKeyboardLayout();
        if (!newActiveKeyboardLayout.equals(activeKeyboardLayout)) {
            activeKeyboardLayout = newActiveKeyboardLayout;
            tryLoadConfiguration(false);
        }
    }

    private void updateConfiguration(WatchService watchService) {
        WatchKey key = watchService.poll();
        if (key == null)
            return;
        for (WatchEvent<?> event : key.pollEvents()) {
            WatchEvent.Kind<?> kind = event.kind();
            Path path = (Path) event.context();
            if (!path.getFileName()
                     .toString()
                     .equals(configurationPath.getFileName().toString()))
                continue;
            if (kind.equals(StandardWatchEventKinds.ENTRY_DELETE))
                logger.info("Configuration file " + configurationPath + " was deleted");
            else {
                logger.info("Configuration file " + configurationPath + " has changed");
                tryLoadConfiguration(true);
            }
        }
        key.reset();
    }

    private void tryLoadConfiguration(boolean reReadFile) {
        Configuration previousConfiguration = configuration;
        List<String> previousConfigurationProperties = configurationProperties;
        try {
            loadConfiguration(reReadFile);
        } catch (Exception e) {
            logger.error("Unable to load configuration file " + configurationPath +
                         ": the previous configuration keeps running", e);
            if (configuration == previousConfiguration)
                return;
            // Past its parse, the new configuration replaced parts of the previous one.
            configurationProperties = previousConfigurationProperties;
            try {
                loadConfiguration(false);
            } catch (Exception previousConfigurationException) {
                logger.error("Unable to load the previous configuration again",
                        previousConfigurationException);
            }
        }
    }

    private void loadConfiguration(boolean readFile) throws IOException {
        boolean reload = configuration != null;
        List<String> properties = configurationProperties;
        if (readFile) {
            try (BufferedReader reader = Files.newBufferedReader(configurationPath,
                    StandardCharsets.UTF_8)) {
                properties = PropertiesReader.readPropertiesFile(reader);
            }
            if (properties.equals(configurationProperties))
                return;
        }
        configuration = ConfigurationParser.parse(properties, activeKeyboardLayout);
        configurationProperties = properties;
        // User can override the layout. When active layout is dvorak, Windows HKL only
        // gives the language identifier, which is 0409. But it is missing the other part
        // of the layout identifier (00010409).
        forcedActiveKeyboardLayout = configuration.forcedActiveKeyboardLayout();
        activeKeyboardLayout = configuration.activeKeyboardLayout();
        if (configuration.logLevel() != null)
            MousemasterApplication.setLogLevel(configuration.logLevel());
        MousemasterApplication.setModeColumnWidth(
                configuration.modeMap().modes().stream()
                             .mapToInt(mode -> mode.name().length())
                             .max().orElse(0));
        // Only what a configuration turned on is turned back off: --log-to-file asked for the
        // file before there was a configuration, and no configuration mentioning nothing undoes it.
        if (configuration.logToFile()) {
            MousemasterApplication.enableLogToFile();
            logToFileEnabledByConfiguration = true;
        }
        else if (logToFileEnabledByConfiguration) {
            MousemasterApplication.disableLogToFile();
            logToFileEnabledByConfiguration = false;
        }
        if (configuration.hideConsole()) {
            platform.console().hide();
            consoleHiddenByConfiguration = true;
        }
        else if (consoleHiddenByConfiguration) {
            platform.console().show();
            consoleHiddenByConfiguration = false;
        }
        logger.info((reload ? "Reloaded" : "Loaded") + " configuration " +
                    (readFile ? "file " + configurationPath + " " : "") +
                    "with active keyboard layout " + activeKeyboardLayout);
        ScreenManager screenManager = new ScreenManager(platform::screens);
        mouseManager = new MouseManager(screenManager, platform.mouse(), clock);
        MouseState mouseState = new MouseState(mouseManager);
        KeyRedactor keyRedactor = new KeyRedactor(configuration.keyRedaction());
        platform.overlay().unwatchDesktop();
        animationPlayer = new AnimationPlayer(configuration.animationConfigurationByName());
        hintManager =
                new HintManager(configuration.positionHistoryConfigurationByName(),
                        configuration.fieldHistoryConfigurationByName(),
                        configuration.registerConfigurationByName(),
                        configuration.patternConfigurationByName(),
                        screenManager, mouseManager, platform.overlay(),
                        platform.uiAutomation(), platform.activeAppFinder(),
                        keyRedactor, platform.vision(), clock);
        commandRunner = new CommandRunner(mouseManager, hintManager, platform);
        Set<Key> unpressedComboPreconditionKeys = new HashSet<>();
        Set<Key> pressedComboPreconditionKeys = new HashSet<>();
        for (Mode mode : configuration.modeMap().modes()) {
            for (Combo combo : mode.comboMap().commandsByCombo().keySet()) {
                unpressedComboPreconditionKeys.addAll(combo.precondition()
                                                           .keyPrecondition()
                                                           .unpressedKeySet()
                                                           .stream()
                                                           .toList());
                pressedComboPreconditionKeys.addAll(combo.precondition()
                                                         .keyPrecondition()
                                                         .pressedKeyPrecondition()
                                                         .allKeys());
            }
        }
        ComboWatcher comboWatcher =
                new ComboWatcher(commandRunner, hintManager, platform.activeAppFinder(),
                        platform.keyboard(), platform.mouse(), screenManager, clock,
                        unpressedComboPreconditionKeys,
                        pressedComboPreconditionKeys, keyRedactor,
                        configuration.modeMap(), configuration.initiallySetVariables(),
                        configuration.virtualKeys(), configuration.initiallyPressedVirtualKeys(),
                        configuration.activeKeyboardLayout());
        KeyRegurgitator keyRegurgitator =
                new KeyRegurgitator(platform.keyboard(), keyRedactor, keyRegurgitationEnabled);
        keyboardManager = new KeyboardManager(comboWatcher, hintManager, keyRegurgitator,
                new KeyRepeat(comboWatcher, commandRunner, hintManager, platform.keyboard(),
                        clock),
                idleMemoryReleaser, clock);
        macroPlayer = new MacroPlayer(clock, comboWatcher, hintManager, keyboardManager,
                platform.keyboard(), keyRedactor, configuration.activeKeyboardLayout());
        keyboardManager.setMacroPlayer(macroPlayer);
        keyboardManager.setMacroOutputParser(configuration.macroOutputParser());
        hintManager.setMacroOutputParser(configuration.macroOutputParser());
        KeyboardState keyboardState = new KeyboardState(keyboardManager);
        indicatorManager = new IndicatorManager(platform.overlay(), animationPlayer, hintManager,
                comboWatcher::lastActiveApp, comboWatcher::multiplier,
                keyboardManager::perKeyRecordingKey, keyboardManager::registerPlayKey,
                keyboardManager::registerPlayPercent);
        zoomManager = new ZoomManager(screenManager, hintManager, platform.overlay());
        // ComboWatcher is the sole broadcaster to ModeListeners: it broadcasts
        // on mode switch (delegated from ModeController) and on mode mutation.
        // ZoomManager must be notified after HintManager because it calls
        // lastSelectedHotspot() which is updated by HintManager#modeChanged. IndicatorManager
        // draws with the state of both.
        comboWatcher.setModeListeners(
                List.of(platform, mouseManager, hintManager, zoomManager,
                        indicatorManager));
        comboWatcher.setComboListeners(List.of(indicatorManager));
        if (modeController != null)
            modeController.showCursor();
        modeController =
                new ModeController(configuration.modeMap(), mouseManager, mouseState,
                        keyboardState,
                        hintManager,
                        comboWatcher, animationPlayer);
        commandRunner.setModeController(modeController);
        keyboardManager.setModeController(modeController);
        commandRunner.setMacroPlayer(macroPlayer);
        commandRunner.setKeyboardManager(keyboardManager);
        keyboardManager.setCommandRunner(commandRunner);
        commandRunner.setAnimationPlayer(animationPlayer);
        hintManager.setModeController(modeController);
        hintManager.setIndicatorManager(indicatorManager);
        modeController.switchMode(Mode.IDLE_MODE_NAME);
        platform.reset(mouseManager, keyboardManager, macroPlayer,
                keyRedactor, configuration.logLastKeyEventsOnExit(),
                configuration.modeMap(),
                zoomManager,
                indicatorManager,
                hintManager,
                List.of(mouseManager, hintManager, screenManager, zoomManager, idleMemoryReleaser),
                activeKeyboardLayout);
        if (preWarmHints)
            hintManager.preWarmHintMeshes(configuration.modeMap());
        // Last, so the detector does not compete with the mesh pre-warm for cores.
        Integer density = uiVisionDensity(configuration.modeMap());
        if (density != null)
            platform.vision().preWarm(screenManager.activeScreen(), density);
    }

    private static Integer uiVisionDensity(ModeMap modeMap) {
        return modeMap.modes()
                      .stream()
                      .filter(mode -> mode.hintMesh().enabled())
                      .map(mode -> mode.hintMesh().type())
                      .filter(type -> type.type() == HintMeshType.HintMeshTypeType.UI_VISION)
                      .map(HintMeshType::density)
                      .findFirst()
                      .orElse(null);
    }

}
