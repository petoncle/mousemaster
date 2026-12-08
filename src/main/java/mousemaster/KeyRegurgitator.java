package mousemaster;

import mousemaster.platform.KeyboardController;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class KeyRegurgitator {

    private static final Logger logger = LoggerFactory.getLogger(KeyRegurgitator.class);
    private final KeyboardController keyboard;
    private final KeyRedactor keyRedactor;

    public KeyRegurgitator(KeyboardController keyboard, KeyRedactor keyRedactor) {
        this.keyboard = keyboard;
        this.keyRedactor = keyRedactor;
    }

    public void regurgitate(KeyboardManager.Regurgitate regurgitate) {
        Key key = regurgitate.key();
        logger.debug("Regurgitating" + (regurgitate.press() ? " +" + keyRedactor.key(key) : "") +
                     (regurgitate.release() ? " -" + keyRedactor.key(key) : ""));
        keyboard.sendMovesInOrder(regurgitate.moves(), false);
    }

}
