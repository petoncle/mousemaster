package mousemaster;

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
