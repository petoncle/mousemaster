package mousemaster;

import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.indicator.IndicatorLayerConfiguration;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.mode.Mode;
import mousemaster.style.GradientColor;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ColorAliasTest {

    private Configuration parse(String... lines) {
        return ConfigurationParser.parse(List.of(lines),
                KeyboardLayout.keyboardLayoutFromName("00000409"));
    }

    @Test
    void aColorAliasIsUsableByHintAndIndicator() {
        Configuration configuration = parse(
                "color-alias.screen-gradient=across-screen per-pixel center-to-edge #F97316 #3B82F6",
                "idle-mode.hint.box-color=screen-gradient",
                "idle-mode.indicator.fill-color=screen-gradient",
                "idle-mode.indicator.stroke-color=screen-gradient",
                "idle-mode.indicator.shadow-color=screen-gradient");
        Mode mode = configuration.modeMap().get(Mode.IDLE_MODE_NAME);
        GradientColor expected =
                GradientColor.parse("across-screen per-pixel center-to-edge #F97316 #3B82F6");
        assertEquals(expected, mode.hintMesh().styleByFilter().map().values().iterator().next().boxColor());
        assertEquals(expected, mode.indicator().layerByName().get("indicator").fillColor());
        assertEquals(expected, mode.indicator().layerByName().get("indicator").stroke().color());
        assertEquals(expected, mode.indicator().layerByName().get("indicator").shadow().color());
    }

    @Test
    void aStyleSheetTakesTheColorOfAnAlias() {
        IndicatorLayerConfiguration layer = parse("color-alias.accent=#FF8800",
                "idle-mode.indicator.text-style-sheet=td { color: accent; font-weight: bold; }" +
                " .key { color: #00FF00; border: 1px solid accent }")
                .modeMap().get(Mode.IDLE_MODE_NAME).indicator().layerByName().get("indicator");
        assertEquals("td { color: #FF8800; font-weight: bold; }" +
                     " .key { color: #00FF00; border: 1px solid accent }",
                layer.textStyleSheet());
    }

    @Test
    void aStyleSheetRejectsAGradient() {
        assertThrows(IllegalArgumentException.class, () -> parse(
                "color-alias.accent=left-to-right #FF6B00 #FF006E",
                "idle-mode.indicator.text-style-sheet=td { color: accent; }"));
    }

    @Test
    void anIndicatorRejectsAnInTurnColor() {
        assertThrows(IllegalArgumentException.class, () -> parse(
                "color-alias.key-colors=in-turn #F97316 #3B82F6",
                "idle-mode.hint.box-color=key-colors",
                "idle-mode.indicator.fill-color=key-colors"));
    }

    @Test
    void anIndicatorRejectsAColorOfHints() {
        for (String keyword : List.of("per-group", "across-group", "across-all-hints"))
            assertThrows(IllegalArgumentException.class, () -> parse(
                    "idle-mode.indicator.fill-color=" + keyword + " #F97316 #3B82F6"), keyword);
    }

    @Test
    void anUndefinedAliasIsStillRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> parse("idle-mode.indicator.fill-color=no-such-alias"));
    }
}
