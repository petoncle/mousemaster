package mousemaster;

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

    public boolean pollUnhandledKeyJustPressedInCurrentMode() {
        return keyboardManager.pollUnhandledKeyJustPressedInCurrentMode();
    }

    public boolean recordingRunning() {
        return keyboardManager.recordingRunning();
    }

    public boolean registerPlayRunning() {
        return keyboardManager.registerPlayRunning();
    }
}
