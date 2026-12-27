package mousemaster.platform;

public interface MouseController {

    void beginMove();

    void endMove();

    void moveBy(boolean xForward, double dx, boolean yForward, double dy);

    void synchronousMoveTo(int x, int y);

    void pressLeft();

    void pressMiddle();

    void pressRight();

    void releaseLeft();

    void releaseMiddle();

    void releaseRight();

    /** Whether an app can lose the click when the pressed button is released now. */
    boolean buttonPressedTooRecently();

    void wheelHorizontallyBy(boolean forward, double delta);

    void wheelVerticallyBy(boolean forward, double delta);

    int wheelScrollLineCount();

    boolean scrollUnitIsPixel();

    void showCursor();

    void hideCursor();

    boolean supportsRenderAsCursor();
}
