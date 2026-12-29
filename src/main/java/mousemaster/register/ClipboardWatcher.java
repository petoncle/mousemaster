package mousemaster.register;

import java.time.Duration;
import java.time.Instant;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Reads the text of the clipboard after a change, only when the combos or a command need it, and
 * only once the clipboard has not changed for a while: a copy fails in an app that writes the
 * clipboard in two steps when another app reads it between them.
 */
public class ClipboardWatcher {

    private static final Duration stillDuration = Duration.ofMillis(100);

    private final BooleanSupplier textNeeded;
    private final ClipboardListener listener;
    private long changeCount = -1;
    private Instant unreadChangeTime;

    public ClipboardWatcher(BooleanSupplier textNeeded, ClipboardListener listener) {
        this.textNeeded = textNeeded;
        this.listener = listener;
    }

    /** changeCount goes up at each change of the clipboard. */
    public void update(long changeCount, Instant now, Supplier<String> clipboardText) {
        if (changeCount != this.changeCount) {
            this.changeCount = changeCount;
            unreadChangeTime = now;
        }
        if (unreadChangeTime != null && !now.isBefore(unreadChangeTime.plus(stillDuration)) &&
            textNeeded.getAsBoolean()) {
            unreadChangeTime = null;
            listener.clipboardChanged(clipboardText.get(), true);
        }
    }

    /** We know the text that a command copies. */
    public void textCopiedByCommand(long changeCount, String text) {
        this.changeCount = changeCount;
        unreadChangeTime = null;
        listener.clipboardChanged(text, false);
    }

}
