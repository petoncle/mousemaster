package mousemaster;

import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.ocr.TextBlock;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A text field on the character grid of the harness, at the top left of the screen: a left press
 * puts the caret between two characters, and the keys edit the text as a text field does.
 * A press with Shift moves only the caret, and a release away from its press selects the text
 * between them.
 * It takes the keys of a text field of the OS. On Windows, Home and End go to the line start and
 * end, and Ctrl+Backspace deletes the word before the caret. On macOS, Cmd+Left and Cmd+Right go
 * to the line start and end. Option+Backspace deletes the word before the caret, and
 * Cmd+Backspace deletes to the line start. With Shift, Home, End and the arrows select.
 * Enter gives the new line the indent of the text before the caret, as a code editor does.
 * Ctrl+A (Cmd+A on macOS) selects the whole text, and the caret goes to its end.
 * Ctrl+X, Ctrl+C and Ctrl+V (Cmd on macOS) cut, copy and paste with the clipboard. With no
 * selection, a cut or a copy takes the line, as in a code editor. Ctrl+Z (Cmd+Z) undoes the last
 * change. A key that types, Enter, Backspace, Delete and a paste replace
 * the selection.
 */
class FakeTextApp {

    private record Caret(int lineIndex, int column) implements Comparable<Caret> {
        @Override
        public int compareTo(Caret other) {
            return lineIndex != other.lineIndex ? Integer.compare(lineIndex, other.lineIndex) :
                    Integer.compare(column, other.column);
        }
    }

    private final List<StringBuilder> lines = new ArrayList<>();
    /** The lines before each change, the last change first. */
    private final Deque<List<String>> linesBeforeChanges = new ArrayDeque<>();
    private final Set<Key> pressedModifierKeys = new HashSet<>();
    private final KeyboardLayout keyboardLayout;
    /** Null while no dead key waits. */
    private Map<String, String> waitingDeadKeyTable;
    private String waitingDeadKeyAccent;
    private Caret caret = new Caret(0, 0);
    /** Null without a selection. */
    private Caret selectionOtherEnd;
    private Caret pressCaret;
    private boolean shiftClickPutsTheCaretAtTheStart;
    private boolean lineStartSelectsTheLineAboveFromAnEmptyLastLine;

    FakeTextApp(List<String> lines, KeyboardLayout keyboardLayout) {
        for (String line : lines)
            this.lines.add(new StringBuilder(line));
        this.keyboardLayout = keyboardLayout;
    }

    List<String> lines() {
        return lines.stream().map(StringBuilder::toString).toList();
    }

    String selection() {
        return selectionOtherEnd == null ? "" : selectedText();
    }

    /** The empty lines are the gaps between the lines of the block. */
    TextBlock block() {
        return new TextBlock(MousemasterHarness.block(0, 0, lines().toArray(String[]::new))
                                               .lines().stream()
                                               .filter(line -> !line.isEmpty())
                                               .toList());
    }

    /** As TextEdit on macOS. */
    void setShiftClickPutsTheCaretAtTheStart(boolean shiftClickPutsTheCaretAtTheStart) {
        this.shiftClickPutsTheCaretAtTheStart = shiftClickPutsTheCaretAtTheStart;
    }

    /** As a text area of Firefox, with Shift. */
    void setLineStartSelectsTheLineAboveFromAnEmptyLastLine(
            boolean lineStartSelectsTheLineAboveFromAnEmptyLastLine) {
        this.lineStartSelectsTheLineAboveFromAnEmptyLastLine =
                lineStartSelectsTheLineAboveFromAnEmptyLastLine;
    }

    void press(int x, int y, boolean shift) {
        Caret pressedCaret = caretAt(x, y);
        moveCaret(pressedCaret, shift);
        if (shift && shiftClickPutsTheCaretAtTheStart && selectionOtherEnd != null &&
            selectionOtherEnd.compareTo(caret) < 0) {
            Caret start = selectionOtherEnd;
            selectionOtherEnd = caret;
            caret = start;
        }
        pressCaret = shift ? null : pressedCaret;
    }

    void release(int x, int y) {
        Caret releasedCaret = caretAt(x, y);
        if (pressCaret != null && !releasedCaret.equals(pressCaret)) {
            selectionOtherEnd = pressCaret;
            caret = releasedCaret;
        }
        pressCaret = null;
    }

    private Caret caretAt(int x, int y) {
        int lineIndex = Math.clamp(y / MousemasterHarness.lineHeight, 0, lines.size() - 1);
        return new Caret(lineIndex,
                Math.clamp(Math.round((float) x / MousemasterHarness.columnWidth), 0,
                        lines.get(lineIndex).length()));
    }

    /** Returns the text that a cut or a copy puts into the clipboard, or null. */
    String key(Key key, boolean press, String clipboardText) {
        if (Key.modifierKeys.contains(key)) {
            if (press)
                pressedModifierKeys.add(key);
            else
                pressedModifierKeys.remove(key);
            return null;
        }
        if (!press)
            return null;
        if (key.name().equals("z") && pressed(shortcutKeys()) && !pressed(shiftKeys())) {
            if (!linesBeforeChanges.isEmpty()) {
                lines.clear();
                for (String line : linesBeforeChanges.pop())
                    lines.add(new StringBuilder(line));
                selectionOtherEnd = null;
                int lineIndex = Math.min(caret.lineIndex, lines.size() - 1);
                caret = new Caret(lineIndex,
                        Math.min(caret.column, lines.get(lineIndex).length()));
            }
            return null;
        }
        List<String> linesBeforeKey = lines();
        String copiedText = edit(key, clipboardText);
        if (!lines().equals(linesBeforeKey))
            linesBeforeChanges.push(linesBeforeKey);
        return copiedText;
    }

    private boolean pressed(Key... keys) {
        for (Key key : keys)
            if (pressedModifierKeys.contains(key))
                return true;
        return false;
    }

    private static Key[] shiftKeys() {
        return new Key[]{Key.leftshift, Key.rightshift};
    }

    /** The modifier of the shortcuts: Ctrl on Windows, Cmd on macOS. */
    private static Key[] shortcutKeys() {
        return Os.macos ? new Key[]{Key.leftwin, Key.rightwin} :
                new Key[]{Key.leftctrl, Key.rightctrl};
    }

    private String edit(Key key, String clipboardText) {
        String copiedText = null;
        boolean shift = pressed(shiftKeys());
        boolean shortcut = pressed(shortcutKeys());
        boolean wordDelete = key.equals(Key.backspace) &&
                             (Os.macos ? pressed(Key.leftalt, Key.rightalt) :
                                     pressed(Key.leftctrl, Key.rightctrl));
        boolean lineStart = Os.macos ? key.equals(Key.leftarrow) && shortcut :
                key.equals(Key.home);
        boolean lineEnd = Os.macos ? key.equals(Key.rightarrow) && shortcut :
                key.equals(Key.end);
        if (lineStart) {
            boolean lineAbove = shift && lineStartSelectsTheLineAboveFromAnEmptyLastLine &&
                                caret.lineIndex > 0 && caret.lineIndex == lines.size() - 1 &&
                                lines.getLast().isEmpty();
            moveCaret(new Caret(lineAbove ? caret.lineIndex - 1 : caret.lineIndex, 0), shift);
        }
        else if (lineEnd)
            moveCaret(new Caret(caret.lineIndex, lines.get(caret.lineIndex).length()), shift);
        else if (key.equals(Key.rightarrow))
            moveCaret(!shift && selectionOtherEnd != null ? selectionEnd() : caretAfter(caret),
                    shift);
        else if (key.equals(Key.leftarrow))
            moveCaret(!shift && selectionOtherEnd != null ? selectionStart() : caretBefore(caret),
                    shift);
        else if (key.equals(Key.uparrow) || key.equals(Key.downarrow)) {
            int lineIndex = Math.clamp(caret.lineIndex + (key.equals(Key.uparrow) ? -1 : 1), 0,
                    lines.size() - 1);
            moveCaret(new Caret(lineIndex,
                    Math.min(caret.column, lines.get(lineIndex).length())), shift);
        }
        else if (key.name().equals("a") && shortcut) {
            selectionOtherEnd = new Caret(0, 0);
            caret = new Caret(lines.size() - 1, lines.getLast().length());
        }
        else if ((key.name().equals("x") || key.name().equals("c")) && shortcut) {
            if (selectionOtherEnd == null || selectionOtherEnd.equals(caret)) {
                copiedText = lines.get(caret.lineIndex) + "\n";
                if (key.name().equals("x"))
                    removeLine(caret.lineIndex);
            }
            else {
                copiedText = selectedText();
                if (key.name().equals("x"))
                    deleteSelection();
            }
        }
        else if (key.name().equals("v") && shortcut) {
            deleteSelection();
            paste(clipboardText);
        }
        else if (key.equals(Key.backspace) && selectionOtherEnd != null)
            deleteSelection();
        else if (wordDelete) {
            StringBuilder line = lines.get(caret.lineIndex);
            int wordStart = caret.column;
            while (wordStart > 0 && line.charAt(wordStart - 1) == ' ')
                wordStart--;
            while (wordStart > 0 && line.charAt(wordStart - 1) != ' ')
                wordStart--;
            line.delete(wordStart, caret.column);
            caret = new Caret(caret.lineIndex, wordStart);
        }
        else if (key.equals(Key.backspace) && Os.macos && shortcut) {
            lines.get(caret.lineIndex).delete(0, caret.column);
            caret = new Caret(caret.lineIndex, 0);
        }
        else if (key.equals(Key.backspace)) {
            selectionOtherEnd = caretBefore(caret);
            deleteSelection();
        }
        else if (key.equals(Key.del)) {
            if (selectionOtherEnd == null)
                selectionOtherEnd = caretAfter(caret);
            deleteSelection();
        }
        else if (key.equals(Key.enter)) {
            deleteSelection();
            breakLine(lines.get(caret.lineIndex).substring(0, caret.column)
                           .replaceAll("\\S.*", ""));
        }
        else
            type(key);
        return copiedText;
    }

    private void type(Key key) {
        String text = keyboardLayout.typedText(key, pressedModifierKeys, false);
        if (text == null)
            return;
        Map<String, String> deadKeyTable =
                keyboardLayout.deadKeyTable(key, pressedModifierKeys, false);
        if (waitingDeadKeyTable != null) {
            text = waitingDeadKeyTable.getOrDefault(text, waitingDeadKeyAccent + text);
            waitingDeadKeyTable = null;
        }
        else if (deadKeyTable != null) {
            waitingDeadKeyTable = deadKeyTable;
            waitingDeadKeyAccent = text;
            return;
        }
        deleteSelection();
        lines.get(caret.lineIndex).insert(caret.column, text);
        caret = new Caret(caret.lineIndex, caret.column + text.length());
    }

    private void moveCaret(Caret newCaret, boolean shift) {
        if (shift) {
            if (selectionOtherEnd == null)
                selectionOtherEnd = caret;
        }
        else
            selectionOtherEnd = null;
        caret = newCaret;
    }

    private Caret caretAfter(Caret otherCaret) {
        if (otherCaret.column < lines.get(otherCaret.lineIndex).length())
            return new Caret(otherCaret.lineIndex, otherCaret.column + 1);
        return otherCaret.lineIndex + 1 < lines.size() ? new Caret(otherCaret.lineIndex + 1, 0) :
                otherCaret;
    }

    private Caret caretBefore(Caret otherCaret) {
        if (otherCaret.column > 0)
            return new Caret(otherCaret.lineIndex, otherCaret.column - 1);
        return otherCaret.lineIndex > 0 ? new Caret(otherCaret.lineIndex - 1,
                lines.get(otherCaret.lineIndex - 1).length()) : otherCaret;
    }

    private Caret selectionStart() {
        return caret.compareTo(selectionOtherEnd) < 0 ? caret : selectionOtherEnd;
    }

    private Caret selectionEnd() {
        return caret.compareTo(selectionOtherEnd) < 0 ? selectionOtherEnd : caret;
    }

    private String selectedText() {
        Caret start = selectionStart();
        Caret end = selectionEnd();
        if (start.lineIndex == end.lineIndex)
            return lines.get(start.lineIndex).substring(start.column, end.column);
        StringBuilder text = new StringBuilder(lines.get(start.lineIndex).substring(start.column));
        for (int lineIndex = start.lineIndex + 1; lineIndex < end.lineIndex; lineIndex++)
            text.append('\n').append(lines.get(lineIndex));
        return text.append('\n').append(lines.get(end.lineIndex), 0, end.column).toString();
    }

    private void deleteSelection() {
        if (selectionOtherEnd == null)
            return;
        Caret start = selectionStart();
        Caret end = selectionEnd();
        selectionOtherEnd = null;
        String endLineRest = lines.get(end.lineIndex).substring(end.column);
        for (int lineIndex = end.lineIndex; lineIndex > start.lineIndex; lineIndex--)
            lines.remove(lineIndex);
        StringBuilder startLine = lines.get(start.lineIndex);
        startLine.setLength(start.column);
        startLine.append(endLineRest);
        caret = start;
    }

    private void removeLine(int lineIndex) {
        selectionOtherEnd = null;
        if (lines.size() == 1) {
            lines.getFirst().setLength(0);
            caret = new Caret(0, 0);
            return;
        }
        lines.remove(lineIndex);
        caret = new Caret(Math.min(lineIndex, lines.size() - 1), 0);
    }

    private void breakLine(String indent) {
        StringBuilder line = lines.get(caret.lineIndex);
        lines.add(caret.lineIndex + 1, new StringBuilder(indent + line.substring(caret.column)));
        line.setLength(caret.column);
        caret = new Caret(caret.lineIndex + 1, indent.length());
    }

    private void paste(String text) {
        String[] pastedLines = text.split("\n", -1);
        for (int lineIndex = 0; lineIndex < pastedLines.length; lineIndex++) {
            if (lineIndex > 0)
                breakLine("");
            lines.get(caret.lineIndex).insert(caret.column, pastedLines[lineIndex]);
            caret = new Caret(caret.lineIndex, caret.column + pastedLines[lineIndex].length());
        }
    }

}
