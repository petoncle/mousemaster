package mousemaster;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.SequencedSet;

final class Recording {

    private final String registerName;
    private final Key comboCompletingKey;
    private final List<MacroParallel> parallels = new ArrayList<>();
    private List<MacroMove> moves = new ArrayList<>();
    private final SequencedSet<Key> pressedKeys = new LinkedHashSet<>();
    private Instant lastKeyEventTime;
    private boolean waitKept;

    Recording(String registerName, Key comboCompletingKey) {
        this.registerName = registerName;
        this.comboCompletingKey = comboCompletingKey;
    }

    String registerName() {
        return registerName;
    }

    Key comboCompletingKey() {
        return comboCompletingKey;
    }

    void keepWait() {
        waitKept = true;
    }

    void add(KeyEvent keyEvent) {
        Key key = keyEvent.key();
        if (keyEvent.isRelease() && !pressedKeys.remove(key))
            return;
        if (waitKept && lastKeyEventTime != null) {
            parallels.add(new MacroParallel(moves,
                    Duration.between(lastKeyEventTime, keyEvent.time())));
            moves = new ArrayList<>();
        }
        waitKept = false;
        lastKeyEventTime = keyEvent.time();
        if (keyEvent.isPress())
            pressedKeys.add(key);
        moves.add(keyMove(key, keyEvent.isPress()));
    }

    boolean empty() {
        return lastKeyEventTime == null;
    }

    String text() {
        List<MacroMove> lastMoves = new ArrayList<>(moves);
        for (Key key : pressedKeys.reversed())
            lastMoves.add(keyMove(key, false));
        List<MacroParallel> allParallels = new ArrayList<>(parallels);
        allParallels.add(new MacroParallel(lastMoves, Duration.ZERO));
        return Macro.outputString(new MacroSequence(allParallels));
    }

    private static KeyMacroMove keyMove(Key key, boolean press) {
        return new KeyMacroMove(KeyOrAlias.ofKey(key), false, press,
                MacroMoveDestination.MOUSEMASTER);
    }

}
