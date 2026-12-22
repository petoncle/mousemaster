package mousemaster;

import java.time.Duration;
import java.time.Instant;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Reads the text of the clipboard after a change, only when the combos need it, and only once
 * the clipboard has not changed for a while: a copy fails in an app that writes the clipboard
 * in two steps when another app reads it between them.
 */
public class ClipboardWatcher {

    private static final Duration stillDuration = Duration.ofMillis(100);

    private final BooleanSupplier textNeeded;
    private final Consumer<String> textListener;
    private long changeCount = -1;
    private Instant unreadChangeTime;

    public ClipboardWatcher(BooleanSupplier textNeeded, Consumer<String> textListener) {
        this.textNeeded = textNeeded;
        this.textListener = textListener;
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
            textListener.accept(clipboardText.get());
        }
    }

    /** We know the text that a command copies. */
    public void textCopiedByCommand(long changeCount, String text) {
        this.changeCount = changeCount;
        unreadChangeTime = null;
        textListener.accept(text);
    }

}
