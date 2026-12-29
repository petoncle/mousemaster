package mousemaster.macro;

import java.util.List;
import java.util.stream.Collectors;

public record ResolvedMacroSequence(List<ResolvedMacroParallel> parallels) {

    @Override
    public String toString() {
        return parallels.stream().map(Object::toString).collect(Collectors.joining(" "));
    }

}
