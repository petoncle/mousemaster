package mousemaster.macro;

import java.time.Duration;
import java.util.List;
import java.util.stream.Collectors;

public record ResolvedMacroParallel(List<ResolvedMacroMove> moves, Duration minDuration,
                                    Duration maxDuration) {

    /** Null minDuration: the parallel does not settle. */
    public boolean settles() {
        return minDuration != null;
    }

    @Override
    public String toString() {
        return moves.stream().map(Object::toString).collect(Collectors.joining(" ")) +
               (settles() ? " settle " + minDuration + " " : " ") + maxDuration;
    }

}
