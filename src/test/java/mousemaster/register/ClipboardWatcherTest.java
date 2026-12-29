package mousemaster.register;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ClipboardWatcherTest {

    private record ReceivedText(String text, boolean copiedByOtherApp) {
    }

    private final List<ReceivedText> receivedTexts = new ArrayList<>();
    private boolean textNeeded = true;
    private final ClipboardWatcher watcher = new ClipboardWatcher(() -> textNeeded,
            (text, copiedByOtherApp) ->
                    receivedTexts.add(new ReceivedText(text, copiedByOtherApp)));
    private String clipboardText = "a";
    private int readCount;

    private void update(long changeCount, long millis) {
        watcher.update(changeCount, Instant.EPOCH.plusMillis(millis), () -> {
            readCount++;
            return clipboardText;
        });
    }

    @Test
    void aChangeIsReadOnceTheClipboardHasNotChangedFor100Milliseconds() {
        update(1, 0);
        update(1, 99);
        assertEquals(0, readCount);
        update(1, 100);
        update(1, 300);
        assertEquals(1, readCount);
        assertEquals(List.of(new ReceivedText("a", true)), receivedTexts);
    }

    /** An app that writes the clipboard in two steps makes two changes. */
    @Test
    void aNewChangeStartsTheWaitAgain() {
        update(1, 0);
        clipboardText = "b";
        update(2, 80);
        update(2, 120);
        assertEquals(0, readCount);
        update(2, 180);
        assertEquals(List.of(new ReceivedText("b", true)), receivedTexts);
    }

    @Test
    void aChangeIsReadOnlyWhenTheCombosNeedTheText() {
        textNeeded = false;
        update(1, 0);
        update(1, 500);
        assertEquals(0, readCount);
        textNeeded = true;
        update(1, 600);
        assertEquals(List.of(new ReceivedText("a", true)), receivedTexts);
    }

    @Test
    void theTextThatACommandCopiesIsNotRead() {
        watcher.textCopiedByCommand(1, "x\n");
        update(1, 0);
        update(1, 500);
        assertEquals(0, readCount);
        assertEquals(List.of(new ReceivedText("x\n", false)), receivedTexts);
    }

}
