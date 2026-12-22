package mousemaster;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NeverclickTest {

    private static MousemasterHarness open() throws IOException {
        return new MousemasterHarness(Path.of("configuration/neverclick.properties"), List.of());
    }

    @Test
    void theAppGetsNoAltOfAToolHotkey() throws IOException {
        for (String keys : List.of("+leftalt enter -leftalt", "+rightalt enter -rightalt",
                "+leftalt +rightalt enter -rightalt -leftalt")) {
            MousemasterHarness harness = open();
            harness.keys(keys + " wait-300");
            assertEquals(List.of(), harness.passedKeyEvents(), keys);
            assertTrue(harness.sentMacroMoves().stream().noneMatch(move ->
                    move instanceof ResolvedKeyMacroMove keyMove &&
                    (keyMove.key().equals(Key.leftalt) || keyMove.key().equals(Key.rightalt))),
                    keys);
        }
    }

    @Test
    void theAppGetsALoneAltTap() throws IOException {
        for (String alt : List.of("leftalt", "rightalt")) {
            MousemasterHarness harness = open();
            harness.keys("+" + alt + " -" + alt);
            assertEquals(List.of(), harness.passedKeyEvents(), alt);
            assertEquals(List.of(
                    new ResolvedKeyMacroMove(Key.ofName(alt), true, MacroMoveDestination.OS),
                    new ResolvedKeyMacroMove(Key.ofName(alt), false, MacroMoveDestination.OS)),
                    harness.sentMacroMoves(), alt);
        }
    }

    @Test
    void theAppGetsAltJustBeforeAKeyThatIsNotAToolKey() throws IOException {
        for (String alt : List.of("leftalt", "rightalt")) {
            MousemasterHarness harness = open();
            harness.keys("+" + alt);
            assertEquals(Set.of(), harness.appPressedKeys(), alt);
            harness.keys("+tab");
            assertEquals(Set.of(Key.ofName(alt), Key.tab), harness.appPressedKeys(), alt);
            harness.keys("-tab -" + alt);
            assertEquals(Set.of(), harness.appPressedKeys(), alt);
        }
    }

}
