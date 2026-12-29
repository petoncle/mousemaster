package mousemaster.platform.linux;

import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyRedactor;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.keyboard.KeyboardLayout.KeyboardLayoutKey;
import mousemaster.macro.ResolvedKeyMacroMove;
import mousemaster.macro.ResolvedMacroMove;
import mousemaster.macro.StringMacroMove;
import mousemaster.platform.KeyboardController;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

final class LinuxKeyboardController implements KeyboardController {

    private static final Logger logger = LoggerFactory.getLogger(LinuxKeyboardController.class);

    /** An app can read a composed letter before the keys that it did not handle yet. */
    private static final Duration composedLetterPauseDuration = Duration.ofMillis(20);
    private static final Map<String, Key> keyByControlCharacter =
            Map.of("\n", Key.enter, "\t", Key.tab);
    private static final List<Set<Key>> typingModifierKeySets =
            List.of(Set.of(), Set.of(Key.leftshift), Set.of(Key.rightalt),
                    Set.of(Key.leftshift, Key.rightalt));

    private record KeyPress(Key key, Set<Key> modifierKeys) {
    }

    private final LinuxVirtualInputDevice virtualDevice;
    private final LinuxDesktop desktop;
    KeyboardLayout activeKeyboardLayout;
    KeyRedactor keyRedactor;
    private Set<Key> heldTypingModifierKeys = Set.of();

    LinuxKeyboardController(LinuxVirtualInputDevice virtualDevice, LinuxDesktop desktop) {
        this.virtualDevice = virtualDevice;
        this.desktop = desktop;
    }

    @Override
    public void update(double delta) {
    }

    @Override
    public void reset() {
        virtualDevice.releaseKeys();
    }

    /** The desktop repeats a key that the virtual device holds. */
    @Override
    public void sendMovesInOrder(List<ResolvedMacroMove> moves, boolean startRepeat) {
        for (ResolvedMacroMove move : moves) {
            if (move instanceof StringMacroMove stringMove) {
                type(stringMove.string());
                continue;
            }
            ResolvedKeyMacroMove keyMove = (ResolvedKeyMacroMove) move;
            sendInOrder(keyMove.key(), keyMove.press());
        }
    }

    private void type(String string) {
        logger.trace("Typing " + string);
        List<Integer> pressedModifierKeyCodes =
                LinuxKeyCode.modifierKeyCodes.stream().filter(virtualDevice::keyPressed).toList();
        if (!pressedModifierKeyCodes.isEmpty())
            virtualDevice.tapUnusedKey();
        // The modifiers that the user holds would change the characters.
        for (int keyCode : pressedModifierKeyCodes)
            virtualDevice.sendKeyInOrder(keyCode, false);
        for (String character : string.codePoints().mapToObj(Character::toString).toList()) {
            List<KeyPress> keyPresses = keyPressesTyping(character);
            if (keyPresses.isEmpty())
                logger.warn("The keyboard layout has no key for " + character);
            else if (keyPresses.size() > 1)
                virtualDevice.pauseInOrder(composedLetterPauseDuration);
            for (KeyPress keyPress : keyPresses) {
                setHeldTypingModifierKeys(keyPress.modifierKeys);
                sendInOrder(keyPress.key, true);
                sendInOrder(keyPress.key, false);
            }
        }
        setHeldTypingModifierKeys(Set.of());
        for (int keyCode : pressedModifierKeyCodes)
            virtualDevice.sendKeyInOrder(keyCode, true);
        if (!pressedModifierKeyCodes.isEmpty())
            virtualDevice.tapUnusedKey();
    }

    private List<KeyPress> keyPressesTyping(String character) {
        Key controlKey = keyByControlCharacter.get(character);
        KeyPress keyPress = controlKey != null ? new KeyPress(controlKey, Set.of()) :
                keyPressTyping(character);
        if (keyPress != null)
            return List.of(keyPress);
        for (KeyPress deadKeyPress : layoutKeyPresses())
            for (Map.Entry<String, String> entry : deadKeyTable(deadKeyPress).entrySet()) {
                if (!entry.getValue().equals(character))
                    continue;
                KeyPress letterKeyPress = keyPressTyping(entry.getKey());
                if (letterKeyPress != null)
                    return List.of(deadKeyPress, letterKeyPress);
            }
        return List.of();
    }

    private List<KeyPress> layoutKeyPresses() {
        List<KeyPress> keyPresses = new ArrayList<>();
        for (Set<Key> modifierKeys : typingModifierKeySets) {
            keyPresses.add(new KeyPress(Key.space, modifierKeys));
            for (KeyboardLayoutKey layoutKey : activeKeyboardLayout.keys())
                keyPresses.add(new KeyPress(layoutKey.key(), modifierKeys));
        }
        return keyPresses;
    }

    private Map<String, String> deadKeyTable(KeyPress keyPress) {
        return Objects.requireNonNullElse(
                activeKeyboardLayout.deadKeyTable(keyPress.key, keyPress.modifierKeys,
                        virtualDevice.capslockOn()), Map.of());
    }

    private KeyPress keyPressTyping(String character) {
        for (KeyPress keyPress : layoutKeyPresses())
            if (deadKeyTable(keyPress).isEmpty() && character.equals(
                    activeKeyboardLayout.typedText(keyPress.key, keyPress.modifierKeys,
                            virtualDevice.capslockOn())))
                return keyPress;
        return null;
    }

    private void setHeldTypingModifierKeys(Set<Key> modifierKeys) {
        for (Key heldKey : heldTypingModifierKeys)
            if (!modifierKeys.contains(heldKey))
                sendInOrder(heldKey, false);
        for (Key modifierKey : modifierKeys)
            if (!heldTypingModifierKeys.contains(modifierKey))
                sendInOrder(modifierKey, true);
        heldTypingModifierKeys = modifierKeys;
    }

    void sendInOrder(Key key, boolean press) {
        int keyCode = LinuxKeyCode.keyCodeFromKey(key, activeKeyboardLayout);
        if (keyCode == -1) {
            logger.debug("Unable to map key " + keyRedactor.key(key) + " to a key code using " +
                         activeKeyboardLayout);
            return;
        }
        virtualDevice.sendKeyInOrder(keyCode, press);
    }

    @Override
    public boolean keyEventsForOsPending() {
        return virtualDevice.anyKeyPending();
    }

    @Override
    public void keyPressedNotEaten(Key key) {
    }

    @Override
    public void keyReleasedNotEaten(Key key) {
    }

    @Override
    public void recordEarlyReleaseForQueuedPress(Key key) {
    }

    @Override
    public void clearEarlyReleaseForQueuedPress(Key key) {
    }

    @Override
    public Duration keyRepeatDelay() {
        return desktop.keyRepeat().delay();
    }

    @Override
    public Duration keyRepeatInterval() {
        return desktop.keyRepeat().interval();
    }

}
