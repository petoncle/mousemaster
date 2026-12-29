package mousemaster;

import mousemaster.combo.ComboWatcher;
import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.keyboard.BuiltInVirtualKey;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyEvent;
import mousemaster.keyboard.KeyEventClock;
import mousemaster.keyboard.KeyRedaction;
import mousemaster.keyboard.KeyRedactor;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeListener;
import mousemaster.mode.ModeMap;
import mousemaster.platform.ActiveAppFinder;
import mousemaster.platform.App;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A virtual key event is visible only to combos whose sequence names that key. Events are fed
 * straight into keyEvent, the way MacroPlayer feeds them.
 */
class VirtualKeyVisibilityTest {

    private Instant now = Instant.parse("2020-01-01T00:00:00Z");
    private ComboWatcher comboWatcher;
    private ModeMap modeMap;

    private void load(String... lines) {
        List<String> allLines = new ArrayList<>(List.of(lines));
        allLines.add("idle-mode.stop.commands=none");
        Configuration configuration = ConfigurationParser.parse(allLines,
                KeyboardLayout.keyboardLayoutFromName("00000409"));
        modeMap = configuration.modeMap();
        ActiveAppFinder noApp = () -> new App("test.exe");
        comboWatcher = new ComboWatcher(null, null, noApp, null, null, null,
                new KeyEventClock(() -> now),
                Set.of(), Set.of(),
                new KeyRedactor(KeyRedaction.NONE), modeMap, configuration.initiallySetVariables(),
                configuration.virtualKeys(), configuration.initiallyPressedVirtualKeys(),
                configuration.activeKeyboardLayout());
        comboWatcher.setModeListeners(List.of(new ModeListener() {
            @Override
            public void modeChanged(Mode newMode) {
            }

            @Override
            public void modeTimedOut() {
            }
        }));
        comboWatcher.modeChanged(modeMap.get(Mode.IDLE_MODE_NAME));
    }

    private void press(Key key) {
        comboWatcher.keyEvent(new KeyEvent.PressKeyEvent(now, key));
    }

    private void press(String keyName) {
        press(Key.ofName(keyName));
    }

    private void pressVirtual(String keyName) {
        press(new Key(keyName, null, null));
    }

    private void advance(long millis) {
        now = now.plus(Duration.ofMillis(millis));
    }

    private void elapse(long millis) {
        advance(millis);
        comboWatcher.update(millis / 1000d);
    }

    private boolean fired() {
        return comboWatcher.getMutatedMode().indicator().renderAsCursor();
    }

    @Test
    void realKeyBetweenTwoMovesBreaksTheCombo() {
        load("idle-mode.indicator.render-as-cursor=false | +a +b -> true");
        press("a");
        press("z");
        press("b");
        assertFalse(fired());
    }

    @Test
    void virtualKeyBetweenTwoMovesDoesNotBreakTheCombo() {
        load("virtual-keys=flag",
                "idle-mode.indicator.render-as-cursor=false | +a +b -> true");
        press("a");
        pressVirtual("flag");
        press("b");
        assertTrue(fired());
    }

    @Test
    void comboNamingTheVirtualKeySeesIt() {
        load("virtual-keys=flag",
                "idle-mode.indicator.render-as-cursor=false | +flag -> true");
        pressVirtual("flag");
        assertTrue(fired());
    }

    @Test
    void comboNamingTheBuiltInVirtualKeySeesIt() {
        load("idle-mode.indicator.render-as-cursor=false | +ismousepressed -> true");
        comboWatcher.setVirtualKeyPressed(BuiltInVirtualKey.IS_MOUSE_PRESSED, true);
        assertTrue(fired());
    }

    @Test
    void builtInVirtualKeyBetweenTwoMovesDoesNotBreakTheCombo() {
        // +ismousepressed +q names the key, so its event reaches the preparation.
        load("idle-mode.indicator.render-as-cursor=false | +a +b -> true | +ismousepressed +q -> true");
        press("a");
        comboWatcher.setVirtualKeyPressed(BuiltInVirtualKey.IS_MOUSE_PRESSED, true);
        press("b");
        assertTrue(fired());
    }

    @Test
    void builtInVirtualKeyDoesNotEvictAComboEventFromThePreparation() {
        load("idle-mode.indicator.render-as-cursor=false | +a -a -> true",
                "idle-mode.indicator.fill-color=#FF0000 | +isleftmousepressed -> #00FF00");
        press("a");
        advance(50);
        comboWatcher.setVirtualKeyPressed(BuiltInVirtualKey.IS_LEFT_MOUSE_PRESSED, true);
        advance(50);
        comboWatcher.keyEvent(new KeyEvent.ReleaseKeyEvent(now, Key.ofName("a")));
        assertTrue(fired());
    }

    @Test
    void virtualKeyDoesNotMatchACompletedComboAgain() {
        // The completed +a stays buffered, so a later event must not re-run its commands. In
        // other-mode, +a gives another value, so the switch drops the one +a set.
        load("virtual-keys=flag",
                "idle-mode.to.other-mode=+f1",
                "idle-mode.indicator.render-as-cursor=false | +a -> true",
                "other-mode.indicator.render-as-cursor=true | +a -> false");
        press("a");
        assertTrue(fired());
        comboWatcher.modeChanged(modeMap.get("other-mode"));
        assertTrue(fired());
        pressVirtual("flag");
        assertTrue(fired(), "the buffered +a must not be matched again");
    }

    @Test
    void virtualKeyNamedElsewhereDoesNotMatchACompletedComboAgain() {
        // +flag +q names flag, so it reaches the preparation, and pressing flag alone does not
        // complete that branch.
        load("virtual-keys=flag",
                "idle-mode.to.other-mode=+f1",
                "idle-mode.indicator.render-as-cursor=false | +a -> true | +flag +q -> true",
                "other-mode.indicator.render-as-cursor=true | +a -> false | +flag +q -> false");
        press("a");
        assertTrue(fired());
        comboWatcher.modeChanged(modeMap.get("other-mode"));
        assertTrue(fired());
        pressVirtual("flag");
        assertTrue(fired(), "the buffered +a must not be matched again");
    }

    @Test
    void virtualKeyNamedElsewhereDoesNotMatchANegatedPress() {
        load("virtual-keys=flag",
                "idle-mode.indicator.render-as-cursor=false | +!a -> true | +flag +q -> false");
        pressVirtual("flag");
        assertFalse(fired());
        press("b");
        assertTrue(fired());
    }

    @Test
    void aVirtualKeyDeclaredWithPlusStartsPressed() {
        load("virtual-keys=+flag other",
                "idle-mode.indicator.render-as-cursor=false | _{flag} -> true");
        assertTrue(fired());
    }

    @Test
    void aVirtualKeyDeclaredWithMinusOrNothingStartsReleased() {
        load("virtual-keys=-flag",
                "idle-mode.indicator.render-as-cursor=false | _{flag} -> true");
        assertFalse(fired());
    }

    @Test
    void aPressedVirtualKeyDoesNotFalsifyNone() {
        load("virtual-keys=flag",
                "idle-mode.indicator.render-as-cursor=false | _{none} +a -> true");
        pressVirtual("flag");
        press("a");
        assertTrue(fired(), "_{none} asks what the user is holding, not which flags are set");
    }

    @Test
    void virtualKeyDoesNotDistortTheGapBetweenRealKeys() {
        // The gap that must satisfy +a's 50-300ms is a -> b (200ms), not flag -> b (10ms).
        load("virtual-keys=flag",
                "idle-mode.indicator.render-as-cursor=false | +a-50-300 +b -> true");
        press("a");
        advance(190);
        pressVirtual("flag");
        advance(10);
        press("b");
        assertTrue(fired());
    }

    @Test
    void virtualKeyDoesNotCancelAHoldItIsInvisibleTo() {
        // flag is a sequence key of the mode (+flag +q), but the waiting combo does not name it.
        load("virtual-keys=flag",
                "idle-mode.indicator.render-as-cursor=false | +a-250 -> true | +flag +q -> true");
        press("a");
        pressVirtual("flag");
        elapse(300);
        assertTrue(fired());
    }
}
