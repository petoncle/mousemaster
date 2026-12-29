package mousemaster.platform;

import mousemaster.keyboard.Key;
import mousemaster.macro.ResolvedMacroMove;

import java.time.Duration;
import java.util.List;

public interface KeyboardController {

    void update(double delta);

    void reset();

    void sendMovesInOrder(List<ResolvedMacroMove> moves, boolean startRepeat);

    boolean keyEventsForOsPending();

    void keyPressedNotEaten(Key key);

    void keyReleasedNotEaten(Key key);

    void recordEarlyReleaseForQueuedPress(Key key);

    void clearEarlyReleaseForQueuedPress(Key key);

    Duration keyRepeatDelay();

    Duration keyRepeatInterval();
}
