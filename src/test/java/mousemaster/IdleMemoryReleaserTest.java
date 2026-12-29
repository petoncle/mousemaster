package mousemaster;

import mousemaster.platform.Overlay;
import mousemaster.platform.Platform;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.Instant;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;

class IdleMemoryReleaserTest {

    private Instant now = Instant.EPOCH;
    private int releaseCount;
    private int compactCount;
    private final Overlay overlay = proxy(Overlay.class, method -> {
        assertEquals("releaseUnusedImages", method);
        releaseCount++;
        return null;
    });
    private final IdleMemoryReleaser idleMemoryReleaser =
            new IdleMemoryReleaser(() -> now, proxy(Platform.class, method -> {
                if (method.equals("overlay"))
                    return overlay;
                assertEquals("compactNativeHeap", method);
                compactCount++;
                return null;
            }));

    private static <T> T proxy(Class<T> type, Function<String, Object> call) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
                (proxy, method, args) -> call.apply(method.getName())));
    }

    private void wait(int seconds, boolean animating) {
        now = now.plus(Duration.ofSeconds(seconds));
        idleMemoryReleaser.update(animating);
    }

    @Test
    void theImagesAreReleasedOnceEachTimeNoInputComes() {
        wait(9, false);
        assertEquals(0, releaseCount);
        wait(1, false);
        wait(60, false);
        assertEquals(1, releaseCount);
        idleMemoryReleaser.mouseMoved(1, 1);
        wait(9, false);
        assertEquals(1, releaseCount);
        wait(1, false);
        assertEquals(2, releaseCount);
        assertEquals(2, compactCount);
    }

    @Test
    void aKeyStartsTheWaitAgain() {
        wait(9, false);
        idleMemoryReleaser.inputReceived();
        wait(9, false);
        assertEquals(0, releaseCount);
    }

    @Test
    void theImagesAreReleasedAfterAnAnimation() {
        wait(20, true);
        assertEquals(0, releaseCount);
        wait(0, false);
        assertEquals(1, releaseCount);
    }

}
