package mousemaster;

import mousemaster.command.Command;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MousemasterHarnessTest {

    @Test
    void theSameKeysRunTheSameCommands() throws IOException {
        assertEquals(ranCommands(), ranCommands());
    }

    private static List<Command> ranCommands() throws IOException {
        MousemasterHarness harness = new MousemasterHarness(Path.of("src/test/resources/vim-only.properties"),
                List.of(MousemasterHarness.block(0, 0, "The quick brown fox", "jumps over it")));
        harness.moveMouse(5, 10);
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl w j enter wait-200 g e " +
                     "+leftctrl l -leftctrl wait-100 esc");
        return harness.ranCommands();
    }

}
