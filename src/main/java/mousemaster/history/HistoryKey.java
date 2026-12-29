package mousemaster.history;

import mousemaster.history.HistoryIsolationKey.NoneHistoryIsolationKey;

public record HistoryKey(String historyName, HistoryIsolationKey isolationKey) {

    @Override
    public String toString() {
        return isolationKey instanceof NoneHistoryIsolationKey ?
                historyName : historyName + " (" + isolationKey + ")";
    }

}
