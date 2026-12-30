package mousemaster;

import mousemaster.animation.AnimationPlayer;
import mousemaster.combo.Combo;
import mousemaster.combo.ComboWatcher;
import mousemaster.command.Command;
import mousemaster.command.CommandRunner;
import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.hint.HintManager;
import mousemaster.hint.HintRectangles;
import mousemaster.indicator.IndicatorConfiguration;
import mousemaster.indicator.IndicatorLayerConfiguration;
import mousemaster.indicator.IndicatorLayerCopyKey;
import mousemaster.indicator.IndicatorManager;
import mousemaster.indicator.IndicatorPosition;
import mousemaster.indicator.IndicatorSnapshot;
import mousemaster.indicator.LayerAnchor;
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
import mousemaster.platform.App;
import mousemaster.platform.MouseController;
import mousemaster.platform.Overlay;
import mousemaster.platform.UiAutomation;
import mousemaster.screen.Area;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import mousemaster.screen.ScreenManager;
import mousemaster.style.Color;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class AnimationTest {

    private Instant now = Instant.parse("2026-01-01T00:00:00Z");
    private ComboWatcher comboWatcher;
    private ModeMap modeMap;
    private AnimationPlayer animationPlayer;
    private HintManager hintManager;
    private IndicatorManager indicatorManager;
    private final List<IndicatorLayerConfiguration> drawn = new ArrayList<>();
    private IndicatorSnapshot drawnSnapshot;
    private IndicatorConfiguration drawnIndicator;
    private Map<IndicatorLayerCopyKey, IndicatorConfiguration> drawnIndicatorByCopyKey;
    private Map<IndicatorLayerCopyKey, IndicatorSnapshot.IndicatorLayerCopy> drawnCopyByKey;
    private final List<Set<String>> anchored = new ArrayList<>();
    private Map<String, LayerAnchor> drawnLayerAnchorByLayerName = Map.of();
    private int anchorCount;

    @SuppressWarnings("unchecked")
    private void load(String... lines) {
        List<String> allLines = new ArrayList<>(List.of(lines));
        allLines.add("idle-mode.stop.commands=none");
        Configuration configuration = ConfigurationParser.parse(allLines,
                KeyboardLayout.keyboardLayoutFromName("00000409"));
        modeMap = configuration.modeMap();
        Set<Key> pressedPreconditionKeys = new HashSet<>();
        for (Mode mode : modeMap.modes())
            for (Combo combo : mode.comboMap().commandsByCombo().keySet())
                pressedPreconditionKeys.addAll(combo.precondition()
                                                    .keyPrecondition()
                                                    .pressedKeyPrecondition()
                                                    .allKeys());
        Screen screen = new Screen(new Rectangle(0, 0, 1920, 1080), 96, 1);
        Overlay overlay = (Overlay) Proxy.newProxyInstance(
                Overlay.class.getClassLoader(), new Class<?>[] {Overlay.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("setIndicator")) {
                        IndicatorSnapshot snapshot = (IndicatorSnapshot) args[0];
                        drawnSnapshot = snapshot;
                        Set<String> layerNames =
                                new HashSet<>(snapshot.layerAnchorByLayerName().keySet());
                        layerNames.removeIf(layerName ->
                                snapshot.layerAnchorByLayerName().get(layerName).equals(
                                        drawnLayerAnchorByLayerName.get(layerName)));
                        anchored.add(layerNames);
                        drawnLayerAnchorByLayerName = snapshot.layerAnchorByLayerName();
                        drawnIndicator = snapshot.indicator(animationPlayer.updateTime());
                        drawnIndicatorByCopyKey =
                                snapshot.indicatorByCopyKey(animationPlayer.updateTime());
                        drawnCopyByKey = snapshot.copyByKey();
                        drawn.add(drawnIndicator.layerByName().get("indicator"));
                    }
                    else if (method.getName().equals("layerAnchor"))
                        return new LayerAnchor(new Rectangle(anchorCount++, 0, 1, 1),
                                new Point(0, 0), screen, Set.of(screen),
                                (Map<IndicatorPosition, List<Point>>) args[0],
                                (Map<Area, List<Rectangle>>) args[1],
                                (Map<Point, HintRectangles>) args[2]);
                    else if (method.getName().equals("hideIndicator"))
                        drawn.add(null);
                    return method.getReturnType() == boolean.class ? false : null;
                });
        ScreenManager screenManager = new ScreenManager(
                () -> Set.of(new Screen(new Rectangle(0, 0, 1920, 1080), 96, 1)));
        animationPlayer = new AnimationPlayer(configuration.animationConfigurationByName());
        hintManager = new HintManager(
                configuration.positionHistoryConfigurationByName(),
                configuration.fieldHistoryConfigurationByName(),
                configuration.registerConfigurationByName(), configuration.patternConfigurationByName(),
                screenManager,
                new MouseManager(screenManager, proxy(MouseController.class), () -> now), overlay,
                proxy(UiAutomation.class), () -> new App("test.exe"),
                new KeyRedactor(KeyRedaction.NONE), null, Instant::now);
        CommandRunner commandRunner = new CommandRunner(null, null, null) {
            @Override
            public boolean mouseJumping() {
                return false;
            }

            @Override
            public boolean commandRunning() {
                return false;
            }

            @Override
            public boolean macroRunning() {
                return false;
            }

            @Override
            public void run(Command command, KeyEvent comboCompletingKeyEvent, int multiplier) {
                if (command instanceof Command.SwitchMode switchMode)
                    comboWatcher.modeChanged(modeMap.get(switchMode.modeName()));
                else
                    super.run(command, comboCompletingKeyEvent, multiplier);
            }
        };
        comboWatcher = new ComboWatcher(commandRunner, hintManager, () -> new App("test.exe"), null,
                null, null,
                new KeyEventClock(() -> now), Set.of(), pressedPreconditionKeys, new KeyRedactor(KeyRedaction.NONE), modeMap,
                configuration.initiallySetVariables(), configuration.virtualKeys(),
                configuration.initiallyPressedVirtualKeys(),
                configuration.activeKeyboardLayout());
        commandRunner.setAnimationPlayer(animationPlayer);
        indicatorManager = new IndicatorManager(overlay, animationPlayer, hintManager,
                () -> new App("test.exe"), comboWatcher::multiplier, () -> null,
                () -> null, () -> 0);
        comboWatcher.setModeListeners(List.of(hintManager, indicatorManager));
        comboWatcher.setComboListeners(List.of(indicatorManager));
        comboWatcher.modeChanged(modeMap.get(Mode.IDLE_MODE_NAME));
    }

    private void tap(String keyName) {
        Key key = Key.ofName(keyName);
        comboWatcher.keyEvent(new KeyEvent.PressKeyEvent(now, key));
        comboWatcher.keyEvent(new KeyEvent.ReleaseKeyEvent(now, key));
    }

    private void tick(double delta) {
        now = now.plusNanos((long) (delta * 1e9));
        animationPlayer.update(TimeUnit.SECONDS.toNanos(now.getEpochSecond()) + now.getNano());
        comboWatcher.update(delta);
        comboWatcher.updateBuiltInVirtualKeys(
                new MouseState(new MouseManager(null, proxy(MouseController.class), () -> now)),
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
                }, animationPlayer);
        indicatorManager.update(delta);
    }

    /** The layers the draws since the last call anchored. */
    private Set<String> newlyAnchored() {
        Set<String> layerNames = new HashSet<>();
        anchored.forEach(layerNames::addAll);
        anchored.clear();
        return layerNames;
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
                (proxy, method, args) -> null);
    }

    private double drawnSize() {
        return drawn.getLast().size();
    }

    private IndicatorLayerConfiguration copyLayer(int index) {
        return drawnIndicatorByCopyKey.get(new IndicatorLayerCopyKey("indicator", index))
                                      .layerByName()
                                      .get("indicator");
    }

    private boolean hideCursorEnabled() {
        return animationPlayer.animate(comboWatcher.getMutatedMode(), "hideCursor")
                              .hideCursor()
                              .enabled();
    }

    private double size() {
        return comboWatcher.getMutatedMode().indicator().layerByName().get("indicator").size();
    }

    private String text() {
        return comboWatcher.getMutatedMode().indicator().layerByName().get("indicator").text();
    }

    @Test
    void theIndicatorIsExcludedFromCaptureWhileAnAnimationRuns() {
        load("screenshot-animation.duration-millis=100",
                "idle-mode.start.screenshot-animation=+a",
                "idle-mode.indicator.enabled=true",
                "idle-mode.indicator.exclude-from-capture=false | _{screenshotanimation} -> true");
        tick(0);
        assertFalse(drawnIndicator.excludeFromCapture());
        tap("a");
        tick(0);
        assertTrue(drawnIndicator.excludeFromCapture());
        tick(0.1);
        tick(0);
        assertFalse(drawnIndicator.excludeFromCapture());
    }

    /** A capture costs frames of the animation. */
    @Test
    void aScanCapturesTheScreenAfterTheAnimationOfTheIndicator() throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                MousemasterHarness.configurationFile(List.of(
                        "idle-mode.to.ui-hint-mode=+u",
                        "ui-hint-mode.overlay.type=ui-vision",
                        "ui-hint-mode.overlay.selection-keys=a b c",
                        "ui-hint-mode.scan=+s",
                        "burst-animation.duration-millis=500",
                        "ui-hint-mode.start.burst-animation=+x",
                        "ui-hint-mode.indicator.enabled=true",
                        "ui-hint-mode.indicator.size=10 | _{burstanimation} -> 0% 10; 100% 40")),
                List.of(MousemasterHarness.block(100, 100, "word")));
        harness.keys("u wait-500 x wait-50 s wait-350");
        int captureCount = harness.asynchronousCaptureCount() + harness.synchronousCaptureCount();
        harness.keys("wait-50");
        assertEquals(captureCount,
                harness.asynchronousCaptureCount() + harness.synchronousCaptureCount());
        harness.keys("wait-300");
        assertTrue(harness.asynchronousCaptureCount() + harness.synchronousCaptureCount() >
                   captureCount);
    }

    @Test
    void aSnapshotStaysEqualWhileOnlyTheTimeAndTheMouseChange() {
        load("grow-animation.duration-millis=1000",
                "grow-animation.repeat=loop",
                "idle-mode.start.grow-animation=+a",
                "idle-mode.indicator.enabled=true",
                "idle-mode.indicator.size=26 | _{growanimation} -> 0% 10; 100% 50");
        tap("a");
        tick(0);
        tick(0.02);
        IndicatorSnapshot snapshot = drawnSnapshot;
        double size = drawnSize();
        hintManager.mouseMoved(500, 500);
        tick(0.02);
        assertEquals(snapshot, drawnSnapshot);
        assertNotEquals(size, drawnSize());
    }

    @Test
    void currentIsTheValueShownWhenTheAnimationStartsAgainAfterALongTurn() {
        load("grow-animation.duration-millis=100",
                "idle-mode.start.grow-animation=+a",
                "idle-mode.indicator.enabled=true",
                "idle-mode.indicator.size=26 | _{growanimation} -> 0% current; 100% 50");
        tap("a");
        tick(0);
        tick(0.02);
        tap("a");
        tick(0.05);
        // 70% of the way from 26 to 50.
        assertEquals(42.8, drawnSize(), 1e-9);
    }

    @Test
    void anAnimationThatADrawShowedBeforeItsFirstUpdatePlaysFromThatUpdate() {
        load("grow-animation.duration-millis=100",
                "idle-mode.start.grow-animation=+a",
                "idle-mode.indicator.enabled=true",
                "idle-mode.indicator.fill-color=#FF0000 | _{a} -> #00FF00",
                "idle-mode.indicator.size=26 | _{growanimation} -> 0% 10; 100% 50");
        tick(0);
        tap("a");
        tick(0);
        // 20% of the way from 10 to 50.
        assertEquals(18, drawnSnapshot.indicator(
                animationPlayer.updateTime() + Duration.ofMillis(20).toNanos())
                                      .layerByName().get("indicator").size(), 1e-9);
    }

    @Test
    void aKeyframeShowsNoLayerAtAnEmptyPositionHistory() {
        load("idle-mode.save.position-history=+f1",
                "ripple-animation.duration-millis=100",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.indicator.position=position-history",
                "idle-mode.indicator.enabled=false | _{rippleanimation} -> 0% false; 50% true");
        tick(0);
        tap("a");
        tick(0);
        assertFalse(drawnSnapshot.indicator(
                animationPlayer.updateTime() + Duration.ofMillis(60).toNanos()).enabled());
    }

    @Test
    void aLayerThatAKeyframeShowsIsAnchoredAtTheLastDrawBeforeIt() {
        load("ripple-animation.duration-millis=100",
                "ripple-animation.overlap=nowhere",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.indicator.follows=false",
                "idle-mode.indicator.enabled=false | _{rippleanimation} -> 0% false; 50% true");
        tick(0);
        tap("a");
        tick(0);
        tick(0.06);
        LayerAnchor firstRunAnchor = drawnLayerAnchorByLayerName.get("indicator");
        tap("a");
        tick(0);
        LayerAnchor layerAnchor = drawnLayerAnchorByLayerName.get("indicator");
        assertNotEquals(firstRunAnchor, layerAnchor);
        assertTrue(drawnSnapshot.indicator(
                animationPlayer.updateTime() + Duration.ofMillis(60).toNanos()).enabled());
        tick(0.06);
        assertTrue(drawnIndicator.enabled());
        assertEquals(layerAnchor, drawnLayerAnchorByLayerName.get("indicator"));
    }

    @Test
    void theFrameAtTheEndOfAnAnimationIsDrawn() {
        load("grow-animation.duration-millis=100",
                "grow-animation.overlap=anywhere",
                "idle-mode.start.grow-animation=+a",
                "idle-mode.indicator.enabled=true",
                "idle-mode.indicator.size=26 | _{growanimation} -> 0% 10; 100% 50");
        tap("a");
        tick(0);
        long firstRunStartTime = animationPlayer.updateTime();
        tick(0.02);
        tap("a");
        tick(0);
        assertEquals(Set.of(firstRunStartTime + Duration.ofMillis(100).toNanos(),
                        animationPlayer.updateTime() + Duration.ofMillis(100).toNanos()),
                Set.copyOf(drawnSnapshot.endTimes()));
        for (int i = 0; i < 110; i++)
            tick(0.001);
        assertTrue(drawn.stream().anyMatch(layer -> layer != null && layer.size() == 50));
    }

    @Test
    void aBorderRadiusGoesThroughTheRadiiBetweenItsKeyframes() {
        load("round-animation.duration-millis=100",
                "idle-mode.start.round-animation=+a",
                "idle-mode.indicator.shape=rectangle",
                "idle-mode.indicator.border-radius=0 | _{roundanimation} -> 0% 0; 100% 10");
        tap("a");
        for (int i = 0; i < 110; i++)
            tick(0.001);
        assertTrue(drawn.stream().anyMatch(layer -> layer != null &&
                layer.borderRadius().cornerRadii().getFirst().length() > 0 &&
                layer.borderRadius().cornerRadii().getFirst().length() < 10));
    }

    @Test
    void aTextShowsTheKeyThatMatchedItsAliasInPlace() {
        load("key-alias.move=i j",
                "keycast-animation.duration-millis=100",
                "idle-mode.start.keycast-animation=+move",
                "idle-mode.indicator.text={move} | +move -> You pressed <b>{move}</b>");
        assertEquals("i j", text());
        tap("i");
        assertEquals("You pressed <b>I</b>", text());
        tap("j");
        assertEquals("You pressed <b>J</b>", text());
    }

    @Test
    void aTextFromAComboKeepsTheTextAtTheTargetForTheIndicator() {
        load("key-alias.move=i j",
                "idle-mode.indicator.text= | +move -> {move} {targetline}");
        tap("j");
        assertEquals("J {targetline}", text());
    }

    @Test
    void aRemapShowsAKeyAsAnything() {
        load("key-alias.move=i j",
                "idle-mode.indicator.text= | +move -> move=up left -> {move} moves");
        tap("j");
        assertEquals("left moves", text());
    }

    @Test
    void aLayerIsAnchoredWhenEnabledAndWhenItsKeyframesStartOver() {
        load("ripple-animation.duration-millis=100",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.indicator.enabled=true",
                "idle-mode.ripple-indicator.follows=false",
                "idle-mode.ripple-indicator.size=10 | _{rippleanimation} -> 0% 10; 100% 40");
        tick(0);
        assertEquals(Set.of("ripple-indicator"), newlyAnchored());
        tick(0.01);
        assertEquals(Set.of(), newlyAnchored());
        tap("a");
        tick(0.01);
        assertEquals(Set.of("ripple-indicator"), newlyAnchored());
        tick(0.05);
        assertEquals(Set.of(), newlyAnchored());
        tap("a");
        tick(0.01);
        assertEquals(Set.of("ripple-indicator"), newlyAnchored());
    }

    @Test
    void aLayerIsAnchoredWhenItStopsFollowingTheMouse() {
        load("idle-mode.indicator.enabled=true",
                "idle-mode.indicator.follows=true | _{a} -> false");
        tick(0);
        assertEquals(Set.of(), newlyAnchored());
        comboWatcher.keyEvent(new KeyEvent.PressKeyEvent(now, Key.ofName("a")));
        tick(0.01);
        assertEquals(Set.of("indicator"), newlyAnchored());
        tick(0.01);
        assertEquals(Set.of(), newlyAnchored());
    }

    @Test
    void anAnimatedLayerIsAnchoredWhenItStopsFollowingTheMouse() {
        load("burst-animation.duration-millis=500",
                "idle-mode.start.burst-animation=+a",
                "idle-mode.indicator.enabled=false | _{a | burstanimation} -> true",
                "idle-mode.indicator.size=26 | _{burstanimation} -> 0% 30; 100% 180",
                "idle-mode.indicator.follows=true | _{burstanimation} -> false " +
                "| _{burstanimation a} -> true");
        tick(0);
        comboWatcher.keyEvent(new KeyEvent.PressKeyEvent(now, Key.ofName("a")));
        tick(0.02);
        newlyAnchored();
        comboWatcher.keyEvent(new KeyEvent.ReleaseKeyEvent(now, Key.ofName("a")));
        assertEquals(Set.of("indicator"), newlyAnchored());
        LayerAnchor layerAnchor = drawnLayerAnchorByLayerName.get("indicator");
        tick(0.02);
        assertEquals(layerAnchor, drawnLayerAnchorByLayerName.get("indicator"));
    }

    @Test
    void anAnimatedLayerThatFollowsTheMouseAgainIsAnchoredAgainWhenItStops() {
        load("pulse-animation.duration-millis=1000",
                "pulse-animation.repeat=loop",
                "idle-mode.start.pulse-animation=+b",
                "idle-mode.indicator.enabled=true",
                "idle-mode.indicator.size=26 | _{pulseanimation} -> 0% 10; 100% 50",
                "idle-mode.indicator.follows=true | _{a} -> false");
        tap("b");
        tick(0);
        for (int stop = 0; stop < 2; stop++) {
            newlyAnchored();
            comboWatcher.keyEvent(new KeyEvent.PressKeyEvent(now, Key.ofName("a")));
            tick(0.02);
            assertEquals(Set.of("indicator"), newlyAnchored());
            comboWatcher.keyEvent(new KeyEvent.ReleaseKeyEvent(now, Key.ofName("a")));
            tick(0.02);
        }
    }

    @Test
    void aLayerThatAKeyframeStopsFollowingTheMouseIsAnchoredAtTheLastDrawBeforeIt() {
        load("ripple-animation.duration-millis=200",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.indicator.enabled=true",
                "idle-mode.indicator.follows=true " +
                "| _{rippleanimation} -> 0% true; 15% false; 25% true; 45% false");
        tick(0);
        tap("a");
        tick(0);
        newlyAnchored();
        tick(0.02);
        assertEquals(Set.of("indicator"), newlyAnchored());
        LayerAnchor layerAnchor = drawnLayerAnchorByLayerName.get("indicator");
        tick(0.02);
        assertEquals(layerAnchor, drawnLayerAnchorByLayerName.get("indicator"));
        tick(0.02);
        newlyAnchored();
        tick(0.02);
        assertEquals(Set.of("indicator"), newlyAnchored());
        layerAnchor = drawnLayerAnchorByLayerName.get("indicator");
        tick(0.02);
        assertEquals(layerAnchor, drawnLayerAnchorByLayerName.get("indicator"));
    }

    @Test
    void anAnimationReadsAsPressedForItsDuration() {
        load("ripple-animation.duration-millis=100",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.indicator.size=26 | _{rippleanimation} -> 42");
        tap("a");
        tick(0);
        assertEquals(42, size());

        tick(0.1);
        assertEquals(42, size());
        tick(0);
        assertEquals(26, size());
    }

    @Test
    void startingARunningAnimationStartsItOver() {
        load("ripple-animation.duration-millis=100",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.indicator.size=26 | _{rippleanimation} -> 42");
        tap("a");
        tick(0);
        tick(0.06);
        tap("a");
        tick(0);
        tick(0.06);
        assertEquals(42, size());

        tick(0.05);
        assertEquals(42, size());
        tick(0);
        assertEquals(26, size());
    }

    @Test
    void startingARunningOverlappingAnimationLeavesACopyThatPlaysToItsEnd() {
        load("ripple-animation.duration-millis=100",
                "ripple-animation.overlap=anywhere",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.indicator.enabled=true",
                "idle-mode.indicator.size=26 | _{rippleanimation} -> 0% 10; 100% 30");
        tick(0);
        tap("a");
        tick(0);
        tick(0.05);
        tap("a");
        tick(0);
        tick(0.02);
        assertEquals(24, copyLayer(0).size(), 1e-9);
        assertEquals(14, drawnSize(), 1e-9);
        tick(0.03);
        assertEquals(30, copyLayer(0).size(), 1e-9);
        tick(0.02);
        assertEquals(Map.of(), drawnIndicatorByCopyKey);
        assertEquals(24, drawnSize(), 1e-9);
    }

    @Test
    void aCopyTakesTheFirstFreeIndex() {
        load("ripple-animation.duration-millis=100",
                "ripple-animation.overlap=anywhere",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.indicator.enabled=true",
                "idle-mode.indicator.size=26 | _{rippleanimation} -> 0% 10; 100% 30");
        tick(0);
        tap("a");
        tick(0);
        tick(0.05);
        tap("a");
        tick(0);
        tick(0.03);
        tap("a");
        tick(0);
        tick(0.02);
        assertEquals(List.of(new IndicatorLayerCopyKey("indicator", 0),
                        new IndicatorLayerCopyKey("indicator", 1)),
                List.copyOf(drawnIndicatorByCopyKey.keySet()));
        tick(0.01);
        tap("a");
        tick(0.01);
        assertEquals(List.of(new IndicatorLayerCopyKey("indicator", 1),
                        new IndicatorLayerCopyKey("indicator", 0)),
                List.copyOf(drawnIndicatorByCopyKey.keySet()));
        assertEquals(18, copyLayer(0).size(), 1e-9);
    }

    @Test
    void aCopyKeepsWhatWasDrawn() {
        load("ripple-animation.duration-millis=100",
                "ripple-animation.overlap=anywhere",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.indicator.enabled=true",
                "idle-mode.indicator.fill-color=#FF0000 | _{b} -> #00FF00",
                "idle-mode.indicator.size=26 | _{rippleanimation} -> 0% 10; 100% 30");
        tick(0);
        tap("a");
        tick(0);
        tick(0.05);
        tap("a");
        tick(0);
        comboWatcher.keyEvent(new KeyEvent.PressKeyEvent(now, Key.ofName("b")));
        tick(0.02);
        assertEquals(Color.parse("#FF0000"), copyLayer(0).fillColor());
        assertEquals(Color.parse("#00FF00"), drawn.getLast().fillColor());
    }

    @Test
    void aCopyIsNotAKey() {
        load("ripple-animation.duration-millis=100",
                "ripple-animation.overlap=anywhere",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.stop.ripple-animation=+b",
                "idle-mode.indicator.enabled=true",
                "idle-mode.indicator.size=26 | _{rippleanimation} -> 0% 10; 100% 30");
        tick(0);
        tap("a");
        tick(0);
        tick(0.05);
        tap("a");
        tick(0);
        tick(0.02);
        tap("b");
        tick(0);
        assertEquals(26, size());
        assertEquals(24, copyLayer(0).size(), 1e-9);
    }

    @Test
    void anElsewhereAnimationStartedAtTheSamePlaceStartsOver() {
        load("ripple-animation.duration-millis=100",
                "ripple-animation.overlap=elsewhere",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.indicator.enabled=true",
                "idle-mode.indicator.size=26 | _{rippleanimation} -> 0% 10; 100% 30");
        tick(0);
        tap("a");
        tick(0);
        tick(0.05);
        tap("a");
        tick(0);
        tick(0.02);
        assertEquals(Map.of(), drawnIndicatorByCopyKey);
        assertEquals(14, drawnSize(), 1e-9);
    }

    @Test
    void aCopyOfALayerThatNoFrameShowedIsAnchoredAtTheLastDrawBeforeItShows() {
        load("ripple-animation.duration-millis=100",
                "ripple-animation.overlap=anywhere",
                "idle-mode.start.ripple-animation=+a", "idle-mode.indicator.follows=false",
                "idle-mode.indicator.enabled=false | _{rippleanimation} -> 0% false; 50% true");
        IndicatorLayerCopyKey copyKey = new IndicatorLayerCopyKey("indicator", 0);
        tick(0);
        tap("a");
        tick(0);
        tick(0.02);
        tap("a");
        tick(0);
        LayerAnchor firstLayerAnchor = drawnCopyByKey.get(copyKey).layerAnchor();
        tick(0.02);
        LayerAnchor layerAnchor = drawnCopyByKey.get(copyKey).layerAnchor();
        assertNotEquals(firstLayerAnchor, layerAnchor);
        tick(0.02);
        assertTrue(drawnIndicatorByCopyKey.get(copyKey).enabled());
        assertEquals(layerAnchor, drawnCopyByKey.get(copyKey).layerAnchor());
    }

    @Test
    void aCopyThatAKeyframeStopsFollowingTheMouseIsAnchoredAtTheLastDrawBeforeIt() {
        load("ripple-animation.duration-millis=100",
                "ripple-animation.overlap=anywhere",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.indicator.enabled=true",
                "idle-mode.indicator.follows=true " +
                "| _{rippleanimation} -> 0% false; 30% true; 70% false");
        IndicatorLayerCopyKey copyKey = new IndicatorLayerCopyKey("indicator", 0);
        tick(0);
        tap("a");
        tick(0);
        tick(0.02);
        tap("a");
        tick(0);
        tick(0.02);
        LayerAnchor layerAnchor = drawnCopyByKey.get(copyKey).layerAnchor();
        tick(0.02);
        assertNotEquals(layerAnchor, drawnCopyByKey.get(copyKey).layerAnchor());
        layerAnchor = drawnCopyByKey.get(copyKey).layerAnchor();
        tick(0.02);
        assertEquals(layerAnchor, drawnCopyByKey.get(copyKey).layerAnchor());
    }

    @Test
    void aCopyKeepsItsLayerAnchorWhileAKeyframeHidesIt() {
        load("ripple-animation.duration-millis=100",
                "ripple-animation.overlap=anywhere",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.indicator.enabled=true " +
                "| _{rippleanimation} -> 0% true; 50% false; 70% true",
                "idle-mode.indicator.follows=true " +
                "| _{rippleanimation} -> 0% true; 30% false");
        IndicatorLayerCopyKey copyKey = new IndicatorLayerCopyKey("indicator", 0);
        tick(0);
        tap("a");
        tick(0);
        tick(0.02);
        tap("a");
        tick(0);
        tick(0.02);
        LayerAnchor layerAnchor = drawnCopyByKey.get(copyKey).layerAnchor();
        tick(0.02);
        assertFalse(drawnIndicatorByCopyKey.get(copyKey).enabled());
        tick(0.02);
        assertEquals(layerAnchor, drawnCopyByKey.get(copyKey).layerAnchor());
    }

    @Test
    void aCopyKeepsTheAnchorOfItsLayerWhenTheLayerIsAnchoredAgain() {
        load("ripple-animation.duration-millis=100",
                "ripple-animation.overlap=elsewhere",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.indicator.enabled=true", "idle-mode.indicator.follows=false",
                "idle-mode.indicator.size=26 | _{rippleanimation} -> 0% 10; 100% 30");
        tick(0);
        tap("a");
        tick(0);
        LayerAnchor layerAnchor = drawnLayerAnchorByLayerName.get("indicator");
        tick(0.05);
        hintManager.mouseMoved(100, 0);
        tap("a");
        tick(0);
        assertEquals(layerAnchor,
                drawnCopyByKey.get(new IndicatorLayerCopyKey("indicator", 0)).layerAnchor());
        assertNotEquals(layerAnchor, drawnLayerAnchorByLayerName.get("indicator"));
    }

    @Test
    void anElsewhereAnimationStartedAtAnotherPlaceLeavesACopy() {
        load("ripple-animation.duration-millis=100",
                "ripple-animation.overlap=elsewhere",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.indicator.enabled=true",
                "idle-mode.indicator.size=26 | _{rippleanimation} -> 0% 10; 100% 30");
        tick(0);
        tap("a");
        tick(0);
        tick(0.05);
        hintManager.mouseMoved(100, 0);
        tap("a");
        tick(0);
        tick(0.02);
        assertEquals(24, copyLayer(0).size(), 1e-9);
        assertEquals(14, drawnSize(), 1e-9);
    }

    @Test
    void aLayerAtTheActiveScreenCenterStaysAtTheSamePlaceWhenTheMouseMoves() {
        load("ripple-animation.duration-millis=100",
                "ripple-animation.overlap=elsewhere",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.indicator.enabled=true",
                "idle-mode.indicator.position=active-screen-center",
                "idle-mode.indicator.size=26 | _{rippleanimation} -> 0% 10; 100% 30");
        tick(0);
        tap("a");
        tick(0);
        tick(0.05);
        hintManager.mouseMoved(100, 0);
        tap("a");
        tick(0);
        tick(0.02);
        assertEquals(Map.of(), drawnIndicatorByCopyKey);
    }

    @Test
    void aLoopCannotOverlap() {
        assertThrows(IllegalArgumentException.class,
                () -> load("ripple-animation.duration-millis=100",
                        "ripple-animation.repeat=loop",
                        "ripple-animation.overlap=anywhere"));
    }

    @Test
    void stoppingAnAnimationEndsIt() {
        load("ripple-animation.duration-millis=100",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.stop.ripple-animation=+b",
                "idle-mode.indicator.size=26 | _{rippleanimation} -> 42");
        tap("a");
        tick(0.01);
        tap("b");
        tick(0);
        assertEquals(26, size());
    }

    @Test
    void theFormerNamesOfTheAnimationCommandsStillWork() {
        load("ripple-animation.duration-millis=100",
                "idle-mode.ripple-animation.start=+a",
                "idle-mode.ripple-animation.stop=+b",
                "idle-mode.indicator.size=26 | _{rippleanimation} -> 42");
        tap("a");
        assertEquals(42, size());
        tap("b");
        tick(0);
        assertEquals(26, size());
    }

    @Test
    void stoppingAnAnimationReleasesItsKey() {
        load("click-burst-animation.duration-millis=100",
                "click-rest-animation.duration-millis=80",
                "idle-mode.start.click-burst-animation=+a",
                "idle-mode.stop.click-burst-animation=+b",
                "idle-mode.start.click-rest-animation=-clickburstanimation",
                "idle-mode.indicator.size=26 | _{clickrestanimation} -> 30 | _{clickburstanimation} -> 42");
        tap("a");
        tick(0.01);
        tap("b");
        tick(0);
        assertEquals(30, size());
    }

    @Test
    void aWaitCanStopAnAnimationPartWay() {
        load("virtual-key.held=pressed",
                "click-burst-animation.duration-millis=500",
                "click-rest-animation.duration-millis=80",
                "idle-mode.start.click-burst-animation=+a",
                "idle-mode.stop.click-burst-animation=_{clickburstanimation held} wait-250",
                "idle-mode.start.click-rest-animation=-clickburstanimation",
                "idle-mode.indicator.size=26 | _{clickrestanimation} -> 30 | _{clickburstanimation} -> 42");
        tap("a");
        tick(0.2);
        assertEquals(42, size());
        tick(0.06);
        assertEquals(30, size());
    }

    @Test
    void stoppingAnAnimationThatIsNotRunningDoesNothing() {
        load("click-burst-animation.duration-millis=100",
                "click-rest-animation.duration-millis=80",
                "idle-mode.stop.click-burst-animation=+b",
                "idle-mode.start.click-rest-animation=-clickburstanimation",
                "idle-mode.indicator.size=26 | _{clickrestanimation} -> 30");
        tap("b");
        tick(0);
        assertEquals(26, size());
    }

    @Test
    void anAnimationNeedsADuration() {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> load("idle-mode.start.ripple-animation=+a"));
        assertTrue(exception.getMessage().contains("ripple-animation.duration-millis"));
    }

    @Test
    void anAnimationHasNoOtherProperty() {
        assertThrows(IllegalArgumentException.class,
                () -> load("ripple-animation.duration=100"));
        assertThrows(IllegalArgumentException.class,
                () -> load("ripple-animation.duration-millis=100",
                        "idle-mode.ripple-animation.restart=+a"));
    }

    @Test
    void keyframesFollowTheAnimation() {
        load("ripple-animation.duration-millis=100",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.indicator.size=26 | _{rippleanimation} -> 0% 10; 100% 36");
        tick(0);
        tap("a");
        tick(0);
        assertEquals(10, drawnSize(), 1e-9);
        tick(0.05);
        assertEquals(23, drawnSize(), 1e-9);
        tick(0.06);
        assertEquals(36, drawnSize(), 1e-9);
        tick(0);
        assertEquals(26, drawnSize(), 1e-9);
    }

    @Test
    void theFrameThatStartsAnAnimationTakesNoneOfItsTime() {
        load("ripple-animation.duration-millis=100",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.indicator.size=26 | _{rippleanimation} -> 0% 10; 100% 36");
        tick(0);
        tap("a");
        tick(0.08);
        assertEquals(10, drawnSize(), 1e-9);
        tick(0.05);
        assertEquals(23, drawnSize(), 1e-9);
    }

    @Test
    void aComboThatSwitchesModesIsDrawnInTheModeItSwitchesToOnly() {
        load("ripple-animation.duration-millis=100",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.to.normal-mode=+a",
                "idle-mode.indicator.size=26 | _{rippleanimation} -> 0% 10; 100% 36",
                "normal-mode.indicator.size=26 | _{rippleanimation} -> 0% 12; 100% 36");
        tick(0);
        drawn.clear();
        tap("a");
        tick(0);
        assertEquals(List.of(12d), drawn.stream().map(IndicatorLayerConfiguration::size).toList());
    }

    @Test
    void currentIsWhatWasDrawnWhenTheAnimationStarted() {
        load("ripple-animation.duration-millis=100",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.indicator.size=26 | _{rippleanimation} -> 100% 36");
        tick(0);
        tap("a");
        tick(0);
        assertEquals(26, drawnSize(), 1e-9);
        tick(0.05);
        assertEquals(31, drawnSize(), 1e-9);
    }

    @Test
    void keyframesAtTheSamePercentJump() {
        load("ripple-animation.duration-millis=100",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.indicator.size=26 | _{rippleanimation} -> 0% 10; 50% 10; 50% 40; 100% 40");
        tick(0);
        tap("a");
        tick(0);
        tick(0.049);
        assertEquals(10, drawnSize(), 1e-9);
        tick(0.02);
        assertEquals(40, drawnSize(), 1e-9);
    }

    @Test
    void keyframesCanBePlacedInMilliseconds() {
        load("ripple-animation.duration-millis=200",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.indicator.size=26 | _{rippleanimation} -> 0% 10; 50ms 20; 100% 20");
        tick(0);
        tap("a");
        tick(0);
        tick(0.025);
        assertEquals(15, drawnSize(), 1e-9);
        tick(0.1);
        assertEquals(20, drawnSize(), 1e-9);
    }

    @Test
    void aStepHoldsTheValueUntilItsKeyframe() {
        load("ripple-animation.duration-millis=100",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.indicator.size=26 | _{rippleanimation} -> 0% 10; 100% 30 step");
        tick(0);
        tap("a");
        tick(0);
        tick(0.05);
        assertEquals(10, drawnSize(), 1e-9);
        tick(0.03);
        assertEquals(10, drawnSize(), 1e-9);
        tick(0.02);
        assertEquals(30, drawnSize(), 1e-9);
    }

    @Test
    void anExponentialOutReachesItsKeyframe() {
        load("ripple-animation.duration-millis=100",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.indicator.size=26 | _{rippleanimation} -> 0% 10; 100% 30 exponential-out-10");
        tick(0);
        tap("a");
        tick(0);
        tick(0.1);
        assertEquals(30, drawnSize(), 1e-9);
    }

    @Test
    void anAnimationRepeatsItsCycles() {
        load("ripple-animation.duration-millis=100",
                "ripple-animation.repeat=2",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.indicator.size=26 | _{rippleanimation} -> 0% 10; 100% 30");
        tick(0);
        tap("a");
        tick(0);
        tick(0.15);
        assertEquals(20, drawnSize(), 1e-9);
        tick(0.06);
        assertEquals(30, drawnSize(), 1e-9);
        tick(0);
        assertEquals(26, drawnSize(), 1e-9);
    }

    @Test
    void aLoopRunsUntilItIsStopped() {
        load("ripple-animation.duration-millis=100",
                "ripple-animation.repeat=loop",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.stop.ripple-animation=+b",
                "idle-mode.indicator.size=26 | _{rippleanimation} -> 0% 10; 100% 30");
        tick(0);
        tap("a");
        tick(0);
        tick(10.05);
        assertEquals(20, drawnSize(), 1e-9);
        tap("b");
        tick(0);
        assertEquals(26, drawnSize(), 1e-9);
    }

    @Test
    void anAlternatingAnimationPlaysEveryOtherCycleBackward() {
        load("ripple-animation.duration-millis=100",
                "ripple-animation.repeat=loop",
                "ripple-animation.direction=alternate",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.indicator.size=26 | _{rippleanimation} -> 0% 10; 100% 30");
        tick(0);
        tap("a");
        tick(0);
        tick(0.075);
        assertEquals(25, drawnSize(), 1e-9);
        tick(0.05);
        assertEquals(25, drawnSize(), 1e-9);
        tick(0.05);
        assertEquals(15, drawnSize(), 1e-9);
    }

    @Test
    void theEndOfAnAnimationCanStartAnother() {
        load("virtual-key.held=pressed",
                "burst-animation.duration-millis=250",
                "fade-animation.duration-millis=250",
                "cut-animation.duration-millis=40",
                "idle-mode.start.burst-animation=+a",
                "idle-mode.start.fade-animation=^{held} -burstanimation",
                "idle-mode.start.cut-animation=_{held} -burstanimation",
                "idle-mode.indicator.size=26 | _{burstanimation} -> 42 | _{fadeanimation} -> 30 | _{cutanimation} -> 10");
        tap("a");
        tick(0);
        tick(0.25);
        assertEquals(42, size());
        tick(0);
        assertEquals(10, size());
        tick(0);
        tick(0.04);
        assertEquals(10, size());
        tick(0);
        assertEquals(26, size());
    }

    @Test
    void keyframesCanHideTheCursorForPartOfAnAnimation() {
        load("click-burst-animation.duration-millis=100",
                "idle-mode.start.click-burst-animation=+a",
                "idle-mode.hide-cursor.enabled=false | _{clickburstanimation} -> 0% true; 50% false");
        tap("a");
        assertTrue(hideCursorEnabled());
        tick(0);
        tick(0.06);
        assertFalse(hideCursorEnabled());
    }

    @Test
    void aHideCursorBranchStartsFromTheValueTheBranchBeforeItGave() {
        load("first-animation.duration-millis=100",
                "second-animation.duration-millis=100",
                "idle-mode.start.first-animation=+a",
                "idle-mode.start.second-animation=+b",
                "idle-mode.hide-cursor.enabled=false | _{firstanimation} -> 0% true; 100% true" +
                " | _{secondanimation} -> 0% current; 50% false");
        tap("a");
        assertTrue(hideCursorEnabled());
        tap("b");
        tick(0.01);
        assertTrue(hideCursorEnabled());
    }

    @Test
    void keyframesCanShowTheIndicatorForPartOfAnAnimation() {
        load("click-burst-animation.duration-millis=100",
                "idle-mode.start.click-burst-animation=+a",
                "idle-mode.indicator.enabled=false | _{clickburstanimation} -> 0% true; 50% false");
        tick(0);
        assertNull(drawn.getLast());
        tap("a");
        tick(0);
        assertNotNull(drawn.getLast());
        tick(0.06);
        assertFalse(drawn.getLast().enabled());
        tick(0.05);
        tick(0);
        assertNull(drawn.getLast());
    }

    @Test
    void aRemovedIndicatorAnimationPropertyPointsToKeyframes() {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> load("idle-mode.indicator.transition-animation-duration-millis=80"));
        assertTrue(exception.getMessage().contains("keyframes"));
    }

    @Test
    void currentIsTheStateABranchTookOverFromEvenIfItWasNeverDrawn() {
        load("click-burst-animation.duration-millis=100",
                "idle-mode.start.click-burst-animation=+a",
                "idle-mode.indicator.fill-color=#FF0000 | _{clickburstanimation} -> 0% current | _{b} -> #00FF00");
        tick(0);
        comboWatcher.keyEvent(new KeyEvent.PressKeyEvent(now, Key.ofName("b")));
        tap("a");
        comboWatcher.keyEvent(new KeyEvent.ReleaseKeyEvent(now, Key.ofName("b")));
        tick(0);
        assertEquals(Color.parse("#00FF00"), drawn.getLast().fillColor());
    }

    @Test
    void currentIsTheLeftModeStateThroughTheFirstFrameOfAModeThatHidesTheIndicator() {
        load("out-animation.duration-millis=100",
                "idle-mode.to.normal-mode=+x",
                "normal-mode.indicator.fill-color=#00FFFF",
                "idle-mode.start.out-animation=#{*}-0",
                "idle-mode.indicator.enabled=false | _{outanimation} -> true",
                "idle-mode.indicator.fill-color=#FF0000 | _{outanimation} -> 0% current");
        comboWatcher.modeChanged(modeMap.get("normal-mode"));
        tick(0);
        assertEquals(Color.parse("#00FFFF"), drawn.getLast().fillColor());
        comboWatcher.modeChanged(modeMap.get(Mode.IDLE_MODE_NAME));
        indicatorManager.update(0);
        tick(0);
        assertEquals(Color.parse("#00FFFF"), drawn.getLast().fillColor());
    }

    @Test
    void theIndicatorIsDrawnOnceTheEntryCombosOfAModeSwitchedToHaveRun() {
        load("pop-in-animation.duration-millis=100",
                "pop-out-animation.duration-millis=100",
                "idle-mode.to.normal-mode=+x",
                "idle-mode.to.other-mode=+y",
                "normal-mode.start.pop-in-animation=#{*}-0",
                "idle-mode.start.pop-out-animation=#{*}-0",
                "idle-mode.indicator=normal-mode.indicator",
                "idle-mode.indicator.enabled=false | _{popoutanimation} -> true",
                "normal-mode.indicator.size=26 | _{popinanimation} -> 0% 4; 100% 26 | _{popoutanimation} -> 0% current; 100% 2",
                "other-mode.indicator.enabled=true",
                "other-mode.indicator.size=10 | _{a} -> 12");
        tick(0);
        tick(0);
        tick(0.1);
        tick(0);
        drawn.clear();
        comboWatcher.modeChanged(modeMap.get("normal-mode"));
        assertEquals(List.of(), drawn);
        comboWatcher.update(0);
        assertEquals(4, drawn.getFirst().size(), 1e-9);
        tick(0);
        tick(0.1);
        tick(0);
        drawn.clear();
        comboWatcher.modeChanged(modeMap.get(Mode.IDLE_MODE_NAME));
        assertEquals(List.of(), drawn);
        comboWatcher.update(0);
        assertEquals(26, drawn.getFirst().size(), 1e-9);
        tick(0);
        tick(0.1);
        tick(0);
        drawn.clear();
        comboWatcher.modeChanged(modeMap.get("other-mode"));
        comboWatcher.keyEvent(new KeyEvent.PressKeyEvent(now, Key.ofName("a")));
        assertEquals(List.of(), drawn);
        comboWatcher.update(0);
        assertEquals(12, drawn.getFirst().size(), 1e-9);
    }

    @Test
    void currentIsTheLayersOwnValueWhenTheModeItCameFromHasNoSuchLayer() {
        load("ripple-animation.duration-millis=100",
                "ripple-animation.repeat=loop",
                "idle-mode.start.ripple-animation=+a",
                "idle-mode.to.other-mode=+b",
                "idle-mode.indicator.enabled=true",
                "other-mode.indicator.enabled=true",
                "idle-mode.ripple-indicator.size=20 | _{rippleanimation} -> 100% current");
        tick(0);
        tap("a");
        tick(0.01);
        comboWatcher.modeChanged(modeMap.get("other-mode"));
        tick(0.01);
        comboWatcher.modeChanged(modeMap.get(Mode.IDLE_MODE_NAME));
        tick(0.05);
        assertEquals(20, drawnIndicator.layerByName().get("ripple-indicator").size(), 1e-9);
    }

    @Test
    void keyframesGoForward() {
        assertThrows(IllegalArgumentException.class,
                () -> load("ripple-animation.duration-millis=200",
                        "idle-mode.indicator.size=26 | _{rippleanimation} -> 50% 10; 20% 20"));
        assertThrows(IllegalArgumentException.class,
                () -> load("ripple-animation.duration-millis=200",
                        "idle-mode.indicator.size=26 | _{rippleanimation} -> 50ms 10; 20ms 20"));
    }

    @Test
    void keyframesNeedABranchOnOneAnimation() {
        assertThrows(IllegalArgumentException.class,
                () -> load("idle-mode.indicator.size=0% 10; 100% 36"));
        assertThrows(IllegalArgumentException.class,
                () -> load("idle-mode.indicator.size=26 | +a -> 0% 10; 100% 36"));
        assertThrows(IllegalArgumentException.class,
                () -> load("a-animation.duration-millis=100",
                        "b-animation.duration-millis=100",
                        "idle-mode.indicator.size=26 | _{aanimation banimation} -> 0% 10; 100% 36"));
    }

    @Test
    void onlyIndicatorAndHideCursorPropertiesHaveKeyframes() {
        assertThrows(IllegalArgumentException.class,
                () -> load("click-burst-animation.duration-millis=100",
                        "idle-mode.mouse.max-velocity=1000 | _{clickburstanimation} -> 0% 1000; 100% 100"));
    }

    @Test
    void everyGroupOfAKeyframesBranchNeedsItsAnimation() {
        assertThrows(IllegalArgumentException.class,
                () -> load("click-burst-animation.duration-millis=100",
                        "idle-mode.indicator.size=26 | _{clickburstanimation | b} -> 0% 10; 100% 36"));
        assertThrows(IllegalArgumentException.class,
                () -> load("click-burst-animation.duration-millis=100",
                        "idle-mode.indicator.size=26 | _{clickburstanimation*b} -> 0% 10; 100% 36"));
        load("click-burst-animation.duration-millis=100",
                "idle-mode.indicator.size=26 | _{clickburstanimation a | clickburstanimation b} -> 0% 10; 100% 36");
    }

    @Test
    void aMacroCannotPressAnAnimation() {
        assertThrows(IllegalArgumentException.class,
                () -> load("click-burst-animation.duration-millis=100",
                        "idle-mode.macro.press=+a -> #clickburstanimation"));
    }

}
