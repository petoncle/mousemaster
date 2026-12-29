package mousemaster.keyboard;

import java.util.Set;

public class KeyboardState {

    private final KeyboardManager keyboardManager;


    public KeyboardState(KeyboardManager keyboardManager) {
        this.keyboardManager = keyboardManager;
    }

    public boolean pressingUnhandledKey() {
        return keyboardManager.pressingUnhandledKey();
    }

    public boolean pressingUnhandledKeyInCurrentMode() {
        return keyboardManager.pressingUnhandledKeyInCurrentMode();
    }

    public void clearUnhandledKeyTime() {
        keyboardManager.clearUnhandledKeyTime();
    }

    public Set<String> recordingRegisterNames() {
        return keyboardManager.recordingRegisterNames();
    }

    public String playingRegisterName() {
        return keyboardManager.playingRegisterName();
    }

    public boolean registerPlayStopped() {
        return keyboardManager.registerPlayStopped();
    }
}
