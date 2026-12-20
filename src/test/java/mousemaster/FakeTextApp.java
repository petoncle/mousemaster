package mousemaster;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * A text field on the character grid of the harness, at the top left of the screen: a left press
 * puts the caret between two characters, and the keys edit the text as a text field does.
 * It takes the keys of a text field of the OS. On Windows, Home and End go to the line start and
 * end, Ctrl+Backspace deletes the word before the caret, and Shift+Home selects to the line start.
 * On macOS, Cmd+Left and Cmd+Right go to the line start and end, Option+Backspace deletes the word
 * before the caret, Cmd+Backspace deletes to the line start, and Shift+Cmd+Left selects to it.
 * Enter gives the new line the indent of the text before the caret, as a code editor does, and
 * Ctrl+V (Cmd+V) pastes the clipboard over the selection, and Ctrl+Z (Cmd+Z) undoes the last
 * change.
 */
class FakeTextApp {

    private static final Set<Key> modifierKeys =
            Set.of(Key.leftshift, Key.rightshift, Key.leftctrl, Key.rightctrl, Key.leftalt,
                    Key.rightalt, Key.leftwin, Key.rightwin);

    private final List<StringBuilder> lines = new ArrayList<>();
    /** The lines before each change, the last change first. */
    private final Deque<List<String>> linesBeforeChanges = new ArrayDeque<>();
    private final Set<Key> pressedModifierKeys = new HashSet<>();
    private final Supplier<String> clipboard;
    private int caretLineIndex;
    private int caretColumn;
    private int selectionAnchorColumn = -1;

    FakeTextApp(List<String> lines, Supplier<String> clipboard) {
        this.clipboard = clipboard;
        for (String line : lines)
            this.lines.add(new StringBuilder(line));
    }

    List<String> lines() {
        return lines.stream().map(StringBuilder::toString).toList();
    }

    /** The empty lines are the gaps between the lines of the block. */
    TextBlock block() {
        return new TextBlock(MousemasterHarness.block(0, 0, lines().toArray(String[]::new))
                                               .lines().stream()
                                               .filter(line -> !line.isEmpty())
                                               .toList());
    }

    void click(int x, int y) {
        caretLineIndex = Math.clamp(y / MousemasterHarness.lineHeight, 0, lines.size() - 1);
        caretColumn = Math.clamp(Math.round((float) x / MousemasterHarness.columnWidth), 0,
                lines.get(caretLineIndex).length());
    }

    void key(Key key, boolean press) {
        if (modifierKeys.contains(key)) {
            if (press)
                pressedModifierKeys.add(key);
            else
                pressedModifierKeys.remove(key);
            return;
        }
        if (!press)
            return;
        if (key.name().equals("z") && pressed(shortcutKeys()) && !pressed(shiftKeys())) {
            if (!linesBeforeChanges.isEmpty()) {
                lines.clear();
                for (String line : linesBeforeChanges.pop())
                    lines.add(new StringBuilder(line));
                caretLineIndex = Math.min(caretLineIndex, lines.size() - 1);
                caretColumn = Math.min(caretColumn, lines.get(caretLineIndex).length());
            }
            return;
        }
        List<String> linesBeforeKey = lines();
        edit(key);
        if (!lines().equals(linesBeforeKey))
            linesBeforeChanges.push(linesBeforeKey);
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

    private void edit(Key key) {
        boolean shift = pressed(shiftKeys());
        boolean shortcut = pressed(shortcutKeys());
        boolean wordDelete = key.equals(Key.backspace) &&
                             (Os.macos ? pressed(Key.leftalt, Key.rightalt) :
                                     pressed(Key.leftctrl, Key.rightctrl));
        boolean lineStart = Os.macos ? key.equals(Key.leftarrow) && shortcut :
                key.equals(Key.home);
        boolean lineEnd = Os.macos ? key.equals(Key.rightarrow) && shortcut :
                key.equals(Key.end);
        StringBuilder line = lines.get(caretLineIndex);
        int anchorColumn = selectionAnchorColumn;
        selectionAnchorColumn = -1;
        if (key.equals(Key.backspace) && anchorColumn >= 0)
            line.delete(caretColumn, anchorColumn);
        else if (wordDelete) {
            int wordStart = caretColumn;
            while (wordStart > 0 && line.charAt(wordStart - 1) == ' ')
                wordStart--;
            while (wordStart > 0 && line.charAt(wordStart - 1) != ' ')
                wordStart--;
            line.delete(wordStart, caretColumn);
            caretColumn = wordStart;
        }
        else if (key.equals(Key.backspace) && Os.macos && shortcut) {
            line.delete(0, caretColumn);
            caretColumn = 0;
        }
        else if (key.equals(Key.backspace) && caretColumn > 0)
            line.deleteCharAt(--caretColumn);
        else if (key.equals(Key.backspace) && caretLineIndex > 0) {
            StringBuilder lineAbove = lines.get(--caretLineIndex);
            caretColumn = lineAbove.length();
            lineAbove.append(lines.remove(caretLineIndex + 1));
        }
        else if (lineStart) {
            if (shift)
                selectionAnchorColumn = caretColumn;
            caretColumn = 0;
        }
        else if (lineEnd)
            caretColumn = line.length();
        else if (key.equals(Key.enter))
            breakLine(line.substring(0, caretColumn).replaceAll("\\S.*", ""));
        else if (key.equals(Key.rightarrow))
            caretColumn = Math.min(line.length(), caretColumn + 1);
        else if (key.equals(Key.uparrow)) {
            caretLineIndex = Math.max(0, caretLineIndex - 1);
            caretColumn = Math.min(caretColumn, lines.get(caretLineIndex).length());
        }
        else if (key.name().equals("v") && shortcut) {
            if (anchorColumn >= 0)
                line.delete(caretColumn, anchorColumn);
            paste(clipboard.get());
        }
        else if (!pressed(Key.leftctrl, Key.rightctrl, Key.leftwin, Key.rightwin) &&
                 (key.equals(Key.space) || key.name().length() == 1)) {
            String character = key.equals(Key.space) ? " " : key.name();
            line.insert(caretColumn++, shift ? character.toUpperCase() : character);
        }
    }

    private void breakLine(String indent) {
        StringBuilder line = lines.get(caretLineIndex);
        lines.add(caretLineIndex + 1, new StringBuilder(indent + line.substring(caretColumn)));
        line.setLength(caretColumn);
        caretLineIndex++;
        caretColumn = indent.length();
    }

    private void paste(String text) {
        String[] pastedLines = text.split("\n", -1);
        for (int lineIndex = 0; lineIndex < pastedLines.length; lineIndex++) {
            if (lineIndex > 0)
                breakLine("");
            lines.get(caretLineIndex).insert(caretColumn, pastedLines[lineIndex]);
            caretColumn += pastedLines[lineIndex].length();
        }
    }

}
