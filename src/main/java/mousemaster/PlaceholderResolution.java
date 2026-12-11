package mousemaster;

import java.util.Map;

public record PlaceholderResolution(Map<String, String> textByPlaceholder,
                                    double activeWindowCornerRadius, boolean caretShown) {
}
