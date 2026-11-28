package mousemaster;

import mousemaster.StillScreenWait.State;
import mousemaster.platform.DesktopCapture;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StillScreenWaitTest {

    private static final DesktopCapture page = capture("abcdefghij", "abcdefghij",
            "abcdefghij", "abcdefghij");
    private static final DesktopCapture movedPage = capture("klmnopqrst", "klmnopqrst",
            "klmnopqrst", "klmnopqrst");
    private static final DesktopCapture otherMovedPage = capture("uvwxyzabcd", "uvwxyzabcd",
            "uvwxyzabcd", "uvwxyzabcd");

    /**
     * A row of ten chunks of ten pixels. A space is a chunk of one color, and a letter a chunk with
     * two colors, one of them from the letter.
     */
    private static DesktopCapture capture(String... rows) {
        int width = 100;
        byte[] rgb = new byte[width * rows.length * 3];
        for (int y = 0; y < rows.length; y++)
            for (int x = 0; x < width; x++) {
                char character = rows[y].charAt(x / 10);
                byte gray = (byte) (character == ' ' ? 255 : x % 2 == 0 ? character : 0);
                for (int channel = 0; channel < 3; channel++)
                    rgb[(y * width + x) * 3 + channel] = gray;
            }
        return new DesktopCapture(new Rectangle(0, 0, width, rows.length), rgb, width,
                rows.length);
    }

    private static Instant at(int millis) {
        return Instant.EPOCH.plusMillis(millis);
    }

    @Test
    void aScrollBarThatShowsIsNoChange() {
        assertFalse(StillScreenWait.differ(
                capture("abcdefghi ", "abcdefghi ", "abcdefghi ", "abcdefghi "),
                capture("abcdefghiz", "abcdefghiz", "abcdefghiz", "abcdefghiz")));
    }

    /** Ten chunks of forty are a quarter, nine are not. */
    @Test
    void aQuarterOfTheChunksIsAChange() {
        assertTrue(StillScreenWait.differ(page,
                capture("ABCDEFGHIJ", "abcdefghij", "abcdefghij", "abcdefghij")));
        assertFalse(StillScreenWait.differ(page,
                capture("ABCDEFGHIj", "abcdefghij", "abcdefghij", "abcdefghij")));
    }

    @Test
    void theChunksOfOneColorInBothCapturesDoNotCount() {
        assertTrue(StillScreenWait.differ(capture("a         ", "a         "),
                capture("b         ", "b         ")));
    }

    @Test
    void twoCapturesOfOneColorDoNotDiffer() {
        assertFalse(StillScreenWait.differ(capture("          "), capture("          ")));
    }

    @Test
    void capturesOfTwoSizesDiffer() {
        assertTrue(StillScreenWait.differ(page, capture("abcdefghij")));
    }

    @Test
    void theScreenIsStillAfterAMoveAndTwoCapturesThatDoNotChange() {
        StillScreenWait stillScreenWait = new StillScreenWait(page, at(0));
        assertEquals(State.WAITING, stillScreenWait.add(page, at(0)));
        assertEquals(State.WAITING, stillScreenWait.add(movedPage, at(40)));
        assertEquals(State.WAITING, stillScreenWait.add(movedPage, at(80)));
        assertEquals(State.MOVED, stillScreenWait.add(movedPage, at(120)));
    }

    @Test
    void withoutAMoveIn500MillisecondsTheScreenIsUnchanged() {
        StillScreenWait stillScreenWait = new StillScreenWait(page, at(0));
        assertEquals(State.WAITING, stillScreenWait.add(page, at(480)));
        assertEquals(State.UNCHANGED, stillScreenWait.add(page, at(500)));
    }

    @Test
    void aMoveThatGoesOnEndsTheWait500MillisecondsAfterItStarts() {
        StillScreenWait stillScreenWait = new StillScreenWait(page, at(0));
        assertEquals(State.WAITING, stillScreenWait.add(movedPage, at(40)));
        for (int millis = 80; millis < 540; millis += 40)
            assertEquals(State.WAITING, stillScreenWait.add(
                    millis % 80 == 0 ? otherMovedPage : movedPage, at(millis)));
        assertEquals(State.MOVED, stillScreenWait.add(movedPage, at(540)));
    }

    @Test
    void afterOneMoreWheelEventTheScreenMustMoveFromTheLastCapture() {
        StillScreenWait stillScreenWait = new StillScreenWait(page, at(0));
        assertEquals(State.WAITING, stillScreenWait.add(movedPage, at(40)));
        stillScreenWait.restart(at(60));
        assertEquals(State.WAITING, stillScreenWait.add(movedPage, at(80)));
        assertEquals(State.WAITING, stillScreenWait.add(movedPage, at(120)));
        assertEquals(State.WAITING, stillScreenWait.add(otherMovedPage, at(160)));
        assertEquals(State.WAITING, stillScreenWait.add(otherMovedPage, at(200)));
        assertEquals(State.MOVED, stillScreenWait.add(otherMovedPage, at(240)));
    }

    @Test
    void withoutABandOfTheLastScanTheScreenMoved() {
        StillScreenWait stillScreenWait = new StillScreenWait(null, at(0));
        assertEquals(State.WAITING, stillScreenWait.add(page, at(0)));
        assertEquals(State.WAITING, stillScreenWait.add(page, at(40)));
        assertEquals(State.MOVED, stillScreenWait.add(page, at(80)));
    }

}
