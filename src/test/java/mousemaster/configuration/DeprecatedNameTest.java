package mousemaster.configuration;

import mousemaster.history.HistoryConfiguration;
import mousemaster.keyboard.KeyboardLayout;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A released name that changed still parses, to the mode of its new name. */
class DeprecatedNameTest {

    private static Configuration parse(List<String> lines) {
        return ConfigurationParser.parse(
                Stream.concat(Stream.of("idle-mode.to.a-mode=+a", "a-mode.to.idle-mode=+q"),
                        lines.stream()).toList(),
                KeyboardLayout.keyboardLayout("00000409", null));
    }

    private static void assertSameMode(List<String> lines, List<String> deprecatedLines) {
        assertEquals(parse(lines).modeMap().get("a-mode"),
                parse(deprecatedLines).modeMap().get("a-mode"));
    }

    @Test
    void breakMacroIsStopMacros() {
        assertSameMode(List.of("a-mode.stop.macros=+x", "a-mode.macro.y=+y -> @stop.macros"),
                List.of("a-mode.break-macro=+x", "a-mode.macro.y=+y -> @break-macro"));
    }

    @Test
    void aReferenceToBreakMacroTakesTheComboOfTheLineThatItReferences() {
        assertSameMode(List.of("idle-mode.stop.macros=+x", "a-mode.stop.macros=+x"),
                List.of("idle-mode.break-macro=+x", "a-mode.break-macro=idle-mode.break-macro"));
    }

    @Test
    void breakComboPreparationIsStopCombos() {
        assertSameMode(List.of("a-mode.stop.combos=+x"),
                List.of("a-mode.break-combo-preparation=+x"));
    }

    @Test
    void theFollowsOfTheOverlayAreTheFollowsOfTheMouseAndTheTarget() {
        assertSameMode(List.of("a-mode.mouse.follows=none | _{leftshift} -> target",
                        "a-mode.target.follows=overlay-center"),
                List.of("a-mode.overlay.mouse-follows=none | _{leftshift} -> target",
                        "a-mode.overlay.target-follows=overlay-center"));
    }

    @Test
    void followOfALayerIsFollows() {
        assertSameMode(List.of("a-mode.indicator.follows=false | _{leftshift} -> true"),
                List.of("a-mode.indicator.follow=false | _{leftshift} -> true"));
    }

    @Test
    void maxSizeOfAHistoryIsMaxCount() {
        HistoryConfiguration history = parse(List.of("a-mode.save.a-position-history=+x",
                "a-position-history.max-size=4"))
                .positionHistoryConfigurationByName().get("a-position-history");
        assertEquals(4, history.maxCount());
    }

}
