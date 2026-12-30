package mousemaster.keyboard;

import com.google.gson.*;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import mousemaster.MousemasterApplication;
import mousemaster.Os;
import mousemaster.platform.windows.WindowsVirtualKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

public final class KeyboardLayout {

    private static final Logger logger = LoggerFactory.getLogger(KeyboardLayout.class);

    private static final Map<KeyboardIdentifierAndType, KeyboardLayout> keyboardLayoutByKeyboardIdentifierAndType = new HashMap<>();
    /** A layout without a short name is loaded at its first use: all the layouts take 10 MB. */
    private static final Map<KeyboardIdentifierAndType, String> resourceByKeyboardIdentifierAndType = new HashMap<>();
    public static final Map<String, KeyboardLayout> keyboardLayoutByShortName = new HashMap<>();
    /** Kept from the startup on macOS: the first match would read the whole file a second time. */
    private static List<KeyboardLayout> macosKeyboardLayoutsUntilFirstMatch;

    public static final String windowsKeyboardLayoutsResource = "windows-keyboard-layouts.json";
    public static final String macosKeyboardLayoutsResource = "macos-keyboard-layouts.json";
    private static final Gson gson = new GsonBuilder()
            .registerTypeAdapter(Key.class, new KeyDeserializer())
            .create();
    private static boolean otherPlatformKeyboardLayoutsLoaded;

    static {
        if (Os.macos) {
            macosKeyboardLayoutsUntilFirstMatch =
                    readKeyboardLayouts(macosKeyboardLayoutsResource, _ -> true);
            load(macosKeyboardLayoutsUntilFirstMatch.stream()
                                                    .filter(layout -> layout.shortName != null)
                                                    .toList());
        }
        else
            loadNamedKeyboardLayouts(windowsKeyboardLayoutsResource);
    }

    private static void loadNamedKeyboardLayouts(String resource) {
        load(readKeyboardLayouts(resource, layout -> layout.shortName != null));
    }

    private static void load(List<KeyboardLayout> keyboardLayouts) {
        for (KeyboardLayout keyboardLayout : keyboardLayouts) {
            if (keyboardLayout.identifier != null)
                keyboardLayoutByKeyboardIdentifierAndType.put(
                        keyboardLayout.keyboardIdentifierAndType(), keyboardLayout);
            if (keyboardLayout.shortName != null)
                keyboardLayoutByShortName.putIfAbsent(keyboardLayout.shortName,
                        keyboardLayout);
        }
    }

    /** The filter gets a layout before its keys are read: its keys are null. */
    private static List<KeyboardLayout> readKeyboardLayouts(String resource,
                                                            Predicate<KeyboardLayout> filter) {
        long before = System.nanoTime();
        List<KeyboardLayout> keyboardLayouts = new ArrayList<>();
        try (JsonReader reader = new JsonReader(new InputStreamReader(
                MousemasterApplication.resourceStream(resource), StandardCharsets.UTF_8))) {
            reader.beginArray();
            while (reader.hasNext()) {
                KeyboardLayout keyboardLayout = readKeyboardLayout(reader, filter);
                if (keyboardLayout.identifier != null)
                    resourceByKeyboardIdentifierAndType.put(
                            keyboardLayout.keyboardIdentifierAndType(), resource);
                if (keyboardLayout.keys != null)
                    keyboardLayouts.add(keyboardLayout);
            }
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        logger.trace("Loaded " + keyboardLayouts.size() + " keyboard layouts from " + resource +
                     " in " + (System.nanoTime() - before) / 1000_000 + "ms");
        return keyboardLayouts;
    }

    /** The keys are null when the filter does not keep the layout. */
    private static KeyboardLayout readKeyboardLayout(JsonReader reader,
                                                     Predicate<KeyboardLayout> filter)
            throws IOException {
        String identifier = null, displayName = null, driverName = null, shortName = null;
        Integer keyboardType = null;
        boolean macos = false;
        List<KeyboardLayoutKey> keys = null;
        reader.beginObject();
        while (reader.hasNext()) {
            switch (reader.nextName()) {
                case "identifier" -> identifier = reader.nextString();
                case "displayName" -> displayName = reader.nextString();
                case "driverName" -> driverName = reader.nextString();
                case "shortName" -> shortName = reader.nextString();
                case "keyboardType" -> keyboardType = reader.nextInt();
                case "macos" -> macos = reader.nextBoolean();
                // The last field of a layout.
                case "keys" -> {
                    if (filter.test(new KeyboardLayout(identifier, displayName, driverName,
                            shortName, keyboardType, macos, null)))
                        keys = gson.fromJson(reader, new TypeToken<>() {});
                    else
                        reader.skipValue();
                }
                default -> reader.skipValue();
            }
        }
        reader.endObject();
        return new KeyboardLayout(identifier, displayName, driverName, shortName, keyboardType,
                macos, keys);
    }

    public static KeyboardLayout keyboardLayoutFromName(String name) {
        if (!otherPlatformKeyboardLayoutsLoaded && !keyboardLayoutByShortName.containsKey(name) &&
            keyboardLayout(name, null) == null) {
            otherPlatformKeyboardLayoutsLoaded = true;
            loadNamedKeyboardLayouts(Os.macos ? windowsKeyboardLayoutsResource :
                    macosKeyboardLayoutsResource);
        }
        KeyboardLayout keyboardLayout = keyboardLayoutByShortName.get(name);
        return keyboardLayout != null ? keyboardLayout : keyboardLayout(name, null);
    }

    /** U.S. and Australian type the same: the input source name decides, then a short name. */
    public static KeyboardLayout macosKeyboardLayoutFromTypedTexts(
            String inputSourceName,
            Map<Set<Key>, Map<Integer, String>> typedTextByScanCodeByModifierKeys) {
        List<KeyboardLayout> macosKeyboardLayouts = macosKeyboardLayoutsUntilFirstMatch != null ?
                macosKeyboardLayoutsUntilFirstMatch :
                readKeyboardLayouts(macosKeyboardLayoutsResource, _ -> true);
        macosKeyboardLayoutsUntilFirstMatch = null;
        KeyboardLayout closestKeyboardLayout = null;
        int closestEqualTextCount = -1;
        boolean closestNamed = false;
        for (KeyboardLayout keyboardLayout : macosKeyboardLayouts) {
            int equalTextCount = 0;
            for (Map.Entry<Set<Key>, Map<Integer, String>> modifierKeysEntry :
                    typedTextByScanCodeByModifierKeys.entrySet()) {
                for (Map.Entry<Integer, String> scanCodeEntry :
                        modifierKeysEntry.getValue().entrySet()) {
                    Key key = keyboardLayout.keyFromScanCode(scanCodeEntry.getKey());
                    if (key != null && scanCodeEntry.getValue()
                                                    .equals(keyboardLayout.typedText(key,
                                                            modifierKeysEntry.getKey(), false)))
                        equalTextCount++;
                }
            }
            boolean named = inputSourceName.replaceAll("\\P{Alnum}", "")
                                           .equalsIgnoreCase(keyboardLayout.displayName
                                                   .replaceAll("\\P{Alnum}", ""));
            if (equalTextCount > closestEqualTextCount ||
                equalTextCount == closestEqualTextCount &&
                (named && !closestNamed ||
                 named == closestNamed && keyboardLayout.shortName != null &&
                 closestKeyboardLayout.shortName == null)) {
                closestKeyboardLayout = keyboardLayout;
                closestEqualTextCount = equalTextCount;
                closestNamed = named;
            }
        }
        logger.debug("Matched the input source " + inputSourceName + " to the keyboard layout " +
                     closestKeyboardLayout.identifier + " (" + closestKeyboardLayout.displayName +
                     ") on " + closestEqualTextCount + " texts");
        return closestKeyboardLayout;
    }

    public static KeyboardLayout keyboardLayout(String keyboardIdentifier,
                                                Integer keyboardType) {
        KeyboardLayout keyboardLayout = keyboardLayout(
                new KeyboardIdentifierAndType(keyboardIdentifier, keyboardType));
        if (keyboardLayout != null)
            return keyboardLayout;
        return keyboardLayout(new KeyboardIdentifierAndType(keyboardIdentifier, null));
    }

    private static KeyboardLayout keyboardLayout(
            KeyboardIdentifierAndType keyboardIdentifierAndType) {
        String resource = resourceByKeyboardIdentifierAndType.get(keyboardIdentifierAndType);
        if (resource != null &&
            !keyboardLayoutByKeyboardIdentifierAndType.containsKey(keyboardIdentifierAndType))
            load(readKeyboardLayouts(resource, layout -> keyboardIdentifierAndType.equals(
                    layout.keyboardIdentifierAndType())));
        return keyboardLayoutByKeyboardIdentifierAndType.get(keyboardIdentifierAndType);
    }

    private KeyboardIdentifierAndType keyboardIdentifierAndType() {
        return new KeyboardIdentifierAndType(identifier, keyboardType);
    }

    public static class KeySerializer implements JsonSerializer<Key> {

        @Override
        public JsonElement serialize(Key key, Type typeOfSrc,
                                     JsonSerializationContext context) {
            JsonObject keyObject = new JsonObject();
            if (key.staticName() != null)
                keyObject.addProperty("staticName", key.staticName());
            if (key.character() != null)
                keyObject.addProperty("character", key.character());
            return keyObject;
        }
    }

    public static class KeyDeserializer implements JsonDeserializer<Key> {

        @Override
        public Key deserialize(JsonElement json, Type typeOfT,
                               JsonDeserializationContext context) throws JsonParseException {
            JsonObject keyObject = json.getAsJsonObject();
            if (keyObject.has("staticName"))
                return Key.ofName(keyObject.get("staticName").getAsString());
            return Key.ofCharacter(keyObject.get("character").getAsString());
        }
    }

    /** On macOS, AltGr is Option, on either Alt key. */
    public enum ModifierState {
        NONE, SHIFT, CAPSLOCK, SHIFT_CAPSLOCK, ALTGR, SHIFT_ALTGR, CAPSLOCK_ALTGR
    }

    /** The text of a dead key is its accent. */
    public record KeyText(String text, Map<String, String> deadKeyTable) {
    }

    // Gson deserializes the "virtualKey" JSON field into the enum by name automatically.
    public record KeyboardLayoutKey(int scanCode, WindowsVirtualKey virtualKey, Key key,
                                    Map<ModifierState, KeyText> keyTextByModifierState,
                                    String name) {
    }

    /**
     * A null keyboardType matches any keyboard type.
     */
    private record KeyboardIdentifierAndType(String keyboardIdentifier,
                                             Integer keyboardType) {
    }

    private final String identifier;
    private final String displayName;
    private final String driverName;
    private final String shortName;
    private final Integer keyboardType;
    private final boolean macos;
    private final List<KeyboardLayoutKey> keys;

    public KeyboardLayout(String identifier, String displayName, String driverName,
                          String shortName, Integer keyboardType, boolean macos,
                          List<KeyboardLayoutKey> keys) {
        this.identifier = identifier;
        this.displayName = displayName;
        this.driverName = driverName;
        this.shortName = shortName;
        this.keyboardType = keyboardType;
        this.macos = macos;
        this.keys = keys;
    }

    public String identifier() {
        return identifier;
    }

    public String displayName() {
        return displayName;
    }

    public String driverName() {
        return driverName;
    }

    public String shortName() {
        return shortName;
    }

    public Integer keyboardType() {
        return keyboardType;
    }

    public List<KeyboardLayoutKey> keys() {
        return keys;
    }

    public boolean containsKey(Key key) {
        return scanCode(key) != -1;
    }

    public Key keyFromScanCode(int scanCode) {
        for (KeyboardLayoutKey keyboardLayoutKey : keys) {
            if (keyboardLayoutKey.scanCode == scanCode)
                return keyboardLayoutKey.key();
        }
        return null;
    }

    public WindowsVirtualKey virtualKeyFromScanCode(int scanCode) {
        for (KeyboardLayoutKey keyboardLayoutKey : keys) {
            if (keyboardLayoutKey.scanCode == scanCode)
                return keyboardLayoutKey.virtualKey();
        }
        return null;
    }

    public Key keyFromVirtualKey(WindowsVirtualKey virtualKey) {
        for (KeyboardLayoutKey keyboardLayoutKey : keys) {
            if (keyboardLayoutKey.virtualKey == virtualKey)
                return keyboardLayoutKey.key();
        }
        return null;
    }

    private Key keyFromText(ModifierState modifierState, String text) {
        for (KeyboardLayoutKey keyboardLayoutKey : keys) {
            KeyText keyText = keyboardLayoutKey.keyTextByModifierState.get(modifierState);
            if (keyText != null && text.equals(keyText.text))
                return keyboardLayoutKey.key();
        }
        return null;
    }

    /**
     * If the layout is us-qwerty and the typed key is ?, then the modified key press will be /
     * with leftshift or rightshift.
     */
    public ModifiedKeyPress modifiedKeyPressFromTypedKey(Key typedKey) {
        if (typedKey.character() == null || containsKey(typedKey))
            return null;
        Set<Key> shiftKeys = Set.of(Key.leftshift, Key.rightshift);
        Set<Key> altgrKeys = macos ? Set.of(Key.leftalt, Key.rightalt) : Set.of(Key.rightalt);
        Key shiftKey = keyFromText(ModifierState.SHIFT, typedKey.character());
        if (shiftKey != null)
            return new ModifiedKeyPress(shiftKey, List.of(shiftKeys), typedKey);
        Key altgrKey = keyFromText(ModifierState.ALTGR, typedKey.character());
        if (altgrKey != null)
            return new ModifiedKeyPress(altgrKey, List.of(altgrKeys), typedKey);
        Key shiftAltgrKey = keyFromText(ModifierState.SHIFT_ALTGR, typedKey.character());
        if (shiftAltgrKey != null)
            return new ModifiedKeyPress(shiftAltgrKey, List.of(shiftKeys, altgrKeys), typedKey);
        return null;
    }

    /**
     * If the layout is us-qwerty, the candidate modified key is / and the candidate modifier
     * keys include a shift, then the modified typed key will be ?.
     */
    public Key modifiedTypedKeyFromPress(Key candidateModifiedKey, Set<Key> candidateModifierKeys) {
        boolean shift = candidateModifierKeys.contains(Key.leftshift) ||
                        candidateModifierKeys.contains(Key.rightshift);
        boolean altgr = candidateModifierKeys.contains(Key.rightalt) ||
                        macos && candidateModifierKeys.contains(Key.leftalt);
        if (!shift && !altgr || candidateModifiedKey.equals(Key.space))
            return null;
        String text = typedText(candidateModifiedKey, candidateModifierKeys, false);
        return text == null ? null : Key.ofCharacter(text);
    }

    public String typedText(Key key, Set<Key> modifierKeys, boolean capslockOn) {
        KeyText keyText = keyText(key, modifierKeys, capslockOn);
        return keyText == null ? null : keyText.text;
    }

    /** Null for a key that is not a dead key. */
    public Map<String, String> deadKeyTable(Key key, Set<Key> modifierKeys,
                                            boolean capslockOn) {
        KeyText keyText = keyText(key, modifierKeys, capslockOn);
        return keyText == null ? null : keyText.deadKeyTable;
    }

    public boolean isAltGr(Key key) {
        return key.equals(Key.rightalt) || macos && key.equals(Key.leftalt);
    }

    private KeyText keyText(Key key, Set<Key> modifierKeys, boolean capslockOn) {
        boolean shift = modifierKeys.contains(Key.leftshift) ||
                        modifierKeys.contains(Key.rightshift);
        boolean altgr = modifierKeys.stream().anyMatch(this::isAltGr);
        if (modifierKeys.contains(Key.leftctrl) || modifierKeys.contains(Key.rightctrl) ||
            !macos && modifierKeys.contains(Key.leftalt) ||
            modifierKeys.contains(Key.leftwin) || modifierKeys.contains(Key.rightwin))
            return null;
        if (key.equals(Key.space))
            return altgr ? null : new KeyText(" ", null);
        if (Key.numpadDigitKeys.contains(key))
            return altgr ? null : new KeyText(key.staticSingleCharacterName(), null);
        KeyboardLayoutKey keyboardLayoutKey = keyboardLayoutKey(key);
        if (keyboardLayoutKey == null)
            return null;
        ModifierState modifierState = altgr ?
                shift ? ModifierState.SHIFT_ALTGR : ModifierState.ALTGR :
                shift ? ModifierState.SHIFT : ModifierState.NONE;
        ModifierState capslockModifierState = switch (modifierState) {
            case NONE -> ModifierState.CAPSLOCK;
            case SHIFT -> ModifierState.SHIFT_CAPSLOCK;
            case ALTGR -> ModifierState.CAPSLOCK_ALTGR;
            default -> modifierState;
        };
        KeyText capslockKeyText = capslockOn ?
                keyboardLayoutKey.keyTextByModifierState.get(capslockModifierState) : null;
        return capslockKeyText != null ? capslockKeyText :
                keyboardLayoutKey.keyTextByModifierState.get(modifierState);
    }

    private KeyboardLayoutKey keyboardLayoutKey(Key key) {
        for (KeyboardLayoutKey keyboardLayoutKey : keys) {
            if (keyboardLayoutKey.key.equals(key))
                return keyboardLayoutKey;
        }
        return null;
    }

    public List<Key> characterKeys() {
        Set<Key> characterKeys = new LinkedHashSet<>();
        for (KeyboardLayoutKey keyboardLayoutKey : keys)
            for (ModifierState modifierState : List.of(ModifierState.NONE, ModifierState.SHIFT,
                    ModifierState.ALTGR)) {
                KeyText keyText = keyboardLayoutKey.keyTextByModifierState.get(modifierState);
                if (keyText != null)
                    characterKeys.add(modifierState == ModifierState.NONE ?
                            keyboardLayoutKey.key : Key.ofCharacter(keyText.text));
            }
        characterKeys.add(Key.space);
        characterKeys.addAll(Key.numpadDigitKeys);
        return List.copyOf(characterKeys);
    }

    /** Where this layout has the same key, else at the first scan code: backslash has two in
     *  us-qwerty. */
    public Key keyAtScanCodeOf(Key key, KeyboardLayout keyLayout) {
        for (KeyboardLayoutKey keyLayoutKey : keyLayout.keys)
            if (keyLayoutKey.key.equals(key) && key.equals(keyFromScanCode(keyLayoutKey.scanCode)))
                return key;
        return keyFromScanCode(keyLayout.scanCode(key));
    }

    public int scanCode(Key key) {
        KeyboardLayoutKey keyboardLayoutKey = keyboardLayoutKey(key);
        return keyboardLayoutKey == null ? -1 : keyboardLayoutKey.scanCode();
    }

    public WindowsVirtualKey virtualKey(Key key) {
        KeyboardLayoutKey keyboardLayoutKey = keyboardLayoutKey(key);
        return keyboardLayoutKey == null ? null : keyboardLayoutKey.virtualKey();
    }

    @Override
    public boolean equals(Object obj) {
        if (obj == this)
            return true;
        if (!(obj instanceof KeyboardLayout that))
            return false;
        return Objects.equals(this.identifier, that.identifier) &&
               Objects.equals(this.displayName, that.displayName) &&
               Objects.equals(this.driverName, that.driverName) &&
               Objects.equals(this.keyboardType, that.keyboardType) &&
               Objects.equals(this.keys, that.keys);
    }

    @Override
    public int hashCode() {
        return Objects.hash(identifier, displayName, driverName, keyboardType, keys);
    }

    @Override
    public String toString() {
        return "KeyboardLayout[" +
               "identifier=" + identifier + ", " +
               "displayName=" + displayName + ", " +
               "driverName=" + driverName + ", " +
               "shortName=" + shortName + ", " +
               "keyboardType=" + keyboardType + ']';
    }
}
