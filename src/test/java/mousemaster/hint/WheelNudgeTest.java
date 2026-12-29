package mousemaster.hint;

import mousemaster.hint.WheelNudge.WheelRatio;
import mousemaster.mouse.Follows;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class WheelNudgeTest {

    /** 300 pixels for a notch, and a part of a notch in proportion. */
    private static final WheelRatio proportionalRatio = new WheelRatio(2.5, false, 300);
    /** 153 pixels for a notch, and nothing for a part of a notch. */
    private static final WheelRatio wholeNotchRatio = new WheelRatio(153 / 120d, true, 120);
    private static final double allowedErrorPixelCount = 26;

    /** The first scroll goes 600 pixels of 750, and 2 pixels for a unit. */
    @Test
    void aShortScrollChangesTheRatioOnceTheTextScrollsAgain() {
        WheelNudge nudge = nudge(750, proportionalRatio, 0);
        assertEquals(300, nudge.start());
        assertEquals(60, nudge.advance(600d));
        assertEquals(proportionalRatio, nudge.confirmedRatio());
        assertEquals(0, nudge.advance(120d));
        assertEquals(new WheelRatio(2, false, 300), nudge.confirmedRatio());
    }

    @Test
    void aScrollThatTheEndOfTheTextStopsDoesNotChangeTheRatio() {
        WheelNudge nudge = nudge(750, proportionalRatio, 0);
        assertEquals(300, nudge.start());
        assertEquals(288, nudge.advance(30d));
        assertEquals(0, nudge.advance(0d));
        assertEquals(proportionalRatio, nudge.confirmedRatio());
    }

    @Test
    void aFirstScrollThatTheEndOfTheTextStopsGivesNoRatio() {
        WheelNudge nudge = nudge(750, null, 1.4);
        assertEquals(60, nudge.start());
        assertEquals(14940, nudge.advance(3d));
        assertEquals(0, nudge.advance(0d));
        assertNull(nudge.confirmedRatio());
    }

    /** 273 notches are 32760 units, and the largest number of 16 bits is 32767. */
    @Test
    void aScrollHasNoMoreUnitsThanAWheelEventOfWindows() {
        WheelNudge nudge = nudge(750, null, 1.4);
        assertEquals(60, nudge.start());
        assertEquals(32760, nudge.advance(1d));
    }

    /** 40 units scroll 100 pixels, and 32 units scroll back 80 of them. */
    @Test
    void aScrollBackAsFarAsExpectedConfirmsTheRatioOfTheFirstScroll() {
        WheelNudge nudge = nudge(20, null, 0.5);
        assertEquals(40, nudge.start());
        assertEquals(-32, nudge.advance(100d));
        assertNull(nudge.confirmedRatio());
        assertEquals(0, nudge.advance(-80d));
        assertEquals(new WheelRatio(2.5, false, 40), nudge.confirmedRatio());
    }

    /** The end of the text stopped the first scroll: its ratio is 1.5 and not 2.5. */
    @Test
    void aScrollBackFartherThanExpectedDoesNotConfirmTheRatioOfTheFirstScroll() {
        WheelNudge nudge = nudge(20, null, 0.5);
        assertEquals(40, nudge.start());
        assertEquals(-27, nudge.advance(60d));
        assertEquals(11, nudge.advance(-68d));
        assertNull(nudge.confirmedRatio());
    }

    @Test
    void aScrollFartherThanExpectedChangesTheRatio() {
        WheelNudge nudge = nudge(75, proportionalRatio, 0);
        assertEquals(30, nudge.start());
        assertEquals(-15, nudge.advance(150d));
        assertEquals(new WheelRatio(5, false, 30), nudge.confirmedRatio());
    }

    /** A pixel more or less is much of a short scroll. */
    @Test
    void onlyAScrollOfAtLeastAsManyUnitsChangesTheRatio() {
        WheelNudge nudge = nudge(375, proportionalRatio, 0);
        assertEquals(150, nudge.start());
        assertEquals(0, nudge.advance(378d));
        assertEquals(proportionalRatio, nudge.confirmedRatio());
        nudge = nudge(1500, proportionalRatio, 0);
        assertEquals(600, nudge.start());
        assertEquals(0, nudge.advance(1506d));
        assertEquals(new WheelRatio(2.51, false, 600), nudge.confirmedRatio());
    }

    @Test
    void anUnconfirmedRatioGivesTheUnitsOfTheStart() {
        WheelNudge nudge = new WheelNudge(false, true, null, null, Follows.TEXT, 750, null,
                proportionalRatio, 1.4, allowedErrorPixelCount, WheelNudge.NotchRounding.NEAREST);
        assertEquals(300, nudge.start());
        assertNull(nudge.confirmedRatio());
        assertEquals(0, nudge.advance(750d));
        assertEquals(proportionalRatio, nudge.confirmedRatio());
    }

    /** 520 pixels are 3.4 notches. 450 pixels are 2.94: three notches go 9 pixels too far. */
    @Test
    void theNotchRoundingLeavesOutAnErrorThatIsAllowed() {
        assertEquals(360, wholeNotchRatio.unitCount(520, WheelNudge.NotchRounding.DOWN,
                allowedErrorPixelCount));
        assertEquals(360, wholeNotchRatio.unitCount(520, WheelNudge.NotchRounding.NEAREST,
                allowedErrorPixelCount));
        assertEquals(480, wholeNotchRatio.unitCount(520, WheelNudge.NotchRounding.UP,
                allowedErrorPixelCount));
        assertEquals(360, wholeNotchRatio.unitCount(450, WheelNudge.NotchRounding.DOWN,
                allowedErrorPixelCount));
        assertEquals(360, wholeNotchRatio.unitCount(470, WheelNudge.NotchRounding.UP,
                allowedErrorPixelCount));
    }

    @Test
    void aScrollInTheOtherDirectionGivesNoRatio() {
        WheelNudge nudge = nudge(750, null, 1.4);
        assertEquals(60, nudge.start());
        assertEquals(0, nudge.advance(-90d));
        assertNull(nudge.confirmedRatio());
    }

    @Test
    void aDistanceWithinTheAllowedErrorGetsNoCorrection() {
        WheelNudge nudge = nudge(750, proportionalRatio, 0);
        assertEquals(300, nudge.start());
        assertEquals(0, nudge.advance(745d));
    }

    /** 400 units scroll 1200 pixels, 3 for a unit: the 200 pixels too many are 67 units. */
    @Test
    void theUnitsOfAnAddedDistanceCountInTheMeasuredRatio() {
        WheelNudge nudge = nudge(750, proportionalRatio, 0);
        assertEquals(300, nudge.start());
        assertEquals(100, nudge.addDistance(250));
        assertEquals(-67, nudge.advance(1200d));
    }

    /** The estimate is 1.4 pixels for a unit: 56 pixels are 40 units. */
    @Test
    void anUnmeasuredNudgeSendsAnAddedDistanceAtOnce() {
        WheelNudge nudge = nudge(750, null, 1.4);
        nudge.stopMeasuring();
        assertEquals(60, nudge.start());
        assertEquals(40, nudge.addDistance(56));
    }

    /** The estimate is 1.4 pixels for a unit. */
    @Test
    void theFirstScrollOfAShortDistanceIsLessThanHalfANotch() {
        assertEquals(40, nudge(56, null, 1.4).start());
    }

    /** Windows gives -1 lines for its setting of one screen at a time. */
    @Test
    void aNegativeEstimateGivesHalfANotch() {
        assertEquals(60,
                nudge(56, null, -1 / 6d).start());
    }

    /** The rest is 597 pixels: four notches, not 468 units. */
    @Test
    void theRestInAnAppOfWholeNotchesIsWholeNotches() {
        WheelNudge nudge = nudge(750, null, 1.3);
        assertEquals(60, nudge.start());
        assertEquals(60, nudge.advance(0d));
        assertEquals(480, nudge.advance(153d));
    }

    @Test
    void aShortDistanceInAnAppOfWholeNotchesScrollsOneNotch() {
        assertEquals(120, nudge(51, wholeNotchRatio, 0)
                .start());
    }

    /** Five notches scroll 63 pixels too far: the nearest number of notches to correct is 0. */
    @Test
    void aCorrectionOfLessThanHalfANotchIsNone() {
        WheelNudge nudge = nudge(750, wholeNotchRatio, 0);
        assertEquals(600, nudge.start());
        assertEquals(0, nudge.advance(813d));
    }

    @Test
    void aFirstScrollAtTheEndOfTheTextLeavesTheRatioUnknown() {
        WheelNudge nudge = nudge(750, null, 1.4);
        assertEquals(60, nudge.start());
        assertEquals(60, nudge.advance(0d));
        assertEquals(0, nudge.advance(0d));
        assertNull(nudge.confirmedRatio());
    }

    @Test
    void aFailedMeasureIsNotAScrollOfNothing() {
        WheelNudge nudge = nudge(750, null, 1.4);
        assertEquals(60, nudge.start());
        assertEquals(0, nudge.advance(null));
        assertFalse(nudge.scrolledNothing());
    }


    private static WheelNudge nudge(double askedPixelCount, WheelRatio ratio,
                                    double estimatedUnitPixelCount) {
        return new WheelNudge(false, true, null, null, Follows.TEXT, askedPixelCount,
                ratio, null, estimatedUnitPixelCount, allowedErrorPixelCount,
                WheelNudge.NotchRounding.NEAREST);
    }

}
