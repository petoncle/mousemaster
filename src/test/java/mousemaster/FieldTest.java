package mousemaster;

import mousemaster.configuration.ConfigurationParser;
import mousemaster.keyboard.BuiltInVirtualKey;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.mode.Mode;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The mode of these tests writes into the register that its overlay matches, and Enter goes
 * to the next match: the target tells what the field has. Each character of the text has a
 * cell of 10 by 20 pixels. F9 goes to other-mode, the same mode on other-register.
 */
class FieldTest {

    private static List<Rectangle> drawnRectangles(MousemasterHarness harness, String layerName) {
        return harness.drawnRectanglesByArea().getOrDefault(
                harness.drawnIndicator().layerByName().get(layerName).area(), List.of());
    }

    /** A line replaces the line of the same property. */
    private static MousemasterHarness open(String... lines) throws IOException {
        Map<String, String> lineByKey = new LinkedHashMap<>();
        for (String line : Stream.concat(Stream.of(
                "key-alias.shift=leftshift rightshift",
                "idle-mode.to.search-mode=+f1",
                "search-pattern.register=search-register",
                "search-pattern.case=exact",
                "other-pattern.register=other-register",
                "other-pattern.case=exact",
                "search-mode.overlay.type=ui-ocr",
                "search-mode.overlay.match-pattern=search-pattern",
                "search-mode.overlay.filter=matches",
                "search-mode.field-register=search-register",
                "search-mode.write.field=+characterkey",
                "search-mode.cycle-next.search-pattern=^{shift} +enter",
                "search-mode.cycle-previous.search-pattern=_{shift} +enter",
                "search-mode.mouse.smooth-jump-enabled=false",
                "search-mode.to.other-mode=+f9",
                "other-mode.overlay.type=ui-ocr",
                "other-mode.overlay.match-pattern=other-pattern",
                "other-mode.overlay.filter=matches",
                "other-mode.field-register=other-register",
                "other-mode.write.field=+characterkey",
                "other-mode.cycle-next.other-pattern=+enter",
                "other-mode.mouse.smooth-jump-enabled=false"), Stream.of(lines)).toList())
            lineByKey.put(line.substring(0, line.indexOf('=')), line);
        Path configurationPath = MousemasterHarness.configurationFile(lineByKey.values());
        MousemasterHarness harness = new MousemasterHarness(configurationPath,
                List.of(MousemasterHarness.block(0, 0, "foo(bar) Bar baz fête ê^xÊ Ő")));
        harness.moveMouse(5, 10);
        harness.keys("wait-1 f1 wait-100");
        return harness;
    }

    @Test
    void aModeTakesTheFieldCaretTextOfItsParentMode() {
        Mode mode = ConfigurationParser.parse(List.of("idle-mode.to.search-mode=+f20",
                        "_field-mode.field-caret-text=|", "search-mode=_field-mode"),
                KeyboardLayout.keyboardLayoutFromName("00000409")).modeMap().get("search-mode");
        assertEquals("|", mode.fieldCaretText());
    }

    @Test
    void eachKeyThatTypesWritesItsCharacterAtTheEnd() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("b a z enter");
        assertEquals(new Point(145, 10), harness.target());
    }

    @Test
    void aKeyWithShiftWritesTheCharacterThatItTypesWithShift() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("+leftshift 9 -leftshift enter");
        assertEquals(new Point(35, 10), harness.target());
    }

    /** On the Windows us-qwerty, 00000409, Caps Lock with Shift types a lowercase letter. */
    @Test
    void capslockChangesTheCharacterThatAKeyWrites() throws IOException {
        MousemasterHarness harness = open("forced-active-keyboard-layout=00000409");
        harness.setCapslockOn(true);
        harness.keys("b +leftshift a -leftshift enter");
        assertEquals(new Point(105, 10), harness.target());
    }

    /** On fr-azerty, ^ is a dead key, and the app gets no half character. */
    @Test
    void aDeadKeyWritesWithTheNextKey() throws IOException {
        MousemasterHarness harness = open("forced-active-keyboard-layout=fr-azerty");
        harness.keys("^ e ^ x ^ +leftshift e -leftshift enter");
        assertEquals(new Point(245, 10), harness.target());
        assertTrue(harness.passedKeyEvents()
                          .stream()
                          .noneMatch(keyEvent -> keyEvent.key().equals(Key.ofName("^"))));
    }

    /** On fr-azerty, ^ is a dead key. F2 enables the dead keys while it is held. */
    @Test
    void aDeadKeyWaitsOnlyWhileDeadKeysAreEnabled() throws IOException {
        MousemasterHarness harness = open("forced-active-keyboard-layout=fr-azerty",
                "search-mode.dead-keys-enabled=false | _{f2} -> true");
        harness.keys("^ e +f2 ^ -f2 e");
        assertEquals("^eê", harness.fieldText());
    }

    /** On BÉPO (0002040C), AltGr+é is the dead key ´, and ´ then ´ waits for one more key. */
    @Test
    void aChainedDeadKeyWritesWithTheKeysAfterIt() throws IOException {
        MousemasterHarness harness = open("forced-active-keyboard-layout=0002040C");
        harness.keys("+rightalt é é -rightalt +leftshift o -leftshift enter");
        assertEquals(new Point(275, 10), harness.target());
    }

    /** After f, labels start with e. e after ^ writes ê, and then e selects the label of fê. */
    @Test
    void aKeyAfterADeadKeyWritesEvenWhenALabelContinuesWithIt() throws IOException {
        MousemasterHarness harness = open("forced-active-keyboard-layout=fr-azerty",
                "search-mode.overlay.selection-keys=e z r s d");
        harness.keys("f ^ e e");
        assertEquals(new Point(180, 10), harness.target());
    }

    @Test
    void aWriteGoesAtTheCaret() throws IOException {
        MousemasterHarness harness =
                open("search-mode.move-caret-to.previous-character=+leftarrow");
        harness.keys("b r leftarrow a enter");
        assertEquals(new Point(55, 10), harness.target());
    }

    @Test
    void aDeleteWithShiftRemovesTheRange() throws IOException {
        MousemasterHarness harness = open(
                "search-mode.field-range-enabled=false | _{shift} -> true",
                "search-mode.move-caret-to.previous-character=+leftarrow",
                "search-mode.delete-field-to.previous-character=+backspace");
        harness.keys("b a z x +leftshift leftarrow -leftshift backspace enter");
        assertEquals(new Point(145, 10), harness.target());
    }

    @Test
    void undoRemovesTheWritesThatCameOneAfterTheOther() throws IOException {
        MousemasterHarness harness = open("search-mode.undo.field=_{leftctrl} +z");
        harness.keys("x y +leftctrl z -leftctrl b a r enter");
        assertEquals(new Point(55, 10), harness.target());
    }

    @Test
    void redoGivesBackTheTextThatUndoRemoved() throws IOException {
        MousemasterHarness harness = open("search-mode.undo.field=_{leftctrl} +z",
                "search-mode.redo.field=_{leftctrl} +y");
        harness.keys("b a r +leftctrl z y -leftctrl enter");
        assertEquals(new Point(55, 10), harness.target());
    }

    /** The two registers have the same text. */
    @Test
    void aModeWithAnotherFieldRegisterPutsTheCaretAtTheEnd() throws IOException {
        MousemasterHarness harness = open("search-register.text=ba", "other-register.text=ba",
                "search-mode.move-caret-to.previous-character=+leftarrow");
        harness.keys("leftarrow f9 wait-100 z enter");
        assertEquals(new Point(145, 10), harness.target());
    }

    /** The write of x in search-mode comes right before the writes of other-mode. */
    @Test
    void undoRemovesTheFirstWritesOfAModeWithAnotherFieldRegister() throws IOException {
        MousemasterHarness harness = open("other-mode.undo.field=_{leftctrl} +z");
        harness.keys("x f9 wait-100 b a r +leftctrl z -leftctrl b a z enter");
        assertEquals(new Point(145, 10), harness.target());
    }

    @Test
    void aWriteAfterMoveFieldRangeToAllReplacesTheText() throws IOException {
        MousemasterHarness harness = open("search-mode.move-field-range-to.all=_{leftctrl} +a");
        harness.keys("x y z +leftctrl a -leftctrl b a r enter");
        assertEquals(new Point(55, 10), harness.target());
    }

    @Test
    void cyclePreviousPutsTheLastSavedTextInTheField() throws IOException {
        MousemasterHarness harness = open("search-mode.save.search-field-history=+f3",
                "search-mode.clear.field=+f2",
                "search-mode.cycle-previous.search-field-history=+uparrow");
        harness.keys("b a z f3 f2 f o o uparrow enter");
        assertEquals(new Point(145, 10), harness.target());
    }

    @Test
    void cyclePreviousCompletionSkipsTheTextsThatDoNotStartWithTheTextOfTheField()
            throws IOException {
        MousemasterHarness harness = open("search-mode.save.search-field-history=+f3",
                "search-mode.clear.field=+f2",
                "search-mode.cycle-previous-completion.search-field-history=+uparrow");
        harness.keys("b a z f3 f2 f o o f3 f2 b uparrow enter");
        assertEquals(new Point(145, 10), harness.target());
    }

    /** f2 clears the text only while the history is empty: foo goes, and baz stays. */
    @Test
    void theIsEmptyKeyOfAFieldHistoryIsPressedWhileItHasNoText() throws IOException {
        MousemasterHarness harness = open("search-mode.save.search-field-history=+f3",
                "search-mode.clear.field=_{issearchfieldhistoryempty} +f2");
        harness.keys("f o o f2 b a z f3 f2 enter");
        assertEquals(new Point(145, 10), harness.target());
    }

    @Test
    void clearFieldRemovesTheText() throws IOException {
        MousemasterHarness harness = open("search-mode.clear.field=+backspace");
        harness.keys("b a backspace z enter");
        assertEquals(new Point(155, 10), harness.target());
    }

    @Test
    void copyFieldWithoutARangeCopiesAllTheText() throws IOException {
        MousemasterHarness harness = open("search-mode.copy.field=_{leftctrl} +c");
        harness.keys("b a z +leftctrl c -leftctrl");
        assertEquals("baz", harness.clipboardText());
    }

    @Test
    void copyFieldCopiesTheRange() throws IOException {
        MousemasterHarness harness = open(
                "search-mode.field-range-enabled=false | _{shift} -> true",
                "search-mode.move-caret-to.previous-character=+leftarrow",
                "search-mode.copy.field=_{leftctrl} +c");
        harness.keys("b a z +leftshift leftarrow -leftshift +leftctrl c -leftctrl");
        assertEquals("z", harness.clipboardText());
    }

    @Test
    void copiedtextShowsTheTextOfAFieldCopy() throws IOException {
        MousemasterHarness harness = open("search-mode.copy.field=_{leftctrl} +c",
                "search-mode.indicator.text=[{copiedtext}]");
        assertEquals("[]", harness.drawnIndicator().layerByName().get("indicator").text());
        harness.keys("b space z +leftctrl c -leftctrl");
        assertEquals("[b&nbsp;z]", harness.drawnIndicator().layerByName().get("indicator").text());
    }

    @Test
    void copyFieldOfAnEmptyTextKeepsTheClipboard() throws IOException {
        MousemasterHarness harness = open("search-mode.copy.field=_{leftctrl} +c");
        harness.setClipboardText("bar");
        harness.keys("+leftctrl c -leftctrl");
        assertEquals("bar", harness.clipboardText());
    }

    @Test
    void cutFieldRemovesTheRangeThatItCopies() throws IOException {
        MousemasterHarness harness = open(
                "search-mode.field-range-enabled=false | _{shift} -> true",
                "search-mode.move-caret-to.previous-character=+leftarrow",
                "search-mode.cut.field=_{leftctrl} +x");
        harness.keys("b a z x y +leftshift leftarrow leftarrow -leftshift +leftctrl x -leftctrl "
                     + "enter");
        assertEquals("xy", harness.clipboardText());
        assertEquals(new Point(145, 10), harness.target());
    }

    @Test
    void cutFieldWithoutARangeRemovesAllTheText() throws IOException {
        MousemasterHarness harness = open("search-mode.cut.field=_{leftctrl} +x");
        harness.keys("x y +leftctrl x -leftctrl b a z enter");
        assertEquals("xy", harness.clipboardText());
        assertEquals(new Point(145, 10), harness.target());
    }

    @Test
    void pasteFieldWritesTheTextOfTheClipboardAtTheCaret() throws IOException {
        MousemasterHarness harness = open("search-mode.move-caret-to.previous-character=+leftarrow",
                "search-mode.paste.field=_{leftctrl} +v");
        harness.setClipboardText("a");
        harness.keys("b r leftarrow +leftctrl v -leftctrl enter");
        assertEquals(new Point(55, 10), harness.target());
    }

    /** The copy of all the text tells what the field has. */
    @Test
    void pasteFieldWritesALineBreakAsASpace() throws IOException {
        MousemasterHarness harness = open("search-mode.paste.field=_{leftctrl} +v",
                "search-mode.copy.field=_{leftctrl} +c");
        harness.setClipboardText("a\r\nb\nc");
        harness.keys("+leftctrl v c -leftctrl");
        assertEquals("a b c", harness.clipboardText());
    }

    /** A clipboard with an image has no text. The copy tells that the range is still there. */
    @Test
    void pasteFieldOfAClipboardWithNoTextKeepsTheRange() throws IOException {
        MousemasterHarness harness = open(
                "search-mode.field-range-enabled=false | _{shift} -> true",
                "search-mode.move-caret-to.previous-character=+leftarrow",
                "search-mode.paste.field=_{leftctrl} +v",
                "search-mode.copy.field=_{leftctrl} +c");
        harness.keys("b a z +leftshift leftarrow -leftshift +leftctrl v c -leftctrl");
        assertEquals("z", harness.clipboardText());
    }

    /** set-copy-destination-to runs before the field commands of its key event. */
    @Test
    void setCopyDestinationToAndCopyFieldOnOneKeyCopyIntoTheRegister() throws IOException {
        MousemasterHarness harness = open(
                "search-mode.set-copy-destination-to.other-register=+f5",
                "search-mode.copy.field=+f5");
        harness.setClipboardText("x");
        harness.keys("b a z f5 f9 wait-100 enter");
        assertEquals("x", harness.clipboardText());
        assertEquals(new Point(145, 10), harness.target());
    }

    @Test
    void theCopyDestinationStaysUntilTheNextSetCopyDestinationTo() throws IOException {
        MousemasterHarness harness = open(
                "search-mode.set-copy-destination-to.other-register=+f5",
                "search-mode.set-copy-destination-to.clipboard-register=+f6",
                "search-mode.copy.field=_{leftctrl} +c");
        harness.setClipboardText("x");
        harness.keys("b a z f5 +leftctrl c c -leftctrl");
        assertEquals("x", harness.clipboardText());
        harness.keys("f6 +leftctrl c -leftctrl");
        assertEquals("baz", harness.clipboardText());
    }

    @Test
    void pasteFieldAfterSetPasteSourceToWritesTheTextOfThatRegister() throws IOException {
        MousemasterHarness harness = open("other-register.text=baz",
                "search-mode.set-paste-source-to.other-register=+f5",
                "search-mode.paste.field=_{leftctrl} +v");
        harness.setClipboardText("x");
        harness.keys("f5 +leftctrl v -leftctrl enter");
        assertEquals(new Point(145, 10), harness.target());
    }

    /** The paste goes into the field of other-mode, the mode that the macro switched to, and
     *  not into the field of search-mode. */
    @Test
    void aFieldCommandAfterASwitchOfItsMacroUsesTheFieldOfTheNewMode() throws IOException {
        MousemasterHarness harness =
                open("search-mode.macro.other=+f6 -> @to.other-mode @paste.field");
        harness.setClipboardText("baz");
        harness.keys("f6 enter");
        assertEquals(new Point(145, 10), harness.target());
    }

    /** The open has no undo step: Ctrl+Z leaves baz, and does not give bar back. */
    @Test
    void openPutsTheTextOfTheRegisterIntoTheField() throws IOException {
        MousemasterHarness harness = open("other-register.text=baz",
                "search-mode.open.other-register=+f5", "search-mode.undo.field=_{leftctrl} +z");
        harness.keys("b a r f5 +leftctrl z -leftctrl enter");
        assertEquals(new Point(145, 10), harness.target());
    }

    /** other-mode has other-register as its field: it finds baz. */
    @Test
    void savePutsTheTextOfTheFieldIntoTheRegister() throws IOException {
        MousemasterHarness harness = open("search-mode.save.other-register=+f6");
        harness.keys("b a z f6 f9 enter");
        assertEquals(new Point(145, 10), harness.target());
    }

    /** f5 opens the text under f5, and save puts baz there: the next open of f5 gets baz. */
    /** In other-mode, f5 converts the text that the open and the save of f5 put under f5. */
    @Test
    void aConversionChangesTheTextOfARegister() throws IOException {
        MousemasterHarness harness = open("key-register.isolation=combo-completing-key",
                "search-mode.open.key-register=+f5", "search-mode.save.key-register=+f6",
                "other-register.text=abc 9", "other-mode.uppercase.key-register=+f5",
                "other-mode.uppercase.other-register=+f7",
                "other-mode.increment-number.other-register=+f8");
        harness.keys("f5 b a z f6 f9 f5 f7 f8");
        assertEquals("BAZ", harness.registerText("key-register", Key.ofName("f5")));
        assertEquals("ABC 10", harness.registerText("other-register", null));
    }

    @Test
    void saveOfARegisterWithComboCompletingKeyIsolationWritesUnderTheKeyOfTheOpen()
            throws IOException {
        MousemasterHarness harness = open("key-register.isolation=combo-completing-key",
                "search-mode.open.key-register=+f5", "search-mode.save.key-register=+f6",
                "search-mode.clear.field=+f7");
        harness.keys("f5 b a z f6 f7 f5 enter");
        assertEquals(new Point(145, 10), harness.target());
    }

    /** The field of search-mode is empty: other-register keeps baz, which other-mode finds. */
    @Test
    void saveOfAnEmptyFieldLeavesTheRegister() throws IOException {
        MousemasterHarness harness = open("other-register.text=baz",
                "search-mode.save.other-register=+f6");
        harness.keys("f6 f9 enter");
        assertEquals(new Point(145, 10), harness.target());
    }

    /** The open of f5 ends with the switch to other-mode: its save writes nothing, and the next
     *  open of f5 gets an empty text, which finds nothing. */
    @Test
    void anOpenEndsWhenTheFieldRegisterChanges() throws IOException {
        MousemasterHarness harness = open("key-register.isolation=combo-completing-key",
                "search-mode.open.key-register=+f5", "other-mode.save.key-register=+f6",
                "other-mode.to.search-mode=+f8");
        harness.keys("f5 f9 b a z f6 f8 f5 enter");
        assertEquals(new Point(5, 10), harness.target());
    }

    /** bar goes into other-register, and the paste takes baz from the clipboard. */
    @Test
    void theCopyDestinationIsNotThePasteSource() throws IOException {
        MousemasterHarness harness = open(
                "search-mode.set-copy-destination-to.other-register=+f5",
                "search-mode.copy.field=_{leftctrl} +c",
                "search-mode.clear.field=+f6",
                "search-mode.paste.field=_{leftctrl} +v");
        harness.setClipboardText("baz");
        harness.keys("b a r f5 +leftctrl c -leftctrl f6 +leftctrl v -leftctrl enter");
        assertEquals(new Point(145, 10), harness.target());
    }

    @Test
    void theClipboardIsNotTheRegisterOfAFieldOrOfAPattern() {
        for (String line : List.of("search-mode.field-register=clipboard-register",
                "search-pattern.register=clipboard-register"))
            assertThrows(IllegalArgumentException.class, () -> ConfigurationParser.parse(
                    List.of("idle-mode.to.search-mode=+f1", line),
                    KeyboardLayout.keyboardLayoutFromName("00000409")));
    }

    /** The range az goes into search-register, the register of the field: b before it is baz. */
    @Test
    void aCopyIntoTheRegisterOfTheFieldPutsItsTextInTheField() throws IOException {
        MousemasterHarness harness = open(
                "search-mode.field-range-enabled=false | _{shift} -> true",
                "search-mode.move-caret-to.previous-character=+leftarrow",
                "search-mode.set-copy-destination-to.search-register=+f5",
                "search-mode.copy.field=+f5");
        harness.keys("b a z +leftshift leftarrow leftarrow -leftshift f5 leftarrow leftarrow b "
                     + "enter");
        assertEquals(new Point(145, 10), harness.target());
    }

    /** ba matches bar and baz, and not Bar. */
    @Test
    void aLayerOnTheMatchesShowsOnEachMatch() throws IOException {
        MousemasterHarness harness = open("search-mode.matches-indicator.shape=rectangle",
                "search-mode.matches-indicator.area=matches");
        harness.keys("b a");
        assertEquals(List.of(new Rectangle(40, 0, 20, 20), new Rectangle(130, 0, 20, 20)),
                drawnRectangles(harness, "matches-indicator"));
    }

    /** bb matches the b of bar and the b of baz, and not the B of Bar. */
    @Test
    void aLayerShowsOnAWordStartsMatchOrOnItsFragmentsOrOnItsGaps() throws IOException {
        Map<String, List<Rectangle>> cellsByArea = Map.of(
                "matches", List.of(new Rectangle(40, 0, 100, 20)),
                "target-match", List.of(new Rectangle(40, 0, 100, 20)),
                "match-fragments",
                List.of(new Rectangle(40, 0, 10, 20), new Rectangle(130, 0, 10, 20)),
                "target-match-fragments",
                List.of(new Rectangle(40, 0, 10, 20), new Rectangle(130, 0, 10, 20)),
                "match-gaps", List.of(new Rectangle(50, 0, 80, 20)));
        List<String> properties = new ArrayList<>(List.of("search-pattern.syntax=word-starts"));
        for (String area : cellsByArea.keySet()) {
            properties.add("search-mode." + area + "-indicator.shape=rectangle");
            properties.add("search-mode." + area + "-indicator.area=" + area);
        }
        MousemasterHarness harness = open(properties.toArray(String[]::new));
        harness.keys("b b");
        assertEquals(List.of(), drawnRectangles(harness, "target-match-fragments-indicator"));
        harness.keys("enter");
        for (String area : cellsByArea.keySet())
            assertEquals(cellsByArea.get(area), drawnRectangles(harness, area + "-indicator"),
                    area);
    }

    @Test
    void aLayerOnTheTargetMatchShowsOnTheMatchThatTheTargetIsIn() throws IOException {
        MousemasterHarness harness = open("search-mode.target-match-indicator.shape=rectangle",
                "search-mode.target-match-indicator.area=target-match");
        harness.keys("b a");
        assertEquals(List.of(), drawnRectangles(harness, "target-match-indicator"));
        harness.keys("enter");
        assertEquals(List.of(new Rectangle(40, 0, 20, 20)),
                drawnRectangles(harness, "target-match-indicator"));
    }

    @Test
    void matchindexAndMatchcountShowTheTargetMatchAndTheNumberOfMatches() throws IOException {
        MousemasterHarness harness = open("search-register.text=ba",
                "search-mode.indicator.text={matchindex}/{matchcount}");
        assertEquals("-/2", harness.drawnIndicator().layerByName().get("indicator").text());
        harness.keys("enter");
        assertEquals("1/2", harness.drawnIndicator().layerByName().get("indicator").text());
        harness.keys("enter");
        assertEquals("2/2", harness.drawnIndicator().layerByName().get("indicator").text());
    }

    /** With the hotspot at the left edge of its cell, the second o touches the first one. */
    @Test
    void matchindexIsTheIndexOfTheMatchThatTheTargetIsIn() throws IOException {
        MousemasterHarness harness = open("search-mode.hotspots.cell-x-percent=0",
                "search-mode.indicator.text={matchindex}/{matchcount}");
        harness.keys("o enter enter");
        assertEquals("2/2", harness.drawnIndicator().layerByName().get("indicator").text());
    }

    /** Counted from the current target, the second key would skip the ba of bar. */
    @Test
    void targetFollowsNextMatchCountsFromTheTargetAtTheModeStart() throws IOException {
        MousemasterHarness harness = open("search-mode.target.follows=next-match",
                "search-pattern.cell-x-percent=0");
        harness.keys("b");
        assertEquals(new Point(45, 10), harness.target());
        harness.keys("a");
        assertEquals(new Point(45, 10), harness.target());
    }

    /** The hints stay those of the text: only the matches change. */
    @Test
    void targetFollowsNextMatchWithoutHintsOnTheMatches() throws IOException {
        MousemasterHarness harness = open("search-mode.target.follows=next-match",
                "search-mode.overlay.filter=none");
        harness.keys("b");
        assertEquals(new Point(45, 10), harness.target());
    }

    /** The cycle of z does not move the start point: ba then counts from the mode start. */
    @Test
    void aCycleOfAnotherPatternKeepsTheStartPointOfTargetFollows() throws IOException {
        MousemasterHarness harness = open("search-mode.target.follows=next-match",
                "other-register.text=z", "other-pattern.cycle-wrap-enabled=true",
                "search-mode.cycle-previous.other-pattern=+f8");
        harness.keys("b f8");
        assertEquals(new Point(155, 10), harness.target());
        harness.keys("a");
        assertEquals(new Point(55, 10), harness.target());
    }

    @Test
    void targetFollowsNextMatchPutsTheTargetBackWithoutAMatch() throws IOException {
        MousemasterHarness harness = open("search-mode.target.follows=next-match");
        harness.keys("b a q");
        assertEquals(new Point(5, 10), harness.target());
    }

    @Test
    void targetFollowsPreviousMatchGoesToTheMatchBeforeTheTarget() throws IOException {
        MousemasterHarness harness = open("search-mode.target.follows=previous-match",
                "search-pattern.cycle-wrap-enabled=true");
        harness.keys("b a");
        assertEquals(new Point(145, 10), harness.target());
    }

    @Test
    void aModeWithAnotherMatchPatternCountsItsOwnMatches() throws IOException {
        MousemasterHarness harness = open("other-register.text=x",
                "other-mode.indicator.text={matchcount}");
        harness.keys("b a f9");
        assertEquals("1", harness.drawnIndicator().layerByName().get("indicator").text());
    }

    @Test
    void isnomatchIsPressedWhileTheTextMatchesNothing() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("b");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_NO_MATCH));
        harness.keys("q");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_NO_MATCH));
    }

    @Test
    void ismatchpatternemptyIsPressedWhileTheModeHasNoTextToMatch() throws IOException {
        MousemasterHarness harness = open("search-mode.clear.field=+f2",
                "search-mode.to.idle-mode=+esc");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_MATCH_PATTERN_EMPTY));
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_NO_MATCH));
        harness.keys("b");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_MATCH_PATTERN_EMPTY));
        harness.keys("f2");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_MATCH_PATTERN_EMPTY));
        harness.keys("esc");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_MATCH_PATTERN_EMPTY));
    }

    @Test
    void isfieldemptyIsPressedWhileTheFieldHasNoText() throws IOException {
        MousemasterHarness harness = open(
                "search-mode.delete-field-to.previous-character=+backspace",
                "search-mode.to.idle-mode=_{isfieldempty} +backspace");
        harness.keys("b a backspace backspace");
        assertEquals("search-mode", harness.modeName());
        harness.keys("backspace");
        assertEquals("idle-mode", harness.modeName());
    }

    @Test
    void isfieldemptyIsReleasedInAModeWithoutAField() throws IOException {
        MousemasterHarness harness = open("search-mode.to.idle-mode=+esc");
        harness.keys("esc");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_FIELD_EMPTY));
    }

    /** As in a text field, the line shows for the first half of each blink, from the last
     *  change of the field. */
    @Test
    void theCaretLineBlinksAndShowsAgainWhenTheFieldChanges() throws IOException {
        MousemasterHarness harness = open("search-mode.indicator.text={fieldtext}",
                "search-mode.indicator.text-caret-width=1");
        harness.setCaretFlashTime(Duration.ofMillis(1000));
        harness.keys("b a");
        assertEquals(1, caretWidth(harness));
        harness.keys("wait-600");
        assertEquals(0, caretWidth(harness));
        harness.keys("r");
        assertEquals(1, caretWidth(harness));
        harness.keys("wait-1100");
        assertEquals(1, caretWidth(harness));
    }

    private static int caretWidth(MousemasterHarness harness) {
        return harness.drawnIndicator().layerByName().get("indicator").textCaretWidth();
    }

    /** The caret is on a, at the start of the range. */
    @Test
    void fieldtextMarksTheRangeAndTheCharacterAfterTheCaret() throws IOException {
        MousemasterHarness harness = open("search-mode.indicator.text={fieldtext}",
                "search-mode.field-range-enabled=false | _{shift} -> true",
                "search-mode.move-caret-to.previous-character=+leftarrow");
        harness.keys("b a r +leftshift leftarrow leftarrow -leftshift");
        assertEquals("<span class=field>"
                     + "b<span class=range><span id=caret>a</span>r</span></span>",
                harness.drawnIndicator().layerByName().get("indicator").text());
    }

    /** The caret is on a, after the range. */
    @Test
    void fieldtextEndsTheRangeBeforeTheCaret() throws IOException {
        MousemasterHarness harness = open("search-mode.indicator.text={fieldtext}",
                "search-mode.field-range-enabled=false | _{shift} -> true",
                "search-mode.move-caret-to.previous-character=+leftarrow",
                "search-mode.move-caret-to.next-character=+rightarrow");
        harness.keys("b a r leftarrow leftarrow leftarrow +leftshift rightarrow -leftshift");
        assertEquals("<span class=field>"
                     + "<span class=range>b</span><span id=caret>a</span>r</span>",
                harness.drawnIndicator().layerByName().get("indicator").text());
    }

    @Test
    void theCaretGoesToEachPointOfAWord() throws IOException {
        MousemasterHarness harness = open("search-mode.copy.field=_{leftctrl} +c",
                "search-mode.move-caret-to.line-start=+home",
                "search-mode.move-caret-to.previous-word-end=+f2",
                "search-mode.move-caret-to.word-start=+f3",
                "search-mode.move-caret-to.word-end=+f4",
                "search-mode.move-caret-to.next-word-end=+f5");
        harness.keys("f o o space b a r space b a z f2 x f3 y f4 z home f5 w "
                     + "+leftctrl c -leftctrl");
        assertEquals("foow ybarxz baz", harness.clipboardText());
    }

    @Test
    void aDeleteGoesToEachPointOfAWord() throws IOException {
        MousemasterHarness harness = open("search-mode.copy.field=_{leftctrl} +c",
                "search-mode.move-caret-to.line-start=+home",
                "search-mode.move-caret-to.previous-character=+leftarrow",
                "search-mode.delete-field-to.previous-word-end=+f2",
                "search-mode.delete-field-to.word-start=+f3",
                "search-mode.delete-field-to.word-end=+f4",
                "search-mode.delete-field-to.next-word-end=+f5");
        harness.keys("f o o space b a r space b a z f2 leftarrow f3 f4 home f5 "
                     + "+leftctrl c -leftctrl");
        assertEquals(" ", harness.clipboardText());
    }

    /** The second move goes one word: the first move removed the multiplier. */
    @Test
    void aMoveOfTheCaretTakesTheMultiplier() throws IOException {
        MousemasterHarness harness = open("search-mode.copy.field=_{leftctrl} +c",
                "search-mode.write.multiplier=_{leftctrl} +2",
                "search-mode.move-caret-to.previous-word-start=+f2");
        harness.keys("f o o space b a r space b a z +leftctrl 2 -leftctrl f2 x f2 y "
                     + "+leftctrl c -leftctrl");
        assertEquals("foo yxbar baz", harness.clipboardText());
    }

    @Test
    void aMoveOfTheCaretOnTheKeyOfClearMultiplierDoesNotTakeTheMultiplier() throws IOException {
        MousemasterHarness harness = open("search-mode.copy.field=_{leftctrl} +c",
                "search-mode.write.multiplier=_{leftctrl} +2",
                "search-mode.clear.multiplier=+f2",
                "search-mode.move-caret-to.previous-word-start=+f2");
        harness.keys("f o o space b a r space b a z +leftctrl 2 -leftctrl f2 x "
                     + "+leftctrl c -leftctrl");
        assertEquals("foo bar xbaz", harness.clipboardText());
    }

    /** Each write after a move is an undo step: a, then ba, then cba. */
    @Test
    void undoAndRedoTakeTheMultiplier() throws IOException {
        MousemasterHarness harness = open("search-mode.copy.field=_{leftctrl} +c",
                "search-mode.write.multiplier=_{leftctrl} +2",
                "search-mode.move-caret-to.previous-character=+leftarrow",
                "search-mode.undo.field=+f2",
                "search-mode.redo.field=+f3");
        harness.keys("a leftarrow b leftarrow c +leftctrl 2 -leftctrl f2 +leftctrl c -leftctrl");
        assertEquals("a", harness.clipboardText());
        harness.keys("+leftctrl 2 -leftctrl f3 +leftctrl c -leftctrl");
        assertEquals("cba", harness.clipboardText());
    }

    @Test
    void aCycleOfAFieldHistoryTakesTheMultiplier() throws IOException {
        MousemasterHarness harness = open("search-mode.copy.field=_{leftctrl} +c",
                "search-mode.write.multiplier=_{leftctrl} +2",
                "search-mode.save.search-field-history=+f3",
                "search-mode.clear.field=+f2",
                "search-mode.cycle-previous.search-field-history=+uparrow",
                "search-mode.cycle-next-completion.search-field-history=+downarrow");
        harness.keys("f o o f3 f2 b a r f3 f2 b a z f3 f2 "
                     + "+leftctrl 2 -leftctrl uparrow +leftctrl c -leftctrl");
        assertEquals("bar", harness.clipboardText());
        harness.keys("f2 b +leftctrl 2 -leftctrl downarrow +leftctrl c -leftctrl");
        assertEquals("baz", harness.clipboardText());
    }

    @Test
    void fieldtextMarksOnlyTheCaretWithoutARange() throws IOException {
        MousemasterHarness harness = open("search-mode.indicator.text={fieldtext}",
                "search-mode.move-caret-to.previous-character=+leftarrow");
        harness.keys("b a r leftarrow");
        assertEquals("<span class=field>"
                     + "ba<span id=caret>r</span></span>",
                harness.drawnIndicator().layerByName().get("indicator").text());
    }

    /** On us-qwerty, Shift+comma types <. */
    @Test
    void fieldtextShowsEachCharacterAsTextAndTheCaretAfterTheLastOne() throws IOException {
        MousemasterHarness harness = open("search-mode.indicator.text={fieldtext}");
        harness.keys("+leftshift , -leftshift space");
        assertEquals("<span class=field>"
                     + "&lt;&nbsp;<span id=caret>&nbsp;</span></span>",
                harness.drawnIndicator().layerByName().get("indicator").text());
    }

    @Test
    void fieldtextIsEmptyInAModeWithoutAField() throws IOException {
        MousemasterHarness harness = open("search-mode.to.idle-mode=+esc",
                "idle-mode.indicator.text=x{fieldtext}");
        harness.keys("b a r esc");
        assertEquals("x", harness.drawnIndicator().layerByName().get("indicator").text());
    }

    /**
     * The jump of vim: the letters write and select. An empty text gives no labels, so b writes.
     * After "ba", r and z continue matches, so no label starts with them, and z writes. "baz"
     * has one match, its label is b, and b selects it.
     */
    @Test
    void aKeyThatWritesSelectsOnlyWhenALabelContinuesWithIt() throws IOException {
        MousemasterHarness harness = open("search-mode.overlay.selection-keys=b z r s d");
        harness.keys("b a z b");
        assertEquals(new Point(145, 10), harness.target());
    }

    /** "baz" has one match, and its label is B. */
    @Test
    void aKeyPressedWithShiftSelectsWhenALabelContinuesWithItsUppercaseSelectionKey()
            throws IOException {
        MousemasterHarness harness = open("search-mode.overlay.selection-keys=B z r s d");
        harness.keys("b a z +leftshift b");
        assertEquals(new Point(145, 10), harness.target());
    }

    /** The second match of "ba" is in baz. The first move takes the multiplier. */
    @Test
    void moveToFirstHintMovesTheMouseToTheNthHint() throws IOException {
        MousemasterHarness harness = open("key-alias.digit=0 1 2 3 4 5 6 7 8 9",
                "search-mode.write.multiplier=_{leftctrl} +digit",
                "search-mode.mouse.follows=none",
                "search-mode.move-to.first-hint=+f2");
        harness.keys("b a +leftctrl 2 -leftctrl f2");
        assertEquals(new Point(145, 10), harness.mouse());
        harness.keys("f2");
        assertEquals(new Point(55, 10), harness.mouse());
    }

    @Test
    void aMacroWritesTheCharacterOfTheKeyThatStartedItAfterATap() throws IOException {
        MousemasterHarness harness = open("virtual-key.tapped=released",
                "search-mode.write.field=none",
                "search-mode.macro.write=+characterkey -> tapped @write.field",
                "search-mode.noop.tapped=+tapped");
        harness.keys("b a z enter");
        assertEquals(new Point(145, 10), harness.target());
    }

    /** f of vim writes the character and goes to its match on one key. */
    @Test
    void aKeyThatWritesAndCyclesCyclesThroughTheMatchesOfTheNewText() throws IOException {
        MousemasterHarness harness = open("search-mode.cycle-next.search-pattern=+characterkey");
        harness.keys("b");
        assertEquals(new Point(45, 10), harness.target());
    }

}
