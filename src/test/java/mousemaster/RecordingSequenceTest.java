package mousemaster;

import mousemaster.command.Command;
import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.indicator.IndicatorLayerConfiguration;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.screen.Point;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** q, then a key, records the keys up to the next q, and @, then the key, plays them. */
class RecordingSequenceTest {

    private static final List<String> lines = List.of(
            "The quick brown fox",
            "jumps over the dog",
            "and runs to the woods");
    private static final String atSign = "+leftshift 2 -leftshift";
    private static final String editRecording = "g +leftshift 2 -leftshift";

    @Test
    void qRecordsTheKeysUpToQAndTheAtSignPlaysThem() throws IOException {
        MousemasterHarness harness = open(lines, 0, 0);
        harness.keys("q a j q");
        assertEquals(middle(1, 0), harness.target());
        harness.keys(atSign + " a");
        assertEquals(middle(2, 0), harness.target());
    }

    /** As keys that you type: the Enter of the search sees the text that the keys before it
     *  wrote, not an empty field that would repeat the last search, fox. */
    @Test
    void aPlayOfASearchAndAClickClicksTheMatch() throws IOException {
        MousemasterHarness harness = open(lines, 0, 0);
        harness.keys("q a / w o o d s enter enter q wait-100 / f o x enter wait-100 " +
                     "/ esc wait-100");
        harness.leftButtonPoints().clear();
        harness.keys(atSign + " a wait-100");
        assertEquals(middle(2, 16), harness.target());
        assertEquals(List.of(middle(2, 16), middle(2, 16)), harness.leftButtonPoints());
    }

    @Test
    void aPlayRepeatsAHeldKeyAsOftenAsTheRecording() throws IOException {
        MousemasterHarness harness = open(lines, 0, 0);
        harness.keys("q a +l wait-700 -l q");
        Point end = harness.target();
        assertTrue(harness.registerText("vim-recording-register", Key.ofName("a"))
                          .matches("l-7\\d\\d"),
                harness.registerText("vim-recording-register", Key.ofName("a")));
        harness.keys("g g " + atSign + " a wait-900");
        assertEquals(end, harness.target());
    }

    @Test
    void aPlayKeepsTheTimeOfAScan() throws IOException {
        MousemasterHarness harness = open(lines, 0, 0);
        harness.setScanDuration(Duration.ofMillis(200));
        harness.keys("q a +leftctrl l -leftctrl wait-500 l q");
        Matcher matcher = Pattern.compile("#leftctrl .*~leftctrl wait-(\\d+) l").matcher(
                harness.registerText("vim-recording-register", Key.ofName("a")));
        assertTrue(matcher.matches(),
                harness.registerText("vim-recording-register", Key.ofName("a")));
        assertTrue(Integer.parseInt(matcher.group(1)) >= 200);
    }

    /** You typed the search and clicked once the scan of Ctrl+L had read the screen. */
    @Test
    void aKeyOfAPlayWaitsForTheScanThatTheKeysBeforeItStarted() throws IOException {
        MousemasterHarness harness = open(lines, 0, 0,
                "macro-register.text=#leftctrl l ~leftctrl / w o o d s enter enter",
                "vim-mode.play.macro-register=+f8");
        harness.setBlocks(List.of(MousemasterHarness.block(0, 0, "woods ahead")));
        harness.setScanDuration(Duration.ofMillis(200));
        harness.keys("f8 wait-500");
        assertEquals(List.of(middle(0, 0), middle(0, 0)), harness.leftButtonPoints());
    }

    @Test
    void aCountPlaysTheRecordingThatManyTimes() throws IOException {
        MousemasterHarness harness = open(lines, 0, 0);
        harness.keys("q a l q 3 " + atSign + " a wait-100");
        assertEquals(middle(0, 4), harness.target());
    }

    @Test
    void twoAtSignsPlayTheLastPlayedRecordingAgain() throws IOException {
        MousemasterHarness harness = open(lines, 0, 0);
        harness.keys("q a l q " + atSign + " a wait-100 " + atSign + " " + atSign + " wait-100");
        assertEquals(middle(0, 3), harness.target());
    }

    @Test
    void aPlayOfATextWithAModeThatIsNotDefinedPlaysNothing() throws IOException {
        MousemasterHarness harness = open(lines, 0, 0, "macro-register.text=@to.missing-mode",
                "vim-mode.play.macro-register=+f8");
        harness.keys("f8 wait-100 j");
        assertEquals(middle(1, 0), harness.target());
    }

    @Test
    void twoAtSignsPlayTheNewTextOfTheRegister() throws IOException {
        MousemasterHarness harness = open(lines, 0, 0);
        harness.keys("q a l q " + atSign + " a wait-100 q a j q " + atSign + " " + atSign +
                     " wait-100");
        assertEquals(middle(2, 2), harness.target());
    }

    @Test
    void aReplayOfAnotherRegisterPlaysNothing() throws IOException {
        MousemasterHarness harness = open(lines, 0, 0, "down-register.text=@nudge-target.down",
                "right-register.text=@nudge-target.right", "vim-mode.play.down-register=+f7",
                "vim-mode.play.right-register=+f8", "vim-mode.replay.down-register=+f9");
        harness.keys("f7 wait-100 f8 wait-100 f9 wait-100");
        assertEquals(middle(1, 1), harness.target());
    }

    @Test
    void leavingTheVimModeStopsTheRecording() throws IOException {
        MousemasterHarness harness = open(lines, 0, 0);
        harness.keys("q a j esc wait-100 +leftctrl +leftshift v -leftshift -leftctrl wait-100 " +
                     atSign + " a wait-100");
        assertEquals(middle(1, 0), harness.target());
        assertEquals("vim-mode", harness.modeName());
    }

    @Test
    void eachKeyHasItsOwnRecording() throws IOException {
        MousemasterHarness harness = open(lines, 0, 0);
        harness.keys("q a l q q b j q " + atSign + " a");
        assertEquals(middle(1, 2), harness.target());
    }

    /** The recording of b keeps @, then a: a new recording of a changes what b plays. */
    @Test
    void aRecordingKeepsTheKeysOfAPlayAndNotTheKeysThatItPlays() throws IOException {
        MousemasterHarness harness = open(lines, 0, 0);
        harness.keys("q a l q q b " + atSign + " a wait-100 q q a j q " + atSign + " b wait-100");
        assertEquals(middle(2, 2), harness.target());
    }

    /** No combo of the insert mode eats x: the app gets it again, where the same keys typed
     *  again put it. After Escape, the target is on the typed x, so the play types before it. */
    @Test
    void aPlayGivesTheAppTheKeysThatNoComboEats() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("q a i x esc q wait-100");
        assertEquals("The xquick brown fox", harness.appLines().getFirst());
        harness.keys(atSign + " a wait-100");
        assertEquals("The xxquick brown fox", harness.appLines().getFirst());
    }

    @Test
    void eachPlayOfACountInsertsAtItsLineStart() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("q a +leftshift i -leftshift x esc j q wait-100 2 " + atSign +
                     " a wait-1000");
        assertEquals(List.of("xThe quick brown fox", "xjumps over the dog",
                "xand runs to the woods"), harness.appLines());
    }

    /** The combo of f7 needs 300 ms: the play holds f7 as long as the recording did. */
    @Test
    void aPlayWaitsWhereAComboNeedsTheTime() throws IOException {
        MousemasterHarness harness = open(lines, 0, 0, "vim-mode.nudge-target.down=+f7-300");
        harness.keys("q a +f7 wait-400 -f7 q");
        assertEquals(middle(1, 0), harness.target());
        harness.keys(atSign + " a wait-500");
        assertEquals(middle(2, 0), harness.target());
    }

    /** A text of the configuration is a macro output: it can hold commands. */
    @Test
    void aPlayOfATextOfTheConfigurationRunsItsCommands() throws IOException {
        MousemasterHarness harness = open(lines, 0, 0, "macro-register.text=@nudge-target.down",
                "vim-mode.play.macro-register=+f8");
        harness.keys("f8 wait-100");
        assertEquals(middle(1, 0), harness.target());
    }

    /** The release of j starts the insert recording again: the bar still shows the key of q. */
    @Test
    void theBarShowsTheKeyOfTheRecordingThatRuns() throws IOException {
        MousemasterHarness harness = open(lines, 0, 0);
        assertTrue(statusStyleSheet(harness).contains("margin-right: 12.3em"));
        harness.keys("q a j");
        IndicatorLayerConfiguration layer =
                harness.drawnIndicator().layerByName().get("recording-indicator");
        assertTrue(layer.enabled());
        assertEquals("<table cellpadding=3><tr><td>recording @a</table>", layer.text());
        assertTrue(statusStyleSheet(harness).contains("margin-right: 22.2em"));
        harness.keys("q");
        assertFalse(harness.drawnIndicator().layerByName().get("recording-indicator").enabled());
    }

    private static String statusStyleSheet(MousemasterHarness harness) {
        return harness.drawnIndicator().layerByName().get("status-indicator").textStyleSheet();
    }

    /** l comes during the play, which holds f7: l stops the play and does nothing else, and
     *  neither does its repeat. */
    @Test
    void aKeyDuringAPlayStopsIt() throws IOException {
        MousemasterHarness harness = open(lines, 0, 0, "vim-mode.nudge-target.down=+f7-300");
        harness.keys("q a +f7 wait-400 -f7 q");
        harness.ranCommands().clear();
        harness.keys(atSign + " a wait-100 +l wait-100 +l wait-100 -l wait-500");
        assertEquals(List.of(), nudges(harness));
        harness.keys("l");
        assertEquals(List.of(new Command.NudgeTargetRight()), nudges(harness));
    }

    private static List<Command> nudges(MousemasterHarness harness) {
        return harness.ranCommands().stream()
                      .filter(command -> command instanceof Command.NudgeTargetDown ||
                                         command instanceof Command.NudgeTargetRight)
                      .toList();
    }

    /** Each of the two plays is a half of the part done. */
    @Test
    void theVimBarShowsTheKeyOfAPlayAndThePartOfItsTimeThatIsDone() throws IOException {
        MousemasterHarness harness = open(lines, 0, 0,
                "virtual-key.vimkeepidlewaits=pressed");
        harness.keys("q a l wait-1000 l q 2 " + atSign + " a wait-300");
        assertEquals(15, playPercent(harness), 5);
        harness.keys("wait-1000");
        assertEquals(63, playPercent(harness), 5);
        harness.keys("wait-1000");
        assertFalse(harness.drawnIndicator().layerByName().get("play-indicator").enabled());
    }

    /** The play of a shows in place of the recording of b. */
    @Test
    void aPlayDuringARecordingShowsInPlaceOfTheRecording() throws IOException {
        MousemasterHarness harness = open(lines, 0, 0,
                "virtual-key.vimkeepidlewaits=pressed");
        harness.keys("q a l wait-500 l q q b " + atSign + " a wait-100");
        assertFalse(harness.drawnIndicator().layerByName().get("recording-indicator").enabled());
        assertEquals(21, playPercent(harness), 5);
        harness.keys("wait-1000");
        assertTrue(harness.drawnIndicator().layerByName().get("recording-indicator").enabled());
    }

    private static int playPercent(MousemasterHarness harness) {
        IndicatorLayerConfiguration layer =
                harness.drawnIndicator().layerByName().get("play-indicator");
        assertTrue(layer.enabled());
        Matcher matcher = Pattern.compile("playing @a (\\d+)%").matcher(layer.text());
        assertTrue(matcher.find(), layer.text());
        return Integer.parseInt(matcher.group(1));
    }

    /** f7-400 holds f7 for 400 ms, as the combo +f7-300 needs. */
    @Test
    void aHeldTapHoldsTheKeyForItsTime() throws IOException {
        MousemasterHarness harness = open(lines, 0, 0, "vim-mode.nudge-target.down=+f7-300",
                "macro-register.text=f7-400", "vim-mode.play.macro-register=+f8");
        harness.keys("f8 wait-600");
        assertEquals(middle(1, 0), harness.target());
    }

    @Test
    void theNameOfAKeyAliasOrOfAVirtualKeyCannotBeAHeldTap() {
        IllegalArgumentException aliasException = assertThrows(IllegalArgumentException.class,
                () -> parse("key-alias.left-2=a"));
        assertEquals("[key-alias.left-2] Invalid key alias left-2: in a macro, left-2 is a " +
                     "held tap", aliasException.getMessage());
        IllegalArgumentException virtualKeyException = assertThrows(
                IllegalArgumentException.class, () -> parse("virtual-key.flag-2=released"));
        assertEquals("Invalid virtual key flag-2: in a macro, flag-2 is a held tap",
                virtualKeyException.getMessage());
    }

    @Test
    void aRegisterWithComboCompletingKeyIsolationHasNoTextOfItsOwn() {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> parse("macro-register.isolation=combo-completing-key",
                        "macro-register.text=a"));
        assertEquals("Invalid register property key macro-register.text: macro-register has " +
                     "isolation=combo-completing-key", exception.getMessage());
    }

    @Test
    void aPatternCannotMatchARegisterWithComboCompletingKeyIsolation() {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> parse("macro-register.isolation=combo-completing-key",
                        "macro-pattern.register=macro-register"));
        assertEquals("Invalid pattern property key macro-pattern.register: macro-register has " +
                     "isolation=combo-completing-key", exception.getMessage());
    }

    @Test
    void aFieldCannotWriteARegisterWithComboCompletingKeyIsolation() {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> parse("macro-register.isolation=combo-completing-key",
                        "idle-mode.field-register=macro-register"));
        assertEquals("Invalid property key idle-mode.field-register: macro-register has " +
                     "isolation=combo-completing-key", exception.getMessage());
    }

    @Test
    void aCopyCannotGoToARegisterWithComboCompletingKeyIsolation() {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> parse("macro-register.isolation=combo-completing-key",
                        "idle-mode.macro.x=+a -> @set-copy-destination-to.macro-register"));
        assertEquals("Invalid command of mode idle-mode: macro-register has " +
                     "isolation=combo-completing-key", exception.getMessage());
    }

    /** Q a shows the keys of a in the field, and Enter saves the edit: a then moves one line. */
    @Test
    void anEditOfARecordingChangesWhatItsPlayDoes() throws IOException {
        MousemasterHarness harness = open(lines, 0, 0);
        harness.keys("q a j j q g g " + editRecording + " a");
        assertTrue(statusText(harness).startsWith("@a j j"), statusText(harness));
        harness.keys("+leftctrl u -leftctrl j enter g g " + atSign + " a wait-100");
        assertEquals(middle(1, 0), harness.target());
    }

    /** The next edit starts from the recording, not from the text of the edit before. */
    @Test
    void anEditThatEscapeEndsLeavesTheRecordingAsItWas() throws IOException {
        MousemasterHarness harness = open(lines, 0, 0);
        harness.keys("q a j j q g g " + editRecording + " a +leftctrl u -leftctrl j esc g g " +
                     atSign + " a wait-100");
        assertEquals(middle(2, 0), harness.target());
        harness.keys(editRecording + " a");
        assertTrue(statusText(harness).startsWith("@a j j"), statusText(harness));
    }

    /** zz is no key name: the bar says so, and Enter does not save the text. */
    @Test
    void anEditThatIsNoMacroOutputShowsWhyAndEnterDoesNotSaveIt() throws IOException {
        MousemasterHarness harness = open(lines, 0, 0);
        harness.keys("q a j j q g g " + editRecording + " a +leftctrl u -leftctrl z z");
        harness.passedKeyEvents().clear();
        harness.keys("enter");
        assertEquals(List.of(), harness.passedKeyEvents());
        assertEquals("vim-recording-edit-mode", harness.modeName());
        assertTrue(statusText(harness).endsWith("— Invalid key name: zz"), statusText(harness));
        harness.keys("esc g g " + atSign + " a wait-100");
        assertEquals(middle(2, 0), harness.target());
    }

    /** Ctrl+C copies the field to the clipboard. The paste of Ctrl+R Ctrl+W moves the copy
     *  destination, and Enter still saves the edit into the recording. */
    @Test
    void theFieldKeysOfAnEditUseTheClipboard() throws IOException {
        MousemasterHarness harness = open(lines, 0, 0);
        harness.keys("q a l q " + editRecording + " a +leftctrl a c -leftctrl");
        assertEquals("l", harness.clipboardText());
        harness.keys("+leftctrl r w u -leftctrl j enter " + atSign + " a wait-100");
        assertEquals(middle(1, 1), harness.target());
        assertEquals("l", harness.clipboardText());
    }

    private static String statusText(MousemasterHarness harness) {
        return harness.drawnIndicator().layerByName().get("status-indicator").text()
                      .replaceAll("<[^>]+>", "").replace("&nbsp;", " ").strip();
    }

    @Test
    void aFieldHistoryCannotHaveComboCompletingKeyIsolation() {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> parse("idle-mode.save.field-history=+a",
                        "field-history.isolation=combo-completing-key"));
        assertEquals("Invalid property value in " +
                     "field-history.isolation=combo-completing-key: expected one of " +
                     "[none, active-app]", exception.getMessage());
    }

    private static Configuration parse(String... lines) {
        return ConfigurationParser.parse(List.of(lines),
                KeyboardLayout.keyboardLayoutFromName("00000409"));
    }

    /** A harness after Ctrl+Shift+V with the mouse on the middle of the character. */
    /** Capitals get their shift: A opens an insert at the end, and B goes in it. */
    @Test
    void typeTypesTheTextOfARegisterThroughTheCombos() throws IOException {
        MousemasterHarness harness = open(List.of("xy"), 0, 0, "text-register.text=AB",
                "vim-mode.type.text-register=+f7");
        harness.keys("f7 wait-1000");
        assertEquals(List.of("xyB"), harness.appLines());
    }

    @Test
    void typeDoesNothingWithACharacterThatNoKeyTypes() throws IOException {
        MousemasterHarness harness = open(List.of("xy"), 0, 0, "text-register.text=A\u2192",
                "vim-mode.type.text-register=+f7");
        harness.keys("f7 wait-1000");
        assertEquals(List.of("xy"), harness.appLines());
        assertEquals("vim-mode", harness.modeName());
    }

    private static MousemasterHarness open(List<String> appLines, int lineIndex, int column,
                                           String... properties) throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(
                Files.readString(Path.of("src/test/resources/vim-only.properties")) + "\n" +
                String.join("\n", properties) + "\n");
        MousemasterHarness harness = new MousemasterHarness(configurationPath, List.of());
        harness.showApp(appLines);
        Point middle = middle(lineIndex, column);
        harness.moveMouse((int) middle.x(), (int) middle.y());
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-100");
        return harness;
    }

    private static Point middle(int lineIndex, int column) {
        return new Point(column * MousemasterHarness.columnWidth +
                         MousemasterHarness.columnWidth / 2,
                lineIndex * MousemasterHarness.lineHeight + MousemasterHarness.lineHeight / 2);
    }

}
