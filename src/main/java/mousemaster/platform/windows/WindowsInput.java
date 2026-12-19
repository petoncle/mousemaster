package mousemaster.platform.windows;

import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinUser;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.Consumer;

/**
 * Windows runs the hooks of a thread while the thread is in SendInput, and a SendInput in such a
 * hook call did not return. So the inputs of a SendInput inside a SendInput of the same thread
 * go after the inputs of the first.
 */
final class WindowsInput {

    private static final ThreadLocal<Deque<WinUser.INPUT[]>> queuedInputs =
            ThreadLocal.withInitial(ArrayDeque::new);

    /** Sends at once, or after the SendInput that this thread runs. */
    static void sendInOrder(WinUser.INPUT[] inputs) {
        sendInOrder(inputs, sentInputs -> User32.INSTANCE.SendInput(
                new WinDef.DWORD(sentInputs.length), sentInputs, sentInputs[0].size()));
    }

    /** Inputs wait for the SendInput that this thread runs. */
    static boolean hasWaitingInputs() {
        return queuedInputs.get().size() > 1;
    }

    /**
     * Whether this thread runs a SendInput. The keyboard hook of this thread gets the inputs of
     * the SendInput before the SendInput returns.
     */
    static boolean sendInputRunning() {
        return !queuedInputs.get().isEmpty();
    }

    /** The first queued inputs stay queued while sendInput sends them. */
    static void sendInOrder(WinUser.INPUT[] inputs, Consumer<WinUser.INPUT[]> sendInput) {
        Deque<WinUser.INPUT[]> inputQueue = queuedInputs.get();
        inputQueue.add(inputs);
        if (inputQueue.size() > 1)
            return;
        while (!inputQueue.isEmpty()) {
            sendInput.accept(inputQueue.getFirst());
            inputQueue.removeFirst();
        }
    }

}
