package mousemaster;

import mousemaster.keyboard.Key;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RecordedKeysTest {

    @Test
    void aCountBeforeTheStartRunsTheKeysAgainAtTheStop() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("f20 3 f21 a b f22 wait-200");
        assertEquals(keys("a b a b a b"), harness.appKeyPresses());
        assertEquals("a b", harness.registerText("macro-register", null));
    }

    @Test
    void theKeysOfARecordingWithACountComeBeforeTheMovesAfterTheStop() throws IOException {
        MousemasterHarness harness =
                open("test-mode.macro.stop=+f18 -> @stop-recording.macro-register +z -z");
        harness.keys("f20 3 f21 a f18 wait-200");
        assertEquals(keys("a a a z"), harness.appKeyPresses());
    }

    @Test
    void aRecordingWithNoKeyRunsNothingAtTheStop() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("f20 3 f21 f22 wait-200");
        assertEquals(List.of(), harness.appKeyPresses());
    }

    @Test
    void aCancelledRecordingDoesNotRunItsKeysAgain() throws IOException {
        MousemasterHarness harness = open("test-mode.cancel-recording.macro-register=+f19");
        harness.keys("f20 3 f21 a f19 wait-200");
        assertEquals(keys("a"), harness.appKeyPresses());
    }

    @Test
    void aRestartRunsTheKeysOfTheRecordingAgain() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("f20 3 f21 a f21 b f22 wait-200");
        assertEquals(keys("a a a b"), harness.appKeyPresses());
        assertEquals("b", harness.registerText("macro-register", null));
    }

    @Test
    void aRecordingKeepsTheKeysThatTheMacroThatStartsItSendsAfterTheStart() throws IOException {
        MousemasterHarness harness = open(
                "test-mode.macro.start=+f17 -> +x -x @start-recording.macro-register +y -y");
        harness.keys("f20 f17 a f22");
        assertEquals("y a", harness.registerText("macro-register", null));
    }

    @Test
    void aRecordingKeepsTheKeysOfTheMacroWhoseKeyStartedTheMacroThatStartsIt() throws IOException {
        MousemasterHarness harness = open("test-mode.macro.outer=+f17 -> f16 x y f22",
                "test-mode.macro.inner=+f16 -> @start-recording.macro-register");
        harness.keys("f20 f17 wait-200");
        assertEquals("x y", harness.registerText("macro-register", null));
    }

    @Test
    void aRecordingThatStartsInAPlayKeepsTheKeysOfThePlay() throws IOException {
        MousemasterHarness harness = open("macro-register.text=f17 x y f19",
                "test-mode.start-recording.other-register=+f17",
                "test-mode.stop-recording.other-register=+f19");
        harness.keys("f20 f23 wait-300");
        assertEquals("x y", harness.registerText("other-register", null));
    }

    private static List<Key> keys(String keyNames) {
        return Stream.of(keyNames.split(" ")).map(Key::ofName).toList();
    }

    private static MousemasterHarness open(String... properties) throws IOException {
        List<String> lines = new ArrayList<>(List.of(
                "idle-mode.to.test-mode=+f20",
                "test-mode.write.multiplier=+3",
                "test-mode.start-recording.macro-register=+f21",
                "test-mode.stop-recording.macro-register=+f22",
                "test-mode.play.macro-register=+f23"));
        lines.addAll(List.of(properties));
        return new MousemasterHarness(MousemasterHarness.configurationFile(lines), List.of());
    }

}
