package mousemaster;

import mousemaster.platform.KeyboardController;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

public class KeyRegurgitator {

    private static final Logger logger = LoggerFactory.getLogger(KeyRegurgitator.class);
    private final KeyboardController keyboard;
    private final KeyRedactor keyRedactor;

    public KeyRegurgitator(KeyboardController keyboard, KeyRedactor keyRedactor) {
        this.keyboard = keyboard;
        this.keyRedactor = keyRedactor;
    }

    public void regurgitate(List<KeyEvent> keyEvents) {
        if (keyEvents.isEmpty())
            return;
        logger.debug("Regurgitating " + keyEvents.stream().map(keyRedactor::event).toList());
        keyboard.sendMovesInOrder(keyEvents.stream()
                .<ResolvedMacroMove>map(keyEvent -> new ResolvedKeyMacroMove(keyEvent.key(),
                        keyEvent.isPress(), MacroMoveDestination.OS))
                .toList(), false);
    }

}
