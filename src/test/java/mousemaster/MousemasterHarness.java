package mousemaster;

import mousemaster.animation.AnimationPlayer;
import mousemaster.combo.ComboWatcher;
import mousemaster.command.Command;
import mousemaster.command.CommandRunner;
import mousemaster.hint.HintManager;
import mousemaster.hint.HintMesh;
import mousemaster.hint.HintRectangles;
import mousemaster.hint.WheelNudge;
import mousemaster.indicator.IndicatorConfiguration;
import mousemaster.indicator.IndicatorManager;
import mousemaster.indicator.IndicatorPosition;
import mousemaster.indicator.IndicatorSnapshot;
import mousemaster.indicator.LayerAnchor;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyEvent;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.keyboard.KeyboardManager;
import mousemaster.macro.MacroPlayer;
import mousemaster.macro.ResolvedKeyMacroMove;
import mousemaster.macro.ResolvedMacroMove;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeController;
import mousemaster.mouse.MouseManager;
import mousemaster.mouse.MousePositionListener;
import mousemaster.ocr.OcrEngine;
import mousemaster.ocr.OcrUnit;
import mousemaster.ocr.RecognizedText;
import mousemaster.ocr.TextBlock;
import mousemaster.ocr.TextRecognizer;
import mousemaster.ocr.TextRecognizer.Word;
import mousemaster.platform.ActiveAppFinder;
import mousemaster.platform.App;
import mousemaster.platform.Console;
import mousemaster.platform.DesktopCapture;
import mousemaster.platform.DesktopChanges;
import mousemaster.platform.KeyboardController;
import mousemaster.platform.MouseController;
import mousemaster.platform.Overlay;
import mousemaster.platform.Platform;
import mousemaster.platform.UiAutomation;
import mousemaster.platform.UiAutomation.UiElement;
import mousemaster.screen.Area;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import mousemaster.vision.Vision;
import mousemaster.zoom.ZoomManager;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Runs keys through the loop of Mousemaster, in turns of 16 ms or 1 ms, on a platform whose text
 * recognizer always recognizes the same blocks. It keeps the key events that mousemaster did
 * not eat, and the commands that ran, except the noops and the macro commands: the commands of a
 * macro are kept when they run.
 */
class MousemasterHarness {

    static final int columnWidth = 10;
    static final int lineHeight = 20;
    private static final Rectangle screenRectangle = new Rectangle(0, 0, 1920, 1080);

    private final List<Command> ranCommands = new ArrayList<>();
    private final List<KeyEvent> passedKeyEvents = new ArrayList<>();
    private final List<ResolvedMacroMove> sentMacroMoves = new ArrayList<>();
    private final List<Key> appKeyPresses = new ArrayList<>();
    private int leftReleaseCount;
    private final List<Point> leftButtonPoints = new ArrayList<>();
    private final Set<Key> appPressedKeys = new HashSet<>();
    private final List<Set<Key>> leftButtonAppPressedKeys = new ArrayList<>();
    private final List<Point> mousePoints = new ArrayList<>();
    private int detectionCount;
    private List<UiElement> uiAutomationElements = List.of();
    private int uiAutomationQueryCount;
    private int synchronousCaptureCount;
    private int asynchronousCaptureCount;
    private boolean capturesFail;
    private boolean areaCapturesFail;
    private boolean bandCapturesFail;
    private boolean scansFail;
    private Duration scanDuration = Duration.ZERO;
    private final List<SlowScan> slowScans = new ArrayList<>();
    private Duration captureDuration = Duration.ZERO;
    private Duration turnDuration = Duration.ofMillis(16);
    private final List<SlowCapture> slowCaptures = new ArrayList<>();
    private Duration keyEventsForOsDelay = Duration.ZERO;
    private final List<KeyEvent> pendingKeyEventsForOs = new ArrayList<>();
    private Duration appDrawDelay = Duration.ZERO;
    private final List<AppDraw> pendingAppDraws = new ArrayList<>();
    private Duration minButtonHoldDuration = Duration.ZERO;
    private Instant leftPressTime;
    private boolean leftPressing;
    private boolean leftPressLost;

    /** A scan that the hint manager sees end once the harness reaches its end time. */
    private record SlowScan(Instant endTime, Future<List<UiElement>> elements,
                            CompletableFuture<List<UiElement>> endedElements) {
    }

    private record AppDraw(Instant time, TextBlock block) {
    }

    /** A capture in the background that the hint manager sees end at its end time. */
    private record SlowCapture(Instant endTime, DesktopCapture desktopCapture,
                               CompletableFuture<DesktopCapture> endedCapture) {
    }
    private boolean scrollUnitIsPixel;
    private boolean cutLinesRead;
    private boolean barsInPageBlock;
    private List<String> pageTopBarLines = List.of();
    private List<String> pageLines;
    private List<String> pageBottomBarLines = List.of();
    private double pageNotchPixelCount;
    private boolean pageWholeNotches;
    private int pageOffset;
    private int pageLeftOffset;
    private int keptUnitCount;
    private final List<Integer> wheelUnitCounts = new ArrayList<>();
    private final List<Integer> horizontalWheelUnitCounts = new ArrayList<>();
    private Instant now = Instant.parse("2026-01-01T00:00:00Z");
    private static final Duration keyRepeatDelay = Duration.ofMillis(500);
    private static final Duration keyRepeatInterval = Duration.ofMillis(100);
    private List<TextBlock> blocks;
    private FakeTextApp app;
    private List<String> delayedAppCopies;
    private Rectangle activeWindowRectangle = screenRectangle;
    private List<Rectangle> activeWindowPopupRectangles = List.of();
    private long activeWindowId = 1;
    private double activeWindowCornerRadius;
    private Duration caretFlashTime = Duration.ZERO;
    private boolean osThemeDark;
    private String clipboardText = "";
    private int mouseX = screenRectangle.width() / 2;
    private int mouseY = screenRectangle.height() / 2;
    private int notifiedMouseX = mouseX;
    private int notifiedMouseY = mouseY;
    private final Path configurationPath;
    private final Mousemaster mousemaster;
    private boolean platformResetFails;
    private KeyboardManager keyboardManager;
    private HintManager hintManager;
    private MouseManager mouseManager;
    private IndicatorManager indicatorManager;
    private final List<IndicatorConfiguration> drawnIndicators = new ArrayList<>();
    private final List<HintMesh> shownHintMeshes = new ArrayList<>();
    private Map<Area, List<Rectangle>> drawnRectanglesByArea = Map.of();
    private final List<IndicatorConfiguration> indicatorsAtTextScans = new ArrayList<>();
    private final List<OcrEngine> ocrEngines = new ArrayList<>();
    private final DesktopChanges desktopChanges = new DesktopChanges();
    private ZoomManager zoomManager;
    private MacroPlayer macroPlayer;
    private List<MousePositionListener> mousePositionListeners = List.of();

    MousemasterHarness(Path configurationPath, List<TextBlock> blocks) throws IOException {
        this.blocks = blocks;
        this.configurationPath = configurationPath;
        MousemasterApplication.tempDirectory =
                System.getProperty("java.io.tmpdir") + "/mousemaster-harness";
        mousemaster = new Mousemaster(configurationPath, platform(), false, true);
    }

    /**
     * The lines of a block whose top left corner is at x and y. Each character has a cell
     * of 10 by 20 pixels, a wide character has two, and a space has a cell with no character.
     */
    /** A configuration file with these lines, deleted when the JVM of the tests ends. */
    static Path configurationFile(Iterable<? extends CharSequence> lines) throws IOException {
        Path configurationPath = Files.createTempFile("mousemaster", ".properties");
        configurationPath.toFile().deleteOnExit();
        Files.write(configurationPath, lines);
        return configurationPath;
    }

    static Path configurationFile(String text) throws IOException {
        return configurationFile(List.of(text));
    }

    /** As a save of the configuration file, which the file watcher sees. */
    void reloadConfiguration(String configuration) throws IOException {
        Files.writeString(configurationPath, configuration);
        try {
            Method tryLoadConfiguration =
                    Mousemaster.class.getDeclaredMethod("tryLoadConfiguration", boolean.class);
            tryLoadConfiguration.setAccessible(true);
            tryLoadConfiguration.invoke(mousemaster, true);
        }
        catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The next load of a configuration fails after its parse, as a bug would make it. */
    void failNextPlatformReset() {
        platformResetFails = true;
    }

    static TextBlock block(int x, int y, String... lines) {
        List<List<Word>> words = new ArrayList<>();
        for (int lineIndex = 0; lineIndex < lines.length; lineIndex++) {
            List<Word> lineWords = new ArrayList<>();
            StringBuilder text = new StringBuilder();
            List<Rectangle> characterRectangles = new ArrayList<>();
            int characterX = x;
            for (int codePoint : (lines[lineIndex] + " ").codePoints().toArray()) {
                int width = (Character.isIdeographic(codePoint) ? 2 : 1) * columnWidth;
                if (codePoint != ' ') {
                    text.appendCodePoint(codePoint);
                    characterRectangles.add(new Rectangle(characterX,
                            y + lineIndex * lineHeight, width, lineHeight));
                }
                else if (!text.isEmpty()) {
                    lineWords.add(new Word(text.toString(),
                            Rectangle.union(characterRectangles), characterRectangles));
                    text = new StringBuilder();
                    characterRectangles = new ArrayList<>();
                }
                characterX += width;
            }
            words.add(lineWords);
        }
        return new TextBlock(words);
    }

    /**
     * A token is +key, -key, a bare key for a tap, or wait-N to wait N milliseconds, as a combo
     * waits, so that a digit is a key. Each key token takes one turn.
     */
    void keys(String keys) {
        for (String token : keys.trim().split("\\s+")) {
            if (token.matches("wait-\\d+")) {
                Instant end = now.plusMillis(Integer.parseInt(token.substring("wait-".length())));
                while (now.isBefore(end))
                    turn(List.of());
                continue;
            }
            boolean press = !token.startsWith("-");
            boolean tap = !token.startsWith("+") && !token.startsWith("-");
            Key key = Key.ofName(tap ? token : token.substring(1));
            List<KeyEvent> keyEvents = new ArrayList<>();
            keyEvents.add(press ? new KeyEvent.PressKeyEvent(now, key) :
                    new KeyEvent.ReleaseKeyEvent(now, key));
            if (tap)
                keyEvents.add(new KeyEvent.ReleaseKeyEvent(now, key));
            turn(keyEvents);
        }
    }

    /** The OS keeps the mouse on the screen. */
    void moveMouse(int x, int y) {
        mouseX = Math.clamp(x, 0, screenRectangle.width() - 1);
        mouseY = Math.clamp(y, 0, screenRectangle.height() - 1);
    }

    void moveMouse(Point point) {
        moveMouse((int) point.x(), (int) point.y());
    }

    /**
     * A text field at the top left that takes the left presses and releases and the keys. Its
     * cut and its copy write the clipboard as another app does.
     */
    void showApp(List<String> lines) {
        app = new FakeTextApp(lines, (KeyboardLayout) field(mousemaster, "activeKeyboardLayout"));
        setBlocks(List.of(app.block()));
    }

    /** A copy of the app waits until sendLastAppCopyToClipboard, as in the clipboard watcher. */
    List<String> delayAppCopies() {
        delayedAppCopies = new ArrayList<>();
        return delayedAppCopies;
    }

    void sendLastAppCopyToClipboard() {
        setClipboardText(delayedAppCopies.getLast());
        delayedAppCopies.clear();
    }

    List<String> appLines() {
        return app.lines();
    }

    void setAppShiftClickPutsTheCaretAtTheStart(boolean shiftClickPutsTheCaretAtTheStart) {
        app.setShiftClickPutsTheCaretAtTheStart(shiftClickPutsTheCaretAtTheStart);
    }

    void setAppLineStartSelectsTheLineAboveFromAnEmptyLastLine(
            boolean lineStartSelectsTheLineAboveFromAnEmptyLastLine) {
        app.setLineStartSelectsTheLineAboveFromAnEmptyLastLine(
                lineStartSelectsTheLineAboveFromAnEmptyLastLine);
    }

    String appSelection() {
        return app.selection();
    }

    private void sendKeyEventForOsInOrder(Key key, boolean press) {
        pendingKeyEventsForOs.add(press ? new KeyEvent.PressKeyEvent(now, key) :
                new KeyEvent.ReleaseKeyEvent(now, key));
        sendDueKeyEventsToApp();
    }

    private void sendDueKeyEventsToApp() {
        while (!pendingKeyEventsForOs.isEmpty() &&
               !now.isBefore(pendingKeyEventsForOs.getFirst().time().plus(keyEventsForOsDelay))) {
            KeyEvent keyEvent = pendingKeyEventsForOs.removeFirst();
            keyReachedApp(keyEvent.key(), keyEvent.isPress());
        }
    }

    private void keyReachedApp(Key key, boolean press) {
        if (press) {
            appPressedKeys.add(key);
            appKeyPresses.add(key);
        }
        else
            appPressedKeys.remove(key);
        if (app == null)
            return;
        String copiedText = app.key(key, press, clipboardText);
        if (copiedText != null) {
            if (delayedAppCopies == null)
                setClipboardText(copiedText);
            else
                delayedAppCopies.add(copiedText);
        }
        pendingAppDraws.add(new AppDraw(now.plus(appDrawDelay), app.block()));
        showDueAppDraws();
    }

    private void showDueAppDraws() {
        while (!pendingAppDraws.isEmpty() && !now.isBefore(pendingAppDraws.getFirst().time()))
            setBlocks(List.of(pendingAppDraws.removeFirst().block()));
    }

    void setBlocks(List<TextBlock> blocks) {
        this.blocks = blocks;
        desktopChanges.add(List.of(screenRectangle));
    }

    void wheel() {
        hintManager.mouseWheeled();
    }

    /** As the Windows platform, when the user presses a button of the mouse. */
    void pressPhysicalMouseButton() {
        if (keyboardManager.pressingKeys())
            keyboardManager.regurgitatePressedKeys();
        hintManager.inputSentToApp();
    }

    int synchronousCaptureCount() {
        return synchronousCaptureCount;
    }

    int asynchronousCaptureCount() {
        return asynchronousCaptureCount;
    }

    int detectionCount() {
        return detectionCount;
    }

    /** The elements that the accessibility API finds. */
    void setUiAutomationElements(List<UiElement> uiAutomationElements) {
        this.uiAutomationElements = uiAutomationElements;
    }

    int uiAutomationQueryCount() {
        return uiAutomationQueryCount;
    }

    void setCapturesFail(boolean capturesFail) {
        this.capturesFail = capturesFail;
    }

    void setBandCapturesFail(boolean bandCapturesFail) {
        this.bandCapturesFail = bandCapturesFail;
    }

    void setAreaCapturesFail(boolean areaCapturesFail) {
        this.areaCapturesFail = areaCapturesFail;
    }

    void setScanDuration(Duration scanDuration) {
        this.scanDuration = scanDuration;
    }

    void setCaptureDuration(Duration captureDuration) {
        this.captureDuration = captureDuration;
    }

    void setTurnDuration(Duration turnDuration) {
        this.turnDuration = turnDuration;
    }

    void setKeyEventsForOsDelay(Duration keyEventsForOsDelay) {
        this.keyEventsForOsDelay = keyEventsForOsDelay;
    }

    /** The app shows a key that long after it gets it, as Firefox on macOS. */
    void setAppDrawDelay(Duration appDrawDelay) {
        this.appDrawDelay = appDrawDelay;
    }

    /**
     * The app loses a press that comes sooner than this after the press before, as TextEdit
     * does on macOS, and the platform holds a button that long.
     */
    void setMinButtonHoldDuration(Duration minButtonHoldDuration) {
        this.minButtonHoldDuration = minButtonHoldDuration;
    }

    void setScansFail(boolean scansFail) {
        this.scansFail = scansFail;
    }

    void setScrollUnitIsPixel(boolean scrollUnitIsPixel) {
        this.scrollUnitIsPixel = scrollUnitIsPixel;
    }

    void setCutLinesRead(boolean cutLinesRead) {
        this.cutLinesRead = cutLinesRead;
    }

    void setBarsInPageBlock(boolean barsInPageBlock) {
        this.barsInPageBlock = barsInPageBlock;
    }

    void showPage(List<String> lines, double notchPixelCount, boolean wholeNotches) {
        showPage(List.of(), lines, List.of(), notchPixelCount, wholeNotches);
    }

    /**
     * The page scrolls between a bar at the top and a bar at the bottom, as the text of an app
     * between its toolbar and its status bar. A wheel event scrolls it only with the mouse on it.
     */
    void showPage(List<String> topBarLines, List<String> lines, List<String> bottomBarLines,
                  double notchPixelCount, boolean wholeNotches) {
        pageTopBarLines = topBarLines;
        pageLines = lines;
        pageBottomBarLines = bottomBarLines;
        pageNotchPixelCount = notchPixelCount;
        pageWholeNotches = wholeNotches;
        pageOffset = 0;
        pageLeftOffset = 0;
        showPageLines();
    }

    /** The app changes the lines of the page, which stays where it is. */
    void setPageLines(List<String> lines) {
        pageLines = lines;
        showPageLines();
    }

    private Rectangle pageRectangle() {
        int top = pageTopBarLines.size() * lineHeight;
        return new Rectangle(0, top, screenRectangle.width(),
                screenRectangle.height() - top - pageBottomBarLines.size() * lineHeight);
    }

    int pageOffset() {
        return pageOffset;
    }

    int pageLeftOffset() {
        return pageLeftOffset;
    }

    List<Integer> wheelUnitCounts() {
        return wheelUnitCounts;
    }

    List<Integer> horizontalWheelUnitCounts() {
        return horizontalWheelUnitCounts;
    }

    void scrollPageByTheUser(int unitCount) {
        scrollPage(unitCount);
        hintManager.mouseWheeled();
    }

    private void wheelPage(int unitCount) {
        wheelUnitCounts.add(unitCount);
        if (pageLines != null && pageRectangle().contains(mouseX, mouseY))
            scrollPage(unitCount);
    }

    private void wheelPageHorizontally(int unitCount) {
        horizontalWheelUnitCounts.add(unitCount);
        if (pageLines == null || !pageRectangle().contains(mouseX, mouseY))
            return;
        int maxLength = pageLines.stream().mapToInt(String::length).max().orElse(0);
        pageLeftOffset = (int) Math.clamp(pageLeftOffset +
                        Math.round(unitCount * pageNotchPixelCount / WheelNudge.notchUnitCount), 0,
                Math.max(0, maxLength * columnWidth - pageRectangle().width()));
        showPageLines();
    }

    private void scrollPage(int unitCount) {
        if (pageLines == null)
            return;
        int scrolledUnitCount = unitCount;
        if (pageWholeNotches) {
            keptUnitCount += unitCount;
            scrolledUnitCount = keptUnitCount / WheelNudge.notchUnitCount *
                                WheelNudge.notchUnitCount;
            keptUnitCount -= scrolledUnitCount;
        }
        int maxOffset = Math.max(0, pageLines.size() * lineHeight - pageRectangle().height());
        pageOffset = (int) Math.clamp(
                pageOffset + Math.round(
                        scrolledUnitCount * pageNotchPixelCount / WheelNudge.notchUnitCount), 0,
                maxOffset);
        showPageLines();
    }

    private void showPageLines() {
        Rectangle page = pageRectangle();
        int firstLineIndex = cutLinesRead ? Math.floorDiv(pageOffset, lineHeight) :
                Math.ceilDiv(pageOffset, lineHeight);
        int visibleHeight = page.height() - (firstLineIndex * lineHeight - pageOffset);
        int lineCount = Math.min(pageLines.size() - firstLineIndex, cutLinesRead ?
                Math.ceilDiv(visibleHeight, lineHeight) : visibleHeight / lineHeight);
        List<TextBlock> pageBlocks = new ArrayList<>();
        if (!pageTopBarLines.isEmpty())
            pageBlocks.add(block(0, 0, pageTopBarLines.toArray(String[]::new)));
        pageBlocks.add(block(-pageLeftOffset, page.y() + firstLineIndex * lineHeight - pageOffset,
                pageLines.subList(firstLineIndex, firstLineIndex + lineCount)
                         .toArray(String[]::new)));
        if (!pageBottomBarLines.isEmpty())
            pageBlocks.add(block(0, page.y() + page.height(),
                    pageBottomBarLines.toArray(String[]::new)));
        blocks = barsInPageBlock ? List.of(new TextBlock(
                pageBlocks.stream().flatMap(block -> block.lines().stream()).toList())) :
                pageBlocks;
        desktopChanges.add(List.of(screenRectangle));
    }

    void setOsThemeDark(boolean osThemeDark) {
        this.osThemeDark = osThemeDark;
    }

    void setActiveWindowCornerRadius(double activeWindowCornerRadius) {
        this.activeWindowCornerRadius = activeWindowCornerRadius;
    }

    void setCaretFlashTime(Duration caretFlashTime) {
        this.caretFlashTime = caretFlashTime;
    }

    void setCapslockOn(boolean capslockOn) {
        keyboardManager.setCapslockOn(capslockOn);
    }

    void activateWindow(Rectangle rectangle, long id) {
        activeWindowRectangle = rectangle;
        activeWindowId = id;
    }

    void setActiveWindowPopupRectangles(Rectangle... activeWindowPopupRectangles) {
        this.activeWindowPopupRectangles = List.of(activeWindowPopupRectangles);
        desktopChanges.add(List.of(screenRectangle));
    }

    Point target() {
        return hintManager.target();
    }

    HintMesh hintMesh() {
        return hintManager.hintMesh();
    }

    /** The hint meshes that the overlay got to show. */
    List<HintMesh> shownHintMeshes() {
        return shownHintMeshes;
    }

    Point mouse() {
        return new Point(mouseX, mouseY);
    }

    String clipboardText() {
        return clipboardText;
    }

    /** As the platform, tells us that another app changed the clipboard. */
    void setClipboardText(String clipboardText) {
        this.clipboardText = clipboardText;
        keyboardManager.clipboardChanged(clipboardText, true);
    }

    String fieldText() {
        return hintManager.fieldText().text();
    }

    String registerText(String registerName, Key comboCompletingKey) {
        return hintManager.registerText(registerName, comboCompletingKey);
    }

    boolean clipboardTextNeeded() {
        return keyboardManager.clipboardTextNeeded();
    }

    String modeName() {
        return modeController().currentMode().name();
    }

    void switchMode(String modeName) {
        modeController().switchMode(modeName);
    }

    /** The current mode with the mutations of the pressed keys, such as the key of the OS. */
    Mode mutatedMode() {
        return ((ComboWatcher) field(keyboardManager, "comboWatcher")).getMutatedMode();
    }

    List<IndicatorConfiguration> indicatorsAtTextScans() {
        return indicatorsAtTextScans;
    }

    List<OcrEngine> ocrEngines() {
        return ocrEngines;
    }

    IndicatorConfiguration drawnIndicator() {
        return drawnIndicators.getLast();
    }

    List<IndicatorConfiguration> drawnIndicators() {
        return drawnIndicators;
    }

    /** The rectangles of the areas of the last drawn indicator. */
    Map<Area, List<Rectangle>> drawnRectanglesByArea() {
        return drawnRectanglesByArea;
    }

    @SuppressWarnings("unchecked")
    Set<Key> pressedKeys() {
        return (Set<Key>) field(field(keyboardManager, "comboWatcher"), "currentlyPressedComboKeys");
    }

    List<Command> ranCommands() {
        return ranCommands;
    }

    List<KeyEvent> passedKeyEvents() {
        return passedKeyEvents;
    }

    List<ResolvedMacroMove> sentMacroMoves() {
        return sentMacroMoves;
    }

    List<Key> appKeyPresses() {
        return appKeyPresses;
    }

    /** Each place where mousemaster moved the mouse. */
    List<Point> mousePoints() {
        return mousePoints;
    }

    List<Point> leftButtonPoints() {
        return leftButtonPoints;
    }

    Set<Key> appPressedKeys() {
        return appPressedKeys;
    }

    /** The keys that the app has pressed at each press and release of the left button. */
    List<Set<Key>> leftButtonAppPressedKeys() {
        return leftButtonAppPressedKeys;
    }

    int leftReleaseCount() {
        return leftReleaseCount;
    }

    /** The order of Mousemaster.run. */
    private void turn(List<KeyEvent> keyEvents) {
        // The loop turns every 1 ms while a macro plays the moves of a parallel.
        long turnMillis = macroPlayer.playingParallel() ? 1 : turnDuration.toMillis();
        double delta = turnMillis / 1000d;
        now = now.plusMillis(turnMillis);
        showDueAppDraws();
        for (SlowScan slowScan : List.copyOf(slowScans)) {
            if (now.isBefore(slowScan.endTime()))
                continue;
            slowScans.remove(slowScan);
            if (slowScan.elements().state() == Future.State.SUCCESS)
                slowScan.endedElements().complete(slowScan.elements().resultNow());
            else
                slowScan.endedElements().completeExceptionally(
                        slowScan.elements().exceptionNow());
        }
        for (SlowCapture slowCapture : List.copyOf(slowCaptures)) {
            if (now.isBefore(slowCapture.endTime()))
                continue;
            slowCaptures.remove(slowCapture);
            slowCapture.endedCapture().complete(slowCapture.desktopCapture());
        }
        animationPlayer().update(TimeUnit.SECONDS.toNanos(now.getEpochSecond()) + now.getNano());
        sendDueKeyEventsToApp();
        for (KeyEvent keyEvent : keyEvents)
            if (!keyboardManager.keyEvent(keyEvent)) {
                passedKeyEvents.add(keyEvent);
                sendKeyEventForOsInOrder(keyEvent.key(), keyEvent.isPress());
            }
        ModeController modeController = modeController();
        hintManager.completePendingUiHintQuery();
        macroPlayer.update();
        keyboardManager.update(delta);
        keyboardManager.switchModeAfterUnhandledKey();
        modeController.update(delta);
        keyboardManager.runEntryCombos();
        mouseManager.update();
        hintManager.update(delta);
        modeController.updateBuiltInVirtualKeys();
        indicatorManager.update(delta);
        zoomManager.update(delta);
        if (mouseX != notifiedMouseX || mouseY != notifiedMouseY) {
            notifiedMouseX = mouseX;
            notifiedMouseY = mouseY;
            for (MousePositionListener listener : mousePositionListeners)
                listener.mouseMoved(mouseX, mouseY);
        }
    }

    private ModeController modeController() {
        return (ModeController) field(mousemaster, "modeController");
    }

    private AnimationPlayer animationPlayer() {
        return (AnimationPlayer) field(mousemaster, "animationPlayer");
    }

    private static Object field(Object target, String name) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        }
        catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void setField(Object target, String name, Object value) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        }
        catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private Platform platform() {
        Overlay overlay = proxy(Overlay.class, (method, args) -> switch (method.getName()) {
            case "activeWindowRectangle" -> activeWindowRectangle;
            case "activeWindowPopupRectangles" -> activeWindowPopupRectangles;
            case "activeWindowId" -> activeWindowId;
            case "activeWindowCornerRadius" -> activeWindowCornerRadius;
            case "caretFlashTime" -> caretFlashTime;
            case "canZoom" -> true;
            case "osThemeDark" -> osThemeDark;
            case "desktopChanges" -> desktopChanges;
            case "watchDesktop" -> {
                desktopChanges.watch(screenRectangle);
                yield null;
            }
            case "unwatchDesktop" -> {
                desktopChanges.unwatch(screenRectangle);
                yield null;
            }
            case "capturedOverlayShowing" -> false;
            case "setIndicator" -> drawnIndicators.add(
                    ((IndicatorSnapshot) args[0]).indicator(animationPlayer().updateTime()));
            case "layerAnchor" -> {
                drawnRectanglesByArea = (Map<Area, List<Rectangle>>) args[1];
                Screen screen = new Screen(screenRectangle, 96, 1);
                yield new LayerAnchor(new Rectangle(mouseX, mouseY, 1, 1), new Point(0, 0),
                        screen, Set.of(screen), (Map<IndicatorPosition, List<Point>>) args[0],
                        drawnRectanglesByArea, (Map<Point, HintRectangles>) args[2]);
            }
            case "captureDesktop" -> {
                synchronousCaptureCount++;
                yield desktopCapture(args);
            }
            case "startDesktopCapture" -> {
                asynchronousCaptureCount++;
                try {
                    if (captureDuration.isZero())
                        yield CompletableFuture.completedFuture(desktopCapture(args));
                    SlowCapture slowCapture = new SlowCapture(now.plus(captureDuration),
                            desktopCapture(args), new CompletableFuture<>());
                    slowCaptures.add(slowCapture);
                    yield slowCapture.endedCapture();
                }
                catch (IllegalStateException e) {
                    yield CompletableFuture.failedFuture(e);
                }
            }
            case "setHintMesh" -> shownHintMeshes.add((HintMesh) args[0]);
            default -> defaultValue(method);
        });
        MouseController mouse = proxy(MouseController.class, (method, args) -> {
            switch (method.getName()) {
                case "moveBy" -> {
                    moveMouse(mouseX + (int) ((boolean) args[0] ? (double) args[1] :
                                    -(double) args[1]),
                            mouseY + (int) ((boolean) args[2] ? (double) args[3] :
                                    -(double) args[3]));
                    mousePoints.add(new Point(mouseX, mouseY));
                }
                case "synchronousMoveTo" -> {
                    moveMouse((int) args[0], (int) args[1]);
                    mousePoints.add(new Point(mouseX, mouseY));
                }
                case "wheelVerticallyBy" -> wheelPage(
                        (int) (double) args[1] * ((boolean) args[0] ? 1 : -1));
                case "wheelHorizontallyBy" -> wheelPageHorizontally(
                        (int) (double) args[1] * ((boolean) args[0] ? 1 : -1));
                case "wheelScrollLineCount" -> {
                    return 3;
                }
                case "scrollUnitIsPixel" -> {
                    return scrollUnitIsPixel;
                }
                case "pressLeft" -> {
                    leftButtonPoints.add(new Point(mouseX, mouseY));
                    leftButtonAppPressedKeys.add(Set.copyOf(appPressedKeys));
                    leftPressLost = leftPressTime != null &&
                                    now.isBefore(leftPressTime.plus(minButtonHoldDuration));
                    leftPressTime = now;
                    leftPressing = true;
                    if (app != null && !leftPressLost)
                        app.press(mouseX, mouseY, appPressedKeys.contains(Key.leftshift) ||
                                                  appPressedKeys.contains(Key.rightshift));
                }
                case "releaseLeft" -> {
                    leftReleaseCount++;
                    leftButtonPoints.add(new Point(mouseX, mouseY));
                    leftButtonAppPressedKeys.add(Set.copyOf(appPressedKeys));
                    leftPressing = false;
                    if (app != null && !leftPressLost)
                        app.release(mouseX, mouseY);
                }
                case "buttonPressedTooRecently" -> {
                    return leftPressing && now.isBefore(leftPressTime.plus(minButtonHoldDuration));
                }
                case "supportsRenderAsCursor" -> {
                    return true;
                }
                default -> {
                }
            }
            return defaultValue(method);
        });
        KeyboardController keyboard = proxy(KeyboardController.class, (method, args) -> {
            switch (method.getName()) {
                case "sendMovesInOrder" -> {
                    sentMacroMoves.addAll((List<ResolvedMacroMove>) args[0]);
                    for (ResolvedMacroMove move : (List<ResolvedMacroMove>) args[0])
                        if (move instanceof ResolvedKeyMacroMove keyMove)
                            sendKeyEventForOsInOrder(keyMove.key(), keyMove.press());
                }
                case "keyEventsForOsPending" -> {
                    return !pendingKeyEventsForOs.isEmpty();
                }
                case "keyRepeatDelay" -> {
                    return keyRepeatDelay;
                }
                case "keyRepeatInterval" -> {
                    return keyRepeatInterval;
                }
                default -> {
                }
            }
            return defaultValue(method);
        });
        UiAutomation uiAutomation = proxy(UiAutomation.class, (method, args) -> {
            if (method.getReturnType() != Future.class)
                return defaultValue(method);
            uiAutomationQueryCount++;
            return CompletableFuture.completedFuture(uiAutomationElements);
        });
        TextRecognizer textRecognizer = (captures, language, engine) -> {
            detectionCount++;
            ocrEngines.add(engine);
            if (scansFail)
                throw new IllegalStateException("the scan failed");
            return new RecognizedText(blocksShownIn(captures));
        };
        // The scan ends before the turn that starts it ends: the next turn gets its hints.
        Vision vision = new Vision(overlay, () -> textRecognizer) {
            @Override
            public Future<List<UiElement>> startFindElements(Set<Screen> screens,
                                                             List<Rectangle> scanRectangles,
                                                             int density, double minSize) {
                detectionCount++;
                Future<List<UiElement>> elements =
                        super.startFindElements(screens, scanRectangles, density, minSize);
                try {
                    elements.get();
                }
                catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                catch (ExecutionException e) {
                    // The future keeps the failure of the scan for HintManager.
                }
                return delayByScanDuration(elements);
            }

            @Override
            public void startBackgroundScan(Set<Screen> screens, List<Rectangle> scanRectangles,
                                            Locale ocrLanguage,
                                            OcrEngine ocrEngine) {
                indicatorsAtTextScans.add(drawnIndicators.isEmpty() ? null :
                        drawnIndicators.getLast());
                super.startBackgroundScan(screens, scanRectangles, ocrLanguage, ocrEngine);
            }

            @Override
            public Future<List<UiElement>> startReadText(Set<Screen> screens,
                                                         List<Rectangle> scanRectangles,
                                                         OcrUnit ocrUnit,
                                                         Locale ocrLanguage,
                                                         OcrEngine ocrEngine) {
                indicatorsAtTextScans.add(drawnIndicators.isEmpty() ? null :
                        drawnIndicators.getLast());
                Future<List<UiElement>> elements = super.startReadText(screens, scanRectangles,
                        ocrUnit, ocrLanguage, ocrEngine);
                try {
                    elements.get();
                }
                catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                catch (ExecutionException e) {
                    // The future keeps the failure of the scan for HintManager.
                }
                return delayByScanDuration(elements);
            }

            private Future<List<UiElement>> delayByScanDuration(Future<List<UiElement>> elements) {
                if (scanDuration.isZero())
                    return elements;
                SlowScan slowScan = new SlowScan(now.plus(scanDuration), elements,
                        new CompletableFuture<>());
                slowScans.add(slowScan);
                return slowScan.endedElements();
            }
        };
        Console console = proxy(Console.class, (method, args) -> defaultValue(method));
        ActiveAppFinder activeAppFinder = () -> new App("test.exe");
        Clock clock = () -> now;
        KeyboardLayout keyboardLayout = KeyboardLayout.keyboardLayoutByShortName.get("us-qwerty");
        Set<Screen> screens = Set.of(new Screen(screenRectangle, 96, 1));
        return proxy(Platform.class, (method, args) -> switch (method.getName()) {
            case "clock" -> clock;
            case "activeKeyboardLayout" -> keyboardLayout;
            case "keyboard" -> keyboard;
            case "mouse" -> mouse;
            case "screens" -> screens;
            case "overlay" -> overlay;
            case "uiAutomation" -> uiAutomation;
            case "vision" -> vision;
            case "activeAppFinder" -> activeAppFinder;
            case "console" -> console;
            case "clipboardText" -> clipboardText;
            case "setClipboardText" -> {
                clipboardText = (String) args[0];
                keyboardManager.clipboardChanged(clipboardText, false);
                yield null;
            }
            case "reset" -> {
                if (platformResetFails) {
                    platformResetFails = false;
                    throw new IllegalStateException("The platform reset fails");
                }
                reset(args);
                yield null;
            }
            default -> defaultValue(method);
        });
    }

    /** The words of the blocks whose first character shows in a capture, and is not black. */
    private List<TextBlock> blocksShownIn(List<DesktopCapture> captures) {
        List<TextBlock> shownBlocks = new ArrayList<>();
        for (TextBlock block : blocks) {
            List<List<Word>> shownLines =
                    block.lines().stream()
                         .map(line -> line.stream()
                                          .filter(word -> anyCaptureShows(captures, word))
                                          .toList())
                         .filter(line -> !line.isEmpty())
                         .toList();
            if (!shownLines.isEmpty())
                shownBlocks.add(new TextBlock(shownLines));
        }
        return shownBlocks;
    }

    private static boolean anyCaptureShows(List<DesktopCapture> captures, Word word) {
        Point center = word.characterRectangles().getFirst().center();
        for (DesktopCapture capture : captures) {
            Rectangle rectangle = capture.rectangle();
            if (!rectangle.contains(center.x(), center.y()))
                continue;
            int scaledPixel = ((int) ((center.y() - rectangle.y()) * capture.scaledHeight() /
                                      rectangle.height()) * capture.scaledWidth() +
                               (int) ((center.x() - rectangle.x()) * capture.scaledWidth() /
                                      rectangle.width())) * DesktopCapture.bytesPerPixel;
            if (capture.scaledRgb()[scaledPixel] != 0 ||
                capture.scaledRgb()[scaledPixel + 1] != 0 ||
                capture.scaledRgb()[scaledPixel + 2] != 0)
                return true;
        }
        return false;
    }

    private DesktopCapture desktopCapture(Object[] args) {
        if (capturesFail || areaCapturesFail && args[0].equals(screenRectangle) ||
            bandCapturesFail && !args[0].equals(screenRectangle))
            throw new IllegalStateException("no frame");
        return capture((Rectangle) args[0], (int) args[1], (int) args[2]);
    }

    private DesktopCapture capture(Rectangle captureRectangle, int scaledWidth, int scaledHeight) {
        int[] colors = new int[captureRectangle.width() * captureRectangle.height()];
        Arrays.fill(colors, 0xFFFFFF);
        for (TextBlock block : blocks)
            for (List<Word> line : block.lines())
                for (Word word : line) {
                    int[] codePoints = word.text().codePoints().toArray();
                    for (int index = 0; index < codePoints.length; index++) {
                        Rectangle cell = word.characterRectangles().get(index);
                        Rectangle part = cell.intersection(captureRectangle);
                        for (int y = part.y(); y < part.y() + part.height(); y++)
                            for (int x = part.x(); x < part.x() + part.width(); x++)
                                colors[(y - captureRectangle.y()) * captureRectangle.width() +
                                       x - captureRectangle.x()] =
                                        (codePoints[index] * 40503 + (y - cell.y()) * 9973) &
                                        0xFFFFFF;
                    }
                }
        byte[] rgb = new byte[scaledWidth * scaledHeight * 3];
        for (int y = 0; y < scaledHeight; y++)
            for (int x = 0; x < scaledWidth; x++) {
                int color = colors[y * captureRectangle.height() / scaledHeight *
                                   captureRectangle.width() +
                                   x * captureRectangle.width() / scaledWidth];
                int index = (y * scaledWidth + x) * 3;
                rgb[index] = (byte) (color >> 16);
                rgb[index + 1] = (byte) (color >> 8);
                rgb[index + 2] = (byte) color;
            }
        return new DesktopCapture(captureRectangle, rgb, scaledWidth, scaledHeight);
    }

    @SuppressWarnings("unchecked")
    private void reset(Object[] args) {
        mouseManager = (MouseManager) args[0];
        keyboardManager = (KeyboardManager) args[1];
        macroPlayer = (MacroPlayer) args[2];
        zoomManager = (ZoomManager) args[6];
        indicatorManager = (IndicatorManager) args[7];
        hintManager = (HintManager) args[8];
        mousePositionListeners = (List<MousePositionListener>) args[9];
        for (MousePositionListener listener : mousePositionListeners)
            listener.mouseMoved(mouseX, mouseY);
        Object comboWatcher = field(keyboardManager, "comboWatcher");
        CommandRunner commandRunner = (CommandRunner) field(comboWatcher, "commandRunner");
        setField(comboWatcher, "commandRunner", new CommandRunner(null, null, null) {
            @Override
            public boolean mouseJumping() {
                return commandRunner.mouseJumping();
            }

            @Override
            public boolean commandRunning() {
                return commandRunner.commandRunning();
            }

            @Override
            public boolean macroRunning() {
                return commandRunner.macroRunning();
            }

            @Override
            public void run(Command command, KeyEvent comboCompletingKeyEvent, int multiplier) {
                if (!(command instanceof Command.Noop) &&
                    !(command instanceof Command.MacroCommand) &&
                    !(command instanceof Command.StartRecording) &&
                    !(command instanceof Command.CancelRecording) &&
                    !(command instanceof Command.StopRecording))
                    ranCommands.add(command);
                commandRunner.run(command, comboCompletingKeyEvent, multiplier);
            }
        });
    }

    private interface Call {
        Object call(Method method, Object[] args);
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, Call call) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
                (proxy, method, args) -> call.call(method, args));
    }

    private static Object defaultValue(Method method) {
        Class<?> type = method.getReturnType();
        if (type == boolean.class)
            return false;
        if (type == int.class)
            return 0;
        if (type == long.class)
            return 0L;
        if (type == double.class)
            return 0d;
        return null;
    }

}
