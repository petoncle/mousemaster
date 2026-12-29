package mousemaster.platform.macos;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.PointerByReference;
import mousemaster.ocr.CaptureCorpus;
import mousemaster.ocr.CaptureCorpus.LogicalScreen;
import mousemaster.ocr.TextRecognizer.Word;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;

import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Writes the held-out screens of the apps of macOS under src/test/resources/vision. With
 * development as the first argument, it writes the screens of other apps for the development of
 * the recognizer. Each app is started in each language, on each screen. The words are the texts
 * of the accessibility tree of the app that are the same before and after the capture and have
 * ink.
 */
public class CaptureAppCorpus {

    private record App(String name, String bundle, List<String> urls) {
    }

    private static final Duration settleDuration = Duration.ofMillis(5000),
            quitDuration = Duration.ofMillis(1000),
            windowMoveSettleDuration = Duration.ofMillis(1500);
    private static final int maxDepth = 40;
    /** In points from the top left corner of the visible rectangle of the screen. */
    private static final int windowLeft = 20, windowTop = 10;
    /** The title of the Apple menu, which shows a logo. */
    private static final String appleMenuTitle = "Apple";

    private static final List<String> languages = List.of("en", "fr", "it", "de", "es", "pt-BR",
            "vi", "tr", "id", "cs", "da", "nl", "nb", "ms", "pl", "ro", "sv", "ru", "uk",
            "zh-Hans", "zh-Hant", "zh-HK", "ja", "ko", "ar", "th");

    private static final List<App> heldOutApps = List.of(
            new App("settings", "com.apple.systempreferences", List.of(
                    "x-apple.systempreferences:com.apple.systempreferences.GeneralSettings",
                    "x-apple.systempreferences:com.apple.Keyboard-Settings.extension",
                    "x-apple.systempreferences:com.apple.Appearance-Settings.extension")),
            new App("calendar", "com.apple.iCal", List.of()),
            new App("activitymonitor", "com.apple.ActivityMonitor", List.of()),
            new App("diskutility", "com.apple.DiskUtility", List.of()),
            new App("textedit", "com.apple.TextEdit", List.of()),
            new App("fontbook", "com.apple.FontBook", List.of()),
            new App("systeminformation", "com.apple.SystemProfiler", List.of()),
            new App("clock", "com.apple.clock", List.of()),
            new App("reminders", "com.apple.reminders", List.of()));

    /** Other apps for the development of the recognizer: the held-out apps are only for its
     *  score. */
    private static final List<App> developmentApps = List.of(
            new App("dictionary", "com.apple.Dictionary", List.of()),
            new App("automator", "com.apple.Automator", List.of()),
            new App("grapher", "com.apple.grapher", List.of()),
            new App("audiomidisetup", "com.apple.audio.AudioMIDISetup", List.of()),
            new App("colorsync", "com.apple.ColorSyncUtility", List.of()),
            new App("stickies", "com.apple.Stickies", List.of()));

    private static final ApplicationServices applicationServices = ApplicationServices.INSTANCE;
    private static final CoreFoundation coreFoundation = CoreFoundation.INSTANCE;
    private static final Pointer systemWide = applicationServices.AXUIElementCreateSystemWide();

    private static final Pointer windowsAttribute = MacosAccessibility.string("AXWindows");
    private static final Pointer menuBarAttribute = MacosAccessibility.string("AXMenuBar");
    private static final Pointer childrenAttribute = MacosAccessibility.string("AXChildren");
    private static final Pointer roleAttribute = MacosAccessibility.string("AXRole");
    private static final Pointer valueAttribute = MacosAccessibility.string("AXValue");
    private static final Pointer titleAttribute = MacosAccessibility.string("AXTitle");
    private static final Pointer placeholderAttribute =
            MacosAccessibility.string("AXPlaceholderValue");
    private static final Pointer positionAttribute = MacosAccessibility.string("AXPosition");
    private static final Pointer sizeAttribute = MacosAccessibility.string("AXSize");
    private static final Pointer parentAttribute = MacosAccessibility.string("AXParent");
    private static final Pointer boundsForRangeAttribute =
            MacosAccessibility.string("AXBoundsForRange");

    private static final Set<String> valueRoles = Set.of("AXStaticText", "AXTextField",
            "AXTextArea", "AXComboBox", "AXPopUpButton");
    private static final Set<String> titleRoles = Set.of("AXButton", "AXMenuButton",
            "AXCheckBox", "AXRadioButton", "AXMenuBarItem", "AXDisclosureTriangle", "AXTab",
            "AXHeading", "AXLink");
    /** The roles that clip what they hold to their frame. */
    private static final Set<String> clipRoles = Set.of("AXScrollArea", "AXWindow",
            "AXMenuBar", "AXSplitGroup", "AXTable", "AXOutline", "AXList");

    /** The arguments, after development if it is first, keep the languages and the apps that
     *  they name. */
    public static void main(String[] args) throws Exception {
        Path directory = Path.of("src/test/resources/vision");
        if (!Files.isDirectory(directory))
            throw new IllegalStateException("run from the project root: " + directory);
        boolean development = args.length > 0 && args[0].equals("development");
        List<String> filters = List.of(args).subList(development ? 1 : 0, args.length);
        List<String> languageFilters = filters.stream().filter(languages::contains).toList();
        List<String> appFilters =
                filters.stream().filter(filter -> !languages.contains(filter)).toList();
        List<LogicalScreen> screens = CaptureCorpus.macosScreens();
        CaptureCorpus.clearMacosScreens(screens);
        for (String language : languages) {
            if (!languageFilters.isEmpty() && !languageFilters.contains(language))
                continue;
            for (App app : development ? developmentApps : heldOutApps) {
                if (!appFilters.isEmpty() && !appFilters.contains(app.name()))
                    continue;
                for (int screenIndex = 0; screenIndex < screens.size(); screenIndex++) {
                    String name = (development ? "development" : "heldout") + "-macos-app-" +
                                  language + "-" + app.name() + "-" +
                                  screens.get(screenIndex).scale() + "x";
                    try {
                        int processId = launch(app, language);
                        for (int index = 0; index < Math.max(1, app.urls().size()); index++) {
                            if (index < app.urls().size()) {
                                CaptureCorpus.run("open", app.urls().get(index));
                                Thread.sleep(settleDuration.dividedBy(2));
                            }
                            moveFirstWindow(processId, screens.get(screenIndex));
                            CaptureCorpus.showOnly(processId);
                            Thread.sleep(windowMoveSettleDuration);
                            capture(directory, name + "-" + index, processId, screens,
                                    screenIndex);
                        }
                    }
                    catch (Exception e) {
                        System.out.printf("%-48s failed: %s%n", name, e);
                    }
                    finally {
                        CaptureCorpus.run("osascript", "-e",
                                "quit app id \"" + app.bundle() + "\"");
                        Thread.sleep(quitDuration);
                    }
                }
            }
        }
    }

    private static int launch(App app, String language) throws Exception {
        CaptureCorpus.run("osascript", "-e", "quit app id \"" + app.bundle() + "\"");
        Thread.sleep(quitDuration);
        CaptureCorpus.run("open", "-n", "-b", app.bundle(), "--args", "-AppleLanguages",
                "(" + language + ")");
        Thread.sleep(settleDuration);
        String processId = CaptureCorpus.run("osascript", "-l", "JavaScript", "-e",
                "ObjC.import('AppKit'); $.NSRunningApplication" +
                ".runningApplicationsWithBundleIdentifier('" + app.bundle() + "')" +
                ".firstObject.processIdentifier").strip();
        return Integer.parseInt(processId);
    }

    private static void moveFirstWindow(int processId, LogicalScreen screen) {
        Pointer application = applicationServices.AXUIElementCreateApplication(processId);
        Pointer windows = MacosAccessibility.copy(application, windowsAttribute);
        try {
            if (windows == null || coreFoundation.CFArrayGetCount(windows) == 0)
                throw new IllegalStateException("the app has no window");
            Pointer position = applicationServices.AXValueCreate(ApplicationServices.cgPointType,
                    new double[]{screen.visibleRectangle().x() + windowLeft,
                            screen.visibleRectangle().y() + windowTop});
            applicationServices.AXUIElementSetAttributeValue(
                    coreFoundation.CFArrayGetValueAtIndex(windows, 0), positionAttribute,
                    position);
            coreFoundation.CFRelease(position);
        }
        finally {
            if (windows != null)
                coreFoundation.CFRelease(windows);
            coreFoundation.CFRelease(application);
        }
    }

    private static void capture(Path directory, String name, int processId,
                                List<LogicalScreen> screens, int screenIndex) throws Exception {
        LogicalScreen screen = screens.get(screenIndex);
        List<Word> wordsBeforeCapture = words(processId, screen);
        Path file = Files.createTempFile("screen", ".png");
        BufferedImage image = CaptureCorpus.captureMacosScreen(file, screens.size(), screenIndex);
        Set<Word> wordsAfterCapture = new HashSet<>(words(processId, screen));
        List<Word> stableWords = wordsBeforeCapture.stream()
                                                   .filter(wordsAfterCapture::contains)
                                                   .distinct()
                                                   .toList();
        List<Word> keptWords =
                stableWords.stream()
                           .filter(word -> CaptureCorpus.inked(word.rectangle(), image))
                           .toList();
        Files.move(file, directory.resolve(name + ".png"), StandardCopyOption.REPLACE_EXISTING);
        CaptureCorpus.writeWords(directory.resolve(name + "-words.tsv"), keptWords);
        System.out.printf("%-48s %4d rows, %3d changed, %3d without ink%n", name,
                keptWords.size(), wordsBeforeCapture.size() - stableWords.size(),
                stableWords.size() - keptWords.size());
    }

    /** The words of the windows and the menu bar of the app, in pixels of the capture of the
     *  screen. */
    private static List<Word> words(int processId, LogicalScreen screen) {
        List<Word> words = new ArrayList<>();
        Pointer application = applicationServices.AXUIElementCreateApplication(processId);
        try {
            Pointer windows = MacosAccessibility.copy(application, windowsAttribute);
            if (windows != null) {
                try {
                    for (long index = 0; index < coreFoundation.CFArrayGetCount(windows); index++)
                        collect(coreFoundation.CFArrayGetValueAtIndex(windows, index), 0, null,
                                processId, screen, words);
                }
                finally {
                    coreFoundation.CFRelease(windows);
                }
            }
            Pointer menuBar = MacosAccessibility.copy(application, menuBarAttribute);
            if (menuBar != null) {
                try {
                    collect(menuBar, 0, null, processId, screen, words);
                }
                finally {
                    coreFoundation.CFRelease(menuBar);
                }
            }
        }
        finally {
            coreFoundation.CFRelease(application);
        }
        return words;
    }

    private static void collect(Pointer element, int depth, Rectangle clip, int processId,
                                LogicalScreen screen, List<Word> words) {
        if (depth > maxDepth)
            return;
        String role = Objects.requireNonNullElse(text(element, roleAttribute), "");
        if (role.equals("AXMenu"))
            return;
        Rectangle frame = frame(element, screen);
        if (frame != null && clipRoles.contains(role))
            clip = clip == null ? frame : clip.intersection(frame);
        Pointer children = MacosAccessibility.copy(element, childrenAttribute);
        long childCount = children == null ? 0 : coreFoundation.CFArrayGetCount(children);
        String text = valueRoles.contains(role) ? text(element, valueAttribute) :
                titleRoles.contains(role) && (childCount == 0 || role.equals("AXMenuBarItem")) ?
                        text(element, titleAttribute) : null;
        if (text != null && text.isBlank() && role.equals("AXTextField"))
            text = text(element, placeholderAttribute);
        if (text != null && !text.isBlank() && !text.equals(appleMenuTitle) && frame != null &&
            !frame.isEmpty() && clip != null)
            words.addAll(elementWords(element, text, frame, clip, processId, screen));
        try {
            for (long index = 0; index < childCount; index++)
                collect(coreFoundation.CFArrayGetValueAtIndex(children, index), depth + 1, clip,
                        processId, screen, words);
        }
        finally {
            if (children != null)
                coreFoundation.CFRelease(children);
        }
    }

    /**
     * The words of the text, or the whole text as one word when the element gives no word
     * rectangles. A word outside the frame is one that a label shortens with an ellipsis.
     */
    private static List<Word> elementWords(Pointer element, String text, Rectangle frame,
                                           Rectangle clip, int processId, LogicalScreen screen) {
        Rectangle visibleRectangle = clip.intersection(frame);
        int scale = screen.scale();
        Rectangle allowedRectangle = new Rectangle(visibleRectangle.x() - scale,
                visibleRectangle.y() - scale, visibleRectangle.width() + 2 * scale,
                visibleRectangle.height() + 2 * scale);
        String[] wordTexts = text.strip().split("\\s+");
        List<Word> words = new ArrayList<>();
        int index = 0;
        for (String wordText : wordTexts) {
            index = text.indexOf(wordText, index);
            Rectangle wordRectangle = rangeRectangle(element, index, wordText.length(), screen);
            index += wordText.length();
            if (wordRectangle == null || wordRectangle.isEmpty())
                return allowedRectangle.contains(frame) &&
                       onTop(element, frame, processId, screen) ?
                        List.of(new Word(String.join(" ", wordTexts), frame, List.of())) :
                        List.of();
            if (allowedRectangle.contains(wordRectangle) &&
                onTop(element, wordRectangle, processId, screen))
                words.add(new Word(wordText, wordRectangle, List.of()));
        }
        return words;
    }

    /** Whether the element at the center of the rectangle is the element, one inside it, or one
     *  that holds it. */
    private static boolean onTop(Pointer element, Rectangle rectangle, int processId,
                                 LogicalScreen screen) {
        PointerByReference hit = new PointerByReference();
        Point center = rectangle.center();
        if (applicationServices.AXUIElementCopyElementAtPosition(systemWide,
                (float) (screen.rectangle().x() + center.x() / screen.scale()),
                (float) (screen.rectangle().y() + center.y() / screen.scale()), hit) != 0)
            return false;
        try {
            int[] hitProcessId = new int[1];
            applicationServices.AXUIElementGetPid(hit.getValue(), hitProcessId);
            return hitProcessId[0] == processId &&
                   (coreFoundation.CFEqual(hit.getValue(), element) ||
                    holds(element, hit.getValue()) || holds(hit.getValue(), element));
        }
        finally {
            coreFoundation.CFRelease(hit.getValue());
        }
    }

    private static boolean holds(Pointer holder, Pointer element) {
        Pointer current = MacosAccessibility.copy(element, parentAttribute);
        for (int depth = 0; current != null && depth < maxDepth; depth++) {
            if (coreFoundation.CFEqual(current, holder)) {
                coreFoundation.CFRelease(current);
                return true;
            }
            Pointer parent = MacosAccessibility.copy(current, parentAttribute);
            coreFoundation.CFRelease(current);
            current = parent;
        }
        if (current != null)
            coreFoundation.CFRelease(current);
        return false;
    }

    private static Rectangle rangeRectangle(Pointer element, int location, int length,
                                            LogicalScreen screen) {
        Pointer range = applicationServices.AXValueCreate(ApplicationServices.cfRangeType,
                new long[]{location, length});
        PointerByReference value = new PointerByReference();
        try {
            if (applicationServices.AXUIElementCopyParameterizedAttributeValue(element,
                    boundsForRangeAttribute, range, value) != 0)
                return null;
            double[] components = new double[4];
            boolean hasRectangle = applicationServices.AXValueGetValue(value.getValue(),
                    ApplicationServices.cgRectType, components);
            coreFoundation.CFRelease(value.getValue());
            return hasRectangle ? CaptureCorpus.pixelRectangle(
                    components[0] - screen.rectangle().x(), components[1] - screen.rectangle().y(),
                    components[2], components[3], screen.scale()) : null;
        }
        finally {
            coreFoundation.CFRelease(range);
        }
    }

    private static Rectangle frame(Pointer element, LogicalScreen screen) {
        double[] position = MacosAccessibility.value(element, positionAttribute,
                ApplicationServices.cgPointType);
        double[] size = MacosAccessibility.value(element, sizeAttribute,
                ApplicationServices.cgSizeType);
        return position == null || size == null ? null : CaptureCorpus.pixelRectangle(
                position[0] - screen.rectangle().x(), position[1] - screen.rectangle().y(),
                size[0], size[1], screen.scale());
    }

    /** The text of the attribute, or null when it has none or it is not a string. */
    private static String text(Pointer element, Pointer attribute) {
        Pointer value = MacosAccessibility.copy(element, attribute);
        if (value == null)
            return null;
        try {
            if (coreFoundation.CFGetTypeID(value) != coreFoundation.CFStringGetTypeID())
                return null;
            byte[] buffer = new byte[(int) coreFoundation.CFStringGetLength(value) * 4 + 1];
            return coreFoundation.CFStringGetCString(value, buffer, buffer.length,
                    CoreFoundation.utf8Encoding) ? Native.toString(buffer, StandardCharsets.UTF_8) :
                    null;
        }
        finally {
            coreFoundation.CFRelease(value);
        }
    }

}
