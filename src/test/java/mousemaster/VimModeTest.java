package mousemaster;

import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.configuration.PropertiesReader;
import mousemaster.keyboard.BuiltInVirtualKey;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeMap;
import mousemaster.screen.Point;
import mousemaster.style.GradientColor;
import org.junit.jupiter.api.Test;

import java.awt.Color;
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
import java.util.function.Function;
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
    void aConfigurationCanHaveItsOwnNamesThatStartWithVim() {
        Configuration configuration = parse("key-alias.vimkey=v", "virtual-key.vimready=pressed",
                "idle-mode.to.vim-mode=_{vimready} +vimkey");
        assertNotNull(configuration.modeMap().get("vim-mode"));
        assertTrue(configuration.initiallyPressedVirtualKeys().stream()
                                .anyMatch(key -> key.name().equals("vimready")));
    }

    @Test
    void aVirtualKeyOfTheConfigurationReplacesTheVirtualKeyOfTheVimMode() {
        assertTrue(parse("idle-mode.to.vim-mode=+v", "virtual-key.vimwordstartssearch=released")
                .initiallyPressedVirtualKeys().stream()
                .noneMatch(key -> key.name().equals("vimwordstartssearch")));
    }

    @Test
    void aPropertyOfTheConfigurationReplacesThePropertyOfTheVimMode() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "idle-mode.to.vim-mode=+v",
                "_vim-motion-mode.to.vim-jump-mode=^{vimmodifier vimprefix} +x"));
        MousemasterHarness harness = new MousemasterHarness(configurationPath,
                List.of(MousemasterHarness.block(0, 0, "some text")));
        harness.keys("v wait-100 s");
        assertEquals("vim-mode", harness.modeName());
        harness.keys("x");
        assertEquals("vim-jump-mode", harness.modeName());
    }

    @Test
    void anAliasForOneLayoutReplacesTheAliasOfTheVimMode() {
        Mode mode = parse("idle-mode.to.vim-text-hint-mode=+t", "key-alias.vimjumpkey.us-qwerty=a s")
                .modeMap().get("vim-text-hint-mode");
        assertEquals(List.of("a", "s"), mode.hintMesh().keysByFilter().map().values().iterator()
                                            .next().selectionKeys().stream().map(Key::name).toList());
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

    /** The macro of f13 switches to vim-mode and to the search at once: vim-mode does not start. */
    @Test
    void aSearchThatOpensAfterTheLeaveKeyInASelectionSelectsNothing() throws IOException {
        Path configuration = MousemasterHarness.configurationFile(
                Files.readString(Path.of("src/test/resources/vim-only.properties")) +
                "\nkey-alias.vimleavekey=rightctrl\n" +
                "idle-mode.macro.vimsearch=+f13 -> @to.vim-mode @to.vim-search-mode\n");
        MousemasterHarness harness = new MousemasterHarness(configuration,
                List.of(MousemasterHarness.block(0, 0, "hello world")));
        harness.moveMouse(5, 10);
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl v l rightctrl f13 w o");
        assertEquals("vim-search-mode", harness.modeName());
        assertEquals(new Point(65, 10), harness.target());
        assertFalse(harness.drawnIndicator().layerByName().get("range-indicator").enabled());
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

    /** 4.5 is the contrast of WCAG 2 for small text. The labels take the white letters of the
     *  hints of the shipped configurations. */
    @Test
    void eachPanelTextOfTheVimModeHasAContrastOfAtLeast4Point5() throws IOException {
        Map<String, String> valueByKey = new HashMap<>();
        for (String property : vimModeProperties())
            valueByKey.put(property.split("=", 2)[0], property.split("=", 2)[1]);
        Function<String, Color> color =
                alias -> Color.decode(valueByKey.get("color-alias." + alias));
        List<Color> chipTextColors = Pattern.compile("color: (\\w+)")
                .matcher(valueByKey.get("_vim-status-style-mode.mode-indicator.text-style-sheet"))
                .results().map(result -> color.apply(result.group(1))).toList();
        double chipOpacity = Double.parseDouble(
                valueByKey.get("_vim-status-style-mode.mode-indicator.fill-opacity"));
        Matcher accentColors =
                Pattern.compile("#[0-9A-F]{6}").matcher(valueByKey.get("color-alias.vimaccent"));
        while (accentColors.find()) {
            Color accent = Color.decode(accentColors.group());
            assertReadable(chipTextColors.getFirst(),
                    tint(accent, chipOpacity, color.apply("vimsurface")));
            assertReadable(chipTextColors.getLast(),
                    tint(accent, chipOpacity, color.apply("vimdarksurface")));
        }
        assertReadable(color.apply("vimtext"), color.apply("vimsurface"));
        assertReadable(color.apply("vimtext"), color.apply("vimtargetcharacter"));
        assertReadable(color.apply("vimdarktext"), color.apply("vimdarksurface"));
        assertReadable(color.apply("vimdarktext"), color.apply("vimdarktargetcharacter"));
        assertReadable(color.apply("vimtext"), color.apply("vimrange"));
        assertReadable(color.apply("vimdarktext"), color.apply("vimdarkrange"));
    }

    private static Color tint(Color color, double opacity, Color backgroundColor) {
        float[] colorChannels = color.getRGBColorComponents(null);
        float[] backgroundChannels = backgroundColor.getRGBColorComponents(null);
        float[] tintChannels = new float[3];
        for (int channel = 0; channel < 3; channel++)
            tintChannels[channel] = (float) (opacity * colorChannels[channel] +
                                             (1 - opacity) * backgroundChannels[channel]);
        return new Color(tintChannels[0], tintChannels[1], tintChannels[2]);
    }

    private static void assertReadable(Color textColor, Color backgroundColor) {
        double[] luminances = {luminance(textColor), luminance(backgroundColor)};
        double contrast = (Math.max(luminances[0], luminances[1]) + 0.05) /
                          (Math.min(luminances[0], luminances[1]) + 0.05);
        assertTrue(contrast >= 4.5, String.format("#%06X on #%06X: %.2f",
                textColor.getRGB() & 0xFFFFFF, backgroundColor.getRGB() & 0xFFFFFF, contrast));
    }

    private static double luminance(Color color) {
        double[] weights = {0.2126, 0.7152, 0.0722};
        float[] channels = color.getRGBColorComponents(null);
        double luminance = 0;
        for (int channel = 0; channel < 3; channel++)
            luminance += weights[channel] * (channels[channel] <= 0.03928 ?
                    channels[channel] / 12.92 : Math.pow((channels[channel] + 0.055) / 1.055, 2.4));
        return luminance;
    }

    @Test
    void eachAliasOfTheVimModeInTheDocsHasItsValue() throws IOException {
        Map<String, String> valueByAlias = new HashMap<>();
        for (String property : vimModeProperties())
            if (property.matches("[a-z]+-alias\\..*"))
                valueByAlias.put(property.split("=", 2)[0], property.split("=", 2)[1]);
        Map<String, String> documentedValueByAlias = new HashMap<>();
        String docs = Files.readString(Path.of("docs/configuration-reference.md"));
        Matcher rowMatcher = Pattern.compile("(?m)^\\| `([a-z]+-alias\\.vim\\w+)` +\\| `([^`]+)`")
                                    .matcher(docs);
        while (rowMatcher.find())
            documentedValueByAlias.put(rowMatcher.group(1), rowMatcher.group(2));
        Matcher darkColorMatcher =
                Pattern.compile("`(vimdark\\w+)` \\(`([^`]+)`\\)").matcher(docs);
        while (darkColorMatcher.find())
            documentedValueByAlias.put("color-alias." + darkColorMatcher.group(1),
                    darkColorMatcher.group(2));
        assertTrue(documentedValueByAlias.keySet().containsAll(
                List.of("color-alias.vimaccent", "color-alias.vimdarktext")));
        valueByAlias.keySet().retainAll(documentedValueByAlias.keySet());
        assertEquals(valueByAlias, documentedValueByAlias);
    }

    @Test
    void onlyTheTwoThemeMacrosOfTheVimModeReadTheThemeOfTheOs() throws IOException {
        for (String property : vimModeProperties())
            if (!property.matches(
                    "_vim-status-style-mode\\.macro\\.(press|release)vimdarktheme=.*"))
                assertFalse(property.contains(BuiltInVirtualKey.IS_OS_THEME_DARK.name()), property);
    }
}
