package mousemaster.register;

import mousemaster.history.Isolation;

public record RegisterConfiguration(String text, Isolation isolation,
                                    boolean keepSettlesInRecording) {
}
