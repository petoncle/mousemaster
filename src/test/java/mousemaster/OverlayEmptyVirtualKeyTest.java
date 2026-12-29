package mousemaster;

import mousemaster.animation.AnimationPlayer;
import mousemaster.combo.Combo;
import mousemaster.combo.ComboWatcher;
import mousemaster.command.Command;
import mousemaster.command.CommandRunner;
import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.hint.HintManager;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyEvent;
import mousemaster.keyboard.KeyEventClock;
import mousemaster.keyboard.KeyRedaction;
import mousemaster.keyboard.KeyRedactor;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.keyboard.KeyboardState;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeMap;
import mousemaster.mouse.MouseManager;
import mousemaster.mouse.MouseState;
import mousemaster.platform.ActiveAppFinder;
import mousemaster.platform.App;
import mousemaster.platform.MouseController;
import mousemaster.platform.Overlay;
import mousemaster.platform.UiAutomation;
import mousemaster.platform.UiAutomation.UiElement;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import mousemaster.screen.ScreenManager;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

/** A ui hint query that finds nothing presses isoverlayempty, which a to combo can read. */
class OverlayEmptyVirtualKeyTest {

    private static final String CONFIGURATION = """
            idle-mode.stop.commands=none
            idle-mode.to.ui-hint-mode=+u
            ui-hint-mode.to.all-screens-ui-hint-mode=+g
            ui-hint-mode.hint.selection-keys=a b c d
            ui-hint-mode.hint.type=ui
            ui-hint-mode.to.normal-mode=_{isoverlayempty}
            all-screens-ui-hint-mode.hint.selection-keys=a b c d
            all-screens-ui-hint-mode.hint.type=ui
            all-screens-ui-hint-mode.hint.area=all-screens
            all-screens-ui-hint-mode.to.idle-mode=+esc
            normal-mode.to.idle-mode=+esc
            """;

    private final List<Command> ranCommands = new ArrayList<>();
    private final List<String> overlayCalls = new ArrayList<>();
    private final Deque<Future<List<UiElement>>> queries = new ArrayDeque<>();
    private ModeMap modeMap;
    private ComboWatcher comboWatcher;
    private HintManager hintManager;

    @SafeVarargs
    private void load(Future<List<UiElement>>... uiElementQueries) {
        queries.addAll(List.of(uiElementQueries));
        Configuration configuration =
                ConfigurationParser.parse(CONFIGURATION.lines().toList(),
                        KeyboardLayout.keyboardLayoutFromName("00000409"));
        modeMap = configuration.modeMap();
        ActiveAppFinder noApp = () -> new App("test.exe");
        ScreenManager screenManager = new ScreenManager(
                () -> Set.of(new Screen(new Rectangle(0, 0, 1920, 1080), 96, 1)));
        hintManager = new HintManager(
                configuration.positionHistoryConfigurationByName(),
                configuration.fieldHistoryConfigurationByName(),
                configuration.registerConfigurationByName(), configuration.patternConfigurationByName(),
                screenManager,
                new MouseManager(screenManager, proxy(MouseController.class), Instant::now),
                overlay(), uiAutomation(), noApp,
                new KeyRedactor(KeyRedaction.NONE), null, Instant::now);
        CommandRunner commandRunner = new CommandRunner(null, hintManager, null) {
            @Override
            public boolean commandRunning() {
                return false;
            }

            @Override
            public boolean macroRunning() {
                return false;
            }

            @Override
            public boolean mouseJumping() {
                return false;
            }

            @Override
            public void run(Command command, KeyEvent comboCompletingKeyEvent, int multiplier) {
                ranCommands.add(command);
            }
        };
        Set<Key> unpressedPreconditionKeys = new HashSet<>();
        Set<Key> pressedPreconditionKeys = new HashSet<>();
        for (Mode mode : modeMap.modes()) {
            for (Combo combo : mode.comboMap().commandsByCombo().keySet()) {
                unpressedPreconditionKeys.addAll(
                        combo.precondition().keyPrecondition().unpressedKeySet());
                pressedPreconditionKeys.addAll(combo.precondition()
                                                    .keyPrecondition()
                                                    .pressedKeyPrecondition()
                                                    .allKeys());
            }
        }
        comboWatcher = new ComboWatcher(commandRunner, hintManager, noApp, null, null,
                screenManager,
                new KeyEventClock(Instant::now), unpressedPreconditionKeys, pressedPreconditionKeys,
                new KeyRedactor(KeyRedaction.NONE), modeMap,
                configuration.initiallySetVariables(), configuration.virtualKeys(),
                configuration.initiallyPressedVirtualKeys(),
                configuration.activeKeyboardLayout());
        comboWatcher.setModeListeners(List.of());
        switchMode(Mode.IDLE_MODE_NAME);
        // The first update sees the active app change, which runs the combos without a move.
        comboWatcher.update(0.01);
        switchMode("ui-hint-mode");
    }

    private void switchMode(String modeName) {
        comboWatcher.modeChanged(modeMap.get(modeName));
        hintManager.modeChanged(modeMap.get(modeName));
    }

    private void tick() {
        hintManager.completePendingUiHintQuery();
        comboWatcher.updateBuiltInVirtualKeys(
                new MouseState(new MouseManager(null, proxy(MouseController.class), Instant::now)),
                new KeyboardState(null) {
                    @Override
                    public Set<String> recordingRegisterNames() {
                        return Set.of();
                    }

                    @Override
                    public String playingRegisterName() {
                        return null;
                    }

                    @Override
                    public boolean registerPlayStopped() {
                        return false;
                    }

                    @Override
                    public boolean pressingUnhandledKeyInCurrentMode() {
                        return false;
                    }
                }, new AnimationPlayer(Map.of()));
        comboWatcher.update(0.01);
    }

    private UiAutomation uiAutomation() {
        return new UiAutomation() {
            @Override
            public Future<List<UiElement>> startFindActiveWindowUiElements() {
                return queries.poll();
            }

            @Override
            public Future<List<UiElement>> startFindUiElementsInArea(Rectangle area) {
                return queries.poll();
            }
        };
    }

    private Overlay overlay() {
        return (Overlay) Proxy.newProxyInstance(Overlay.class.getClassLoader(),
                new Class<?>[] {Overlay.class}, (proxy, method, args) -> {
                    overlayCalls.add(method.getName());
                    return method.getReturnType() == boolean.class ? false : null;
                });
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
                (proxy, method, args) -> null);
    }

    private static Future<List<UiElement>> found(UiElement... uiElements) {
        return CompletableFuture.completedFuture(List.of(uiElements));
    }

    @Test
    void anEmptyMeshRunsTheComboThatReadsTheKey() {
        load(found());
        tick();
        assertTrue(hintManager.hintMeshEmpty());
        assertEquals(List.of(new Command.SwitchMode("normal-mode")), ranCommands);
    }

    /** Showing it would flash the background of a mesh the combo is about to leave. */
    @Test
    void anEmptyMeshIsNotShown() {
        load(found());
        tick();
        assertFalse(overlayCalls.contains("setHintMesh"), overlayCalls.toString());
    }

    @Test
    void aMeshWithAHintDoesNot() {
        load(found(new UiElement(new Rectangle(10, 10, 0, 0))));
        tick();
        assertFalse(hintManager.hintMeshEmpty());
        assertEquals(List.of(), ranCommands);
        assertTrue(overlayCalls.contains("setHintMesh"), overlayCalls.toString());
    }

    @Test
    void theMeshLeftOnScreenByAQueryStillRunningIsNotAnEmptyMesh() {
        load(found(), new CompletableFuture<>());
        tick();
        switchMode("all-screens-ui-hint-mode");
        assertFalse(hintManager.hintMeshEmpty());
    }
}
