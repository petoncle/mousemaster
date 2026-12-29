package mousemaster.history;

import mousemaster.keyboard.Key;
import mousemaster.platform.App;

public sealed interface HistoryIsolationKey {

    record NoneHistoryIsolationKey() implements HistoryIsolationKey {

    }

    record ActiveAppHistoryIsolationKey(App activeApp)
            implements HistoryIsolationKey {
        @Override
        public String toString() {
            return activeApp == null ? "null" : activeApp.executableName();
        }
    }

    record ComboCompletingKeyHistoryIsolationKey(Key comboCompletingKey)
            implements HistoryIsolationKey {
        @Override
        public String toString() {
            return String.valueOf(comboCompletingKey);
        }
    }

}
