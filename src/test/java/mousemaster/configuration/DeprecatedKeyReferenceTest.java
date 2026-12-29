package mousemaster.configuration;

import mousemaster.command.Command;
import mousemaster.keyboard.KeyboardLayout;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** snap and move-to-grid-center are both move-to, so they can reference only one mode. */
class DeprecatedKeyReferenceTest {

    private static Configuration parse(String... lines) {
        return ConfigurationParser.parse(List.of(lines),
                KeyboardLayout.keyboardLayout("00000409", null));
    }

    @Test
    void twoDeprecatedKeysThatReferenceTwoModesAreRejected() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> parse("idle-mode.to.a-mode=+a",
                        "idle-mode.to.b-mode=+b",
                        "idle-mode.to.normal-mode=+n",
                        "a-mode.move-to.overlay-center=+x",
                        "b-mode.move-to.cell-top=+y",
                        "normal-mode.snap=b-mode.snap",
                        "normal-mode.move-to-grid-center=a-mode.move-to-grid-center"));
        assertTrue(e.getMessage().contains("already references b-mode.move-to"),
                e.getMessage());
    }

    @Test
    void twoDeprecatedKeysThatReferenceOneModeGetTheCommandsOfBoth() {
        Configuration configuration = parse("idle-mode.to.a-mode=+a",
                "idle-mode.to.normal-mode=+n",
                "a-mode.move-to.overlay-center=+x",
                "a-mode.move-to.cell-top=+y",
                "normal-mode.snap=a-mode.snap",
                "normal-mode.move-to-grid-center=a-mode.move-to-grid-center");
        assertEquals(Set.of(new Command.MoveToCellTop(), new Command.MoveToOverlayCenter()),
                configuration.modeMap()
                             .get("normal-mode")
                             .comboMap()
                             .commandsByCombo()
                             .values()
                             .stream()
                             .flatMap(Collection::stream)
                             .collect(Collectors.toSet()));
    }

}
