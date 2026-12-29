package mousemaster.keyboard;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RecordingTest {

    private final Instant start = Instant.parse("2020-01-01T00:00:00Z");
    private Recording recording = new Recording("macro-register", Key.ofName("a"), true);

    @Test
    void aPressThatItsReleaseFollowsAtTheSameTimeIsATap() {
        press("leftshift", 0);
        press("j", 10);
        release("j", 10);
        release("leftshift", 30);
        assertEquals("#leftshift wait-10 j wait-20 ~leftshift", recording.text());
    }

    /** Something runs at 100 ms and at 200 ms, and no more at 300 ms: 100 to 300 is kept. */
    @Test
    void aWaitIsKeptFromTheUpdateWhereSomethingRunsToTheUpdateWhereNothingRuns() {
        recording = new Recording("macro-register", Key.ofName("a"), false);
        press("j", 0);
        release("j", 0);
        recording.updateKeptWait(at(100), true);
        recording.updateKeptWait(at(200), true);
        recording.updateKeptWait(at(300), false);
        recording.updateKeptWait(at(400), false);
        press("k", 1000);
        release("k", 1000);
        assertEquals("j wait-200 k", recording.text());
    }

    @Test
    void theReleaseOfAKeyPressedBeforeTheStartIsNotInTheText() {
        release("leftshift", 0);
        press("j", 10);
        release("j", 20);
        assertEquals("j-10", recording.text());
    }

    @Test
    void aKeyPressedAtTheEndIsReleasedAtTheEnd() {
        press("j", 0);
        press("k", 10);
        assertEquals("#j wait-10 k ~j", recording.text());
    }

    @Test
    void eachWaitIsTheTimeBetweenTheTwoKeyEvents() {
        press("f7", 0);
        release("f7", 400);
        press("j", 900);
        release("j", 900);
        assertEquals("f7-400 wait-500 j", recording.text());
    }

    @Test
    void aPressThatTheReleaseOfAnotherKeyFollowsIsNoTap() {
        press("j", 0);
        press("k", 0);
        release("j", 0);
        release("k", 0);
        assertEquals("#j #k ~j ~k", recording.text());
    }

    /** A ' alone starts a string. */
    @Test
    void aTapOfTheQuoteKeyHasItsPressAndItsRelease() {
        press("'", 0);
        release("'", 0);
        assertEquals("#' ~'", recording.text());
    }

    @Test
    void aKeptWaitRoundsUpToTheMillisecond() {
        recording = new Recording("macro-register", Key.ofName("a"), false);
        press("j", 0);
        release("j", 0);
        recording.keepWait(at(100), at(250));
        recording.keepWait(at(200), start.plusNanos(300_200_000));
        recording.keepWait(at(50), at(120));
        press("k", 900);
        release("k", 900);
        assertEquals("j wait-251 k", recording.text());
    }

    @Test
    void keptWaitsThatOverlapCountTheirTimeOnce() {
        recording = new Recording("macro-register", Key.ofName("a"), false);
        press("j", 0);
        release("j", 0);
        recording.keepWait(at(500), at(700));
        recording.keepWait(at(800), at(900));
        recording.keepWait(at(0), at(2000));
        recording.keepWait(at(2500), at(2600));
        recording.keepWait(at(2100), at(2200));
        press("k", 3000);
        release("k", 3000);
        assertEquals("j wait-2200 k", recording.text());
    }

    @Test
    void aKeptWaitPastTheNextKeyEventCountsInTheWaitAfterIt() {
        recording = new Recording("macro-register", Key.ofName("a"), false);
        press("j", 0);
        recording.keepWait(at(0), at(300));
        release("j", 100);
        press("k", 1000);
        release("k", 1000);
        assertEquals("j-100 wait-200 k", recording.text());
    }

    /** The time kept before the screen is still comes before the settle, the rest after it. */
    @Test
    void aWaitAfterAScreenChangeSettlesForTheRestOfTheRecordedWait() {
        recording = new Recording("macro-register", Key.ofName("a"), false);
        press("j", 0);
        release("j", 0);
        recording.keepWait(at(0), at(50));
        recording.keepWait(at(300), at(400));
        recording.screenChanged(at(200), false);
        press("k", 1000);
        release("k", 1000);
        assertEquals("j wait-50 settle-850 wait-100 k", recording.text());
    }

    @Test
    void theMinimumTimeOfASettleLeavesOutTheKeptWait() {
        recording = new Recording("macro-register", Key.ofName("a"), false);
        press("j", 0);
        release("j", 0);
        recording.keepWait(at(0), at(300));
        recording.screenChanged(at(1000), true);
        press("k", 2000);
        release("k", 2000);
        assertEquals("j wait-300 settle-700-1700 k", recording.text());
    }

    @Test
    void withIdleWaitsKeptAWaitAfterAScreenChangeDoesNotSettle() {
        press("j", 0);
        release("j", 0);
        recording.screenChanged(at(200), false);
        press("k", 1000);
        release("k", 1000);
        assertEquals("j wait-1000 k", recording.text());
    }

    private Instant at(int millis) {
        return start.plusMillis(millis);
    }

    private void press(String keyName, int millis) {
        recording.add(new KeyEvent.PressKeyEvent(start.plusMillis(millis), Key.ofName(keyName)));
    }

    private void release(String keyName, int millis) {
        recording.add(new KeyEvent.ReleaseKeyEvent(start.plusMillis(millis), Key.ofName(keyName)));
    }

}
