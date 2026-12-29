package mousemaster.keyboard;

import java.util.Set;
import java.util.logging.Logger;

public class KeyResolver {

    private static final Logger logger = Logger.getLogger(KeyResolver.class.getName());

    private final KeyboardLayout activeKeyboardLayout;
    private final KeyboardLayout configurationKeyboardLayout;
    private final Set<String> declaredVirtualKeyNames;
    private final Set<String> animationKeyNames;
    private final Set<String> historyAndRegisterKeyNames;

    public KeyResolver(KeyboardLayout activeKeyboardLayout,
                       KeyboardLayout configurationKeyboardLayout,
                       Set<String> declaredVirtualKeyNames, Set<String> animationKeyNames,
                       Set<String> historyAndRegisterKeyNames) {
        this.activeKeyboardLayout = activeKeyboardLayout;
        this.configurationKeyboardLayout = configurationKeyboardLayout;
        this.declaredVirtualKeyNames = declaredVirtualKeyNames;
        this.animationKeyNames = animationKeyNames;
        this.historyAndRegisterKeyNames = historyAndRegisterKeyNames;
    }

    public boolean isVirtual(String keyName) {
        return BuiltInVirtualKey.isBuiltIn(keyName) ||
               declaredVirtualKeyNames.contains(keyName);
    }

    public boolean isAnimation(String keyName) {
        return animationKeyNames.contains(keyName);
    }

    public boolean isBuiltIn(String keyName) {
        return BuiltInVirtualKey.isBuiltIn(keyName) || historyAndRegisterKeyNames.contains(keyName);
    }

    /**
     * If configuration-keyboard-layout is defined and set to uk-azerty,
     * and the key name is 2,
     * and the active layout is fr-azerty,
     * then the resolved key will be é.
     */
    public Key resolve(String keyName) {
        if (isVirtual(keyName))
            return new Key(keyName, null, null);
        Key keyInConfigurationLayout = Key.ofName(keyName);
        if (configurationKeyboardLayout.equals(activeKeyboardLayout) ||
            !configurationKeyboardLayout.containsKey(keyInConfigurationLayout))
            return keyInConfigurationLayout;
        int scanCode = configurationKeyboardLayout.scanCode(keyInConfigurationLayout);
        Key keyInActiveLayout = activeKeyboardLayout.keyFromScanCode(scanCode);
        if (keyInActiveLayout == null) {
            logger.warning(
                    "Unable to convert configuration key " + keyInConfigurationLayout +
                    " to the active keyboard layout " + activeKeyboardLayout);
            return keyInConfigurationLayout;
        }
        return keyInActiveLayout;
    }

    public ModifiedKeyPress modifiedKeyPressFromTypedKey(Key typedKey) {
        return activeKeyboardLayout.modifiedKeyPressFromTypedKey(typedKey);
    }

}
