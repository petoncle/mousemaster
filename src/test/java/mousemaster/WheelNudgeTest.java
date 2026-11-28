package mousemaster;

import mousemaster.WheelNudge.WheelRatio;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class WheelNudgeTest {

    /** 300 pixels for a notch, and a part of a notch in proportion. */
    private static final WheelRatio proportionalRatio = new WheelRatio(2.5, false);
    /** 153 pixels for a notch, and nothing for a part of a notch. */
    private static final WheelRatio wholeNotchRatio = new WheelRatio(153 / 120d, true);
    private static final double allowedErrorPixelCount = 26;

    /** The correction scrolls 100 pixels of the 150 that are left, and no more. */
    @Test
    void aNudgeCorrectsItsDistanceOneTimeWithTheMeasuredRatio() {
        WheelNudge nudge = new WheelNudge(750, proportionalRatio, 0, allowedErrorPixelCount);
        assertEquals(300, nudge.start());
        assertEquals(75, nudge.advance(600d));
        assertEquals(0, nudge.advance(100d));
        assertEquals(new WheelRatio(700 / 375d, false), nudge.ratio());
    }

    @Test
    void aDistanceWithinTheAllowedErrorGetsNoCorrection() {
        WheelNudge nudge = new WheelNudge(750, proportionalRatio, 0, allowedErrorPixelCount);
        assertEquals(300, nudge.start());
        assertEquals(0, nudge.advance(745d));
    }

    /** 400 units scroll 800 pixels: the 200 pixels that are left are 100 units, not 75. */
    @Test
    void theUnitsOfAnAddedDistanceCountInTheMeasuredRatio() {
        WheelNudge nudge = new WheelNudge(750, proportionalRatio, 0, allowedErrorPixelCount);
        assertEquals(300, nudge.start());
        assertEquals(100, nudge.addDistance(250));
        assertEquals(100, nudge.advance(800d));
    }

    /** The estimate is 1.4 pixels for a unit: 56 pixels are 40 units. */
    @Test
    void anUnmeasuredNudgeSendsAnAddedDistanceAtOnce() {
        WheelNudge nudge = new WheelNudge(750, null, 1.4, allowedErrorPixelCount);
        nudge.stopMeasuring();
        assertEquals(60, nudge.start());
        assertEquals(40, nudge.addDistance(56));
    }

    /** The estimate is 1.4 pixels for a unit. */
    @Test
    void theFirstScrollOfAShortDistanceIsLessThanHalfANotch() {
        assertEquals(40, new WheelNudge(56, null, 1.4, allowedErrorPixelCount).start());
    }

    /** Windows gives -1 lines for its setting of one screen at a time. */
    @Test
    void aNegativeEstimateGivesHalfANotch() {
        assertEquals(60,
                new WheelNudge(56, null, -1 / 6d, allowedErrorPixelCount).start());
    }

    /** The rest is 597 pixels: four notches, not 468 units. */
    @Test
    void theRestInAnAppOfWholeNotchesIsWholeNotches() {
        WheelNudge nudge = new WheelNudge(750, null, 1.3, allowedErrorPixelCount);
        assertEquals(60, nudge.start());
        assertEquals(60, nudge.advance(0d));
        assertEquals(480, nudge.advance(153d));
    }

    @Test
    void aShortDistanceInAnAppOfWholeNotchesScrollsOneNotch() {
        assertEquals(120, new WheelNudge(51, wholeNotchRatio, 0, allowedErrorPixelCount)
                .start());
    }

    /** Five notches scroll 63 pixels too far: the nearest number of notches to correct is 0. */
    @Test
    void aCorrectionOfLessThanHalfANotchIsNone() {
        WheelNudge nudge = new WheelNudge(750, wholeNotchRatio, 0, allowedErrorPixelCount);
        assertEquals(600, nudge.start());
        assertEquals(0, nudge.advance(813d));
    }

    @Test
    void aFirstScrollAtTheEndOfTheTextLeavesTheRatioUnknown() {
        WheelNudge nudge = new WheelNudge(750, null, 1.4, allowedErrorPixelCount);
        assertEquals(60, nudge.start());
        assertEquals(60, nudge.advance(0d));
        assertEquals(0, nudge.advance(0d));
        assertNull(nudge.ratio());
    }

    @Test
    void aFailedMeasureIsNotAScrollOfNothing() {
        WheelNudge nudge = new WheelNudge(750, null, 1.4, allowedErrorPixelCount);
        assertEquals(60, nudge.start());
        assertEquals(0, nudge.advance(null));
        assertFalse(nudge.scrolledNothing());
    }

}
