package mousemaster;

public record HistoryConfiguration(int maxCount, Isolation isolation, boolean followsText,
                                   boolean cycleWrapEnabled, boolean cycleUnsaveEnabled) {

}
