package mousemaster;

import mousemaster.RecognizedText.TextObject;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The keys of _vim-field-keys-mode, the field keys of the vim mode. Ctrl+A then Ctrl+C copies all
 * the text of the field.
 */
class FieldKeysTest {

    private static MousemasterHarness open(String... lines) throws IOException {
        Path configurationPath = Files.createTempFile("field-keys", ".properties");
        Files.writeString(configurationPath,
                Files.readString(Path.of("src/test/resources/vim-only.properties")) + """

                idle-mode.to.search-mode=+f1
                search-mode=_vim-field-keys-mode
                search-mode.field-register=search-register
                """ + String.join("\n", lines) + "\n");
        MousemasterHarness harness = new MousemasterHarness(configurationPath, List.of());
        harness.keys("f1");
        harness.ranCommands().clear();
        harness.passedKeyEvents().clear();
        return harness;
    }

    private static String fieldText(MousemasterHarness harness) {
        harness.keys("+leftctrl a c -leftctrl");
        return harness.clipboardText();
    }

    /** On the Windows de-qwertz, 00000407, AltGr+Q types @. */
    @Test
    void eachKeyThatTypesWritesItsCharacterWithShiftOrAltGr() throws IOException {
        MousemasterHarness harness = open("forced-active-keyboard-layout=00000407");
        harness.keys("+leftshift f -leftshift o o +rightalt q -rightalt");
        assertEquals("Foo@", fieldText(harness));
    }

    @Test
    void aMoveWithShiftMakesARangeThatAWriteReplaces() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("f o o +leftshift home -leftshift x");
        assertEquals("x", fieldText(harness));
    }

    @Test
    void backspaceAndDelRemoveACharacter() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("f o o b leftarrow leftarrow backspace del");
        assertEquals("fb", fieldText(harness));
    }

    @Test
    void ctrlBackspaceAndCtrlWRemoveTheWordBeforeTheCaret() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("f o o space b a r space b a z +leftctrl backspace w -leftctrl");
        assertEquals("foo ", fieldText(harness));
    }

    @Test
    void ctrlDelRemovesTheTextUpToTheNextWord() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("f o o space b a r home +leftctrl del -leftctrl");
        assertEquals("bar", fieldText(harness));
    }

    @Test
    void ctrlURemovesTheTextBeforeTheCaret() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("f o o b a r leftarrow +leftctrl u -leftctrl");
        assertEquals("r", fieldText(harness));
    }

    @Test
    void leftarrowAndRightarrowMoveTheCaretByACharacter() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("f o o leftarrow leftarrow x rightarrow y");
        assertEquals("fxoyo", fieldText(harness));
    }

    @Test
    void ctrlAndAnArrowMoveTheCaretToTheStartOfAWord() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("f o o space b a r +leftctrl leftarrow -leftctrl x home "
                     + "+leftctrl rightarrow -leftctrl y");
        assertEquals("foo yxbar", fieldText(harness));
    }

    @Test
    void homeEndCtrlBAndCtrlEMoveTheCaretToTheStartAndTheEnd() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("f o o home x end y +leftctrl b -leftctrl z +leftctrl e -leftctrl w");
        assertEquals("zxfooyw", fieldText(harness));
    }

    @Test
    void ctrlAMakesAllTheTextTheRange() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("f o o leftarrow +leftctrl a -leftctrl x");
        assertEquals("x", fieldText(harness));
    }

    @Test
    void ctrlCCopiesTheRange() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("f o o b a r +leftshift leftarrow -leftshift +leftctrl c -leftctrl");
        assertEquals("r", harness.clipboardText());
    }

    @Test
    void ctrlXCutsTheRangeAndCtrlVPastesIt() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("f o o b a r +leftshift leftarrow leftarrow leftarrow -leftshift "
                     + "+leftctrl x -leftctrl home +leftctrl v -leftctrl");
        assertEquals("barfoo", fieldText(harness));
    }

    /** The v of Ctrl+V writes nothing: the field gets the clipboard two times. */
    @Test
    void ctrlVPastesAndWritesNothing() throws IOException {
        MousemasterHarness harness = open();
        harness.setClipboardText("ab");
        harness.keys("+leftctrl v v -leftctrl");
        assertEquals("abab", fieldText(harness));
    }

    @Test
    void ctrlZUndoesAndCtrlYRedoes() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("f o o +leftctrl z -leftctrl b a r +leftctrl z y -leftctrl");
        assertEquals("bar", fieldText(harness));
    }

    /** The harness gives an OS delay of 500 ms and an OS interval of 100 ms. */
    @Test
    void aHeldBackspaceRemovesACharacterAtEachRepeat() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("f o o b a r +backspace wait-750 -backspace");
        assertEquals("fo", fieldText(harness));
    }

    /** With Ctrl, Left is another key, with Shift or not, and even after a first Left. */
    @Test
    void ctrlAndLeftRunOnlyTheMoveByAWord() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("leftarrow +leftshift leftarrow -leftshift");
        Command previousCharacter =
                new Command.MoveCaretToPreviousObjectStart(TextObject.CHARACTER);
        assertEquals(List.of(previousCharacter, previousCharacter), harness.ranCommands());
        harness.ranCommands().clear();
        harness.keys("+leftctrl leftarrow leftarrow +leftshift leftarrow -leftshift -leftctrl");
        Command previousWordStart = new Command.MoveCaretToPreviousObjectStart(TextObject.WORD);
        assertEquals(List.of(previousWordStart, previousWordStart, previousWordStart),
                harness.ranCommands());
    }

    @Test
    void backspaceInAnEmptyFieldDoesNotReachTheApp() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("backspace");
        assertEquals(List.of(), harness.passedKeyEvents());
    }

    @Test
    void theAppGetsNoShiftCtrlOrAltGr() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("+leftshift a -leftshift +leftctrl a -leftctrl +rightalt -rightalt");
        assertEquals(List.of(), harness.passedKeyEvents());
    }

    /** The keys of a macOS text field: Cmd is leftwin, and Option is leftalt. */
    @Nested
    @EnabledOnOs(OS.MAC)
    class OnMacos {

        /** On U.S., Option+2 types ™, and Option+E is the dead key of é. */
        @Test
        void optionWritesTheCharacterOfTheLayout() throws IOException {
            MousemasterHarness harness = open();
            harness.keys("+leftalt 2 e -leftalt e");
            assertEquals("™é", fieldText(harness));
        }

        @Test
        void optionBackspaceRemovesTheWordBeforeTheCaret() throws IOException {
            MousemasterHarness harness = open();
            harness.keys("f o o space b a r +leftalt backspace -leftalt");
            assertEquals("foo ", fieldText(harness));
        }

        @Test
        void optionDelRemovesTheWordAfterTheCaret() throws IOException {
            MousemasterHarness harness = open();
            harness.keys("f o o space b a r home +leftalt del -leftalt");
            assertEquals(" bar", fieldText(harness));
        }

        @Test
        void cmdBackspaceRemovesTheTextBeforeTheCaret() throws IOException {
            MousemasterHarness harness = open();
            harness.keys("f o o b a r leftarrow +leftwin backspace -leftwin");
            assertEquals("r", fieldText(harness));
        }

        @Test
        void optionAndAnArrowMoveTheCaretToTheStartOrTheEndOfAWord() throws IOException {
            MousemasterHarness harness = open();
            harness.keys("f o o space b a r +leftalt leftarrow -leftalt x home "
                         + "+leftalt rightarrow -leftalt y");
            assertEquals("fooy xbar", fieldText(harness));
        }

        @Test
        void cmdAndAnArrowMoveTheCaretToTheStartAndTheEnd() throws IOException {
            MousemasterHarness harness = open();
            harness.keys("f o o +leftwin leftarrow -leftwin x +leftwin rightarrow -leftwin y");
            assertEquals("xfooy", fieldText(harness));
        }

        @Test
        void cmdAMakesAllTheTextTheRange() throws IOException {
            MousemasterHarness harness = open();
            harness.keys("f o o leftarrow +leftwin a -leftwin x");
            assertEquals("x", fieldText(harness));
        }

        @Test
        void cmdCCopiesTheRange() throws IOException {
            MousemasterHarness harness = open();
            harness.keys("f o o b a r +leftshift leftarrow -leftshift +leftwin c -leftwin");
            assertEquals("r", harness.clipboardText());
        }

        @Test
        void cmdXCutsTheRangeAndCmdVPastesIt() throws IOException {
            MousemasterHarness harness = open();
            harness.keys("f o o b a r +leftshift leftarrow leftarrow leftarrow -leftshift "
                         + "+leftwin x -leftwin home +leftwin v -leftwin");
            assertEquals("barfoo", fieldText(harness));
        }

        /** The v of Cmd+V writes nothing: the field gets the clipboard two times. */
        @Test
        void cmdVPastesAndWritesNothing() throws IOException {
            MousemasterHarness harness = open();
            harness.setClipboardText("ab");
            harness.keys("+leftwin v v -leftwin");
            assertEquals("abab", fieldText(harness));
        }

        /** Shift+Cmd+Z redoes and does not undo: an undo step is left. */
        @Test
        void cmdZUndoesAndShiftCmdZRedoes() throws IOException {
            MousemasterHarness harness = open();
            harness.keys("f o o +leftwin a -leftwin x +leftwin z -leftwin");
            assertEquals("foo", fieldText(harness));
            harness.keys("+leftwin +leftshift z -leftshift -leftwin");
            assertEquals("x", fieldText(harness));
        }

        @Test
        void theAppGetsNoCmdOrOption() throws IOException {
            MousemasterHarness harness = open();
            harness.keys("+leftwin a -leftwin +leftalt leftarrow -leftalt");
            assertEquals(List.of(), harness.passedKeyEvents());
        }
    }
}
