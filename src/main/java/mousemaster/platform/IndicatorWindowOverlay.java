package mousemaster.platform;

import mousemaster.renderer.IndicatorWindow;

import java.util.List;

public interface IndicatorWindowOverlay extends Overlay {

    IndicatorWindow createIndicatorWindow();

    void setIndicatorExcludedFromCapture(boolean excludedFromCapture);

    /** The last window of each list is on top. */
    void orderIndicatorWindows(List<IndicatorWindow> windowsBelowOverlay,
                               List<IndicatorWindow> windowsAboveOverlay);

}
