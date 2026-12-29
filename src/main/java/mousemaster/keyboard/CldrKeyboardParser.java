package mousemaster.keyboard;

import mousemaster.keyboard.KeyboardLayout.KeyText;
import mousemaster.keyboard.KeyboardLayout.KeyboardLayoutKey;
import mousemaster.keyboard.KeyboardLayout.ModifierState;
import mousemaster.platform.macos.MacosHidUsage;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** CLDR 43 is the last release with keyboards/osx. */
public class CldrKeyboardParser {

    private static final String zipUrl =
            "https://unicode.org/Public/cldr/43/cldr-keyboards-43.0.zip";
    private static final String osxDirectory = "keyboards/osx/";
    private static final Pattern escapePattern = Pattern.compile("\\\\u\\{(\\p{XDigit}+)}");

    private static final Map<ModifierState, Set<String>> modifiersByModifierState = Map.of(
            ModifierState.NONE, Set.of(),
            ModifierState.SHIFT, Set.of("shift"),
            ModifierState.CAPSLOCK, Set.of("caps"),
            ModifierState.SHIFT_CAPSLOCK, Set.of("shift", "caps"),
            ModifierState.ALTGR, Set.of("opt"),
            ModifierState.SHIFT_ALTGR, Set.of("shift", "opt"),
            ModifierState.CAPSLOCK_ALTGR, Set.of("caps", "opt"));

    public static List<KeyboardLayout> macosKeyboardLayouts(
            List<KeyboardLayout> windowsKeyboardLayouts, Map<String, String> localeByIdentifier)
            throws IOException, ParserConfigurationException, SAXException {
        Map<String, byte[]> fileByName = new TreeMap<>();
        try (ZipInputStream zip = new ZipInputStream(URI.create(zipUrl).toURL().openStream())) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                if (entry.getName().startsWith(osxDirectory) && entry.getName().endsWith(".xml"))
                    fileByName.put(entry.getName().substring(osxDirectory.length()),
                            zip.readAllBytes());
            }
        }
        Map<String, Integer> scanCodeByIso =
                scanCodeByIso(document(fileByName.remove("_platform.xml")));
        Map<String, String> displayNameByIdentifier = new HashMap<>();
        Map<String, Map<Integer, Map<ModifierState, KeyText>>>
                keyTextByModifierStateByScanCodeByIdentifier = new TreeMap<>();
        for (byte[] file : fileByName.values()) {
            Document document = document(file);
            Element keyboard = document.getDocumentElement();
            String identifier = keyboard.getAttribute("locale");
            displayNameByIdentifier.put(identifier,
                    ((Element) keyboard.getElementsByTagName("name").item(0)).getAttribute(
                            "value"));
            keyTextByModifierStateByScanCodeByIdentifier.put(identifier,
                    keyTextByModifierStateByScanCode(document, scanCodeByIso));
        }
        List<KeyboardLayout> shortNamedWindowsKeyboardLayouts =
                windowsKeyboardLayouts.stream()
                                      .filter(layout -> layout.shortName() != null)
                                      .toList();
        Map<String, KeyboardLayout> windowsKeyboardLayoutByMacosIdentifier = new HashMap<>();
        for (KeyboardLayout windowsKeyboardLayout : shortNamedWindowsKeyboardLayouts) {
            String locale = localeByIdentifier.get(windowsKeyboardLayout.identifier());
            if (locale == null)
                continue;
            Locale windowsLocale = Locale.forLanguageTag(locale);
            String closestIdentifier = null;
            int closestEqualCharacterCount = -1;
            boolean closestSameRegion = false;
            for (Map.Entry<String, Map<Integer, Map<ModifierState, KeyText>>> identifierEntry :
                    keyTextByModifierStateByScanCodeByIdentifier.entrySet()) {
                Locale macosLocale = Locale.forLanguageTag(identifierEntry.getKey());
                if (!macosLocale.getLanguage().equals(windowsLocale.getLanguage()))
                    continue;
                int equalCharacterCount =
                        equalCharacterCount(identifierEntry.getValue(), windowsKeyboardLayout);
                boolean sameRegion = macosLocale.getCountry().equals(windowsLocale.getCountry());
                if (equalCharacterCount > closestEqualCharacterCount ||
                    equalCharacterCount == closestEqualCharacterCount &&
                    (sameRegion && !closestSameRegion ||
                     sameRegion == closestSameRegion &&
                     identifierEntry.getKey().length() < closestIdentifier.length())) {
                    closestIdentifier = identifierEntry.getKey();
                    closestEqualCharacterCount = equalCharacterCount;
                    closestSameRegion = sameRegion;
                }
            }
            if (closestIdentifier != null)
                windowsKeyboardLayoutByMacosIdentifier.put(closestIdentifier,
                        windowsKeyboardLayout);
        }
        List<KeyboardLayout> keyboardLayouts = new ArrayList<>();
        for (Map.Entry<String, Map<Integer, Map<ModifierState, KeyText>>> identifierEntry :
                keyTextByModifierStateByScanCodeByIdentifier.entrySet()) {
            Map<Integer, Map<ModifierState, KeyText>> keyTextByModifierStateByScanCode =
                    identifierEntry.getValue();
            KeyboardLayout windowsKeyboardLayout =
                    windowsKeyboardLayoutByMacosIdentifier.get(identifierEntry.getKey());
            String shortName =
                    windowsKeyboardLayout == null ? null : windowsKeyboardLayout.shortName();
            if (windowsKeyboardLayout == null) {
                int windowsEqualCharacterCount = -1;
                for (KeyboardLayout shortNamedWindowsKeyboardLayout :
                        shortNamedWindowsKeyboardLayouts) {
                    int equalCharacterCount = equalCharacterCount(
                            keyTextByModifierStateByScanCode, shortNamedWindowsKeyboardLayout);
                    if (equalCharacterCount > windowsEqualCharacterCount) {
                        windowsKeyboardLayout = shortNamedWindowsKeyboardLayout;
                        windowsEqualCharacterCount = equalCharacterCount;
                    }
                }
            }
            List<KeyboardLayoutKey> keys = new ArrayList<>();
            for (KeyboardLayoutKey windowsKey : windowsKeyboardLayout.keys()) {
                Map<ModifierState, KeyText> keyTextByModifierState =
                        keyTextByModifierStateByScanCode.get(windowsKey.scanCode());
                if (keyTextByModifierState == null)
                    keys.add(windowsKey);
                else
                    keys.add(new KeyboardLayoutKey(windowsKey.scanCode(),
                            windowsKey.virtualKey(), Key.ofCharacter(
                            keyTextByModifierState.get(ModifierState.NONE).text()),
                            keyTextByModifierState, null));
            }
            for (Map.Entry<Integer, Map<ModifierState, KeyText>> scanCodeEntry :
                    keyTextByModifierStateByScanCode.entrySet()) {
                if (windowsKeyboardLayout.keyFromScanCode(scanCodeEntry.getKey()) == null)
                    keys.add(new KeyboardLayoutKey(scanCodeEntry.getKey(), null,
                            Key.ofCharacter(
                                    scanCodeEntry.getValue().get(ModifierState.NONE).text()),
                            scanCodeEntry.getValue(), null));
            }
            keyboardLayouts.add(new KeyboardLayout(identifierEntry.getKey(),
                    displayNameByIdentifier.get(identifierEntry.getKey()), null, shortName, null,
                    true, keys));
        }
        return keyboardLayouts;
    }

    private static int equalCharacterCount(
            Map<Integer, Map<ModifierState, KeyText>> keyTextByModifierStateByScanCode,
            KeyboardLayout windowsKeyboardLayout) {
        int equalCharacterCount = 0;
        for (Map.Entry<Integer, Map<ModifierState, KeyText>> entry :
                keyTextByModifierStateByScanCode.entrySet()) {
            Key windowsKey = windowsKeyboardLayout.keyFromScanCode(entry.getKey());
            if (windowsKey != null && entry.getValue()
                                           .get(ModifierState.NONE)
                                           .text()
                                           .equals(windowsKey.character()))
                equalCharacterCount++;
        }
        return equalCharacterCount;
    }

    private static Map<String, Integer> scanCodeByIso(Document platform) {
        Map<String, Integer> scanCodeByIso = new HashMap<>();
        NodeList maps = platform.getElementsByTagName("map");
        for (int i = 0; i < maps.getLength(); i++) {
            Element map = (Element) maps.item(i);
            MacosHidUsage usage = MacosHidUsage.byVirtualKeyCode.get(
                    Integer.valueOf(map.getAttribute("keycode")));
            // A03 is space, which stays the key of the Windows layout.
            if (usage != null && usage.key == null && !map.getAttribute("iso").equals("A03"))
                scanCodeByIso.put(map.getAttribute("iso"), usage.scanCode);
        }
        return scanCodeByIso;
    }

    private static Map<Integer, Map<ModifierState, KeyText>> keyTextByModifierStateByScanCode(
            Document document, Map<String, Integer> scanCodeByIso) {
        Map<String, String> transformByFrom = new LinkedHashMap<>();
        NodeList transforms = document.getElementsByTagName("transform");
        for (int i = 0; i < transforms.getLength(); i++) {
            Element transform = (Element) transforms.item(i);
            transformByFrom.put(text(transform, "from"), text(transform, "to"));
        }
        Map<Integer, Map<ModifierState, KeyText>> keyTextByModifierStateByScanCode =
                new TreeMap<>();
        NodeList keyMaps = document.getElementsByTagName("keyMap");
        for (ModifierState modifierState : ModifierState.values()) {
            Element keyMap = keyMap(keyMaps, modifiersByModifierState.get(modifierState));
            if (keyMap == null)
                continue;
            NodeList maps = keyMap.getElementsByTagName("map");
            for (int i = 0; i < maps.getLength(); i++) {
                Element map = (Element) maps.item(i);
                Integer scanCode = scanCodeByIso.get(map.getAttribute("iso"));
                String text = text(map, "to");
                if (scanCode == null || text.isEmpty())
                    continue;
                Map<String, String> deadKeyTable = new LinkedHashMap<>();
                if (!map.getAttribute("transform").equals("no"))
                    for (Map.Entry<String, String> transform : transformByFrom.entrySet())
                        if (transform.getKey().startsWith(text) &&
                            transform.getKey().length() > text.length())
                            deadKeyTable.put(transform.getKey().substring(text.length()),
                                    transform.getValue());
                keyTextByModifierStateByScanCode
                        .computeIfAbsent(scanCode, key -> new EnumMap<>(ModifierState.class))
                        .put(modifierState,
                                new KeyText(text, deadKeyTable.isEmpty() ? null : deadKeyTable));
            }
        }
        keyTextByModifierStateByScanCode.values().removeIf(
                keyTextByModifierState -> !keyTextByModifierState.containsKey(ModifierState.NONE));
        return keyTextByModifierStateByScanCode;
    }

    private static Element keyMap(NodeList keyMaps, Set<String> modifiers) {
        for (int i = 0; i < keyMaps.getLength(); i++) {
            Element keyMap = (Element) keyMaps.item(i);
            String keyMapModifiers = keyMap.getAttribute("modifiers");
            if (keyMapModifiers.isEmpty()) {
                if (modifiers.isEmpty())
                    return keyMap;
                continue;
            }
            for (String alternative : keyMapModifiers.split(" ")) {
                Set<String> requiredModifiers = new HashSet<>();
                Set<String> alternativeModifiers = new HashSet<>();
                for (String token : alternative.split("\\+")) {
                    // optR never matches: German gives optR+shiftL the Shift texts.
                    String modifier = token.replace("?", "").replaceAll("L$", "");
                    alternativeModifiers.add(modifier);
                    if (!token.endsWith("?"))
                        requiredModifiers.add(modifier);
                }
                if (modifiers.containsAll(requiredModifiers) &&
                    alternativeModifiers.containsAll(modifiers))
                    return keyMap;
            }
        }
        return null;
    }

    private static String text(Element element, String attribute) {
        return escapePattern.matcher(element.getAttribute(attribute)).replaceAll(
                match -> Matcher.quoteReplacement(
                        Character.toString(Integer.parseInt(match.group(1), 16))));
    }

    private static Document document(byte[] file)
            throws ParserConfigurationException, IOException, SAXException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd",
                false);
        DocumentBuilder builder = factory.newDocumentBuilder();
        try (InputStream inputStream = new ByteArrayInputStream(file)) {
            return builder.parse(inputStream);
        }
    }
}
