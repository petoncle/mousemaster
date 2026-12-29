package mousemaster.keyboard;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import mousemaster.keyboard.KeyboardLayout.KeyText;
import mousemaster.keyboard.KeyboardLayout.ModifierState;
import mousemaster.platform.windows.WindowsVirtualKey;
import org.jsoup.Jsoup;
import org.jsoup.select.Elements;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public class KbdlayoutinfoParser {

    private static final Logger logger = LoggerFactory.getLogger(KbdlayoutinfoParser.class);

    private static final Key notImplementedKey = new Key(null, null, null);

    private static final Map<Set<WindowsVirtualKey>, ModifierState> modifierStateByVirtualKeys =
            Map.of(Set.of(), ModifierState.NONE,
                    Set.of(WindowsVirtualKey.VK_SHIFT), ModifierState.SHIFT,
                    Set.of(WindowsVirtualKey.VK_CAPITAL), ModifierState.CAPSLOCK,
                    Set.of(WindowsVirtualKey.VK_SHIFT, WindowsVirtualKey.VK_CAPITAL),
                    ModifierState.SHIFT_CAPSLOCK,
                    Set.of(WindowsVirtualKey.VK_CONTROL, WindowsVirtualKey.VK_MENU),
                    ModifierState.ALTGR,
                    Set.of(WindowsVirtualKey.VK_SHIFT, WindowsVirtualKey.VK_CONTROL,
                            WindowsVirtualKey.VK_MENU), ModifierState.SHIFT_ALTGR,
                    Set.of(WindowsVirtualKey.VK_CAPITAL, WindowsVirtualKey.VK_CONTROL,
                            WindowsVirtualKey.VK_MENU), ModifierState.CAPSLOCK_ALTGR);

    private static final Map<String, String> keyboardLayoutShortNameByIdentifier = Map.ofEntries(
            Map.entry("00000804", "zh-qwerty-pinyin"),
            Map.entry("0000040C", "fr-azerty"),
            Map.entry("00000407", "de-qwertz"),
            Map.entry("00000410", "it-qwerty"),
            Map.entry("00000411", "jp-kana-ansi"),
            Map.entry("00010416", "pt-qwerty-abnt2"),
            Map.entry("00000419", "ru-jcuken"),
            Map.entry("0000040A", "es-qwerty"),
            Map.entry("00000409", "us-qwerty"),
            Map.entry("00000809", "uk-qwerty"),
            Map.entry("00010409", "us-dvorak"),
            Map.entry("0000041D", "sv-qwerty")
    );

    private static final Set<Set<String>> keyboardLayoutShortNamesWithSameKeys =
            Set.of(Set.of("us-qwerty", "zh-qwerty-pinyin", "jp-kana-ansi"));

    private static final Map<WindowsVirtualKey, Key> keyboardLayoutIndependentWithTextVirtualKeys = Map.ofEntries(
            Map.entry(WindowsVirtualKey.VK_SPACE, Key.space)
    );

    private static final Map<WindowsVirtualKey, Key> noTextVirtualKeys = Map.ofEntries(
            Map.entry(WindowsVirtualKey.VK_APPS, Key.menu),
            Map.entry(WindowsVirtualKey.VK_BACK, Key.backspace),
            Map.entry(WindowsVirtualKey.VK_BROWSER_BACK, notImplementedKey),
            Map.entry(WindowsVirtualKey.VK_BROWSER_FAVORITES, notImplementedKey),
            Map.entry(WindowsVirtualKey.VK_BROWSER_FORWARD, notImplementedKey),
            Map.entry(WindowsVirtualKey.VK_BROWSER_HOME, notImplementedKey),
            Map.entry(WindowsVirtualKey.VK_BROWSER_REFRESH, notImplementedKey),
            Map.entry(WindowsVirtualKey.VK_BROWSER_SEARCH, notImplementedKey),
            Map.entry(WindowsVirtualKey.VK_BROWSER_STOP, notImplementedKey),
            Map.entry(WindowsVirtualKey.VK_CANCEL, Key.break_),
            Map.entry(WindowsVirtualKey.VK_CAPITAL, Key.capslock),
            Map.entry(WindowsVirtualKey.VK_CLEAR, notImplementedKey),
            Map.entry(WindowsVirtualKey.VK_CONTROL, notImplementedKey),
            Map.entry(WindowsVirtualKey.VK_DELETE, Key.del),
            Map.entry(WindowsVirtualKey.VK_DOWN, Key.downarrow),
            Map.entry(WindowsVirtualKey.VK_END, Key.end),
            Map.entry(WindowsVirtualKey.VK_ESCAPE, Key.esc),
            Map.entry(WindowsVirtualKey.VK_F1, Key.f1),
            Map.entry(WindowsVirtualKey.VK_F2, Key.f2),
            Map.entry(WindowsVirtualKey.VK_F3, Key.f3),
            Map.entry(WindowsVirtualKey.VK_F4, Key.f4),
            Map.entry(WindowsVirtualKey.VK_F5, Key.f5),
            Map.entry(WindowsVirtualKey.VK_F6, Key.f6),
            Map.entry(WindowsVirtualKey.VK_F7, Key.f7),
            Map.entry(WindowsVirtualKey.VK_F8, Key.f8),
            Map.entry(WindowsVirtualKey.VK_F9, Key.f9),
            Map.entry(WindowsVirtualKey.VK_F10, Key.f10),
            Map.entry(WindowsVirtualKey.VK_F11, Key.f11),
            Map.entry(WindowsVirtualKey.VK_F12, Key.f12),
            Map.entry(WindowsVirtualKey.VK_F13, Key.f13),
            Map.entry(WindowsVirtualKey.VK_F14, Key.f14),
            Map.entry(WindowsVirtualKey.VK_F15, Key.f15),
            Map.entry(WindowsVirtualKey.VK_F16, Key.f16),
            Map.entry(WindowsVirtualKey.VK_F17, Key.f17),
            Map.entry(WindowsVirtualKey.VK_F18, Key.f18),
            Map.entry(WindowsVirtualKey.VK_F19, Key.f19),
            Map.entry(WindowsVirtualKey.VK_F20, Key.f20),
            Map.entry(WindowsVirtualKey.VK_F21, Key.f21),
            Map.entry(WindowsVirtualKey.VK_F22, Key.f22),
            Map.entry(WindowsVirtualKey.VK_F23, Key.f23),
            Map.entry(WindowsVirtualKey.VK_F24, Key.f24),
            Map.entry(WindowsVirtualKey.VK_HELP, notImplementedKey),
            Map.entry(WindowsVirtualKey.VK_HOME, Key.home),
            Map.entry(WindowsVirtualKey.VK_INSERT, Key.insert),
            Map.entry(WindowsVirtualKey.VK_LAUNCH_APP1, notImplementedKey),
            Map.entry(WindowsVirtualKey.VK_LAUNCH_APP2, notImplementedKey),
            Map.entry(WindowsVirtualKey.VK_LAUNCH_MAIL, notImplementedKey),
            Map.entry(WindowsVirtualKey.VK_LAUNCH_MEDIA_SELECT, notImplementedKey),
            Map.entry(WindowsVirtualKey.VK_LCONTROL, Key.leftctrl),
            Map.entry(WindowsVirtualKey.VK_LEFT, Key.leftarrow),
            Map.entry(WindowsVirtualKey.VK_LMENU, Key.leftalt),
            Map.entry(WindowsVirtualKey.VK_LSHIFT, Key.leftshift),
            Map.entry(WindowsVirtualKey.VK_LWIN, Key.leftwin),
            Map.entry(WindowsVirtualKey.VK_MEDIA_NEXT_TRACK, notImplementedKey),
            Map.entry(WindowsVirtualKey.VK_MEDIA_PLAY_PAUSE, notImplementedKey),
            Map.entry(WindowsVirtualKey.VK_MEDIA_PREV_TRACK, notImplementedKey),
            Map.entry(WindowsVirtualKey.VK_MEDIA_STOP, notImplementedKey),
            Map.entry(WindowsVirtualKey.VK_NEXT, Key.pagedown),
            Map.entry(WindowsVirtualKey.VK_NUMPAD0, Key.numpad0),
            Map.entry(WindowsVirtualKey.VK_NUMPAD1, Key.numpad1),
            Map.entry(WindowsVirtualKey.VK_NUMPAD2, Key.numpad2),
            Map.entry(WindowsVirtualKey.VK_NUMPAD3, Key.numpad3),
            Map.entry(WindowsVirtualKey.VK_NUMPAD4, Key.numpad4),
            Map.entry(WindowsVirtualKey.VK_NUMPAD5, Key.numpad5),
            Map.entry(WindowsVirtualKey.VK_NUMPAD6, Key.numpad6),
            Map.entry(WindowsVirtualKey.VK_NUMPAD7, Key.numpad7),
            Map.entry(WindowsVirtualKey.VK_NUMPAD8, Key.numpad8),
            Map.entry(WindowsVirtualKey.VK_NUMPAD9, Key.numpad9),
            Map.entry(WindowsVirtualKey.VK_MULTIPLY, Key.numpadmultiply),
            Map.entry(WindowsVirtualKey.VK_ADD, Key.numpadadd),
            Map.entry(WindowsVirtualKey.VK_SUBTRACT, Key.numpadsubtract),
            Map.entry(WindowsVirtualKey.VK_DECIMAL, Key.numpaddecimal),
            Map.entry(WindowsVirtualKey.VK_DIVIDE, Key.numpaddivide),
            Map.entry(WindowsVirtualKey.VK_NUMLOCK, Key.numlock),
            Map.entry(WindowsVirtualKey.VK_PAUSE, Key.pause),
            Map.entry(WindowsVirtualKey.VK_PRIOR, Key.pageup),
            Map.entry(WindowsVirtualKey.VK_RCONTROL, Key.rightctrl),
            Map.entry(WindowsVirtualKey.VK_RETURN, Key.enter),
            Map.entry(WindowsVirtualKey.VK_RIGHT, Key.rightarrow),
            Map.entry(WindowsVirtualKey.VK_RMENU, Key.rightalt),
            Map.entry(WindowsVirtualKey.VK_RSHIFT, Key.rightshift),
            Map.entry(WindowsVirtualKey.VK_RWIN, Key.rightwin),
            Map.entry(WindowsVirtualKey.VK_SCROLL, Key.scrolllock),
            Map.entry(WindowsVirtualKey.VK_SHIFT, notImplementedKey),
            Map.entry(WindowsVirtualKey.VK_SLEEP, notImplementedKey),
            Map.entry(WindowsVirtualKey.VK_SNAPSHOT, Key.printscreen),
            Map.entry(WindowsVirtualKey.VK_TAB, Key.tab),
            Map.entry(WindowsVirtualKey.VK_UP, Key.uparrow),
            Map.entry(WindowsVirtualKey.VK_VOLUME_DOWN, notImplementedKey),
            Map.entry(WindowsVirtualKey.VK_VOLUME_MUTE, notImplementedKey),
            Map.entry(WindowsVirtualKey.VK_VOLUME_UP, notImplementedKey)
    );

    public static void main(String[] args)
            throws IOException, ParserConfigurationException, SAXException {
        List<String> keyboardLayoutIdentifiers = parseRootPage();
//        keyboardLayoutIdentifiers.removeIf(Predicate.not(Predicate.isEqual("00000412")));
        List<KeyboardLayout> keyboardLayouts = new ArrayList<>();
        Map<String, String> localeByIdentifier = new HashMap<>();
        for (String keyboardLayoutIdentifier : keyboardLayoutIdentifiers) {
            logger.info("Parsing keyboard layout page " + keyboardLayoutIdentifier);
            KeyboardLayout keyboardLayout =
                    parseKeyboardLayoutPage(keyboardLayoutIdentifier, localeByIdentifier);
            keyboardLayouts.add(keyboardLayout);
        }
        for (KeyboardLayout keyboardLayout : keyboardLayouts) {
            logger.info("Parsing keyboard layout XML for processing " + keyboardLayout);
            parseKeyboardLayoutXmlForProcessing(keyboardLayout, keyboardLayout.identifier());
        }
        fixKoreanKeyboardLayout(keyboardLayouts);
        addJapaneseJisKeyboardLayout(keyboardLayouts);
        addCustomKeyboardLayouts(keyboardLayouts);
        separateNumpadEnter(keyboardLayouts);
        checkShortNamedKeyboardLayoutsAreDistinct(keyboardLayouts);
        List<KeyboardLayout> macosKeyboardLayouts =
                CldrKeyboardParser.macosKeyboardLayouts(keyboardLayouts, localeByIdentifier);
        Gson gson = new GsonBuilder()
                .registerTypeAdapter(Key.class, new KeyboardLayout.KeySerializer())
                .create();
        for (Map.Entry<String, List<KeyboardLayout>> entry : Map.of(
                KeyboardLayout.windowsKeyboardLayoutsResource, keyboardLayouts,
                KeyboardLayout.macosKeyboardLayoutsResource, macosKeyboardLayouts).entrySet()) {
            String filePath = Paths.get("src", "main", "resources", entry.getKey()).toString();
            try (FileWriter writer = new FileWriter(filePath)) {
                gson.toJson(entry.getValue(), writer);
                logger.info("Save keyboard layouts: " + filePath);
            }
        }
    }

    private static List<String> parseRootPage() throws IOException {
        List<String> keyboardLayoutIdentifiers = new ArrayList<>();
        org.jsoup.nodes.Document document =
                Jsoup.connect("https://kbdlayout.info/").get();
        Elements links = document.select("tr td a:not([href^=/kbd])");
        for (org.jsoup.nodes.Element link : links) {
            String href = link.attr("href");
            keyboardLayoutIdentifiers.add(href.replaceAll("/", "").toUpperCase());
        }
        return keyboardLayoutIdentifiers;
    }

    /** The page lists each layout of its file: 00000409 and 00000804 are both on kbdus. */
    private static KeyboardLayout parseKeyboardLayoutPage(String keyboardLayoutIdentifier,
                                                          Map<String, String> localeByIdentifier)
            throws IOException {
        org.jsoup.nodes.Document document =
                Jsoup.connect("https://kbdlayout.info/" + keyboardLayoutIdentifier).get();
        String displayName = null;
        String driverName = null;
        boolean identifierRows = false;
        for (org.jsoup.nodes.Element th : document.select("th")) {
            if (th.text().equals("KLID")) {
                // 00000409 (en-US)
                String identifierAndLocale = th.nextElementSibling().text();
                identifierRows = identifierAndLocale.replaceFirst(" .*", "")
                                                    .equalsIgnoreCase(keyboardLayoutIdentifier);
                if (identifierRows)
                    localeByIdentifier.put(keyboardLayoutIdentifier,
                            identifierAndLocale.replaceFirst(".*\\((.*)\\)", "$1"));
            }
            if (identifierRows && th.text().equals("Layout Display Name")) {
                displayName = th.nextElementSibling().text();
            }
            if (identifierRows && th.text().equals("Layout File")) {
                driverName = th.nextElementSibling().text().toLowerCase().replaceFirst("\\.dll", "");
            }
        }
        if (displayName == null || driverName == null)
            throw new IllegalStateException();
        return new KeyboardLayout(keyboardLayoutIdentifier, displayName, driverName,
                keyboardLayoutShortNameByIdentifier.get(keyboardLayoutIdentifier), null, false,
                new ArrayList<>());
    }

    private static void parseKeyboardLayoutXmlForProcessing(
            KeyboardLayout keyboardLayout, String page)
            throws IOException, ParserConfigurationException, SAXException {
        String urlString = "https://kbdlayout.info/" + page + "/download/xml";
        URL url = URI.create(urlString).toURL();
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("GET");
        InputStream inputStream = conn.getInputStream();
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        DocumentBuilder builder = factory.newDocumentBuilder();
        Document doc = builder.parse(inputStream);
        doc.getDocumentElement().normalize();
        NodeList physicalKeysList = doc.getElementsByTagName("PhysicalKeys");
        Element physicalKeys = (Element) physicalKeysList.item(0);
        NodeList pkList = physicalKeys.getElementsByTagName("PK");
        List<WindowsVirtualKey> noTextVirtualKeys = new ArrayList<>();
        for (int i = 0; i < pkList.getLength(); i++) {
            Element pk = (Element) pkList.item(i);
            WindowsVirtualKey vk = WindowsVirtualKey.valueOf(pk.getAttribute("VK"));
            int sc = Integer.parseUnsignedInt(pk.getAttribute("SC"), 16);
            String name = pk.getAttribute("Name");
            log("Key: VK=" + vk + ", SC=" + Integer.toHexString(sc) + ", Name=" + name);
            NodeList children = pk.getChildNodes();
            boolean noText = children.getLength() == 0;
            Map<ModifierState, KeyText> keyTextByModifierState =
                    new EnumMap<>(ModifierState.class);
            String text = null;
            for (int j = 0; j < children.getLength(); j++) {
                Node child = children.item(j);
                if (child.getNodeType() == Node.ELEMENT_NODE && child.getNodeName().equals("Result")) {
                    Element result = (Element) child;
                    String virtualKeyNames = result.getAttribute("With");
                    log("  Result With: " +
                        (virtualKeyNames.isEmpty() ? "(none)" : virtualKeyNames));
                    Set<WindowsVirtualKey> virtualKeys = virtualKeyNames.isEmpty() ? Set.of() :
                            Arrays.stream(virtualKeyNames.split(" "))
                                  .map(WindowsVirtualKey::valueOf)
                                  .collect(Collectors.toSet());
                    ModifierState modifierState = modifierStateByVirtualKeys.get(virtualKeys);
                    Element deadKeyTableElement =
                            (Element) result.getElementsByTagName("DeadKeyTable").item(0);
                    if (deadKeyTableElement != null) {
                        Map<String, String> deadKeyTable = new LinkedHashMap<>();
                        putDeadKeyTable(deadKeyTableElement, "", deadKeyTable);
                        // The accent comes from the last blank: kbdgre2 has two blanks.
                        String accent = null;
                        for (Map.Entry<String, String> entry : deadKeyTable.entrySet())
                            if (entry.getKey().isBlank())
                                accent = entry.getValue();
                        if (accent != null && virtualKeys.isEmpty())
                            text = accent;
                        if (accent != null && modifierState != null)
                            keyTextByModifierState.put(modifierState,
                                    new KeyText(accent, deadKeyTable));
                    }
                    else {
                        String resultText = result.getAttribute("Text");
                        if (virtualKeys.isEmpty()) {
                            if (resultText.isEmpty())
                                noText = true;
                            text = resultText;
                        }
                        if (modifierState != null && !resultText.isBlank())
                            keyTextByModifierState.put(modifierState,
                                    new KeyText(resultText, null));
                        log("    Text=" + resultText + ", Codepoints=" +
                            result.getAttribute("TextCodepoints"));
                    }
                }
            }
            if (noText) {
                if (!vk.name().contains("_OEM_") && !vk.name().contains("_DBE_") &&
                    !vk.name().contains("_ABNT"))
                    noTextVirtualKeys.add(vk);
            }
            Key key = null;
            if (KbdlayoutinfoParser.noTextVirtualKeys.containsKey(vk)) {
                key = KbdlayoutinfoParser.noTextVirtualKeys.get(vk);
                if (key == notImplementedKey)
                    key = null;
            }
            else if (KbdlayoutinfoParser.keyboardLayoutIndependentWithTextVirtualKeys.containsKey(vk))
                key = KbdlayoutinfoParser.keyboardLayoutIndependentWithTextVirtualKeys.get(vk);
            else if (text != null)
                key = Key.ofCharacter(text);
            if (key != null)
                keyboardLayout.keys()
                              .add(new KeyboardLayout.KeyboardLayoutKey(sc, vk, key,
                                      keyTextByModifierState, name.isBlank() ? null : name));
        }
        noTextVirtualKeys.addAll(
                List.of(WindowsVirtualKey.VK_CONTROL, WindowsVirtualKey.VK_SHIFT));
//        log("noTextVirtualKeys = " + noTextVirtualKeys.stream().sorted(
//                Comparator.comparing(Enum::name)).distinct().toList());
//        log("keyboardLayout.keys() = " + keyboardLayout.keys());
        log(new GsonBuilder().create().toJson(keyboardLayout));
        inputStream.close();
        conn.disconnect();
    }

    private static void putDeadKeyTable(Element deadKeyTableElement, String textAfterDeadKey,
                                        Map<String, String> deadKeyTable) {
        NodeList children = deadKeyTableElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() != Node.ELEMENT_NODE || !child.getNodeName().equals("Result"))
                continue;
            Element result = (Element) child;
            String resultTextAfterDeadKey = textAfterDeadKey + result.getAttribute("With");
            Element resultDeadKeyTableElement =
                    (Element) result.getElementsByTagName("DeadKeyTable").item(0);
            if (resultDeadKeyTableElement == null)
                deadKeyTable.put(resultTextAfterDeadKey, result.getAttribute("Text"));
            else
                putDeadKeyTable(resultDeadKeyTableElement, resultTextAfterDeadKey, deadKeyTable);
        }
    }

    private static void addCustomKeyboardLayouts(List<KeyboardLayout> keyboardLayouts) {
        String usQwertyCharacterKeys = """
                `1234567890-=
                qwertyuiop[]
                asdfghjkl;'\\
                zxcvbnm,./
                """.replaceAll("\\s", "");
        String usHalmakCharacterKeys = """
                `1234567890-=
                wlrbz;qudj[]
                shnt,.aeoi'\\
                fmvc/gpxky
                """.replaceAll("\\s", "");
        KeyboardLayout usQwertyLayout = keyboardLayouts.stream()
                                                       .filter(keyboardLayout -> "us-qwerty".equals(
                                                               keyboardLayout.shortName()))
                                                       .findFirst()
                                                       .orElseThrow();
        List<KeyboardLayout.KeyboardLayoutKey> usHalmakKeys = new ArrayList<>();
        for (KeyboardLayout.KeyboardLayoutKey usQwertyKey : usQwertyLayout.keys()) {
            if (usQwertyKey.key().character() == null) {
                usHalmakKeys.add(usQwertyKey);
                continue;
            }
            int characterKeyIndex = usQwertyCharacterKeys.indexOf(usQwertyKey.key().character());
            if (characterKeyIndex == -1) {
                usHalmakKeys.add(usQwertyKey);
                continue;
            }
            String usHalmakKeyCharacter = "" + usHalmakCharacterKeys.charAt(characterKeyIndex);
            KeyboardLayout.KeyboardLayoutKey sameCharacterUsQwertyKey =
                    usQwertyLayout.keys()
                                  .stream()
                                  .filter(keyboardLayoutKey -> usHalmakKeyCharacter.equals(
                                          keyboardLayoutKey.key()
                                                           .character()))
                                  .findFirst()
                                  .orElseThrow();
            KeyboardLayout.KeyboardLayoutKey usHalmakKey = new KeyboardLayout.KeyboardLayoutKey(
                    usQwertyKey.scanCode(),
                    sameCharacterUsQwertyKey.virtualKey(),
                    sameCharacterUsQwertyKey.key(),
                    sameCharacterUsQwertyKey.keyTextByModifierState(),
                    sameCharacterUsQwertyKey.name()
            );
            usHalmakKeys.add(usHalmakKey);
        }
        keyboardLayouts.add(
                new KeyboardLayout(null, null, null, "us-halmak", null, false, usHalmakKeys));
    }

    private static void addJapaneseJisKeyboardLayout(List<KeyboardLayout> keyboardLayouts)
            throws IOException, ParserConfigurationException, SAXException {
        // A JIS keyboard (keyboard type 7) uses kbd106, not the kbdjpn that
        // https://kbdlayout.info/00000411 redirects to, which is for a 101-key keyboard.
        KeyboardLayout japaneseKeyboardLayout =
                keyboardLayouts.stream()
                               .filter(keyboardLayout -> keyboardLayout.identifier()
                                                                       .equals("00000411"))
                               .findFirst()
                               .orElseThrow();
        KeyboardLayout jisKeyboardLayout =
                new KeyboardLayout(japaneseKeyboardLayout.identifier(),
                        japaneseKeyboardLayout.displayName(), "kbd106", "jp-kana-jis", 7, false,
                        new ArrayList<>());
        parseKeyboardLayoutXmlForProcessing(jisKeyboardLayout, "kbd106");
        keyboardLayouts.add(jisKeyboardLayout);
    }

    private static void checkShortNamedKeyboardLayoutsAreDistinct(
            List<KeyboardLayout> keyboardLayouts) {
        Map<List<String>, Set<String>> shortNamesByKeys = new HashMap<>();
        for (KeyboardLayout keyboardLayout : keyboardLayouts) {
            if (keyboardLayout.shortName() == null)
                continue;
            List<String> keys = keyboardLayout.keys()
                                              .stream()
                                              .map(key -> key.scanCode() + " " +
                                                          key.virtualKey() + " " +
                                                          key.key())
                                              .sorted()
                                              .toList();
            shortNamesByKeys.computeIfAbsent(keys, sameKeys -> new HashSet<>())
                            .add(keyboardLayout.shortName());
        }
        for (Set<String> shortNames : shortNamesByKeys.values()) {
            if (shortNames.size() > 1 &&
                !keyboardLayoutShortNamesWithSameKeys.contains(shortNames))
                throw new IllegalStateException(
                        "Keyboard layouts have the same keys: " + shortNames);
        }
    }

    private static void fixKoreanKeyboardLayout(List<KeyboardLayout> keyboardLayouts) {
        // https://kbdlayout.info/00000412/download/xml is missing RMENU.
        KeyboardLayout koreanKeyboardLayout =
                keyboardLayouts.stream()
                               .filter(keyboardLayout -> keyboardLayout.identifier()
                                                                       .equals("00000412"))
                               .findFirst()
                               .orElseThrow();
        koreanKeyboardLayout.keys()
                            .add(new KeyboardLayout.KeyboardLayoutKey(57400,
                                    WindowsVirtualKey.VK_RMENU, Key.rightalt, Map.of(),
                                    "Right Alt"));
    }

    private static void separateNumpadEnter(List<KeyboardLayout> keyboardLayouts) {
        // The numpad enter is VK_RETURN too: only its scan code tells it apart.
        for (KeyboardLayout keyboardLayout : keyboardLayouts) {
            keyboardLayout.keys().replaceAll(key -> key.scanCode() != 0xE01C ? key :
                    new KeyboardLayout.KeyboardLayoutKey(key.scanCode(), key.virtualKey(),
                            Key.numpadenter, key.keyTextByModifierState(), key.name()));
        }
    }

    private static void log(String string) {
        System.out.println(string);
    }

}
