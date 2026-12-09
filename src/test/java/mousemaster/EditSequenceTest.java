package mousemaster;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The keys of the vim mode that edit a text field: the insert keys, after which the keys go to
 * the app until Escape, and undo and redo.
 */
class EditSequenceTest {

    private static final List<String> lines = List.of(
            "The quick brown fox",
            "jumps over the dog");

    @Test
    void iTypesBeforeTheCharacterOfTheTarget() throws IOException {
        MousemasterHarness harness = open(0, 4);
        harness.keys("i x y wait-100");
        assertEquals("The xyquick brown fox", harness.appLines().getFirst());
    }

    /** The left edge of the cell of the character: between it and the character before it. */
    @Test
    void iClicksBeforeTheCharacterOfTheTarget() throws IOException {
        MousemasterHarness harness = open(0, 4);
        harness.keys("i wait-100");
        assertEquals(List.of(new Point(40, 10), new Point(40, 10)), harness.leftButtonPoints());
        harness = open(1, 0);
        harness.keys("i wait-100");
        assertEquals(List.of(new Point(0, 30), new Point(0, 30)), harness.leftButtonPoints());
    }

    /** The target goes to the mouse, which is still at the click: on the x. */
    @Test
    void escapeGoesBackToTheVimModeWithTheTargetAtTheClick() throws IOException {
        MousemasterHarness harness = open(0, 4);
        harness.keys("i x y wait-100 esc wait-200");
        assertEquals("vim-mode", harness.modeName());
        assertEquals(new Point(40, 10), harness.target());
    }

    @Test
    void insertIsI() throws IOException {
        MousemasterHarness harness = open(0, 4);
        harness.keys("insert x wait-100");
        assertEquals("The xquick brown fox", harness.appLines().getFirst());
    }

    @Test
    void aTypesAfterTheCharacterOfTheTarget() throws IOException {
        MousemasterHarness harness = open(0, 4);
        harness.keys("a x wait-100");
        assertEquals("The qxuick brown fox", harness.appLines().getFirst());
    }

    @Test
    void aKeyTypedRightAfterAGoesAfterTheKeysOfA() throws IOException {
        MousemasterHarness harness = open(0, 4);
        harness.keys("a x");
        harness.keys("wait-100");
        assertEquals("The qxuick brown fox", harness.appLines().getFirst());
    }

    @Test
    void capitalITypesAtTheLineStartAndCapitalAAtTheLineEnd() throws IOException {
        MousemasterHarness harness = open(0, 4);
        harness.keys("+leftshift i -leftshift z wait-100 esc wait-200");
        assertEquals("zThe quick brown fox", harness.appLines().getFirst());
        harness.keys("+leftshift a -leftshift z wait-100");
        assertEquals("zThe quick brown foxz", harness.appLines().getFirst());
    }

    @Test
    void oOpensALineBelow() throws IOException {
        MousemasterHarness harness = open(0, 4);
        harness.keys("o z wait-100");
        assertEquals(List.of("The quick brown fox", "z", "jumps over the dog"),
                harness.appLines());
    }

    @Test
    void capitalOOpensALineAbove() throws IOException {
        MousemasterHarness harness = open(1, 4);
        harness.keys("+leftshift o -leftshift y wait-100");
        assertEquals(List.of("The quick brown fox", "y", "jumps over the dog"),
                harness.appLines());
    }

    @Test
    void ctrlWDeletesTheWordBeforeTheCaret() throws IOException {
        MousemasterHarness harness = open(0, 4);
        harness.keys("i f o o space b a r space +leftctrl w -leftctrl z wait-100");
        assertEquals("The foo zquick brown fox", harness.appLines().getFirst());
    }

    @Test
    void ctrlWDeletesTheTextBeforeTheClickToo() throws IOException {
        MousemasterHarness harness = open(0, 6);
        harness.keys("i +leftctrl w -leftctrl wait-100");
        assertEquals("The ick brown fox", harness.appLines().getFirst());
    }

    @Test
    void ctrlUDeletesTheTextBeforeTheCaretOnTheLine() throws IOException {
        MousemasterHarness harness = open(0, 4);
        harness.keys("i x y +leftctrl u -leftctrl z wait-100");
        assertEquals("zquick brown fox", harness.appLines().getFirst());
    }

    /** The app gets a Backspace without Ctrl, and the next Ctrl+H too. */
    @Test
    void ctrlHDeletesTheCharacterBeforeTheCaret() throws IOException {
        MousemasterHarness harness = open(0, 4);
        harness.keys("i x y z +leftctrl h h -leftctrl wait-100");
        assertEquals("The xquick brown fox", harness.appLines().getFirst());
    }

    @Test
    void uSendsTheUndoKeysOfTheAppThenScansTheText() throws IOException {
        MousemasterHarness harness = open(0, 4);
        harness.keys("u wait-200");
        assertEquals(osMoves("+leftctrl +z -z -leftctrl"), harness.sentMacroMoves());
        assertEquals(1, scanCount(harness));
    }

    @Test
    void aCountSendsTheUndoKeysThatManyTimesAndScansOnce() throws IOException {
        MousemasterHarness harness = open(0, 4);
        harness.keys("3 u wait-200");
        assertEquals(osMoves("+leftctrl +z -z -leftctrl +leftctrl +z -z -leftctrl " +
                             "+leftctrl +z -z -leftctrl"), harness.sentMacroMoves());
        assertEquals(1, scanCount(harness));
    }

    @Test
    void twoUndosWithin80MillisecondsScanOnce() throws IOException {
        MousemasterHarness harness = open(0, 4);
        harness.keys("u wait-40 u wait-200");
        assertEquals(1, scanCount(harness));
    }

    @Test
    void ctrlRAndGPlusRedoAndGMinusUndoes() throws IOException {
        MousemasterHarness harness = open(0, 4);
        harness.keys("+leftctrl r -leftctrl wait-200 g plus wait-200 g minus wait-200");
        assertEquals(osMoves("+leftctrl +y -y -leftctrl +leftctrl +y -y -leftctrl " +
                             "+leftctrl +z -z -leftctrl"), harness.sentMacroMoves());
    }

    private static int scanCount(MousemasterHarness harness) {
        return Collections.frequency(harness.ranCommands(), new Command.Scan());
    }

    private static List<ResolvedKeyMacroMove> osMoves(String moves) {
        return Arrays.stream(moves.split(" "))
                     .map(move -> new ResolvedKeyMacroMove(Key.ofName(move.substring(1)),
                             move.startsWith("+"), MacroMoveDestination.OS))
                     .toList();
    }

    private static MousemasterHarness open(int lineIndex, int column) throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("src/test/resources/vim-only.properties"), List.of());
        harness.showApp(lines);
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
