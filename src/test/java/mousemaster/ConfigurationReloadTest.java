package mousemaster;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ConfigurationReloadTest {

    private static final String aGoesToNormalMode = """
            idle-mode.to.normal-mode=+a
            normal-mode.to.idle-mode=+a
            """;

    /** An editor can empty the file for a moment while it saves. */
    @Test
    void anEmptyConfigurationFileDoesNothing() throws IOException {
        MousemasterHarness harness =
                new MousemasterHarness(MousemasterHarness.configurationFile(""), List.of());
        harness.keys("a wait-100");
        assertEquals("idle-mode", harness.modeName());
        harness = new MousemasterHarness(MousemasterHarness.configurationFile(aGoesToNormalMode),
                List.of());
        harness.reloadConfiguration("");
        harness.keys("a wait-100");
        assertEquals("idle-mode", harness.modeName());
        harness.reloadConfiguration(aGoesToNormalMode);
        harness.keys("a wait-100");
        assertEquals("normal-mode", harness.modeName());
    }

    /** A failed parse changes nothing. A load that fails later loads the previous one again. */
    @Test
    void aFailedReloadKeepsThePreviousConfiguration() throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                MousemasterHarness.configurationFile(aGoesToNormalMode), List.of());
        harness.keys("a wait-100");
        harness.reloadConfiguration("idle-mode.to.normal-mode=+notakey");
        assertEquals("normal-mode", harness.modeName());
        harness.keys("a wait-100");
        assertEquals("idle-mode", harness.modeName());
        harness.failNextPlatformReset();
        harness.reloadConfiguration(aGoesToNormalMode.replace("+a", "+b"));
        harness.keys("b wait-100");
        assertEquals("idle-mode", harness.modeName());
        harness.keys("a wait-100");
        assertEquals("normal-mode", harness.modeName());
    }
}
