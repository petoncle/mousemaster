package mousemaster.hint;

import mousemaster.hint.ScreenChangeWait.State;
import mousemaster.platform.DesktopCapture;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;

import static mousemaster.hint.StillScreenWaitTest.at;
import static mousemaster.hint.StillScreenWaitTest.capture;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScreenChangeWaitTest {

    private static final DesktopCapture page = capture("abcdefghij", "abcdefghij",
            "abcdefghij", "abcdefghij");
    /** One chunk of forty changed. */
    private static final DesktopCapture editedPage = capture("abcdefghij", "abcdefghiz",
            "abcdefghij", "abcdefghij");
    private static final DesktopCapture otherEditedPage = capture("abcdefghij", "abcdefghiy",
            "abcdefghij", "abcdefghij");
    private static final DesktopCapture newPage = capture("klmnopqrst", "klmnopqrst",
            "klmnopqrst", "klmnopqrst");

    @Test
    void aChangeSettlesOnceTheAreaIsStillForTwoCaptures() {
        ScreenChangeWait screenChangeWait = new ScreenChangeWait(page, at(0));
        assertEquals(State.WAITING, screenChangeWait.add(page, at(0)));
        assertEquals(State.WAITING, screenChangeWait.add(editedPage, at(40)));
        assertEquals(State.WAITING, screenChangeWait.add(editedPage, at(80)));
        assertEquals(State.SETTLED, screenChangeWait.add(editedPage, at(120)));
        assertFalse(screenChangeWait.moved());
    }

    @Test
    void withoutAChangeTheWaitEndsAfter500Milliseconds() {
        ScreenChangeWait screenChangeWait = new ScreenChangeWait(page, at(0));
        assertEquals(State.WAITING, screenChangeWait.add(page, at(480)));
        assertEquals(State.UNCHANGED, screenChangeWait.add(page, at(500)));
    }

    /** An app can take most of the wait to change its screen. */
    @Test
    void aChangeLateInTheWaitCounts() {
        ScreenChangeWait screenChangeWait = new ScreenChangeWait(page, at(0));
        assertEquals(State.WAITING, screenChangeWait.add(page, at(440)));
        assertEquals(State.WAITING, screenChangeWait.add(editedPage, at(480)));
        assertEquals(State.WAITING, screenChangeWait.add(editedPage, at(520)));
        assertEquals(State.SETTLED, screenChangeWait.add(editedPage, at(560)));
    }

    /** A spinner never stops changing. */
    @Test
    void aChangeThatGoesOnSettles500MillisecondsAfterItStarts() {
        ScreenChangeWait screenChangeWait = new ScreenChangeWait(page, at(0));
        assertEquals(State.WAITING, screenChangeWait.add(editedPage, at(40)));
        for (int millis = 80; millis < 540; millis += 40)
            assertEquals(State.WAITING, screenChangeWait.add(
                    millis % 80 == 0 ? otherEditedPage : editedPage, at(millis)));
        assertEquals(State.SETTLED, screenChangeWait.add(editedPage, at(540)));
    }

    @Test
    void aChangeOfAQuarterOfTheAreaOrMoreIsAMove() {
        ScreenChangeWait screenChangeWait = new ScreenChangeWait(page, at(0));
        screenChangeWait.add(newPage, at(40));
        assertTrue(screenChangeWait.moved());
    }

    /** A menu that opens and closes during the wait. */
    @Test
    void aChangeThatGoesBackToTheScanChangesNothing() {
        ScreenChangeWait screenChangeWait = new ScreenChangeWait(page, at(0));
        assertEquals(State.WAITING, screenChangeWait.add(editedPage, at(40)));
        assertEquals(State.WAITING, screenChangeWait.add(page, at(80)));
        assertEquals(State.WAITING, screenChangeWait.add(page, at(120)));
        assertEquals(State.UNCHANGED, screenChangeWait.add(page, at(160)));
    }

    @Test
    void anotherInputKeepsTheChangeThatTheWaitFound() {
        ScreenChangeWait screenChangeWait = new ScreenChangeWait(page, at(0));
        assertEquals(State.WAITING, screenChangeWait.add(editedPage, at(40)));
        screenChangeWait.restart(at(60));
        assertEquals(State.WAITING, screenChangeWait.add(editedPage, at(80)));
        assertEquals(State.SETTLED, screenChangeWait.add(editedPage, at(120)));
    }

    @Test
    void withoutAThumbnailOfTheScanTheAreaChangedAndMoved() {
        ScreenChangeWait screenChangeWait = new ScreenChangeWait(null, at(0));
        assertEquals(State.WAITING, screenChangeWait.add(page, at(0)));
        assertEquals(State.WAITING, screenChangeWait.add(page, at(40)));
        assertEquals(State.SETTLED, screenChangeWait.add(page, at(80)));
        assertTrue(screenChangeWait.moved());
    }

    /** isscreensettled stays pressed until a scan starts, even after another input. */
    @Test
    void anotherInputDoesNotStartASettledWaitAgain() {
        ScreenChangeWait screenChangeWait = new ScreenChangeWait(page, at(0));
        screenChangeWait.add(editedPage, at(40));
        screenChangeWait.add(editedPage, at(80));
        assertEquals(State.SETTLED, screenChangeWait.add(editedPage, at(120)));
        screenChangeWait.restart(at(140));
        assertTrue(screenChangeWait.settled());
        assertFalse(screenChangeWait.captureDue(at(200)));
    }

    /** A capture slower than the interval between captures still gives its thumbnail. */
    @Test
    void noCaptureIsDueWhileACaptureRuns() {
        ScreenChangeWait screenChangeWait = new ScreenChangeWait(page, at(0));
        screenChangeWait.setRunningCapture(new WaitCapture(new CompletableFuture<>(), at(0)));
        assertFalse(screenChangeWait.captureDue(at(100)));
    }

    @Test
    void anotherInputDropsTheCaptureThatStartedBeforeIt() {
        ScreenChangeWait screenChangeWait = new ScreenChangeWait(page, at(0));
        assertEquals(State.WAITING, screenChangeWait.add(editedPage, at(40)));
        screenChangeWait.setRunningCapture(
                new WaitCapture(CompletableFuture.completedFuture(editedPage), at(80)));
        screenChangeWait.restart(at(90));
        assertEquals(State.WAITING, screenChangeWait.addDoneCapture());
        assertEquals(State.WAITING, screenChangeWait.add(editedPage, at(120)));
        assertEquals(State.SETTLED, screenChangeWait.add(editedPage, at(160)));
    }

    /** The scan reads the area as it is. */
    @Test
    void aThumbnailThatFailsSettlesTheWait() {
        ScreenChangeWait screenChangeWait = new ScreenChangeWait(page, at(0));
        assertEquals(State.SETTLED, screenChangeWait.add(null, at(40)));
        assertTrue(screenChangeWait.settled());
    }

}
