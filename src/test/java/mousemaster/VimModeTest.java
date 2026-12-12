package mousemaster;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class VimModeTest {

    private static Configuration parse(String... lines) {
        return ConfigurationParser.parse(List.of(lines),
                KeyboardLayout.keyboardLayoutFromName("00000409"));
    }

    private static List<String> vimModeProperties() throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                VimModeTest.class.getResourceAsStream("/vim.properties"),
                StandardCharsets.UTF_8))) {
            return PropertiesReader.readPropertiesFile(reader);
        }
    }

    @Test
    void aConfigurationThatNamesNoVimModeHasNothingOfTheVimMode() {
        Configuration configuration =
                parse("idle-mode.to.my-vim-mode=+a", "my-vim-mode.to.idle-mode=+b");
        assertEquals(Set.of("idle-mode", "my-vim-mode"),
                configuration.modeMap().modes().stream().map(Mode::name)
                             .collect(Collectors.toSet()));
        assertEquals(Map.of(), configuration.patternConfigurationByName());
    }

    @Test
    void theVimModesThatIdleModeCannotReachAreDropped() {
        ModeMap modeMap = parse("idle-mode.to.vim-text-hint-mode=+t").modeMap();
        assertNotNull(modeMap.get("vim-text-hint-mode"));
        assertNull(modeMap.get("vim-mode"));
    }

    @Test
    void anAliasOfTheConfigurationReplacesTheAliasOfTheVimMode() {
        Mode mode = parse("idle-mode.to.vim-text-hint-mode=+t", "color-alias.vimaccent=#FF8800")
                .modeMap().get("vim-text-hint-mode");
        assertEquals(GradientColor.parse("#FF8800"),
                mode.hintMesh().styleByFilter().map().values().iterator().next().boxColor());
    }

    @Test
    void anAliasThatStartsWithVimAndThatTheVimModeDoesNotHaveIsAnError() {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> parse("idle-mode.to.vim-mode=+v", "key-alias.vimjumpkeys=a s d"));
        assertEquals("Invalid property key key-alias.vimjumpkeys: the vim mode has no alias " +
                     "vimjumpkeys", exception.getMessage());
    }

    @Test
    void aPropertyOfTheVimModeCannotBeSetAgain() {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> parse("idle-mode.to.vim-mode=+v", "vim-mode.to.idle-mode=+q"));
        assertEquals("Property vim-mode.to.idle-mode is defined twice: the vim mode defines it," +
                     " and only its aliases can be replaced", exception.getMessage());
    }

    /** From each vim mode, the leave key of the configuration goes back to idle-mode. */
    @Test
    void theLeaveKeyOfTheConfigurationGoesBackToIdleModeFromEachVimMode()
            throws IOException {
        Path configuration = MousemasterHarness.configurationFile(
                Files.readString(Path.of("src/test/resources/vim-only.properties")) +
                "\nkey-alias.vimleavekey=rightctrl\n");
        for (String keys : List.of("v", "v / t", "v s", "v f", "v +leftctrl w -leftctrl",
                "t")) {
            MousemasterHarness harness = new MousemasterHarness(configuration,
                    List.of(MousemasterHarness.block(0, 0, "hello world")));
            harness.moveMouse(5, 10);
            harness.keys("+leftctrl +leftshift " + keys.substring(0, 1) +
                         " -leftshift -leftctrl" + keys.substring(1));
            harness.keys("rightctrl");
            assertEquals(Mode.IDLE_MODE_NAME, harness.modeName(), keys);
        }
    }

    @Test
    void eachNameThatTheVimModeDeclaresStartsWithVim() throws IOException {
        for (String property : vimModeProperties()) {
            String[] keyParts = property.split("=", 2)[0].split("\\.");
            String name = List.of("key-alias", "color-alias", "virtual-key").contains(keyParts[0]) ?
                    keyParts[1] : keyParts[0];
            assertTrue(name.startsWith("vim") || name.startsWith("_vim") ||
                       name.equals(Mode.IDLE_MODE_NAME), property);
        }
    }

    @Test
    void eachColorOfTheVimModeIsAnAlias() throws IOException {
        Pattern hexColorPattern = Pattern.compile("#[0-9A-Fa-f]{6}");
        for (String property : vimModeProperties())
            if (!property.startsWith("color-alias."))
                assertFalse(hexColorPattern.matcher(property).find(), property);
    }

    @Test
    void theDocsListEachAliasOfTheVimModeWithItsValue() throws IOException {
        Map<String, String> valueByAlias = new HashMap<>();
        for (String property : vimModeProperties())
            if (property.matches("[a-z]+-alias\\..*"))
                valueByAlias.put(property.split("=", 2)[0], property.split("=", 2)[1]);
        Map<String, String> documentedValueByAlias = new HashMap<>();
        Matcher rowMatcher = Pattern.compile("(?m)^\\| `([a-z]+-alias\\.vim\\w+)` +\\| `([^`]+)`")
                                    .matcher(Files.readString(
                                            Path.of("docs/configuration-reference.md")));
        while (rowMatcher.find())
            documentedValueByAlias.put(rowMatcher.group(1), rowMatcher.group(2));
        assertEquals(valueByAlias, documentedValueByAlias);
    }
}
