package mousemaster.combo;

import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.keyboard.BuiltInVirtualKey;
import mousemaster.keyboard.KeyEventClock;
import mousemaster.keyboard.KeyRedaction;
import mousemaster.keyboard.KeyRedactor;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeListener;
import mousemaster.platform.ActiveAppFinder;
import mousemaster.platform.App;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import mousemaster.screen.ScreenFilter;
import mousemaster.screen.ScreenManager;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * On a hint property, a screen filter selects the screens a value applies to; anywhere else,
 * it is a key pressed while the active screen matches.
 */
class ComboScreenFilterTest {

    private ComboWatcher comboWatcher;
    private Screen activeScreen = screen(1920, 1080, 1);

    private static Screen screen(int width, int height, double scale) {
        return new Screen(new Rectangle(0, 0, width, height), (int) (96 * scale), scale);
    }

    private void setActiveScreen(int width, int height, double scale) {
        activeScreen = screen(width, height, scale);
        comboWatcher.update(0.01);
    }

    private void setIdling(boolean idling) {
        comboWatcher.setVirtualKeyPressed(BuiltInVirtualKey.IS_IDLING, idling);
        comboWatcher.update(0.01);
    }

    private Configuration load(String... lines) {
        List<String> allLines = new ArrayList<>(List.of(lines));
        allLines.add("idle-mode.stop.commands=none");
        Configuration configuration = ConfigurationParser.parse(allLines,
                KeyboardLayout.keyboardLayoutFromName("00000409"));
        ActiveAppFinder noApp = () -> new App("test.exe");
        comboWatcher = new ComboWatcher(null, null, noApp, null, null,
                new ScreenManager(() -> Set.of(activeScreen)), new KeyEventClock(Instant::now),
                Set.of(), Set.of(), new KeyRedactor(KeyRedaction.NONE), configuration.modeMap(),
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
        return configuration;
    }

    private static double boxBorderRadius(Mode mode, int width, int height, double scale) {
        return mode.hintMesh()
                   .styleByFilter()
                   .get(new ScreenFilter.FixedScreenFilter(width, height, scale))
                   .boxBorderRadius();
    }

    private double mutatedBoxBorderRadius(int width, int height, double scale) {
        return boxBorderRadius(comboWatcher.getMutatedMode(), width, height, scale);
    }

    @Test
    void filterAloneIsTheSameAsThePropertyKeySuffix() {
        Mode combo = load("idle-mode.hint.selection-keys=a b c d",
                "idle-mode.hint.box-border-radius=1 | _{3840x2160-300%} -> 3")
                .modeMap()
                .get(Mode.IDLE_MODE_NAME);
        Mode suffix = load("idle-mode.hint.selection-keys=a b c d",
                "idle-mode.hint.box-border-radius=1",
                "idle-mode.hint.box-border-radius.3840x2160-300%=3")
                .modeMap()
                .get(Mode.IDLE_MODE_NAME);
        assertEquals(3, boxBorderRadius(combo, 3840, 2160, 3));
        assertEquals(1, boxBorderRadius(combo, 1920, 1080, 1));
        assertEquals(boxBorderRadius(suffix, 3840, 2160, 3),
                boxBorderRadius(combo, 3840, 2160, 3));
        assertEquals(boxBorderRadius(suffix, 1920, 1080, 1),
                boxBorderRadius(combo, 1920, 1080, 1));
    }

    @Test
    void filterMixedWithAKeyMutatesOnlyTheFiltersScreens() {
        load("idle-mode.hint.selection-keys=a b c d",
                "idle-mode.hint.box-border-radius=1 | _{3840x2160-300% isidling} -> 3");
        assertEquals(1, mutatedBoxBorderRadius(3840, 2160, 3));
        assertEquals(1, mutatedBoxBorderRadius(1920, 1080, 1));

        setIdling(true);
        assertEquals(3, mutatedBoxBorderRadius(3840, 2160, 3));
        assertEquals(1, mutatedBoxBorderRadius(1920, 1080, 1));

        setIdling(false);
        assertEquals(1, mutatedBoxBorderRadius(3840, 2160, 3));
    }

    private double mutatedFocusedFontOpacity(int width, int height, double scale) {
        return comboWatcher.getMutatedMode().hintMesh()
                           .styleByFilter()
                           .get(new ScreenFilter.FixedScreenFilter(width, height, scale))
                           .fontStyle().focusedFontStyle().opacity();
    }

    @Test
    void aFilteredFontMutationReachesTheFocusedFontOfTheFiltersScreensOnly() {
        load("idle-mode.hint.selection-keys=a b c d",
                "idle-mode.hint.font-opacity=1 | _{3840x2160-300% isidling} -> 0.5");
        setIdling(true);
        assertEquals(0.5, mutatedFocusedFontOpacity(3840, 2160, 3));
        assertEquals(1, mutatedFocusedFontOpacity(1920, 1080, 1));
    }

    @Test
    void aScreenAliasStandsForEveryFilterItNames() {
        Mode mode = load("screen-alias.big=3840x2160-300% 2560x1440-100%",
                "idle-mode.hint.selection-keys=a b c d",
                "idle-mode.hint.box-border-radius=1 | _{big} -> 3")
                .modeMap()
                .get(Mode.IDLE_MODE_NAME);
        assertEquals(3, boxBorderRadius(mode, 3840, 2160, 3));
        assertEquals(3, boxBorderRadius(mode, 2560, 1440, 1));
        assertEquals(1, boxBorderRadius(mode, 1920, 1080, 1));
    }

    /** A screen alias can name another one, like a key alias can. */
    @Test
    void aScreenAliasCanNameAnotherOne() {
        Mode mode = load("screen-alias.huge=3840x2160-300%",
                "screen-alias.big=2560x1440-100%",
                "screen-alias.dense=huge big",
                "idle-mode.hint.selection-keys=a b c d",
                "idle-mode.hint.box-border-radius=1 | _{dense} -> 3")
                .modeMap()
                .get(Mode.IDLE_MODE_NAME);
        assertEquals(3, boxBorderRadius(mode, 3840, 2160, 3));
        assertEquals(3, boxBorderRadius(mode, 2560, 1440, 1));
        assertEquals(1, boxBorderRadius(mode, 1920, 1080, 1));
    }

    /** Two filters are alternatives: | between them, or the *-list an alias expands to. */
    @Test
    void severalFiltersAreAlternatives() {
        for (String precondition : List.of("_{3840x2160-300% | 2560x1440-100%}",
                "_{3840x2160-300%*2560x1440-100%}")) {
            Mode mode = load("idle-mode.hint.selection-keys=a b c d",
                    "idle-mode.hint.box-border-radius=1 | " + precondition + " -> 3")
                    .modeMap()
                    .get(Mode.IDLE_MODE_NAME);
            assertEquals(3, boxBorderRadius(mode, 3840, 2160, 3), precondition);
            assertEquals(3, boxBorderRadius(mode, 2560, 1440, 1), precondition);
            assertEquals(1, boxBorderRadius(mode, 1920, 1080, 1), precondition);
        }
    }

    @Test
    void aSpaceBetweenFiltersIsRejected() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> load("idle-mode.hint.selection-keys=a b c d",
                        "idle-mode.hint.box-border-radius=1 | _{3840x2160-300% 2560x1440-100%} -> 3"));
        assertTrue(e.getMessage().contains("can never be satisfied"), e.getMessage());
    }

    /** Alongside keys, a space means both screens at once and | an alternative to the keys. */
    @Test
    void severalFiltersMixedWithAKeyNeedOneBranchEach() {
        load("idle-mode.hint.selection-keys=a b c d",
                "idle-mode.hint.box-border-radius=1 | _{isidling 3840x2160-300%} -> 3 | _{isidling 2560x1440-100%} -> 3");
        setIdling(true);
        assertEquals(3, mutatedBoxBorderRadius(3840, 2160, 3));
        assertEquals(3, mutatedBoxBorderRadius(2560, 1440, 1));
        assertEquals(1, mutatedBoxBorderRadius(1920, 1080, 1));

        for (String precondition : List.of("_{3840x2160-300% 2560x1440-100% isidling}",
                "_{3840x2160-300% | 2560x1440-100% isidling}")) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> load("idle-mode.hint.selection-keys=a b c d",
                            "idle-mode.hint.box-border-radius=1 | " + precondition + " -> 3"),
                    precondition);
            assertTrue(e.getMessage().contains("its own branch"), e.getMessage());
        }
    }

    /** A tier value survives the OS mutation only if its own branch comes after it. */
    @Test
    void aFilteredMutationOverridesAnUnfilteredOne() {
        load("idle-mode.hint.selection-keys=a b c d",
                "idle-mode.hint.box-border-radius=1 | _{3840x2160-300%} -> 2 | _{isidling} -> 3 | _{isidling 3840x2160-300%} -> 4");
        assertEquals(2, mutatedBoxBorderRadius(3840, 2160, 3));
        assertEquals(1, mutatedBoxBorderRadius(1920, 1080, 1));

        setIdling(true);
        assertEquals(4, mutatedBoxBorderRadius(3840, 2160, 3));
        assertEquals(3, mutatedBoxBorderRadius(1920, 1080, 1));
    }

    private double mutatedSmoothJumpVelocity() {
        return comboWatcher.getMutatedMode().mouse().smoothJumpVelocity();
    }

    /** Outside a hint property, the filter is a condition on the active screen. */
    @Test
    void aFilterOnAnotherPropertyFollowsTheActiveScreen() {
        load("idle-mode.mouse.smooth-jump-velocity=1 | _{300%} -> 0.66667");
        assertEquals(1, mutatedSmoothJumpVelocity());

        setActiveScreen(3840, 2160, 3);
        assertEquals(0.66667, mutatedSmoothJumpVelocity());

        setActiveScreen(1920, 1080, 1);
        assertEquals(1, mutatedSmoothJumpVelocity());
    }

    @Test
    void aScreenAliasIsAnAlternativeOfScreens() {
        load("screen-alias.big=3840x2160-300% 2560x1440-100%",
                "idle-mode.mouse.smooth-jump-velocity=1 | _{big} -> 2");
        setActiveScreen(2560, 1440, 1);
        assertEquals(2, mutatedSmoothJumpVelocity());

        setActiveScreen(3840, 2160, 3);
        assertEquals(2, mutatedSmoothJumpVelocity());

        setActiveScreen(1920, 1080, 1);
        assertEquals(1, mutatedSmoothJumpVelocity());
    }

    /** A screen is a key, so it can be negated and mixed with a key. */
    @Test
    void aFilterIsAKeyOutsideAHintProperty() {
        load("idle-mode.mouse.smooth-jump-velocity=1 | ^{300%} -> 2 | _{300% isidling} -> 3");
        assertEquals(2, mutatedSmoothJumpVelocity());

        setActiveScreen(3840, 2160, 3);
        assertEquals(1, mutatedSmoothJumpVelocity());

        setIdling(true);
        assertEquals(3, mutatedSmoothJumpVelocity());
    }

    /** A screen filter key a combo names is pressed while building the watcher, before any
     *  mode change. */
    @Test
    void aScreenFilterKeyIsPressedAtConstruction() {
        load("idle-mode.to.other-mode=_{1920x1080} +a",
                "other-mode.to.idle-mode=+b",
                "idle-mode.indicator.render-as-cursor=false | _{1920x1080} -> true");
        assertTrue(comboWatcher.getMutatedMode().indicator().renderAsCursor());
    }

    /** The keys a screen alias names are built-in, so a macro cannot press them either. */
    @Test
    void aScreenAliasCannotBePressedByAMacro() {
        for (String output : List.of("#big", "+big", "~big", "-big")) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> load("screen-alias.big=3840x2160-300%",
                            "idle-mode.macro.x=+a -> " + output), output);
            assertTrue(e.getMessage().contains("built-in"), e.getMessage());
        }
    }

}
