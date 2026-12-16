package mousemaster.platform.macos;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import mousemaster.Key;
import mousemaster.KeyboardLayout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * The layout is identified by what its keys type: nothing maps an input source id like
 * com.apple.keylayout.German onto the Windows identifiers the shipped layouts are keyed by.
 */
public final class MacosKeyboardLayoutFinder {

    private static final Logger logger =
            LoggerFactory.getLogger(MacosKeyboardLayoutFinder.class);

    private static final Carbon carbon = Carbon.INSTANCE;

    private MacosKeyboardLayoutFinder() {
    }

    private static final Duration recheckInterval = Duration.ofMillis(500);

    // Created once: this runs twice a second, and a CFString is owned by whoever created it.
    private static final Pointer inputSourceIdKey =
            cfString("AppleCurrentKeyboardLayoutInputSourceID");
    private static final Pointer hiToolboxKey = cfString("com.apple.HIToolbox");
    private static String consoleUser;
    private static Pointer consoleUserKey;

    private static KeyboardLayout active;
    private static String activeSourceId;
    private static Pointer activeLayoutData;
    private static long lastCheckNanos;

    /** Mousemaster asks once per loop iteration, and matching scores every shipped layout. */
    public static KeyboardLayout active() {
        long now = System.nanoTime();
        if (active != null && now - lastCheckNanos < recheckInterval.toNanos())
            return active;
        lastCheckNanos = now;
        String sourceId = selectedInputSourceId();
        if (active != null && Objects.equals(sourceId, activeSourceId))
            return active;
        activeSourceId = sourceId;
        if (activeLayoutData != null)
            CoreFoundation.INSTANCE.CFRelease(activeLayoutData);
        activeLayoutData = layoutData(sourceId);
        active = match(sourceId);
        return active;
    }

    private static KeyboardLayout match(String sourceId) {
        Map<Integer, String> typedByScanCode = typedCharactersByScanCode();
        if (typedByScanCode.isEmpty()) {
            logger.debug("Falling back to us-qwerty, no layout data for " + sourceId);
            return KeyboardLayout.keyboardLayoutByShortName.get("us-qwerty");
        }
        // us-qwerty and zh-qwerty-pinyin are the same keyboard, so the source id breaks the tie.
        KeyboardLayout best = null;
        int bestScore = -1;
        boolean bestNamed = false;
        for (KeyboardLayout layout : KeyboardLayout.keyboardLayoutByShortName.values()) {
            int score = score(layout, typedByScanCode);
            boolean named = namedBy(layout, sourceId);
            if (score > bestScore || (score == bestScore &&
                                      (named && !bestNamed ||
                                       named == bestNamed && best != null &&
                                       layout.shortName().compareTo(best.shortName()) < 0))) {
                bestScore = score;
                bestNamed = named;
                best = layout;
            }
        }
        logger.debug("Matched " + sourceId + " to the keyboard layout " + best.shortName() +
                     " on " + bestScore + " of " + typedByScanCode.size() + " keys");
        return best;
    }

    /** com.apple.keylayout.German against the German layout. */
    private static boolean namedBy(KeyboardLayout layout, String sourceId) {
        if (sourceId == null)
            return false;
        String name = sourceId.substring(sourceId.lastIndexOf('.') + 1).toLowerCase();
        return layout.displayName() != null &&
               layout.displayName().toLowerCase().startsWith(name) ||
               layout.shortName().startsWith(name + "-");
    }

    private static String consoleUser() {
        try {
            return Files.getOwner(Path.of("/dev/console")).getName();
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Asking for the current input source would answer for root, not for the user. */
    private static String selectedInputSourceId() {
        CoreFoundation coreFoundation = CoreFoundation.INSTANCE;
        String user = consoleUser();
        if (!user.equals(consoleUser)) {
            consoleUser = user;
            if (consoleUserKey != null)
                coreFoundation.CFRelease(consoleUserKey);
            consoleUserKey = cfString(user);
        }
        Pointer value = coreFoundation.CFPreferencesCopyValue(inputSourceIdKey,
                hiToolboxKey, consoleUserKey, CoreFoundation.anyHost);
        if (value == null)
            return null;
        try {
            return javaString(value);
        }
        finally {
            coreFoundation.CFRelease(value);
        }
    }

    private static Pointer cfString(String string) {
        return CoreFoundation.INSTANCE.CFStringCreateWithCString(null, string,
                CoreFoundation.utf8Encoding);
    }

    private static String javaString(Pointer cfString) {
        byte[] buffer = new byte[512];
        CoreFoundation.INSTANCE.CFStringGetCString(cfString, buffer, buffer.length,
                CoreFoundation.utf8Encoding);
        return Native.toString(buffer);
    }

    private static int score(KeyboardLayout layout, Map<Integer, String> typedByScanCode) {
        int score = 0;
        for (Map.Entry<Integer, String> entry : typedByScanCode.entrySet()) {
            Key key = layout.keyFromScanCode(entry.getKey());
            if (key != null && entry.getValue().equals(key.character()))
                score++;
        }
        return score;
    }

    /** What the active layout types on each character key, unmodified. */
    private static Map<Integer, String> typedCharactersByScanCode() {
        Map<Integer, String> typedByScanCode = new LinkedHashMap<>();
        for (Map.Entry<Integer, MacosHidUsage> entry :
                MacosHidUsage.byVirtualKeyCode.entrySet()) {
            if (entry.getValue().key != null)
                continue;
            String typed = typedCharacters(entry.getKey(), 0);
            if (typed == null || typed.isEmpty())
                continue;
            typedByScanCode.put(entry.getValue().scanCode, typed);
        }
        return typedByScanCode;
    }

    public static String typedCharacters(int virtualKeyCode, int modifierKeyState) {
        if (activeLayoutData == null)
            return null;
        int[] deadKeyState = new int[1];
        long[] length = new long[1];
        char[] characters = new char[8];
        int status = carbon.UCKeyTranslate(
                CoreFoundation.INSTANCE.CFDataGetBytePtr(activeLayoutData),
                (short) virtualKeyCode, (short) Carbon.keyActionDown, modifierKeyState,
                carbon.LMGetKbdType(), Carbon.translateNoDeadKeys, deadKeyState,
                characters.length, length, characters);
        return status == 0 ? new String(characters, 0, (int) length[0]) : null;
    }

    /** An input method carries no layout data. */
    private static Pointer layoutData(String sourceId) {
        CoreFoundation coreFoundation = CoreFoundation.INSTANCE;
        // Mousemaster runs as root, so includeAllInstalled=true is required to find
        // non-US layouts enabled for the console user.
        Pointer sources = carbon.TISCreateInputSourceList(null, true);
        try {
            for (long i = 0, count = coreFoundation.CFArrayGetCount(sources); i < count; i++) {
                Pointer source = coreFoundation.CFArrayGetValueAtIndex(sources, i);
                Pointer id = carbon.TISGetInputSourceProperty(source, Carbon.inputSourceId);
                if (id == null || !javaString(id).equals(sourceId))
                    continue;
                Pointer layoutData =
                        carbon.TISGetInputSourceProperty(source, Carbon.unicodeKeyLayoutData);
                return layoutData == null ? null : coreFoundation.CFRetain(layoutData);
            }
            return null;
        }
        finally {
            coreFoundation.CFRelease(sources);
        }
    }

}
