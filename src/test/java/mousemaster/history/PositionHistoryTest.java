package mousemaster.history;

import mousemaster.animation.AnimationPlayer;
import mousemaster.combo.ComboWatcher;
import mousemaster.command.Command;
import mousemaster.command.CommandRunner;
import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.configuration.PropertiesReader;
import mousemaster.hint.HintManager;
import mousemaster.history.PositionHistory.SavedPosition;
import mousemaster.keyboard.KeyEventClock;
import mousemaster.keyboard.KeyRedaction;
import mousemaster.keyboard.KeyRedactor;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.keyboard.KeyboardState;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeListener;
import mousemaster.mouse.MouseManager;
import mousemaster.mouse.MouseState;
import mousemaster.platform.App;
import mousemaster.platform.MouseController;
import mousemaster.platform.Overlay;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import mousemaster.screen.ScreenManager;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

public class PositionHistoryTest {

    private static Configuration parse(String properties) throws IOException {
        List<String> lines = new ArrayList<>(PropertiesReader.readPropertiesFile(
                new BufferedReader(new StringReader(properties))));
        lines.add("idle-mode.stop.commands=none");
        return ConfigurationParser.parse(lines,
                KeyboardLayout.keyboardLayoutByShortName.get("uk-qwerty"));
    }

    private static final String twoHistories = """
            idle-mode.save.position-history=+f1
            idle-mode.save.browser-position-history=+f2
            idle-mode.cycle-next.browser-position-history=+f3
            idle-mode.to.browser-hint-mode=+m
            browser-hint-mode.hint.selection-keys=a b c d
            """;

    private static final String browserHints =
            "browser-hint-mode.hint.type=browser-position-history\n";

    private static String positionHistoryName(Configuration configuration,
                                              String modeName) {
        return positionHistoryName(configuration.modeMap().get(modeName));
    }

    private static String positionHistoryName(Mode mode) {
        return mode.hintMesh().type().positionHistoryName();
    }

    private static List<Command> commands(Configuration configuration,
                                          String modeName) {
        List<Command> commands = new ArrayList<>();
        configuration.modeMap()
                     .get(modeName)
                     .comboMap()
                     .commandsByCombo()
                     .values()
                     .forEach(commands::addAll);
        return commands;
    }

    @Test
    void hintsComeFromTheNamedPositionHistory() throws IOException {
        assertEquals("browser-position-history",
                positionHistoryName(parse(twoHistories + browserHints), "browser-hint-mode"));
    }

    @Test
    void commandsNameTheirPositionHistory() throws IOException {
        List<Command> commands = commands(parse(twoHistories + browserHints), "idle-mode");
        assertTrue(commands.contains(
                new Command.SavePosition("position-history")), commands.toString());
        assertTrue(commands.contains(
                new Command.SavePosition("browser-position-history")),
                commands.toString());
        assertTrue(commands.contains(
                new Command.CycleNextPosition("browser-position-history")),
                commands.toString());
    }

    @Test
    void theActiveAppCanDriveTheHintPositionHistory() throws IOException {
        Configuration configuration = parse("""
                app-alias.browserapp=firefox.exe chrome.exe
                idle-mode.save.position-history=+f1
                idle-mode.save.browser-position-history=+f2
                idle-mode.hint.selection-keys=a b c d
                idle-mode.hint.type=position-history | _{browserapp} -> browser-position-history
                """);
        App[] activeApp = {new App("notepad.exe")};
        ComboWatcher comboWatcher =
                new ComboWatcher(null, null, () -> activeApp[0], null, null, null,
                        new KeyEventClock(Instant::now),
                        Set.of(), Set.of(), new KeyRedactor(KeyRedaction.NONE),
                        configuration.modeMap(),
                        configuration.initiallySetVariables(), configuration.virtualKeys(),
                        configuration.initiallyPressedVirtualKeys(),
                        configuration.activeKeyboardLayout());
        comboWatcher.setModeListeners(List.of(new ModeListener() {
            @Override
            public void modeChanged(Mode newMode) {
            }

            @Override
            public void modeTimedOut() {
            }
        }));
        comboWatcher.modeChanged(configuration.modeMap().get(Mode.IDLE_MODE_NAME));
        comboWatcher.update(0.01);
        assertEquals("position-history",
                positionHistoryName(comboWatcher.getMutatedMode()));
        activeApp[0] = new App("chrome.exe");
        comboWatcher.update(0.01);
        assertEquals("browser-position-history",
                positionHistoryName(comboWatcher.getMutatedMode()));
    }

    @Test
    void maxSizeAndIsolationArePerPositionHistory() throws IOException {
        Configuration configuration = parse(twoHistories + browserHints + """
                position-history.isolation=none
                browser-position-history.max-count=4
                browser-position-history.isolation=active-app
                """);
        assertEquals(Map.of("position-history",
                        new HistoryConfiguration(16, Isolation.NONE, false, true, false),
                        "browser-position-history",
                        new HistoryConfiguration(4, Isolation.ACTIVE_APP, false, true, false)),
                configuration.positionHistoryConfigurationByName());
    }

    private static HintManager hintManager(Configuration configuration,
                                           App[] activeApp) {
        ScreenManager screenManager = new ScreenManager(
                () -> Set.of(new Screen(new Rectangle(0, 0, 1920, 1080), 96, 1)));
        HintManager hintManager = new HintManager(
                configuration.positionHistoryConfigurationByName(),
                configuration.fieldHistoryConfigurationByName(),
                configuration.registerConfigurationByName(), configuration.patternConfigurationByName(),
                screenManager,
                new MouseManager(screenManager, null, Instant::now),
                (Overlay) Proxy.newProxyInstance(Overlay.class.getClassLoader(),
                        new Class<?>[] {Overlay.class},
                        (proxy, method, args) -> method.getReturnType() == boolean.class ? false : null),
                null, () -> activeApp[0], new KeyRedactor(KeyRedaction.NONE), null, Instant::now);
        hintManager.modeChanged(configuration.modeMap().get(Mode.IDLE_MODE_NAME));
        return hintManager;
    }

    @Test
    void aPositionHistoryReadsAsAPressedKeyWhileItIsEmpty() throws IOException {
        Configuration configuration = parse("""
                idle-mode.save.drag-position-history=+f1
                idle-mode.indicator.size=10 | _{isdragpositionhistoryempty} -> 20
                """);
        App[] activeApp = {new App("notepad.exe")};
        HintManager hintManager = hintManager(configuration, activeApp);
        ComboWatcher comboWatcher =
                new ComboWatcher(new CommandRunner(null, null, null) {
                    @Override
                    public boolean commandRunning() {
                        return false;
                    }

                    @Override
                    public boolean macroRunning() {
                        return false;
                    }
                }, hintManager, () -> activeApp[0], null, null, null,
                        new KeyEventClock(Instant::now),
                        Set.of(), Set.of(), new KeyRedactor(KeyRedaction.NONE),
                        configuration.modeMap(),
                        configuration.initiallySetVariables(), configuration.virtualKeys(),
                        configuration.initiallyPressedVirtualKeys(),
                        configuration.activeKeyboardLayout());
        comboWatcher.setModeListeners(List.of());
        comboWatcher.modeChanged(configuration.modeMap().get(Mode.IDLE_MODE_NAME));
        Runnable tick = () -> {
            comboWatcher.update(0.01);
            comboWatcher.updateBuiltInVirtualKeys(
                    new MouseState(new MouseManager(null, (MouseController) Proxy.newProxyInstance(
                            MouseController.class.getClassLoader(),
                            new Class<?>[] {MouseController.class},
                            (proxy, method, args) -> null), Instant::now)),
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
        };
        tick.run();
        assertEquals(20, size(comboWatcher));
        hintManager.mouseMoved(10, 10);
        hintManager.saveCurrentPosition("drag-position-history", null);
        tick.run();
        assertEquals(10, size(comboWatcher));
        hintManager.unsaveCurrentPosition("drag-position-history", null);
        tick.run();
        assertEquals(20, size(comboWatcher));
    }

    private static double size(ComboWatcher comboWatcher) {
        return comboWatcher.getMutatedMode().indicator().layerByName().get("indicator").size();
    }

    @Test
    void toggleSaveSavesTheTargetThenUnsavesIt() throws IOException {
        Configuration configuration = parse("idle-mode.toggle-save.drag-position-history=+f1\n");
        assertTrue(commands(configuration, "idle-mode").contains(
                new Command.ToggleSavePosition("drag-position-history")));
        App[] activeApp = {new App("notepad.exe")};
        HintManager hintManager = hintManager(configuration, activeApp);
        hintManager.mouseMoved(10, 10);
        hintManager.toggleSaveCurrentPosition("drag-position-history", null);
        assertEquals(List.of(new Point(10, 10)),
                hintManager.positionHistory("drag-position-history", () -> activeApp[0], null)
                           .positions());
        hintManager.toggleSaveCurrentPosition("drag-position-history", null);
        assertEquals(List.of(),
                hintManager.positionHistory("drag-position-history", () -> activeApp[0], null)
                           .positions());
    }

    @Test
    void anActiveAppIsolatedPositionHistoryHasOneListPerApp() throws IOException {
        Configuration configuration = parse(twoHistories + browserHints +
                                            "browser-position-history.isolation=active-app\n");
        App[] activeApp = {new App("chrome.exe")};
        HintManager hintManager = hintManager(configuration, activeApp);
        hintManager.mouseMoved(10, 10);
        hintManager.saveCurrentPosition("browser-position-history", null);
        activeApp[0] = new App("firefox.exe");
        hintManager.mouseMoved(20, 20);
        hintManager.saveCurrentPosition("browser-position-history", null);
        assertEquals(List.of(new Point(20, 20)),
                hintManager.positionHistory("browser-position-history", () -> activeApp[0], null)
                           .positions());
        activeApp[0] = new App("chrome.exe");
        assertEquals(List.of(new Point(10, 10)),
                hintManager.positionHistory("browser-position-history", () -> activeApp[0], null)
                           .positions());
    }

    @Test
    void anActiveAppIsolatedPositionHistorySavesWhileNoActiveAppIsFound() throws IOException {
        Configuration configuration = parse(twoHistories + browserHints +
                                            "browser-position-history.isolation=active-app\n");
        App[] activeApp = {null};
        HintManager hintManager = hintManager(configuration, activeApp);
        hintManager.mouseMoved(10, 10);
        hintManager.saveCurrentPosition("browser-position-history", null);
        assertEquals(List.of(new Point(10, 10)),
                hintManager.positionHistory("browser-position-history", () -> activeApp[0], null)
                           .positions());
    }

    @Test
    void theDefaultPositionHistoryCanBeActiveAppIsolated() throws IOException {
        Configuration configuration = parse(twoHistories + browserHints +
                                            "position-history.isolation=active-app\n");
        App[] activeApp = {new App("chrome.exe")};
        HintManager hintManager = hintManager(configuration, activeApp);
        hintManager.mouseMoved(10, 10);
        hintManager.saveCurrentPosition("position-history", null);
        activeApp[0] = new App("firefox.exe");
        assertEquals(List.of(),
                hintManager.positionHistory("position-history", () -> activeApp[0], null)
                           .positions());
        activeApp[0] = new App("chrome.exe");
        assertEquals(List.of(new Point(10, 10)),
                hintManager.positionHistory("position-history", () -> activeApp[0], null)
                           .positions());
    }

    @Test
    void aPositionHistoryIsSharedByEveryAppByDefault() throws IOException {
        Configuration configuration = parse(twoHistories + browserHints);
        App[] activeApp = {new App("chrome.exe")};
        HintManager hintManager = hintManager(configuration, activeApp);
        hintManager.mouseMoved(10, 10);
        hintManager.saveCurrentPosition("browser-position-history", null);
        activeApp[0] = new App("firefox.exe");
        hintManager.mouseMoved(20, 20);
        hintManager.saveCurrentPosition("browser-position-history", null);
        assertEquals(List.of(new Point(10, 10), new Point(20, 20)),
                hintManager.positionHistory("browser-position-history", () -> activeApp[0], null)
                           .positions());
    }

    @Test
    void anUnknownIsolationIsRejected() {
        IllegalArgumentException exception =
                assertThrows(IllegalArgumentException.class, () -> parse(
                        twoHistories + browserHints +
                        "browser-position-history.isolation=active-window\n"));
        assertTrue(exception.getMessage().contains("expected one of"),
                exception.getMessage());
    }

    @Test
    void anUnknownPositionHistoryPropertyIsRejected() {
        IllegalArgumentException exception =
                assertThrows(IllegalArgumentException.class, () -> parse(
                        twoHistories + browserHints +
                        "browser-position-history.maxsize=4\n"));
        assertTrue(exception.getMessage()
                            .contains("Invalid position history property key"),
                exception.getMessage());
    }

    @Test
    void hintsCannotComeFromAnUndefinedPositionHistory() {
        IllegalArgumentException exception =
                assertThrows(IllegalArgumentException.class, () -> parse(
                        twoHistories +
                        "browser-hint-mode.hint.type=browsre-position-history\n"));
        assertTrue(exception.getMessage().contains("undefined position history"),
                exception.getMessage());
    }

    @Test
    void anUndefinedPositionHistoryHasNoMaxSize() {
        IllegalArgumentException exception =
                assertThrows(IllegalArgumentException.class, () -> parse(
                        twoHistories + browserHints +
                        "browsre-position-history.max-count=4\n"));
        assertTrue(exception.getMessage().contains("undefined position history"),
                exception.getMessage());
    }

    @Test
    void maxPositionHistorySizeIsRemoved() {
        IllegalArgumentException exception =
                assertThrows(IllegalArgumentException.class, () -> parse(
                        twoHistories + browserHints +
                        "max-position-history-size=4\n"));
        assertTrue(exception.getMessage().contains("position-history.max-count"),
                exception.getMessage());
    }

    @Test
    void aReferenceCopiesTheCommandsOfEveryPositionHistory() throws IOException {
        List<Command> commands = commands(parse(twoHistories + browserHints +
                "_other-mode.save=idle-mode.save\n"), "_other-mode");
        assertTrue(commands.containsAll(List.of(new Command.SavePosition("position-history"),
                new Command.SavePosition("browser-position-history"))), commands.toString());
    }

    @Test
    void afterAnUnsaveTheNextPositionIsTheFirstAndThePreviousOneTheLast() {
        SavedPosition first = savedPosition(10, 10);
        SavedPosition second = savedPosition(20, 20);
        SavedPosition third = savedPosition(30, 30);
        PositionHistory positionHistory = new PositionHistory(new HistoryKey(
                "position-history",
                new HistoryIsolationKey.NoneHistoryIsolationKey()),
                new HistoryConfiguration(10, Isolation.NONE, false, true, false));
        positionHistory.save(first);
        positionHistory.save(second);
        positionHistory.save(third);
        positionHistory.unsave(third.point());
        assertEquals(second, positionHistory.cycle(-1, third));
        positionHistory.unsave(second.point());
        assertEquals(first, positionHistory.cycle(1, second));
    }

    @Test
    void aCycleFromTheLastPositionToTheFirstOneWraps() {
        SavedPosition first = savedPosition(10, 10);
        SavedPosition second = savedPosition(20, 20);
        PositionHistory positionHistory = new PositionHistory(new HistoryKey(
                "position-history",
                new HistoryIsolationKey.NoneHistoryIsolationKey()),
                new HistoryConfiguration(10, Isolation.NONE, false, true, false));
        positionHistory.save(first);
        positionHistory.save(second);
        assertEquals(first, positionHistory.cycle(1, second));
        assertTrue(positionHistory.lastCycleWrapped());
        assertEquals(second, positionHistory.cycle(1, first));
        assertFalse(positionHistory.lastCycleWrapped());
    }

    @Test
    void theFormerNamesOfThePositionHistoryCommandsStillWork() throws IOException {
        Configuration configuration = parse("""
                idle-mode.position-history.save-position=+f1
                idle-mode.position-history.unsave-position=+f2
                idle-mode.browser-position-history.clear=+f3
                idle-mode.browser-position-history.cycle-next=+f4
                idle-mode.browser-position-history.cycle-previous=+f5
                _other-mode.position-history=idle-mode.position-history
                """);
        List<Command> commands = List.of(new Command.SavePosition("position-history"),
                new Command.UnsavePosition("position-history"),
                new Command.ClearPositionHistory("browser-position-history"),
                new Command.CycleNextPosition("browser-position-history"),
                new Command.CyclePreviousPosition("browser-position-history"));
        assertTrue(commands(configuration, "idle-mode").containsAll(commands));
        assertTrue(commands(configuration, "_other-mode").containsAll(commands));
    }

    private static PositionHistory positionHistoryWithoutCycleWrap() {
        return new PositionHistory(new HistoryKey("position-history",
                new HistoryIsolationKey.NoneHistoryIsolationKey()),
                new HistoryConfiguration(3, Isolation.NONE, false, false, false));
    }

    @Test
    void withoutCycleWrapACycleBackFromTheEndSavesWhereItStartsAndComesBackToIt() {
        SavedPosition first = savedPosition(10, 10);
        SavedPosition second = savedPosition(20, 20);
        PositionHistory positionHistory = positionHistoryWithoutCycleWrap();
        positionHistory.save(first);
        assertEquals(first, positionHistory.cycle(-1, second));
        assertNull(positionHistory.cycle(-1, first));
        assertEquals(second, positionHistory.cycle(1, first));
        assertNull(positionHistory.cycle(1, second));
        assertEquals(List.of(first.point(), second.point()), positionHistory.positions());
    }

    @Test
    void withoutCycleWrapACycleBackInTheMiddleSavesNothing() {
        SavedPosition first = savedPosition(10, 10);
        SavedPosition second = savedPosition(20, 20);
        PositionHistory positionHistory = positionHistoryWithoutCycleWrap();
        positionHistory.save(first);
        positionHistory.save(second);
        assertEquals(second, positionHistory.cycle(-1, savedPosition(30, 30)));
        assertEquals(first, positionHistory.cycle(-1, savedPosition(40, 40)));
        assertEquals(List.of(first.point(), second.point(), new Point(30, 30)),
                positionHistory.positions());
    }

    @Test
    void withoutCycleWrapASaveOfAPositionMovesItToTheEnd() {
        PositionHistory positionHistory = positionHistoryWithoutCycleWrap();
        positionHistory.save(savedPosition(10, 10));
        positionHistory.save(savedPosition(20, 20));
        positionHistory.save(savedPosition(10.4, 10));
        assertEquals(List.of(new Point(20, 20), new Point(10.4, 10)),
                positionHistory.positions());
    }

    @Test
    void withoutCycleWrapTwoPositionsAPixelApartAreBothKept() {
        PositionHistory positionHistory = positionHistoryWithoutCycleWrap();
        positionHistory.save(savedPosition(10, 10));
        positionHistory.save(savedPosition(11, 10));
        assertEquals(List.of(new Point(10, 10), new Point(11, 10)), positionHistory.positions());
    }

    @Test
    void aCyclePastTheEndMovesNothing() {
        SavedPosition first = savedPosition(10, 10);
        SavedPosition second = savedPosition(20, 20);
        PositionHistory positionHistory = positionHistoryWithoutCycleWrap();
        positionHistory.save(first);
        positionHistory.save(second);
        assertNull(positionHistory.cycle(-3, second));
        assertEquals(first, positionHistory.cycle(-1, second));
    }

    @Test
    void aCommandOfAMacroDefinesItsHistory() throws IOException {
        Configuration configuration = parse("""
                idle-mode.macro.mark=+f1 -> @save.mark-position-history
                mark-position-history.max-count=1
                """);
        assertEquals(Set.of("mark-position-history"),
                configuration.positionHistoryConfigurationByName().keySet());
    }

    private static final String markHistory = """
            idle-mode.save.mark-position-history=+f1
            mark-position-history.isolation=combo-completing-key
            """;

    @Test
    void theOverlayTheIndicatorAndTheIsEmptyKeyCannotUseAHistoryWithAListForEachKey() {
        assertEquals("Invalid definition of hint-mode: its overlay or its indicator has the " +
                     "positions of mark-position-history, which has " +
                     "isolation=combo-completing-key",
                parseError("""
                        idle-mode.to.hint-mode=+f2
                        hint-mode.overlay.type=mark-position-history
                        hint-mode.overlay.selection-keys=a b c
                        """));
        assertEquals("Invalid definition of idle-mode: its overlay or its indicator has the " +
                     "positions of mark-position-history, which has " +
                     "isolation=combo-completing-key",
                parseError("""
                        idle-mode.indicator.enabled=true
                        idle-mode.indicator.position=mark-position-history
                        """));
        assertEquals("Invalid key ismarkpositionhistoryempty: mark-position-history has " +
                     "isolation=combo-completing-key",
                parseError("idle-mode.press.left=_{ismarkpositionhistoryempty} +f2\n"));
    }

    private static String parseError(String properties) {
        return assertThrows(IllegalArgumentException.class,
                () -> parse(markHistory + properties)).getMessage();
    }

    private static SavedPosition savedPosition(double x, double y) {
        return new SavedPosition(new Point(x, y), null, null, null);
    }

}
