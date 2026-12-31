package mousemaster;

import mousemaster.combo.Combo;
import mousemaster.combo.ComboWatcher;
import mousemaster.command.Command;
import mousemaster.command.CommandRunner;
import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyEvent;
import mousemaster.keyboard.KeyEventClock;
import mousemaster.keyboard.KeyRedaction;
import mousemaster.keyboard.KeyRedactor;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeMap;
import mousemaster.platform.App;
import mousemaster.platform.KeyboardController;
import mousemaster.platform.MouseController;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KeyAliasCharacterTest {

    private static final List<Command> PRESS = List.of(new Command.PressMiddle());

    private static final KeyboardLayout US_QWERTY =
            KeyboardLayout.keyboardLayoutByShortName.get("us-qwerty");
    private static final KeyboardLayout FR_AZERTY =
            KeyboardLayout.keyboardLayoutByShortName.get("fr-azerty");
    private static final KeyboardLayout DE_QWERTZ =
            KeyboardLayout.keyboardLayoutByShortName.get("de-qwertz");
    private static final KeyboardLayout UK_QWERTY =
            KeyboardLayout.keyboardLayoutByShortName.get("uk-qwerty");

    private final List<Command> ranCommands = new ArrayList<>();
    private Instant now = Instant.parse("2020-01-01T00:00:00Z");
    private ComboWatcher comboWatcher;

    private void load(KeyboardLayout activeKeyboardLayout, String... lines) {
        Configuration configuration =
                ConfigurationParser.parse(List.of(lines), activeKeyboardLayout);
        ModeMap modeMap = configuration.modeMap();
        Set<Key> unpressedPreconditionKeys = new HashSet<>();
        Set<Key> pressedPreconditionKeys = new HashSet<>();
        for (Mode mode : modeMap.modes())
            for (Combo combo : mode.comboMap().commandsByCombo().keySet()) {
                unpressedPreconditionKeys.addAll(combo.precondition()
                                                      .keyPrecondition()
                                                      .unpressedKeySet());
                pressedPreconditionKeys.addAll(combo.precondition()
                                                    .keyPrecondition()
                                                    .pressedKeyPrecondition()
                                                    .allKeys());
            }
        CommandRunner commandRunner = new CommandRunner(null, null, null) {
            @Override
            public boolean mouseJumping() {
                return false;
            }

            @Override
            public void run(Command command, KeyEvent comboCompletingKeyEvent, int multiplier) {
                ranCommands.add(command);
            }
        };
        KeyboardController keyboard = (KeyboardController) Proxy.newProxyInstance(
                KeyboardController.class.getClassLoader(),
                new Class<?>[] {KeyboardController.class}, (proxy, method, args) ->
                        method.getReturnType() == boolean.class ? false : null);
        MouseController mouseController = (MouseController) Proxy.newProxyInstance(
                MouseController.class.getClassLoader(), new Class<?>[] {MouseController.class},
                (proxy, method, args) -> method.getReturnType() == boolean.class ? false : null);
        comboWatcher = new ComboWatcher(commandRunner, null, () -> new App("test.exe"), keyboard,
                mouseController, null,
                new KeyEventClock(() -> now), unpressedPreconditionKeys, pressedPreconditionKeys,
                new KeyRedactor(KeyRedaction.NONE),
                modeMap, configuration.initiallySetVariables(), configuration.virtualKeys(),
                configuration.initiallyPressedVirtualKeys(),
                configuration.activeKeyboardLayout());
        comboWatcher.setModeListeners(List.of());
        comboWatcher.modeChanged(modeMap.get(Mode.IDLE_MODE_NAME));
    }

    private void press(String keyName) {
        comboWatcher.keyEvent(new KeyEvent.PressKeyEvent(now, Key.ofName(keyName)));
    }

    private void release(String keyName) {
        comboWatcher.keyEvent(new KeyEvent.ReleaseKeyEvent(now, Key.ofName(keyName)));
    }

    private void tick(long millis) {
        for (long elapsedMillis = 0; elapsedMillis < millis; elapsedMillis += 10) {
            now = now.plusMillis(10);
            comboWatcher.update(0.01);
        }
    }

    @Test
    void shiftTypesTheCharacter() {
        load(US_QWERTY, "key-alias.help.us-qwerty=questionmark", "idle-mode.press.middle=+help");
        press("rightshift");
        press("/");
        assertEquals(PRESS, ranCommands);
    }

    /** Enter types no character, and Ctrl+V runs only its own line. */
    @Test
    void characterkeyIsAPressThatTypesACharacter() {
        load(US_QWERTY, "idle-mode.press.middle=+characterkey",
                "idle-mode.press.left=_{leftctrl} +v");
        for (String keyName : List.of("a", "9", "numpad9", "space", "enter")) {
            press(keyName);
            release(keyName);
        }
        press("leftshift");
        press("9");
        release("9");
        release("leftshift");
        press("leftctrl");
        press("v");
        assertEquals(List.of(new Command.PressMiddle(), new Command.PressMiddle(),
                new Command.PressMiddle(), new Command.PressMiddle(),
                new Command.PressMiddle(), new Command.PressLeft()), ranCommands);
    }

    @Test
    void capslockDoesNotChangeTheKeysOfACombo() {
        load(US_QWERTY, "idle-mode.press.middle=+A");
        comboWatcher.setCapslockOn(true);
        press("leftshift");
        press("a");
        assertEquals(PRESS, ranCommands);
    }

    @Test
    void theKeyAloneDoesNotTypeTheCharacter() {
        load(US_QWERTY, "key-alias.help.us-qwerty=questionmark", "idle-mode.press.middle=+help");
        press("/");
        assertEquals(List.of(), ranCommands);
    }

    @Test
    void theCharacterFollowsAKey() {
        load(US_QWERTY, "idle-mode.press.middle=+a +questionmark");
        press("a");
        press("leftshift");
        press("/");
        assertEquals(PRESS, ranCommands);
    }

    @Test
    void aKeyFollowsTheCharacter() {
        load(US_QWERTY, "idle-mode.press.middle=+questionmark +a");
        press("leftshift");
        press("/");
        release("leftshift");
        press("a");
        assertEquals(PRESS, ranCommands);
    }

    @Test
    void shiftPressedBeforeTheKeyTypesTheCharacter() {
        load(US_QWERTY, "idle-mode.press.middle=+a +questionmark");
        press("leftshift");
        press("a");
        press("/");
        assertEquals(PRESS, ranCommands);
    }

    @Test
    void shiftDoesNotShortenTheGapBeforeTheCharacter() {
        load(US_QWERTY, "idle-mode.press.middle=+a-50-300 +questionmark");
        press("a");
        now = now.plusMillis(40);
        press("leftshift");
        now = now.plusMillis(20);
        press("/");
        assertEquals(PRESS, ranCommands);
    }

    @Test
    void anotherPressedKeyDoesNotTypeTheCharacter() {
        load(US_QWERTY, "key-alias.help.us-qwerty=questionmark", "idle-mode.press.middle=+help",
                "idle-mode.press.left=_{leftctrl} +x");
        press("leftctrl");
        press("leftshift");
        press("/");
        assertEquals(List.of(), ranCommands);
    }

    @Test
    void theCharacterIsTypedWhereTheActiveLayoutTypesIt() {
        load(FR_AZERTY, "key-alias.help.us-qwerty=questionmark", "idle-mode.press.middle=+help");
        press("leftshift");
        press(",");
        assertEquals(PRESS, ranCommands);
    }

    /** us-qwerty has a backslash key next to enter and one next to left shift, as uk-qwerty. */
    @Test
    void aBackslashOfUsQwertyIsTheBackslashKeyOfUkQwerty() {
        load(UK_QWERTY, "key-alias.sticky.us-qwerty=backslash", "idle-mode.press.middle=+sticky");
        press("backslash");
        assertEquals(PRESS, ranCommands);
    }

    @Test
    void aBackslashOfAUsQwertyConfigurationIsTheBackslashKeyOfUkQwerty() {
        load(UK_QWERTY, "configuration-keyboard-layout=us-qwerty",
                "idle-mode.press.middle=+backslash");
        press("backslash");
        assertEquals(PRESS, ranCommands);
    }

    @Test
    void enterIsTheSameKeyInEachLayout() {
        KeyboardLayout characterKeyLayout =
                new KeyboardLayout("us", "us", null, null, null, false, US_QWERTY.keys().stream()
                        .filter(layoutKey -> layoutKey.key().character() != null).toList());
        load(characterKeyLayout, "key-alias.go.us-qwerty=enter q", "idle-mode.press.middle=+go");
        press("enter");
        release("enter");
        press("q");
        assertEquals(List.of(new Command.PressMiddle(), new Command.PressMiddle()), ranCommands);
    }

    @Test
    void altgrTypesTheCharacter() {
        load(DE_QWERTZ, "key-alias.at.us-qwerty=@", "idle-mode.press.middle=+at");
        press("rightalt");
        press(Os.macos ? "l" : "q");
        assertEquals(PRESS, ranCommands);
    }

    @Test
    void anAliasMixesCharactersAndKeys() {
        load(US_QWERTY, "key-alias.help.us-qwerty=questionmark f1",
                "idle-mode.press.middle=+help");
        press("f1");
        release("f1");
        press("leftshift");
        press("/");
        assertEquals(List.of(PRESS.getFirst(), PRESS.getFirst()), ranCommands);
    }

    @Test
    void aKeyNameTypesTheCharacter() {
        load(US_QWERTY, "idle-mode.press.middle=+A");
        press("a");
        press("leftshift");
        press("a");
        assertEquals(PRESS, ranCommands);
    }

    @Test
    void aStaticKeyNameTypesTheCharacter() {
        load(US_QWERTY, "idle-mode.press.middle=+plus");
        press("leftshift");
        press("=");
        assertEquals(PRESS, ranCommands);
    }

    @Test
    void anExpandedAliasTypesTheCharacter() {
        load(US_QWERTY, "key-alias.help.us-qwerty=questionmark", "idle-mode.press.middle=*help");
        press("leftshift");
        press("/");
        release("/");
        assertEquals(PRESS, ranCommands);
    }

    @Test
    void aPreconditionHoldsTheCharacter() {
        load(US_QWERTY, "key-alias.help.us-qwerty=questionmark",
                "idle-mode.press.middle=_{help} +b");
        press("leftshift");
        press("/");
        press("b");
        assertEquals(PRESS, ranCommands);
    }

    @Test
    void aPreconditionDoesNotHoldTheKeyAlone() {
        load(US_QWERTY, "key-alias.help.us-qwerty=questionmark",
                "idle-mode.press.middle=_{help} +b");
        press("/");
        press("b");
        assertEquals(List.of(), ranCommands);
    }

    @Test
    void aPreconditionHoldsTheKeyOrTheCharacter() {
        load(US_QWERTY, "idle-mode.press.middle=_{questionmark*a} +b");
        press("a");
        press("b");
        assertEquals(PRESS, ranCommands);
    }

    @Test
    void anUnpressedPreconditionExcludesTheCharacter() {
        load(US_QWERTY, "idle-mode.press.middle=^{questionmark} +b");
        press("leftshift");
        press("/");
        press("b");
        assertEquals(List.of(), ranCommands);
    }

    /** On fr-azerty, Shift and ; type the period. On us-qwerty, Shift and . type >. */
    @Test
    void anUnpressedPreconditionDoesNotExcludeTheShiftThatTypesTheKey() {
        load(FR_AZERTY, "idle-mode.press.middle=^{leftshift rightshift leftctrl} +.");
        press("leftshift");
        press(";");
        assertEquals(PRESS, ranCommands);
        ranCommands.clear();
        load(US_QWERTY, "idle-mode.press.middle=^{leftshift rightshift leftctrl} +.");
        press("leftshift");
        press(".");
        assertEquals(List.of(), ranCommands);
    }

    /**
     * On fr-azerty, AltGr types € with e on Windows and with $ on macOS. AltGr and a type no key
     * of the alias.
     */
    @Test
    void aPressedPreconditionDoesNotHoldTheAltgrThatTypesTheKey() {
        load(FR_AZERTY, "key-alias.selectionkey=a €",
                "idle-mode.press.left=_{rightalt} +selectionkey",
                "idle-mode.press.middle=^{rightalt} +selectionkey");
        String euroKeyName = Os.macos ? "$" : "e";
        press("rightalt");
        press(euroKeyName);
        release(euroKeyName);
        assertEquals(PRESS, ranCommands);
        ranCommands.clear();
        press("a");
        assertEquals(List.of(new Command.PressLeft()), ranCommands);
    }

    /** On fr-azerty, AltGr types € with e on Windows and with $ on macOS. */
    @Test
    void theReleaseOfACharacterDoesNotHoldTheAltgrThatTypedIt() {
        load(FR_AZERTY, "idle-mode.press.left=_{rightalt} +€ -€",
                "idle-mode.press.middle=^{rightalt} +€ -€");
        String euroKeyName = Os.macos ? "$" : "e";
        press("rightalt");
        press(euroKeyName);
        release(euroKeyName);
        assertEquals(PRESS, ranCommands);
    }

    /** On fr-azerty, AltGr types € with e on Windows and with $ on macOS. */
    @Test
    void aWaitBeforeACharacterDoesNotHoldTheAltgrThatTypesIt() {
        load(FR_AZERTY, "idle-mode.press.left=_{rightalt} wait-100 +€",
                "idle-mode.press.middle=^{rightalt} wait-100 +€");
        String euroKeyName = Os.macos ? "$" : "e";
        press("rightalt");
        tick(200);
        ranCommands.clear();
        press(euroKeyName);
        assertEquals(PRESS, ranCommands);
    }

    @Test
    void anUnpressedPreconditionDoesNotExcludeTheReleasedCharacter() {
        load(US_QWERTY, "idle-mode.press.middle=^{questionmark} +b");
        press("leftshift");
        press("/");
        release("/");
        press("b");
        assertEquals(PRESS, ranCommands);
    }

    @Test
    void anUnpressedPreconditionHoldsBackAWait() {
        load(US_QWERTY, "idle-mode.noop.eatquestionmark=+questionmark",
                "idle-mode.to.normal-mode=^{questionmark} wait-500",
                "normal-mode.to.idle-mode=+esc");
        Command switchToNormalMode = new Command.SwitchMode("normal-mode");
        press("leftshift");
        press("/");
        tick(1000);
        assertFalse(ranCommands.contains(switchToNormalMode));
        release("/");
        tick(1000);
        assertTrue(ranCommands.contains(switchToNormalMode));
    }
    @Test
    void aPreconditionMutationFollowsTheCharacter() {
        load(US_QWERTY,
                "idle-mode.indicator.render-as-cursor=false | _{questionmark} -> true");
        press("leftshift");
        press("/");
        assertTrue(comboWatcher.getMutatedMode().indicator().renderAsCursor());
        release("/");
        assertFalse(comboWatcher.getMutatedMode().indicator().renderAsCursor());
    }

    @Test
    void aPreconditionMutationDoesNotFollowTheKeyAlone() {
        load(US_QWERTY,
                "idle-mode.indicator.render-as-cursor=false | _{questionmark} -> true");
        press("/");
        assertFalse(comboWatcher.getMutatedMode().indicator().renderAsCursor());
    }
}
