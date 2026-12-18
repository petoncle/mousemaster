package mousemaster;

import java.time.Duration;
import java.util.List;
import java.util.stream.Collectors;

public record ResolvedMacroParallel(List<ResolvedMacroMove> moves, Duration duration,
                                    boolean settles) {

    @Override
    public String toString() {
        return moves.stream().map(Object::toString).collect(Collectors.joining(" ")) +
               (settles ? " settle " : " ") + duration;
    }

}
