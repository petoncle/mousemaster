package mousemaster.keyboard;

import mousemaster.macro.MacroMoveDestination;
import mousemaster.macro.ResolvedKeyMacroMove;
import mousemaster.macro.ResolvedMacroMove;
import mousemaster.platform.KeyboardController;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

public class KeyRegurgitator {

    private static final Logger logger = LoggerFactory.getLogger(KeyRegurgitator.class);
    private final KeyboardController keyboard;
    private final KeyRedactor keyRedactor;
    private final boolean enabled;

    public KeyRegurgitator(KeyboardController keyboard, KeyRedactor keyRedactor,
                           boolean enabled) {
        this.keyboard = keyboard;
        this.keyRedactor = keyRedactor;
        this.enabled = enabled;
    }

    public void regurgitate(List<KeyEvent> keyEvents) {
        if (!enabled || keyEvents.isEmpty())
            return;
        logger.debug("Regurgitating " + keyEvents.stream().map(keyRedactor::event).toList());
        keyboard.sendMovesInOrder(keyEvents.stream()
                .<ResolvedMacroMove>map(keyEvent -> new ResolvedKeyMacroMove(keyEvent.key(),
                        keyEvent.isPress(), MacroMoveDestination.OS))
                .toList(), false);
    }

}
