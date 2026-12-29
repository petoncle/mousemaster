package mousemaster.hint;

import mousemaster.hint.StillScreenWait.State;
import mousemaster.platform.DesktopCapture;
import mousemaster.screen.Offset;
import mousemaster.screen.Rectangle;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntBinaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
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
    static DesktopCapture capture(String... rows) {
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

    private static DesktopCapture capture(IntBinaryOperator colorAt) {
        int width = 100;
        int height = 40;
        byte[] rgb = new byte[width * height * 3];
        for (int y = 0; y < height; y++)
            for (int x = 0; x < width; x++) {
                int color = colorAt.applyAsInt(x, y);
                rgb[(y * width + x) * 3] = (byte) (color >> 16);
                rgb[(y * width + x) * 3 + 1] = (byte) (color >> 8);
                rgb[(y * width + x) * 3 + 2] = (byte) color;
            }
        return new DesktopCapture(new Rectangle(0, 0, width, height), rgb, width, height);
    }

    private static int textColor(int x, int y) {
        return (y * 7919 + x / 3 * 104729) & 0xFFFFFF;
    }

    private static int otherTextColor(int x, int y) {
        return (y * 31 + 12345 + x / 3 * 101) & 0xFFFFFF;
    }

    @Test
    void theRowsThatMovedUpGiveTheirOffset() {
        assertEquals(new Offset(0, -6), StillScreenWait.offset(
                capture(StillScreenWaitTest::textColor),
                capture((x, y) -> y + 6 < 40 ? textColor(x, y + 6) : otherTextColor(x, y)),
                false));
    }

    /** The panel is eight of the ten chunks of each row. */
    @Test
    void aSidePanelThatDoesNotMoveDoesNotVote() {
        IntBinaryOperator panel = (x, y) -> otherTextColor(x, y);
        assertEquals(new Offset(0, -6), StillScreenWait.offset(
                capture((x, y) -> x < 80 ? panel.applyAsInt(x, y) : textColor(x, y)),
                capture((x, y) -> x < 80 ? panel.applyAsInt(x, y) :
                        y + 6 < 40 ? textColor(x, y + 6) : 0), false));
    }

    /**
     * The right half of each row is stripes that repeat each 4 rows, and 6 of the 40 rows stay.
     * With one vote for each pair of chunks, -2 and 2 would get 190 votes each, and -34 only 60.
     */
    @Test
    void aChunkOnManyRowsVotesLittleForEachOne() {
        IntBinaryOperator before = (x, y) -> x < 50 ? textColor(x, y) : stripeColor(x, y);
        assertEquals(new Offset(0, -34), StillScreenWait.offset(capture(before), capture((x, y) ->
                y + 34 < 40 ? before.applyAsInt(x, y + 34) :
                        x < 50 ? otherTextColor(x, y) : stripeColor(x, y + 34)), false));
    }

    private static int stripeColor(int x, int y) {
        return (y % 4 * 7919 + x / 3 * 104729) & 0xFFFFFF;
    }

    @Test
    void aPageThatChangesHasNoOffset() {
        assertNull(StillScreenWait.offset(capture(StillScreenWaitTest::textColor),
                capture(StillScreenWaitTest::otherTextColor), false));
    }

    /** Two of the 34 rows that stay match: less than a quarter. */
    @Test
    void aFewEqualRowsGiveNoOffset() {
        assertNull(StillScreenWait.offset(capture(StillScreenWaitTest::textColor),
                capture((x, y) -> y == 3 || y == 4 ? textColor(x, y + 6) :
                        otherTextColor(x, y)), false));
    }

    @Test
    void theColumnsThatMovedRightGiveTheirOffset() {
        IntBinaryOperator columnColor = (x, y) -> (x * 7919 + y / 3 * 104729) & 0xFFFFFF;
        assertEquals(new Offset(5, 0), StillScreenWait.offset(capture(columnColor),
                capture((x, y) -> x >= 5 ? columnColor.applyAsInt(x - 5, y) : 0), true));
    }

    /** A capture slower than the interval between captures still gives its band. */
    @Test
    void noCaptureIsDueWhileACaptureRuns() {
        StillScreenWait stillScreenWait =
                new StillScreenWait(page, at(0), StillScreenWait.maxWaitDuration);
        stillScreenWait.setRunningCapture(new WaitCapture(new CompletableFuture<>(), at(0)));
        assertFalse(stillScreenWait.captureDue(at(100)));
    }

    @Test
    void aCaptureThatRunsAtAWheelEventGivesTheBandBeforeThatEvent() {
        StillScreenWait stillScreenWait =
                new StillScreenWait(page, at(0), StillScreenWait.maxWaitDuration);
        stillScreenWait.setRunningCapture(
                new WaitCapture(CompletableFuture.completedFuture(movedPage), at(40)));
        stillScreenWait.restart(at(50));
        assertEquals(State.WAITING, stillScreenWait.addDoneCapture());
        assertEquals(State.WAITING, stillScreenWait.add(movedPage, at(90)));
        assertEquals(State.WAITING, stillScreenWait.add(movedPage, at(130)));
        assertEquals(State.UNCHANGED, stillScreenWait.add(movedPage, at(550)));
    }

    static Instant at(int millis) {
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
        StillScreenWait stillScreenWait =
                new StillScreenWait(page, at(0), StillScreenWait.maxWaitDuration);
        assertEquals(State.WAITING, stillScreenWait.add(page, at(0)));
        assertEquals(State.WAITING, stillScreenWait.add(movedPage, at(40)));
        assertEquals(State.WAITING, stillScreenWait.add(movedPage, at(80)));
        assertEquals(State.MOVED, stillScreenWait.add(movedPage, at(120)));
    }

    @Test
    void aScreenThatDoesNotMoveInTimeIsUnchanged() {
        StillScreenWait stillScreenWait =
                new StillScreenWait(page, at(0), Duration.ofMillis(250));
        assertEquals(State.WAITING, stillScreenWait.add(page, at(240)));
        assertEquals(State.UNCHANGED, stillScreenWait.add(page, at(250)));
    }

    @Test
    void aMoveThatGoesOnEndsTheWait500MillisecondsAfterItStarts() {
        StillScreenWait stillScreenWait =
                new StillScreenWait(page, at(0), Duration.ofMillis(250));
        assertEquals(State.WAITING, stillScreenWait.add(movedPage, at(40)));
        for (int millis = 80; millis < 540; millis += 40)
            assertEquals(State.WAITING, stillScreenWait.add(
                    millis % 80 == 0 ? otherMovedPage : movedPage, at(millis)));
        assertEquals(State.MOVED, stillScreenWait.add(movedPage, at(540)));
    }

    @Test
    void afterOneMoreWheelEventTheScreenMustMoveFromTheLastCapture() {
        StillScreenWait stillScreenWait =
                new StillScreenWait(page, at(0), StillScreenWait.maxWaitDuration);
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
        StillScreenWait stillScreenWait =
                new StillScreenWait(null, at(0), StillScreenWait.maxWaitDuration);
        assertEquals(State.WAITING, stillScreenWait.add(page, at(0)));
        assertEquals(State.WAITING, stillScreenWait.add(page, at(40)));
        assertEquals(State.MOVED, stillScreenWait.add(page, at(80)));
    }

}
