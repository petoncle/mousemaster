package mousemaster;

import mousemaster.platform.DesktopCapture;

class WheelNudge {

    record WheelRatio(double unitPixelCount, boolean wholeNotches) {

        int nearestUnitCount(double pixelCount) {
            if (wholeNotches)
                return (int) Math.round(pixelCount / (unitPixelCount * notchUnitCount)) *
                       notchUnitCount;
            return (int) Math.round(pixelCount / unitPixelCount);
        }

        int nearestUnitCountAtLeastOne(double pixelCount) {
            return Math.max(wholeNotches ? notchUnitCount : 1, nearestUnitCount(pixelCount));
        }

    }

    static final int notchUnitCount = 120;
    private static final int maxFirstUnitCount = notchUnitCount / 2;

    private enum Scroll {FIRST, REST_OF_THE_NOTCH, REST, CORRECTION}

    private final boolean horizontal;
    private final boolean forward;
    private final App app;
    private final Rectangle windowRectangle;
    private TargetFollows targetFollows;
    private DesktopCapture windowCapture;
    private final double allowedErrorPixelCount;
    private final double estimatedUnitPixelCount;
    private double askedPixelCount;
    private WheelRatio ratio;
    private Scroll lastScroll;
    private int sentUnitCount;
    private double scrolledPixelCount;
    private boolean measured = true;

    WheelNudge(boolean horizontal, boolean forward, App app, Rectangle windowRectangle,
               TargetFollows targetFollows, double askedPixelCount, WheelRatio ratio,
               double estimatedUnitPixelCount, double allowedErrorPixelCount) {
        this.horizontal = horizontal;
        this.forward = forward;
        this.app = app;
        this.windowRectangle = windowRectangle;
        this.targetFollows = targetFollows;
        this.askedPixelCount = askedPixelCount;
        this.ratio = ratio;
        this.estimatedUnitPixelCount = estimatedUnitPixelCount;
        this.allowedErrorPixelCount = allowedErrorPixelCount;
    }

    int start() {
        if (ratio != null) {
            lastScroll = Scroll.REST;
            sentUnitCount = ratio.nearestUnitCountAtLeastOne(askedPixelCount);
        }
        else {
            lastScroll = Scroll.FIRST;
            sentUnitCount = estimatedUnitCount(askedPixelCount);
        }
        return sentUnitCount;
    }

    int addDistance(double addedPixelCount) {
        askedPixelCount += addedPixelCount;
        if (ratio == null && measured)
            return 0;
        int unitCount = ratio == null ? estimatedUnitCount(addedPixelCount) :
                ratio.nearestUnitCountAtLeastOne(addedPixelCount);
        sentUnitCount += unitCount;
        return unitCount;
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
        int unitCount = switch (lastScroll) {
            case FIRST -> {
                if (lastScrollPixelCount != 0) {
                    ratio = new WheelRatio(scrolledPixelCount / sentUnitCount, false);
                    lastScroll = Scroll.REST;
                    yield restUnitCount();
                }
                lastScroll = Scroll.REST_OF_THE_NOTCH;
                yield notchUnitCount - sentUnitCount;
            }
            case REST_OF_THE_NOTCH -> {
                if (scrolledPixelCount == 0)
                    yield 0;
                ratio = new WheelRatio(scrolledPixelCount / sentUnitCount, true);
                lastScroll = Scroll.REST;
                yield restUnitCount();
            }
            case REST -> {
                if (lastScrollPixelCount == 0)
                    yield 0;
                ratio = new WheelRatio(scrolledPixelCount / sentUnitCount, ratio.wholeNotches());
                lastScroll = Scroll.CORRECTION;
                yield restUnitCount();
            }
            case CORRECTION -> {
                if (lastScrollPixelCount != 0)
                    ratio = new WheelRatio(scrolledPixelCount / sentUnitCount,
                            ratio.wholeNotches());
                yield 0;
            }
        };
        sentUnitCount += unitCount;
        return unitCount;
    }

    boolean scrolledNothing() {
        return measured && scrolledPixelCount == 0;
    }

    WheelRatio ratio() {
        return ratio;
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

    TargetFollows targetFollows() {
        return targetFollows;
    }

    void setTargetFollows(TargetFollows targetFollows) {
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

    private int restUnitCount() {
        return ratio.nearestUnitCount(unscrolledPixelCount());
    }

    private int estimatedUnitCount(double pixelCount) {
        return estimatedUnitPixelCount <= 0 ? maxFirstUnitCount :
                (int) Math.clamp(Math.round(pixelCount / estimatedUnitPixelCount), 1,
                        maxFirstUnitCount);
    }

}
