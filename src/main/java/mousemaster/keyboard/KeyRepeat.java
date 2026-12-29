package mousemaster.keyboard;

import mousemaster.Clock;
import mousemaster.combo.ComboWatcher;
import mousemaster.command.CommandRunner;
import mousemaster.hint.HintManager;
import mousemaster.platform.KeyboardController;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

public class KeyRepeat {

    private final ComboWatcher comboWatcher;
    private final CommandRunner commandRunner;
    private final HintManager hintManager;
    private final KeyboardController keyboard;
    private final Clock clock;
    private Key key;
    private Duration keyboardDelay;
    private Duration keyboardInterval;
    private Instant lastPressTime;
    private Instant waitCheckTime;
    private boolean repeating;

    public KeyRepeat(ComboWatcher comboWatcher, CommandRunner commandRunner,
                     HintManager hintManager, KeyboardController keyboard, Clock clock) {
        this.comboWatcher = comboWatcher;
        this.commandRunner = commandRunner;
        this.hintManager = hintManager;
        this.keyboard = keyboard;
        this.clock = clock;
    }

    public void press(Key pressedKey, boolean eaten) {
        reset();
        if (!eaten || !comboWatcher.getMutatedMode().keyRepeat().enabled())
            return;
        key = pressedKey;
        keyboardDelay = keyboard.keyRepeatDelay();
        keyboardInterval = keyboard.keyRepeatInterval();
        lastPressTime = clock.now();
        waitCheckTime = lastPressTime;
    }

    public boolean keyHeld() {
        return key != null;
    }

    public void stop(Key stoppedKey) {
        if (stoppedKey.equals(key))
            reset();
    }

    public void update() {
        if (key == null)
            return;
        KeyRepeatConfiguration keyRepeat = comboWatcher.getMutatedMode().keyRepeat();
        if (!keyRepeat.enabled()) {
            reset();
            return;
        }
        Instant now = clock.now();
        // A held key repeats after the delay.
        // A play can hold a key longer than its recording did: it releases the key only after the
        // other macros end. Example: the play presses x. The macro that x starts runs for 1 s. The
        // play releases x after that macro.
        // During this wait, the delay stops: we move lastPressTime forward.
        // Thus x does not repeat.
        if (commandRunner.macroWaitingWhileHolding(key))
            lastPressTime = lastPressTime.plus(Duration.between(waitCheckTime, now));
        waitCheckTime = now;
        Duration interval = Objects.requireNonNullElse(keyRepeat.interval(), keyboardInterval);
        Instant repeatTime = lastPressTime.plus(repeating ? interval :
                Objects.requireNonNullElse(keyRepeat.delay(), keyboardDelay));
        if (now.isBefore(repeatTime) || commandRunner.commandRunning() ||
            commandRunner.macroRunningWithoutHolding(key) || hintManager.waitingForUiElements() ||
            hintManager.overlayStale() || hintManager.wheelNudging())
            return;
        lastPressTime = now.isBefore(repeatTime.plus(interval)) ? repeatTime : now;
        repeating = true;
        comboWatcher.setVirtualKeyPressed(BuiltInVirtualKey.IS_KEY_REPEATING, true);
        comboWatcher.refreshPendingPreconditionOnlyMutations();
        if (!comboWatcher.keyEvent(new KeyEvent.PressKeyEvent(lastPressTime, key)).handled())
            reset();
    }

    public void reset() {
        key = null;
        repeating = false;
        comboWatcher.setVirtualKeyPressed(BuiltInVirtualKey.IS_KEY_REPEATING, false);
    }

}
