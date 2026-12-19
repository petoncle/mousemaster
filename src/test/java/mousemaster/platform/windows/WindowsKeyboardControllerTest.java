package mousemaster.platform.windows;

import com.sun.jna.platform.win32.WinUser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WindowsKeyboardControllerTest {

    private static final long noExtraInfo = 0;

    /** The keyboard hook gets the VK_LCONTROL of AltGr during the SendInput of a VK_RMENU. */
    @Test
    void aKeyThatWindowsAddsToASendInputComesFromMousemaster() {
        assertEquals(List.of(true), injectedByMousemasterDuringASendInput(true));
    }

    /**
     * The keyboard hook handles a key of the keyboard as a key of the user, and sends a copy of
     * the key after the inputs of the SendInput.
     */
    @Test
    void aKeyOfTheKeyboardDuringASendInputDoesNotComeFromMousemaster() {
        assertEquals(List.of(false), injectedByMousemasterDuringASendInput(false));
    }

    @Test
    void aKeyThatAnotherAppSendsDoesNotComeFromMousemaster() {
        assertFalse(WindowsKeyboardController.injectedByMousemaster(true, noExtraInfo));
    }

    @Test
    void aKeyWithTheSignatureComesFromMousemaster() {
        assertTrue(WindowsKeyboardController.injectedByMousemaster(true,
                WindowsKeyboardController.MOUSEMASTER_INJECTED_EVENT_SIGNATURE));
    }

    private static List<Boolean> injectedByMousemasterDuringASendInput(boolean injected) {
        List<Boolean> injectedByMousemaster = new ArrayList<>();
        WindowsInput.sendInOrder(new WinUser.INPUT[1], inputs -> injectedByMousemaster.add(
                WindowsKeyboardController.injectedByMousemaster(injected, noExtraInfo)));
        return injectedByMousemaster;
    }

}
