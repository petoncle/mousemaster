package mousemaster.keyboard;

import mousemaster.Os;
import mousemaster.screen.ScreenFilter;

import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Virtual keys that mousemaster presses and releases itself. They can be read in a combo
 * precondition (e.g. {@code _{isidling}}) but cannot be pressed from the configuration.
 */
public final class BuiltInVirtualKey {

    /** Pressed while the mouse is neither moving, wheeling, nor pressing a button. */
    public static final Key IS_IDLING = new Key("isidling", null, null);

    public static final Key IS_MOVING = new Key("ismoving", null, null);
    public static final Key IS_TARGET_MOVING = new Key("istargetmoving", null, null);
    public static final Key IS_WHEELING = new Key("iswheeling", null, null);
    public static final Key IS_MOUSE_PRESSED = new Key("ismousepressed", null, null);
    public static final Key IS_LEFT_MOUSE_PRESSED =
            new Key("isleftmousepressed", null, null);
    public static final Key IS_MIDDLE_MOUSE_PRESSED =
            new Key("ismiddlemousepressed", null, null);
    public static final Key IS_RIGHT_MOUSE_PRESSED =
            new Key("isrightmousepressed", null, null);
    public static final Key IS_UNHANDLED_KEY_PRESSED =
            new Key("isunhandledkeypressed", null, null);
    public static final Key IS_OVERLAY_EMPTY =
            new Key("isoverlayempty", null, null);
    public static final Key IS_SCANNING =
            new Key("isscanning", null, null);
    public static final Key IS_OVERLAY_STALE =
            new Key("isoverlaystale", null, null);
    public static final Key IS_SCAN_FAILED =
            new Key("isscanfailed", null, null);
    public static final Key IS_SCREEN_SETTLED =
            new Key("isscreensettled", null, null);
    public static final Key IS_COMMAND_FAILED =
            new Key("iscommandfailed", null, null);
    public static final Key IS_CYCLE_WRAPPED =
            new Key("iscyclewrapped", null, null);
    public static final Key IS_RANGE_LOST =
            new Key("israngelost", null, null);
    public static final Key IS_TARGET_AT_LINE_START =
            new Key("istargetatlinestart", null, null);
    public static final Key IS_TARGET_ON_EMPTY_LINE =
            new Key("istargetonemptyline", null, null);
    public static final Key IS_OVERLAY_AREA_MOVING =
            new Key("isoverlayareamoving", null, null);
    public static final Key IS_HOTSPOTS_CENTERED =
            new Key("ishotspotscentered", null, null);
    public static final Key IS_HOTSPOTS_MOVING =
            new Key("ishotspotsmoving", null, null);
    public static final Key IS_MULTIPLYING =
            new Key("ismultiplying", null, null);
    public static final Key IS_COMMAND_RUNNING =
            new Key("iscommandrunning", null, null);
    public static final Key IS_MACRO_RUNNING =
            new Key("ismacrorunning", null, null);
    public static final Key IS_RECORDING = new Key("isrecording", null, null);
    public static final Key IS_PLAYING = new Key("isplaying", null, null);
    public static final Key IS_PLAY_STOPPED = new Key("isplaystopped", null, null);
    public static final Key IS_KEY_REPEATING =
            new Key("iskeyrepeating", null, null);
    public static final Key IS_OS_THEME_DARK =
            new Key("isosthemedark", null, null);
    public static final Key IS_CAPSLOCK_ON =
            new Key("iscapslockon", null, null);
    public static final Key IS_COMPOSING =
            new Key("iscomposing", null, null);
    public static final Key IS_FIELD_EMPTY =
            new Key("isfieldempty", null, null);
    public static final Key IS_FIELD_INVALID =
            new Key("isfieldinvalid", null, null);
    public static final Key IS_MATCH_PATTERN_EMPTY =
            new Key("ismatchpatternempty", null, null);
    public static final Key IS_NO_MATCH =
            new Key("isnomatch", null, null);
    public static final Key IS_CLIPBOARD_LINES =
            new Key("isclipboardlines", null, null);

    public static final Key IS_ENTERING_MODE = new Key("isenteringmode", null, null);
    public static final Key IS_LEAVING_MODE = new Key("isleavingmode", null, null);

    public static final Key IS_WINDOWS = new Key("iswindows", null, null);
    public static final Key IS_MACOS = new Key("ismacos", null, null);
    public static final Key IS_LINUX = new Key("islinux", null, null);
    public static final Key CURRENT_OS_KEY =
            Os.windows ? IS_WINDOWS : Os.macos ? IS_MACOS : IS_LINUX;
    public static final Set<Key> OTHER_OS_KEYS =
            Stream.of(IS_WINDOWS, IS_MACOS, IS_LINUX).filter(key -> key != CURRENT_OS_KEY)
                  .collect(Collectors.toUnmodifiableSet());

    public static final Set<Key> STATIC_KEYS =
            Set.of(IS_IDLING, IS_MOVING, IS_TARGET_MOVING, IS_WHEELING, IS_MOUSE_PRESSED,
                    IS_LEFT_MOUSE_PRESSED, IS_MIDDLE_MOUSE_PRESSED, IS_RIGHT_MOUSE_PRESSED,
                    IS_UNHANDLED_KEY_PRESSED, IS_OVERLAY_EMPTY, IS_SCANNING, IS_OVERLAY_STALE,
                    IS_SCAN_FAILED, IS_SCREEN_SETTLED, IS_COMMAND_FAILED, IS_CYCLE_WRAPPED,
                    IS_RANGE_LOST, IS_TARGET_AT_LINE_START, IS_TARGET_ON_EMPTY_LINE,
                    IS_OVERLAY_AREA_MOVING,
                    IS_HOTSPOTS_CENTERED, IS_HOTSPOTS_MOVING, IS_MULTIPLYING, IS_COMMAND_RUNNING,
                    IS_MACRO_RUNNING, IS_RECORDING, IS_PLAYING, IS_PLAY_STOPPED, IS_KEY_REPEATING,
                    IS_OS_THEME_DARK, IS_CAPSLOCK_ON, IS_COMPOSING, IS_FIELD_EMPTY,
                    IS_FIELD_INVALID, IS_MATCH_PATTERN_EMPTY, IS_NO_MATCH, IS_CLIPBOARD_LINES,
                    IS_ENTERING_MODE, IS_LEAVING_MODE, IS_WINDOWS, IS_MACOS, IS_LINUX);

    public static final Set<String> STATIC_KEY_NAMES =
            STATIC_KEYS.stream().map(Key::name).collect(Collectors.toUnmodifiableSet());

    public static boolean isBuiltIn(String keyName) {
        return STATIC_KEY_NAMES.contains(keyName) || ScreenFilter.of(keyName) != null;
    }

    /** Pressed while the active screen matches the filter. */
    public static Key screenFilterKey(ScreenFilter screenFilter) {
        return new Key(screenFilter.toString(), null, null);
    }

    public static Key historyIsEmptyKey(String historyName) {
        return new Key("is" + historyName.replace("-", "") + "empty", null, null);
    }

    public static Key registerIsRecordingKey(String registerName) {
        return new Key("is" + registerName.replace("-", "") + "recording", null, null);
    }

    public static Key registerIsPlayingKey(String registerName) {
        return new Key("is" + registerName.replace("-", "") + "playing", null, null);
    }

    /** The filter a screen filter key is pressed on, or null if the key is not one. */
    public static ScreenFilter screenFilter(Key key) {
        return ScreenFilter.of(key.name());
    }

    private BuiltInVirtualKey() {
    }

}
