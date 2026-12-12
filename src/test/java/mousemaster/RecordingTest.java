package mousemaster;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RecordingTest {

    private final Instant start = Instant.parse("2020-01-01T00:00:00Z");
    private final Recording recording = new Recording("macro-register", Key.ofName("a"));

    @Test
    void aPressThatItsReleaseFollowsIsATap() {
        press("leftshift", 0);
        press("j", 10);
        release("j", 20);
        release("leftshift", 30);
        assertEquals("#leftshift j ~leftshift", recording.text());
    }

    @Test
    void theReleaseOfAKeyPressedBeforeTheStartIsNotInTheText() {
        release("leftshift", 0);
        press("j", 10);
        release("j", 20);
        assertEquals("j", recording.text());
    }

    @Test
    void aKeyPressedAtTheEndIsReleasedAtTheEnd() {
        press("j", 0);
        press("k", 10);
        assertEquals("#j k ~j", recording.text());
    }

    @Test
    void aKeptWaitIsTheTimeBetweenTheTwoKeyEvents() {
        press("f7", 0);
        recording.keepWait();
        release("f7", 400);
        press("j", 900);
        assertEquals("#f7 wait-400 ~f7 j", recording.text());
    }

    @Test
    void aPressThatTheReleaseOfAnotherKeyFollowsIsNoTap() {
        press("j", 0);
        press("k", 10);
        release("j", 20);
        release("k", 30);
        assertEquals("#j #k ~j ~k", recording.text());
    }

    /** A ' alone starts a string. */
    @Test
    void aTapOfTheQuoteKeyHasItsPressAndItsRelease() {
        press("'", 0);
        release("'", 0);
        assertEquals("#' ~'", recording.text());
    }

    private void press(String keyName, int millis) {
        recording.add(new KeyEvent.PressKeyEvent(start.plusMillis(millis), Key.ofName(keyName)));
    }

    private void release(String keyName, int millis) {
        recording.add(new KeyEvent.ReleaseKeyEvent(start.plusMillis(millis), Key.ofName(keyName)));
    }

}
