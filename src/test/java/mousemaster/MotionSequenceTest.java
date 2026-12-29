package mousemaster;

import mousemaster.command.Command;
import mousemaster.hint.Hint;
import mousemaster.hint.HintMesh;
import mousemaster.indicator.IndicatorConfiguration;
import mousemaster.indicator.IndicatorLayerConfiguration;
import mousemaster.indicator.IndicatorPosition;
import mousemaster.keyboard.BuiltInVirtualKey;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyEvent;
import mousemaster.ocr.OcrEngine;
import mousemaster.ocr.TextBlock;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import mousemaster.style.Color;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static mousemaster.command.Command.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The keys of the vim mode, from a character of fixed lines of text. The expected characters are
 * the characters that src/test/vim-oracle.sh gets from vim 9.2. A gap between two words is one
 * blank, where vim has a character for each space.
 */
class MotionSequenceTest {

    private static final String regularExpressionSearch =
            "virtual-key.vimwordstartssearch=released";
    private static final String screenScan = "virtual-key.vimscreenarea=pressed";
    private static final String accurateOcr = "virtual-key.vimfastocr=released";
    private static final List<String> matchLayerNames =
            List.of("match-gaps-indicator", "match-fragments-indicator", "target-match-indicator",
                    "target-match-fragments-indicator");
    private static final List<String> prose = List.of(
            "The quick brown fox jumps over the lazy dog.",
            "It was the best of times, it was the worst",
            "of times.",
            "A short line sits between two long lines here.");
    private static final List<String> code = List.of(
            "total = sum(a, b) + foo_bar.baz();",
            "if (total > 10) return;");
    private static final List<String> words = List.of(
            "A short line sits between two long lines here.",
            "The café and the cafés, a café.",
            "x.y = a.b(x.y);");
    private static final List<String> wide = List.of(
            "ab中cd ef",
            "abcdefgh");
    private static final List<String> brackets = List.of(
            "if (a(b) && c) {",
            "    call(x, [y, z]);",
            "}");
    /** Braces in the first column, braces after an indentation, and an empty line. */
    private static final List<String> sections = List.of(
            "int a(void)",
            "{",
            "    if (x)",
            "    {",
            "        y();",
            "    }",
            "    return 0;",
            "}",
            "",
            "int b(void)",
            "{",
            "    return 1;",
            "}",
            "int c;");
    private static final List<String> paragraphs = List.of(
            "First line of one.",
            "Second line here.",
            "",
            "Next paragraph starts.",
            "Its last line.",
            "",
            "Final words.");
    private static final List<String> sentences = List.of(
            "Hi there. This is fine! Is it? Yes.",
            "One more line.",
            "A sentence that goes",
            "over two lines. End");
    private static final List<String> blanks = List.of(
            "a  b    c",
            "x");
    private static final List<String> numberedLines =
            IntStream.rangeClosed(1, 15).mapToObj(number -> "line " + number).toList();
    private static final List<TextBlock> twoColumns = List.of(
            MousemasterHarness.block(0, 0, "cat one", "dog two", "cat three"),
            MousemasterHarness.block(400, 0, "dog four", "cat five", "dog six"));

    @Test
    void ctrlShiftVPutsTheTargetOnTheCharacterNearestToTheMouse() throws IOException {
        MousemasterHarness harness = openBlocks(List.of(block(prose)), 33, 10);
        harness.keys("l");
        assertEquals(middle(prose, 0, 4), harness.target());
        harness = openBlocks(List.of(block(prose)), 33, 10);
        harness.keys("g h");
        assertEquals(middle(prose, 0, 3), harness.mouse());
    }

    @Test
    void hAndLGoToTheCharacterBeforeAndAfter() throws IOException {
        assertEquals(middle(prose, 0, 1), targetAfter(prose, 0, 0, "l"));
        assertEquals(middle(prose, 0, 0), targetAfter(prose, 0, 1, "h"));
        assertEquals(middle(prose, 0, 1), targetAfter(prose, 0, 0, "rightarrow"));
        assertEquals(middle(prose, 0, 0), targetAfter(prose, 0, 1, "leftarrow"));
        assertEquals(middle(wide, 0, 3), targetAfter(wide, 0, 1, "l l"));
        assertEquals(middle(wide, 0, 2), targetAfter(wide, 0, 4, "h h"));
    }

    @Test
    void hAndLStopOnTheBlankBetweenTwoWords() throws IOException {
        assertEquals(middle(prose, 0, 3), targetAfter(prose, 0, 2, "l"));
        assertEquals(middle(prose, 0, 3), targetAfter(prose, 0, 4, "h"));
    }

    @Test
    void lAtTheEndOfALineAndHAtItsStartDoNotMoveAndPressIsmovefailedUntilTheNextKeyEvent()
            throws IOException {
        MousemasterHarness harness = open(prose, 0, 43);
        harness.keys("+l");
        assertEquals(middle(prose, 0, 43), harness.target());
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_COMMAND_FAILED));
        harness.keys("-l");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_COMMAND_FAILED));
        harness = open(prose, 1, 0);
        harness.keys("+h");
        assertEquals(middle(prose, 1, 0), harness.target());
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_COMMAND_FAILED));
    }

    @Test
    void jAndKKeepTheColumnAcrossAShortLine() throws IOException {
        assertEquals(middle(prose, 1, 4), targetAfter(prose, 0, 4, "j"));
        assertEquals(middle(prose, 2, 8), targetAfter(prose, 1, 27, "j"));
        assertEquals(middle(prose, 3, 27), targetAfter(prose, 1, 27, "j j"));
        assertEquals(middle(prose, 2, 8), targetAfter(prose, 3, 27, "k"));
        assertEquals(middle(prose, 1, 27), targetAfter(prose, 3, 27, "k k"));
        assertEquals(middle(prose, 3, 27), targetAfter(prose, 1, 27, "downarrow downarrow"));
        assertEquals(middle(prose, 1, 27), targetAfter(prose, 3, 27, "uparrow uparrow"));
        assertEquals(middle(wide, 1, 2), targetAfter(wide, 0, 2, "j"));
        assertEquals(middle(wide, 0, 2), targetAfter(wide, 1, 2, "k"));
        assertEquals(middle(wide, 0, 2), targetAfter(wide, 1, 3, "k"));
    }

    @Test
    void jAndKAfterDollarGoToTheEndOfTheLine() throws IOException {
        assertEquals(middle(prose, 3, 45), targetAfter(prose, 2, 0, "$ j"));
        assertEquals(middle(prose, 2, 8), targetAfter(prose, 0, 0, "$ j j"));
        assertEquals(middle(prose, 0, 43), targetAfter(prose, 2, 0, "end k k"));
    }

    @Test
    void jAtTheLastLineAndKAtTheFirstDoNotMove() throws IOException {
        assertEquals(middle(prose, 3, 27), targetAfter(prose, 3, 27, "j"));
        assertEquals(middle(prose, 0, 0), targetAfter(prose, 0, 0, "k"));
    }

    @Test
    void ctrlJGoesDownAndCtrlPGoesUp() throws IOException {
        assertEquals(middle(prose, 3, 27), targetAfter(prose, 1, 27, "+leftctrl j j -leftctrl"));
        assertEquals(middle(prose, 1, 27), targetAfter(prose, 3, 27, "+leftctrl p p -leftctrl"));
    }

    /** The block on the right comes after the block on the left in the order of the text. */
    @Test
    void jAtTheLastLineOfAColumnScrollsAndDoesNotGoToTheColumnBeside() throws IOException {
        MousemasterHarness harness = openBlocks(
                List.of(MousemasterHarness.block(0, 0, "left one", "left two"),
                        MousemasterHarness.block(400, 0, "right one", "right two")), 5, 30);
        harness.keys("j wait-1500");
        assertEquals(new Point(5, 30), harness.target());
        assertEquals(List.of(60, 60), harness.wheelUnitCounts());
    }

    /**
     * A left column, a right column of two cards with the second one lower, and a footer under
     * the two columns. Ctrl+W puts the target on the middle of the first character of a
     * block.
     */
    private static List<TextBlock> columnsAndFooter(boolean footer) {
        List<TextBlock> blocks = new ArrayList<>(List.of(
                MousemasterHarness.block(0, 0, "left one", "left two"),
                MousemasterHarness.block(0, 100, "left three"),
                MousemasterHarness.block(300, 0, "right one"),
                MousemasterHarness.block(300, 200, "right two")));
        if (footer)
            blocks.add(MousemasterHarness.block(0, 600,
                    "a footer under the two columns, as wide as the two"));
        return blocks;
    }

    private static Point targetAfterCtrlW(boolean footer, int x, int y, String keys)
            throws IOException {
        MousemasterHarness harness = openBlocks(columnsAndFooter(footer), x, y);
        harness.keys(keys);
        return harness.target();
    }

    @Test
    void ctrlWThenHJKOrLGoesToTheNearestBlockOnThatSide() throws IOException {
        assertEquals(new Point(305, 10),
                targetAfterCtrlW(true, 5, 10, "+leftctrl w -leftctrl l"));
        assertEquals(new Point(5, 110), targetAfterCtrlW(true, 5, 10, "+leftctrl w -leftctrl j"));
        assertEquals(new Point(5, 10), targetAfterCtrlW(true, 315, 10, "+leftctrl w -leftctrl h"));
        assertEquals(new Point(5, 110), targetAfterCtrlW(true, 5, 610, "+leftctrl w -leftctrl k"));
    }

    /** The countries on the left, and the capitals on the right, one line lower. */
    private static final List<TextBlock> countriesAndCapitals = List.of(
            MousemasterHarness.block(0, 0, "France", "Spain"),
            MousemasterHarness.block(300, 20, "Paris", "Madrid"));

    @Test
    void lAtTheEndOfALineGoesToTheFirstCharacterOfTheNearestLineOfTheBlockOnTheRight()
            throws IOException {
        MousemasterHarness harness = openBlocks(countriesAndCapitals, 55, 10);
        harness.keys("l");
        assertEquals(new Point(305, 30), harness.target());
    }

    @Test
    void hAtTheStartOfALineGoesToTheLastCharacterOfTheNearestLineOfTheBlockOnTheLeft()
            throws IOException {
        MousemasterHarness harness = openBlocks(countriesAndCapitals, 305, 30);
        harness.keys("h");
        assertEquals(new Point(45, 30), harness.target());
    }

    @Test
    void aHeldLStopsAtTheEndOfTheLine() throws IOException {
        MousemasterHarness harness = openBlocks(countriesAndCapitals, 45, 10);
        harness.keys("+l wait-1500 -l");
        assertEquals(new Point(55, 10), harness.target());
    }

    @Test
    void hAndLOfASelectionGoToTheNextBlockUnlessHeld() throws IOException {
        for (String visualModeKeys : List.of("v", "+leftshift v -leftshift",
                "+leftctrl v -leftctrl")) {
            MousemasterHarness harness = openBlocks(countriesAndCapitals, 45, 10);
            harness.keys(visualModeKeys + " +l wait-1500 -l");
            assertEquals(new Point(55, 10), harness.target(), visualModeKeys);
            harness.keys("l");
            assertEquals(new Point(305, 30), harness.target(), visualModeKeys);
            harness.keys("h");
            assertEquals(new Point(45, 30), harness.target(), visualModeKeys);
        }
    }

    /** The footer is as wide as the two columns. */
    @Test
    void ctrlWThenKFromTheFooterGoesToTheBlockAboveTheTarget() throws IOException {
        assertEquals(new Point(5, 110), targetAfterCtrlW(true, 5, 610, "+leftctrl w -leftctrl k"));
        assertEquals(new Point(305, 210),
                targetAfterCtrlW(true, 305, 610, "+leftctrl w -leftctrl k"));
    }

    /** Without the footer, no block below shares columns: the second right card is the nearest. */
    @Test
    void ctrlWThenJAtTheEndOfAColumnGoesToTheFooterElseToTheNearestBlockBelow()
            throws IOException {
        assertEquals(new Point(5, 610),
                targetAfterCtrlW(true, 15, 110, "+leftctrl w -leftctrl j"));
        assertEquals(new Point(305, 210),
                targetAfterCtrlW(false, 15, 110, "+leftctrl w -leftctrl j"));
    }

    /** A menu on the right with a text below it on the left, as Ctrl+W j and k go. */
    @Test
    void jAndKGoToTheNearestBlockOnThatSideWhenNoBlockThereSharesItsColumns()
            throws IOException {
        List<TextBlock> menuAndText = List.of(MousemasterHarness.block(200, 0, "view"),
                MousemasterHarness.block(0, 60, "one", "two"));
        MousemasterHarness harness = openBlocks(menuAndText, 205, 10);
        harness.keys("j wait-1500");
        assertEquals(new Point(25, 70), harness.target());
        harness = openBlocks(menuAndText, 5, 70);
        harness.keys("k wait-1500");
        assertEquals(new Point(205, 10), harness.target());
    }

    @Test
    void ctrlWThenWOrCapitalWGoesToTheNextOrThePreviousBlockWithAWrap() throws IOException {
        assertEquals(new Point(305, 10),
                targetAfterCtrlW(true, 15, 110, "+leftctrl w -leftctrl w"));
        assertEquals(new Point(5, 10), targetAfterCtrlW(true, 5, 610, "+leftctrl w -leftctrl w"));
        assertEquals(new Point(5, 610),
                targetAfterCtrlW(true, 5, 10, "+leftctrl w -leftctrl W"));
    }

    /** As in vim, Ctrl can stay pressed for the second key. */
    @Test
    void ctrlWThenCtrlJIsCtrlWThenJ() throws IOException {
        assertEquals(new Point(5, 110), targetAfterCtrlW(true, 5, 10, "+leftctrl w j -leftctrl"));
    }

    @Test
    void aMultiplierBeforeCtrlWGoesThatManyBlocksOrAsFarAsItCan() throws IOException {
        assertEquals(new Point(5, 610),
                targetAfterCtrlW(true, 5, 10, "2 +leftctrl w -leftctrl j"));
        assertEquals(new Point(5, 610),
                targetAfterCtrlW(true, 5, 10, "3 +leftctrl w -leftctrl j"));
    }

    @Test
    void spaceAndBackspaceGoToTheNextAndThePreviousCharacterAcrossALineEnd()
            throws IOException {
        assertEquals(middle(prose, 1, 0), targetAfter(prose, 0, 43, "space"));
        assertEquals(middle(prose, 0, 43), targetAfter(prose, 1, 0, "backspace"));
        assertEquals(middle(prose, 0, 43), targetAfter(prose, 1, 0, "+leftctrl h -leftctrl"));
        assertEquals(middle(prose, 0, 0), targetAfter(prose, 0, 1, "+leftctrl h -leftctrl"));
        assertEquals(middle(prose, 0, 3), targetAfter(prose, 0, 2, "space"));
        assertEquals(middle(prose, 0, 3), targetAfter(prose, 0, 4, "backspace"));
    }

    @Test
    void spaceAtTheLastCharacterAndBackspaceAtTheFirstDoNotMove() throws IOException {
        assertEquals(middle(prose, 3, 45), targetAfter(prose, 3, 45, "space"));
        assertEquals(middle(prose, 0, 0), targetAfter(prose, 0, 0, "backspace"));
    }

    @Test
    void wGoesToTheStartOfTheNextWord() throws IOException {
        assertEquals(middle(prose, 0, 4), targetAfter(prose, 0, 0, "w"));
        assertEquals(middle(prose, 0, 43), targetAfter(prose, 0, 40, "w"));
        assertEquals(middle(prose, 1, 0), targetAfter(prose, 0, 43, "w"));
        assertEquals(middle(prose, 3, 45), targetAfter(prose, 3, 40, "w w"));
        assertEquals(middle(code, 0, 31), targetAfter(code, 0, 0, "w w w w w w w w w w w w"));
    }

    @Test
    void bGoesToTheStartOfThePreviousWord() throws IOException {
        assertEquals(middle(prose, 0, 43), targetAfter(prose, 1, 0, "b"));
        assertEquals(middle(prose, 0, 0), targetAfter(prose, 0, 0, "b"));
        assertEquals(middle(code, 1, 3), targetAfter(code, 1, 22, "b b b b b b"));
    }

    @Test
    void eGoesToTheEndOfTheWord() throws IOException {
        assertEquals(middle(prose, 0, 2), targetAfter(prose, 0, 0, "e"));
        assertEquals(middle(prose, 0, 8), targetAfter(prose, 0, 2, "e"));
        assertEquals(middle(prose, 1, 1), targetAfter(prose, 0, 43, "e"));
        assertEquals(middle(code, 0, 30), targetAfter(code, 0, 0, "e e e e e e e e e e e e"));
    }

    @Test
    void geGoesToTheEndOfThePreviousWord() throws IOException {
        assertEquals(middle(prose, 0, 2), targetAfter(prose, 0, 4, "g e"));
        assertEquals(middle(prose, 0, 43), targetAfter(prose, 1, 0, "g e"));
    }

    @Test
    void capitalWBEAndGEGoOverTheWordsThatOnlySpacesDivide() throws IOException {
        assertEquals(middle(code, 0, 6), targetAfter(code, 0, 0, "+leftshift w -leftshift"));
        assertEquals(middle(code, 0, 20),
                targetAfter(code, 0, 0, "+leftshift w w w w w -leftshift"));
        assertEquals(middle(code, 0, 15), targetAfter(code, 0, 8, "+leftshift w -leftshift"));
        assertEquals(middle(code, 1, 0), targetAfter(code, 0, 29, "+leftshift w -leftshift"));
        assertEquals(middle(prose, 3, 45), targetAfter(prose, 3, 40, "+leftshift w w -leftshift"));
        assertEquals(middle(code, 0, 20), targetAfter(code, 1, 0, "+leftshift b -leftshift"));
        assertEquals(middle(code, 1, 3), targetAfter(code, 1, 8, "+leftshift b -leftshift"));
        assertEquals(middle(code, 0, 6), targetAfter(code, 0, 8, "+leftshift b -leftshift"));
        assertEquals(middle(code, 0, 4), targetAfter(code, 0, 0, "+leftshift e -leftshift"));
        assertEquals(middle(code, 0, 13), targetAfter(code, 0, 8, "+leftshift e -leftshift"));
        assertEquals(middle(code, 1, 1), targetAfter(code, 0, 33, "+leftshift e -leftshift"));
        assertEquals(middle(code, 0, 33), targetAfter(code, 1, 0, "g +leftshift e -leftshift"));
        assertEquals(middle(code, 0, 6), targetAfter(code, 0, 12, "g +leftshift e -leftshift"));
        assertEquals(middle(code, 1, 14), targetAfter(code, 1, 22, "g +leftshift e -leftshift"));
    }

    @Test
    void shiftWithAnArrowIsWOrBAndCtrlWithAnArrowIsCapitalWOrB() throws IOException {
        assertEquals(middle(prose, 0, 10),
                targetAfter(prose, 0, 6, "+leftshift rightarrow -leftshift"));
        assertEquals(middle(prose, 0, 4),
                targetAfter(prose, 0, 6, "+leftshift leftarrow -leftshift"));
        assertEquals(middle(code, 0, 6), targetAfter(code, 0, 0, "+leftctrl rightarrow -leftctrl"));
        assertEquals(middle(code, 0, 6), targetAfter(code, 0, 8, "+leftctrl leftarrow -leftctrl"));
    }

    @Test
    void plusAndCtrlMGoToTheStartOfTheNextLineAndMinusToTheStartOfThePreviousLine()
            throws IOException {
        assertEquals(middle(prose, 2, 0), targetAfter(prose, 1, 9, "+leftshift = -leftshift"));
        assertEquals(middle(prose, 2, 0), targetAfter(prose, 1, 9, "+leftctrl m -leftctrl"));
        assertEquals(middle(prose, 3, 0), targetAfter(prose, 2, 4, "+leftshift = -leftshift"));
        assertEquals(middle(prose, 3, 10), targetAfter(prose, 3, 10, "+leftshift = -leftshift"));
        assertEquals(middle(prose, 0, 0), targetAfter(prose, 1, 9, "minus"));
        assertEquals(middle(prose, 0, 10), targetAfter(prose, 0, 10, "minus"));
    }

    @Test
    void caretUnderscoreBarG0AndGCaretGoToTheLineStartAndGUnderscoreAndGDollarToItsEnd()
            throws IOException {
        assertEquals(middle(prose, 1, 0), targetAfter(prose, 1, 9, "+leftshift 6 -leftshift"));
        assertEquals(middle(prose, 1, 0), targetAfter(prose, 1, 9, "+leftshift minus -leftshift"));
        assertEquals(middle(prose, 1, 0), targetAfter(prose, 1, 9, "+leftshift \\ -leftshift"));
        assertEquals(middle(prose, 1, 0), targetAfter(prose, 1, 9, "g 0"));
        assertEquals(middle(prose, 1, 0), targetAfter(prose, 1, 9, "g +leftshift 6 -leftshift"));
        assertEquals(middle(prose, 1, 41),
                targetAfter(prose, 1, 9, "g +leftshift minus -leftshift"));
        assertEquals(middle(prose, 1, 41), targetAfter(prose, 1, 9, "g +leftshift 4 -leftshift"));
    }

    @Test
    void gMGoesToTheMiddleOfTheLine() throws IOException {
        assertEquals(middle(prose, 1, 20), targetAfter(prose, 1, 0, "g +leftshift m -leftshift"));
        assertEquals(middle(prose, 0, 21), targetAfter(prose, 0, 0, "g +leftshift m -leftshift"));
        assertEquals(middle(prose, 2, 4), targetAfter(prose, 2, 0, "g +leftshift m -leftshift"));
        assertEquals(middle(code, 0, 16), targetAfter(code, 0, 0, "g +leftshift m -leftshift"));
    }

    @Test
    void gjAndGkAreJAndK() throws IOException {
        assertEquals(middle(prose, 2, 8), targetAfter(prose, 1, 9, "g j"));
        assertEquals(middle(prose, 0, 8), targetAfter(prose, 1, 8, "g k"));
    }

    @Test
    void closingAndOpeningParenthesesGoToTheStartOfTheNextAndOfThePreviousSentence()
            throws IOException {
        assertEquals(middle(sentences, 0, 10),
                targetAfter(sentences, 0, 0, "+leftshift 0 -leftshift"));
        assertEquals(middle(sentences, 0, 24),
                targetAfter(sentences, 0, 0, "+leftshift 0 0 -leftshift"));
        assertEquals(middle(sentences, 0, 31),
                targetAfter(sentences, 0, 0, "+leftshift 0 0 0 -leftshift"));
        assertEquals(middle(sentences, 1, 0),
                targetAfter(sentences, 0, 0, "+leftshift 0 0 0 0 -leftshift"));
        assertEquals(middle(sentences, 3, 16),
                targetAfter(sentences, 2, 4, "+leftshift 0 -leftshift"));
        assertEquals(middle(sentences, 3, 18),
                targetAfter(sentences, 3, 17, "+leftshift 0 -leftshift"));
        assertEquals(middle(prose, 3, 0), targetAfter(prose, 1, 9, "+leftshift 0 -leftshift"));
        assertEquals(middle(prose, 3, 45), targetAfter(prose, 3, 9, "+leftshift 0 -leftshift"));
        assertEquals(middle(sentences, 0, 10),
                targetAfter(sentences, 0, 14, "+leftshift 9 -leftshift"));
        assertEquals(middle(sentences, 2, 0),
                targetAfter(sentences, 3, 9, "+leftshift 9 -leftshift"));
        assertEquals(middle(sentences, 3, 16),
                targetAfter(sentences, 3, 17, "+leftshift 9 -leftshift"));
        assertEquals(middle(prose, 1, 0), targetAfter(prose, 3, 0, "+leftshift 9 -leftshift"));
    }

    @Test
    void closingAndOpeningBracesGoToTheEmptyLineAfterAndBeforeTheParagraph() throws IOException {
        assertEquals(middle(paragraphs, 2, 0),
                targetAfter(paragraphs, 0, 4, "+leftshift ] -leftshift"));
        assertEquals(middle(paragraphs, 5, 0),
                targetAfter(paragraphs, 0, 4, "+leftshift ] ] -leftshift"));
        assertEquals(middle(paragraphs, 6, 11),
                targetAfter(paragraphs, 0, 4, "+leftshift ] ] ] -leftshift"));
        assertEquals(middle(paragraphs, 5, 0),
                targetAfter(paragraphs, 3, 2, "+leftshift ] -leftshift"));
        assertEquals(middle(paragraphs, 5, 0),
                targetAfter(paragraphs, 6, 2, "+leftshift [ -leftshift"));
        assertEquals(middle(paragraphs, 2, 0),
                targetAfter(paragraphs, 3, 2, "+leftshift [ -leftshift"));
        assertEquals(middle(paragraphs, 2, 0),
                targetAfter(paragraphs, 6, 2, "+leftshift [ [ -leftshift"));
        assertEquals(middle(paragraphs, 0, 0),
                targetAfter(paragraphs, 0, 4, "+leftshift [ -leftshift"));
    }

    /** vim's e and E go over an empty line. */
    @Test
    void anEmptyLineStopsEachMotion() throws IOException {
        assertEquals(middle(paragraphs, 2, 0), targetAfter(paragraphs, 1, 3, "j"));
        assertEquals(middle(paragraphs, 3, 3), targetAfter(paragraphs, 1, 3, "j j"));
        assertEquals(middle(paragraphs, 2, 0), targetAfter(paragraphs, 3, 4, "k"));
        assertEquals(middle(paragraphs, 2, 0), targetAfter(paragraphs, 1, 16, "w"));
        assertEquals(middle(paragraphs, 3, 0), targetAfter(paragraphs, 2, 0, "w"));
        assertEquals(middle(paragraphs, 2, 0), targetAfter(paragraphs, 3, 0, "b"));
        assertEquals(middle(paragraphs, 2, 0), targetAfter(paragraphs, 3, 0, "g e"));
        assertEquals(middle(paragraphs, 2, 0), targetAfter(paragraphs, 1, 16, "e"));
        assertEquals(middle(paragraphs, 2, 0),
                targetAfter(paragraphs, 1, 16, "+leftshift e -leftshift"));
        assertEquals(middle(paragraphs, 2, 0),
                targetAfter(paragraphs, 0, 0, "+leftshift 0 0 -leftshift"));
        assertEquals(middle(paragraphs, 2, 0),
                targetAfter(paragraphs, 3, 0, "+leftshift 9 -leftshift"));
        assertEquals(middle(paragraphs, 2, 0),
                targetAfter(paragraphs, 1, 4, "+leftshift = -leftshift"));
        assertEquals(middle(paragraphs, 2, 0), targetAfter(paragraphs, 3, 4, "minus"));
        assertEquals(middle(paragraphs, 2, 0), targetAfter(paragraphs, 1, 16, "space"));
        assertEquals(middle(paragraphs, 2, 0), targetAfter(paragraphs, 3, 0, "backspace"));
        assertEquals(middle(paragraphs, 3, 0),
                targetAfter(paragraphs, 0, 4, "+leftshift m -leftshift"));
    }

    @Test
    void percentGoesToThePairOfTheNextBracketOfTheLine() throws IOException {
        assertEquals(middle(brackets, 0, 13),
                targetAfter(brackets, 0, 0, "+leftshift 5 -leftshift"));
        assertEquals(middle(brackets, 0, 3),
                targetAfter(brackets, 0, 13, "+leftshift 5 -leftshift"));
        assertEquals(middle(brackets, 2, 0),
                targetAfter(brackets, 0, 15, "+leftshift 5 -leftshift"));
        assertEquals(middle(brackets, 0, 15),
                targetAfter(brackets, 2, 0, "+leftshift 5 -leftshift"));
        assertEquals(middle(brackets, 1, 17),
                targetAfter(brackets, 1, 12, "+leftshift 5 -leftshift"));
        assertEquals(middle(brackets, 1, 18),
                targetAfter(brackets, 1, 4, "+leftshift 5 -leftshift"));
        assertEquals(middle(brackets, 1, 19),
                targetAfter(brackets, 1, 19, "+leftshift 5 -leftshift"));
        assertEquals(middle(brackets, 0, 3),
                targetAfter(brackets, 0, 9, "+leftshift 5 -leftshift"));
    }

    @Test
    void percentAlsoPairsAngleBrackets() throws IOException {
        List<String> angleBrackets = List.of("a <b> (c)");
        assertEquals(middle(angleBrackets, 0, 4),
                targetAfter(angleBrackets, 0, 0, "+leftshift 5 -leftshift"));
    }

    @Test
    void bracketKeysGoToTheOpeningAndTheClosingBracketAroundTheTarget() throws IOException {
        assertEquals(middle(brackets, 0, 5),
                targetAfter(brackets, 0, 6, "[ +leftshift 9 -leftshift"));
        assertEquals(middle(brackets, 0, 7),
                targetAfter(brackets, 0, 6, "] +leftshift 0 -leftshift"));
        assertEquals(middle(brackets, 0, 15),
                targetAfter(brackets, 1, 5, "[ +leftshift [ -leftshift"));
        assertEquals(middle(brackets, 2, 0),
                targetAfter(brackets, 1, 5, "] +leftshift ] -leftshift"));
        assertEquals(middle(brackets, 1, 8),
                targetAfter(brackets, 1, 9, "[ +leftshift 9 -leftshift"));
        assertEquals(middle(brackets, 1, 18),
                targetAfter(brackets, 1, 9, "] +leftshift 0 -leftshift"));
        assertEquals(middle(brackets, 0, 1),
                targetAfter(brackets, 0, 1, "[ +leftshift 9 -leftshift"));
        assertEquals(middle(brackets, 1, 8),
                targetAfter(brackets, 1, 13, "[ +leftshift 9 -leftshift"));
    }

    @Test
    void rightBracketTwiceGoesToTheNextOpeningBraceOfTheFirstColumnOrToTheLastLine()
            throws IOException {
        assertEquals(middle(sections, 1, 0), targetAfter(sections, 0, 0, "] ]"));
        assertEquals(middle(sections, 10, 0), targetAfter(sections, 1, 0, "] ]"));
        assertEquals(middle(sections, 10, 0), targetAfter(sections, 3, 4, "] ]"));
        assertEquals(middle(sections, 13, 0), targetAfter(sections, 10, 0, "] ]"));
    }

    @Test
    void rightBracketAndLeftBracketGoToTheNextClosingBraceOfTheFirstColumnOrToTheLastLine()
            throws IOException {
        assertEquals(middle(sections, 7, 0), targetAfter(sections, 0, 0, "] ["));
        assertEquals(middle(sections, 7, 0), targetAfter(sections, 2, 4, "] ["));
        assertEquals(middle(sections, 12, 0), targetAfter(sections, 7, 0, "] ["));
        assertEquals(middle(sections, 13, 0), targetAfter(sections, 12, 0, "] ["));
    }

    @Test
    void leftBracketTwiceGoesToThePreviousOpeningBraceOfTheFirstColumnOrToTheFirstLine()
            throws IOException {
        assertEquals(middle(sections, 10, 0), targetAfter(sections, 11, 4, "[ ["));
        assertEquals(middle(sections, 10, 0), targetAfter(sections, 13, 2, "[ ["));
        assertEquals(middle(sections, 1, 0), targetAfter(sections, 10, 0, "[ ["));
        assertEquals(middle(sections, 0, 0), targetAfter(sections, 1, 0, "[ ["));
    }

    @Test
    void leftBracketAndRightBracketGoToThePreviousClosingBraceOfTheFirstColumnOrToTheFirstLine()
            throws IOException {
        assertEquals(middle(sections, 7, 0), targetAfter(sections, 11, 4, "[ ]"));
        assertEquals(middle(sections, 0, 0), targetAfter(sections, 4, 8, "[ ]"));
        assertEquals(middle(sections, 0, 0), targetAfter(sections, 0, 2, "[ ]"));
    }

    /** The last and the first line count as one more brace: past them, nothing moves. */
    @Test
    void aBracketPairTakesTheMultiplierAndMovesNothingPastTheLastOrTheFirstLine()
            throws IOException {
        assertEquals(middle(sections, 10, 0), targetAfter(sections, 0, 0, "2 ] ]"));
        assertEquals(middle(sections, 13, 0), targetAfter(sections, 0, 0, "3 ] ]"));
        assertEquals(middle(sections, 0, 0), targetAfter(sections, 0, 0, "4 ] ]"));
        assertEquals(middle(sections, 7, 0), targetAfter(sections, 13, 2, "2 [ ]"));
        assertEquals(middle(sections, 0, 0), targetAfter(sections, 11, 4, "3 [ ["));
        assertEquals(middle(sections, 11, 4), targetAfter(sections, 11, 4, "4 [ ["));
    }

    @Test
    void zeroAndHomeGoToTheStartOfTheLineAndDollarAndEndToItsEnd() throws IOException {
        assertEquals(middle(prose, 1, 0), targetAfter(prose, 1, 9, "0"));
        assertEquals(middle(prose, 1, 0), targetAfter(prose, 1, 9, "home"));
        assertEquals(middle(prose, 1, 41), targetAfter(prose, 1, 0, "+leftshift 4 -leftshift"));
        assertEquals(middle(prose, 1, 41), targetAfter(prose, 1, 0, "end"));
    }

    @Test
    void aSecondPrefixKeyAnEscapeOrAKeyWithNoLineOnlyEndsThePrefix() throws IOException {
        assertEquals(middle(prose, 0, 8), targetAfter(prose, 0, 4, "g +leftshift z -leftshift e"));
        MousemasterHarness harness = open(prose, 0, 4);
        harness.keys("g esc e");
        assertEquals(middle(prose, 0, 8), harness.target());
        assertEquals("vim-mode", harness.modeName());
        assertEquals(middle(prose, 0, 8), targetAfter(prose, 0, 4, "g x e"));
    }

    @Test
    void gAndEThatOverlapGoToTheEndOfThePreviousWord() throws IOException {
        assertEquals(middle(prose, 0, 2), targetAfter(prose, 0, 4, "+g +e -g -e"));
    }

    @Test
    void shiftAndGGoToTheLastLineAndStartNoPrefix() throws IOException {
        assertEquals(middle(prose, 3, 6), targetAfter(prose, 0, 4, "+leftshift g -leftshift e"));
    }

    @Test
    void ggHGoAndCtrlHomeGoToTheFirstLineMToTheMiddleLineAndGAndLToTheLastLine()
            throws IOException {
        assertEquals(middle(prose, 0, 0), targetAfter(prose, 2, 4, "g g"));
        assertEquals(middle(prose, 0, 0), targetAfter(prose, 1, 9, "+leftshift h -leftshift"));
        assertEquals(middle(prose, 0, 0), targetAfter(prose, 1, 9, "g o"));
        assertEquals(middle(prose, 0, 0), targetAfter(prose, 2, 4, "+leftctrl home -leftctrl"));
        assertEquals(middle(prose, 1, 0), targetAfter(prose, 3, 9, "+leftshift m -leftshift"));
        assertEquals(middle(prose, 3, 0), targetAfter(prose, 1, 9, "+leftshift g -leftshift"));
        assertEquals(middle(prose, 3, 0), targetAfter(prose, 1, 9, "+leftshift l -leftshift"));
        assertEquals(middle(code, 1, 0), targetAfter(code, 1, 8, "+leftshift g -leftshift"));
        assertEquals(middle(code, 1, 22), targetAfter(code, 0, 4, "+leftctrl end -leftctrl"));
    }

    @Test
    void enterAndGThenCClickTheMiddleOfTheCharacter() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.keys("enter wait-64");
        assertEquals(List.of(new MoveTargetToCellCenter(), new MoveToTarget(), new MoveToTarget(),
                        new PressLeft(), new ReleaseLeft()),
                harness.ranCommands());
        harness = open(prose, 0, 4);
        harness.keys("g c wait-64");
        assertEquals(List.of(new ClearField(), new MoveTargetToCellCenter(), new MoveToTarget(),
                        new MoveToTarget(), new PressLeft(), new ReleaseLeft()),
                harness.ranCommands());
    }

    /** The page of the app changes after the first click. One scan runs, when the page is still. */
    @Test
    void aDoubleClickScansOnce() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.keys("2 enter wait-50");
        harness.setBlocks(List.of(block(prose.subList(1, 4))));
        harness.keys("wait-300");
        assertEquals(1, Collections.frequency(harness.ranCommands(), new Scan()));
    }

    @Test
    void aClickPutsTheMouseOnTheTargetFirst() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("w enter wait-64");
        assertEquals(List.of(middle(prose, 0, 4), middle(prose, 0, 4)), harness.leftButtonPoints());
    }

    @Test
    void enterWithAModifierClicksWithThatModifier() throws IOException {
        for (String presses : List.of("+leftctrl", "+leftshift", "+leftalt",
                "+leftctrl +leftshift", "+leftshift +leftctrl", "+leftctrl +leftalt",
                "+leftalt +leftctrl", "+leftshift +leftalt", "+leftalt +leftshift",
                "+leftctrl +leftshift +leftalt", "+leftalt +leftshift +leftctrl")) {
            MousemasterHarness harness = open(prose, 0, 0);
            harness.keys("w " + presses + " enter wait-300");
            assertEquals(List.of(middle(prose, 0, 4), middle(prose, 0, 4)),
                    harness.leftButtonPoints(), presses);
            Set<Key> modifierKeys = Arrays.stream(presses.split(" "))
                                          .map(press -> Key.ofName(press.substring(1)))
                                          .collect(Collectors.toSet());
            assertEquals(List.of(modifierKeys, modifierKeys),
                    harness.leftButtonAppPressedKeys(), presses);
            harness.keys(presses.replace('+', '-') + " wait-100 w");
            assertEquals(Set.of(), harness.appPressedKeys(), presses);
            assertEquals(middle(prose, 0, 10), harness.target(), presses);
        }
    }

    @Test
    void twoClicksWithTheSameHeldCtrlAreBothCtrlClicks() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("+leftctrl enter wait-100 j enter wait-100 -leftctrl");
        assertEquals(List.of(middle(prose, 0, 0), middle(prose, 0, 0), middle(prose, 1, 0),
                middle(prose, 1, 0)), harness.leftButtonPoints());
        assertEquals(Collections.nCopies(4, Set.of(Key.leftctrl)),
                harness.leftButtonAppPressedKeys());
    }

    /** The middle of each match gets a press and a release, in reading order. */
    @Test
    void gThenAThenCClicksEachMatchOfTheSearch() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i m e s enter g a c wait-500");
        assertEquals(List.of(middle(prose, 1, 21), middle(prose, 1, 21), middle(prose, 2, 5),
                middle(prose, 2, 5)), harness.leftButtonPoints());
        assertEquals("vim-mode", harness.modeName());
    }

    @Test
    void gThenAThenCClicksNothingWithoutASearch() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("g a c wait-500");
        assertEquals(List.of(), harness.leftButtonPoints());
    }

    @Test
    void gThenADoesNothingWithoutAMatch() throws IOException {
        for (String searchKeys : List.of("", "/ z z z enter ")) {
            MousemasterHarness harness = open(prose, 0, 0);
            harness.keys(searchKeys + "g a wait-100");
            assertEquals("vim-mode", harness.modeName(), searchKeys);
            assertEquals(middle(prose, 0, 0), harness.target(), searchKeys);
        }
    }

    /** The labels go in reading order: a is on the first match. */
    @Test
    void aLabelOfGThenALeavesItsMatchOutOfTheClicks() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i m e s enter g a a c wait-500");
        assertEquals(List.of(middle(prose, 2, 5), middle(prose, 2, 5)),
                harness.leftButtonPoints());
        assertEquals("vim-mode", harness.modeName());
    }

    @Test
    void twoLabelsOfGThenALeaveTwoMatchesOutOfTheClicks() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i m e s enter g a a s c wait-500");
        assertEquals(List.of(), harness.leftButtonPoints());
        assertEquals("vim-mode", harness.modeName());
    }

    /** A match that a label puts back gets its click last. */
    @Test
    void theLabelOfAMatchThatGThenALeftOutPutsItBack() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i m e s enter g a a a c wait-500");
        assertEquals(List.of(middle(prose, 2, 5), middle(prose, 2, 5), middle(prose, 1, 21),
                middle(prose, 1, 21)), harness.leftButtonPoints());
    }

    @Test
    void gThenAClicksNoMatchOfAGThenAThatEscapeEnded() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i m e s enter g a esc / q u i c k enter g a c wait-500");
        assertEquals(List.of(middle(prose, 0, 6), middle(prose, 0, 6)),
                harness.leftButtonPoints());
    }

    @Test
    void theModeChipOfGThenAShowsTheNumberOfSavedMatches() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i m e s enter g a");
        assertEquals("<table align=center cellpadding=3><tr><td>ALL 2</table>",
                harness.drawnIndicator().layerByName().get("mode-indicator").text());
        harness.keys("s");
        assertEquals("<table align=center cellpadding=3><tr><td>ALL 1</table>",
                harness.drawnIndicator().layerByName().get("mode-indicator").text());
    }

    @Test
    void gThenHPutsTheMouseOnTheTarget() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("w");
        assertEquals(middle(prose, 0, 0), harness.mouse());
        harness.keys("g h");
        assertEquals(middle(prose, 0, 4), harness.mouse());
    }

    /** The cells of a scan come in the turn after the scan starts, after the keys of that turn. */
    @Test
    void aMotionKeyWhileAScanRunsMovesOnTheCellsOfTheScanBefore() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.keys("+leftctrl l -leftctrl");
        assertEquals(new Scan(), harness.ranCommands().getLast());
        harness.keys("l");
        assertEquals(middle(prose, 0, 5), harness.target());
    }

    @Test
    void aWordMotionWhileAScanRunsMovesOnTheTextOfTheScanBefore() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.keys("+leftctrl l -leftctrl");
        assertEquals(new Scan(), harness.ranCommands().getLast());
        harness.keys("w");
        assertEquals(middle(prose, 0, 10), harness.target());
    }

    @Test
    void gThenRAndGThenMClickWithTheRightAndTheMiddleButton() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.keys("g r");
        assertEquals(List.of(new ClearField(), new MoveTargetToCellCenter(), new MoveToTarget(),
                        new MoveToTarget(), new PressRight(), new ReleaseRight()),
                harness.ranCommands());
        harness = open(prose, 0, 4);
        harness.keys("g m");
        assertEquals(List.of(new ClearField(), new MoveTargetToCellCenter(), new MoveToTarget(),
                        new MoveToTarget(), new PressMiddle(), new ReleaseMiddle()),
                harness.ranCommands());
    }

    /** A browser needs time to close a tab before the next middle click. */
    @Test
    void theClicksOfACountWaitForEachOtherAndStayOnOnePoint() throws IOException {
        Map<String, Command> pressByKeys = Map.of("enter", new PressLeft(), "g c", new PressLeft(),
                "g r", new PressRight(), "g m", new PressMiddle());
        for (String keys : pressByKeys.keySet()) {
            MousemasterHarness harness = open(prose, 0, 4);
            harness.keys("3 " + keys + " wait-50 j wait-20");
            assertEquals(1, Collections.frequency(harness.ranCommands(), pressByKeys.get(keys)),
                    keys);
            harness.keys("wait-400");
            assertEquals(3, Collections.frequency(harness.ranCommands(), pressByKeys.get(keys)),
                    keys);
            assertEquals(middle(prose, 0, 4), harness.mouse(), keys);
            assertEquals(middle(prose, 1, 4), harness.target(), keys);
        }
    }

    @Test
    void eachClickOfACountHasTheModifierThatIsReleasedAfterEnter() throws IOException {
        for (String presses : List.of("+leftctrl", "+leftshift", "+leftalt",
                "+leftctrl +leftshift", "+leftctrl +leftalt", "+leftshift +leftalt")) {
            MousemasterHarness harness = open(prose, 0, 4);
            harness.keys("2 " + presses + " enter " + presses.replace('+', '-') + " wait-400");
            Set<Key> modifierKeys = Arrays.stream(presses.split(" "))
                                          .map(press -> Key.ofName(press.substring(1)))
                                          .collect(Collectors.toSet());
            assertEquals(Collections.nCopies(4, modifierKeys), harness.leftButtonAppPressedKeys(),
                    presses);
            assertEquals(Set.of(), harness.appPressedKeys(), presses);
        }
    }

    @Test
    void escapeZzAndZqLeaveTheMode() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.keys("esc");
        assertEquals("idle-mode", harness.modeName());
        harness = open(prose, 0, 4);
        harness.keys("+leftshift z z");
        assertEquals("idle-mode", harness.modeName());
        harness = open(prose, 0, 4);
        harness.keys("+leftshift z q");
        assertEquals("idle-mode", harness.modeName());
    }

    @Test
    void aMultiplierBeforeANudgeKeyNudgesThatManyTimes() throws IOException {
        assertEquals(middle(numberedLines, 12, 2), targetAfter(numberedLines, 0, 2, "1 2 j"));
        assertEquals(middle(numberedLines, 10, 2), targetAfter(numberedLines, 0, 2, "1 0 j"));
        assertEquals(middle(prose, 0, 7), targetAfter(prose, 0, 4, "3 l"));
        assertEquals(middle(prose, 0, 5), targetAfter(prose, 0, 8, "3 h"));
        assertEquals(middle(prose, 0, 4), targetAfter(prose, 3, 4, "3 k"));
        assertEquals(middle(prose, 3, 4), targetAfter(prose, 0, 4, "3 downarrow"));
        assertEquals(middle(prose, 3, 4), targetAfter(prose, 0, 4, "3 +leftctrl j -leftctrl"));
        assertEquals(middle(prose, 3, 4), targetAfter(prose, 0, 4, "3 g j"));
    }

    @Test
    void aMultiplierLargerThanTheTextGoesToTheLastCell() throws IOException {
        assertEquals(middle(prose, 3, 4), targetAfter(prose, 1, 4, "9 9 9 9 9 j"));
        assertEquals(middle(prose, 0, 4), targetAfter(prose, 2, 4, "9 9 k"));
        assertEquals(middle(prose, 1, 41), targetAfter(prose, 1, 4, "9 9 l"));
        assertEquals(middle(prose, 2, 0), targetAfter(prose, 2, 4, "9 9 h"));
    }

    @Test
    void escapeWithAMultiplierRemovesItAndStaysInTheMode() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.keys("3 esc j");
        assertEquals("vim-mode", harness.modeName());
        assertEquals(middle(prose, 1, 4), harness.target());
        harness.keys("2 g esc j");
        assertEquals(middle(prose, 2, 4), harness.target());
    }

    @Test
    void ctrlLAndGhRemoveTheMultiplier() throws IOException {
        assertEquals(middle(prose, 1, 4), targetAfter(prose, 0, 4, "3 +leftctrl l -leftctrl j"));
        assertEquals(middle(prose, 1, 4), targetAfter(prose, 0, 4, "3 g h j"));
    }

    @Test
    void aMultiplierRepeatsAWordMotion() throws IOException {
        assertEquals(middle(prose, 0, 16), targetAfter(prose, 0, 0, "3 w"));
        assertEquals(middle(prose, 0, 16), targetAfter(prose, 0, 0, "3 +leftshift w -leftshift"));
        assertEquals(middle(prose, 0, 14), targetAfter(prose, 0, 0, "3 e"));
        assertEquals(middle(prose, 0, 14), targetAfter(prose, 0, 0, "3 +leftshift e -leftshift"));
        assertEquals(middle(prose, 0, 16), targetAfter(prose, 0, 29, "3 b"));
        assertEquals(middle(prose, 0, 16), targetAfter(prose, 0, 29, "3 +leftshift b -leftshift"));
        assertEquals(middle(prose, 0, 43), targetAfter(prose, 1, 9, "3 g e"));
        assertEquals(middle(prose, 0, 43),
                targetAfter(prose, 1, 9, "3 g +leftshift e -leftshift"));
        assertEquals(middle(prose, 0, 16),
                targetAfter(prose, 0, 0, "3 +leftshift rightarrow -leftshift"));
        assertEquals(middle(prose, 0, 16),
                targetAfter(prose, 0, 29, "3 +leftshift leftarrow -leftshift"));
        assertEquals(middle(prose, 0, 16),
                targetAfter(prose, 0, 0, "3 +leftctrl rightarrow -leftctrl"));
        assertEquals(middle(prose, 0, 16),
                targetAfter(prose, 0, 29, "3 +leftctrl leftarrow -leftctrl"));
    }

    @Test
    void aMultiplierBeforeHLSpaceOrBackspaceCountsEachBlankAsACharacter() throws IOException {
        assertEquals(middle(prose, 0, 3), targetAfter(prose, 0, 0, "3 l"));
        assertEquals(middle(prose, 0, 4), targetAfter(prose, 0, 0, "4 l"));
        assertEquals(middle(prose, 0, 5), targetAfter(prose, 0, 0, "5 l"));
        assertEquals(middle(prose, 0, 1), targetAfter(prose, 0, 5, "4 h"));
        assertEquals(middle(blanks, 0, 3), targetAfter(blanks, 0, 0, "2 l"));
        assertEquals(middle(blanks, 0, 8), targetAfter(blanks, 0, 0, "4 l"));
        assertEquals(middle(blanks, 0, 8), targetAfter(blanks, 0, 0, "8 l"));
        assertEquals(middle(prose, 1, 0), targetAfter(prose, 0, 42, "2 space"));
        assertEquals(middle(prose, 1, 1), targetAfter(prose, 0, 42, "3 space"));
        assertEquals(middle(prose, 0, 42), targetAfter(prose, 1, 1, "3 backspace"));
        assertEquals(middle(prose, 0, 42), targetAfter(prose, 1, 1, "3 +leftctrl h -leftctrl"));
        assertEquals(middle(blanks, 1, 0), targetAfter(blanks, 0, 8, "3 space"));
    }

    @Test
    void aMultiplierBeforeALineKeyCountsTheLineOfTheTargetAsTheFirst() throws IOException {
        assertEquals(middle(prose, 2, 0),
                targetAfter(prose, 0, 20, "3 +leftshift minus -leftshift"));
        assertEquals(middle(prose, 2, 8), targetAfter(prose, 0, 20, "3 +leftshift 4 -leftshift"));
        assertEquals(middle(prose, 2, 8), targetAfter(prose, 0, 20, "3 end"));
        assertEquals(middle(prose, 2, 8),
                targetAfter(prose, 0, 20, "3 g +leftshift minus -leftshift"));
        assertEquals(middle(prose, 2, 8), targetAfter(prose, 0, 20, "3 g +leftshift 4 -leftshift"));
        assertEquals(middle(prose, 3, 0), targetAfter(prose, 0, 20, "3 +leftshift = -leftshift"));
        assertEquals(middle(prose, 3, 0), targetAfter(prose, 0, 20, "3 +leftctrl m -leftctrl"));
        assertEquals(middle(prose, 0, 0), targetAfter(prose, 3, 19, "3 minus"));
    }

    @Test
    void caretHomeG0GCaretAndMDoNotUseTheMultiplier() throws IOException {
        assertEquals(middle(prose, 0, 0), targetAfter(prose, 0, 20, "3 +leftshift 6 -leftshift"));
        assertEquals(middle(prose, 0, 0), targetAfter(prose, 0, 20, "3 home"));
        assertEquals(middle(prose, 0, 0), targetAfter(prose, 0, 20, "3 g 0"));
        assertEquals(middle(prose, 0, 0), targetAfter(prose, 0, 20, "3 g +leftshift 6 -leftshift"));
        assertEquals(middle(prose, 1, 0), targetAfter(prose, 1, 4, "3 +leftshift m -leftshift"));
        assertEquals(middle(prose, 1, 0), targetAfter(prose, 0, 20, "3 home j"));
    }

    @Test
    void barGoesToAColumnAndGmToAPercentOfTheColumnsOfTheLine() throws IOException {
        assertEquals(middle(prose, 0, 2), targetAfter(prose, 0, 20, "3 +leftshift \\ -leftshift"));
        assertEquals(middle(prose, 0, 43),
                targetAfter(prose, 0, 0, "2 0 0 +leftshift \\ -leftshift"));
        assertEquals(middle(blanks, 0, 8), targetAfter(blanks, 0, 0, "6 +leftshift \\ -leftshift"));
        assertEquals(middle(wide, 0, 2), targetAfter(wide, 0, 0, "4 +leftshift \\ -leftshift"));
        assertEquals(middle(wide, 0, 3), targetAfter(wide, 0, 0, "5 +leftshift \\ -leftshift"));
        assertEquals(middle(prose, 0, 1), targetAfter(prose, 0, 20, "3 g +leftshift m -leftshift"));
        assertEquals(middle(prose, 0, 21),
                targetAfter(prose, 0, 0, "5 0 g +leftshift m -leftshift"));
        assertEquals(middle(prose, 0, 10),
                targetAfter(prose, 0, 0, "2 5 g +leftshift m -leftshift"));
        assertEquals(middle(prose, 0, 20),
                targetAfter(prose, 0, 20, "1 0 1 g +leftshift m -leftshift"));
        assertEquals(middle(wide, 0, 3), targetAfter(wide, 0, 0, "5 0 g +leftshift m -leftshift"));
    }

    @Test
    void aMultiplierBeforeGgGHLCtrlHomeOrCtrlEndGoesToThatLine() throws IOException {
        assertEquals(middle(prose, 2, 0), targetAfter(prose, 0, 20, "3 g g"));
        assertEquals(middle(prose, 2, 0), targetAfter(prose, 3, 19, "3 +leftshift g -leftshift"));
        assertEquals(middle(prose, 2, 0), targetAfter(prose, 0, 20, "3 +leftctrl home -leftctrl"));
        assertEquals(middle(prose, 2, 8), targetAfter(prose, 0, 20, "3 +leftctrl end -leftctrl"));
        assertEquals(middle(prose, 2, 0), targetAfter(prose, 1, 4, "3 +leftshift h -leftshift"));
        assertEquals(middle(prose, 1, 0), targetAfter(prose, 1, 4, "3 +leftshift l -leftshift"));
        assertEquals(middle(prose, 3, 0), targetAfter(prose, 1, 4, "9 9 +leftshift g -leftshift"));
        assertEquals(middle(prose, 3, 0), targetAfter(prose, 1, 4, "9 9 g g"));
        assertEquals(middle(prose, 3, 45), targetAfter(prose, 1, 4, "9 9 +leftctrl end -leftctrl"));
        assertEquals(middle(prose, 3, 0), targetAfter(prose, 1, 4, "9 9 +leftshift h -leftshift"));
        assertEquals(middle(prose, 0, 0), targetAfter(prose, 1, 4, "9 9 +leftshift l -leftshift"));
    }

    @Test
    void aMultiplierBeforePercentGoesToThatPercentOfTheLines() throws IOException {
        assertEquals(middle(prose, 1, 0), targetAfter(prose, 0, 20, "5 0 +leftshift 5 -leftshift"));
        assertEquals(middle(prose, 0, 0), targetAfter(prose, 0, 20, "3 +leftshift 5 -leftshift"));
        assertEquals(middle(prose, 3, 0), targetAfter(prose, 0, 20, "9 9 +leftshift 5 -leftshift"));
        assertEquals(middle(prose, 3, 0),
                targetAfter(prose, 0, 20, "1 0 0 +leftshift 5 -leftshift"));
        assertEquals(middle(prose, 0, 20),
                targetAfter(prose, 0, 20, "1 0 1 +leftshift 5 -leftshift"));
    }

    /** A line end is not a character: vim counts its byte. */
    @Test
    void goGoesToACharacterOfTheText() throws IOException {
        assertEquals(middle(prose, 0, 2), targetAfter(prose, 0, 0, "3 g o"));
        assertEquals(middle(prose, 0, 19), targetAfter(prose, 0, 0, "2 0 g o"));
        assertEquals(middle(prose, 0, 43), targetAfter(prose, 0, 0, "4 4 g o"));
        assertEquals(middle(prose, 1, 0), targetAfter(prose, 0, 0, "4 5 g o"));
        assertEquals(middle(prose, 1, 1), targetAfter(prose, 0, 0, "4 6 g o"));
        assertEquals(middle(prose, 3, 45), targetAfter(prose, 0, 0, "9 9 9 g o"));
        assertEquals(middle(paragraphs, 2, 0), targetAfter(paragraphs, 0, 0, "3 6 g o"));
        assertEquals(middle(paragraphs, 3, 0), targetAfter(paragraphs, 0, 0, "3 7 g o"));
        assertEquals(middle(blanks, 0, 8), targetAfter(blanks, 0, 0, "5 g o"));
        assertEquals(middle(blanks, 1, 0), targetAfter(blanks, 0, 0, "6 g o"));
    }

    /** vim does not move when a step finds no sentence or gap. */
    @Test
    void aMultiplierLargerThanTheSentencesOrTheGapsGoesToTheFarthestOne() throws IOException {
        assertEquals(middle(sentences, 0, 31),
                targetAfter(sentences, 0, 0, "3 +leftshift 0 -leftshift"));
        assertEquals(middle(sentences, 3, 18),
                targetAfter(sentences, 0, 0, "7 +leftshift 0 -leftshift"));
        assertEquals(middle(sentences, 3, 18),
                targetAfter(sentences, 0, 0, "8 +leftshift 0 -leftshift"));
        assertEquals(middle(sentences, 0, 31),
                targetAfter(sentences, 3, 0, "3 +leftshift 9 -leftshift"));
        assertEquals(middle(sentences, 0, 0),
                targetAfter(sentences, 3, 18, "7 +leftshift 9 -leftshift"));
        assertEquals(middle(sentences, 0, 0),
                targetAfter(sentences, 3, 18, "8 +leftshift 9 -leftshift"));
        assertEquals(middle(paragraphs, 5, 0),
                targetAfter(paragraphs, 0, 0, "2 +leftshift ] -leftshift"));
        assertEquals(middle(paragraphs, 6, 11),
                targetAfter(paragraphs, 0, 0, "3 +leftshift ] -leftshift"));
        assertEquals(middle(paragraphs, 6, 11),
                targetAfter(paragraphs, 0, 0, "4 +leftshift ] -leftshift"));
        assertEquals(middle(paragraphs, 2, 0),
                targetAfter(paragraphs, 6, 4, "2 +leftshift [ -leftshift"));
        assertEquals(middle(paragraphs, 0, 0),
                targetAfter(paragraphs, 6, 4, "3 +leftshift [ -leftshift"));
        assertEquals(middle(paragraphs, 0, 0),
                targetAfter(paragraphs, 6, 4, "4 +leftshift [ -leftshift"));
    }

    @Test
    void aMultiplierBeforeABracketKeyGoesToThatPairAroundTheTarget() throws IOException {
        assertEquals(middle(brackets, 0, 3),
                targetAfter(brackets, 0, 6, "2 [ +leftshift 9 -leftshift"));
        assertEquals(middle(brackets, 0, 13),
                targetAfter(brackets, 0, 6, "2 ] +leftshift 0 -leftshift"));
        assertEquals(middle(brackets, 0, 15),
                targetAfter(brackets, 1, 13, "2 [ +leftshift [ -leftshift"));
        assertEquals(middle(brackets, 2, 0),
                targetAfter(brackets, 1, 13, "2 ] +leftshift ] -leftshift"));
        assertEquals(middle(brackets, 0, 3),
                targetAfter(brackets, 0, 6, "9 [ +leftshift 9 -leftshift"));
    }

    @Test
    void aMultiplierLargerThanTheTextGoesToItsEnd() throws IOException {
        assertEquals(middle(prose, 3, 45), targetAfter(prose, 1, 4, "9 9 w"));
        assertEquals(middle(prose, 3, 45), targetAfter(prose, 1, 4, "9 9 +leftshift w -leftshift"));
        assertEquals(middle(prose, 3, 45), targetAfter(prose, 1, 4, "9 9 e"));
        assertEquals(middle(prose, 3, 45), targetAfter(prose, 1, 4, "9 9 space"));
        assertEquals(middle(prose, 3, 45), targetAfter(prose, 1, 4, "9 9 +leftshift 4 -leftshift"));
        assertEquals(middle(prose, 3, 0), targetAfter(prose, 1, 4, "9 9 +leftshift = -leftshift"));
        assertEquals(middle(prose, 3, 0),
                targetAfter(prose, 1, 4, "9 9 +leftshift minus -leftshift"));
        assertEquals(middle(prose, 0, 0), targetAfter(prose, 2, 4, "9 9 b"));
        assertEquals(middle(prose, 0, 0), targetAfter(prose, 2, 4, "9 9 +leftshift b -leftshift"));
        assertEquals(middle(prose, 0, 0), targetAfter(prose, 2, 4, "9 9 g e"));
        assertEquals(middle(prose, 0, 0), targetAfter(prose, 2, 4, "9 9 backspace"));
        assertEquals(middle(prose, 0, 0), targetAfter(prose, 2, 4, "9 9 minus"));
    }

    @Test
    void ctrlCIsEscapeWhileNothingRuns() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.keys("enter wait-200 +leftctrl c -leftctrl");
        assertEquals("idle-mode", harness.modeName());
    }

    private static String statusText(MousemasterHarness harness) {
        return harness.drawnIndicator().layerByName().get("status-indicator").text();
    }

    @Test
    void theStatusTextShowsTheMultiplierAndThePrefixKeyOfACommandThatIsNotComplete()
            throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        assertEquals("<table cellpadding=3><tr><td></table>", statusText(harness));
        harness.keys("3");
        assertEquals("<table cellpadding=3><tr><td>3</table>", statusText(harness));
        harness.keys("g");
        assertEquals("<table cellpadding=3><tr><td>3g</table>", statusText(harness));
        harness.keys("j");
        assertEquals("<table cellpadding=3><tr><td></table>", statusText(harness));
        harness.keys("+leftshift z -leftshift");
        assertEquals("<table cellpadding=3><tr><td>Z</table>", statusText(harness));
        harness.keys("esc [");
        assertEquals("<table cellpadding=3><tr><td>[</table>", statusText(harness));
        harness.keys("esc ]");
        assertEquals("<table cellpadding=3><tr><td>]</table>", statusText(harness));
    }

    @Test
    void theStatusTextShowsTheKeysOfTheAliases() throws IOException {
        MousemasterHarness harness = open("key-alias.vimzprefixkey=f13", prose, 0, 4);
        harness.keys("f13");
        assertEquals("<table cellpadding=3><tr><td>f13</table>", statusText(harness));
        harness.keys("esc +leftshift / -leftshift");
        assertTrue(statusText(harness).startsWith("<table cellpadding=3><tr><td>?<span class=field>"),
                statusText(harness));
    }

    @Test
    void theStatusTextShowsTheScrollAndRecordingKeysOfACommandThatIsNotComplete()
            throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.keys("z");
        assertEquals("<table cellpadding=3><tr><td>z</table>", statusText(harness));
        harness.keys("esc q");
        assertEquals("<table cellpadding=3><tr><td>q</table>", statusText(harness));
        harness.keys("esc 2 +leftshift 2 -leftshift");
        assertEquals("<table cellpadding=3><tr><td>2@</table>", statusText(harness));
        harness.keys("esc g +leftshift 2 -leftshift");
        assertEquals("<table cellpadding=3><tr><td>g@</table>", statusText(harness));
    }

    /** The search goes first to File System. N and n then stay between offset and it. */
    @Test
    void aSearchThatContinuesAtTheOtherEndSaysSoUntilTheNextKey() throws IOException {
        List<String> page = List.of("an offset", "the File System");
        MousemasterHarness harness = open(page, 0, 0);
        harness.keys("/ f s enter +leftshift +n wait-50 -n -leftshift");
        assertEquals(middle(page, 0, 5), harness.target());
        harness.keys("+n wait-50 -n");
        assertEquals(middle(page, 1, 4), harness.target());
        assertEquals("<table cellpadding=3><tr><td></table>", statusText(harness));
        harness.keys("+n wait-50 -n");
        assertEquals(middle(page, 0, 5), harness.target());
        assertEquals("<table cellpadding=3><tr><td>search hit BOTTOM, continuing at TOP</table>",
                statusText(harness));
        harness.keys("+leftshift +n wait-50 -n -leftshift");
        assertEquals("<table cellpadding=3><tr><td>search hit TOP, continuing at BOTTOM</table>",
                statusText(harness));
        harness.keys("l");
        assertEquals("<table cellpadding=3><tr><td></table>", statusText(harness));
    }

    @Test
    void theSearchFieldShowsAQuoteAtTheCaretWhileCtrlRWaits() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ a b +leftctrl r");
        assertEquals("<table cellpadding=3><tr><td>/<span class=field>"
                     + "ab\"<span id=caret>&nbsp;</span></span></table>", statusText(harness));
    }

    @Test
    void aHeldMotionKeyMovesAtEachRepeatAndStopsAtTheRelease() throws IOException {
        assertEquals(middle(numberedLines, 3, 2),
                targetAfter(numberedLines, 0, 2, "+j wait-650 -j wait-500"));
    }

    @Test
    void theNumpadEnterDoesWhatEnterDoes() throws IOException {
        for (String keys : List.of("w enter", "2 enter", "+leftctrl enter -leftctrl",
                "+leftshift enter -leftshift", "+leftctrl +leftshift enter -leftshift -leftctrl",
                "+leftalt enter -leftalt", "/ o enter", "/ enter", "/ q q q enter",
                "+leftshift / -leftshift o enter", "s enter", "v w enter", "z enter",
                "q a j q g +leftshift 2 -leftshift a enter")) {
            MousemasterHarness enterHarness = open(prose, 0, 4);
            enterHarness.keys(keys + " wait-500");
            MousemasterHarness harness = open(prose, 0, 4);
            harness.keys(keys.replace("enter", "numpadenter") + " wait-500");
            assertEquals(enterHarness.ranCommands(), harness.ranCommands(), keys);
            assertEquals(enterHarness.leftButtonPoints(), harness.leftButtonPoints(), keys);
            assertEquals(enterHarness.passedKeyEvents().stream().map(KeyEvent::key).toList(),
                    harness.passedKeyEvents().stream().map(KeyEvent::key).toList(), keys);
            assertEquals(enterHarness.modeName(), harness.modeName(), keys);
        }
    }

    @Test
    void aHeldEnterClicksOneTime() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.keys("+enter wait-1000 -enter");
        assertEquals(1, harness.leftReleaseCount());
    }

    @Test
    void theAppGetsNoDigitOfAMultiplier() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.keys("1 0 j");
        assertEquals(List.of(), harness.passedKeyEvents());
    }

    @Test
    void anEmptyPageKeepsTheModeAndSaysSo() throws IOException {
        MousemasterHarness harness = openBlocks(List.of(), 5, 10);
        assertEquals("vim-mode", harness.modeName());
        assertEquals("<table cellpadding=3><tr><td>found no text</table>", statusText(harness));
    }

    @Test
    void theStatusBarShowsScanningWhenTheCaptureOfAScanStarts() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.keys("+leftctrl l -leftctrl wait-100");
        assertEquals(2, harness.indicatorsAtTextScans().size());
        for (IndicatorConfiguration indicator : harness.indicatorsAtTextScans())
            assertTrue(indicator.layerByName().get("scanning-indicator").enabled());
    }

    @Test
    void theBarAndTheLensAreLightUnlessTheOsHasItsDarkTheme() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.keys("wait-200");
        assertEquals(Color.parse("#FFFFFF"),
                harness.drawnIndicator().layerByName().get("bar-indicator").fillColor());
        assertTrue(harness.drawnIndicator().layerByName().get("lens-indicator").textStyleSheet()
                          .contains(".target { color: #262626; background-color: #D4D4D4;"));
        harness.setOsThemeDark(true);
        harness.keys("wait-100");
        assertEquals(Color.parse("#111111"),
                harness.drawnIndicator().layerByName().get("bar-indicator").fillColor());
        assertTrue(harness.drawnIndicator().layerByName().get("lens-indicator").textStyleSheet()
                          .contains(".target { color: #E5E5E5; background-color: #404040;"));
    }

    @Test
    void theBarHasTheThemeOfTheOsAtTheStartOfTheModeAndAtEachChange() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.keys("esc");
        harness.setOsThemeDark(true);
        harness.keys("wait-100");
        int drawCount = harness.drawnIndicators().size();
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-200");
        assertEquals(Set.of(Color.parse("#111111")), barFillColors(harness, drawCount));
        harness.keys("esc");
        harness.setOsThemeDark(false);
        harness.keys("wait-100");
        drawCount = harness.drawnIndicators().size();
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-200");
        assertEquals(Set.of(Color.parse("#FFFFFF")), barFillColors(harness, drawCount));
        harness.setOsThemeDark(true);
        harness.keys("wait-100");
        drawCount = harness.drawnIndicators().size();
        harness.setOsThemeDark(false);
        harness.keys("wait-100");
        assertEquals(Set.of(Color.parse("#FFFFFF")), barFillColors(harness, drawCount));
    }

    @Test
    void theBarIsDarkWithTheLightThemeOfTheOsWithTheDarkPanelLinesOfTheDocs()
            throws IOException {
        MousemasterHarness harness = open(
                docsPropertiesAfter("For dark panels with every theme of the OS:"),
                prose, 0, 4);
        harness.keys("wait-200");
        assertEquals(Color.parse("#111111"),
                harness.drawnIndicator().layerByName().get("bar-indicator").fillColor());
    }

    @Test
    void theBarIsLightWithTheDarkThemeOfTheOsWithTheLightPanelLinesOfTheDocs()
            throws IOException {
        MousemasterHarness harness = open(
                docsPropertiesAfter("For light panels with every theme of the OS:"),
                prose, 0, 4);
        harness.setOsThemeDark(true);
        harness.keys("wait-200");
        assertEquals(Color.parse("#FFFFFF"),
                harness.drawnIndicator().layerByName().get("bar-indicator").fillColor());
    }

    @Test
    void noDrawOfAScanShowsTheLensOfTheLastScan() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.keys("wait-200");
        assertTrue(harness.drawnIndicator().layerByName().get("lens-indicator").enabled());
        harness.keys("esc wait-100 +leftctrl +leftshift");
        List<IndicatorConfiguration> draws = harness.drawnIndicators();
        int drawCount = draws.size();
        harness.keys("v");
        assertTrue(draws.size() > drawCount);
        for (IndicatorConfiguration indicator : draws.subList(drawCount, draws.size()))
            assertFalse(indicator.layerByName().get("lens-indicator").enabled());
    }

    @Test
    void ctrlLScans() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.keys("+leftctrl l -leftctrl");
        assertEquals(List.of(new ClearMultiplier(), new Scan()),
                harness.ranCommands().subList(0, 2));
    }

    /** Each window shows other text. One scan runs, when the last window is still. */
    @Test
    void twoSwitchesToOtherWindowsScanOnce() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.activateWindow(new Rectangle(0, 0, 1920, 1080), 2);
        harness.setBlocks(List.of(block(prose.subList(1, 4))));
        harness.keys("wait-20");
        harness.activateWindow(new Rectangle(0, 0, 1920, 1080), 3);
        harness.setBlocks(List.of(block(prose.subList(2, 4))));
        harness.keys("wait-300");
        assertEquals(1, Collections.frequency(harness.ranCommands(), new Scan()));
    }

    @Test
    void aScanOfTheWindowReadsItsMenuPastItAndNothingAroundThem() throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("src/test/resources/vim-only.properties"),
                List.of(MousemasterHarness.block(0, 0, "window text"),
                        MousemasterHarness.block(310, 100, "menu past the window"),
                        MousemasterHarness.block(0, 130, "under")));
        harness.activateWindow(new Rectangle(0, 0, 400, 100), 2);
        harness.setActiveWindowPopupRectangles(new Rectangle(300, 60, 300, 100));
        harness.moveMouse(5, 10);
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl / m e n u enter");
        assertEquals(new Point(315, 110), harness.target());
        harness.keys("/ u n d e r enter");
        assertEquals(new Point(315, 110), harness.target());
    }

    @Test
    void aKeyAfterASwitchToAnotherWindowDoesNotStopTheScan() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.activateWindow(new Rectangle(0, 0, 1920, 1080), 2);
        harness.setBlocks(List.of(block(prose.subList(1, 4))));
        harness.keys("wait-48 l wait-300");
        assertEquals(1, Collections.frequency(harness.ranCommands(), new Scan()));
    }

    /** On macOS, Option and 1 type a character too. */
    @Test
    void theAppGetsNoKeyThatTypesACharacter() throws IOException {
        for (String modeKeys : List.of("", "v", "y", "/", "f")) {
            MousemasterHarness harness = open(prose, 0, 4);
            harness.keys(modeKeys + " . = +leftshift ; 1 = . -leftshift numpad3 numpadadd " +
                         "numpaddecimal +rightalt 1 . -rightalt");
            assertEquals(List.of(), harness.passedKeyEvents(), modeKeys);
        }
        MousemasterHarness harness = open(prose, 0, 4);
        harness.keys("+leftalt 1 -leftalt");
        assertEquals(Os.macos ? List.of("leftalt", "leftalt") :
                        List.of("leftalt", "1", "1", "leftalt"),
                harness.passedKeyEvents().stream().map(keyEvent -> keyEvent.key().name()).toList());
    }

    /** On macOS, Option and a letter type a character: the app does not get them. */
    @Test
    void theAppGetsALetterWithWinOrAlt() throws IOException {
        for (String modifier : Os.macos ? List.of("leftwin", "rightwin") :
                List.of("leftwin", "rightwin", "leftalt")) {
            MousemasterHarness harness = open(prose, 0, 4);
            Point target = harness.target();
            harness.keys("+" + modifier + " h -" + modifier);
            assertEquals(List.of(modifier, "h", "h", modifier),
                    harness.passedKeyEvents().stream()
                           .map(keyEvent -> keyEvent.key().name()).toList(), modifier);
            assertEquals(target, harness.target(), modifier);
        }
    }

    @Test
    void theAppGetsCtrlOrShiftWithAKeyThatTheVimModeDoesNotUse() throws IOException {
        for (String presses : List.of("+leftctrl +tab", "+leftctrl +3", "+leftctrl +pagedown",
                "+leftctrl +backspace", "+leftctrl +leftshift +tab", "+leftshift +leftctrl +tab",
                "+leftshift +tab", "+rightshift +f4", "+leftshift +home",
                "+leftctrl +leftshift +3")) {
            MousemasterHarness harness = open(prose, 0, 4);
            harness.keys(presses);
            assertEquals(Arrays.stream(presses.split(" "))
                               .map(press -> Key.ofName(press.substring(1)))
                               .collect(Collectors.toSet()),
                    harness.appPressedKeys(), presses);
            harness.keys(presses.replace('+', '-'));
            assertEquals(Set.of(), harness.appPressedKeys(), presses);
        }
    }

    @Test
    void theAppHasNoCtrlDuringTheScrollOfCtrlDAfterCtrlTab() throws IOException {
        MousemasterHarness harness = open(numberedLines, 0, 2);
        harness.keys("+leftctrl tab");
        assertEquals(Set.of(Key.leftctrl), harness.appPressedKeys());
        harness.keys("+d");
        assertEquals(Set.of(), harness.appPressedKeys());
        harness.keys("-d wait-1500 +tab");
        assertEquals(Set.of(Key.leftctrl, Key.tab), harness.appPressedKeys());
    }

    @Test
    void theNextLetterReleasesTheCtrlOrTheShiftInTheApp() throws IOException {
        for (Key key : List.of(Key.leftctrl, Key.leftshift, Key.rightshift)) {
            MousemasterHarness harness = open(prose, 0, 4);
            harness.keys("+" + key.name() + " tab");
            assertEquals(Set.of(key), harness.appPressedKeys());
            harness.keys("b");
            assertEquals(Set.of(), harness.appPressedKeys());
        }
    }

    @Test
    void theAppGetsNoCtrlWithAKeyThatTheVimModeUses() throws IOException {
        for (String keys : List.of("home", "end", "leftarrow", "enter wait-300", "o", "w tab",
                "-leftctrl f +leftctrl tab", "-leftctrl g +leftctrl tab",
                "-leftctrl / q +leftctrl backspace")) {
            MousemasterHarness harness = open(prose, 0, 4);
            harness.keys("+leftctrl " + keys);
            assertEquals(Set.of(), harness.appPressedKeys(), keys);
        }
    }

    @Test
    void theAppGetsNoLetterNoShiftNoCtrlAndNoAltGr() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.keys("h +leftshift -leftshift +leftctrl -leftctrl +rightalt -rightalt tab");
        assertEquals(List.of(Key.tab, Key.tab),
                harness.passedKeyEvents().stream().map(KeyEvent::key).toList());
    }

    /** f f goes to the f of fox: the first f does not write itself. */
    @Test
    void fAndCapitalFGoToTheNextAndThePreviousCharacterOfTheLine() throws IOException {
        assertEquals(middle(prose, 0, 12), targetAfter(prose, 0, 0, "f o"));
        assertEquals(middle(prose, 0, 26), targetAfter(prose, 0, 0, "3 f o"));
        assertEquals(middle(prose, 0, 16), targetAfter(prose, 0, 0, "f f"));
        assertEquals(middle(prose, 0, 41), targetAfter(prose, 0, 43, "+leftshift f -leftshift o"));
        assertEquals(middle(prose, 0, 26), targetAfter(prose, 0, 41, "+leftshift f -leftshift o"));
    }

    /** vim's t does not move when the character comes right after the cursor. */
    @Test
    void tAndCapitalTGoNextToTheCharacter() throws IOException {
        assertEquals(middle(prose, 0, 11), targetAfter(prose, 0, 0, "t o"));
        assertEquals(middle(prose, 0, 11), targetAfter(prose, 0, 11, "t o"));
        assertEquals(middle(prose, 0, 42), targetAfter(prose, 0, 43, "+leftshift t -leftshift o"));
        assertEquals(middle(prose, 0, 16), targetAfter(prose, 0, 12, "t o"));
        assertEquals(middle(prose, 0, 27), targetAfter(prose, 0, 41, "+leftshift t -leftshift o"));
    }

    /** ; after t skips the character right after the target, as vim does by default. */
    @Test
    void semicolonAndCommaRepeatTheLastSearchInItsDirectionAndTheOtherOne() throws IOException {
        assertEquals(middle(prose, 0, 17), targetAfter(prose, 0, 0, "f o ;"));
        assertEquals(middle(prose, 0, 17), targetAfter(prose, 0, 0, "f o ; ; ,"));
        assertEquals(middle(prose, 0, 41), targetAfter(prose, 0, 0, "f o 3 ;"));
        assertEquals(middle(prose, 0, 26), targetAfter(prose, 0, 43, "+leftshift f -leftshift o ;"));
        assertEquals(middle(prose, 0, 41), targetAfter(prose, 0, 43, "+leftshift f -leftshift o ,"));
        assertEquals(middle(prose, 0, 16), targetAfter(prose, 0, 11, "t o ;"));
        assertEquals(middle(prose, 0, 16), targetAfter(prose, 0, 11, "t o 2 ;"));
        assertEquals(middle(prose, 0, 27), targetAfter(prose, 0, 43, "+leftshift t -leftshift o ;"));
    }

    @Test
    void fWithASpaceGoesToEachGap() throws IOException {
        assertEquals(blankMiddle(blanks, 0, 1), targetAfter(blanks, 0, 0, "f space"));
        assertEquals(blankMiddle(blanks, 0, 4), targetAfter(blanks, 0, 0, "2 f space"));
        assertEquals(blankMiddle(blanks, 0, 4),
                targetAfter(blanks, 0, 8, "+leftshift f -leftshift space"));
        assertEquals(blankMiddle(blanks, 0, 1),
                targetAfter(blanks, 0, 8, "2 +leftshift f -leftshift space"));
        assertEquals(middle(blanks, 0, 3), targetAfter(blanks, 0, 0, "t space ;"));
    }

    @Test
    void aSearchOfASpaceGoesToTheGapInItsDirection() throws IOException {
        assertEquals(blankMiddle(blanks, 0, 1),
                targetAfter(regularExpressionSearch, blanks, 0, 0, "/ space enter"));
        assertEquals(blankMiddle(blanks, 0, 4), targetAfter(regularExpressionSearch, blanks, 0, 8,
                "+leftshift / -leftshift space enter"));
    }

    @Test
    void aCharacterThatIsNotOnTheLineMovesNothing() throws IOException {
        assertEquals(middle(prose, 1, 0), targetAfter(prose, 1, 0, "f z"));
    }

    @Test
    void aKeyThatTypesNoCharacterEndsTheSearchAndTheMultiplier() throws IOException {
        assertEquals(middle(prose, 0, 4), targetAfter(prose, 0, 0, "3 f esc w"));
        assertEquals(middle(prose, 0, 4), targetAfter(prose, 0, 4, "f leftarrow"));
    }

    /** On fr-azerty, ^ is a dead key: f, ^ and e go to ê. */
    @Test
    void fGoesToTheCharacterOfADeadKeyAndTheKeyAfterIt() throws IOException {
        List<String> page = List.of("La fête est là.");
        MousemasterHarness harness = openOnLayout("fr-azerty", page);
        harness.keys("f ^ e");
        assertEquals(middle(page, 0, 4), harness.target());
    }

    /** On fr-azerty, Shift and é type 2, and Shift and : type /. */
    @Test
    void aCountAndASearchTakeTheKeysThatALayoutTypesWithShift() throws IOException {
        MousemasterHarness harness = openOnLayout("fr-azerty", prose);
        harness.keys("+leftshift é -leftshift j");
        assertEquals(middle(prose, 2, 0), harness.target());
        harness.keys("+leftshift : -leftshift b e s t enter");
        assertEquals(middle(prose, 1, 11), harness.target());
    }

    /** On fr-azerty, Shift and ( type 5. */
    @Test
    void aDigitThatALayoutTypesWithShiftDoesNotRunTheCommandOfItsKey() throws IOException {
        MousemasterHarness harness = openOnLayout("fr-azerty", prose);
        harness.keys("+leftshift ( -leftshift l");
        assertEquals(middle(prose, 0, 5), harness.target());
    }

    /** On fr-azerty, Shift and & type 1, and Shift and é type 2. */
    @Test
    void twoDigitsThatALayoutTypesWithShiftMakeOneCount() throws IOException {
        MousemasterHarness harness = openOnLayout("fr-azerty", prose);
        harness.keys("+leftshift & -leftshift +leftshift é -leftshift l");
        assertEquals(middle(prose, 0, 12), harness.target());
    }

    /** On fr-azerty, AltGr and _ type a backslash, and AltGr and ( type [. */
    @Test
    void aKeyThatALayoutTypesWithAltGrDoesNotRunTheCommandOfItsKey() throws IOException {
        MousemasterHarness harness = open("forced-active-keyboard-layout=fr-azerty", code, 0, 13);
        harness.keys("+rightalt _ -rightalt");
        assertEquals(middle(code, 0, 13), harness.target());
        harness.keys("+rightalt ( -rightalt (");
        assertEquals(middle(code, 0, 11), harness.target());
    }

    /** On de-qwertz, Shift and # type the quote. */
    @Test
    void theQuoteThatALayoutTypesWithShiftDoesNotSearch() throws IOException {
        MousemasterHarness harness = open("forced-active-keyboard-layout=de-qwertz", prose, 1, 29);
        harness.keys("+leftshift # -leftshift");
        assertEquals(middle(prose, 1, 29), harness.target());
        assertEquals("<table cellpadding=3><tr><td>'</table>", statusText(harness));
    }

    /** On fr-azerty, ^ and ¨ (Shift and ^) are dead keys, and AltGr and é are the dead key ~. */
    @Test
    void aDeadKeyDoesNotWaitWhereAKeyIsACommand() throws IOException {
        MousemasterHarness harness = open("forced-active-keyboard-layout=fr-azerty", prose, 0, 4);
        harness.keys("^");
        assertEquals(middle(prose, 0, 0), harness.target());
        harness.keys("d");
        assertEquals("<table cellpadding=3><tr><td>d</table>", statusText(harness));
        harness.keys("esc +leftshift ^ -leftshift d");
        assertEquals("<table cellpadding=3><tr><td>d</table>", statusText(harness));
        harness.keys("esc g +rightalt é -rightalt");
        assertEquals("<table cellpadding=3><tr><td>g~</table>", statusText(harness));
    }

    @Test
    void rWaitsForTheKeyAfterADeadKey() throws IOException {
        MousemasterHarness harness = openOnLayout("fr-azerty", List.of("La fete est la."));
        harness.keys("r ^");
        assertEquals("vim-replace-character-mode", harness.modeName());
        harness.keys("e wait-300");
        assertEquals("vim-mode", harness.modeName());
    }

    /** On the macOS layout U.S., Option+2 is ™, Shift+Option+2 is €, Option+e is the dead key ´. */
    @Test
    void fGoesToACharacterThatOptionTypesOnMacos() throws IOException {
        List<String> page = List.of("Price™ or 5€ for a café");
        MousemasterHarness harness = openOnLayout("en-t-k0-osx", page);
        harness.keys("f +leftalt 2 -leftalt");
        assertEquals(middle(page, 0, 5), harness.target());
        harness.keys("f +leftshift +leftalt 2 -leftalt -leftshift");
        assertEquals(middle(page, 0, 11), harness.target());
        harness.keys("f +leftalt e -leftalt e");
        assertEquals(middle(page, 0, 22), harness.target());
    }

    /** On the macOS layout German, Shift+Option+e types ‰ and Option+l types @. */
    @Test
    void fGoesToACharacterThatOptionTypesOnTheMacosLayoutGerman() throws IOException {
        List<String> page = List.of("Rate 5‰ an a@b");
        MousemasterHarness harness = openOnLayout("de-t-k0-osx", page);
        harness.keys("f +leftshift +leftalt e -leftalt -leftshift");
        assertEquals(middle(page, 0, 6), harness.target());
        harness.keys("f +leftalt l -leftalt");
        assertEquals(middle(page, 0, 12), harness.target());
    }

    /** On the macOS layout U.S., Option+l types ¬, and Ò with Caps Lock on. */
    @Test
    void capslockChangesTheCharacterThatOptionTypes() throws IOException {
        List<String> page = List.of("x ¬ or Ò");
        MousemasterHarness harness = openOnLayout("en-t-k0-osx", page);
        harness.keys("f +leftalt l -leftalt");
        assertEquals(middle(page, 0, 2), harness.target());
        harness.setCapslockOn(true);
        harness.keys("f +leftalt l -leftalt");
        assertEquals(middle(page, 0, 7), harness.target());
    }

    /** On macOS, AltGr is Option on either side: a left Option press keeps the dead key. */
    @Test
    void aLeftOptionPressKeepsADeadKeyWaitingOnMacos() throws IOException {
        List<String> page = List.of("x é e");
        MousemasterHarness harness = openOnLayout("en-t-k0-osx", page);
        harness.keys("f +leftalt e -leftalt +leftalt -leftalt e");
        assertEquals(middle(page, 0, 2), harness.target());
    }

    /** The target goes to the middle of the first character of the match. */
    @Test
    void slashATextAndEnterGoToTheNextMatch() throws IOException {
        assertEquals(middle(prose, 1, 19), targetAfter(prose, 0, 0, "/ t i m e s enter"));
    }

    /** A search is a regular expression: vim runs of the same patterns in the vim syntax. */
    @Test
    void aSearchIsARegularExpression() throws IOException {
        assertEquals(middle(numberedLines, 9, 5), targetAfter(regularExpressionSearch,
                numberedLines, 0, 0, "/ backslash d backslash d enter"));
    }

    /** Without (?i), the uppercase I and T would find no it. */
    @Test
    void anInlineFlagOfASearchIgnoresTheCase() throws IOException {
        assertEquals(middle(prose, 1, 26), targetAfter(regularExpressionSearch, prose, 0, 0,
                "/ +leftshift 9 / -leftshift i +leftshift 0 i t -leftshift enter n"));
    }

    /** As \zs of vim: the match starts after the lookbehind. */
    @Test
    void aSearchWithALookbehindPutsTheTargetAfterIt() throws IOException {
        assertEquals(middle(prose, 1, 20), targetAfter(regularExpressionSearch, prose, 0, 0,
                "/ +leftshift 9 / , -leftshift = t +leftshift 0 -leftshift i m e s enter"));
    }

    @Test
    void lAfterASearchGoesToTheSecondCharacterOfTheMatch() throws IOException {
        List<String> page = List.of("virtual-key.till=released");
        assertEquals(middle(page, 0, 18), targetAfter(page, 0, 0, "/ r e l e a s e d enter l"));
    }

    /** N goes back one match, and not also forward. */
    @Test
    void nAndShiftNGoToTheNextAndThePreviousMatch() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i m e s enter n");
        assertEquals(middle(prose, 2, 3), harness.target());
        harness.ranCommands().clear();
        harness.keys("+leftshift n -leftshift");
        assertEquals(middle(prose, 1, 19), harness.target());
        assertFalse(harness.ranCommands()
                           .contains(new Command.SwitchMode("vim-next-match-mode")));
    }

    /** vim 9.2: Enter in an empty field searches again, forward after / and backward after ?. */
    @Test
    void slashAndEnterWithNoTextRepeatTheSearchBefore() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i m e s enter / enter");
        assertEquals(middle(prose, 2, 3), harness.target());
        harness.keys("+leftshift / -leftshift enter");
        assertEquals(middle(prose, 1, 19), harness.target());
    }

    /** ? does not also run /. Of the four matches of the, n goes to the one before. */
    @Test
    void questionMarkSearchesBackwardAndThenNGoesOnBackward() throws IOException {
        MousemasterHarness harness = open(prose, 3, 0);
        harness.keys("+leftshift / -leftshift t h e enter");
        assertEquals(middle(prose, 1, 33), harness.target());
        assertFalse(harness.ranCommands().contains(new Command.SwitchMode("vim-search-mode")));
        harness.keys("n");
        assertEquals(middle(prose, 1, 7), harness.target());
    }

    /**
     * The fs of offset is inside a word: the search goes first to File System, which starts a
     * word. n then goes to the next match on the screen.
     */
    @Test
    void aSearchGoesFirstToAMatchOfTheBestScore() throws IOException {
        List<String> page = List.of("an offset", "the File System");
        MousemasterHarness harness = open(page, 0, 0);
        harness.keys("/ f s enter");
        assertEquals(middle(page, 1, 4), harness.target());
        harness.keys("n");
        assertEquals(middle(page, 0, 5), harness.target());
    }

    /** T and b start The and brown. In the second line, the t of It is inside the word. */
    @Test
    void slashSearchesByTheStartsOfTheWords() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t b enter");
        assertEquals(middle(prose, 1, 7), harness.target());
        harness.keys("n");
        assertEquals(middle(prose, 0, 0), harness.target());
    }

    /** th also matches as a regular expression: n of a regular expression does not also run. */
    @Test
    void nOfAWordStartsSearchGoesToTheNextMatchOnce() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t h enter n");
        assertEquals(middle(prose, 1, 7), harness.target());
    }

    /** With vimwordstartssearch released, t.e finds the twe of between. */
    @Test
    void aSearchAfterAReleaseOfVimwordstartssearchIsARegularExpression() throws IOException {
        MousemasterHarness harness = open(
                "vim-mode.macro.regularexpressionsearch=+f13 -> ~vimwordstartssearch", prose, 0, 0);
        harness.keys("/ t b enter f13 / t . e enter n");
        assertEquals(middle(prose, 3, 20), harness.target());
    }

    /** As a regular expression, tb has no match. Ctrl+G does not also go to the next match of
     *  th as a regular expression. */
    @Test
    void ctrlGGoesToTheNextMatchByTheStartsOfTheWords()
            throws IOException {
        for (Map.Entry<String, Point> keysAndTarget : Map.of(
                "/ t b +leftctrl g -leftctrl enter", middle(prose, 0, 0),
                "/ t h +leftctrl g -leftctrl enter", middle(prose, 1, 7)).entrySet()) {
            MousemasterHarness harness = open(prose, 0, 0);
            harness.keys(keysAndTarget.getKey());
            assertEquals(keysAndTarget.getValue(), harness.target(), keysAndTarget.getKey());
        }
    }

    /** * searches \bthe\b: by the starts of the words, it has no match. */
    @Test
    void starMakesNUseARegularExpression() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t b enter +leftshift 8 -leftshift n");
        assertEquals(middle(prose, 0, 0), harness.target());
    }

    /** After *, Escape and Enter in an empty field keep the regular expression of the search. */
    @Test
    void escapeAndEnterInAnEmptyFieldKeepTheKindOfTheLastSearch() throws IOException {
        for (Map.Entry<String, Point> keysAndTarget : Map.of(
                "/ x esc n", middle(prose, 0, 0),
                "/ enter n", middle(prose, 0, 31)).entrySet()) {
            MousemasterHarness harness = open(prose, 1, 7);
            harness.keys("+leftshift 8 -leftshift " + keysAndTarget.getKey());
            assertEquals(keysAndTarget.getValue(), harness.target(), keysAndTarget.getKey());
        }
    }

    /** The search of a regular expression does not also repeat: th matches as one too. */
    @Test
    void enterInAnEmptyFieldRepeatsAWordStartsSearchOnce() throws IOException {
        for (Map.Entry<String, Point> keysAndTarget : Map.of(
                "/ t h enter / enter", middle(prose, 1, 7),
                "/ t h enter +leftshift / -leftshift enter", middle(prose, 0, 0)).entrySet()) {
            MousemasterHarness harness = open(prose, 0, 0);
            harness.keys(keysAndTarget.getKey());
            assertEquals(keysAndTarget.getValue(), harness.target(), keysAndTarget.getKey());
        }
    }

    /** The marks are on T and b of The quick brown, and on t and b of the best. */
    @Test
    void dashesJoinTheFragmentsOfEachMatchOfAWordStartsSearch() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t b enter");
        assertEquals(List.of(new Rectangle(0, 0, 10, 20), new Rectangle(100, 0, 10, 20),
                        new Rectangle(70, 20, 10, 20), new Rectangle(110, 20, 10, 20)),
                drawnRectangles(harness, "match-fragments-indicator"));
        assertEquals(List.of(new Rectangle(10, 0, 90, 20), new Rectangle(80, 20, 30, 20)),
                drawnRectangles(harness, "match-gaps-indicator"));
    }

    /** worst ends the second line, and of starts the third line. */
    @Test
    void aSearchOfTwoWordsFindsThemOverALineBreak() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ w o r s t space o f enter");
        assertEquals(middle(prose, 1, 37), harness.target());
        List<Rectangle> cells =
                List.of(new Rectangle(370, 20, 50, 20), new Rectangle(0, 40, 20, 20));
        assertEquals(cells, drawnRectangles(harness, "match-fragments-indicator"));
        assertEquals(List.of(), drawnRectangles(harness, "match-gaps-indicator"));
        harness.keys("w");
        assertEquals(middle(prose, 2, 0), harness.target());
        assertEquals(cells, drawnRectangles(harness, "target-match-indicator"));
    }

    @Test
    void aSearchOfTheFirstLettersOfWordsFindsThemOverALineBreak() throws IOException {
        List<String> lines = List.of("Le Point", "Hommage : Marine Le", "Pen parle");
        MousemasterHarness harness = open(lines, 0, 0);
        harness.keys("/ m p enter");
        assertEquals(middle(lines, 1, 10), harness.target());
        assertEquals(List.of(new Rectangle(100, 20, 10, 20), new Rectangle(0, 40, 10, 20)),
                drawnRectangles(harness, "match-fragments-indicator"));
        assertEquals(List.of(new Rectangle(110, 20, 80, 20)),
                drawnRectangles(harness, "match-gaps-indicator"));
        harness.keys("g g / l p enter");
        assertEquals(middle(lines, 1, 17), harness.target());
        harness.keys("n");
        assertEquals(middle(lines, 0, 0), harness.target());
    }

    @Test
    void gnSelectsAMatchOnTwoLines() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ w o r s t space o f enter g g 0 g n");
        assertEquals(middle(prose, 2, 1), harness.target());
        harness.keys("y");
        assertEquals("worst\nof", harness.clipboardText());
    }

    @Test
    void ctrlRThenCtrlWCompletesTheWordAtTheEndOfAMatchOnTwoLines() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ w o r s t space o f space t +leftctrl r w -leftctrl");
        assertEquals("worst of times", harness.fieldText());
    }

    @Test
    void gThenAThenCClicksEachMatchOfAWordStartsSearch() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t b enter g a c wait-500");
        assertEquals(List.of(middle(prose, 0, 5), middle(prose, 0, 5), middle(prose, 1, 9),
                middle(prose, 1, 9)), harness.leftButtonPoints());
    }

    @Test
    void ctrlRThenSlashPutsTheLastSearchInTheField() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i m e s enter / +leftctrl r -leftctrl /");
        assertEquals("times", harness.fieldText());
    }

    @Test
    void ctrlRThenPlusOrAsteriskPutsTheClipboardInTheField() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.setClipboardText("of");
        harness.keys("/ +leftctrl r -leftctrl plus +leftctrl r -leftctrl asterisk");
        assertEquals("ofof", harness.fieldText());
    }

    /** As in vim, a key after Ctrl+R that names no text puts nothing, and Escape stays in the
     *  search. */
    @Test
    void aKeyAfterCtrlRThatPutsNothingDoesNotRunItsCommand() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i +leftctrl r -leftctrl esc +leftctrl r -leftctrl x m");
        assertEquals("vim-search-mode", harness.modeName());
        assertEquals("tim", harness.fieldText());
    }

    @Test
    void ctrlRThenCtrlWCompletesTheWordAtTheEndOfTheMatch() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ b r o w n space f +leftctrl r w -leftctrl");
        assertEquals("brown fox", harness.fieldText());
    }

    @Test
    void ctrlRThenCtrlWWithoutAMatchPutsTheWordAtTheCursor() throws IOException {
        MousemasterHarness harness = open(prose, 0, 5);
        harness.keys("/ +leftctrl r w -leftctrl");
        assertEquals("quick", harness.fieldText());
    }

    @Test
    void ctrlRThenCtrlAPutsAllOfTheLongWordAtTheEndOfTheMatch() throws IOException {
        MousemasterHarness harness = open(code, 0, 0);
        harness.keys("/ f o o +leftctrl r a -leftctrl");
        assertEquals("foofoo_bar.baz();", harness.fieldText());
    }

    @Test
    void ctrlRThenCtrlLPutsTheLineOfTheMatchAndDoesNotScan() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ s h o r t +leftctrl r l -leftctrl");
        assertEquals("shortA short line sits between two long lines here.", harness.fieldText());
        assertFalse(harness.ranCommands().contains(new Scan()));
    }

    @Test
    void ctrlRThenCtrlWInASearchOfAVisualModeKeepsTheSelection() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("v / q u +leftctrl r w -leftctrl");
        assertEquals("quick", harness.fieldText());
        harness.keys("enter y");
        assertEquals("The q", harness.clipboardText());
    }

    @Test
    void backspaceInAnEmptySearchFieldLeavesTheSearch() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t backspace");
        assertEquals("vim-search-mode", harness.modeName());
        harness.keys("backspace");
        assertEquals("vim-mode", harness.modeName());
    }

    /** The two times of the text, and the first one is the target match. */
    @Test
    void theMatchesHaveALineAndTheTargetMatchAFill() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i m e s enter");
        assertEquals(List.of(new Rectangle(190, 20, 50, 20), new Rectangle(30, 40, 50, 20)),
                drawnRectangles(harness, "match-fragments-indicator"));
        assertEquals(List.of(new Rectangle(190, 20, 50, 20)),
                drawnRectangles(harness, "target-match-indicator"));
    }

    @Test
    void theTargetBoxIsOverTheMarksOfTheMatches() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i m e s enter");
        IndicatorConfiguration indicator = harness.drawnIndicator();
        for (String layerName : matchLayerNames)
            assertTrue(indicator.layerByName().get(layerName).z() <
                       indicator.layerByName().get("target-indicator").z(), layerName);
    }

    /** The bar hides the text under it, and so the marks of that text. */
    @Test
    void theMarksOfTheMatchesAreUnderTheBar() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i m e s enter");
        IndicatorConfiguration indicator = harness.drawnIndicator();
        for (String layerName : matchLayerNames)
            assertTrue(indicator.layerByName().get(layerName).z() <
                       indicator.layerByName().get("bar-indicator").z(), layerName);
        assertTrue(indicator.layerByName().get("target-indicator").z() <
                   indicator.layerByName().get("bar-indicator").z());
    }

    @Test
    void theLensIsOverTheMarksOfTheMatches() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i m e s enter");
        IndicatorConfiguration indicator = harness.drawnIndicator();
        for (String layerName : matchLayerNames)
            assertTrue(indicator.layerByName().get(layerName).z() <
                       indicator.layerByName().get("lens-indicator").z(), layerName);
    }

    @Test
    void theCountShowsTheIndexOfTheTargetMatchAndTheNumberOfMatches() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        assertFalse(countLayer(harness).enabled());
        harness.keys("/ t i m e s enter");
        assertTrue(countLayer(harness).enabled());
        assertEquals("<table cellpadding=3><tr><td>[1/2]</table>", countLayer(harness).text());
        harness.keys("n");
        assertEquals("<table cellpadding=3><tr><td>[2/2]</table>", countLayer(harness).text());
        harness.keys("/ z z z");
        assertFalse(countLayer(harness).enabled());
    }

    @Test
    void theMatchesStayWhileFWaitsForItsCharacter() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i m e s enter f");
        assertEquals(List.of(new Rectangle(190, 20, 50, 20), new Rectangle(30, 40, 50, 20)),
                drawnRectangles(harness, "match-fragments-indicator"));
        assertEquals("<table cellpadding=3><tr><td>[1/2]</table>", countLayer(harness).text());
    }

    @Test
    void ctrlLHidesTheMarksOfTheMatchesAndNShowsThemAgain() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i m e s enter +leftctrl l -leftctrl");
        assertMarksOfTheMatchesShow(harness, false);
        harness.keys("n");
        assertMarksOfTheMatchesShow(harness, true);
    }

    @Test
    void aSearchShowsTheMarksThatCtrlLHid() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i m e s enter +leftctrl l -leftctrl / t");
        assertMarksOfTheMatchesShow(harness, true);
    }

    @Test
    void theMarksOfTheLastSearchHideWhenTheVimModeEnds() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i m e s enter esc wait-100");
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-100");
        assertMarksOfTheMatchesShow(harness, false);
        harness.keys("n");
        assertMarksOfTheMatchesShow(harness, true);
    }

    @Test
    void aCanceledSearchDoesNotShowTheMarksOfTheLastOne() throws IOException {
        for (String cancelKey : List.of("esc", "backspace")) {
            MousemasterHarness harness = open(prose, 0, 0);
            harness.keys("/ t i m e s enter +leftctrl l -leftctrl / " + cancelKey);
            assertEquals("vim-mode", harness.modeName());
            assertMarksOfTheMatchesShow(harness, false);
        }
    }

    @Test
    void aJumpAndGAShowTheirMarksWhileThoseOfTheLastSearchAreHidden() throws IOException {
        for (String keys : List.of("s t", "g a")) {
            MousemasterHarness harness = open(prose, 0, 0);
            harness.keys("/ t i m e s enter +leftctrl l -leftctrl " + keys);
            assertMarksOfTheMatchesShow(harness, true);
        }
    }

    /** vim 9.2: * on was goes to the other was, then back to the first one. */
    @Test
    void starGoesToTheNextMatchOfTheWordAndWraps() throws IOException {
        MousemasterHarness harness = open(prose, 1, 3);
        harness.keys("+leftshift 8 -leftshift");
        assertEquals(middle(prose, 1, 29), harness.target());
        harness.keys("+leftshift 8 -leftshift");
        assertEquals(middle(prose, 1, 3), harness.target());
    }

    @Test
    void starInTheMiddleOfAWordSearchesTheWord() throws IOException {
        assertEquals(middle(prose, 1, 29), targetAfter(prose, 1, 4, "+leftshift 8 -leftshift"));
    }

    /** The count goes to the search and not to the word: the second match after the. */
    @Test
    void aCountBeforeStarSkipsMatches() throws IOException {
        assertEquals(middle(prose, 1, 33), targetAfter(prose, 0, 31, "2 +leftshift 8 -leftshift"));
    }

    /** vim 9.2: # goes from the start of the word, and n then goes on backward. */
    @Test
    void hashGoesToTheMatchBeforeAndNThenSearchesBackward() throws IOException {
        MousemasterHarness harness = open(prose, 1, 34);
        harness.keys("+leftshift 3 -leftshift");
        assertEquals(middle(prose, 1, 7), harness.target());
        harness.keys("n");
        assertEquals(middle(prose, 0, 31), harness.target());
    }

    /** vim 9.2: * finds only the whole word line, and g* also finds lines. */
    @Test
    void starFindsTheWholeWordAndGStarAlsoTheLongerWords() throws IOException {
        assertEquals(middle(words, 0, 8), targetAfter(words, 0, 8, "+leftshift 8 -leftshift"));
        assertEquals(middle(words, 0, 35), targetAfter(words, 0, 8, "g +leftshift 8 -leftshift"));
    }

    @Test
    void starFindsTheWholeWordWithALetterWithADiacritic() throws IOException {
        assertEquals(middle(words, 1, 26), targetAfter(words, 1, 5, "+leftshift 8 -leftshift"));
    }

    /** vim searches the word y after the period. Here the word is the period, and only it. */
    @Test
    void starOnASignSearchesTheSign() throws IOException {
        assertEquals(middle(words, 2, 7), targetAfter(words, 2, 1, "+leftshift 8 -leftshift"));
    }

    @Test
    void starCopiesTheWordOnlyToTheSearch() throws IOException {
        MousemasterHarness harness = open(prose, 1, 3);
        harness.setClipboardText("clipboard");
        harness.keys("+leftshift 8 -leftshift");
        assertEquals("clipboard", harness.clipboardText());
        harness.keys("n");
        assertEquals(middle(prose, 1, 3), harness.target());
    }

    /** vim 9.2: gD goes to the first total, and n then to the next one. */
    @Test
    void gShiftDGoesToTheFirstMatchOfTheText() throws IOException {
        MousemasterHarness harness = open(code, 1, 4);
        harness.keys("g +leftshift d -leftshift");
        assertEquals(middle(code, 0, 0), harness.target());
        harness.keys("n");
        assertEquals(middle(code, 1, 4), harness.target());
    }

    @Test
    void aMotionMovesTheTargetAndNotTheMouse() throws IOException {
        MousemasterHarness harness = open(prose, 1, 33);
        harness.mousePoints().clear();
        harness.keys("g +leftshift d -leftshift wait-100 w j");
        assertEquals(middle(prose, 1, 4), harness.target());
        assertEquals(List.of(), harness.mousePoints());
    }

    @Test
    void withVimmousefollowstargetTheMouseFollowsTheTarget() throws IOException {
        for (String keys : List.of("w j", "/ d o g enter", "s d o g enter", "v w", "v w esc")) {
            MousemasterHarness harness =
                    open("virtual-key.vimmousefollowstarget=pressed", prose, 0, 0);
            harness.keys(keys + " wait-100");
            assertNotEquals(middle(prose, 0, 0), harness.target(), keys);
            assertEquals(harness.target(), harness.mouse(), keys);
        }
    }

    @Test
    void zmMakesTheMouseFollowTheTargetAndZmAgainKeepsItStill() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.keys("z m wait-100");
        assertEquals(harness.target(), harness.mouse());
        harness.keys("w wait-100");
        assertEquals(harness.target(), harness.mouse());
        harness.keys("z m w wait-100");
        assertNotEquals(harness.target(), harness.mouse());
    }

    /** A configuration can give these keys to its modes. */
    @Test
    void withShiftCtrlCAndCtrlMDoNotRun() throws IOException {
        for (String key : List.of("c", "m")) {
            MousemasterHarness harness = open(prose, 0, 4);
            harness.keys("+leftctrl +leftshift " + key + " -leftshift -leftctrl wait-100");
            assertEquals("vim-mode", harness.modeName(), key);
            assertEquals(middle(prose, 0, 4), harness.target(), key);
        }
    }

    /** A count goes to the n-th match from the last one. */
    @Test
    void cycleLastGoesToTheLastMatch() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(
                Files.readString(Path.of("src/test/resources/vim-only.properties")) +
                "\nvim-mode.cycle-last.vim-search-pattern=+f12\n");
        MousemasterHarness harness = new MousemasterHarness(configurationPath,
                List.of(block(prose)));
        Point start = middle(prose, 0, 0);
        harness.moveMouse((int) start.x(), (int) start.y());
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl / t i m e s enter f12");
        assertEquals(middle(prose, 2, 3), harness.target());
        harness.keys("2 f12");
        assertEquals(middle(prose, 1, 19), harness.target());
    }

    /** As the start of the function of vim, the start of the block. */
    @Test
    void gdGoesToTheFirstMatchOfTheBlock() throws IOException {
        List<TextBlock> blocks = List.of(MousemasterHarness.block(0, 0, "total = 1"),
                MousemasterHarness.block(0, 200, "x = total", "y = total"));
        Point secondTotal = new Point(4.5 * MousemasterHarness.columnWidth,
                200 + 1.5 * MousemasterHarness.lineHeight);
        MousemasterHarness harness =
                openBlocks(blocks, (int) secondTotal.x(), (int) secondTotal.y());
        harness.keys("g d");
        assertEquals(new Point(secondTotal.x(), 200 + MousemasterHarness.lineHeight / 2),
                harness.target());
        harness.moveMouse((int) secondTotal.x(), (int) secondTotal.y());
        harness.keys("g +leftshift d -leftshift");
        assertEquals(new Point(MousemasterHarness.columnWidth / 2,
                MousemasterHarness.lineHeight / 2), harness.target());
    }

    /** vim 9.2: gn selects the next times, and the target goes to its end. */
    @Test
    void gnSelectsTheNextMatch() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i m e s enter g g 0 g n");
        assertEquals("vim-visual-mode", harness.modeName());
        assertEquals(middle(prose, 1, 23), harness.target());
        harness.keys("y");
        assertEquals("times", harness.clipboardText());
    }

    /** vim 9.2: gN selects the times before, and the target goes to its start. */
    @Test
    void gShiftNSelectsTheMatchBeforeWithTheTargetAtItsStart() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i m e s enter +leftshift g -leftshift 0 g +leftshift n -leftshift");
        assertEquals(middle(prose, 2, 3), harness.target());
        harness.keys("y");
        assertEquals("times", harness.clipboardText());
    }

    /** vim 9.2: in a match, gn and gN select it. */
    @Test
    void gnAndGShiftNInAMatchSelectIt() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i m e s enter l l g n");
        assertEquals(middle(prose, 1, 23), harness.target());
        harness.keys("esc h h g +leftshift n -leftshift");
        assertEquals(middle(prose, 1, 19), harness.target());
        harness.keys("y");
        assertEquals("times", harness.clipboardText());
    }

    /** No selection stays: after l, v then y copies only the character of the target. */
    @Test
    void gnWithNoMatchChangesNothing() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.keys("/ z z z enter g n");
        assertEquals("vim-mode", harness.modeName());
        assertEquals(middle(prose, 0, 4), harness.target());
        harness.keys("l v y");
        assertEquals("u", harness.clipboardText());
    }

    /** vim 9.2: the selection goes to the end of the next times, and then of the times after. */
    @Test
    void gnInASelectionTakesItToTheEndOfTheNextMatch() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i m e s enter g g 0 v l l g n");
        assertEquals(middle(prose, 1, 23), harness.target());
        harness.keys("g n y");
        assertEquals(String.join("\n", prose.get(0), prose.get(1), "of times"),
                harness.clipboardText());
    }

    /** vim 9.2 selects only the second match. Here the count selects two, as for a word. */
    @Test
    void aCountBeforeGnSelectsThatNumberOfMatches() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i m e s enter g g 0 2 g n y");
        assertEquals("times, it was the worst\nof times", harness.clipboardText());
    }

    /** Without \b: the selected wa also finds the wa of the other was. */
    @Test
    void starInASelectionSearchesTheSelectedTextAndEndsTheSelection() throws IOException {
        MousemasterHarness harness = open(prose, 1, 3);
        harness.setClipboardText("clipboard");
        harness.keys("v l +leftshift 8 -leftshift");
        assertEquals("vim-mode", harness.modeName());
        assertEquals(middle(prose, 1, 29), harness.target());
        assertEquals("clipboard", harness.clipboardText());
    }

    @Test
    void hashInASelectionSearchesTheSelectedTextBackward() throws IOException {
        MousemasterHarness harness = open(prose, 1, 29);
        harness.keys("v l l +leftshift 3 -leftshift");
        assertEquals("vim-mode", harness.modeName());
        assertEquals(middle(prose, 1, 3), harness.target());
    }

    private static void assertMarksOfTheMatchesShow(MousemasterHarness harness, boolean show) {
        for (String layerName : matchLayerNames)
            assertEquals(show,
                    harness.drawnIndicator().layerByName().get(layerName).enabled(), layerName);
        assertEquals(show, countLayer(harness).enabled());
    }

    private static IndicatorLayerConfiguration countLayer(MousemasterHarness harness) {
        return harness.drawnIndicator().layerByName().get("count-indicator");
    }

    @Test
    void nReadsTheLeftColumnToItsEndBeforeTheRightColumn() throws IOException {
        MousemasterHarness harness = openBlocks(twoColumns, 5, 10);
        harness.keys("/ c a t enter");
        assertEquals(new Point(5, 50), harness.target());
        harness.keys("n");
        assertEquals(new Point(405, 30), harness.target());
    }

    /** The left column has a match at the height of the target: n does not go there. */
    @Test
    void nFromALineWithNoMatchGoesToTheNextMatchOfItsColumn() throws IOException {
        MousemasterHarness harness = openBlocks(twoColumns, 405, 10);
        harness.keys("/ c a t enter");
        assertEquals(new Point(405, 30), harness.target());
    }

    @Test
    void aSearchFindsATextWithASpace() throws IOException {
        assertEquals(middle(prose, 1, 16),
                targetAfter(prose, 0, 0, "/ o f space t i m e s enter"));
    }

    /** The a of lazy and was is no match. */
    @Test
    void anUppercaseLetterOfASearchFindsOnlyItself() throws IOException {
        assertEquals(middle(prose, 3, 0),
                targetAfter(prose, 0, 0, "/ +leftshift a -leftshift enter"));
    }

    @Test
    void aLowercaseLetterOfASearchFindsItWithADiacritic() throws IOException {
        List<String> page = List.of("x café");
        assertEquals(middle(page, 0, 5), targetAfter(page, 0, 0, "/ e enter"));
    }

    @Test
    void aSearchWithNoMatchAndThenNMoveNothing() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ q q enter");
        assertEquals(middle(prose, 0, 0), harness.target());
        assertEquals("vim-mode", harness.modeName());
        harness.keys("n");
        assertEquals(middle(prose, 0, 0), harness.target());
        assertEquals("vim-mode", harness.modeName());
    }

    @Test
    void nWithoutASearchFailsAndMovesNothing() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("+n");
        assertEquals(middle(prose, 0, 0), harness.target());
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_COMMAND_FAILED));
    }

    @Test
    void escapeInTheSearchFieldKeepsTheSearchBefore() throws IOException {
        assertEquals(middle(prose, 2, 3),
                targetAfter(prose, 0, 0, "/ t i m e s enter / o f esc n"));
    }

    @Test
    void ctrlGGoesToTheNextMatchWhileYouTypeAndEnterStaysOnIt() throws IOException {
        assertEquals(middle(prose, 2, 3),
                targetAfter(prose, 0, 0, "/ t i m e s +leftctrl g -leftctrl enter"));
    }

    /** The search wraps, as vim with wrapscan. */
    @Test
    void ctrlGAndNAfterTheLastMatchGoToTheFirstMatch() throws IOException {
        assertEquals(middle(prose, 1, 19), targetAfter(prose, 0, 0,
                "/ t i m e s +leftctrl g -leftctrl +leftctrl g -leftctrl enter"));
        assertEquals(middle(prose, 1, 19), targetAfter(prose, 0, 0, "/ t i m e s enter n n"));
    }

    @Test
    void escapeAfterCtrlGPutsTheTargetBack() throws IOException {
        assertEquals(middle(prose, 0, 0),
                targetAfter(prose, 0, 0, "/ t i m e s +leftctrl g -leftctrl esc"));
    }

    @Test
    void aLetterAfterCtrlGCountsFromTheMatchThatCtrlGLeft() throws IOException {
        List<String> page = List.of("xx ta tb ta");
        assertEquals(middle(page, 0, 9),
                targetAfter(page, 0, 0, "/ t +leftctrl g -leftctrl a enter"));
    }

    /** The second tb still matches t, but the count starts from the first tb. */
    @Test
    void backspaceAfterCtrlGCountsFromTheMatchThatCtrlGLeft() throws IOException {
        List<String> page = List.of("z tb tc tb");
        assertEquals(middle(page, 0, 5),
                targetAfter(page, 0, 0, "/ t b +leftctrl g -leftctrl backspace enter"));
    }

    @Test
    void aLetterAfterCtrlTCountsFromTheCharacterBeforeTheMatch() throws IOException {
        List<String> page = List.of("x ta ta ta tb");
        assertEquals(middle(page, 0, 5), targetAfter(page, 0, 0,
                "/ t +leftctrl g -leftctrl +leftctrl g -leftctrl +leftctrl t -leftctrl a enter"));
    }

    @Test
    void backspaceAfterCtrlGWrapsCountsFromTheCharacterBeforeTheMatch() throws IOException {
        List<String> page = List.of("tc tb x tb");
        assertEquals(middle(page, 0, 3),
                targetAfter(page, 0, 6, "/ t b +leftctrl g -leftctrl backspace enter"));
    }

    @Test
    void backspaceAfterCtrlTInABackwardSearchCountsFromTheMatchThatCtrlTLeft()
            throws IOException {
        List<String> page = List.of("tb tc tb z");
        assertEquals(middle(page, 0, 3), targetAfter(page, 0, 9,
                "+leftshift / -leftshift t b +leftctrl t -leftctrl backspace enter"));
    }

    /** A Ctrl+G that wraps counts from next to the new match, but a Ctrl+T does not. */
    @Test
    void backspaceAfterCtrlTWrapsInABackwardSearchCountsFromTheMatchThatCtrlTLeft()
            throws IOException {
        List<String> page = List.of("tc tb x tb");
        assertEquals(middle(page, 0, 0), targetAfter(page, 0, 6,
                "+leftshift / -leftshift t b +leftctrl t -leftctrl backspace enter"));
    }

    @Test
    void noMatchAfterCtrlGPutsTheTargetOnTheMatchThatCtrlGLeft() throws IOException {
        List<String> page = List.of("xx ta tb ta");
        assertEquals(middle(page, 0, 3),
                targetAfter(page, 0, 0, "/ t +leftctrl g -leftctrl q enter"));
    }

    @Test
    void noMatchAfterCtrlTPutsTheTargetOnTheCharacterBeforeTheMatch() throws IOException {
        List<String> page = List.of("xtatbta");
        assertEquals(middle(page, 0, 0), targetAfter(page, 0, 0,
                "/ t +leftctrl g -leftctrl +leftctrl t -leftctrl q enter"));
    }

    @Test
    void noMatchAfterCtrlGInABackwardSearchPutsTheTargetOnTheCharacterAfterTheFirstOne()
            throws IOException {
        List<String> page = List.of("ta tb ta x");
        assertEquals(middle(page, 0, 7), targetAfter(page, 0, 9,
                "+leftshift / -leftshift t +leftctrl t -leftctrl +leftctrl g -leftctrl q enter"));
    }

    @Test
    void aLetterAfterCtrlGInABackwardSearchCountsFromTheCharacterAfterTheFirstOne()
            throws IOException {
        List<String> page = List.of("ta tb ta tc x");
        assertEquals(middle(page, 0, 6), targetAfter(page, 0, 12,
                "+leftshift / -leftshift t +leftctrl t -leftctrl +leftctrl t -leftctrl " +
                "+leftctrl g -leftctrl a enter"));
    }

    /** Without the history, Enter in the empty field would search "the" again, and go to "The". */
    @Test
    void upArrowRecallsTheSearchesBefore() throws IOException {
        assertEquals(middle(prose, 2, 3), targetAfter(prose, 0, 0,
                "/ t i m e s enter / t h e enter / uparrow uparrow enter"));
    }

    /** In vim-mode, Ctrl+C is Escape. */
    @Test
    void ctrlCInTheSearchFieldCopiesItsText() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i m +leftctrl c -leftctrl");
        assertEquals("tim", harness.clipboardText());
        assertEquals("vim-search-mode", harness.modeName());
    }

    /** After Enter ends the first search, the copy destination is the clipboard again. */
    @Test
    void ctrlCInASecondSearchFieldCopiesToTheClipboard() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i m e s enter / t h +leftctrl c -leftctrl");
        assertEquals("th", harness.clipboardText());
    }

    /** The key that opens the jump does not type. A digit is no label: it types. */
    @Test
    void sOpensTheJumpWithAnEmptyFieldAndNoHint() throws IOException {
        MousemasterHarness harness = open(code, 0, 0);
        harness.keys("s");
        assertEquals("vim-jump-mode", harness.modeName());
        assertEquals("<table cellpadding=3><tr><td>s<span class=field>"
                     + "<span id=caret>&nbsp;</span></span></table>",
                statusText(harness));
        assertEquals(List.of(), harness.hintMesh().hints());
        harness.keys("1");
        assertEquals("<table cellpadding=3><tr><td>s<span class=field>"
                     + "1<span id=caret>&nbsp;</span></span></table>",
                statusText(harness));
        assertEquals(1, harness.hintMesh().hints().size());
    }

    /** No box shows for a moment on each character. */
    @Test
    void backspaceToAnEmptyFieldShowsNoHint() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("s t");
        assertFalse(harness.shownHintMeshes().isEmpty());
        harness.shownHintMeshes().clear();
        harness.keys("backspace");
        assertTrue(harness.shownHintMeshes().stream().noneMatch(HintMesh::visible));
    }

    @Test
    void theStatusShowsTheJumpFieldAndNotFound() throws IOException {
        MousemasterHarness harness = open(code, 0, 0);
        harness.keys("s 1 x");
        assertEquals("<table cellpadding=3><tr><td>s<span class=field>"
                     + "1x<span id=caret>&nbsp;</span></span> — not found</table>",
                statusText(harness));
    }

    /**
     * qu is only in quick. Its label is a, the first key, and the label is on the i after the
     * match. A key of a label moves the target to the first character of its match.
     */
    @Test
    void aKeyOfALabelEndsTheJumpOnTheFirstCharacterOfItsMatch() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("s q u");
        HintMesh hintMesh = harness.hintMesh();
        Hint hint = hintMesh.hints().getFirst();
        assertEquals(List.of(Key.ofName("a")), hint.keySequence());
        assertEquals(new Point(65, 10), hintMesh.boxCenter(hint));
        harness.keys("a");
        assertEquals(new Point(45, 10), harness.target());
        assertEquals("vim-mode", harness.modeName());
    }

    /**
     * 40 matches of li, from the last line. n is after each match, and l starts the next line, so
     * no label starts with n or l. 24 keys start a label: the 23 nearest matches get one key, and
     * the 17 others get m then a key.
     */
    @Test
    void theNearestMatchesGetALabelOfOneKey() throws IOException {
        List<String> lines = IntStream.rangeClosed(1, 40).mapToObj(number -> "line " + number)
                                      .toList();
        MousemasterHarness harness = open(lines, 39, 0);
        harness.keys("s l i");
        List<Hint> hints = harness.hintMesh().hints();
        assertEquals(40, hints.size());
        assertEquals(IntStream.rangeClosed(18, 40).boxed().toList(),
                hints.stream()
                     .filter(hint -> hint.keySequence().size() == 1)
                     .map(hint -> hint.elementRectangle().y() /
                                  MousemasterHarness.lineHeight + 1)
                     .sorted()
                     .toList());
        assertTrue(hints.stream().allMatch(hint -> hint.keySequence().size() == 1 ||
                                                   hint.keySequence().getFirst()
                                                       .equals(Key.ofName("m"))));
    }

    /** sad is only in the S of Save, the A of As and the D of Draft. */
    @Test
    void aJumpMatchesTheStartsOfTheWords() throws IOException {
        List<String> lines = List.of("Save As Draft Sale");
        MousemasterHarness harness = open(lines, 0, 8);
        harness.keys("s s a d enter");
        assertEquals(middle(lines, 0, 0), harness.target());
    }

    /**
     * sa matches Save and Sale. v, l, the A and the s of As and the D of Draft continue a match, so
     * the two labels are f and g.
     */
    @Test
    void noLabelStartsWithTheLetterOfALaterWordStartOfAMatch() throws IOException {
        MousemasterHarness harness = open(List.of("Save As Draft Sale"), 0, 8);
        harness.keys("s s a");
        assertEquals(Set.of(Key.ofName("f"), Key.ofName("g")),
                harness.hintMesh().hints().stream()
                       .map(hint -> hint.keySequence().getFirst())
                       .collect(Collectors.toSet()));
    }

    /** The label of the q of quick is a. A capital letter makes the case exact. */
    @Test
    void aKeyOfALabelWithShiftTypesItsCapitalLetter() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("s q +leftshift a -leftshift");
        assertEquals("vim-jump-mode", harness.modeName());
        assertEquals("<table cellpadding=3><tr><td>s<span class=field>"
                     + "qA<span id=caret>&nbsp;</span></span> — not found</table>",
                statusText(harness));
    }

    /** Each letter comes right after an e, so no key starts a label. The nearest e is at 76. */
    @Test
    void enterGoesToTheNearestMatchWhenNoKeyCanStartALabel() throws IOException {
        List<String> lines = List.of(String.join(" ", IntStream.rangeClosed('a', 'z')
                .mapToObj(letter -> "e" + (char) letter).toList()));
        MousemasterHarness harness = open(lines, 0, 76);
        harness.keys("s e");
        assertTrue(harness.hintMesh().hints().stream()
                          .allMatch(hint -> hint.keySequence().isEmpty()));
        harness.keys("enter");
        assertEquals(new Point(755, 10), harness.target());
    }

    /** The nearest the is on the line above: it is not the first match, or a match after it. */
    @Test
    void enterInTheJumpGoesToTheNearestMatch() throws IOException {
        MousemasterHarness harness = open(prose, 2, 8);
        harness.keys("s t h e enter");
        assertEquals(new Point(75, 30), harness.target());
        assertEquals("vim-mode", harness.modeName());
    }

    @Test
    void escapeEndsTheJumpWithoutAMoveAndTheNextJumpStartsWithAnEmptyField()
            throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("s q u esc");
        assertEquals("vim-mode", harness.modeName());
        assertEquals(middle(prose, 0, 0), harness.target());
        harness.keys("s");
        assertEquals("<table cellpadding=3><tr><td>s<span class=field>"
                     + "<span id=caret>&nbsp;</span></span></table>",
                statusText(harness));
    }

    /** The lens would hide the labels near the target. */
    @Test
    void theLensDoesNotShowDuringTheJump() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("wait-200 s q");
        assertFalse(harness.drawnIndicator().layerByName().get("lens-indicator").enabled());
    }

    /** m is the first key of the labels of two keys. */
    @Test
    void backspaceInTheJumpRemovesAKeyOfALabelThenACharacterThenEndsTheJump()
            throws IOException {
        List<String> lines = IntStream.rangeClosed(1, 40).mapToObj(number -> "line " + number)
                                      .toList();
        MousemasterHarness harness = open(lines, 39, 0);
        harness.keys("s l i m backspace");
        assertEquals(List.of(), harness.hintMesh().selectedKeySequence());
        assertEquals("<table cellpadding=3><tr><td>s<span class=field>"
                     + "li<span id=caret>&nbsp;</span></span></table>",
                statusText(harness));
        harness.keys("backspace backspace");
        assertEquals("<table cellpadding=3><tr><td>s<span class=field>"
                     + "<span id=caret>&nbsp;</span></span></table>",
                statusText(harness));
        harness.keys("backspace");
        assertEquals("vim-mode", harness.modeName());
        assertEquals(middle(lines, 39, 0), harness.target());
    }

    @Test
    void theBarOfTheStatusIsUnderTheModeAndTheTextWhileASearchIsTyped() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t");
        IndicatorConfiguration indicator = harness.drawnIndicator();
        for (String layerName : List.of("mode-indicator", "status-indicator"))
            assertTrue(indicator.layerByName().get("bar-indicator").z() <
                       indicator.layerByName().get(layerName).z(), layerName);
    }

    @Test
    void theStatusShowsTheSearchFieldAndNotFound() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t");
        assertEquals("<table cellpadding=3><tr><td>/<span class=field>"
                     + "t<span id=caret>&nbsp;</span></span></table>",
                statusText(harness));
        harness.keys("x");
        assertEquals("<table cellpadding=3><tr><td>/<span class=field>"
                     + "tx<span id=caret>&nbsp;</span></span> — not found</table>",
                statusText(harness));
    }

    /** The hints are only the matches: the box is on the character, not on the cell. */
    @Test
    void theTargetBoxIsOnTheCharacterOfTheTargetWhileTheSearchIsTyped() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i m e s");
        assertEquals(List.of(new Rectangle(190, 20, 10, 20)),
                drawnRectangles(harness, "target-indicator"));
    }

    @Test
    void theTargetBoxIsOnTheMatchAndNotOnTheCharacterThatItTouches() throws IOException {
        MousemasterHarness harness = open(List.of("virtual-key.till=released"), 0, 0);
        harness.keys("/ r e l e a s e d");
        assertEquals(List.of(new Rectangle(170, 0, 10, 20)),
                drawnRectangles(harness, "target-indicator"));
    }

    @Test
    void whileTheSearchIsTypedTheTargetIsOnTheNextMatchAndTheMouseStays()
            throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        Point start = harness.mouse();
        harness.keys("/ t i m e s");
        assertEquals(middle(prose, 1, 19), harness.target());
        assertEquals(start, harness.mouse());
    }

    @Test
    void escapeInTheSearchFieldPutsTheTargetBack() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        Point start = harness.mouse();
        harness.keys("/ t i m e s esc");
        assertEquals(start, harness.target());
        assertEquals(start, harness.mouse());
    }

    @Test
    void enterInTheSearchFieldMovesTheTargetAndNotTheMouse() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t i m e s enter");
        assertEquals(middle(prose, 1, 19), harness.target());
        assertEquals(middle(prose, 0, 0), harness.mouse());
    }

    @Test
    void theLensDoesNotShowWhileTheSearchIsTyped() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("wait-200 / t");
        assertFalse(harness.drawnIndicator().layerByName().get("lens-indicator").enabled());
        harness.keys("esc");
        assertTrue(harness.drawnIndicator().layerByName().get("lens-indicator").enabled());
    }

    /** far is in the right half of the screen, outside the active window. */
    @Test
    void withVimscreenareaASearchFindsTheTextOfTheWholeScreen() throws IOException {
        for (boolean screenArea : List.of(false, true)) {
            MousemasterHarness harness = halfWindowHarness(screenArea ? screenScan : "", "v");
            harness.keys("/ f a r enter");
            assertEquals(screenArea ? new Point(1205, 10) : new Point(5, 10), harness.target(),
                    "vimscreenarea " + screenArea);
        }
    }

    @Test
    void withVimscreenareaTheTextHintsAreOnTheTextOfTheWholeScreen() throws IOException {
        for (boolean screenArea : List.of(false, true)) {
            MousemasterHarness harness = halfWindowHarness(screenArea ? screenScan : "", "t");
            assertEquals(screenArea, harness.hintMesh().hints().stream()
                            .anyMatch(hint -> hint.elementRectangle().x() >= 1200),
                    "vimscreenarea " + screenArea);
        }
    }

    @Test
    void withVimscreenareaTheBarIsAtTheBottomOfTheScreen() throws IOException {
        for (boolean screenArea : List.of(false, true))
            assertEquals(screenArea ?
                            IndicatorPosition.PointIndicatorPosition.ACTIVE_SCREEN_BOTTOM_LEFT :
                            IndicatorPosition.PointIndicatorPosition.ACTIVE_WINDOW_BOTTOM_LEFT,
                    halfWindowHarness(screenArea ? screenScan : "", "v")
                            .drawnIndicator().layerByName().get("bar-indicator").position(),
                    "vimscreenarea " + screenArea);
    }

    @Test
    void withVimfastocrReleasedTheVimModeAndItsTextHintsScanWithTheAccurateEngine()
            throws IOException {
        for (boolean fastOcr : List.of(true, false))
            for (String modeKey : List.of("v", "t"))
                assertEquals(Set.of(fastOcr ? OcrEngine.FAST : OcrEngine.ACCURATE),
                        Set.copyOf(halfWindowHarness(fastOcr ? "" : accurateOcr, modeKey)
                                .ocrEngines()),
                        "vimfastocr " + fastOcr + ", " + modeKey);
    }

    /** far is 1200 pixels from the mouse. A drag of the first line is a smooth jump of 176 ms. */
    @Test
    void aJumpIsSmoothOnlyWhileTheMouseDrags() throws IOException {
        MousemasterHarness textHintHarness = halfWindowHarness(screenScan, "t");
        Hint far = textHintHarness.hintMesh().hints().stream()
                                  .filter(hint -> hint.elementRectangle().x() >= 1200)
                                  .findFirst().orElseThrow();
        textHintHarness.mousePoints().clear();
        textHintHarness.keys(String.join(" ", far.keySequence().stream().map(Key::name).toList()) +
                             " wait-500");
        assertEquals(1, textHintHarness.mousePoints().size());
        MousemasterHarness clickHarness = open(prose, 0, 0);
        clickHarness.keys("j $");
        clickHarness.mousePoints().clear();
        clickHarness.keys("enter wait-500");
        assertEquals(1, clickHarness.mousePoints().size());
        MousemasterHarness dragHarness = open(prose, 0, 0);
        dragHarness.keys("v $ enter wait-100");
        assertEquals("vim-visual-mode", dragHarness.modeName());
        dragHarness.keys("wait-200");
        assertEquals("idle-mode", dragHarness.modeName());
    }

    @Test
    void withVimsmoothjumpATextHintJumpsSmoothly() throws IOException {
        MousemasterHarness harness =
                halfWindowHarness(screenScan + "\nvirtual-key.vimsmoothjump=pressed", "t");
        Hint far = harness.hintMesh().hints().stream()
                          .filter(hint -> hint.elementRectangle().x() >= 1200)
                          .findFirst().orElseThrow();
        harness.mousePoints().clear();
        harness.keys(String.join(" ", far.keySequence().stream().map(Key::name).toList()) +
                     " wait-1000");
        assertTrue(harness.mousePoints().size() > 1);
        assertEquals("idle-mode", harness.modeName());
    }

    /** The active window is the left half of the screen. Ctrl+Shift and the key open the mode. */
    private static MousemasterHarness halfWindowHarness(String configuration, String modeKey)
            throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(
                Files.readString(Path.of("src/test/resources/vim-only.properties")) + "\n" +
                configuration);
        MousemasterHarness harness = new MousemasterHarness(configurationPath, List.of(
                MousemasterHarness.block(0, 0, "near"), MousemasterHarness.block(1200, 0, "far")));
        harness.activateWindow(new Rectangle(0, 0, 960, 1080), 2);
        harness.moveMouse(5, 10);
        harness.keys("+leftctrl +leftshift " + modeKey + " -leftshift -leftctrl wait-100");
        return harness;
    }

    /** The target after the keys, in a harness that opens on the character. */
    private static Point targetAfter(List<String> lines, int lineIndex, int characterIndex,
                                     String keys) throws IOException {
        return targetAfter("", lines, lineIndex, characterIndex, keys);
    }

    private static Point targetAfter(String properties, List<String> lines, int lineIndex,
                                     int characterIndex, String keys) throws IOException {
        MousemasterHarness harness = open(properties, lines, lineIndex, characterIndex);
        harness.keys(keys + " wait-100");
        return harness.target();
    }

    /** The middle of the cell of the character: an empty line has a character wide cell. */
    private static Point middle(List<String> lines, int lineIndex, int characterIndex) {
        int[] codePoints = (lines.get(lineIndex) + "x").codePoints().toArray();
        int x = 0;
        for (int codePointIndex = 0; codePointIndex < characterIndex; codePointIndex++)
            x += width(codePoints[codePointIndex]);
        return new Point(x + width(codePoints[characterIndex]) / 2,
                lineIndex * MousemasterHarness.lineHeight + MousemasterHarness.lineHeight / 2);
    }

    /** The middle of the blank of the spaces around the character: one blank for each gap. */
    private static Point blankMiddle(List<String> lines, int lineIndex, int characterIndex) {
        String line = lines.get(lineIndex);
        int first = characterIndex;
        while (line.charAt(first - 1) == ' ')
            first--;
        int last = characterIndex;
        while (line.charAt(last + 1) == ' ')
            last++;
        Point firstMiddle = middle(lines, lineIndex, first);
        return new Point((firstMiddle.x() + middle(lines, lineIndex, last).x()) / 2,
                firstMiddle.y());
    }

    private static List<Rectangle> drawnRectangles(MousemasterHarness harness, String layerName) {
        return harness.drawnRectanglesByArea().getOrDefault(
                harness.drawnIndicator().layerByName().get(layerName).area(), List.of());
    }

    /** A harness after Ctrl+Shift+V with the mouse on the middle of the character. */
    private static Set<Color> barFillColors(MousemasterHarness harness, int firstDrawIndex) {
        List<IndicatorConfiguration> draws = harness.drawnIndicators();
        return draws.subList(firstDrawIndex, draws.size()).stream()
                    .map(indicator -> indicator.layerByName().get("bar-indicator").fillColor())
                    .collect(Collectors.toSet());
    }

    private static String docsPropertiesAfter(String sentence) throws IOException {
        Matcher blockMatcher = Pattern.compile(
                Pattern.quote(sentence) + "\\R\\R```properties\\R(.*?)```", Pattern.DOTALL)
                                      .matcher(Files.readString(
                                              Path.of("docs/configuration-reference.md")));
        assertTrue(blockMatcher.find(), sentence);
        return blockMatcher.group(1);
    }

    private static MousemasterHarness open(List<String> lines, int lineIndex,
                                           int characterIndex) throws IOException {
        Point middle = middle(lines, lineIndex, characterIndex);
        return openBlocks(List.of(block(lines)), (int) middle.x(), (int) middle.y());
    }

    private static MousemasterHarness open(String properties, List<String> lines, int lineIndex,
                                           int characterIndex) throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(
                Files.readString(Path.of("src/test/resources/vim-only.properties")) + "\n" +
                properties + "\n");
        MousemasterHarness harness =
                new MousemasterHarness(configurationPath, List.of(block(lines)));
        Point middle = middle(lines, lineIndex, characterIndex);
        harness.moveMouse((int) middle.x(), (int) middle.y());
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl");
        return harness;
    }

    /** A harness after Ctrl+Shift+V with the mouse on the first character of the page. */
    private static MousemasterHarness openOnLayout(String keyboardLayout, List<String> page)
            throws IOException {
        return open("forced-active-keyboard-layout=" + keyboardLayout, page, 0, 0);
    }

    private static TextBlock block(List<String> lines) {
        return MousemasterHarness.block(0, 0, lines.toArray(String[]::new));
    }

    /**
     * A harness after Ctrl+Shift+V with the mouse at x and y. Its commands and its key events
     * start after Ctrl+Shift+V.
     */
    private static MousemasterHarness openBlocks(List<TextBlock> blocks, int x, int y)
            throws IOException {
        MousemasterHarness harness =
                new MousemasterHarness(Path.of("src/test/resources/vim-only.properties"), blocks);
        harness.moveMouse(x, y);
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl");
        harness.ranCommands().clear();
        harness.passedKeyEvents().clear();
        return harness;
    }

    private static int width(int codePoint) {
        return (Character.isIdeographic(codePoint) ? 2 : 1) * MousemasterHarness.columnWidth;
    }

    /** While Ctrl+W waits, a cell is a block: the lens would go above the block. */
    @Test
    void theLensDoesNotShowWhileCtrlWWaits() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("wait-200 +leftctrl w -leftctrl");
        assertFalse(harness.drawnIndicator().layerByName().get("lens-indicator").enabled());
    }

}
