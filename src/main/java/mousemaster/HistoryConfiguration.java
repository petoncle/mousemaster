package mousemaster;

public record HistoryConfiguration(int maxSize, Isolation isolation, boolean followsText,
                                   boolean cycleWrapEnabled) {

}
