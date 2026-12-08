package mousemaster.platform.windows;

import com.sun.jna.platform.win32.WinUser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WindowsInputTest {

    private final WinUser.INPUT[] press = new WinUser.INPUT[1];
    private final WinUser.INPUT[] release = new WinUser.INPUT[1];
    private final List<String> events = new ArrayList<>();

    /** The keyboard hook runs in the SendInput of a press, and its key sends a release. */
    @Test
    void aSendInputInsideASendInputOfTheSameThreadGoesAfterIt() {
        WindowsInput.sendInOrder(press, new Consumer<>() {
            @Override
            public void accept(WinUser.INPUT[] inputs) {
                events.add("begin " + name(inputs));
                if (inputs == press)
                    WindowsInput.sendInOrder(release, this);
                events.add("end " + name(inputs));
            }
        });
        assertEquals(List.of("begin press", "end press", "begin release", "end release"),
                events);
    }

    /** A wheel SendInput of another thread can take 0.3 s. */
    @Test
    void aSendInputOfAnotherThreadDoesNotWait() throws InterruptedException {
        CountDownLatch pressBegun = new CountDownLatch(1);
        CountDownLatch releaseSent = new CountDownLatch(1);
        Thread wheelThread = new Thread(() -> WindowsInput.sendInOrder(press, inputs -> {
            events.add("begin press");
            pressBegun.countDown();
            await(releaseSent);
            events.add("end press");
        }));
        wheelThread.start();
        pressBegun.await();
        WindowsInput.sendInOrder(release, inputs -> events.add("release"));
        releaseSent.countDown();
        wheelThread.join();
        assertEquals(List.of("begin press", "release", "end press"), events);
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }
    }

    private String name(WinUser.INPUT[] inputs) {
        return inputs == press ? "press" : "release";
    }

}
