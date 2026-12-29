package mousemaster.hint;

import mousemaster.mouse.Follows;
import mousemaster.platform.App;
import mousemaster.platform.DesktopCapture;
import mousemaster.screen.Offset;
import mousemaster.screen.Rectangle;

public class WheelNudge {

    /** A scroll of more units gives a more exact ratio: scrolledUnitCount are those of its scroll. */
    record WheelRatio(double unitPixelCount, boolean wholeNotches, int scrolledUnitCount) {

        int unitCount(double pixelCount, NotchRounding notchRounding,
                      double allowedErrorPixelCount) {
            double notchPixelCount = unitPixelCount * notchUnitCount;
            double unitCount = !wholeNotches ? Math.round(pixelCount / unitPixelCount) :
                    notchUnitCount * switch (notchRounding) {
                        case DOWN -> Math.floor(
                                (pixelCount + allowedErrorPixelCount) / notchPixelCount);
                        case NEAREST -> Math.round(pixelCount / notchPixelCount);
                        case UP -> Math.ceil(
                                (pixelCount - allowedErrorPixelCount) / notchPixelCount);
                    };
            return (int) Math.clamp(unitCount, -maxUnitCount, maxUnitCount);
        }

    }

    enum NotchRounding {DOWN, NEAREST, UP}

    public static final int notchUnitCount = 120;
    /** A wheel event of Windows has 16 bits for its units. */
    private static final int maxUnitCount = Short.MAX_VALUE / notchUnitCount * notchUnitCount;
    private static final int maxFirstUnitCount = notchUnitCount / 2;

    private enum Scroll {FIRST, REST_OF_THE_NOTCH, REST, CORRECTION}

    private final boolean horizontal;
    private final boolean forward;
    private final App app;
    private final Rectangle windowRectangle;
    private Follows targetFollows;
    private DesktopCapture windowCapture;
    private final double allowedErrorPixelCount;
    private final NotchRounding notchRounding;
    private final double estimatedUnitPixelCount;
    private double askedPixelCount;
    private WheelRatio ratio;
    private WheelRatio confirmedRatio;
    /** The end of the text can have stopped its scroll: it is right if the text scrolls again. */
    private WheelRatio unconfirmedRatio;
    private Scroll lastScroll;
    private int lastScrollUnitCount;
    private boolean wholeNotches;
    private double scrolledPixelCount;
    private boolean measured = true;

    WheelNudge(boolean horizontal, boolean forward, App app, Rectangle windowRectangle,
               Follows targetFollows, double askedPixelCount, WheelRatio confirmedRatio,
               WheelRatio unconfirmedRatio, double estimatedUnitPixelCount,
               double allowedErrorPixelCount, NotchRounding notchRounding) {
        this.horizontal = horizontal;
        this.forward = forward;
        this.app = app;
        this.windowRectangle = windowRectangle;
        this.targetFollows = targetFollows;
        this.askedPixelCount = askedPixelCount;
        this.confirmedRatio = confirmedRatio;
        this.unconfirmedRatio = unconfirmedRatio;
        ratio = confirmedRatio == null ? unconfirmedRatio : confirmedRatio;
        wholeNotches = ratio != null && ratio.wholeNotches();
        this.estimatedUnitPixelCount = estimatedUnitPixelCount;
        this.allowedErrorPixelCount = allowedErrorPixelCount;
        this.notchRounding = notchRounding;
    }

    int start() {
        if (ratio != null) {
            lastScroll = Scroll.REST;
            lastScrollUnitCount = unitCountAtLeastOne(askedPixelCount);
        }
        else {
            lastScroll = Scroll.FIRST;
            lastScrollUnitCount = estimatedUnitCount(askedPixelCount);
        }
        return lastScrollUnitCount;
    }

    /** The units go the whole distance not yet scrolled: small distances add up. */
    int addDistance(double addedPixelCount) {
        askedPixelCount += addedPixelCount;
        if (ratio == null && measured)
            return 0;
        int unitCount = ratio == null ? estimatedUnitCount(addedPixelCount) :
                unitCountAtLeastOne(askedPixelCount - scrolledPixelCount) - lastScrollUnitCount;
        lastScrollUnitCount += unitCount;
        return unitCount;
    }

    /** Null without a known ratio. */
    Offset expectedTextOffset() {
        if (ratio == null || !measured)
            return null;
        int pixelCount = (int) Math.round(lastScrollUnitCount * ratio.unitPixelCount());
        int textPixelCount = forward ? -pixelCount : pixelCount;
        return horizontal ? new Offset(textPixelCount, 0) : new Offset(0, textPixelCount);
    }

    void stopMeasuring() {
        measured = false;
    }

    int advance(Double lastScrollPixelCount) {
        if (lastScrollPixelCount == null)
            stopMeasuring();
        if (!measured)
            return 0;
        scrolledPixelCount += lastScrollPixelCount;
        if (lastScrollPixelCount == 0) {
            if (lastScroll != Scroll.FIRST)
                return 0;
            lastScroll = Scroll.REST_OF_THE_NOTCH;
            lastScrollUnitCount = notchUnitCount - lastScrollUnitCount;
            return lastScrollUnitCount;
        }
        if (lastScrollPixelCount > 0 == lastScrollUnitCount > 0)
            updateRatio(lastScrollPixelCount);
        if (lastScroll == Scroll.CORRECTION || ratio == null)
            return 0;
        lastScroll = lastScroll == Scroll.REST ? Scroll.CORRECTION : Scroll.REST;
        lastScrollUnitCount = ratio.unitCount(unscrolledPixelCount(), notchRounding,
                allowedErrorPixelCount);
        return lastScrollUnitCount;
    }

    private int unitCountAtLeastOne(double pixelCount) {
        return Math.max(ratio.wholeNotches() ? notchUnitCount : 1,
                ratio.unitCount(pixelCount, notchRounding, allowedErrorPixelCount));
    }

    private void updateRatio(double lastScrollPixelCount) {
        if (unconfirmedRatio != null && (lastScrollUnitCount > 0 ||
                Math.abs(unexpectedPixelCount(lastScrollPixelCount)) <= allowedErrorPixelCount)) {
            confirmedRatio = unconfirmedRatio;
            ratio = confirmedRatio;
        }
        unconfirmedRatio = null;
        wholeNotches |= lastScroll == Scroll.REST_OF_THE_NOTCH;
        int scrolledUnitCount =
                lastScroll == Scroll.REST_OF_THE_NOTCH ? notchUnitCount : lastScrollUnitCount;
        WheelRatio lastScrollRatio = new WheelRatio(lastScrollPixelCount / scrolledUnitCount,
                wholeNotches, Math.abs(scrolledUnitCount));
        if (confirmedRatio == null) {
            unconfirmedRatio = lastScrollRatio;
            ratio = unconfirmedRatio;
            return;
        }
        double unexpectedPixelCount = unexpectedPixelCount(lastScrollPixelCount);
        if (unexpectedPixelCount < -allowedErrorPixelCount)
            unconfirmedRatio = lastScrollRatio;
        else if (unexpectedPixelCount > allowedErrorPixelCount ||
                 lastScrollRatio.scrolledUnitCount() >= confirmedRatio.scrolledUnitCount()) {
            confirmedRatio = lastScrollRatio;
            ratio = confirmedRatio;
        }
    }

    /** Negative when the last scroll went less far than its ratio says. */
    private double unexpectedPixelCount(double lastScrollPixelCount) {
        return Math.abs(lastScrollPixelCount) -
               Math.abs(lastScrollUnitCount) * ratio.unitPixelCount();
    }

    boolean scrolledNothing() {
        return measured && scrolledPixelCount == 0;
    }

    WheelRatio confirmedRatio() {
        return confirmedRatio;
    }

    WheelRatio unconfirmedRatio() {
        return unconfirmedRatio;
    }

    boolean horizontal() {
        return horizontal;
    }

    boolean forward() {
        return forward;
    }

    App app() {
        return app;
    }

    Rectangle windowRectangle() {
        return windowRectangle;
    }

    Follows targetFollows() {
        return targetFollows;
    }

    void setTargetFollows(Follows targetFollows) {
        this.targetFollows = targetFollows;
    }

    DesktopCapture windowCapture() {
        return windowCapture;
    }

    void setWindowCapture(DesktopCapture windowCapture) {
        this.windowCapture = windowCapture;
    }

    double unscrolledPixelCount() {
        double restPixelCount = askedPixelCount - scrolledPixelCount;
        return !measured || Math.abs(restPixelCount) <= allowedErrorPixelCount ? 0 :
                restPixelCount;
    }

    private int estimatedUnitCount(double pixelCount) {
        return estimatedUnitPixelCount <= 0 ? maxFirstUnitCount :
                (int) Math.clamp(Math.round(pixelCount / estimatedUnitPixelCount), 1,
                        maxFirstUnitCount);
    }

}
