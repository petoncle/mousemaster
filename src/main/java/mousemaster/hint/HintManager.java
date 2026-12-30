package mousemaster.hint;

import mousemaster.Clock;
import mousemaster.Mousemaster;
import mousemaster.combo.Combo;
import mousemaster.combo.ComboPrecondition;
import mousemaster.command.Command;
import mousemaster.configuration.MacroOutputParser;
import mousemaster.hint.HintMesh.HintMeshBuilder;
import mousemaster.hint.HintMeshType.BoxCenter;
import mousemaster.hint.HintMeshType.HintMeshTypeType;
import mousemaster.hint.WheelNudge.NotchRounding;
import mousemaster.hint.WheelNudge.WheelRatio;
import mousemaster.history.FieldHistory;
import mousemaster.history.HistoryConfiguration;
import mousemaster.history.HistoryIsolationKey;
import mousemaster.history.HistoryIsolationKey.ActiveAppHistoryIsolationKey;
import mousemaster.history.HistoryIsolationKey.ComboCompletingKeyHistoryIsolationKey;
import mousemaster.history.HistoryIsolationKey.NoneHistoryIsolationKey;
import mousemaster.history.HistoryKey;
import mousemaster.history.Isolation;
import mousemaster.history.PositionHistory;
import mousemaster.history.PositionHistory.SavedPosition;
import mousemaster.history.PositionHistory.TextFollowState;
import mousemaster.indicator.IndicatorManager;
import mousemaster.keyboard.BuiltInVirtualKey;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyEvent;
import mousemaster.keyboard.KeyRedactor;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeController;
import mousemaster.mode.ModeListener;
import mousemaster.mode.ModeMap;
import mousemaster.mouse.Follows;
import mousemaster.mouse.MouseManager;
import mousemaster.mouse.MousePositionListener;
import mousemaster.mouse.MovementConfiguration;
import mousemaster.mouse.Mover;
import mousemaster.mouse.NudgeUnit;
import mousemaster.mouse.Wheel;
import mousemaster.ocr.OcrUnit;
import mousemaster.ocr.RecognizedText;
import mousemaster.ocr.RecognizedText.BracketPair;
import mousemaster.ocr.RecognizedText.Range;
import mousemaster.ocr.RecognizedText.TextChange;
import mousemaster.ocr.RecognizedText.TextCharacter;
import mousemaster.ocr.RecognizedText.TextMatch;
import mousemaster.ocr.RecognizedText.TextObject;
import mousemaster.pattern.MatchPattern;
import mousemaster.pattern.PatternConfiguration;
import mousemaster.pattern.ReplacedMatches;
import mousemaster.platform.ActiveAppFinder;
import mousemaster.platform.App;
import mousemaster.platform.DesktopCapture;
import mousemaster.platform.Overlay;
import mousemaster.platform.Platform;
import mousemaster.platform.UiAutomation;
import mousemaster.platform.UiAutomation.UiElement;
import mousemaster.register.FieldSyntax;
import mousemaster.register.FieldText;
import mousemaster.register.Indent;
import mousemaster.register.IndentCharacter;
import mousemaster.register.RegisterConfiguration;
import mousemaster.register.Sort;
import mousemaster.register.TextConversion;
import mousemaster.screen.Area;
import mousemaster.screen.AreaCenter;
import mousemaster.screen.AreaSize;
import mousemaster.screen.AreaSizeSource;
import mousemaster.screen.Offset;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import mousemaster.screen.ScreenFilter;
import mousemaster.screen.ScreenFilterMap;
import mousemaster.screen.ScreenManager;
import mousemaster.vision.Vision;
import mousemaster.zoom.Zoom;
import mousemaster.zoom.ZoomConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.function.IntFunction;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;
import java.util.function.ToIntFunction;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class HintManager implements ModeListener, MousePositionListener {

    private static final Logger logger = LoggerFactory.getLogger(HintManager.class);

    private final ScreenManager screenManager;
    private final MouseManager mouseManager;
    private final Overlay overlay;
    private final UiAutomation uiAutomation;
    private final ActiveAppFinder activeAppFinder;
    private final KeyRedactor keyRedactor;
    private final Vision vision;
    private final Clock clock;
    private ModeController modeController;
    private IndicatorManager indicatorManager;
    private HintMesh hintMesh;
    private CellCache cellCache;
    private Point drawnAreaCenterPoint;
    private ScreenFilter screenFilter;
    private final Map<HintMeshKey, HintMeshState> hintMeshStates = new HashMap<>();
    private boolean hintJustSelected = false;
    private int mouseX, mouseY;
    private Point lastVerticalNudgePoint;
    private double verticalNudgeColumnX;
    private boolean commandFailed;
    private boolean cycleWrapped;
    /** overlayAreaMoving asks the OS for the active window at each frame. */
    private boolean overlayAreaMovingTracked;
    private boolean overlayAreaMoving;
    private Rectangle lastUpdateOverlayArea;
    private long lastUpdateActiveWindowId;
    private Mode currentMode;
    private Zoom currentZoom;
    private PositionHistory currentPositionHistory;
    private final Map<String, HistoryConfiguration> positionHistoryConfigurationByName;
    private final Map<String, HistoryConfiguration> fieldHistoryConfigurationByName;
    private final Map<String, RegisterConfiguration> registerConfigurationByName;
    private final Map<String, String> textByRegisterName = new HashMap<>();
    private final Map<String, Map<Key, String>> textByKeyByRegisterName = new HashMap<>();
    private final Map<String, PatternConfiguration> patternConfigurationByName;
    private String copyDestinationRegister = clipboardRegister;
    private String pasteSourceRegister = clipboardRegister;
    private OpenedText openedText;
    private MacroOutputParser macroOutputParser;
    private FieldCheck lastFieldCheck;
    private String fieldRegister;
    private FieldText fieldText;
    private final List<FieldText> fieldUndoSteps = new ArrayList<>();
    private final List<FieldText> fieldRedoSteps = new ArrayList<>();
    private boolean lastFieldCommandWasWrite;
    private final Map<HistoryKey, FieldHistory> fieldHistoryByKey = new HashMap<>();
    private final Map<HistoryKey, PositionHistory> positionHistoryByKey =
            new HashMap<>();
    private Point lastSelectedHotspot;
    private Rectangle lastSelectedHintCell;
    // One level per last-selected-hint-cell drill-down step. The area is frozen at push
    // time so going back restores the view that step rendered.
    private final Deque<CellGridLevel> cellGridLevelStack = new ArrayDeque<>();
    private Rectangle pendingSelectedCell;
    /** The area shrink-overlay and move-overlay-to gave the overlay, in place of the configured one. */
    private Rectangle areaOverride;
    /** The area of the overlay the current mode was entered from, unzoomed. */
    private Rectangle lastOverlayArea;
    private Point detachedTarget;
    private Point matchCycleStartPoint;
    private final Mover targetMover = new Mover();
    private final Mover hotspotMover = new Mover();
    private Instant targetMoveTime;
    private Instant hotspotMoveTime;
    private double cellXPercent = 0.5;
    private double cellYPercent = 0.5;
    private double hotspotXOffset;
    private double hotspotYOffset;
    private double overlayAreaFrameDelta;

    private record CellGridLevel(String modeName, Rectangle cell, Point hotspot, Rectangle area) {
    }

    private boolean lastHintCommandSupercedesOtherCommands;

    private record PendingUiHintQuery(
            Future<List<UiElement>> future,
            /** A capture starts two turns late. First the combos get isscanning. Then the layers
             *  that isscanning shows are drawn. */
            int turnsBeforeStart,
            /** Null if no capture can miss the last key or click. */
            ScreenChangeWait screenChangeWaitBeforeScan,
            HintMeshConfiguration hintMeshConfiguration,
            Zoom zoom,
            ScreenFilter screenFilter,
            boolean afterWheel,
            boolean overlayStale) {
    }

    private PendingUiHintQuery pendingUiHintQuery;
    private Instant lastInputSentToAppTime;
    /** The start of the last capture that found the area still. */
    private Instant lastStillCaptureTime;
    private List<UiElement> lastUiElements = List.of();
    private RecognizedText recognizedText = new RecognizedText(List.of());
    private PatternConfiguration overlayPattern;
    /** Null while the overlay matches no text. */
    private MatchPattern overlayMatchPattern;
    private List<TextMatch> overlayMatchPatternTextMatches = List.of();
    private Point uiElementQueryOrderPoint;
    private Rectangle uiElementQueryArea;
    private Area lastScannedArea;
    private Instant desktopWatchEndTime;
    /** Null when the area of the last text scan comes from the target text, or from a command. */
    private BackgroundScanWait backgroundScanWait;
    private Future<DesktopCapture> lastScanBandCapture = CompletableFuture.completedFuture(null);
    private Future<DesktopCapture> lastScanThumbnailCapture =
            CompletableFuture.completedFuture(null);
    /** A vision or OCR scan has its own captures of the area. */
    private Future<DesktopCapture> lastAccessibilityScanCapture =
            CompletableFuture.completedFuture(null);
    private StillScreenWait stillScreenWait;
    /** The next scan reads the text that the wheel event moved. */
    private boolean screenSettledAfterWheel;
    private Rectangle stillScreenWaitArea;
    private ScreenChangeWait screenChangeWait;
    private Rectangle screenChangeWaitArea;
    private long lastSentButtonEventCount;
    /** The second nudge of a wheel-to starts from the offset of the first. */
    private Offset nudgeTextOffset;
    private Rectangle lastScrolledViewport;
    private long lastScrolledViewportWindowId;
    private Rectangle lastScrolledViewportWindowRectangle;
    private String copiedText = "";
    /** The text that another app copied after our last copy, or null. */
    private String otherAppClipboardText;
    private List<Rectangle> lastCopyLineRectangles = List.of();
    private Point rangeOtherEnd;
    private List<List<TextCharacter>> rangeKeptLines = List.of();
    /** The text around the other end of the range, when a scroll moved it out of the area. */
    private TextFollowState rangeOtherEndTextFollowState;
    private boolean rangeLost;
    private boolean targetPastTextEnd;
    private RecognizedText viewportText;
    private boolean firstScanOfMode;
    private RecognizedText previousRecognizedText = new RecognizedText(List.of());
    private boolean scanFailed;
    private final Map<App, WheelRatio> wheelRatioByApp = new HashMap<>();
    private WheelNudge wheelNudge;
    private boolean lastScrollUnmeasured;

    private record RemainingNudge(MovementConfiguration movement, boolean movesTarget,
                                  boolean horizontal, boolean forward, long cellCount) {
    }

    private RemainingNudge remainingNudge;
    private Direction textEndDirection;
    private Rectangle textEndViewport;

    /** A wheel-to that waits for the nudge that finds the viewport. */
    private record PendingWheelTo(boolean horizontal, double viewportPart, int multiplier,
                                  RecognizedText textBefore) {
    }

    private PendingWheelTo pendingWheelTo;
    /** The nudge that found the viewport, while its wheel-to starts. */
    private WheelNudge viewportNudge;

    /** The scroll of a wheel-to can show a new edge of the viewport. */
    private record PendingWheelToCheck(boolean horizontal, double viewportPart) {
    }

    private PendingWheelToCheck pendingWheelToCheck;

    /**
     * A cycle that waits for the scan after its scroll. If it fails, the target goes back to from.
     * distanceBeforeScroll is how many pixels the position was from the middle of the viewport,
     * across plus down, before the scroll.
     */
    private record PendingPositionCycle(PositionHistory positionHistory, Point from,
                                        double distanceBeforeScroll) {
    }

    private PendingPositionCycle pendingPositionCycle;

    /** A conversion that waits for the text that another app copies. */
    private record PendingClipboardConversion(UnaryOperator<String> conversion,
                                              Platform platform, Instant waitEndTime) {
    }

    private PendingClipboardConversion pendingClipboardConversion;

    /**
     * It would be better to have an instance of Zoom instead of ZoomConfiguration
     * (one ZoomConfiguration could lead to two different HintMeshes on two screens),
     * but #modeChanged needs to create a HintMeshKey to alter lastSelectedHotspot
     * (this is arguably hacky, it is used for undoing the triple hint grid in the
     * author's configuration),
     * and that altered lastSelectedHotspot is used to instantiate a Zoom object
     * from the ZoomConfiguration.
     */
    private record HintMeshKey(HintMeshType type, List<Key> selectionKeys,
                               ZoomConfiguration zoom) {

    }

    private record HintMeshState(HintMesh hintMesh,
                                 Point previousModeSelectedHotspot,
                                 Rectangle previousModeSelectedHintCell) {

    }

    public HintManager(
            Map<String, HistoryConfiguration> positionHistoryConfigurationByName,
            Map<String, HistoryConfiguration> fieldHistoryConfigurationByName,
            Map<String, RegisterConfiguration> registerConfigurationByName,
            Map<String, PatternConfiguration> patternConfigurationByName,
            ScreenManager screenManager,
            MouseManager mouseManager, Overlay overlay,
            UiAutomation uiAutomation, ActiveAppFinder activeAppFinder,
            KeyRedactor keyRedactor, Vision vision, Clock clock) {
        this.positionHistoryConfigurationByName = positionHistoryConfigurationByName;
        this.fieldHistoryConfigurationByName = fieldHistoryConfigurationByName;
        this.registerConfigurationByName = registerConfigurationByName;
        registerConfigurationByName.forEach(
                (registerName, register) -> textByRegisterName.put(registerName, register.text()));
        this.patternConfigurationByName = patternConfigurationByName;
        this.screenManager = screenManager;
        this.mouseManager = mouseManager;
        this.overlay = overlay;
        this.uiAutomation = uiAutomation;
        this.activeAppFinder = activeAppFinder;
        this.keyRedactor = keyRedactor;
        this.vision = vision;
        this.clock = clock;
        targetMoveTime = clock.now();
        hotspotMoveTime = clock.now();
    }

    public void setModeController(ModeController modeController) {
        this.modeController = modeController;
    }

    public void setIndicatorManager(IndicatorManager indicatorManager) {
        this.indicatorManager = indicatorManager;
    }

    private static final int maxHintMeshVariantBranchCount = 12;
    private static final int minPreWarmedHintCount = 100;
    private static final int preWarmedUiElementCount = 500;
    private static final double maxBandGapUnzoomed = 6;
    private static final int maxFieldUndoStepCount = 100;
    private static final double allowedWheelNudgeErrorLinePitchPercent = 0.5;
    private static final double maxRangeScrollViewportPercent = 0.75;
    private static final int savedPositionNearbyLineCount = 3;
    public static final String clipboardRegister = "clipboard-register";
    private static final Duration clipboardConversionTimeout = Duration.ofSeconds(1);
    private static final Duration desktopWatchDuration = Duration.ofMinutes(10);
    private static final Duration maxWaitDurationToFindViewport = Duration.ofMillis(250);

    /** Builds and caches the meshes that are slow to build. */
    public void preWarmHintMeshes(ModeMap modeMap) {
        long before = System.nanoTime();
        Set<HintMesh> warmed = new HashSet<>();
        for (Mode mode : modeMap.modes()) {
            if (!isPreWarmedHintMesh(mode.hintMesh()))
                continue;
            for (Screen screen : screenManager.screens()) {
                Rectangle screenRectangle = screen.rectangle();
                Zoom zoom = new Zoom(mode.zoom().percent(null, screenRectangle),
                        screenRectangle.center(), screenRectangle);
                for (HintMeshConfiguration configuration : hintMeshVariants(mode)) {
                    if (configuration.type().type() == HintMeshTypeType.POSITION_HISTORY)
                        continue;
                    HintMesh hintMesh = buildHintMesh(configuration, mode.zoom(), zoom,
                            ScreenFilter.of(screen), preWarmedUiElements(screen),
                            screenRectangle, screenRectangle.center(), screen, List.of());
                    if (!hintMesh.visible() ||
                        hintMesh.hints().size() < minPreWarmedHintCount)
                        continue;
                    if (warmed.add(hintMesh))
                        overlay.preWarmHintMesh(hintMesh, zoom);
                }
            }
        }
        if (!warmed.isEmpty())
            logger.debug("Pre-warmed " + warmed.size() + " hint meshes in " +
                         (long) ((System.nanoTime() - before) / 1e6) + "ms");
    }

    /** The mode's hint mesh configuration and every distinct one its precondition-only
     *  mutations produce. */
    private static List<HintMeshConfiguration> hintMeshVariants(Mode mode) {
        List<Combo> mutatingCombos = new ArrayList<>();
        Set<String> variableNames = new TreeSet<>();
        List<ComboPrecondition.ComboKeyPrecondition> keyPreconditions = new ArrayList<>();
        for (var entry : mode.comboMap().commandsByCombo().entrySet()) {
            Combo combo = entry.getKey();
            if (!combo.sequence().isEmpty())
                continue;
            for (Command command : entry.getValue()) {
                if (!(command instanceof Command.MutateMode mutateMode) ||
                    !mutateMode.propertyPath().fieldNames().getFirst().equals("hintMesh"))
                    continue;
                if (!Collections.disjoint(BuiltInVirtualKey.OTHER_OS_KEYS,
                        combo.precondition().keyPrecondition().pressedKeyPrecondition()
                             .allKeys()))
                    break;
                mutatingCombos.add(combo);
                combo.precondition().variablePrecondition().conditions()
                     .forEach(condition -> variableNames.add(condition.variableName()));
                ComboPrecondition.ComboKeyPrecondition keyPrecondition =
                        combo.precondition().keyPrecondition();
                if (!keyPrecondition.isEmpty() && !keyPreconditions.contains(keyPrecondition))
                    keyPreconditions.add(keyPrecondition);
                break;
            }
        }
        List<String> variables = new ArrayList<>(variableNames);
        int branchCount = variables.size() + keyPreconditions.size();
        if (branchCount == 0)
            return List.of(mode.hintMesh());
        if (branchCount > maxHintMeshVariantBranchCount) {
            logger.info("Not pre-warming the mutated hint meshes of " + mode.name() + ": " +
                        branchCount + " branches drive them");
            return List.of(mode.hintMesh());
        }
        Set<HintMeshConfiguration> variants = new LinkedHashSet<>();
        variants.add(mode.hintMesh());
        for (int branchBits = 0; branchBits < (1 << branchCount); branchBits++) {
            Set<String> activeVariables = new HashSet<>();
            for (int i = 0; i < variables.size(); i++)
                if ((branchBits & (1 << i)) != 0)
                    activeVariables.add(variables.get(i));
            Set<ComboPrecondition.ComboKeyPrecondition> satisfiedKeyPreconditions = new HashSet<>();
            for (int i = 0; i < keyPreconditions.size(); i++)
                if ((branchBits & (1 << (variables.size() + i))) != 0)
                    satisfiedKeyPreconditions.add(keyPreconditions.get(i));
            Mode mutatedMode = mode;
            for (Combo combo : mutatingCombos) {
                if (!combo.precondition().variablePrecondition().satisfiedBy(activeVariables))
                    continue;
                ComboPrecondition.ComboKeyPrecondition keyPrecondition =
                        combo.precondition().keyPrecondition();
                if (!keyPrecondition.isEmpty() &&
                    !satisfiedKeyPreconditions.contains(keyPrecondition))
                    continue;
                for (Command command : mode.comboMap().commandsByCombo().get(combo))
                    if (command instanceof Command.MutateMode mutateMode &&
                        mutateMode.propertyPath().fieldNames().getFirst().equals("hintMesh"))
                        mutatedMode = mutatedMode.mutate(mutateMode.propertyPath(),
                                mutateMode.newPropertyValue());
            }
            variants.add(mutatedMode.hintMesh());
        }
        return List.copyOf(variants);
    }

    private static List<UiElement> preWarmedUiElements(Screen screen) {
        Rectangle rectangle = screen.rectangle();
        int columns = (int) Math.ceil(Math.sqrt(preWarmedUiElementCount));
        int rows = (preWarmedUiElementCount + columns - 1) / columns;
        List<UiElement> uiElements = new ArrayList<>(preWarmedUiElementCount);
        for (int i = 0; i < preWarmedUiElementCount; i++)
            uiElements.add(new UiElement(new Rectangle(
                    rectangle.x() + rectangle.width() * (i % columns) / columns,
                    rectangle.y() + rectangle.height() * (i / columns) / rows,
                    rectangle.width() / columns, rectangle.height() / rows)));
        return uiElements;
    }

    private static boolean isPreWarmedHintMesh(HintMeshConfiguration configuration) {
        if (!configuration.enabled() || !configuration.visible())
            return false;
        HintMeshType type = configuration.type();
        if (type.type().isUiHint())
            return true;
        if (type.type() != HintMeshTypeType.GRID)
            return false;
        AreaSizeSource source = type.area().size().source();
        return (source == AreaSizeSource.ACTIVE_SCREEN ||
                source == AreaSizeSource.ALL_SCREENS) &&
               type.area().centerOrDefault() == AreaCenter.ACTIVE_SCREEN_CENTER;
    }

    public HintMesh hintMesh() {
        return hintMesh;
    }

    public Point target() {
        return detachedTarget == null ? new Point(mouseX, mouseY) : detachedTarget;
    }

    public Point lastSelectedHotspot() {
        logger.trace("Zoom " + lastSelectedHotspot);
        return lastSelectedHotspot;
    }

    public Rectangle lastSelectedHintCell() {
        return lastSelectedHintCell;
    }

    public void moveToTarget() {
        moveTo(target());
    }

    public void moveToLastSelectedHint() {
        if (lastSelectedHotspot == null)
            return;
        moveTo(lastSelectedHotspot);
    }

    public void moveToOverlayCenter() {
        Point overlayCenter = overlayCenter();
        if (overlayCenter == null)
            return;
        moveTo(overlayCenter);
    }

    public void moveToFirstHint(int multiplier) {
        Point firstHintHotspot = firstHintHotspot(multiplier);
        if (firstHintHotspot == null)
            return;
        moveTo(firstHintHotspot);
    }

    public void moveToCellCenter() {
        moveToNearestCell(nearestCellCenter(new Point(mouseX, mouseY)));
    }

    public void moveToCellTop() {
        moveToNearestCellEdge(false, false);
    }

    public void moveToCellBottom() {
        moveToNearestCellEdge(false, true);
    }

    public void moveToCellLeft() {
        moveToNearestCellEdge(true, false);
    }

    public void moveToCellRight() {
        moveToNearestCellEdge(true, true);
    }

    public void nudgeUp(int multiplier) {
        nudge(false, false, multiplier);
    }

    public void nudgeDown(int multiplier) {
        nudge(false, true, multiplier);
    }

    public void nudgeLeft(int multiplier) {
        nudge(true, false, multiplier);
    }

    public void nudgeRight(int multiplier) {
        nudge(true, true, multiplier);
    }

    private void nudge(boolean horizontal, boolean forward, int multiplier) {
        NudgedPoint nudged = nudgedPoint(new Point(mouseX, mouseY), currentMode.mouse(),
                horizontal, forward, multiplier);
        moveTo(nudged.point());
        scrollAtLastCell(new RemainingNudge(currentMode.mouse(), false, horizontal, forward,
                nudged.remainingCellCount()), nudged.viewportMayEnd());
    }

    public void shrinkOverlayUp() {
        shrinkOverlay(false, false);
    }

    public void shrinkOverlayDown() {
        shrinkOverlay(false, true);
    }

    public void shrinkOverlayLeft() {
        shrinkOverlay(true, false);
    }

    public void shrinkOverlayRight() {
        shrinkOverlay(true, true);
    }

    private void shrinkOverlay(boolean horizontal, boolean forward) {
        Rectangle area = overlayArea();
        if (area == null || pendingUiHintQuery != null ||
            currentMode.target().follows() == Follows.OVERLAY_CENTER &&
            mouseManager.jumping(horizontal, forward))
            return;
        areaOverride = new Rectangle(
                horizontal && forward ? area.x() + area.width() / 2 : area.x(),
                !horizontal && forward ? area.y() + area.height() / 2 : area.y(),
                horizontal ? area.width() / 2 + area.width() % 2 : area.width(),
                horizontal ? area.height() : area.height() / 2 + area.height() % 2);
        modeChanged(currentMode);
    }

    public void moveOverlayToAreaAbove() {
        moveOverlayToArea(false, false);
    }

    public void moveOverlayToAreaBelow() {
        moveOverlayToArea(false, true);
    }

    public void moveOverlayToAreaLeft() {
        moveOverlayToArea(true, false);
    }

    public void moveOverlayToAreaRight() {
        moveOverlayToArea(true, true);
    }

    private void moveOverlayToArea(boolean horizontal, boolean forward) {
        Rectangle area = overlayArea();
        if (area == null || pendingUiHintQuery != null ||
            currentMode.target().follows() == Follows.OVERLAY_CENTER &&
            mouseManager.jumping(horizontal, forward))
            return;
        int direction = forward ? 1 : -1;
        double centerX = area.center().x() + (horizontal ? direction * area.width() : 0);
        double centerY = area.center().y() + (horizontal ? 0 : direction * area.height());
        Point center = nearestScreenPoint(centerX, centerY);
        areaOverride = new Rectangle((int) center.x() - area.width() / 2,
                (int) center.y() - area.height() / 2, area.width(), area.height());
        modeChanged(currentMode);
    }

    public void scan() {
        scan(screenSettledAfterWheel);
    }

    private void scan(boolean afterWheel) {
        HintMeshConfiguration hintMeshConfiguration = currentMode.hintMesh();
        if (!showsUiHints(hintMeshConfiguration))
            return;
        cancelPendingUiHintQuery();
        pendingUiHintQuery = pendingUiHintQuery(hintMeshConfiguration, currentZoom, screenFilter,
                afterWheel, afterWheel || screenChangeWait != null && screenChangeWait.moved());
        screenChangeWait = null;
        screenSettledAfterWheel = false;
    }

    public void moveTargetToMouse() {
        moveTargetTo(new Point(mouseX, mouseY));
    }

    public void moveTargetToChangeStart() {
        moveTargetToChange(true);
    }

    public void moveTargetToChangeEnd() {
        moveTargetToChange(false);
    }

    private void moveTargetToChange(boolean start) {
        TextChange change = previousRecognizedText.empty() ? null :
                previousRecognizedText.nearestChange(recognizedText, target());
        if (change == null) {
            commandFailed = true;
            return;
        }
        moveTargetTo((start ? change.start() : change.end()).cell().center());
    }

    public void moveTargetToLastSelectedHint() {
        if (lastSelectedHotspot == null)
            return;
        moveTargetTo(lastSelectedHotspot);
    }

    public void moveTargetToOverlayCenter() {
        Point overlayCenter = overlayCenter();
        if (overlayCenter == null)
            return;
        moveTargetTo(overlayCenter);
    }

    public void moveTargetToFirstHint(int multiplier) {
        Point firstHintHotspot = firstHintHotspot(multiplier);
        if (firstHintHotspot == null)
            commandFailed = true;
        else
            moveTargetTo(firstHintHotspot);
    }

    /**
     * The hotspot of the n-th hint that the typed selection keys keep, or of the last one. Null
     * without such a hint.
     */
    private Point firstHintHotspot(int multiplier) {
        if (hintMesh == null)
            return null;
        List<Key> selectedKeySequence = hintMesh.selectedKeySequence();
        List<Rectangle> cells = hintMesh.hints().stream()
                .filter(hint -> hasCell(hint) && hint.startsWith(selectedKeySequence))
                .map(hint -> unzoomedHintCell(hint, currentZoom))
                .toList();
        if (cells.isEmpty())
            return null;
        Rectangle cell = cells.get(Math.min(Math.max(1, multiplier), cells.size()) - 1);
        return hotspotByCell(List.of(cell)).get(cell);
    }

    public void moveTargetToCellCenter() {
        moveTargetToNearestCell(nearestCellCenter(target()));
    }

    public void moveTargetToCellTop() {
        moveTargetToNearestCellEdge(false, false);
    }

    public void moveTargetToCellBottom() {
        moveTargetToNearestCellEdge(false, true);
    }

    public void moveTargetToCellLeft() {
        moveTargetToNearestCellEdge(true, false);
    }

    public void moveTargetToCellRight() {
        moveTargetToNearestCellEdge(true, true);
    }

    public void moveTargetToNextObjectStart(TextObject textObject, int multiplier) {
        RecognizedText text = viewportOrAreaText();
        moveTargetToCharacterCenter(text.nextObjectStartCenter(textObject, target(), multiplier));
        targetPastTextEnd = text.pastLastObjectStart(textObject, target());
    }

    public void moveTargetToPreviousObjectStart(TextObject textObject, int multiplier) {
        moveTargetToCharacterCenter(
                viewportOrAreaText().previousObjectStartCenter(textObject, target(), multiplier));
    }

    public void moveTargetToNextObjectEnd(TextObject textObject, int multiplier) {
        moveTargetToObjectEndCenter(textObject,
                viewportOrAreaText().nextObjectEndCenter(textObject, target(), multiplier));
    }

    public void moveTargetToPreviousObjectEnd(TextObject textObject, int multiplier) {
        moveTargetToObjectEndCenter(textObject,
                viewportOrAreaText().previousObjectEndCenter(textObject, target(), multiplier));
    }

    public void moveTargetToObjectStart(TextObject textObject, int multiplier) {
        moveTargetToCharacterCenter(
                viewportOrAreaText().objectStartCenter(textObject, target(), multiplier));
    }

    public void moveTargetToObjectEnd(TextObject textObject, int multiplier) {
        moveTargetToObjectEndCenter(textObject,
                viewportOrAreaText().objectEndCenter(textObject, target(), multiplier));
    }

    public void moveTargetToObjectMiddle(TextObject textObject, int multiplier) {
        moveTargetToCharacterCenter(
                viewportOrAreaText().objectMiddleCenter(textObject, target(), multiplier));
    }

    public void moveTargetToObjectColumn(TextObject textObject, int multiplier) {
        moveTargetToCharacterCenter(
                viewportOrAreaText().objectColumnCenter(textObject, target(), multiplier));
    }

    public void moveTargetToFirstObject(TextObject textObject, int multiplier) {
        moveTargetToCharacterCenter(
                viewportOrAreaText().firstObjectCenter(textObject, multiplier));
    }

    public void moveTargetToMiddleObject(TextObject textObject, int multiplier) {
        moveTargetToCharacterCenter(
                viewportOrAreaText().middleObjectCenter(textObject, multiplier));
    }

    public void moveTargetToLastObject(TextObject textObject, int multiplier) {
        moveTargetToCharacterCenter(
                viewportOrAreaText().lastObjectCenter(textObject, multiplier));
    }

    private void moveTargetToObjectEndCenter(TextObject textObject, Point objectEndCenter) {
        moveTargetToCharacterCenter(objectEndCenter);
        if (textObject == TextObject.LINE && objectEndCenter != null)
            keepVerticalNudgeColumn(objectEndCenter, Integer.MAX_VALUE);
    }

    public void moveTargetToMatchingBracket() {
        moveTargetToCharacterCenter(viewportOrAreaText().matchingBracketCenter(target()));
    }

    public void moveTargetToBracketOuterStart(BracketPair bracketPair, int multiplier) {
        moveTargetToCharacterCenter(
                viewportOrAreaText().bracketOuterStartCenter(bracketPair, target(), multiplier));
    }

    public void moveTargetToBracketOuterEnd(BracketPair bracketPair, int multiplier) {
        moveTargetToCharacterCenter(
                viewportOrAreaText().bracketOuterEndCenter(bracketPair, target(), multiplier));
    }

    public void moveTargetToRangeStart() {
        moveTargetToRangeCharacter(true);
    }

    public void moveTargetToRangeEnd() {
        moveTargetToRangeCharacter(false);
    }

    public void moveToRangeStart() {
        moveToRangeCharacter(true);
    }

    public void moveToRangeEnd() {
        moveToRangeCharacter(false);
    }

    private void moveToRangeCharacter(boolean first) {
        if (rangeCharacterOutOfArea(first)) {
            commandFailed = true;
            return;
        }
        if (mouseFollowsTarget(currentMode)) {
            moveTargetToRangeCharacter(first);
            return;
        }
        List<TextCharacter> rangeCharacters = rangeCharacters();
        if (!rangeCharacters.isEmpty())
            moveTo((first ? rangeCharacters.getFirst() : rangeCharacters.getLast())
                    .cell().center());
    }

    /** The target is in the area: only the other end can be out of it, after a scroll. */
    private boolean rangeCharacterOutOfArea(boolean first) {
        if (rangeOtherEnd == null)
            return false;
        Rectangle area = viewportOrArea();
        return first ? rangeOtherEnd.y() < area.y() :
                rangeOtherEnd.y() >= area.y() + area.height();
    }

    private void moveTargetToRangeCharacter(boolean first) {
        List<TextCharacter> rangeCharacters = rangeCharacters();
        if (rangeCharacters.isEmpty()) {
            moveTargetToCharacterCenter(null);
            return;
        }
        TextCharacter firstCharacter = rangeCharacters.getFirst();
        TextCharacter lastCharacter = rangeCharacters.getLast();
        if (rangeOtherEnd != null)
            rangeOtherEnd = (first ? lastCharacter : firstCharacter).cell().center();
        moveTargetToCharacterCenter(
                (first ? firstCharacter : lastCharacter).cell().center());
    }

    public void moveRangeToObject(TextObject textObject, boolean outer, int multiplier) {
        if (rangeOtherEnd == null)
            return;
        RecognizedText text = viewportOrAreaText();
        Point otherEnd = rangeOtherEndInArea(text, currentMode.hintMesh().rangeRectangleEnabled());
        moveRangeTo(text.objectRange(textObject, outer, target(), otherEnd, multiplier), otherEnd);
    }

    public void moveRangeToBracketPair(BracketPair bracketPair, boolean outer, int multiplier) {
        if (rangeOtherEnd == null)
            return;
        RecognizedText text = viewportOrAreaText();
        Point otherEnd = rangeOtherEndInArea(text, currentMode.hintMesh().rangeRectangleEnabled());
        moveRangeTo(text.bracketRange(bracketPair, outer, target(), otherEnd, multiplier),
                otherEnd);
    }

    public void moveRangeToQuotes(String quote, boolean outer, int multiplier) {
        if (rangeOtherEnd == null)
            return;
        RecognizedText text = viewportOrAreaText();
        Point otherEnd = rangeOtherEndInArea(text, currentMode.hintMesh().rangeRectangleEnabled());
        moveRangeTo(text.quoteRange(quote, outer, target(), otherEnd, multiplier), otherEnd);
    }

    public void moveRangeToTag(boolean outer, int multiplier) {
        if (rangeOtherEnd == null)
            return;
        RecognizedText text = viewportOrAreaText();
        Point otherEnd = rangeOtherEndInArea(text, currentMode.hintMesh().rangeRectangleEnabled());
        moveRangeTo(text.tagRange(outer, target(), otherEnd, multiplier), otherEnd);
    }

    public void moveRangeToMatch(boolean forward, int multiplier) {
        if (rangeOtherEnd == null)
            return;
        RecognizedText text = recognizedText;
        Point otherEnd = rangeOtherEndInArea(text, currentMode.hintMesh().rangeRectangleEnabled());
        List<TextMatch> matches = overlayTextMatches();
        moveRangeTo(matches.isEmpty() ? null :
                text.matchRange(matches, forward, target(), otherEnd, multiplier,
                        overlayPattern.cycleWrapEnabled()), otherEnd);
    }

    private void moveRangeTo(Range range, Point otherEnd) {
        if (range != null && !range.otherEnd().equals(otherEnd)) {
            rangeOtherEnd = range.otherEnd();
            rangeKeptLines = List.of();
        }
        moveTargetToCharacterCenter(range == null ? null : range.target());
    }

    public void swapRange() {
        if (rangeOtherEnd == null)
            return;
        Point target = target();
        moveTargetTo(rangeOtherEnd);
        rangeOtherEnd = target;
    }

    public void swapRangeColumns() {
        if (rangeOtherEnd == null)
            return;
        Point target = target();
        moveTargetTo(new Point(rangeOtherEnd.x(), target.y()));
        rangeOtherEnd = new Point(target.x(), rangeOtherEnd.y());
    }

    public void copyRange(Platform platform) {
        String rangeText = rangeText();
        if (rangeText != null)
            copy(rangeText, rangeLineRectangles(), platform);
    }

    public void copyRangePattern(boolean wholeWord, Platform platform) {
        String rangeText = rangeText();
        if (rangeText != null)
            copy(MatchPattern.literalRegularExpression(rangeText, wholeWord),
                    rangeLineRectangles(), platform);
    }

    /** The object at the target, or at the last character of the target match. */
    public void copyObject(TextObject textObject, Platform platform) {
        if (currentMode.hintMesh().type().type() != HintMeshTypeType.UI_OCR)
            return;
        Rectangle lastMatchCell =
                targetMatch().map(match -> match.matchCells().getLast()).orElse(null);
        Point point = lastMatchCell == null ? target() : recognizedText.cellCharacterCenter(
                lastMatchCell, new Point(cellCoordinate(lastMatchCell, 1, true),
                        cellCoordinate(lastMatchCell, 0.5, false)));
        List<List<TextCharacter>> lines = RecognizedText.lines(
                viewportOrAreaText().rangeCharacters(point, point, textObject, false, true,
                        false));
        if (!lines.isEmpty())
            copy(RecognizedText.rangeText(lines, textObject, false), lineRectangles(lines),
                    platform);
    }

    /** Null without text in the range. */
    private String rangeText() {
        List<List<TextCharacter>> rangeLines = rangeLines();
        if (rangeLines.isEmpty())
            return null;
        HintMeshConfiguration hintMeshConfiguration = currentMode.hintMesh();
        return RecognizedText.rangeText(rangeLines, hintMeshConfiguration.rangeUnit(),
                hintMeshConfiguration.rangeRectangleEnabled());
    }

    private void copy(String text, List<Rectangle> lineRectangles, Platform platform) {
        copiedText = text;
        lastCopyLineRectangles = lineRectangles;
        if (copyDestinationRegister.equals(clipboardRegister))
            platform.setClipboardText(text);
        else
            setRegisterText(copyDestinationRegister, null, text);
    }

    public String copiedText() {
        return copiedText;
    }

    public void copyRegister(String registerName, Key comboCompletingKey, Platform platform) {
        copy(registerName.equals(clipboardRegister) ? platform.clipboardText() :
                registerText(registerName, comboCompletingKey), List.of(), platform);
    }

    public void convertRegisterText(String registerName, TextConversion conversion,
                                    int multiplier, Key comboCompletingKey, Platform platform) {
        Indent indent = currentMode.hintMesh().indent();
        convertRegisterText(registerName, text -> conversion.convert(text, multiplier, indent),
                comboCompletingKey, platform);
    }

    public void replaceRegisterMatches(String registerName, ReplacedMatches replacedMatches,
                                       Key comboCompletingKey, Platform platform) {
        MatchPattern pattern = matchPattern(currentMode.hintMesh());
        if (pattern == null) {
            commandFailed = true;
            return;
        }
        String replacement = pasteSourceText(platform);
        convertRegisterText(registerName,
                text -> pattern.replaced(text, replacement, replacedMatches),
                comboCompletingKey, platform);
    }

    public void replaceRegisterCharacters(String registerName, Key comboCompletingKey,
                                          Platform platform) {
        String replacement = pasteSourceText(platform);
        convertRegisterText(registerName, text -> charactersReplaced(text, replacement),
                comboCompletingKey, platform);
    }

    public void formatRegisterText(String registerName, Key comboCompletingKey,
                                   Platform platform) {
        int textWidth = currentMode.hintMesh().textWidth();
        convertRegisterText(registerName, text -> TextConversion.formattedLines(text, textWidth),
                comboCompletingKey, platform);
    }

    public void matchRegisterIndent(String registerName, Key comboCompletingKey,
                                    Platform platform) {
        IndentCharacter indentCharacter = currentMode.hintMesh().indent().character();
        String pasteSourceText = pasteSourceText(platform);
        convertRegisterText(registerName,
                text -> TextConversion.linesWithIndentOf(text, pasteSourceText, indentCharacter),
                comboCompletingKey, platform);
    }

    public void sortRegisterLines(String registerName, Key comboCompletingKey,
                                  Platform platform) {
        Sort sort = currentMode.hintMesh().sort();
        convertRegisterText(registerName, text -> TextConversion.sortedLines(text, sort),
                comboCompletingKey, platform);
    }

    private String pasteSourceText(Platform platform) {
        return pasteSourceRegister.equals(clipboardRegister) ? platform.clipboardText() :
                registerText(pasteSourceRegister);
    }

    /** Null for a text of line breaks only. */
    private static String charactersReplaced(String text, String replacement) {
        if (text.chars().allMatch(character -> character == '\r' || character == '\n'))
            return null;
        StringBuilder replaced = new StringBuilder();
        text.codePoints().forEach(codePoint -> {
            if (codePoint == '\r' || codePoint == '\n')
                replaced.appendCodePoint(codePoint);
            else
                replaced.append(replacement);
        });
        return replaced.toString();
    }

    private void convertRegisterText(String registerName, UnaryOperator<String> conversion,
                                     Key comboCompletingKey, Platform platform) {
        if (!registerName.equals(clipboardRegister)) {
            String converted = conversion.apply(registerText(registerName, comboCompletingKey));
            if (converted == null)
                commandFailed = true;
            else
                setRegisterText(registerName, comboCompletingKey, converted);
            return;
        }
        pendingClipboardConversion = new PendingClipboardConversion(conversion, platform,
                clock.now().plus(clipboardConversionTimeout));
        if (otherAppClipboardText != null)
            convertClipboard();
    }

    public void clipboardChanged(String text, boolean copiedByOtherApp) {
        otherAppClipboardText = copiedByOtherApp ? text : null;
        if (copiedByOtherApp && pendingClipboardConversion != null)
            convertClipboard();
    }

    private void convertClipboard() {
        PendingClipboardConversion pending = pendingClipboardConversion;
        pendingClipboardConversion = null;
        String converted = pending.conversion().apply(otherAppClipboardText);
        if (converted == null)
            commandFailed = true;
        else
            pending.platform().setClipboardText(converted);
    }

    public boolean convertingClipboard() {
        return pendingClipboardConversion != null;
    }

    private List<TextCharacter> rangeCharacters() {
        HintMeshConfiguration hintMeshConfiguration = currentMode.hintMesh();
        if (hintMeshConfiguration.type().type() != HintMeshTypeType.UI_OCR)
            return List.of();
        boolean rangeRectangleEnabled = hintMeshConfiguration.rangeRectangleEnabled();
        RecognizedText text = viewportOrAreaText();
        Point target = target();
        return text.rangeCharacters(target,
                rangeOtherEnd == null ? target : rangeOtherEndInArea(text, rangeRectangleEnabled),
                hintMeshConfiguration.rangeUnit(), rangeRectangleEnabled,
                hintMeshConfiguration.rangeEndIncluded() || targetPastTextEnd,
                rectangleReachesLineEnd());
    }

    private boolean rectangleReachesLineEnd() {
        return target().equals(lastVerticalNudgePoint) &&
               verticalNudgeColumnX == Integer.MAX_VALUE;
    }

    private Point rangeOtherEndInArea(RecognizedText text, boolean rangeRectangleEnabled) {
        Rectangle area = viewportOrArea();
        boolean above = rangeOtherEnd.y() < area.y();
        if (!above && rangeOtherEnd.y() < area.y() + area.height())
            return rangeOtherEnd;
        List<TextCharacter> areaCharacters = text.charactersIn(area);
        if (areaCharacters.isEmpty())
            return rangeOtherEnd;
        Point edgeCharacterCenter = (above ? areaCharacters.getFirst() :
                areaCharacters.getLast()).cell().center();
        return rangeRectangleEnabled ? new Point(rangeOtherEnd.x(), edgeCharacterCenter.y()) :
                edgeCharacterCenter;
    }

    /** The lines that a scroll moved out of the area are on the side of the other end. */
    private List<List<TextCharacter>> rangeLines() {
        List<List<TextCharacter>> rangeLines =
                new ArrayList<>(RecognizedText.lines(rangeCharacters()));
        if (rangeKeptLines.isEmpty())
            return rangeLines;
        boolean above = rangeOtherEnd.y() < viewportOrArea().y();
        List<List<TextCharacter>> keptLines = rangeKeptLines.stream()
                .map(line -> line.stream().filter(character -> inRange(character, above)).toList())
                .filter(line -> !line.isEmpty())
                .toList();
        rangeLines.addAll(above ? 0 : rangeLines.size(), keptLines);
        return rangeLines;
    }

    private void keepRangeText(RecognizedText previousText, Offset offset) {
        Point previousRangeOtherEnd = rangeOtherEnd;
        rangeOtherEnd = new Point(rangeOtherEnd.x() + offset.x(),
                rangeOtherEnd.y() + offset.y());
        Rectangle area = viewportOrArea();
        boolean above = rangeOtherEnd.y() < area.y();
        boolean below = rangeOtherEnd.y() >= area.y() + area.height();
        if (!above && !below) {
            rangeKeptLines = List.of();
            return;
        }
        if (rangeKeptLines.isEmpty()) {
            RecognizedText previousAreaText = previousText.textIn(area);
            rangeOtherEndTextFollowState = new TextFollowState(
                    (previousAreaText.empty() ? previousText : previousAreaText)
                            .nearbyText(previousRangeOtherEnd, savedPositionNearbyLineCount),
                    previousRangeOtherEnd, previousText, area);
        }
        List<List<TextCharacter>> candidateLines =
                new ArrayList<>(RecognizedText.lines(previousText.charactersIn(area)));
        candidateLines.addAll(above ? 0 : candidateLines.size(), rangeKeptLines);
        List<List<TextCharacter>> keptLines = new ArrayList<>();
        for (List<TextCharacter> candidateLine : candidateLines) {
            List<TextCharacter> keptLine = new ArrayList<>();
            for (TextCharacter candidate : candidateLine) {
                TextCharacter character = movedCharacter(candidate, offset);
                Rectangle characterCell = character.cell();
                boolean partlyOut = above ? characterCell.y() < area.y() :
                        characterCell.y() + characterCell.height() >
                        area.y() + area.height();
                if (partlyOut && distanceFromOtherEnd(character, above) >
                                 -characterCell.height() / 2d)
                    keptLine.add(character);
            }
            if (!keptLine.isEmpty())
                keptLines.add(keptLine);
        }
        rangeKeptLines = keptLines;
    }

    private double distanceFromOtherEnd(TextCharacter character, boolean above) {
        double characterY = character.cell().center().y();
        return above ? characterY - rangeOtherEnd.y() : rangeOtherEnd.y() - characterY;
    }

    private boolean inRange(TextCharacter keptCharacter, boolean above) {
        double characterX = keptCharacter.cell().center().x();
        double targetX = target().x();
        if (currentMode.hintMesh().rangeRectangleEnabled())
            return characterX >= Math.min(rangeOtherEnd.x(), targetX) &&
                   (rectangleReachesLineEnd() ||
                    characterX <= Math.max(rangeOtherEnd.x(), targetX));
        if (currentMode.hintMesh().rangeUnit() == TextObject.LINE ||
            distanceFromOtherEnd(keptCharacter, above) >=
            keptCharacter.cell().height() / 2d)
            return true;
        return above ? characterX >= rangeOtherEnd.x() : characterX <= rangeOtherEnd.x();
    }

    private static TextCharacter movedCharacter(TextCharacter character, Offset offset) {
        Rectangle cell = character.cell();
        Rectangle letterRectangle = character.letterRectangle();
        return new TextCharacter(character.text(),
                new Rectangle(cell.x() + offset.x(), cell.y() + offset.y(), cell.width(),
                        cell.height()),
                new Rectangle(letterRectangle.x() + offset.x(),
                        letterRectangle.y() + offset.y(), letterRectangle.width(),
                        letterRectangle.height()),
                character.lineIndex(), character.longWordStart(), character.keyword(),
                character.sentenceStart(), character.blockLeft() + offset.x(),
                character.firstColumn(), character.lastColumn());
    }

    private void loseRange() {
        rangeOtherEnd = target();
        rangeKeptLines = List.of();
        rangeLost = true;
    }

    private List<Rectangle> rangeLineRectangles() {
        return lineRectangles(RecognizedText.lines(rangeCharacters()));
    }

    private static List<Rectangle> lineRectangles(List<List<TextCharacter>> lines) {
        List<Rectangle> lineCells =
                lines.stream()
                     .map(line -> Rectangle.union(
                             line.stream().map(TextCharacter::cell).toList()))
                     .toList();
        List<Rectangle> lineRectangles = new ArrayList<>();
        for (int lineIndex = 0; lineIndex < lines.size(); lineIndex++) {
            Rectangle lineCell = lineCells.get(lineIndex);
            Rectangle lineLetterRectangle = Rectangle.union(lines.get(lineIndex).stream()
                    .map(TextCharacter::letterRectangle).toList());
            int lineCellBottom = lineCell.y() + lineCell.height();
            boolean cellMeetsPreviousLineCell = lineIndex > 0 &&
                    lineCells.get(lineIndex - 1).y() + lineCells.get(lineIndex - 1).height() ==
                    lineCell.y();
            boolean cellMeetsNextLineCell = lineIndex < lines.size() - 1 &&
                    lineCellBottom == lineCells.get(lineIndex + 1).y();
            int top = cellMeetsPreviousLineCell ? lineCell.y() : lineLetterRectangle.y();
            int bottom = cellMeetsNextLineCell ? lineCellBottom :
                    lineLetterRectangle.y() + lineLetterRectangle.height();
            lineRectangles.add(new Rectangle(lineLetterRectangle.x(), top,
                    lineLetterRectangle.width(), bottom - top));
        }
        return lineRectangles;
    }

    private void moveTargetToCharacterCenter(Point characterCenter) {
        if (currentMode.hintMesh().type().type() != HintMeshTypeType.UI_OCR)
            return;
        if (characterCenter == null)
            commandFailed = true;
        else
            moveTargetTo(characterCenter);
    }

    public void nudgeTargetUp(int multiplier) {
        nudgeTarget(false, false, multiplier);
    }

    public void nudgeTargetDown(int multiplier) {
        nudgeTarget(false, true, multiplier);
    }

    public void nudgeTargetLeft(int multiplier) {
        nudgeTarget(true, false, multiplier);
    }

    public void nudgeTargetRight(int multiplier) {
        nudgeTarget(true, true, multiplier);
    }

    private void nudgeTarget(boolean horizontal, boolean forward, int multiplier) {
        MovementConfiguration movement = mouseFollowsTarget(currentMode) ?
                currentMode.mouse() : currentMode.target();
        NudgedPoint nudged = nudgedPoint(target(), movement, horizontal, forward, multiplier);
        moveTargetTo(nudged.point());
        scrollAtLastCell(new RemainingNudge(movement, true, horizontal, forward,
                nudged.remainingCellCount()), nudged.viewportMayEnd());
    }

    private record NudgedPoint(Point point, long remainingCellCount, boolean viewportMayEnd) {
    }

    private NudgedPoint nudgedPoint(Point point, MovementConfiguration movement,
                                    boolean horizontal, boolean forward, int multiplier) {
        long nudgeCount = Math.max(1, multiplier);
        if (movement.nudgeUnit() == NudgeUnit.CELL)
            return cellNudgedPoint(point, nudgeCount * (long) movement.nudgeDistance(),
                    movement.nudgeLeavesBlockAtLastCell(),
                    horizontal, forward, nudgeScrolls(movement, horizontal));
        double distance;
        if (movement.nudgeUnit() == NudgeUnit.AREA) {
            Rectangle area = overlayArea();
            if (area == null) {
                commandFailed = true;
                return new NudgedPoint(point, 0, false);
            }
            distance = movement.nudgeDistance() * (horizontal ? area.width() : area.height());
        }
        else
            distance = movement.nudgeDistance() *
                       screenManager.nearestScreenContaining(point.x(), point.y()).scale();
        long signedDistance = (forward ? 1 : -1) * Math.round(nudgeCount * distance);
        return new NudgedPoint(screenManager.movedPoint(point, horizontal ? signedDistance : 0,
                horizontal ? 0 : signedDistance), 0, false);
    }

    private NudgedPoint cellNudgedPoint(Point point, long cellCount, boolean leavesBlockAtLastCell,
                                        boolean horizontal, boolean forward,
                                        boolean stopsWhereViewportMayEnd) {
        List<Rectangle> cells = cells();
        if (cells == null || cells.isEmpty()) {
            commandFailed = true;
            return new NudgedPoint(point, 0, false);
        }
        Rectangle cell = nearestCell(cells, point);
        if (horizontal && currentMode.hintMesh().type().type() == HintMeshTypeType.UI_OCR &&
            currentMode.hintMesh().type().unit() == OcrUnit.CHARACTER) {
            Point lineCharacterCenter =
                    viewportOrAreaText().lineCharacterCenter(point, cellCount, forward);
            if (lineCharacterCenter == null && leavesBlockAtLastCell)
                lineCharacterCenter =
                        viewportOrAreaText().nudgedBlockLineCharacterCenter(point, forward);
            if (lineCharacterCenter == null) {
                commandFailed = true;
                return new NudgedPoint(cell.center(), 0, false);
            }
            return new NudgedPoint(lineCharacterCenter, 0, false);
        }
        double columnX = point.equals(lastVerticalNudgePoint) ? verticalNudgeColumnX : point.x();
        long movedCellCount = 0;
        boolean viewportMayEnd = false;
        while (movedCellCount < cellCount) {
            Rectangle nextCell = nextCell(cells, cell, horizontal, forward,
                    new Point(columnX, point.y()));
            viewportMayEnd = stopsWhereViewportMayEnd && nextCell != null &&
                             viewportMayEndBetween(cell, nextCell, columnX);
            if (nextCell == null || viewportMayEnd)
                break;
            cell = nextCell;
            movedCellCount++;
        }
        if (movedCellCount == 0) {
            commandFailed = true;
            return new NudgedPoint(point, cellCount, viewportMayEnd);
        }
        Point nudgedPoint = cellHotspot(cell, cell.center(), screenManager.screens(),
                currentMode.hintMesh().type());
        if (!horizontal)
            keepVerticalNudgeColumn(nudgedPoint, columnX);
        return new NudgedPoint(nudgedPoint, cellCount - movedCellCount, viewportMayEnd);
    }

    private boolean viewportMayEndBetween(Rectangle cell, Rectangle nextCell, double columnX) {
        if (viewport() != null || currentMode.hintMesh().type().unit() == OcrUnit.BLOCK)
            return false;
        Point cellCenter = cell.center();
        Rectangle windowRectangle = overlay.activeWindowRectangle();
        return recognizedText.viewportMayEndBetween(cellCenter, nextCell.center(), columnX,
                windowRectangle.contains(cellCenter.x(), cellCenter.y()) ? windowRectangle :
                        uiElementQueryArea);
    }

    private void keepVerticalNudgeColumn(Point point, double columnX) {
        lastVerticalNudgePoint = new Point(Math.round(point.x()), Math.round(point.y()));
        verticalNudgeColumnX = columnX;
    }

    private Rectangle nextCell(List<Rectangle> cells, Rectangle cell, boolean horizontal,
                               boolean forward, Point seriesStart) {
        if (currentMode.hintMesh().type().type() == HintMeshTypeType.UI_OCR &&
            currentMode.hintMesh().type().unit() == OcrUnit.BLOCK) {
            Rectangle block = recognizedText.nudgedBlockRectangle(cell, seriesStart,
                    horizontal, forward);
            return block == null ? null : nearestCell(cells, block.center());
        }
        if (currentMode.hintMesh().type().type() == HintMeshTypeType.UI_OCR) {
            RecognizedText text = viewportOrAreaText();
            if (text.empty())
                return null;
            Rectangle line = horizontal ?
                    nearestCell(text.lineRectangles(), cell.center()) :
                    text.nudgedLineRectangle(cell.center(), forward, seriesStart.x());
            if (line == null)
                return null;
            Predicate<Rectangle> inLine =
                    candidate -> line.contains(candidate.center().x(), candidate.center().y());
            return horizontal ? nextCellInRow(cells, cell, forward, inLine) :
                    cellNearestToColumn(cells, seriesStart.x(), inLine);
        }
        if (horizontal)
            return nextCellInRow(cells, cell, forward, candidate -> inRow(candidate, cell));
        Rectangle rowCell = nextRowCell(cells, cell, forward);
        return rowCell == null ? null :
                cellNearestToColumn(cells, seriesStart.x(),
                        candidate -> inRow(candidate, rowCell));
    }

    private static Rectangle nextRowCell(List<Rectangle> cells, Rectangle cell, boolean forward) {
        Rectangle rowCell = null;
        double rowDistance = Double.MAX_VALUE;
        for (Rectangle candidate : cells) {
            double distance = (forward ? 1 : -1) * (candidate.center().y() - cell.center().y());
            if (distance > 0 && distance < rowDistance && !inRow(candidate, cell)) {
                rowCell = candidate;
                rowDistance = distance;
            }
        }
        return rowCell;
    }

    private static Rectangle nextCellInRow(List<Rectangle> cells, Rectangle cell,
                                           boolean forward, Predicate<Rectangle> inRow) {
        Rectangle nextCell = null;
        double nextDistance = Double.MAX_VALUE;
        for (Rectangle candidate : cells) {
            double distance = (forward ? 1 : -1) * (candidate.center().x() - cell.center().x());
            if (distance > 0 && distance < nextDistance && inRow.test(candidate)) {
                nextCell = candidate;
                nextDistance = distance;
            }
        }
        return nextCell;
    }

    private static Rectangle cellNearestToColumn(List<Rectangle> cells, double columnX,
                                                 Predicate<Rectangle> inRow) {
        Rectangle nearestCell = null;
        double nearestDistance = Double.MAX_VALUE;
        for (Rectangle candidate : cells) {
            double distance = Math.abs(Math.clamp(columnX, candidate.x(),
                    candidate.x() + candidate.width()) - columnX);
            if (distance < nearestDistance && inRow.test(candidate)) {
                nearestCell = candidate;
                nearestDistance = distance;
            }
        }
        return nearestCell;
    }

    private static boolean inRow(Rectangle cell, Rectangle rowCell) {
        double centerY = cell.center().y();
        return centerY >= rowCell.y() && centerY < rowCell.y() + rowCell.height();
    }

    public boolean hotspotsCentered() {
        return cellXPercent == 0.5 && cellYPercent == 0.5 && hotspotXOffset == 0 &&
               hotspotYOffset == 0;
    }

    public void nudgeHotspotsUp(int multiplier) {
        nudgeHotspots(false, false, multiplier);
    }

    public void nudgeHotspotsDown(int multiplier) {
        nudgeHotspots(false, true, multiplier);
    }

    public void nudgeHotspotsLeft(int multiplier) {
        nudgeHotspots(true, false, multiplier);
    }

    public void nudgeHotspotsRight(int multiplier) {
        nudgeHotspots(true, true, multiplier);
    }

    public void startMoveHotspotsUp() {
        updateHotspotMove();
        hotspotMover.startMoveUp();
    }

    public void startMoveHotspotsDown() {
        updateHotspotMove();
        hotspotMover.startMoveDown();
    }

    public void startMoveHotspotsLeft() {
        updateHotspotMove();
        hotspotMover.startMoveLeft();
    }

    public void startMoveHotspotsRight() {
        updateHotspotMove();
        hotspotMover.startMoveRight();
    }

    public void stopMoveHotspotsUp() {
        updateHotspotMove();
        hotspotMover.stopMoveUp();
    }

    public void stopMoveHotspotsDown() {
        updateHotspotMove();
        hotspotMover.stopMoveDown();
    }

    public void stopMoveHotspotsLeft() {
        updateHotspotMove();
        hotspotMover.stopMoveLeft();
    }

    public void stopMoveHotspotsRight() {
        updateHotspotMove();
        hotspotMover.stopMoveRight();
    }

    public boolean hotspotsMoving() {
        return hotspotMover.moving();
    }

    public void stopCommands() {
        updateTargetMove();
        updateHotspotMove();
        targetMover.stopMoves();
        hotspotMover.stopMoves();
    }

    private void nudgeHotspots(boolean horizontal, boolean forward, int multiplier) {
        double distance = (forward ? 1 : -1) * Math.max(1, multiplier) *
                          currentMode.hotspots().movement().nudgeDistance();
        moveHotspots(horizontal ? distance : 0, horizontal ? 0 : distance);
    }

    private void moveHotspots(double xDistance, double yDistance) {
        if (hintMesh == null && pendingUiHintQuery == null)
            return;
        double xOffset = hotspotOffset(hotspotXOffset + xDistance, true);
        double yOffset = hotspotOffset(hotspotYOffset + yDistance, false);
        if (xOffset == hotspotXOffset && yOffset == hotspotYOffset)
            return;
        hotspotXOffset = xOffset;
        hotspotYOffset = yOffset;
        showSavedHintsAndHotspots();
    }

    private double hotspotOffset(double offset, boolean horizontal) {
        if (pendingUiHintQuery != null)
            return offset;
        Set<Screen> screens = screenManager.screens();
        double minOffset = Double.POSITIVE_INFINITY;
        double maxOffset = Double.NEGATIVE_INFINITY;
        for (Hint hint : hintMesh.hints()) {
            if (!hasHotspot(hint) || hintMesh.savedHints().contains(hint))
                continue;
            Point center = unzoomedHintCenter(hint, currentZoom);
            Screen screen = ScreenManager.nearestScreenContaining(screens, center.x(), center.y());
            Rectangle screenRectangle = screen.rectangle();
            double coordinate =
                    hotspotCoordinate(unzoomedHintCell(hint, currentZoom), horizontal);
            double start = horizontal ? screenRectangle.x() : screenRectangle.y();
            double end = start + (horizontal ? screenRectangle.width() : screenRectangle.height());
            minOffset = Math.min(minOffset, (start - coordinate) / screen.scale());
            maxOffset = Math.max(maxOffset, (end - coordinate) / screen.scale());
        }
        return minOffset > maxOffset ? offset : Math.clamp(offset, minOffset, maxOffset);
    }

    public void startMoveTargetUp() {
        updateTargetMove();
        if (mouseFollowsTarget(currentMode))
            mouseManager.startMoveUp();
        else
            targetMover.startMoveUp();
    }

    public void startMoveTargetDown() {
        updateTargetMove();
        if (mouseFollowsTarget(currentMode))
            mouseManager.startMoveDown();
        else
            targetMover.startMoveDown();
    }

    public void startMoveTargetLeft() {
        updateTargetMove();
        if (mouseFollowsTarget(currentMode))
            mouseManager.startMoveLeft();
        else
            targetMover.startMoveLeft();
    }

    public void startMoveTargetRight() {
        updateTargetMove();
        if (mouseFollowsTarget(currentMode))
            mouseManager.startMoveRight();
        else
            targetMover.startMoveRight();
    }

    public void stopMoveTargetUp() {
        updateTargetMove();
        if (targetMover.moving(false, false))
            targetMover.stopMoveUp();
        else
            mouseManager.stopMoveUp();
    }

    public void stopMoveTargetDown() {
        updateTargetMove();
        if (targetMover.moving(false, true))
            targetMover.stopMoveDown();
        else
            mouseManager.stopMoveDown();
    }

    public void stopMoveTargetLeft() {
        updateTargetMove();
        if (targetMover.moving(true, false))
            targetMover.stopMoveLeft();
        else
            mouseManager.stopMoveLeft();
    }

    public void stopMoveTargetRight() {
        updateTargetMove();
        if (targetMover.moving(true, true))
            targetMover.stopMoveRight();
        else
            mouseManager.stopMoveRight();
    }

    public boolean targetMoving() {
        return mouseFollowsTarget(currentMode) ? mouseManager.moving() :
                targetMover.moving();
    }

    private void updateTargetMove() {
        Instant now = clock.now();
        if (!now.isAfter(targetMoveTime))
            return;
        Offset move = targetMover.move(Duration.between(targetMoveTime, now).toNanos() / 1e9);
        targetMoveTime = now;
        if (move == null)
            return;
        double scale = screenManager.nearestScreenContaining(detachedTarget.x(),
                detachedTarget.y()).scale();
        detachedTarget = screenManager.movedPoint(detachedTarget, move.x() * scale,
                move.y() * scale);
    }

    private void updateHotspotMove() {
        Instant now = clock.now();
        if (!now.isAfter(hotspotMoveTime))
            return;
        Offset hotspotMove =
                hotspotMover.move(Duration.between(hotspotMoveTime, now).toNanos() / 1e9);
        hotspotMoveTime = now;
        if (hotspotMove != null)
            moveHotspots(hotspotMove.x(), hotspotMove.y());
    }

    public void update(double delta) {
        if (mouseManager.wheeling())
            mouseWheeled();
        long sentButtonEventCount = mouseManager.sentButtonEventCount();
        if (sentButtonEventCount != lastSentButtonEventCount) {
            lastSentButtonEventCount = sentButtonEventCount;
            inputSentToApp();
        }
        updateStillScreenWait();
        updateScreenChangeWait();
        if (pendingClipboardConversion != null &&
            !clock.now().isBefore(pendingClipboardConversion.waitEndTime())) {
            pendingClipboardConversion = null;
            commandFailed = true;
        }
        updateTargetMove();
        if (Duration.between(hotspotMoveTime, clock.now()).toNanos() / 1e9 >=
            Mousemaster.FRAME_INTERVAL)
            updateHotspotMove();
        updateBackgroundScan();
        centerGridOnAreaCenterPoint();
        if (!overlayAreaMovingTracked)
            return;
        overlayAreaFrameDelta += delta;
        if (overlayAreaFrameDelta >= Mousemaster.FRAME_INTERVAL) {
            overlayAreaFrameDelta = 0;
            boolean overlayAreaMoved = overlayAreaMoving;
            updateOverlayAreaMoving();
            if (overlayAreaMoved && !overlayAreaMoving)
                startScreenChangeWait(true);
        }
    }

    private void moveToNearestCellEdge(boolean horizontal, boolean forward) {
        if (mouseManager.jumping(horizontal, forward))
            return;
        moveToNearestCell(nearestCellEdge(new Point(mouseX, mouseY), horizontal, forward));
    }

    private void moveTargetToNearestCellEdge(boolean horizontal, boolean forward) {
        if (mouseFollowsTarget(currentMode) &&
            mouseManager.jumping(horizontal, forward))
            return;
        moveTargetToNearestCell(nearestCellEdge(target(), horizontal, forward));
    }

    private void moveToNearestCell(Point point) {
        if (point == null)
            return;
        moveTo(point);
    }

    private void moveTargetToNearestCell(Point point) {
        if (point == null)
            return;
        moveTargetTo(point);
    }

    private void centerGridOnAreaCenterPoint() {
        HintMeshConfiguration hintMeshConfiguration = currentMode.hintMesh();
        Area area = hintMeshConfiguration.type().area();
        if (hintMesh == null || hintMeshConfiguration.type().type() != HintMeshTypeType.GRID ||
            !area.centerOrDefault().isMouseOrTarget() ||
            areaCenterPoint(area.centerOrDefault()).equals(drawnAreaCenterPoint))
            return;
        if (area.size().source() == AreaSizeSource.LAST_SELECTED_HINT_CELL)
            recomputeTopLevelArea(area.size(), area.centerOrDefault());
        ScreenFilter newScreenFilter = screenFilter(hintMeshConfiguration);
        Zoom newZoom = zoom(currentMode);
        HintMesh newHintMesh = buildHintMesh(hintMeshConfiguration, currentMode.zoom(), newZoom,
                newScreenFilter, null, null, null, screenManager.activeScreen(), List.of());
        showHintMesh(currentMode, newHintMesh, newScreenFilter, newZoom, false);
    }

    private Point overlayCenter() {
        if (hintMesh == null || hintMesh.hints().isEmpty())
            return null;
        return unzoomedPoint(hintMeshCenter(hintMesh.hints(), hintMesh.selectedKeySequence()));
    }

    private Point nearestCellCenter(Point from) {
        List<Rectangle> cells = cells();
        if (cells == null || cells.isEmpty())
            return null;
        return nearestCell(cells, from).center();
    }

    public static Rectangle nearestCell(List<Rectangle> cells, Point from) {
        Rectangle nearestCell = null;
        double nearestSquaredDistance = Double.MAX_VALUE;
        for (Rectangle cell : cells) {
            double squaredDistance = cell.squaredDistanceTo(from.x(), from.y());
            if (squaredDistance < nearestSquaredDistance ||
                squaredDistance == nearestSquaredDistance &&
                (long) cell.width() * cell.height() <
                (long) nearestCell.width() * nearestCell.height()) {
                nearestCell = cell;
                nearestSquaredDistance = squaredDistance;
            }
        }
        return nearestCell;
    }

    private static double cellCoordinate(double coordinate, int start, int length) {
        return Math.clamp(coordinate, start, start + Math.max(0, length - 1));
    }

    /**
     * The edge on that side of the cell the point is in, the smallest one when the point is in
     * several, or else the nearest cell edge on that side of the point, or else, for a point in
     * no cell, the nearest edge on that side of a cell.
     */
    private Point nearestCellEdge(Point from, boolean horizontal, boolean forward) {
        List<Rectangle> cells = cells();
        if (cells == null || cells.isEmpty())
            return null;
        Optional<Rectangle> fromCell =
                cells.stream()
                     .filter(cell -> cell.contains(from.x(), from.y()))
                     .min(Comparator.comparingLong(cell -> (long) cell.width() * cell.height()));
        Point nearestCellEdge =
                fromCell.map(cell -> cellEdge(cell, from, horizontal, forward, true))
                        .or(() -> nearestCellEdge(cells, from, horizontal, forward, true))
                        .or(() -> fromCell.isPresent() ? Optional.empty() :
                                nearestCellEdge(cells, from, horizontal, forward, false))
                        .orElse(null);
        if (nearestCellEdge == null)
            return null;
        return nearestScreenPoint(nearestCellEdge.x(), nearestCellEdge.y());
    }

    private Point nearestScreenPoint(double x, double y) {
        return screenManager.nearestScreenContaining(x, y).rectangle().nearestPixel(x, y);
    }

    private static Optional<Point> nearestCellEdge(List<Rectangle> cells, Point from,
                                                   boolean horizontal, boolean forward,
                                                   boolean pastThePoint) {
        return cells.stream()
                    .map(cell -> cellEdge(cell, from, horizontal, forward, pastThePoint))
                    .filter(Objects::nonNull)
                    .min(Comparator.comparingDouble(cellEdge -> Math.hypot(
                            cellEdge.x() - from.x(), cellEdge.y() - from.y())));
    }

    /**
     * The nearest point of the edge on that side of the cell. With pastThePoint, null when the
     * edge is not past the point. Backward, a point 1 pixel past the edge is not past it.
     */
    private static Point cellEdge(Rectangle cell, Point from, boolean horizontal, boolean forward,
                                  boolean pastThePoint) {
        int coordinate = (int) (horizontal ? from.x() : from.y());
        int lastX = cell.x() + cell.width() - 1;
        int lastY = cell.y() + cell.height() - 1;
        int edge = horizontal ? forward ? lastX : cell.x() : forward ? lastY : cell.y();
        if (pastThePoint && (forward ? edge <= coordinate : edge >= coordinate - 1))
            return null;
        return horizontal ? new Point(edge, cellCoordinate(from.y(), cell.y(), cell.height())) :
                new Point(cellCoordinate(from.x(), cell.x(), cell.width()), edge);
    }

    /**
     * The cells of the overlay, in desktop coordinates. A grid centered on the mouse or the target
     * moves as far as that point moved since the grid was built.
     */
    private List<Rectangle> cells() {
        if (hintMesh == null)
            return null;
        if (cellCache == null || cellCache.hintMesh() != hintMesh ||
            cellCache.zoom() != currentZoom)
            cellCache = new CellCache(hintMesh, currentZoom,
                    hintMesh.hints()
                            .stream()
                            .filter(hint -> hint.cellWidth() > 0 ||
                                            hint.elementRectangle() != null)
                            .map(hint -> unzoomedHintCell(hint, currentZoom))
                            .toList());
        List<Rectangle> cells = cellCache.cells();
        AreaCenter center = currentMode.hintMesh().type().area().centerOrDefault();
        if (currentMode.hintMesh().type().type() != HintMeshTypeType.GRID ||
            !center.isMouseOrTarget())
            return cells;
        Point centerPoint = areaCenterPoint(center);
        int deltaX = (int) Math.round(centerPoint.x() - drawnAreaCenterPoint.x());
        int deltaY = (int) Math.round(centerPoint.y() - drawnAreaCenterPoint.y());
        return cells.stream()
                    .map(cell -> new Rectangle(cell.x() + deltaX, cell.y() + deltaY,
                            cell.width(), cell.height()))
                    .toList();
    }

    private record CellCache(HintMesh hintMesh, Zoom zoom, List<Rectangle> cells) {
    }

    @Override
    public void mouseMoved(int x, int y) {
        if (mouseManager.jumping()) {
            mouseX = mouseManager.jumpEndX();
            mouseY = mouseManager.jumpEndY();
            return;
        }
        mouseX = x;
        mouseY = y;
    }

    @Override
    public void modeChanged(Mode newMode) {
        updateTargetMove();
        updateHotspotMove();
        if (!Objects.equals(newMode.fieldRegister(), fieldRegister))
            setFieldRegister(newMode.fieldRegister());
        overlayPattern = patternConfiguration(newMode.hintMesh());
        MatchPattern newOverlayMatchPattern = matchPattern(newMode.hintMesh());
        if (!Objects.equals(newOverlayMatchPattern, overlayMatchPattern))
            setOverlayMatchPattern(newOverlayMatchPattern);
        boolean hintWasJustSelected = hintJustSelected;
        boolean sameMode =
                currentMode != null && newMode.name().equals(currentMode.name());
        if (!sameMode) {
            lastOverlayArea = overlayArea();
            overlayAreaMovingTracked = showsUiHints(newMode.hintMesh()) || modeUsesKey(newMode,
                    BuiltInVirtualKey.IS_OVERLAY_AREA_MOVING);
            overlayAreaMoving = false;
            lastUpdateOverlayArea = null;
        }
        if (mouseFollowsTarget(newMode))
            detachedTarget = null;
        else if (detachedTarget == null)
            detachedTarget = new Point(mouseX, mouseY);
        if (!sameMode)
            matchCycleStartPoint = target();
        if (!newMode.hintMesh().rangeEnabled()) {
            rangeOtherEnd = null;
            rangeKeptLines = List.of();
        }
        else if (rangeOtherEnd == null)
            rangeOtherEnd = target();
        targetMover.modeChanged(newMode.target());
        if (mouseFollowsTarget(newMode))
            targetMover.stopMoves();
        HintMeshConfiguration hintMeshConfiguration = newMode.hintMesh();
        boolean sameHintMeshType = currentMode != null &&
                                   hintMeshConfiguration.type()
                                                        .equals(currentMode.hintMesh().type());
        if (!sameHintMeshType)
            areaOverride = null;
        HotspotConfiguration hotspots = newMode.hotspots();
        if (!hintMeshConfiguration.enabled() || !sameHintMeshType ||
            hotspots.cellXPercent() != cellXPercent)
            hotspotXOffset = 0;
        if (!hintMeshConfiguration.enabled() || !sameHintMeshType ||
            hotspots.cellYPercent() != cellYPercent)
            hotspotYOffset = 0;
        cellXPercent = hotspots.cellXPercent();
        cellYPercent = hotspots.cellYPercent();
        hotspotMover.modeChanged(hotspots.movement());
        if (!hintMeshConfiguration.enabled())
            hotspotMover.stopMoves();
        boolean sameUiElementQueryArea =
                areaOverride == null || areaOverride.equals(uiElementQueryArea);
        boolean sameUiElementQuery = hintMeshConfiguration.enabled() &&
                                     currentMode != null &&
                                     sameUiElementQuery(hintMeshConfiguration.type(),
                                             currentMode.hintMesh().type()) &&
                                     sameUiElementQueryArea;
        if (!sameUiElementQuery) {
            cancelPendingUiHintQuery();
            firstScanOfMode = false;
        }
        if (!sameUiElementQuery && currentMode != null && showsUiHints(currentMode.hintMesh())) {
            stillScreenWait = null;
            screenChangeWait = null;
            screenSettledAfterWheel = false;
            scanFailed = false;
            stopWheelNudge();
        }
        if (hintMeshConfiguration.type().type() == HintMeshTypeType.POSITION_HISTORY) {
            currentPositionHistory =
                    positionHistory(hintMeshConfiguration.type().positionHistoryName(),
                            activeAppFinder::activeApp, null);
            if (currentPositionHistory.positions().isEmpty())
                currentPositionHistory.save(targetPosition(currentPositionHistory));
        }
        ScreenFilter newScreenFilter = screenFilter(hintMeshConfiguration);
        List<Key> selectionKeys =
                hintMeshConfiguration.keysByFilter()
                                     .get(newScreenFilter)
                                     .selectionKeys();
        if (hintJustSelected) {
            if (sameMode &&
                hintMeshConfiguration.type().type() != HintMeshTypeType.POSITION_HISTORY) {
                // Same-mode mutation (e.g., variable change triggering
                // refreshPreconditionOnlyMutations before SwitchMode runs).
                // Skip rebuilding: the grid would get a new center (because
                // lastSelectedHotspot moved) making hints differ from the
                // stored state, which resets selectedKeySequence to [].
                // If we wanted to do the rebuilding, we should probably have a clear-selection command
                // (similar to deselect).
                return;
            }
             // When going from hint2-1 to hint2-2, even if we already have been in hint2-2
            // before, we don't want the old state of hint2-2.
            hintJustSelected = false;
            hintMeshStates.remove(
                    new HintMeshKey(hintMeshConfiguration.type(),
                            selectionKeys, newMode.zoom()));
            // A completed selection is not one to carry into a mode showing the same hints.
            hintMesh = null;
        }
        else if (hintMeshConfiguration.type().type() == HintMeshTypeType.GRID &&
                 hintMeshConfiguration.type().area().size().source() ==
                 AreaSizeSource.ACTIVE_SCREEN &&
                 hintMeshConfiguration.type().area().centerOrDefault() ==
                 AreaCenter.LAST_SELECTED_HINT) {
            // When going back from hint3-3 to hint3-2, we find the selected hint of hint1 that led to hint3-2.
            // (Because currently, last selected hint is the hint selected by hint3-2.)
            // Skip for same-mode mutations (e.g. zoom toggle): lastSelectedHotspot
            // is already correct, and a stale cache entry (from a previous visit with
            // different variable state) could overwrite it with an outdated value.
            if (!sameMode) {
                HintMeshState hintMeshState = hintMeshStates.get(
                        new HintMeshKey(hintMeshConfiguration.type(),
                                selectionKeys, newMode.zoom()));
                if (hintMeshState != null) {
                    lastSelectedHotspot =
                            hintMeshState.previousModeSelectedHotspot;
                    lastSelectedHintCell =
                            hintMeshState.previousModeSelectedHintCell;
                }
            }
        }
        // Selecting drills one step deeper, going back drops the steps above, staying on a
        // step recomputes its area, leaving the recursion clears the stack.
        if (hintMeshConfiguration.enabled() &&
            hintMeshConfiguration.type().type() == HintMeshTypeType.GRID &&
            hintMeshConfiguration.type().area().size().source() ==
            AreaSizeSource.LAST_SELECTED_HINT_CELL) {
            AreaSize size = hintMeshConfiguration.type().area().size();
            AreaCenter center = hintMeshConfiguration.type().area().centerOrDefault();
            if (hintWasJustSelected) {
                if (pendingSelectedCell != null)
                    cellGridLevelStack.push(
                            new CellGridLevel(newMode.name(), pendingSelectedCell,
                                    lastSelectedHotspot,
                                    cellGridArea(pendingSelectedCell, size, center)));
            }
            else if (popLevelsAbove(newMode.name())) {
                // The anchors still point at the level left behind, which is one deeper.
                CellGridLevel level = cellGridLevelStack.peek();
                lastSelectedHintCell = level.cell();
                lastSelectedHotspot = level.hotspot();
            }
            else
                recomputeTopLevelArea(size, center);
        }
        else if (!sameMode) {
            cellGridLevelStack.clear();
            // No level left for a zoom anchored on the selection to take its depth from,
            // or for a ui area on its cell.
            if (newMode.zoom().center() != AreaCenter.LAST_SELECTED_HINT &&
                !uiHintAreaIsLastSelectedHintCell(hintMeshConfiguration.type()))
                lastSelectedHintCell = null;
        }
        if (!hintMeshConfiguration.enabled()) {
            currentMode = newMode;
            hintMeshStates.clear();
            hintMesh = null;
            overlay.hideHintMesh(true);
            return;
        }
        if (!hintMeshConfiguration.visible()) {
            // This makes the behavior of the hint different depending on whether it is visible.
            // An alternative would be a setting like hint.reset-selected-key-sequence-history-after-selection=true.
            hintMeshStates.clear();
            // A pending query replaces the hints when it completes.
            if (pendingUiHintQuery == null)
                hintMesh = null;
            overlay.hideHintMesh(true);
        }
        Zoom newZoom = zoom(newMode);
        HintMesh newHintMesh;
        if (hintMeshConfiguration.type().type().isUiHint()) {
            // Do not recompute the elements when the new mode looks for the same ones, or comes
            // back to the hints it showed with them.
            HintMeshState hintMeshState = sameUiElementQuery ? null : hintMeshStates.get(
                    new HintMeshKey(hintMeshConfiguration.type(), selectionKeys, newMode.zoom()));
            boolean backToShownHints = hintMeshState != null && sameUiElementQueryArea &&
                    buildHintMesh(hintMeshConfiguration, newMode.zoom(), newZoom,
                            newScreenFilter, hintUiElements(hintMeshConfiguration),
                            uiHintArea(hintMeshConfiguration), uiElementQueryOrderPoint,
                            screenManager.activeScreen(), List.of())
                            .hints().equals(hintMeshState.hintMesh.hints());
            if (!sameUiElementQuery && !backToShownHints) {
                AreaCenter orderCenter = hintMeshConfiguration.type().order().center();
                uiElementQueryOrderPoint = orderCenter == null ? null :
                        areaCenterPoint(orderCenter);
                pendingUiHintQuery = pendingUiHintQuery(hintMeshConfiguration, newZoom,
                        newScreenFilter, false, false);
                firstScanOfMode = true;
                scanFailed = false;
                currentMode = newMode;
                currentZoom = newZoom;
                screenFilter = newScreenFilter;
                return;
            }
            else if (pendingUiHintQuery != null) {
                currentMode = newMode;
                currentZoom = newZoom;
                screenFilter = newScreenFilter;
                // Future unchanged.
                pendingUiHintQuery = new PendingUiHintQuery(pendingUiHintQuery.future,
                        pendingUiHintQuery.turnsBeforeStart,
                        pendingUiHintQuery.screenChangeWaitBeforeScan, hintMeshConfiguration,
                        newZoom, newScreenFilter, pendingUiHintQuery.afterWheel,
                        pendingUiHintQuery.overlayStale);
                // completePendingUiHintQuery() will use the new mode's configuration/zoom/screenFilter.
                return;
            }
            else {
                newHintMesh = buildHintMesh(hintMeshConfiguration, newMode.zoom(), newZoom,
                        newScreenFilter, hintUiElements(hintMeshConfiguration),
                        uiHintArea(hintMeshConfiguration), uiElementQueryOrderPoint,
                        screenManager.activeScreen(), List.of());
            }
        }
        else {
            newHintMesh = buildHintMesh(hintMeshConfiguration, newMode.zoom(), newZoom,
                    newScreenFilter, null, null, null, screenManager.activeScreen(), List.of());
        }
        showHintMesh(newMode, newHintMesh, newScreenFilter, newZoom, true);
    }

    private Zoom zoom(Mode mode) {
        Point zoomCenterPoint = areaCenterPoint(mode.zoom().center());
        Rectangle screenRectangle = screenManager.nearestScreenContaining(zoomCenterPoint.x(),
                zoomCenterPoint.y()).rectangle();
        double percent = mode.zoom().percent(lastSelectedHintCell, screenRectangle);
        if (percent == 1 || !overlay.canZoom(screenRectangle))
            return new Zoom(1, screenRectangle.center(), screenRectangle);
        return new Zoom(percent, zoomCenterPoint, screenRectangle);
    }

    /** False when these hints and settings already show. */
    private boolean showHintMesh(Mode newMode, HintMesh newHintMesh, ScreenFilter newScreenFilter,
                                 Zoom newZoom, boolean animate) {
        boolean hintMeshUnchanged =
                newHintMesh.equals(hintMesh) && newZoom.equals(currentZoom);
        boolean hintMeshConfigurationUnchanged = currentMode != null &&
                newMode.hintMesh().equals(currentMode.hintMesh());
        boolean followsUnchanged = currentMode != null &&
                newMode.mouse().follows() == currentMode.mouse().follows() &&
                newMode.target().follows() == currentMode.target().follows();
        currentMode = newMode;
        currentZoom = newZoom;
        screenFilter = newScreenFilter;
        if (hintMeshUnchanged && hintMeshConfigurationUnchanged && followsUnchanged)
            return false;
        activateHintMesh(newMode, newHintMesh, newMode.hintMesh(), newScreenFilter, newZoom,
                hintMeshUnchanged, animate);
        return true;
    }

    private static boolean mouseFollowsTarget(Mode mode) {
        return mode.mouse().follows() == Follows.TARGET;
    }

    private void activateHintMesh(Mode newMode, HintMesh newHintMesh,
                                  HintMeshConfiguration hintMeshConfiguration,
                                  ScreenFilter newScreenFilter, Zoom newZoom,
                                  boolean hintMeshUnchanged, boolean animate) {
        List<Key> newSelectionKeys =
                hintMeshConfiguration.keysByFilter().get(newScreenFilter).selectionKeys();
        hintMeshStates.put(new HintMeshKey(hintMeshConfiguration.type(), newSelectionKeys,
                        newMode.zoom()),
                new HintMeshState(newHintMesh, lastSelectedHotspot, lastSelectedHintCell));
        hintMesh = newHintMesh;
        AreaCenter center = hintMeshConfiguration.type().area().centerOrDefault();
        drawnAreaCenterPoint = areaCenterPoint(center);
        if (!hintMeshUnchanged) {
            if (hintMesh.hints().isEmpty())
                overlay.hideHintMesh(true);
            else
                overlay.setHintMesh(hintMesh, newZoom, animate);
        }
        boolean gridFollowsTarget =
                hintMeshConfiguration.type().type() == HintMeshTypeType.GRID &&
                (center == AreaCenter.TARGET ||
                 center == AreaCenter.MOUSE && mouseFollowsTarget(newMode));
        if (newMode.target().follows() == Follows.OVERLAY_CENTER &&
            !gridFollowsTarget)
            moveTargetToOverlayCenter();
        moveTargetToFollowedMatch(newMode.target().follows());
    }

    private static Rectangle hintCenterBounds(List<Hint> hints, Zoom zoom) {
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (Hint hint : hints) {
            double x = zoom.unzoomedX(hint.centerX());
            double y = zoom.unzoomedY(hint.centerY());
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
        }
        return new Rectangle((int) minX, (int) minY,
                (int) (maxX - minX), (int) (maxY - minY));
    }

    private static Point hintMeshCenter(List<Hint> hints, List<Key> selectedHintKeySequence) {
        int hintCountThatStartWithSelectedHintKeySequence = 0;
        double selectedHintKeySequenceCenterX = 0;
        double selectedHintKeySequenceCenterY = 0;
        for (Hint hint : hints) {
            if (!hint.startsWith(selectedHintKeySequence))
                continue;
            hintCountThatStartWithSelectedHintKeySequence++;
            selectedHintKeySequenceCenterX += hint.centerX();
            selectedHintKeySequenceCenterY += hint.centerY();
            if (!selectedHintKeySequence.isEmpty() &&
                hint.keySequence().size() == selectedHintKeySequence.size()) {
                break;
            }
        }
        selectedHintKeySequenceCenterX /=
                hintCountThatStartWithSelectedHintKeySequence == 0 ?
                        hints.size() :
                        hintCountThatStartWithSelectedHintKeySequence;
        selectedHintKeySequenceCenterY /=
                hintCountThatStartWithSelectedHintKeySequence == 0 ?
                        hints.size() :
                        hintCountThatStartWithSelectedHintKeySequence;
        return new Point(selectedHintKeySequenceCenterX,
                selectedHintKeySequenceCenterY);
    }

    public boolean showingHintMesh() {
        return pendingUiHintQuery != null ||
               (!hintMeshStates.isEmpty() && !hintJustSelected &&
                currentMode.hintMesh().visible() &&
                !currentMode.hintMesh().keysByFilter().get(screenFilter).selectionKeys()
                            .isEmpty());
    }

    public boolean hintMeshBuildRunning() {
        return overlay.hintMeshBuildRunning();
    }

    public boolean waitingForUiElements() {
        return pendingUiHintQuery != null;
    }

    public List<TextCharacter> targetObjectCharacters(TextObject textObject) {
        return recognizedText.objectCharacters(textObject, target());
    }

    public boolean rangeLost() {
        return rangeLost;
    }

    public void resetRangeLost() {
        rangeLost = false;
    }

    public boolean commandFailed() {
        return commandFailed;
    }

    public void resetCommandFailed() {
        commandFailed = false;
    }

    public boolean cycleWrapped() {
        return cycleWrapped;
    }

    public void resetCycleWrapped() {
        cycleWrapped = false;
    }

    /** A command of the key event that failed before these commands stays failed. */
    public boolean commandsFail(Runnable commands) {
        boolean earlierCommandFailed = commandFailed;
        commandFailed = false;
        commands.run();
        boolean failed = commandFailed;
        commandFailed |= earlierCommandFailed;
        return failed;
    }

    public boolean osThemeDark() {
        return overlay.osThemeDark();
    }

    public boolean overlayAreaMoving() {
        return overlayAreaMoving;
    }

    private static boolean modeUsesKey(Mode mode, Key key) {
        for (Combo combo : mode.comboMap().commandsByCombo().keySet()) {
            ComboPrecondition.ComboKeyPrecondition keyPrecondition =
                    combo.precondition().keyPrecondition();
            if (combo.sequence().allKeys().contains(key) ||
                keyPrecondition.pressedKeyPrecondition().allKeys().contains(key) ||
                keyPrecondition.unpressedKeySet().contains(key))
                return true;
        }
        return false;
    }

    private void updateOverlayAreaMoving() {
        HintMeshConfiguration hintMeshConfiguration = currentMode.hintMesh();
        if (!hintMeshConfiguration.enabled()) {
            overlayAreaMoving = false;
            lastUpdateOverlayArea = null;
            return;
        }
        Area area = hintMeshConfiguration.type().area();
        Rectangle overlayArea = areaOverride != null ? areaOverride : areaRectangle(area);
        long activeWindowId = area.size().source() == AreaSizeSource.ACTIVE_WINDOW ?
                overlay.activeWindowId() : 0;
        overlayAreaMoving = lastUpdateOverlayArea != null &&
                            (!overlayArea.equals(lastUpdateOverlayArea) ||
                             activeWindowId != lastUpdateActiveWindowId);
        lastUpdateOverlayArea = overlayArea;
        lastUpdateActiveWindowId = activeWindowId;
    }

    public boolean hintMeshEmpty() {
        return pendingUiHintQuery == null && hintMesh != null &&
               (hintsOnMatches(currentMode.hintMesh()) ? recognizedText.empty() :
                       hintMesh.hints().isEmpty());
    }

    public void completePendingUiHintQuery() {
        if (pendingUiHintQuery == null)
            return;
        ScreenChangeWait screenChangeWaitBeforeScan =
                pendingUiHintQuery.screenChangeWaitBeforeScan();
        if (screenChangeWaitBeforeScan != null && !screenChangeWaitBeforeScan.settled()) {
            updateScreenChangeWaitBeforeScan(screenChangeWaitBeforeScan,
                    pendingUiHintQuery.hintMeshConfiguration().type());
            if (!screenChangeWaitBeforeScan.settled())
                return;
        }
        if (pendingUiHintQuery.turnsBeforeStart() > 0) {
            if (indicatorManager.finiteAnimationShowing())
                return;
            int turnsBeforeStart = pendingUiHintQuery.turnsBeforeStart() - 1;
            pendingUiHintQuery = new PendingUiHintQuery(turnsBeforeStart > 0 ? null :
                    startUiElementQuery(pendingUiHintQuery.hintMeshConfiguration().type()),
                    turnsBeforeStart, screenChangeWaitBeforeScan,
                    pendingUiHintQuery.hintMeshConfiguration(),
                    pendingUiHintQuery.zoom(), pendingUiHintQuery.screenFilter(),
                    pendingUiHintQuery.afterWheel(), pendingUiHintQuery.overlayStale());
            return;
        }
        if (!pendingUiHintQuery.future().isDone())
            return;
        PendingUiHintQuery pending = pendingUiHintQuery;
        pendingUiHintQuery = null;
        boolean scannedAfterWheel = pending.afterWheel();
        boolean firstScan = firstScanOfMode;
        firstScanOfMode = false;
        if (!scannedAfterWheel)
            textEndDirection = null;
        List<UiElement> uiElements;
        try {
            uiElements = pending.future().get();
        }
        catch (ExecutionException e) {
            logger.warn("UI element query failed", e.getCause());
            uiElements = List.of();
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        HintMeshConfiguration hintMeshConfiguration = pending.hintMeshConfiguration();
        scanFailed =
                uiElements.isEmpty() && !firstScan && showsUiHints(hintMeshConfiguration);
        if (scanFailed) {
            if (scannedAfterWheel)
                stopWheelNudge();
            return;
        }
        lastUiElements = uiElements;
        logger.debug("Hints of " + uiElements.size() + " UI elements");
        if (hintMeshConfiguration.type().type() == HintMeshTypeType.UI_OCR) {
            RecognizedText previousText = recognizedText;
            recognizedText = vision.recognizedText();
            if (recognizedText != previousText)
                previousRecognizedText = previousText;
            viewportText = null;
            if (!firstScan) {
                boolean nudgeScan = wheelNudge != null && scannedAfterWheel;
                Offset offset = nudgeScan ?
                        previousText.areaOffsetIn(recognizedText, viewportOrArea(),
                                wheelNudge.expectedTextOffset()) :
                        previousText.offsetIn(recognizedText, target(), uiElementQueryArea);
                if (offset != null && scannedAfterWheel)
                    updateLastScrolledViewport(previousText, offset);
                moveSavedPositionsWithText(previousText, nudgeScan, offset, scannedAfterWheel);
                if (rangeOtherEnd != null && offset == null)
                    loseRange();
                else if (rangeOtherEnd != null)
                    keepRangeText(previousText, offset);
                if (nudgeScan) {
                    if (offset != null)
                        nudgeTextOffset = nudgeTextOffset.plus(offset);
                    advanceWheelNudge(offset);
                }
                else if (offset != null) {
                    Follows targetFollows = currentMode.target().follows();
                    if (targetFollows == Follows.TEXT)
                        moveTargetBy(offset);
                    else if (targetFollows == Follows.PAGE && scannedAfterWheel)
                        followPage(offset.y() == 0, offset.y() < 0, false, offset);
                }
            }
            else
                moveSavedPositionsWithText(previousText, false, null, false);
            setOverlayMatchPattern(matchPattern(currentMode.hintMesh()));
        }
        ScreenFilter screenFilter = pending.screenFilter();
        ZoomConfiguration zoom = currentMode.zoom();
        List<Hint> shownHints = hintMesh == null ? List.of() : hintMesh.hints();
        HintMesh newHintMesh = buildHintMesh(hintMeshConfiguration,
                zoom, pending.zoom(), screenFilter,
                hintUiElements(hintMeshConfiguration), uiHintArea(hintMeshConfiguration),
                uiElementQueryOrderPoint, screenManager.activeScreen(),
                firstScan ? List.of() : shownHints);
        List<Key> selectedKeySequence =
                hintMesh == null ? List.of() : hintMesh.selectedKeySequence();
        boolean selectedKeySequenceKept = newHintMesh.hints().stream().anyMatch(hint ->
                hint.startsWith(selectedKeySequence) && shownHints.contains(hint));
        newHintMesh = newHintMesh.builder()
                                 .selectedKeySequence(
                                         selectedKeySequenceKept ? selectedKeySequence : List.of())
                                 .build();
        activateHintMesh(currentMode, newHintMesh, hintMeshConfiguration, screenFilter,
                currentZoom, false, true);
        overlay.runPendingHintMeshWork();
        runRemainingNudge();
        runPendingWheelToCheck();
        runPendingWheelTo();
        runPendingPositionCycle();
    }

    private void runRemainingNudge() {
        if (wheelNudge != null || pendingUiHintQuery != null || remainingNudge == null)
            return;
        RemainingNudge nudge = remainingNudge;
        remainingNudge = null;
        Point start = nudge.movesTarget() ? target() : new Point(mouseX, mouseY);
        NudgedPoint nudged =
                cellNudgedPoint(start, nudge.cellCount(),
                        nudge.movement().nudgeLeavesBlockAtLastCell(), nudge.horizontal(),
                        nudge.forward(), false);
        if (nudge.movesTarget())
            moveTargetTo(nudged.point());
        else
            moveTo(nudged.point());
        scrollAtLastCell(new RemainingNudge(nudge.movement(), nudge.movesTarget(),
                nudge.horizontal(), nudge.forward(), nudged.remainingCellCount()), false);
    }

    private boolean nudgeScrolls(MovementConfiguration movement, boolean horizontal) {
        return !horizontal && readsText(currentMode.hintMesh()) &&
               currentMode.target().follows() == Follows.TEXT &&
               movement.nudgeScrollsAtLastCell();
    }

    private void scrollAtLastCell(RemainingNudge nudge, boolean viewportMayEnd) {
        if (nudge.cellCount() == 0 || !nudgeScrolls(nudge.movement(), nudge.horizontal()))
            return;
        if (viewportMayEnd)
            findViewportWithNotch(nudge.forward());
        else {
            if (Direction.of(false, nudge.forward()) == textEndDirection &&
                Objects.equals(viewport(), textEndViewport))
                return;
            nudgeWheel(false, nudge.forward(), 1);
            if (wheelNudge == null)
                return;
        }
        commandFailed = false;
        remainingNudge = nudge;
    }

    /** A notch moves the text of any app that can scroll. */
    private void findViewportWithNotch(boolean forward) {
        moveMouseToDetachedTarget();
        mouseManager.wheelBy(false, forward, WheelNudge.notchUnitCount);
        waitAfterWheelEvent(maxWaitDurationToFindViewport);
    }

    public void mouseWheeled() {
        waitAfterWheelEvent(StillScreenWait.maxWaitDuration);
    }

    private void waitAfterWheelEvent(Duration maxWaitDurationBeforeMove) {
        textEndDirection = null;
        if (wheelNudge != null)
            wheelNudge.stopMeasuring();
        startStillScreenWait(maxWaitDurationBeforeMove);
    }

    private void startStillScreenWait(Duration maxWaitDurationBeforeMove) {
        if (!showsUiHints(currentMode.hintMesh()) || uiElementQueryArea == null)
            return;
        screenChangeWait = null;
        screenSettledAfterWheel = false;
        if (stillScreenWait != null)
            stillScreenWait.restart(clock.now());
        else {
            stillScreenWaitArea = uiElementQueryArea;
            stillScreenWait = new StillScreenWait(
                    lastScanBandCapture.state() == Future.State.SUCCESS ?
                            lastScanBandCapture.resultNow() : null,
                    clock.now(), maxWaitDurationBeforeMove);
        }
    }

    public void nudgeWheelUp(int multiplier) {
        nudgeWheel(false, false, multiplier);
    }

    public void nudgeWheelDown(int multiplier) {
        nudgeWheel(false, true, multiplier);
    }

    public void nudgeWheelLeft(int multiplier) {
        nudgeWheel(true, false, multiplier);
    }

    public void nudgeWheelRight(int multiplier) {
        nudgeWheel(true, true, multiplier);
    }

    public void wheelToViewportCenter(int multiplier) {
        wheelTo(false, 0.5, multiplier);
    }

    public void wheelToViewportTop(int multiplier) {
        wheelTo(false, 0, multiplier);
    }

    public void wheelToViewportBottom(int multiplier) {
        wheelTo(false, 1, multiplier);
    }

    public void wheelToViewportLeft() {
        wheelTo(true, 0, 0);
    }

    public void wheelToViewportRight() {
        wheelTo(true, 1, 0);
    }

    /**
     * Scrolls the line of the target, or its character for a horizontal scroll, to that part of
     * the viewport: 0 is the top or the left edge, and 1 the bottom or the right edge. With a
     * multiplier n, the target first goes to line n of the viewport.
     */
    private void wheelTo(boolean horizontal, double viewportPart, int multiplier) {
        if (!readsText(currentMode.hintMesh()) || recognizedText.empty()) {
            commandFailed = true;
            return;
        }
        Rectangle viewport = viewport();
        if (viewport == null) {
            findViewport(horizontal, viewportPart, multiplier);
            return;
        }
        if (multiplier > 0)
            moveTargetTo(recognizedText.characterCenterInLine(viewport, multiplier - 1,
                    recognizedText.lineCharacterIndex(target())));
        wheelToViewportPart(horizontal, viewportPart, recognizedText,
                wheelToPixelCount(recognizedText, target(), horizontal, viewportPart, viewport));
        if (wheelNudge != null)
            checkWheelToAfterNudge(horizontal, viewportPart);
    }

    /**
     * The target moves only after the check: its text can be out of the viewport, where a wheel
     * event does not scroll it back.
     */
    private void checkWheelToAfterNudge(boolean horizontal, double viewportPart) {
        if (wheelNudge.targetFollows() != Follows.TEXT)
            return;
        wheelNudge.setTargetFollows(Follows.NONE);
        pendingWheelToCheck = new PendingWheelToCheck(horizontal, viewportPart);
    }

    private void wheelToViewportPart(boolean horizontal, double viewportPart, RecognizedText text,
                                     double pixelCount) {
        boolean forward = pixelCount > 0;
        double allowedErrorPixelCount =
                text.linePitch(target()) * allowedWheelNudgeErrorLinePitchPercent;
        // A whole notch can be several lines: it never scrolls the target out of the viewport.
        NotchRounding notchRounding = viewportPart == 0.5 ? NotchRounding.NEAREST :
                viewportPart == 0 == forward ? NotchRounding.DOWN : NotchRounding.UP;
        WheelRatio ratio = wheelRatioByApp.get(activeAppFinder.activeApp());
        // With the center between two notches, a second wheel-to would go to the other one.
        double allowedCenterErrorPixelCount =
                notchRounding == NotchRounding.NEAREST ? allowedErrorPixelCount : 0;
        if (Math.abs(pixelCount) <= allowedErrorPixelCount || ratio != null &&
            ratio.unitCount(Math.abs(pixelCount) - allowedCenterErrorPixelCount, notchRounding,
                    allowedErrorPixelCount) == 0)
            return;
        wheelBy(horizontal, forward, Math.abs(pixelCount), notchRounding);
    }

    /**
     * A scroll of one line toward the place, with no move of the target: its scan gives the
     * viewport. The target stays on the text from before that scroll until the wheel-to ends.
     */
    private void findViewport(boolean horizontal, double viewportPart, int multiplier) {
        RecognizedText textBefore = recognizedText;
        wheelBy(horizontal,
                wheelToPixelCount(textBefore, target(), horizontal, viewportPart,
                        overlayArea()) >= 0,
                horizontal ? textBefore.columnPitch(target()) : textBefore.linePitch(target()),
                NotchRounding.NEAREST);
        wheelNudge.setTargetFollows(Follows.NONE);
        pendingWheelTo = new PendingWheelTo(horizontal, viewportPart, multiplier, textBefore);
    }

    private void runPendingWheelToCheck() {
        if (wheelNudge != null || pendingUiHintQuery != null || pendingWheelToCheck == null)
            return;
        PendingWheelToCheck pending = pendingWheelToCheck;
        pendingWheelToCheck = null;
        Rectangle viewport = viewport();
        Offset scrolledTextOffset = nudgeTextOffset;
        if (viewport != null)
            wheelToViewportPart(pending.horizontal(), pending.viewportPart(), recognizedText,
                    wheelToPixelCount(recognizedText,
                            new Point(target().x() + scrolledTextOffset.x(),
                                    target().y() + scrolledTextOffset.y()),
                            pending.horizontal(), pending.viewportPart(), viewport));
        if (wheelNudge != null)
            nudgeTextOffset = scrolledTextOffset;
        else
            moveTargetBy(scrolledTextOffset);
    }

    private void runPendingWheelTo() {
        if (wheelNudge != null || pendingUiHintQuery != null || pendingWheelTo == null)
            return;
        PendingWheelTo pending = pendingWheelTo;
        pendingWheelTo = null;
        Rectangle viewport = viewport();
        if (viewport == null) {
            viewportNudge = null;
            commandFailed = true;
            return;
        }
        RecognizedText textBefore = pending.textBefore();
        Offset scrolledTextOffset = nudgeTextOffset;
        if (pending.multiplier() > 0)
            moveTargetTo(textBefore.characterCenterInLine(viewport, pending.multiplier() - 1,
                    textBefore.lineCharacterIndex(target())));
        double pixelCount = wheelToPixelCount(textBefore, target(), pending.horizontal(),
                pending.viewportPart(), viewport) +
                            (pending.horizontal() ? scrolledTextOffset.x() :
                                    scrolledTextOffset.y());
        wheelToViewportPart(pending.horizontal(), pending.viewportPart(), textBefore, pixelCount);
        viewportNudge = null;
        if (wheelNudge != null) {
            nudgeTextOffset = scrolledTextOffset;
            checkWheelToAfterNudge(pending.horizontal(), pending.viewportPart());
        }
        else if (currentMode.target().follows() == Follows.TEXT)
            moveTargetBy(scrolledTextOffset);
    }

    /** The pixels from the line or the character of the target to its place in the viewport. */
    private double wheelToPixelCount(RecognizedText text, Point target, boolean horizontal,
                                     double viewportPart, Rectangle viewport) {
        Rectangle textRectangle = text.nearestCharacterRectangle(target, viewport);
        if (textRectangle == null)
            textRectangle = text.nearestCharacterRectangle(target);
        Point textCenter = textRectangle.center();
        boolean targetTextRead = horizontal ?
                textRectangle.contains(target.x(), textCenter.y()) :
                textRectangle.contains(textCenter.x(), target.y());
        if (!targetTextRead)
            // The scan did not read the line of the target, as a } alone on its line.
            textRectangle = new Rectangle((int) target.x(),
                    (int) (target.y() - textRectangle.height() / 2), 1, textRectangle.height());
        return horizontal ?
                textRectangle.x() + viewportPart * textRectangle.width() - viewport.x() -
                viewportPart * viewport.width() :
                textRectangle.y() + viewportPart * textRectangle.height() - viewport.y() -
                viewportPart * viewport.height();
    }

    private void nudgeWheel(boolean horizontal, boolean forward, int multiplier) {
        Double pixelCount = wheelNudgePixelCount(horizontal, forward);
        if (pixelCount == null) {
            commandFailed = true;
            return;
        }
        wheelBy(horizontal, forward, Math.max(1, multiplier) * pixelCount,
                NotchRounding.NEAREST);
    }

    private void wheelBy(boolean horizontal, boolean forward, double askedPixelCount,
                         NotchRounding notchRounding) {
        textEndDirection = null;
        if (wheelNudge != null && wheelNudge.horizontal() == horizontal &&
            wheelNudge.forward() == forward) {
            int unitCount = wheelNudge.addDistance(askedPixelCount);
            if (unitCount != 0)
                sendScrollUnits(unitCount);
            return;
        }
        moveMouseToDetachedTarget();
        boolean textStale = readsText(currentMode.hintMesh()) &&
                            (overlayStale() || scanFailed);
        boolean measured = wheelNudge == null && !textStale;
        App app = activeAppFinder.activeApp();
        WheelRatio ratio = wheelRatioByApp.getOrDefault(app,
                mouseManager.scrollUnitIsPixel() ?
                        new WheelRatio(1, false, Integer.MAX_VALUE) : null);
        double linePitch = readsText(currentMode.hintMesh()) && !recognizedText.empty() ?
                recognizedText.linePitch(target()) : 0;
        WheelRatio unconfirmedRatio =
                viewportNudge != null && viewportNudge.forward() == forward ?
                        viewportNudge.unconfirmedRatio() : null;
        wheelNudge = new WheelNudge(horizontal, forward, app, overlay.activeWindowRectangle(),
                currentMode.target().follows(), askedPixelCount, ratio, unconfirmedRatio,
                mouseManager.wheelScrollLineCount() * linePitch / WheelNudge.notchUnitCount,
                linePitch * allowedWheelNudgeErrorLinePitchPercent, notchRounding);
        if (!measured)
            wheelNudge.stopMeasuring();
        nudgeTextOffset = new Offset(0, 0);
        remainingNudge = null;
        pendingWheelTo = null;
        pendingWheelToCheck = null;
        pendingPositionCycle = null;
        sendScrollUnits(wheelNudge.start());
    }

    private void moveMouseToDetachedTarget() {
        if (mouseFollowsTarget(currentMode))
            return;
        Point target = target();
        mouseX = (int) Math.round(target.x());
        mouseY = (int) Math.round(target.y());
        Rectangle viewport = viewport();
        if (viewport != null && !recognizedText.empty()) {
            // The viewport can end in the middle of a line: the mouse stays one line inside.
            int inset = Math.min(recognizedText.linePitch(target), viewport.height() / 2);
            mouseY = Math.clamp(mouseY, viewport.y() + inset,
                    viewport.y() + viewport.height() - inset);
        }
        mouseManager.moveImmediatelyTo(mouseX, mouseY);
    }

    private Double wheelNudgePixelCount(boolean horizontal, boolean forward) {
        Wheel wheel = currentMode.wheel();
        Point target = target();
        if (wheel.nudgeUnit() == NudgeUnit.PIXEL)
            return wheel.nudgeDistance() *
                   screenManager.nearestScreenContaining(target.x(), target.y()).scale();
        if (!readsCapture(currentMode.hintMesh()))
            return null;
        if (wheel.nudgeUnit() == NudgeUnit.AREA) {
            Rectangle area = overlayArea();
            return area == null ? null :
                    wheel.nudgeDistance() * (horizontal ? area.width() : area.height());
        }
        if (horizontal && readsText(currentMode.hintMesh()) &&
            currentMode.hintMesh().type().unit() == OcrUnit.CHARACTER)
            return recognizedText.empty() ? null :
                    wheel.nudgeDistance() * recognizedText.columnPitch(target);
        List<Rectangle> cells = cells();
        if (cells == null || cells.isEmpty())
            return null;
        Rectangle cell = nearestCell(cells, target);
        Rectangle nextCell = nextCell(cells, cell, horizontal, forward, target);
        if (nextCell == null)
            nextCell = nextCell(cells, cell, horizontal, !forward, target);
        if (nextCell == null)
            return null;
        return wheel.nudgeDistance() *
               Math.abs(horizontal ? nextCell.x() - cell.x() : nextCell.y() - cell.y());
    }

    /** Units added to a scroll that the window capture still measures are measured with it. */
    private void sendScrollUnits(int unitCount) {
        boolean readsText = readsText(currentMode.hintMesh());
        boolean scrollMeasured = !readsText && stillScreenWait != null;
        DesktopCapture windowBand = null;
        Rectangle window = wheelNudge.windowRectangle();
        if (!readsText && !scrollMeasured) {
            wheelNudge.setWindowCapture(capture(window, window.width(), window.height()));
            windowBand = captureBand(window);
        }
        mouseManager.wheelBy(wheelNudge.horizontal(), unitCount > 0 == wheelNudge.forward(),
                Math.abs(unitCount));
        if (readsText)
            startStillScreenWait(StillScreenWait.maxWaitDuration);
        else if (scrollMeasured)
            stillScreenWait.restart(clock.now());
        else {
            screenChangeWait = null;
            screenSettledAfterWheel = false;
            stillScreenWaitArea = window;
            stillScreenWait =
                    new StillScreenWait(windowBand, clock.now(), StillScreenWait.maxWaitDuration);
        }
    }

    private DesktopCapture capture(Rectangle rectangle, int scaledWidth, int scaledHeight) {
        try {
            return overlay.captureDesktop(rectangle, scaledWidth, scaledHeight);
        }
        catch (RuntimeException e) {
            logger.warn("Desktop capture failed", e);
            return null;
        }
    }

    private Offset windowTextOffset() {
        Rectangle window = wheelNudge.windowRectangle();
        DesktopCapture capture = capture(window, window.width(), window.height());
        if (capture == null || wheelNudge.windowCapture() == null)
            return null;
        return StillScreenWait.offset(wheelNudge.windowCapture(), capture,
                wheelNudge.horizontal());
    }

    private void advanceWheelNudge(Offset textOffset) {
        Double scrolledPixelCount = null;
        if (textOffset != null) {
            int textOffsetPixelCount = wheelNudge.horizontal() ? textOffset.x() : textOffset.y();
            scrolledPixelCount = (double) (wheelNudge.forward() ? -textOffsetPixelCount :
                    textOffsetPixelCount);
        }
        Offset expectedTextOffset = wheelNudge.expectedTextOffset();
        int unitCount = wheelNudge.advance(scrolledPixelCount);
        if (textOffset == null && expectedTextOffset != null) {
            // A scroll of the whole viewport leaves no text to measure. Two in a row can mean a
            // wrong ratio: the next nudge in the app measures it again.
            if (lastScrollUnmeasured)
                wheelRatioByApp.remove(wheelNudge.app());
            nudgeTextOffset = nudgeTextOffset.plus(expectedTextOffset);
        }
        else if (wheelNudge.confirmedRatio() != null)
            wheelRatioByApp.put(wheelNudge.app(), wheelNudge.confirmedRatio());
        lastScrollUnmeasured = textOffset == null;
        boolean viewportFound =
                pendingWheelTo != null && scrolledPixelCount != null && scrolledPixelCount != 0;
        if (unitCount != 0 && !viewportFound)
            sendScrollUnits(unitCount);
        else {
            if (remainingNudge != null && wheelNudge.scrolledNothing()) {
                textEndDirection = Direction.of(wheelNudge.horizontal(), wheelNudge.forward());
                textEndViewport = viewport();
            }
            if (readsText(currentMode.hintMesh()))
                moveTargetAfterWheelNudge();
            if (pendingWheelToCheck != null &&
                (scrolledPixelCount == null || scrolledPixelCount == 0)) {
                pendingWheelToCheck = null;
                moveTargetBy(nudgeTextOffset);
            }
            if (viewportFound)
                viewportNudge = wheelNudge;
            wheelNudge = null;
            if (!readsText(currentMode.hintMesh()) && showsUiHints(currentMode.hintMesh()) &&
                areaChangedSinceScan())
                screenSettledAfterWheel = true;
        }
    }

    /**
     * With text, the target moves with its text. With wheel, it moves the rest. With page, it
     * goes to an edge of the viewport.
     */
    private void moveTargetAfterWheelNudge() {
        int unscrolledPixelCount = (int) Math.round(wheelNudge.unscrolledPixelCount());
        int targetPixelCount = wheelNudge.forward() ? unscrolledPixelCount : -unscrolledPixelCount;
        switch (wheelNudge.targetFollows()) {
            case TEXT -> moveTargetBy(nudgeTextOffset);
            case WHEEL -> moveTargetBy(wheelNudge.horizontal() ? new Offset(targetPixelCount, 0) :
                    new Offset(0, targetPixelCount));
            case PAGE -> followPage(wheelNudge.horizontal(), wheelNudge.forward(),
                    wheelNudge.scrolledNothing(), nudgeTextOffset);
            default -> {
            }
        }
    }

    /**
     * After a scroll down, the first line of the viewport, and after a scroll up, its last line.
     * The last line when a scroll down moved nothing. A scroll up that moved nothing keeps the
     * target, and a scroll left or right keeps it on its text.
     */
    private void followPage(boolean horizontal, boolean forward, boolean scrolledNothing,
                            Offset textOffset) {
        if (horizontal) {
            moveTargetBy(textOffset);
            return;
        }
        Rectangle viewport = viewport();
        if (viewport != null && (forward || !scrolledNothing))
            moveTargetTo(recognizedText.characterCenterInLine(viewport,
                    forward && !scrolledNothing ? 0 : Integer.MAX_VALUE, 0));
    }

    /** A blank line at an edge of the viewport is not in the text that moved: the rectangle keeps
     *  its size of the scrolls before, unless text that did not move is in it. */
    private void updateLastScrolledViewport(RecognizedText previousText, Offset offset) {
        Rectangle movedTextRectangle = previousText.movedTextRectangle(recognizedText, offset);
        if (movedTextRectangle == null)
            return;
        Rectangle newViewport = movedTextRectangle.intersection(uiElementQueryArea);
        if (windowUnchangedSinceScroll()) {
            Rectangle largerRectangle =
                    Rectangle.union(List.of(newViewport, lastScrolledViewport));
            if (!previousText.unmovedWordIn(recognizedText, largerRectangle, newViewport))
                newViewport = largerRectangle;
        }
        lastScrolledViewport = newViewport;
        lastScrolledViewportWindowId = overlay.activeWindowId();
        lastScrolledViewportWindowRectangle = overlay.activeWindowRectangle();
    }

    /** False before the first scroll, and when the active window is another, moved or resized. */
    private boolean windowUnchangedSinceScroll() {
        return lastScrolledViewport != null &&
               lastScrolledViewportWindowId == overlay.activeWindowId() &&
               lastScrolledViewportWindowRectangle.equals(overlay.activeWindowRectangle());
    }

    /** Null when the target is not in it: a window can have more than one panel that scrolls. */
    private Rectangle viewport() {
        Point target = target();
        return windowUnchangedSinceScroll() &&
               lastScrolledViewport.contains(target.x(), target.y()) ? lastScrolledViewport : null;
    }

    private Rectangle viewportOrArea() {
        return Objects.requireNonNullElse(viewport(), uiElementQueryArea);
    }

    private RecognizedText viewportOrAreaText() {
        Rectangle viewport = viewport();
        if (viewport == null)
            return recognizedText;
        if (viewportText == null)
            viewportText = recognizedText.textIn(viewport);
        return viewportText;
    }

    private void stopWheelNudge() {
        wheelNudge = null;
        remainingNudge = null;
        pendingWheelTo = null;
        pendingWheelToCheck = null;
        commandFailed |= pendingPositionCycle != null;
        pendingPositionCycle = null;
    }

    private static boolean readsText(HintMeshConfiguration hintMeshConfiguration) {
        return hintMeshConfiguration.enabled() &&
               hintMeshConfiguration.type().type() == HintMeshTypeType.UI_OCR;
    }

    /** overlayStale is true only once a capture saw that the screen changed. */
    private boolean lastScanMayBeStale() {
        return screenChangeWait != null || stillScreenWait != null || pendingUiHintQuery != null;
    }

    public boolean overlayStale() {
        return (stillScreenWait != null || screenSettledAfterWheel ||
                screenChangeWait != null && screenChangeWait.moved() ||
                pendingUiHintQuery != null && pendingUiHintQuery.overlayStale()) &&
               showsUiHints(currentMode.hintMesh());
    }

    public boolean screenSettled() {
        return screenSettledAfterWheel || screenChangeWait != null && screenChangeWait.settled();
    }

    public void inputSentToApp() {
        lastInputSentToAppTime = clock.now();
        startScreenChangeWait(false);
    }

    /** A scan does not wait for a modifier alone: a mode key as Ctrl+Shift+V sends Ctrl and
     *  Shift to the app. */
    public void keyPressesSentToApp(List<Key> keys) {
        if (keys.stream().anyMatch(key -> !Key.modifierKeys.contains(key)))
            inputSentToApp();
        else
            startScreenChangeWait(false);
    }

    public Future<DesktopCapture> startScreenSettleCapture() {
        return startThumbnailCapture(screenSettleArea());
    }

    /** The last capture of a settle. A settle that is due uses it too if it can: the recordings
     *  that watch the screen share their captures. */
    private WaitCapture lastSettleCapture;

    public void updateScreenSettle(ScreenSettle screenSettle) {
        screenSettle.addDoneCapture();
        updateLastStillCaptureTime(screenSettle.stillTime());
        // Captures cost frames of the animation, such as the click burst.
        if (indicatorManager.finiteAnimationShowing())
            screenSettle.restart(clock.now());
        else if (screenSettle.captureDue(clock.now())) {
            if (lastSettleCapture == null || !screenSettle.canUse(lastSettleCapture))
                lastSettleCapture = new WaitCapture(startScreenSettleCapture(), clock.now());
            screenSettle.setRunningCapture(lastSettleCapture);
        }
    }

    private Rectangle screenSettleArea() {
        return hintMesh != null && hintMesh.area() != null ?
                currentZoom.unzoomedRectangle(hintMesh.area()) :
                screenManager.activeScreen().rectangle();
    }

    private void startScreenChangeWait(boolean overlayAreaMoved) {
        if (currentMode == null || !showsUiHints(currentMode.hintMesh()) ||
            uiElementQueryArea == null || stillScreenWait != null)
            return;
        if (screenChangeWait != null && !overlayAreaMoved) {
            screenChangeWait.restart(clock.now());
            return;
        }
        screenChangeWaitArea = overlayAreaMoved ?
                Rectangle.union(uiElementQueryRectangles(currentMode.hintMesh().type())) :
                uiElementQueryArea;
        // A scan of another area cannot show whether this area changed.
        screenChangeWait = new ScreenChangeWait(
                screenChangeWaitArea.equals(uiElementQueryArea) &&
                lastScanThumbnailCapture.state() == Future.State.SUCCESS ?
                        lastScanThumbnailCapture.resultNow() : null, clock.now());
    }

    private void updateScreenChangeWait() {
        if (screenChangeWait == null)
            return;
        // Captures cost frames of the animation, such as the click burst.
        if (indicatorManager.finiteAnimationShowing()) {
            screenChangeWait.restart(clock.now());
            return;
        }
        ScreenChangeWait.State state = screenChangeWait.addDoneCapture();
        updateLastStillCaptureTime(screenChangeWait.stillTime());
        if (state == ScreenChangeWait.State.UNCHANGED) {
            screenChangeWait = null;
            return;
        }
        if (screenChangeWait.captureDue(clock.now()))
            screenChangeWait.setRunningCapture(new WaitCapture(
                    startThumbnailCapture(screenChangeWaitArea), clock.now()));
    }

    public boolean wheelNudging() {
        return wheelNudge != null;
    }

    public boolean scanFailed() {
        return scanFailed;
    }

    public boolean lastScanFoundNoElement() {
        return scanFailed || lastUiElements.isEmpty();
    }

    public boolean bufferingKeyEvents() {
        return (overlayStale() || firstScanOfMode && pendingUiHintQuery != null) &&
               !mouseManager.wheeling() && currentMode.hintMesh().bufferKeyEventsUntilScan();
    }

    private boolean hintCommandsDoNothing() {
        return pendingUiHintQuery != null &&
               (hintMesh == null || firstScanOfMode || overlayStale());
    }

    private void cancelPendingUiHintQuery() {
        if (pendingUiHintQuery == null)
            return;
        if (pendingUiHintQuery.future() != null)
            pendingUiHintQuery.future().cancel(false);
        pendingUiHintQuery = null;
    }

    private static boolean readsCapture(HintMeshConfiguration hintMeshConfiguration) {
        return hintMeshConfiguration.enabled() && capturesTheScreen(hintMeshConfiguration.type());
    }

    private static boolean showsUiHints(HintMeshConfiguration hintMeshConfiguration) {
        return hintMeshConfiguration.enabled() && hintMeshConfiguration.type().type().isUiHint();
    }

    private void updateStillScreenWait() {
        if (stillScreenWait == null)
            return;
        StillScreenWait.State state = stillScreenWait.addDoneCapture();
        if (state == StillScreenWait.State.WAITING) {
            if (stillScreenWait.captureDue(clock.now()))
                stillScreenWait.setRunningCapture(new WaitCapture(
                        startBandCapture(stillScreenWaitArea), clock.now()));
            return;
        }
        stillScreenWait = null;
        if (wheelNudge != null && !readsText(currentMode.hintMesh()))
            advanceWheelNudge(state == StillScreenWait.State.UNCHANGED ? new Offset(0, 0) :
                    windowTextOffset());
        else if (state == StillScreenWait.State.MOVED || areaChangedSinceScan()) {
            // These commands end with the new text.
            boolean measuredScrollRunning = wheelNudge != null || remainingNudge != null;
            if (measuredScrollRunning)
                scanAfterWheel();
            else
                screenSettledAfterWheel = true;
        }
        else if (wheelNudge != null)
            advanceWheelNudge(new Offset(0, 0));
        runRemainingNudge();
        runPendingWheelTo();
        runPendingPositionCycle();
    }

    private void scanAfterWheel() {
        scan(true);
    }

    private DesktopCapture captureBand(Rectangle area) {
        Rectangle bandRectangle = StillScreenWait.bandRectangle(area);
        int downscale = textDownscale(area);
        return capture(bandRectangle, Math.ceilDiv(bandRectangle.width(), downscale),
                Math.ceilDiv(bandRectangle.height(), downscale));
    }

    private Future<DesktopCapture> startThumbnailCapture(Rectangle area) {
        int downscale = thumbnailDownscale(area);
        return overlay.startDesktopCapture(area, Math.ceilDiv(area.width(), downscale),
                Math.ceilDiv(area.height(), downscale));
    }

    private int thumbnailDownscale(Rectangle area) {
        return textDownscale(area) * ScreenChangeWait.thumbnailDownscale;
    }

    private Future<DesktopCapture> startBandCapture(Rectangle area) {
        Rectangle bandRectangle = StillScreenWait.bandRectangle(area);
        int downscale = textDownscale(area);
        return overlay.startDesktopCapture(bandRectangle,
                Math.ceilDiv(bandRectangle.width(), downscale),
                Math.ceilDiv(bandRectangle.height(), downscale));
    }

    private int textDownscale(Rectangle area) {
        Point center = area.center();
        return Vision.textDownscale(
                screenManager.nearestScreenContaining(center.x(), center.y()).scale());
    }

    private boolean areaChangedSinceScan() {
        List<DesktopCapture> scanCaptures = capturesTheScreen(currentMode.hintMesh().type()) ?
                vision.lastCaptures() :
                lastAccessibilityScanCapture.state() == Future.State.SUCCESS ?
                        Stream.ofNullable(lastAccessibilityScanCapture.resultNow()).toList() :
                        List.of();
        for (DesktopCapture capture : scanCaptures) {
            DesktopCapture newCapture = capture(capture.rectangle(), capture.scaledWidth(),
                    capture.scaledHeight());
            if (newCapture == null || StillScreenWait.anyChunkChanged(capture, newCapture))
                return true;
        }
        return false;
    }

    /** A target whose text left the viewport, or the area, goes to the nearest character there. */
    private void moveTargetBy(Offset offset) {
        Point target = target();
        Rectangle area = viewportOrArea();
        if (offset.equals(new Offset(0, 0)) || !area.contains(target.x(), target.y()))
            return;
        Point newTarget = new Point(target.x() + offset.x(), target.y() + offset.y());
        if (!area.contains(newTarget.x(), newTarget.y())) {
            Rectangle character = recognizedText.nearestCharacterRectangle(newTarget, area);
            if (character == null) {
                logger.debug("No character in " + area + " for the target that moved to " +
                             newTarget);
                return;
            }
            newTarget = character.center();
        }
        moveTargetTo(newTarget);
        if (target.equals(lastVerticalNudgePoint))
            keepVerticalNudgeColumn(target(), verticalNudgeColumnX == Integer.MAX_VALUE ?
                    Integer.MAX_VALUE : verticalNudgeColumnX + offset.x());
    }

    private ScreenFilter screenFilter(HintMeshConfiguration hintMeshConfiguration) {
        HintMeshType type = hintMeshConfiguration.type();
        return switch (type.type()) {
            case GRID, UI_ACCESSIBILITY -> screenFilter(type.area());
            case UI_VISION, UI_OCR -> {
                Point center = areaRectangle(type.area()).center();
                yield ScreenFilter.of(
                        screenManager.nearestScreenContaining(center.x(), center.y()));
            }
            case POSITION_HISTORY -> {
                Point position = currentPositionHistory.positions().getFirst();
                yield ScreenFilter.of(
                        screenManager.nearestScreenContaining(position.x(), position.y()));
            }
        };
    }

    private ScreenFilter screenFilter(Area area) {
        return switch (area.size().source()) {
            case ACTIVE_SCREEN, LAST_SELECTED_HINT_CELL, LAST_OVERLAY_AREA, TARGET_CELL,
                 TARGET_CHARACTER, TARGET_WORD, TARGET_LINE, TARGET_PARAGRAPH, TARGET_BLOCK,
                 TARGET_MATCH, TARGET_MATCH_FRAGMENTS, MATCHES, MATCH_FRAGMENTS, MATCH_GAPS,
                 RANGE, LAST_COPY, SAVED_POSITIONS ->
                    ScreenFilter.of(screenManager.activeScreen());
            case ALL_SCREENS ->
                    ScreenFilter.of(sortedScreens().getFirst());
            case ACTIVE_WINDOW -> activeWindowScreenFilter();
        };
    }

    private ScreenFilter activeWindowScreenFilter() {
        Point areaCenter = overlay.activeWindowRectangle().center();
        return ScreenFilter.of(screenManager.nearestScreenContaining(
                areaCenter.x(), areaCenter.y()));
    }

    private boolean sameUiElementQuery(HintMeshType type, HintMeshType currentType) {
        if (type.type() != currentType.type() ||
            !Objects.equals(scannedArea(type.area()), scannedArea(currentType.area())))
            return false;
        if (type.type() == HintMeshTypeType.UI_OCR)
            return Objects.equals(type.language(), currentType.language()) &&
                   type.engine() == currentType.engine();
        if (type.order().center() != currentType.order().center())
            return false;
        if (type.type() == HintMeshTypeType.UI_ACCESSIBILITY)
            return true;
        return type.type() == HintMeshTypeType.UI_VISION &&
               type.density() == currentType.density() &&
               type.minSize() == currentType.minSize();
    }

    private List<UiElement> hintUiElements(HintMeshConfiguration hintMeshConfiguration) {
        if (hintMeshConfiguration.type().type() != HintMeshTypeType.UI_OCR)
            return lastUiElements;
        List<UiElement> elements = hintsOnMatches(hintMeshConfiguration) ?
                textMatches(patternConfiguration(hintMeshConfiguration)).stream()
                        .map(textMatch -> new UiElement(textMatch.matchCells().getFirst()))
                        .toList() :
                recognizedText.elements(hintMeshConfiguration.type().unit());
        Area area = hintMeshConfiguration.type().area();
        return isTargetText(area.size().source()) ?
                elementsIn(elements, areaRectangle(area)) : elements;
    }

    private static List<UiElement> elementsIn(List<UiElement> elements, Rectangle area) {
        return elements.stream()
                       .filter(element -> area.contains(element.centerX(), element.centerY()))
                       .toList();
    }

    /** No label starts with a key whose character continues a match: that key types into the
     *  field of the current mode. Without a current mode, no field gets the keys. */
    private List<Key> labelStartKeys(HintMeshConfiguration hintMeshConfiguration,
                                     List<Key> selectionKeys) {
        PatternConfiguration pattern = patternConfiguration(hintMeshConfiguration);
        if (hintMeshConfiguration.filter() != HintFilter.MATCHES ||
            hintMeshConfiguration.type().type() != HintMeshTypeType.UI_OCR || pattern == null ||
            currentMode == null || !pattern.register().equals(currentMode.fieldRegister()))
            return selectionKeys;
        MatchPattern hintMatchPattern = matchPattern(pattern);
        if (hintMatchPattern == null)
            return List.of();
        return selectionKeys.stream().filter(key -> {
            String typedCharacter = key.equals(Key.space) ? " " : key.character();
            return typedCharacter == null || !recognizedText.hasMatch(new MatchPattern(
                    hintMatchPattern.pattern() + typedCharacter, hintMatchPattern.matchCase(),
                    hintMatchPattern.matchSyntax()));
        }).toList();
    }

    private boolean hintsOnMatches(HintMeshConfiguration hintMeshConfiguration) {
        return hintMeshConfiguration.filter() == HintFilter.MATCHES &&
               hintMeshConfiguration.type().type() == HintMeshTypeType.UI_OCR;
    }

    private MatchPattern matchPattern(HintMeshConfiguration hintMeshConfiguration) {
        return hintMeshConfiguration.type().type() != HintMeshTypeType.UI_OCR ? null :
                matchPattern(patternConfiguration(hintMeshConfiguration));
    }

    /** Null for a pattern with no text. */
    private MatchPattern matchPattern(PatternConfiguration pattern) {
        String text = pattern == null ? "" : registerText(pattern.register());
        return text.isEmpty() ? null :
                new MatchPattern(text, pattern.matchCase(), pattern.syntax());
    }

    private PatternConfiguration patternConfiguration(
            HintMeshConfiguration hintMeshConfiguration) {
        return hintMeshConfiguration.matchPattern() == null ? null :
                patternConfigurationByName.get(hintMeshConfiguration.matchPattern());
    }

    private List<TextMatch> textMatches(PatternConfiguration pattern) {
        MatchPattern patternMatchPattern = matchPattern(pattern);
        if (patternMatchPattern == null)
            return List.of();
        List<TextMatch> patternTextMatches = patternMatchPattern.equals(overlayMatchPattern) ?
                overlayMatchPatternTextMatches : recognizedText.textMatches(patternMatchPattern);
        if (pattern.area() == null)
            return patternTextMatches;
        Rectangle area = areaRectangle(pattern.area());
        return patternTextMatches.stream()
                                 .filter(textMatch -> area.contains(
                                         textMatch.matchCells().getFirst().center().x(),
                                         textMatch.matchCells().getFirst().center().y()))
                                 .toList();
    }

    private List<TextMatch> overlayTextMatches() {
        return overlayMatchPattern == null ? List.of() : textMatches(overlayPattern);
    }

    private void setOverlayMatchPattern(MatchPattern newOverlayMatchPattern) {
        overlayMatchPattern = newOverlayMatchPattern;
        overlayMatchPatternTextMatches = newOverlayMatchPattern == null ? List.of() :
                recognizedText.textMatches(newOverlayMatchPattern);
    }

    public boolean matchPatternEmpty() {
        return matchRegisterText(currentMode.hintMesh()).isEmpty();
    }

    public boolean targetAtLineStart() {
        return !recognizedText.empty() &&
               currentMode.hintMesh().type().type() == HintMeshTypeType.UI_OCR &&
               viewportOrAreaText().atLineStart(target());
    }

    public boolean targetOnEmptyLine() {
        return !recognizedText.empty() &&
               currentMode.hintMesh().type().type() == HintMeshTypeType.UI_OCR &&
               viewportOrAreaText().onEmptyLine(target());
    }

    public boolean noMatch() {
        return overlayMatchPattern != null && overlayTextMatches().isEmpty();
    }

    public int matchCount() {
        return overlayTextMatches().size();
    }

    public int savedHintCount() {
        return hintMesh == null ? 0 : hintMesh.savedHints().size();
    }

    /** -1 without a target match. The right edge of a match is not in it: matches can touch. */
    public int targetMatchIndex() {
        Point target = target();
        List<TextMatch> matches = overlayTextMatches();
        for (int matchIndex = 0; matchIndex < matches.size(); matchIndex++)
            for (Rectangle matchCell : matches.get(matchIndex).matchCells())
                if (target.x() >= matchCell.x() &&
                    target.x() < matchCell.x() + matchCell.width() &&
                    target.y() >= matchCell.y() &&
                    target.y() < matchCell.y() + matchCell.height())
                    return matchIndex;
        return -1;
    }

    private String matchRegisterText(HintMeshConfiguration hintMeshConfiguration) {
        PatternConfiguration pattern = patternConfiguration(hintMeshConfiguration);
        return pattern == null ? "" : registerText(pattern.register());
    }

    private String registerText(String registerName) {
        return registerName == null ? "" : textByRegisterName.getOrDefault(registerName, "");
    }

    public String registerText(String registerName, Key comboCompletingKey) {
        if (!comboCompletingKeyIsolated(registerName))
            return registerText(registerName);
        return textByKeyByRegisterName.getOrDefault(registerName, Map.of())
                                      .getOrDefault(comboCompletingKey, "");
    }

    public boolean comboCompletingKeyIsolated(String registerName) {
        RegisterConfiguration register = registerConfigurationByName.get(registerName);
        return register != null && register.isolation() == Isolation.COMBO_COMPLETING_KEY;
    }

    public boolean keepSettlesInRecording(String registerName) {
        RegisterConfiguration register = registerConfigurationByName.get(registerName);
        return register == null || register.keepSettlesInRecording();
    }

    public void writeField(String typedText) {
        if (fieldText == null || typedText.isEmpty())
            return;
        setFieldText(fieldText.write(typedText), !lastFieldCommandWasWrite);
        lastFieldCommandWasWrite = true;
    }

    public void clearField() {
        if (fieldText != null)
            setFieldText(new FieldText("", 0, 0), true);
    }

    public void moveCaretTo(TextObject textObject, ToIntFunction<FieldText> pointIndex) {
        if (fieldText != null)
            setFieldText(fieldText.moveCaretTo(pointIndex.applyAsInt(fieldText), textObject,
                    currentMode.fieldRangeEnabled()), true);
    }

    public void moveFieldRangeToAll() {
        if (fieldText != null)
            setFieldText(new FieldText(fieldText.text(), fieldText.text().length(), 0), true);
    }

    public void deleteFieldTo(ToIntFunction<FieldText> pointIndex) {
        if (fieldText != null)
            setFieldText(fieldText.deleteTo(pointIndex.applyAsInt(fieldText)), true);
    }

    public void setCopyDestinationTo(String registerName) {
        copyDestinationRegister = registerName;
    }

    public void setPasteSourceTo(String registerName) {
        pasteSourceRegister = registerName;
    }

    /** The text of a register that the field has a copy of: save writes the field back into
     *  it. comboCompletingKey is the key of that text, with combo-completing-key. */
    private record OpenedText(String registerName, Key comboCompletingKey) {
    }

    /** As the open of a file in an editor, the copy has no undo step. */
    public void openRegister(String registerName, Key comboCompletingKey, Platform platform) {
        if (fieldText == null)
            return;
        Key key = comboCompletingKeyIsolated(registerName) ? comboCompletingKey : null;
        String text = fieldLine(registerName.equals(clipboardRegister) ?
                platform.clipboardText() : registerText(registerName, key));
        setFieldText(new FieldText(text, text.length(), text.length()), false);
        fieldUndoSteps.clear();
        fieldRedoSteps.clear();
        openedText = new OpenedText(registerName, key);
    }

    /** A register with combo-completing-key gets the text under the key of the opened text:
     *  if the field did not open that register, it does not change. An empty text is not
     *  saved. */
    public void saveRegister(String registerName, Platform platform) {
        if (fieldText == null || fieldText.text().isEmpty())
            return;
        if (registerName.equals(clipboardRegister))
            platform.setClipboardText(fieldText.text());
        else if (!comboCompletingKeyIsolated(registerName))
            setRegisterText(registerName, null, fieldText.text());
        else if (openedText != null && openedText.registerName().equals(registerName))
            setRegisterText(registerName, openedText.comboCompletingKey(), fieldText.text());
    }

    public Key openedTextKey() {
        return openedText == null ? null : openedText.comboCompletingKey();
    }

    public void copyField(Platform platform) {
        if (fieldText == null || fieldText.text().isEmpty())
            return;
        String rangeText = fieldText.rangeText();
        copy(rangeText.isEmpty() ? fieldText.text() : rangeText, List.of(), platform);
    }

    public void cutField(Platform platform) {
        copyField(platform);
        if (fieldText == null)
            return;
        setFieldText(fieldText.rangeText().isEmpty() ? new FieldText("", 0, 0) :
                fieldText.write(""), true);
    }

    public void pasteField(Platform platform) {
        if (fieldText == null)
            return;
        String pasteSourceText = fieldLine(pasteSourceText(platform));
        if (!pasteSourceText.isEmpty())
            setFieldText(fieldText.write(pasteSourceText), true);
    }

    public void completeField(Platform platform) {
        if (fieldText == null)
            return;
        String pasteSourceText = fieldLine(pasteSourceText(platform));
        if (!pasteSourceText.isEmpty())
            setFieldText(fieldText.complete(pasteSourceText), true);
    }

    /** The field is one line. */
    private static String fieldLine(String text) {
        return text.replaceFirst("\\R\\z", "").replaceAll("\\R", " ");
    }

    public void setRegisterText(String registerName, Key comboCompletingKey, String text) {
        if (comboCompletingKeyIsolated(registerName))
            textByKeyByRegisterName.computeIfAbsent(registerName, name -> new HashMap<>())
                                   .put(comboCompletingKey, text);
        else if (registerName.equals(fieldRegister))
            setFieldText(new FieldText(text, text.length(), text.length()), true);
        else
            updateRegisterText(registerName, text);
    }

    public FieldText fieldText() {
        return fieldText;
    }

    public String fieldCaretText() {
        return currentMode.fieldCaretText();
    }

    public String rangeSize() {
        HintMeshConfiguration hintMeshConfiguration = currentMode.hintMesh();
        List<List<TextCharacter>> rangeLines = hintMeshConfiguration.rangeEnabled() ?
                rangeLines() : List.of();
        if (rangeLines.isEmpty())
            return "";
        RecognizedText.RangeSize rangeSize = RecognizedText.rangeSize(rangeLines,
                hintMeshConfiguration.rangeRectangleEnabled());
        int lineCount = rangeSize.lineCount();
        int columnCount = rangeSize.columnCount();
        String lineCountText = lineCount + (lineCount == 1 ? " line" : " lines");
        if (hintMeshConfiguration.rangeRectangleEnabled())
            return lineCountText + ", " + columnCount +
                   (columnCount == 1 ? " column" : " columns");
        if (lineCount > 1 || hintMeshConfiguration.rangeUnit() == TextObject.LINE)
            return lineCountText;
        return columnCount + (columnCount == 1 ? " character" : " characters");
    }

    public boolean fieldEmpty() {
        return fieldText != null && fieldText.text().isEmpty();
    }

    public void setMacroOutputParser(MacroOutputParser macroOutputParser) {
        this.macroOutputParser = macroOutputParser;
    }

    /** The last text of the field that fieldError checked. */
    private record FieldCheck(String text, FieldSyntax fieldSyntax, String error) {
    }

    /** Null while the text of the field has the field syntax of the mode, and while it is
     *  empty. */
    public String fieldError() {
        if (fieldText == null || fieldText.text().isEmpty())
            return null;
        FieldSyntax fieldSyntax = currentMode.fieldSyntax();
        if (lastFieldCheck == null || !lastFieldCheck.text().equals(fieldText.text()) ||
            lastFieldCheck.fieldSyntax() != fieldSyntax)
            lastFieldCheck = new FieldCheck(fieldText.text(), fieldSyntax,
                    switch (fieldSyntax) {
                        case TEXT -> null;
                        case MACRO_OUTPUT -> macroOutputError(fieldText.text());
                    });
        return lastFieldCheck.error();
    }

    private String macroOutputError(String text) {
        try {
            macroOutputParser.parse(fieldRegister, text);
            return null;
        }
        catch (IllegalArgumentException e) {
            return e.getMessage();
        }
    }

    public void undoField(int multiplier) {
        if (fieldText == null)
            return;
        for (int stepIndex = 0; stepIndex < Math.max(1, multiplier) && !fieldUndoSteps.isEmpty();
             stepIndex++) {
            fieldRedoSteps.add(fieldText);
            setFieldText(fieldUndoSteps.removeLast(), false);
        }
    }

    public void redoField(int multiplier) {
        if (fieldText == null)
            return;
        for (int stepIndex = 0; stepIndex < Math.max(1, multiplier) && !fieldRedoSteps.isEmpty();
             stepIndex++) {
            fieldUndoSteps.add(fieldText);
            setFieldText(fieldRedoSteps.removeLast(), false);
        }
    }

    public void saveFieldText(String fieldHistoryName) {
        if (fieldText != null)
            fieldHistory(fieldHistoryName, activeAppFinder::activeApp).save(fieldText.text());
    }

    public void unsaveFieldText(String fieldHistoryName) {
        if (fieldText != null)
            fieldHistory(fieldHistoryName, activeAppFinder::activeApp).unsave(fieldText.text());
    }

    public void clearFieldHistory(String fieldHistoryName) {
        fieldHistory(fieldHistoryName, activeAppFinder::activeApp).clear();
    }

    public void toggleSaveFieldText(String fieldHistoryName) {
        if (fieldText == null)
            return;
        FieldHistory fieldHistory = fieldHistory(fieldHistoryName, activeAppFinder::activeApp);
        if (fieldHistory.texts().contains(fieldText.text()))
            fieldHistory.unsave(fieldText.text());
        else
            fieldHistory.save(fieldText.text());
    }

    public void cycleFieldText(String fieldHistoryName, boolean forward, int multiplier,
                               boolean completions) {
        if (fieldText == null)
            return;
        String text = fieldHistory(fieldHistoryName, activeAppFinder::activeApp)
                .cycle(cycleOffset(forward, multiplier), fieldText.text(), completions);
        setFieldText(new FieldText(text, text.length(), text.length()), true);
    }

    private void setFieldRegister(String fieldRegister) {
        this.fieldRegister = fieldRegister;
        openedText = null;
        fieldUndoSteps.clear();
        fieldRedoSteps.clear();
        lastFieldCommandWasWrite = false;
        if (fieldRegister == null) {
            fieldText = null;
            return;
        }
        String registerText = textByRegisterName.getOrDefault(fieldRegister, "");
        fieldText = new FieldText(registerText, registerText.length(), registerText.length());
    }

    private void setFieldText(FieldText newFieldText, boolean saveStep) {
        lastFieldCommandWasWrite = false;
        boolean textChanged = !newFieldText.text().equals(fieldText.text());
        if (textChanged && saveStep) {
            fieldUndoSteps.add(fieldText);
            if (fieldUndoSteps.size() > maxFieldUndoStepCount)
                fieldUndoSteps.removeFirst();
            fieldRedoSteps.clear();
        }
        fieldText = newFieldText;
        if (!textChanged)
            return;
        updateRegisterText(fieldRegister, newFieldText.text());
    }

    private void updateRegisterText(String registerName, String text) {
        textByRegisterName.put(registerName, text);
        if (overlayPattern == null || !registerName.equals(overlayPattern.register()))
            return;
        HintMeshConfiguration hintMeshConfiguration = currentMode.hintMesh();
        setOverlayMatchPattern(matchPattern(hintMeshConfiguration));
        boolean hintMeshShown = hintMeshConfiguration.enabled() &&
                hintMeshConfiguration.type().type() == HintMeshTypeType.UI_OCR &&
                pendingUiHintQuery == null &&
                showHintMesh(currentMode, buildHintMesh(hintMeshConfiguration,
                                currentMode.zoom(), currentZoom, screenFilter,
                                hintUiElements(hintMeshConfiguration),
                                uiHintArea(hintMeshConfiguration), uiElementQueryOrderPoint,
                                screenManager.activeScreen(), List.of()),
                        screenFilter, currentZoom, true);
        if (!hintMeshShown)
            moveTargetToFollowedMatch(currentMode.target().follows());
    }

    private static boolean uiHintAreaIsLastSelectedHintCell(HintMeshType type) {
        return type.type().isUiHint() &&
               type.area().size().source() == AreaSizeSource.LAST_SELECTED_HINT_CELL;
    }

    private PendingUiHintQuery pendingUiHintQuery(HintMeshConfiguration hintMeshConfiguration,
                                                  Zoom zoom, ScreenFilter screenFilter,
                                                  boolean afterWheel, boolean overlayStale) {
        if (!capturesTheScreen(hintMeshConfiguration.type()))
            return new PendingUiHintQuery(startUiElementQuery(hintMeshConfiguration.type()), 0,
                    null, hintMeshConfiguration, zoom, screenFilter, afterWheel, overlayStale);
        // A capture can show the screen before the app shows a key or a click that it got.
        Instant now = clock.now();
        boolean captureCanMissInput = lastInputSentToAppTime != null &&
                now.isBefore(lastInputSentToAppTime.plus(StillScreenWait.maxWaitDuration)) &&
                (lastStillCaptureTime == null ||
                 !lastStillCaptureTime.isAfter(lastInputSentToAppTime));
        return new PendingUiHintQuery(null, 2,
                captureCanMissInput ? new ScreenChangeWait(null, now) : null,
                hintMeshConfiguration, zoom, screenFilter, afterWheel, overlayStale);
    }

    private void updateScreenChangeWaitBeforeScan(ScreenChangeWait screenChangeWaitBeforeScan,
                                                  HintMeshType type) {
        // Captures cost frames of the animation, such as the click burst.
        if (indicatorManager.finiteAnimationShowing())
            screenChangeWaitBeforeScan.restart(clock.now());
        else if (screenChangeWaitBeforeScan.addDoneCapture() != ScreenChangeWait.State.WAITING)
            updateLastStillCaptureTime(screenChangeWaitBeforeScan.stillTime());
        else if (screenChangeWaitBeforeScan.captureDue(clock.now()))
            screenChangeWaitBeforeScan.setRunningCapture(new WaitCapture(
                    startThumbnailCapture(Rectangle.union(uiElementQueryRectangles(type))),
                    clock.now()));
    }

    private void updateLastStillCaptureTime(Instant captureTime) {
        if (captureTime != null &&
            (lastStillCaptureTime == null || captureTime.isAfter(lastStillCaptureTime)))
            lastStillCaptureTime = captureTime;
    }

    private Area scannedArea(Area area) {
        return isTargetText(area.size().source()) ? lastScannedArea : area;
    }

    private static boolean isTargetText(AreaSizeSource source) {
        return source == AreaSizeSource.TARGET_CHARACTER ||
               source == AreaSizeSource.TARGET_WORD ||
               source == AreaSizeSource.TARGET_LINE ||
               source == AreaSizeSource.TARGET_PARAGRAPH ||
               source == AreaSizeSource.TARGET_BLOCK;
    }

    private List<TextCharacter> targetTextCharacters(AreaSizeSource source) {
        Point target = target();
        return switch (source) {
            case TARGET_CHARACTER -> recognizedText.objectCharacters(TextObject.CHARACTER, target);
            case TARGET_WORD -> recognizedText.objectCharacters(TextObject.WORD, target);
            case TARGET_LINE -> recognizedText.objectCharacters(TextObject.LINE, target);
            case TARGET_BLOCK -> recognizedText.objectCharacters(TextObject.BLOCK, target);
            default -> recognizedText.objectCharacters(TextObject.PARAGRAPH, target);
        };
    }

    private Rectangle uiHintArea(HintMeshConfiguration hintMeshConfiguration) {
        Area area = hintMeshConfiguration.type().area();
        return isTargetText(area.size().source()) ? areaRectangle(area) : uiElementQueryArea;
    }

    /** Scans the area of the last text scan again once it settles after a change. */
    private void updateBackgroundScan() {
        if (desktopWatchEndTime == null)
            return;
        Instant now = clock.now();
        if (!now.isBefore(desktopWatchEndTime)) {
            desktopWatchEndTime = null;
            backgroundScanWait = null;
            overlay.unwatchDesktop();
            return;
        }
        if (backgroundScanWait == null || !backgroundScanWait.checkDue(now) ||
            pendingUiHintQuery != null ||
            hintMesh != null && currentMode.hintMesh().visible() || targetMoving() ||
            mouseManager.moving() || mouseManager.jumping() || overlay.capturedOverlayShowing())
            return;
        HintMeshType type = backgroundScanWait.type();
        List<Rectangle> scanRectangles = scanRectangles(type.area());
        if (backgroundScanWait.checkScanDue(scanRectangles, overlay.desktopChanges(),
                screenManager.screens(), now))
            vision.startBackgroundScan(screenManager.screens(), scanRectangles, type.language(),
                    type.engine());
    }

    private static boolean capturesTheScreen(HintMeshType type) {
        return type.type() == HintMeshTypeType.UI_VISION ||
               type.type() == HintMeshTypeType.UI_OCR;
    }

    private Future<List<UiElement>> startUiElementQuery(HintMeshType type) {
        Area area = type.area();
        lastScannedArea = area;
        if (capturesTheScreen(type)) {
            List<Rectangle> scanRectangles = uiElementQueryRectangles(type);
            uiElementQueryArea = Rectangle.union(scanRectangles);
            if (type.type() == HintMeshTypeType.UI_OCR) {
                desktopWatchEndTime = clock.now().plus(desktopWatchDuration);
                overlay.watchDesktop();
                backgroundScanWait =
                        areaOverride != null || isTargetText(area.size().source()) ? null :
                                new BackgroundScanWait(type, scanRectangles,
                                        overlay.desktopChanges().lastFrameNumber());
            }
            Future<List<UiElement>> elements = type.type() == HintMeshTypeType.UI_VISION ?
                    vision.startFindElements(screenManager.screens(), scanRectangles,
                            type.density(), type.minSize()) :
                    vision.startReadText(screenManager.screens(), scanRectangles,
                            type.unit(), type.language(), type.engine());
            lastScanBandCapture = startBandCapture(uiElementQueryArea);
            lastScanThumbnailCapture = startThumbnailCapture(uiElementQueryArea);
            return elements;
        }
        uiElementQueryArea = Rectangle.union(uiElementQueryRectangles(type));
        lastScanBandCapture = startBandCapture(uiElementQueryArea);
        lastScanThumbnailCapture = startThumbnailCapture(uiElementQueryArea);
        int downscale = textDownscale(uiElementQueryArea);
        lastAccessibilityScanCapture = overlay.startDesktopCapture(uiElementQueryArea,
                Math.ceilDiv(uiElementQueryArea.width(), downscale),
                Math.ceilDiv(uiElementQueryArea.height(), downscale));
        return area.size().source() == AreaSizeSource.ACTIVE_WINDOW &&
               uiElementQueryArea.equals(overlay.activeWindowRectangle()) ?
                uiAutomation.startFindActiveWindowUiElements() :
                uiAutomation.startFindUiElementsInArea(uiElementQueryArea);
    }

    private List<Rectangle> uiElementQueryRectangles(HintMeshType type) {
        if (areaOverride != null)
            return List.of(areaOverride);
        return capturesTheScreen(type) ? scanRectangles(type.area()) :
                List.of(areaRectangle(type.area()));
    }

    /** The whole active window comes with its popups, as for its UI elements. */
    private List<Rectangle> scanRectangles(Area area) {
        Rectangle areaRectangle = areaRectangle(area);
        if (area.size().source() != AreaSizeSource.ACTIVE_WINDOW ||
            !areaRectangle.equals(overlay.activeWindowRectangle()))
            return List.of(areaRectangle);
        List<Rectangle> rectangles = new ArrayList<>(List.of(areaRectangle));
        rectangles.addAll(overlay.activeWindowPopupRectangles());
        return rectangles;
    }

    /** An indicator layer applies the insets itself, to a fraction of a pixel. */
    public List<Rectangle> areaRectanglesWithoutInsets(Area area) {
        AreaSize size = area.size();
        AreaSize sizeWithoutInsets = new AreaSize(size.source(), size.widthPercent(),
                size.heightPercent(), 0, 0, 0, 0);
        if (isTargetText(size.source())) {
            List<TextCharacter> targetTextCharacters = targetTextCharacters(size.source());
            if (targetTextCharacters.isEmpty())
                return List.of();
            boolean targetBlockIsAllTheText = size.source() == AreaSizeSource.TARGET_BLOCK &&
                    Rectangle.union(targetTextCharacters.stream()
                                                        .map(TextCharacter::cell)
                                                        .toList())
                             .equals(recognizedText.textRectangle());
            if (targetBlockIsAllTheText)
                return List.of();
            return List.of(cellGridArea(
                    Rectangle.union(targetTextCharacters.stream()
                                                        .map(TextCharacter::letterRectangle)
                                                        .toList()),
                    sizeWithoutInsets, area.centerOrDefault()));
        }
        return switch (size.source()) {
            case MATCHES -> cellGridAreas(overlayTextMatches().stream()
                    .flatMap(match -> match.matchLetterRectangles().stream()),
                    sizeWithoutInsets, area);
            case MATCH_FRAGMENTS -> cellGridAreas(overlayTextMatches().stream()
                    .flatMap(match -> match.fragmentLetterRectangles().stream()),
                    sizeWithoutInsets, area);
            case MATCH_GAPS -> cellGridAreas(overlayTextMatches().stream()
                    .flatMap(match -> match.gapLetterRectangles().stream()),
                    sizeWithoutInsets, area);
            case TARGET_MATCH -> cellGridAreas(targetMatch().stream()
                    .flatMap(match -> match.matchLetterRectangles().stream()),
                    sizeWithoutInsets, area);
            case TARGET_MATCH_FRAGMENTS -> cellGridAreas(targetMatch().stream()
                    .flatMap(match -> match.fragmentLetterRectangles().stream()),
                    sizeWithoutInsets, area);
            case RANGE ->
                    cellGridAreas(rangeLineRectangles().stream(), sizeWithoutInsets, area);
            case LAST_COPY ->
                    cellGridAreas(lastCopyLineRectangles.stream(), sizeWithoutInsets, area);
            case SAVED_POSITIONS -> cellGridAreas(savedPositionLetterRectangles().stream(),
                    sizeWithoutInsets, area);
            default -> List.of(areaRectangle(new Area(sizeWithoutInsets, area.center())));
        };
    }

    private List<Rectangle> savedPositionLetterRectangles() {
        return savedPositionCharacterIndexes().stream()
                .map(index -> recognizedText.characters().get(index).letterRectangle())
                .toList();
    }

    /** The character at each position of the saved-hints history that is on the text of the
     *  last scan. */
    private List<Integer> savedPositionCharacterIndexes() {
        PositionHistory savedPositionHistory = savedPositionHistory(currentMode.hintMesh());
        if (savedPositionHistory == null || recognizedText.empty())
            return List.of();
        List<Integer> indexes = new ArrayList<>();
        for (Point point : savedPositionHistory.positions()) {
            int index = recognizedText.nearestCharacterIndex(point);
            if (recognizedText.characters().get(index).cell().contains(point.x(), point.y()))
                indexes.add(index);
        }
        return indexes;
    }

    /** The n-th character of a saved position after or before the target, in the order of the
     *  text, from the other end after the last one. */
    public void moveTargetToSavedPosition(boolean forward, int multiplier) {
        if (recognizedText.empty()) {
            commandFailed = true;
            return;
        }
        int targetIndex = recognizedText.nearestCharacterIndex(target());
        List<Integer> indexes = savedPositionCharacterIndexes().stream()
                .filter(index -> index != targetIndex).distinct().sorted().toList();
        if (indexes.isEmpty()) {
            commandFailed = true;
            return;
        }
        int indexesBeforeTarget =
                (int) indexes.stream().filter(index -> index < targetIndex).count();
        int position = forward ? indexesBeforeTarget + Math.max(1, multiplier) - 1 :
                indexesBeforeTarget - Math.max(1, multiplier);
        int index = indexes.get(Math.floorMod(position, indexes.size()));
        moveTargetToCharacterCenter(recognizedText.characters().get(index).cell().center());
    }

    private Optional<TextMatch> targetMatch() {
        int targetMatchIndex = targetMatchIndex();
        return targetMatchIndex == -1 ? Optional.empty() :
                Optional.of(overlayTextMatches().get(targetMatchIndex));
    }

    private List<Rectangle> cellGridAreas(Stream<Rectangle> cells, AreaSize size, Area area) {
        return cells.map(cell -> cellGridArea(cell, size, area.centerOrDefault())).toList();
    }

    /** The area the UI elements are looked for in, the one the background covers, and the one
     *  an indicator layer covers. */
    private Rectangle areaRectangle(Area area) {
        if (area.size().source() == AreaSizeSource.ALL_SCREENS)
            return Rectangle.union(screenManager.screens().stream()
                    .map(screen -> scaledArea(screen.rectangle(), area.size(),
                            screen.rectangle().center(), screen.scale()))
                    .toList());
        if (area.size().source() == AreaSizeSource.TARGET_CELL) {
            List<Rectangle> cells = cells();
            Point target = target();
            return cellGridArea(cells == null || cells.isEmpty() ?
                            new Rectangle((int) target.x(), (int) target.y(), 0, 0) :
                            nearestCell(cells, target),
                    area.size(), area.centerOrDefault());
        }
        if (isTargetText(area.size().source())) {
            List<TextCharacter> targetTextCharacters =
                    targetTextCharacters(area.size().source());
            Point target = target();
            return cellGridArea(targetTextCharacters.isEmpty() ?
                            new Rectangle((int) target.x(), (int) target.y(), 0, 0) :
                            Rectangle.union(targetTextCharacters.stream()
                                    .map(TextCharacter::cell).toList()),
                    area.size(), area.centerOrDefault());
        }
        if (area.size().source() == AreaSizeSource.LAST_SELECTED_HINT_CELL)
            return cellGridArea(lastSelectedHintCell == null ?
                            screenManager.activeScreen().rectangle() : lastSelectedHintCell,
                    area.size(), area.centerOrDefault());
        Rectangle sourceRectangle = switch (area.size().source()) {
            case ACTIVE_WINDOW -> overlay.activeWindowRectangle();
            case LAST_OVERLAY_AREA -> lastOverlayArea();
            default -> screenManager.activeScreen().rectangle();
        };
        return scaledArea(sourceRectangle, area.size(),
                area.centerOrDefault() == Area.defaultCenter(area.size().source()) ?
                        sourceRectangle.center() : areaCenterPoint(area.centerOrDefault()),
                screenManager.activeScreen().scale());
    }

    private static List<Rectangle> screenRectangles(Collection<Screen> screens) {
        return screens.stream().map(Screen::rectangle).toList();
    }

    /**
     * Drops the levels above the one modeName owns. Nothing is dropped when it owns the
     * top level, or owns none at all (a mode that renders a level without being a step).
     */
    private boolean popLevelsAbove(String modeName) {
        int popCount = 0;
        for (CellGridLevel level : cellGridLevelStack) {
            if (level.modeName().equals(modeName))
                break;
            popCount++;
        }
        if (popCount == cellGridLevelStack.size())
            return false;
        for (int levelIndex = 0; levelIndex < popCount; levelIndex++)
            cellGridLevelStack.pop();
        return popCount != 0;
    }

    /** Same cell, but size and center may have changed with the mode or a variable. */
    private void recomputeTopLevelArea(AreaSize size, AreaCenter center) {
        if (cellGridLevelStack.isEmpty())
            return;
        CellGridLevel level = cellGridLevelStack.pop();
        cellGridLevelStack.push(new CellGridLevel(level.modeName(), level.cell(), level.hotspot(),
                cellGridArea(level.cell(), size, center)));
    }

    private static Point zoomedPoint(Point point, Zoom zoom) {
        return new Point((int) Math.round(zoom.zoomedX(point.x())),
                (int) Math.round(zoom.zoomedY(point.y())));
    }

    /**
     * The cell scaled by the size percents, centered on the point area-center selects. The default
     * center of the source of the area is the cell itself.
     */
    private Rectangle cellGridArea(Rectangle cell, AreaSize size, AreaCenter center) {
        return scaledArea(cell, size,
                center == Area.defaultCenter(size.source()) ? cell.center() :
                        areaCenterPoint(center),
                screenManager.activeScreen().scale());
    }

    public Point areaCenterPoint(AreaCenter center) {
        return switch (center) {
            case ACTIVE_SCREEN_CENTER -> screenManager.activeScreen().rectangle().center();
            case MOUSE -> new Point(mouseX, mouseY);
            case TARGET -> target();
            case LAST_SELECTED_HINT -> lastSelectedHotspot == null ?
                    screenManager.activeScreen().rectangle().center() : lastSelectedHotspot;
            case ACTIVE_WINDOW_CENTER ->
                    overlay.activeWindowRectangle().center();
            case LAST_OVERLAY_AREA_CENTER -> lastOverlayArea().center();
        };
    }

    /** The area of the overlay, narrowed to the cells its selected keys leave. */
    private Rectangle overlayArea() {
        if (hintMesh == null || hintMesh.area() == null)
            return null;
        List<Rectangle> selectedCells = hintMesh.hints()
                                                .stream()
                                                .filter(hint -> (hint.cellWidth() > 0 ||
                                                                 hint.elementRectangle() != null) &&
                                                                hint.startsWith(hintMesh.selectedKeySequence()))
                                                .map(hint -> unzoomedHintCell(hint, currentZoom))
                                                .toList();
        return hintMesh.selectedKeySequence().isEmpty() || selectedCells.isEmpty() ?
                currentZoom.unzoomedRectangle(hintMesh.area()) : Rectangle.union(selectedCells);
    }

    private Rectangle lastOverlayArea() {
        return lastOverlayArea == null ? screenManager.activeScreen().rectangle() :
                lastOverlayArea;
    }

    private static Rectangle scaledArea(Rectangle sourceRectangle, AreaSize size,
                                        Point gridCenter, double scale) {
        int width = (int) Math.round(sourceRectangle.width() * size.widthPercent());
        int height = (int) Math.round(sourceRectangle.height() * size.heightPercent());
        int topInset = (int) (size.topInset() * scale);
        int bottomInset = (int) (size.bottomInset() * scale);
        int leftInset = (int) (size.leftInset() * scale);
        int rightInset = (int) (size.rightInset() * scale);
        return new Rectangle(
                (int) Math.round(gridCenter.x() - width / 2.0) + leftInset,
                (int) Math.round(gridCenter.y() - height / 2.0) + topInset,
                Math.max(1, width - leftInset - rightInset),
                Math.max(1, height - topInset - bottomInset));
    }

    private HintMesh buildHintMesh(
            HintMeshConfiguration hintMeshConfiguration,
            ZoomConfiguration zoomConfiguration, Zoom zoom,
            ScreenFilter screenFilter,
            List<UiElement> uiElements, Rectangle uiArea, Point orderPoint,
            Screen activeScreen,
            List<Hint> shownHints) {
        HintMeshBuilder hintMesh = new HintMeshBuilder();
        hintMesh.visible(hintMeshConfiguration.visible())
                .excludeFromCapture(hintMeshConfiguration.excludeFromCapture())
                .styleByFilter(hintMeshConfiguration.styleByFilter());
        HintMeshType type = hintMeshConfiguration.type();
        if (type.type() == HintMeshTypeType.GRID) {
            List<FixedSizeHintGrid> fixedSizeHintGrids = new ArrayList<>();
            Area area = type.area();
            if (areaOverride == null &&
                area.size().source() == AreaSizeSource.ALL_SCREENS) {
                // The one multi-grid source: a screen-centered grid per screen (scaled
                // by the size percents). The center does not apply.
                List<Screen> sortedScreens = sortedScreens();
                List<Rectangle> areaRectangles = new ArrayList<>();
                for (Screen screen : sortedScreens) {
                    Rectangle areaRectangle = scaledArea(screen.rectangle(), area.size(),
                            screen.rectangle().center(), screen.scale());
                    areaRectangles.add(areaRectangle);
                    HintGridShape gridShape = type.shape(
                            ScreenFilter.of(activeScreen));
                    fixedSizeHintGrids.add(hintGridForArea(areaRectangle, gridShape,
                            screen.scale(), zoom));
                }
                hintMesh.area(Rectangle.union(areaRectangles));
                hintMesh.backgroundArea(
                        Rectangle.union(screenRectangles(sortedScreens)));
            }
            else {
                // Single grid: the source gives a rectangle, the size percents scale
                // it, the center places it. A cell grid reads its frozen level
                // instead, so back navigation reproduces the exact area it rendered.
                Rectangle areaRectangle;
                Point gridCenter;
                // Areas resolve to screen space: a screen source is already there, a
                // desktop region is mapped through the zoom.
                if (areaOverride != null) {
                    Rectangle centeredAreaOverride = areaOverride;
                    if (area.centerOrDefault().isMouseOrTarget()) {
                        Point centerPoint = areaCenterPoint(area.centerOrDefault());
                        centeredAreaOverride = new Rectangle(
                                (int) centerPoint.x() - areaOverride.width() / 2,
                                (int) centerPoint.y() - areaOverride.height() / 2,
                                areaOverride.width(), areaOverride.height());
                    }
                    areaRectangle = zoom.zoomedRectangle(centeredAreaOverride);
                    gridCenter = areaRectangle.center();
                }
                else if (area.size().source() == AreaSizeSource.LAST_SELECTED_HINT_CELL) {
                    areaRectangle = cellGridLevelStack.isEmpty() ?
                            activeScreen.rectangle() :
                            zoom.zoomedRectangle(cellGridLevelStack.peek().area());
                    gridCenter = areaRectangle.center();
                }
                else {
                    Rectangle sourceRectangle = switch (area.size().source()) {
                        case ACTIVE_SCREEN -> activeScreen.rectangle();
                        case ACTIVE_WINDOW -> zoom.zoomedRectangle(overlay.activeWindowRectangle());
                        case LAST_OVERLAY_AREA -> zoom.zoomedRectangle(lastOverlayArea());
                        default -> throw new IllegalStateException();
                    };
                    gridCenter = switch (area.centerOrDefault()) {
                        case ACTIVE_SCREEN_CENTER -> activeScreen.rectangle().center();
                        case LAST_SELECTED_HINT -> lastSelectedHotspot == null ?
                                activeScreen.rectangle().center() :
                                zoomedPoint(lastSelectedHotspot, zoom);
                        case MOUSE, TARGET, ACTIVE_WINDOW_CENTER, LAST_OVERLAY_AREA_CENTER ->
                                zoomedPoint(areaCenterPoint(area.centerOrDefault()), zoom);
                    };
                    areaRectangle = scaledArea(sourceRectangle, area.size(), gridCenter,
                            activeScreen.scale());
                }
                logger.trace("Grid center " + gridCenter);
                Screen scaleScreen = screenManager.nearestScreenContaining(
                        gridCenter.x(), gridCenter.y());
                HintGridShape gridShape = type.shape(screenFilter);
                fixedSizeHintGrids.add(hintGridForArea(areaRectangle, gridShape,
                        scaleScreen.scale(), zoom));
                hintMesh.area(areaRectangle);
                hintMesh.backgroundArea(
                        area.size().source() == AreaSizeSource.ACTIVE_WINDOW ?
                                areaRectangle : scaleScreen.rectangle());
            }
            int hintCountSum = fixedSizeHintGrids.stream()
                                                 .mapToInt(FixedSizeHintGrid::hintCount)
                                                 .sum();
            HintGridShape firstScreenGridShape = type.shape(screenFilter);
            FixedSizeHintGrid firstScreen = fixedSizeHintGrids.getFirst();
            int groupRowCount = Math.min(firstScreen.rowCount(),
                    firstScreenGridShape.groupRowCount());
            int groupColumnCount = Math.min(firstScreen.columnCount(),
                    firstScreenGridShape.groupColumnCount());
            HintGridOrder gridOrder = firstScreenGridShape.order();
            int groupCount = fixedSizeHintGrids.stream()
                                               .mapToInt(
                                                       fixedSizeHintGrid -> fixedSizeHintGrid.groupCount(
                                                               groupRowCount,
                                                               groupColumnCount))
                                               .sum();
            HintMeshKeys hintMeshKeys =
                    hintMeshConfiguration.keysByFilter().get(screenFilter);
            List<Key> selectionKeys = hintMeshKeys.selectionKeys();
            int rowKeyOffset = hintMeshKeys.rowKeyOffset();
            List<Hint> hints = new ArrayList<>();
            int beginGroupIndex = 0;
            Set<Integer> prefixLengths = new HashSet<>();
            for (FixedSizeHintGrid fixedSizeHintGrid : fixedSizeHintGrids) {
                int beginHintIndex = hints.size();
                hints.addAll(buildHints(fixedSizeHintGrid,
                        selectionKeys, rowKeyOffset,
                        hintCountSum,
                        beginGroupIndex, groupCount,
                        beginHintIndex,
                        groupRowCount,
                        groupColumnCount, gridOrder,
                        prefixLengths));
                beginGroupIndex +=
                        fixedSizeHintGrid.groupCount(groupRowCount, groupColumnCount);
            }
            hintMesh.hints(hints)
                    .prefixLength(prefixLengths.size() == 1 ?
                            prefixLengths.iterator().next() : -1);
            if (!hints.isEmpty()) {
                HintMeshStyle style =
                        styleForFilter(hintMeshConfiguration, screenFilter);
                List<Decoration> decorations = style.decorations();
                double scale = activeScreen.scale();
                // Tiled: subdecoration (index 1) in each cell, subsubdecoration
                // (index 2) inside each of those.
                hintMesh.subDecoration(buildDecorationMesh(style,
                        hintCellRectangle(hints.getFirst()), scale, zoom,
                        decorations.get(1), decorations.get(2)));
                // Whole-area (index 0): the grid drawn as one big cell. Not the background area,
                // which is the whole screen even when the grid is a small drilled cell.
                Rectangle gridRectangle = Rectangle.union(
                        fixedSizeHintGrids.stream()
                                          .map(FixedSizeHintGrid::rectangle)
                                          .toList());
                hintMesh.decoration(buildDecorationMesh(style, gridRectangle, scale, zoom,
                        decorations.get(0), null));
            }
        }
        else if (type.type().isUiHint()) {
            int hintCount = uiElements.size();
            List<Hint> hints = new ArrayList<>(hintCount);
            AreaCenter orderCenter = type.order().center();
            buildUiHints(hintMeshConfiguration, screenFilter,
                    sortedUiElements(uiElements, type.order(), activeScreen.scale(),
                            type.type() == HintMeshTypeType.UI_OCR && orderCenter != null ?
                                    areaCenterPoint(orderCenter) : orderPoint),
                    shownHints, hints);
            hintMesh.hints(hints)
                    .prefixLength(-1)
                    .area(uiArea)
                    .backgroundArea(uiArea)
                    .boxCenterByCell(boxCenterByCell(type, uiElements));
        }
        else {
            List<Point> positions = currentPositionHistory.positions();
            int hintCount = positions.size();
            List<Hint> hints = new ArrayList<>(hintCount);
            List<Key> selectionKeys =
                    hintMeshConfiguration.keysByFilter().get(screenFilter).selectionKeys();
            List<List<Key>> keySequences =
                    keySequences(selectionKeys, selectionKeys, hintCount, type.labelLength(),
                            type.sameKeyLabelsFirst());
            for (int positionIndex = 0; positionIndex < hintCount; positionIndex++) {
                Point point = positions.get(positionIndex);
                if (areaOverride != null && !areaOverride.contains(point.x(), point.y()))
                    continue;
                hints.add(new Hint(zoom.zoomedX(point.x()), zoom.zoomedY(point.y()),
                        -1, -1, keySequences.get(positionIndex), null));
            }
            hintMesh.hints(hints)
                    .prefixLength(-1);
            // Background covers all screens that contain at least one hint.
            List<Rectangle> screenRectanglesWithHint = screenManager.screens()
                    .stream()
                    .map(Screen::rectangle)
                    .filter(screenRectangle -> hints.stream()
                                                    .anyMatch(hint -> screenRectangle.contains(
                                                            hint.centerX(), hint.centerY())))
                    .toList();
            if (areaOverride != null)
                hintMesh.area(areaOverride).backgroundArea(areaOverride);
            else if (!screenRectanglesWithHint.isEmpty()) {
                Rectangle hintScreensRectangle = Rectangle.union(screenRectanglesWithHint);
                hintMesh.area(hintScreensRectangle).backgroundArea(hintScreensRectangle);
            }
        }
        // Prefer the live selection from the current mesh when the hint
        // area overlaps (e.g. zoom toggle). This is authoritative: do not
        // fall through to hintMeshStates even if the live selection is empty.
        boolean selectionResolved = false;
        if (this.hintMesh != null && !this.hintMesh.hints().isEmpty() &&
            !hintMesh.hints().isEmpty() &&
            hintMeshConfiguration.type().type() != HintMeshTypeType.POSITION_HISTORY) {
            Rectangle oldBounds = hintCenterBounds(this.hintMesh.hints(), currentZoom);
            Rectangle newBounds = hintCenterBounds(hintMesh.hints(), zoom);
            List<Key> selectedKeySequence = this.hintMesh.selectedKeySequence();
            // Only carry the selection over to hints it can still select: a mesh covering the same
            // area can label it with fewer keys, and a selection longer than its labels then matches
            // nothing and grows with every keypress.
            if (oldBounds.overlapRatio(newBounds) >= 0.9 &&
                hintMesh.hints()
                        .stream()
                        .anyMatch(hint -> hint.startsWith(selectedKeySequence))) {
                hintMesh.selectedKeySequence(selectedKeySequence);
                selectionResolved = true;
            }
        }
        if (!selectionResolved) {
            HintMeshState previousHintMeshState = hintMeshStates.get(
                    new HintMeshKey(hintMeshConfiguration.type(),
                            hintMeshConfiguration.keysByFilter()
                                                 .get(screenFilter)
                                                 .selectionKeys(),
                            zoomConfiguration));
            if (previousHintMeshState != null &&
                previousHintMeshState.hintMesh.hints()
                                              .equals(hintMesh.hints())) {
                hintMesh.selectedKeySequence(
                        previousHintMeshState.hintMesh.selectedKeySequence());
            }
        }
        PositionHistory savedPositionHistory = savedPositionHistory(hintMeshConfiguration);
        return hintMesh.savedHints(savedHints(savedPositionHistory, hintMesh.hints(), zoom))
                       .hotspotByKeySequence(hotspotByKeySequence(savedPositionHistory,
                               hintMesh.hints(), zoom, hintMeshConfiguration.type()))
                       .build();
    }

    private Map<Rectangle, Point> boxCenterByCell(HintMeshType type, List<UiElement> uiElements) {
        if (type.boxCenter() == BoxCenter.CELL_CENTER)
            return Map.of();
        Map<Rectangle, Point> boxCenterByCell = new HashMap<>();
        for (UiElement uiElement : uiElements)
            boxCenterByCell.put(uiElement.rectangle(),
                    recognizedText.nextCharacterRectangle(uiElement.rectangle()).center());
        return boxCenterByCell;
    }

    private PositionHistory savedPositionHistory(HintMeshConfiguration hintMeshConfiguration) {
        return hintMeshConfiguration.savedPositionHistory() == null ? null :
                positionHistory(hintMeshConfiguration.savedPositionHistory(),
                        activeAppFinder::activeApp, null);
    }

    /** The hints that the positions of the overlay's saved-hints history were saved at. */
    private List<Hint> savedHints(PositionHistory savedPositionHistory, List<Hint> hints,
                                  Zoom zoom) {
        if (savedPositionHistory == null)
            return List.of();
        List<Rectangle> hintCells = savedPositionHistory.hintCells();
        return hints.stream()
                    .filter(hint -> hintCells.contains(unzoomedHintCell(hint, zoom)))
                    .toList();
    }

    private static Map<Rectangle, Point> savedPositionByHintCell(
            PositionHistory savedPositionHistory) {
        Map<Rectangle, Point> savedPositionByHintCell = new HashMap<>();
        if (savedPositionHistory != null)
            for (SavedPosition savedPosition : savedPositionHistory.savedPositions())
                if (savedPosition.hintCell() != null)
                    savedPositionByHintCell.put(savedPosition.hintCell(),
                            savedPosition.point());
        return savedPositionByHintCell;
    }

    private Map<List<Key>, Point> hotspotByKeySequence(PositionHistory savedPositionHistory,
                                                     List<Hint> hints, Zoom zoom,
                                                     HintMeshType type) {
        Map<Rectangle, Point> savedPositionByHintCell =
                savedPositionByHintCell(savedPositionHistory);
        boolean hotspotsCentered = hotspotsCentered();
        if (hotspotsCentered && savedPositionByHintCell.isEmpty())
            return Map.of();
        Set<Screen> screens = screenManager.screens();
        Map<List<Key>, Point> hotspotByKeySequence = new HashMap<>();
        for (Hint hint : hints) {
            if (!hasHotspot(hint))
                continue;
            Rectangle cell = unzoomedHintCell(hint, zoom);
            Point center = unzoomedHintCenter(hint, zoom);
            Point hotspot = savedPositionByHintCell.get(cell);
            if (hotspot == null && !hotspotsCentered)
                hotspot = cellHotspot(cell, center, screens, type);
            if (hotspot != null && (!hotspotsCentered || !hotspot.equals(center)))
                hotspotByKeySequence.put(hint.keySequence(), zoom.zoomedPoint(hotspot));
        }
        return hotspotByKeySequence;
    }

    private Point cellHotspot(Rectangle cell, Point center, Set<Screen> screens,
                              HintMeshType type) {
        Screen screen = ScreenManager.nearestScreenContaining(screens, center.x(), center.y());
        Point cellPoint = new Point(hotspotCoordinate(cell, true), hotspotCoordinate(cell, false));
        if (type.type() == HintMeshTypeType.UI_OCR)
            cellPoint = recognizedText.cellCharacterCenter(cell, cellPoint);
        return screen.rectangle().nearestPixel(
                Math.round(cellPoint.x() + hotspotXOffset * screen.scale()),
                Math.round(cellPoint.y() + hotspotYOffset * screen.scale()));
    }

    /** Where a cycle of the pattern puts the target in a match: on the center of a character. */
    private Point matchTarget(Rectangle matchCell, PatternConfiguration pattern) {
        Rectangle cell = pattern.cellCharacterOffset() == 0 ? matchCell :
                recognizedText.movedCharacterRectangle(matchCell, pattern.cellCharacterOffset());
        Point characterCenter = recognizedText.cellCharacterCenter(cell,
                new Point(cellCoordinate(cell, pattern.cellXPercent(), true),
                        cellCoordinate(cell, pattern.cellYPercent(), false)));
        Point center = matchCell.center();
        Screen screen = ScreenManager.nearestScreenContaining(screenManager.screens(),
                center.x(), center.y());
        return screen.rectangle().nearestPixel(Math.round(characterCenter.x()),
                Math.round(characterCenter.y()));
    }

    private static boolean hasHotspot(Hint hint) {
        return !hint.keySequence().isEmpty() && hasCell(hint);
    }

    private static boolean hasCell(Hint hint) {
        return hint.cellWidth() > 0 || hint.elementRectangle() != null;
    }

    private static Point unzoomedHintCenter(Hint hint, Zoom zoom) {
        return new Point(Math.round(zoom.unzoomedX(hint.centerX())),
                Math.round(zoom.unzoomedY(hint.centerY())));
    }

    private double hotspotCoordinate(Rectangle cell, boolean horizontal) {
        return cellCoordinate(cell, horizontal ? cellXPercent : cellYPercent, horizontal);
    }

    private static double cellCoordinate(Rectangle cell, double percent, boolean horizontal) {
        return horizontal ?
                cellCoordinate(cell.x() + percent * cell.width(), cell.x(), cell.width()) :
                cellCoordinate(cell.y() + percent * cell.height(), cell.y(), cell.height());
    }

    /** A position is saved at the last selected hint when it is that hint's hotspot. */
    private SavedPosition targetPosition(PositionHistory positionHistory) {
        Point target = target();
        return savedPosition(positionHistory, target, lastSelectedHotspot != null &&
                Math.round(target.x()) == lastSelectedHotspot.x() &&
                Math.round(target.y()) == lastSelectedHotspot.y() ?
                lastSelectedHintRectangles().cell() : null, null);
    }

    /** A position that follows the text is on the nearest character. */
    private SavedPosition savedPosition(PositionHistory positionHistory, Point point,
                                        Rectangle hintCell, Offset rangeOtherEndOffset) {
        RecognizedText text = viewportOrAreaText();
        if (!positionHistory.configuration().followsText() ||
            !readsText(currentMode.hintMesh()) || text.empty())
            return new SavedPosition(point, hintCell, null, rangeOtherEndOffset);
        Rectangle viewport = viewport();
        // After a swap with the other end of the range, the target can be out of the viewport.
        if (viewport == null && !rangeKeptLines.isEmpty())
            return new SavedPosition(point, hintCell,
                    new TextFollowState(rangeOtherEndTextFollowState.nearbyText(),
                            rangeOtherEndTextFollowState.nearbyTextPoint(), recognizedText,
                            lastScrolledViewport), rangeOtherEndOffset);
        if (lastScanMayBeStale())
            return new SavedPosition(point, hintCell,
                    new TextFollowState(null, point, recognizedText, viewport),
                    rangeOtherEndOffset);
        Point nearestCharacterCenter = text.nearestCharacterRectangle(point).center();
        return new SavedPosition(nearestCharacterCenter, hintCell, new TextFollowState(
                text.nearbyText(nearestCharacterCenter, savedPositionNearbyLineCount),
                nearestCharacterCenter, recognizedText, viewport), rangeOtherEndOffset);
    }

    /** The rectangles of the last selected hint: see {@link HintRectangles}. */
    public HintRectangles lastSelectedHintRectangles() {
        return hintRectangles(lastSelectedHintCell != null ? lastSelectedHintCell :
                new Rectangle((int) lastSelectedHotspot.x(), (int) lastSelectedHotspot.y(),
                        0, 0));
    }

    /** The cell, and the rectangle of the box the overlay draws for the hint with that cell. */
    public HintRectangles hintRectangles(Rectangle hintCell) {
        if (hintMesh != null)
            for (Hint hint : hintMesh.hints())
                if (unzoomedHintCell(hint, currentZoom).equals(hintCell))
                    return new HintRectangles(hintCell, overlay.hintBoxRectangle(hint));
        return new HintRectangles(hintCell, null);
    }

    /** Shows a save, unsave or clear on the overlay that styles that history's positions. */
    private void showSavedPositions(String positionHistoryName) {
        if (positionHistoryName.equals(currentMode.hintMesh().savedPositionHistory()))
            showSavedHintsAndHotspots();
    }

    /** A completed selection is not drawn, as in finalizeHintSelection, and UI hints still being
     *  found are built with them once they are. */
    private void showSavedHintsAndHotspots() {
        if (hintMesh == null || hintJustSelected || pendingUiHintQuery != null)
            return;
        setSavedHintsAndHotspots();
        overlay.setHintMesh(hintMesh, currentZoom, true);
    }

    private void setSavedHintsAndHotspots() {
        HintMeshConfiguration hintMeshConfiguration = currentMode.hintMesh();
        PositionHistory savedPositionHistory = savedPositionHistory(hintMeshConfiguration);
        hintMesh = hintMesh.builder()
                           .savedHints(savedHints(savedPositionHistory, hintMesh.hints(),
                                   currentZoom))
                           .hotspotByKeySequence(hotspotByKeySequence(savedPositionHistory,
                                   hintMesh.hints(), currentZoom, hintMeshConfiguration.type()))
                           .build();
        hintMeshStates.computeIfPresent(new HintMeshKey(hintMeshConfiguration.type(),
                        hintMeshConfiguration.keysByFilter().get(screenFilter).selectionKeys(),
                        currentMode.zoom()),
                (k, hintMeshState) -> new HintMeshState(hintMesh,
                        hintMeshState.previousModeSelectedHotspot,
                        hintMeshState.previousModeSelectedHintCell));
    }

    private void buildUiHints(HintMeshConfiguration hintMeshConfiguration,
                           ScreenFilter screenFilter,
                           List<UiElement> uiElements, List<Hint> shownHints,
                           List<Hint> hints) {
        List<Key> selectionKeys =
                hintMeshConfiguration.keysByFilter().get(screenFilter).selectionKeys();
        List<Key> startKeys = labelStartKeys(hintMeshConfiguration, selectionKeys);
        List<List<Key>> keySequences = keySequences(startKeys, selectionKeys, uiElements.size(),
                hintMeshConfiguration.type().labelLength(),
                hintMeshConfiguration.type().sameKeyLabelsFirst());
        if (!startKeys.isEmpty())
            keySequences = elementKeySequences(uiElements, keySequences, shownHints);
        for (int i = 0; i < uiElements.size(); i++) {
            UiElement element = uiElements.get(i);
            hints.add(new Hint(element.centerX(), element.centerY(),
                    -1, -1, keySequences.get(i), element.rectangle()));
        }
    }

    /** An element at the place of a shown hint keeps its label, if the new labels have it. */
    private static List<List<Key>> elementKeySequences(List<UiElement> uiElements,
                                                       List<List<Key>> keySequences,
                                                       List<Hint> shownHints) {
        Map<Rectangle, List<Key>> shownKeySequenceByElementRectangle = new HashMap<>();
        for (Hint hint : shownHints)
            shownKeySequenceByElementRectangle.put(hint.elementRectangle(), hint.keySequence());
        Set<List<Key>> freeKeySequences = new LinkedHashSet<>(keySequences);
        List<List<Key>> elementKeySequences = new ArrayList<>();
        for (UiElement element : uiElements) {
            List<Key> shownKeySequence =
                    shownKeySequenceByElementRectangle.get(element.rectangle());
            elementKeySequences.add(
                    freeKeySequences.remove(shownKeySequence) ? shownKeySequence : null);
        }
        Set<List<Key>> shownKeySequences =
                new HashSet<>(shownKeySequenceByElementRectangle.values());
        Iterator<List<Key>> freeKeySequenceIterator = freeKeySequences.stream()
                .sorted(Comparator.comparing(shownKeySequences::contains))
                .iterator();
        elementKeySequences.replaceAll(keySequence ->
                keySequence != null ? keySequence : freeKeySequenceIterator.next());
        return elementKeySequences;
    }

    private static List<List<Key>> keySequences(List<Key> startKeys, List<Key> keys,
                                                int hintCount, LabelLength labelLength,
                                                boolean sameKeyLabelsFirst) {
        if (startKeys.isEmpty())
            return Collections.nCopies(hintCount, List.of());
        return switch (labelLength) {
            case SHORTEST ->
                    shortestLengthKeySequences(startKeys, keys, hintCount, sameKeyLabelsFirst);
            case EQUAL -> equalLengthKeySequences(startKeys, keys, hintCount, sameKeyLabelsFirst);
        };
    }

    private static List<List<Key>> shortestLengthKeySequences(List<Key> startKeys,
                                                              List<Key> keys,
                                                              int hintCount,
                                                              boolean sameKeyLabelsFirst) {
        // A label that becomes keys.size() longer labels adds keys.size() - 1 labels.
        int keySequenceCount = sameKeyLabelsFirst ?
                hintCount + Math.floorMod(startKeys.size() - hintCount, keys.size() - 1) :
                hintCount;
        List<List<Key>> keySequences = new ArrayList<>(keySequenceCount);
        for (int hintIndex = 0; hintIndex < keySequenceCount; hintIndex++)
            keySequences.add(
                    shortestLengthKeySequence(startKeys, keys, keySequenceCount, hintIndex));
        if (sameKeyLabelsFirst)
            keySequences.sort(Comparator
                    .comparingInt((List<Key> keySequence) -> keySequence.size())
                    .thenComparing(keySequence -> keySequence.stream().distinct().count() > 1));
        return keySequences.subList(0, hintCount);
    }

    private static List<List<Key>> equalLengthKeySequences(List<Key> startKeys, List<Key> keys,
                                                           int hintCount,
                                                           boolean sameKeyLabelsFirst) {
        int length = 1;
        for (long keySequenceCount = startKeys.size(); keySequenceCount < hintCount;
             keySequenceCount *= keys.size())
            length++;
        List<List<Key>> keySequences = new ArrayList<>(hintCount);
        if (sameKeyLabelsFirst)
            for (Key startKey : startKeys.subList(0, Math.min(startKeys.size(), hintCount)))
                keySequences.add(Collections.nCopies(length, startKey));
        for (int usedKeyCount = 1; keySequences.size() < hintCount; usedKeyCount++) {
            int usedKeySequenceCount = 1;
            for (int keyPosition = 0; keyPosition < length; keyPosition++)
                usedKeySequenceCount *= usedKeyCount;
            List<int[]> newKeyIndexSequences = new ArrayList<>();
            for (int sequenceIndex = 0; sequenceIndex < usedKeySequenceCount; sequenceIndex++) {
                int[] keyIndexes = new int[length];
                int remainder = sequenceIndex;
                for (int keyPosition = length - 1; keyPosition >= 0; keyPosition--) {
                    keyIndexes[keyPosition] = remainder % usedKeyCount;
                    remainder /= usedKeyCount;
                }
                if (Arrays.stream(keyIndexes).max().getAsInt() == usedKeyCount - 1 &&
                    (!sameKeyLabelsFirst || Arrays.stream(keyIndexes).distinct().count() > 1))
                    newKeyIndexSequences.add(keyIndexes);
            }
            newKeyIndexSequences.sort(
                    Comparator.comparingInt(keyIndexes -> Arrays.stream(keyIndexes).sum()));
            for (int[] keyIndexes : newKeyIndexSequences) {
                if (keySequences.size() == hintCount)
                    break;
                if (startKeys.contains(keys.get(keyIndexes[0])))
                    keySequences.add(Arrays.stream(keyIndexes).mapToObj(keys::get).toList());
            }
        }
        return keySequences;
    }

    static List<UiElement> sortedUiElements(List<UiElement> uiElements, UiHintOrder order,
                                            double scale, Point point) {
        return switch (order) {
            case TOP_TO_BOTTOM -> bandSortedUiElements(uiElements, UiElement::centerY,
                    UiElement::centerX, scale);
            case BOTTOM_TO_TOP -> bandSortedUiElements(uiElements,
                    uiElement -> -uiElement.centerY(), UiElement::centerX, scale);
            case LEFT_TO_RIGHT -> bandSortedUiElements(uiElements, UiElement::centerX,
                    UiElement::centerY, scale);
            case RIGHT_TO_LEFT -> bandSortedUiElements(uiElements,
                    uiElement -> -uiElement.centerX(), UiElement::centerY, scale);
            case READING -> uiElements;
            case RANDOM -> {
                List<UiElement> shuffledElements = bandSortedUiElements(uiElements,
                        UiElement::centerY, UiElement::centerX, scale);
                Collections.shuffle(shuffledElements, new Random(0));
                yield shuffledElements;
            }
            case ACTIVE_SCREEN_CENTER, MOUSE, TARGET, LAST_SELECTED_HINT, ACTIVE_WINDOW_CENTER,
                 LAST_OVERLAY_AREA_CENTER -> uiElements.stream()
                    .sorted(Comparator.comparingDouble(uiElement -> Math.hypot(
                            uiElement.centerX() - point.x(), uiElement.centerY() - point.y())))
                    .toList();
        };
    }

    private static List<UiElement> bandSortedUiElements(List<UiElement> uiElements,
                                                        ToDoubleFunction<UiElement> coordinate,
                                                        ToDoubleFunction<UiElement> bandCoordinate,
                                                        double scale) {
        List<UiElement> sortedElements = new ArrayList<>(uiElements);
        sortedElements.sort(Comparator.comparingDouble(coordinate));
        int bandBeginIndex = 0;
        for (int i = 1; i <= sortedElements.size(); i++) {
            if (i == sortedElements.size() ||
                coordinate.applyAsDouble(sortedElements.get(i)) -
                coordinate.applyAsDouble(sortedElements.get(i - 1)) >
                maxBandGapUnzoomed * scale) {
                sortedElements.subList(bandBeginIndex, i)
                              .sort(Comparator.comparingDouble(bandCoordinate));
                bandBeginIndex = i;
            }
        }
        return sortedElements;
    }

    private List<Screen> sortedScreens() {
        return screenManager.screens()
                            .stream()
                            .sorted(Comparator.comparing(
                                                      (Screen s) -> s.rectangle().x())
                                              .thenComparing(
                                                      s -> s.rectangle().y()))
                            .toList();
    }

    private static List<Hint> buildHints(FixedSizeHintGrid fixedSizeHintGrid,
                                         List<Key> selectionKeys, int rowKeyOffset, int hintCount,
                                         int beginGroupIndex, int groupCount,
                                         int beginHintIndex, int groupRowCount,
                                         int groupColumnCount, HintGridOrder gridOrder,
                                         Set<Integer> prefixLengths) {
        int rowCount = fixedSizeHintGrid.rowCount();
        int columnCount = fixedSizeHintGrid.columnCount();
        double hintMeshX = fixedSizeHintGrid.hintMeshX();
        double hintMeshY = fixedSizeHintGrid.hintMeshY();
        double cellWidth = fixedSizeHintGrid.cellWidth;
        double cellHeight = fixedSizeHintGrid.cellHeight;
        int gridHintCount = rowCount * columnCount;
        List<Hint> hints = new ArrayList<>(gridHintCount);
        int hintIndex = beginHintIndex;
        double rowHeightOffset = 0;
        for (int rowIndex = 0; rowIndex < rowCount; rowIndex++) {
            double columnWidthOffset = 0;
            for (int columnIndex = 0; columnIndex < columnCount; columnIndex++) {
                List<Key> keySequence = hintKeySequence(selectionKeys, rowKeyOffset, hintCount,
                        beginGroupIndex, groupCount,
                        hintIndex,
                        rowIndex, columnIndex,
                        rowCount, columnCount,
                        groupRowCount, groupColumnCount, gridOrder,
                        prefixLengths);
                double hintCenterX = hintMeshX + columnWidthOffset + cellWidth / 2d;
                double hintCenterY = hintMeshY + rowHeightOffset + cellHeight / 2d;
                hints.add(new Hint(hintCenterX, hintCenterY, cellWidth, cellHeight,
                        keySequence, null));
                hintIndex++;
                columnWidthOffset += cellWidth;
            }
            rowHeightOffset += cellHeight;
        }
        return hints;
    }

    /**
     * If columnCount * cellWidth is 1898, spread the 1920 - 1898 = 22 pixels across the cells.
     */
    public static boolean[] distributeTrueUniformly(int arraySize, int trueCount) {
        if (trueCount > arraySize)
            throw new IllegalArgumentException();
        boolean[] distribution = new boolean[arraySize];
        double step = (double) arraySize / trueCount;
        double position = 0.0;
        for (int i = 0; i < trueCount; i++) {
            int index = (int) position;
            distribution[index] = true;
            position += step;
        }
        return distribution;
    }

    private static List<Key> hintKeySequence(List<Key> keys, int rowKeyOffset, int hintCount,
                                             int beginGroupIndex, int groupCount,
                                             int hintIndex,
                                             int rowIndex, int columnIndex,
                                             int rowCount, int columnCount,
                                             int groupRowCount, int groupColumnCount,
                                             HintGridOrder gridOrder,
                                             Set<Integer> prefixLengths) {
        if (keys.isEmpty())
            return List.of();
        int groupCountPerRow = (int) Math.ceil((double) columnCount / groupColumnCount);
        int groupCountPerColumn = (int) Math.ceil((double) rowCount / groupRowCount);
        int keyCount = keys.size();
        if (rowIndex != -1) {
            if (hintCount <= keyCount) {
                return List.of(keys.get(hintIndex));
            }
            // With no groups, we want the hints to look like this:
            // (column prefix)(row suffix)
            // (aa)(aa), (ab)(aa), ..., (ba)(aa), ..., (zz)(aa)
            // (aa)(ab), (ab)(ab), ..., (ba)(aa), ..., (zz)(ab)
            // ...
            // (aa)(ba), (ab)(ba), ..., (ba)(aa), ..., (zz)(ba)
            // ...
            // (aa)(zz), (ab)(zz), ..., (ba)(aa), ..., (zz)(zz)
            // The ideal situation is when rowCount = columnCount = hintKeys.size().
            // With groups (here groupRowCount = 6 and groupColumnCount = 5):
            // qq qw qe qr qt wq ww we wr wt ... tq tw te tr tt
            // qa qs qd qf qg wa ws wd wf wg ... ta ts td tf tg
            // ...
            // yq yw ye yr yt ... pq pw pe pr pt
            // ...
            // yn ym y, y. y/ ... pn pm p, p. p/
            HintKeySequenceParts parts =
                    hintKeySequenceParts(gridOrder, keyCount,
                            columnIndex, rowIndex,
                            groupCountPerRow, groupCountPerColumn,
                            groupColumnCount, groupRowCount, beginGroupIndex,
                            groupCount, hintCount);
            int second = parts.second + rowKeyOffset;
            if (parts.oneOne) {
                prefixLengths.add(1);
                return List.of(
                        keys.get(parts.first),
                        keys.get(second % keyCount)
                );
            }
            else if (parts.threeOrFour) {
                if (parts.oneTwo) {
                    prefixLengths.add(1);
                    return List.of(
                            keys.get(parts.first),
                            keys.get(second / keyCount % keyCount),
                            keys.get(second % keyCount)
                    );
                }
                if (parts.twoOne) {
                    prefixLengths.add(2);
                    return List.of(
                            keys.get(parts.first / keyCount),
                            keys.get(parts.first % keyCount),
                            keys.get(second % keyCount)
                    );
                }
                if (parts.twoTwo) { // 6^4 = 1296 hints
                    prefixLengths.add(2);
                    return List.of(
                            keys.get(parts.first / keyCount),
                            keys.get(parts.first % keyCount),
                            keys.get(second / keyCount % keyCount),
                            keys.get(second % keyCount)
                    );
                }
            }
        }
        // Give up trying to have (column prefix)(row suffix).
        // Just try to minimize the hint length.
        return shortestLengthKeySequence(keys, keys, hintCount, hintIndex);
    }

    private static List<Key> shortestLengthKeySequence(List<Key> startKeys, List<Key> keys,
                                                       int hintCount, int hintIndex) {
        int keyCount = keys.size();
        int shortHintCount = startKeys.size();
        int firstKeyDivisor = 1;
        while ((long) shortHintCount * keyCount <= hintCount) {
            shortHintCount *= keyCount;
            firstKeyDivisor *= keyCount;
        }
        shortHintCount -= Math.ceilDiv(hintCount - shortHintCount, keyCount - 1);
        int shortHintIndex = hintIndex < shortHintCount ? hintIndex :
                shortHintCount + (hintIndex - shortHintCount) / keyCount;
        List<Key> keySequence = new ArrayList<>();
        keySequence.add(startKeys.get(shortHintIndex / firstKeyDivisor));
        for (int divisor = firstKeyDivisor / keyCount; divisor != 0; divisor /= keyCount)
            keySequence.add(keys.get(shortHintIndex / divisor % keyCount));
        if (hintIndex >= shortHintCount)
            keySequence.add(keys.get((hintIndex - shortHintCount) % keyCount));
        return keySequence;
    }

    /**
     * columnIndex is the index of the column in the current FixedSizeHintGrid.
     * columnCount is the number of columns in the current FixedSizeHintGrid.
     * groupCountPerRow is the number of groups in a row of the current FixedSizeHintGrid.
     */
    private static HintKeySequenceParts hintKeySequenceParts(HintGridOrder gridOrder, int keyCount,
                                                             int columnIndex, int rowIndex,
                                                             int groupCountPerRow,
                                                             int groupCountPerColumn,
                                                             int groupColumnCount, int groupRowCount,
                                                             int beginGroupIndex,
                                                             int groupCount, int hintCount) {
        int first;
        int maxFirst;
        int second;
        int maxSecond;
        if (gridOrder == HintGridOrder.TOP_TO_BOTTOM) {
            columnIndex += beginGroupIndex * groupColumnCount
                           + rowIndex / groupRowCount * (groupCountPerRow * groupColumnCount);
            int columnCount = groupCount * groupColumnCount;

            first = columnIndex / groupColumnCount;
            maxFirst = (columnCount - 1) / groupColumnCount;
            second = columnIndex % groupColumnCount + rowIndex % groupRowCount * groupColumnCount;
            maxSecond = groupColumnCount - 1 + (groupRowCount - 1) * groupColumnCount;
        }
        else {
            rowIndex += beginGroupIndex * groupRowCount
                        + columnIndex / groupColumnCount * (groupCountPerColumn * groupRowCount);
            int rowCount = groupCount * groupRowCount;

            first = rowIndex / groupRowCount;
            maxFirst = (rowCount - 1) / groupRowCount;
            second = rowIndex % groupRowCount + columnIndex % groupColumnCount * groupRowCount;
            maxSecond = groupRowCount - 1 + (groupColumnCount - 1) * groupRowCount;
        }
        boolean oneOne = maxFirst <= keyCount - 1 && maxSecond <= keyCount - 1;
        boolean threeOrFour = !oneOne && hintCount >= 100 &&
                              maxFirst <= Math.pow(keyCount, 2) - 1 &&
                              maxSecond <= Math.pow(keyCount, 2) - 1;
        // Length 3 if rowCount or columnCount <= keyCount.
        boolean oneTwo = threeOrFour && maxFirst <= keyCount - 1;
        boolean twoOne = threeOrFour && maxSecond <= keyCount - 1;
        // We don't do length 4 if keyCount too large because the hints would
        // always start with A or B.
        boolean twoTwo = threeOrFour && keyCount <= 6;

        return new HintKeySequenceParts(first, maxFirst, second, maxSecond, oneOne,
                threeOrFour, oneTwo, twoOne, twoTwo);
    }

    /**
     * With simple AA-ZZ labels, first is e.g. H, maxFirst is Z, second is I, maxSecond is Z.
     */
    private record HintKeySequenceParts(int first, int maxFirst, int second, int maxSecond,
                                        boolean oneOne, boolean threeOrFour, boolean oneTwo, boolean twoOne, boolean twoTwo) {

    }

    private FixedSizeHintGrid hintGridForArea(Rectangle areaRectangle,
                                              HintGridShape gridShape, double scale,
                                              Zoom zoom) {
        HintCellSizing cellSizing = gridShape.cellSizing();
        return switch (cellSizing.type()) {
            case FIXED -> fixedSizeHintGrid(
                    areaRectangle, gridShape.maxRowCount(),
                    gridShape.maxColumnCount(),
                    cellSizing.cellWidth() * scale * zoom.percent(),
                    cellSizing.cellHeight() * scale * zoom.percent());
            case FIT -> fitToAreaHintGrid(
                    areaRectangle, gridShape.maxRowCount(), gridShape.maxColumnCount());
        };
    }

    // Divides the area into maxRowCount x maxColumnCount cells that fill it exactly.
    private FixedSizeHintGrid fitToAreaHintGrid(Rectangle areaRectangle, int rowCount,
                                                int columnCount) {
        double cellWidth = (double) areaRectangle.width() / columnCount;
        double cellHeight = (double) areaRectangle.height() / rowCount;
        return new FixedSizeHintGrid(areaRectangle.x(), areaRectangle.y(),
                cellWidth * columnCount, cellHeight * rowCount, rowCount, columnCount,
                cellWidth, cellHeight);
    }

    /** The desktop region a hint's cell covers. A UI hint's cell is its element, and a hint
     *  without a cell has an empty one on its center. */
    private static Rectangle unzoomedHintCell(Hint hint, Zoom zoom) {
        double cellWidth = hint.elementRectangle() == null ? Math.max(0, hint.cellWidth()) :
                hint.elementRectangle().width();
        double cellHeight = hint.elementRectangle() == null ? Math.max(0, hint.cellHeight()) :
                hint.elementRectangle().height();
        int left = (int) Math.round(zoom.unzoomedX(hint.centerX() - cellWidth / 2));
        int top = (int) Math.round(zoom.unzoomedY(hint.centerY() - cellHeight / 2));
        return new Rectangle(left, top,
                (int) Math.round(zoom.unzoomedX(hint.centerX() + cellWidth / 2)) - left,
                (int) Math.round(zoom.unzoomedY(hint.centerY() + cellHeight / 2)) - top);
    }

    private static Rectangle hintCellRectangle(Hint hint) {
        // Round the cell's edges (not its center and width independently) so this matches the
        // renderer's box geometry. Otherwise the drilled-into area can be a pixel narrower than the
        // box the crop reveals, leaving a seam on the grid's right/bottom during the transition.
        int left = (int) Math.round(hint.centerX() - hint.cellWidth() / 2);
        int top = (int) Math.round(hint.centerY() - hint.cellHeight() / 2);
        return new Rectangle(left, top,
                (int) Math.round(hint.centerX() + hint.cellWidth() / 2) - left,
                (int) Math.round(hint.centerY() + hint.cellHeight() / 2) - top);
    }

    private static HintMeshStyle styleForFilter(HintMeshConfiguration configuration,
                                                ScreenFilter filter) {
        HintMeshStyle style = configuration.styleByFilter().get(filter);
        if (style != null)
            return style;
        return configuration.styleByFilter().get(
                ScreenFilter.AnyScreenFilter.ANY_SCREEN_FILTER);
    }

    /**
     * Builds a decoration grid laid out inside area. When childDecoration is
     * non-null, a deeper decoration is built inside each cell of this one.
     */
    private HintMesh buildDecorationMesh(HintMeshStyle style, Rectangle area,
                                         double scale, Zoom zoom, Decoration decoration,
                                         Decoration childDecoration) {
        // A single cell draws no interior lines, but still shows if it has a label, a
        // perimeter, or a fill (e.g. a whole-area 1x1 with label-override).
        boolean hasGrid = decoration.maxRowCount() * decoration.maxColumnCount() > 1;
        boolean hasLabel = !decoration.labelOverride().isEmpty()
                           || !decoration.labelKeys().isEmpty();
        boolean hasFill = decoration.boxOpacity() > 0;
        if (!hasGrid && !hasLabel && !decoration.boxFramed() && !hasFill)
            return null;
        HintGridShape decorationShape = new HintGridShape(
                decoration.maxRowCount(), decoration.maxColumnCount(),
                new HintCellSizing(HintCellSizing.HintCellSizingType.FIT, 0, 0),
                decoration.maxRowCount(), decoration.maxColumnCount(),
                HintGridOrder.TOP_TO_BOTTOM);
        FixedSizeHintGrid grid = hintGridForArea(area, decorationShape, scale, zoom);
        int groupRowCount = Math.min(grid.rowCount(), decorationShape.groupRowCount());
        int groupColumnCount = Math.min(grid.columnCount(),
                decorationShape.groupColumnCount());
        int groupCount = grid.groupCount(groupRowCount, groupColumnCount);
        Set<Integer> prefixLengths = new HashSet<>();
        List<Hint> decorationHints = buildHints(grid, decoration.labelKeys(), 0,
                grid.hintCount(), 0, groupCount, 0, groupRowCount,
                groupColumnCount, decorationShape.order(),
                prefixLengths);
        int prefixLength = prefixLengths.size() == 1 ?
                prefixLengths.iterator().next() : -1;
        HintMeshStyle decorationStyle = style.builder()
                .boxColor(decoration.boxColor())
                .boxOpacity(decoration.boxOpacity())
                .boxBorderThickness(decoration.boxBorderThickness())
                .boxBorderLength(decoration.boxBorderLength())
                .boxBorderColor(decoration.boxBorderColor())
                .boxBorderOpacity(decoration.boxBorderOpacity())
                .boxBorderRadius(decoration.boxBorderRadius())
                .prefixInBackground(false)
                .groupBoxEnabled(false)
                .boxWidthPercent(1d)
                .boxHeightPercent(1d)
                .backgroundOpacity(0d)
                .build(style);
        ScreenFilterMap<HintMeshStyle> decorationStyleByFilter = new ScreenFilterMap<>(
                Map.of(ScreenFilter.AnyScreenFilter.ANY_SCREEN_FILTER, decorationStyle));
        HintMesh childMesh = null;
        if (childDecoration != null) {
            Rectangle decorationCell = new Rectangle(
                    (int) Math.round(grid.hintMeshX()),
                    (int) Math.round(grid.hintMeshY()),
                    (int) Math.round(grid.cellWidth()),
                    (int) Math.round(grid.cellHeight()));
            childMesh = buildDecorationMesh(style, decorationCell, scale, zoom,
                    childDecoration, null);
        }
        return new HintMesh(true, false, decorationHints, prefixLength, List.of(),
                decorationStyleByFilter, area, area, null, childMesh, List.of(), Map.of(),
                Map.of());
    }

    private FixedSizeHintGrid fixedSizeHintGrid(Rectangle areaRectangle, int maxRowCount,
                                                int maxColumnCount, double cellWidth,
                                                double cellHeight) {
        double hintMeshX, hintMeshY, hintMeshWidth, hintMeshHeight;
        int rowCount = Math.max(1, Math.min(maxRowCount,
                (int) ((double) areaRectangle.height() / cellHeight)));
        int columnCount = Math.max(1, Math.min(maxColumnCount,
                (int) ((double) areaRectangle.width() / cellWidth)));
        hintMeshWidth = columnCount * cellWidth;
        // If there is space left around the edges, and the max cell count (in one direction) is reached,
        // we want to increase the cell size only if the space left is smaller than
        // the user-defined max size of a cell. Otherwise, it is a 2-pass hint scenario,
        // and it means there is a lot of space left, and we do not want to fill it.
        // If the max cell count is not reached, we can either:
        // 1. increase the cell size (even if it becomes greater than the user-defined max size)
        // 2. or increase the cell count and decrease the size so that it fills the space
        // (Currently, we only do 1.)
        boolean maxColumnCountReached = columnCount == maxColumnCount;
        double spareWidth = areaRectangle.width() - hintMeshWidth;
        if (spareWidth > 0) {
            if (maxColumnCountReached) {
                if (spareWidth < cellWidth) {
                    hintMeshWidth = areaRectangle.width();
                    cellWidth = (double) areaRectangle.width() / columnCount;
                }
            }
            else {
                // (Imagine the max column count is infinite.)
                hintMeshWidth = areaRectangle.width();
                cellWidth = (double) areaRectangle.width() / columnCount;
            }
        }
        hintMeshHeight = rowCount * cellHeight;
        boolean maxRowCountReached = rowCount == maxRowCount;
        double spareHeight = areaRectangle.height() - hintMeshHeight;
        if (spareHeight > 0) {
            if (maxRowCountReached) {
                if (spareHeight < cellHeight) {
                    hintMeshHeight = areaRectangle.height();
                    cellHeight = (double) areaRectangle.height() / rowCount;
                }
            }
            else {
                hintMeshHeight = areaRectangle.height();
                cellHeight = (double) areaRectangle.height() / rowCount;
            }
        }
        if (areaRectangle.height() - hintMeshHeight > 0
            && areaRectangle.height() - hintMeshHeight < rowCount)
            hintMeshHeight = areaRectangle.height();
        hintMeshX = areaRectangle.center().x() - hintMeshWidth / 2;
        hintMeshY = areaRectangle.center().y() - hintMeshHeight / 2;
        return new FixedSizeHintGrid(hintMeshX, hintMeshY, hintMeshWidth, hintMeshHeight,
                rowCount, columnCount, cellWidth, cellHeight);
    }

    private record FixedSizeHintGrid(double hintMeshX, double hintMeshY, double hintMeshWidth,
                                     double hintMeshHeight, int rowCount, int columnCount,
                                     double cellWidth, double cellHeight) {

        /** Rounded on its edges, like a hint cell's rectangle. */
        public Rectangle rectangle() {
            int left = (int) Math.round(hintMeshX);
            int top = (int) Math.round(hintMeshY);
            return new Rectangle(left, top,
                    (int) Math.round(hintMeshX + hintMeshWidth) - left,
                    (int) Math.round(hintMeshY + hintMeshHeight) - top);
        }

        public int hintCount() {
            return rowCount * columnCount;
        }

        public int groupCountPerRow(int groupColumnCount) {
            return (int) Math.ceil((double) columnCount / groupColumnCount);
        }

        public int groupCountPerColumn(int groupRowCount) {
            return (int) Math.ceil((double) rowCount / groupRowCount);
        }

        public int groupCount(int groupRowCount, int groupColumnCount) {
            return groupCountPerColumn(groupRowCount) * groupCountPerRow(groupColumnCount);
        }

    }

    @Override
    public void modeTimedOut() {
        // No op.
    }

    public void deselectHintKey() {
        deselectHintKeys(1);
    }

    public void deselectAllHintKeys() {
        deselectHintKeys(Integer.MAX_VALUE);
    }

    private void deselectHintKeys(int keyCount) {
        if (hintCommandsDoNothing())
            // Let user perform an action on deselect (e.g. switch mode) even when UI hint query is ongoing.
            return;
        HintMeshConfiguration hintMeshConfiguration = currentMode.hintMesh();
        if (!hintMeshConfiguration.enabled())
            return;
        // showSavedHintsAndHotspots does not show a save while the selection is complete.
        if (hintJustSelected)
            setSavedHintsAndHotspots();
        hintJustSelected = false;
        List<Key> selectedKeySequence = hintMesh.selectedKeySequence();
        if (!selectedKeySequence.isEmpty()) {
            activateHintMesh(currentMode,
                    hintMesh.builder()
                            .selectedKeySequence(selectedKeySequence.subList(0,
                                    Math.max(0, selectedKeySequence.size() - keyCount)))
                            .build(),
                    hintMeshConfiguration, screenFilter, currentZoom, false, true);
            lastHintCommandSupercedesOtherCommands = true;
        }
    }

    public void selectHintKey(KeyEvent keyEvent) {
        if (hintCommandsDoNothing()) {
            lastHintCommandSupercedesOtherCommands = true;
            return;
        }
        if (keyEvent == null)
            return;
        HintMeshConfiguration hintMeshConfiguration = currentMode.hintMesh();
        if (!hintMeshConfiguration.enabled())
            return;
        HintMeshKeys hintMeshKeys = hintMeshConfiguration.keysByFilter()
                                                         .get(screenFilter);
        if (hintJustSelected || hintMeshKeys.selectionKeys().isEmpty())
            return;
        List<Key> newSelectedKeySequence = new ArrayList<>(hintMesh.selectedKeySequence());
        newSelectedKeySequence.add(selectionKey(keyEvent));
        Hint exactMatchHint = null;
        boolean atLeastOneHintStartsWithNewSelectedHintKeySequence = false;
        for (Hint hint : hintMesh.hints()) {
            if (!hint.startsWith(newSelectedKeySequence))
                continue;
            atLeastOneHintStartsWithNewSelectedHintKeySequence = true;
            if (hint.keySequence().size() == newSelectedKeySequence.size()) {
                exactMatchHint = hint;
                break;
            }
        }
        if (!atLeastOneHintStartsWithNewSelectedHintKeySequence) {
            if (hintMeshConfiguration.eatUnusedSelectionKeys())
                lastHintCommandSupercedesOtherCommands = true;
            return;
        }
        if (exactMatchHint != null) {
            cancelPendingUiHintQuery();
            Point hotspot = hintMesh.hotspot(exactMatchHint);
            Point exactMatchHotspot =
                    isInZoom(exactMatchHint.centerX(), exactMatchHint.centerY()) ?
                            currentZoom.unzoomedPoint(hotspot) : hotspot;
            lastSelectedHotspot = new Point(Math.round(exactMatchHotspot.x()),
                    Math.round(exactMatchHotspot.y()));
            logger.trace("Saving lastSelectedHotspot " + lastSelectedHotspot);
            // Unzoomed, like lastSelectedHotspot: a cell in screen units could not
            // compound, so zooming into it twice would magnify by the same factor.
            pendingSelectedCell =
                    hasCell(exactMatchHint) ? unzoomedHintCell(exactMatchHint, currentZoom) : null;
            lastSelectedHintCell = pendingSelectedCell;
            areaOverride = null;
            moveTargetTo(exactMatchHotspot);
            finalizeHintSelection(exactMatchHint, newSelectedKeySequence);
        }
        else {
            activateHintMesh(currentMode,
                    hintMesh.builder().selectedKeySequence(newSelectedKeySequence).build(),
                    hintMeshConfiguration, screenFilter, currentZoom, false, true);
            lastHintCommandSupercedesOtherCommands = true;
        }
    }

    public boolean labelContinuesWith(KeyEvent keyEvent) {
        if (hintCommandsDoNothing() || hintMesh == null || hintJustSelected)
            return false;
        List<Key> keySequence = new ArrayList<>(hintMesh.selectedKeySequence());
        keySequence.add(selectionKey(keyEvent));
        return hintMesh.hints().stream().anyMatch(hint -> hint.startsWith(keySequence));
    }

    private Key selectionKey(KeyEvent keyEvent) {
        List<Key> selectionKeys =
                currentMode.hintMesh().keysByFilter().get(screenFilter).selectionKeys();
        Key modifiedTypedKey = keyEvent.modifiedTypedKey();
        return modifiedTypedKey != null && selectionKeys.contains(modifiedTypedKey) ?
                modifiedTypedKey : keyEvent.key();
    }

    /**
     * Other commands should be canceled when a deselect hint key is successful,
     * when a select hint key does not trigger a hint match (and there are still some
     * letters to select), and when an unused selection key is eaten.
     */
    public boolean pollLastHintCommandSupercedesOtherCommands() {
        try {
            return lastHintCommandSupercedesOtherCommands;
        } finally {
            lastHintCommandSupercedesOtherCommands = false;
        }
    }

    /** A point on no screen was laid out by the zoom, past the zoomed screen's edge. */
    private boolean isInZoom(double x, double y) {
        return currentZoom.screenRectangle().contains(x, y) ||
               screenManager.screenContaining(x, y) == null;
    }

    private Point unzoomedPoint(Point point) {
        if (!isInZoom(point.x(), point.y()))
            return point;
        return currentZoom.unzoomedPoint(point);
    }

    private void moveTargetTo(Point point) {
        targetPastTextEnd = false;
        if (!mouseFollowsTarget(currentMode)) {
            detachedTarget = new Point(Math.round(point.x()), Math.round(point.y()));
            return;
        }
        moveTo(point);
    }

    private void moveTo(Point point) {
        mouseX = (int) Math.round(point.x());
        mouseY = (int) Math.round(point.y());
        logger.debug("Moving mouse to (" + mouseX + ", " + mouseY + ")");
        mouseManager.moveTo(mouseX, mouseY);
    }

    private void finalizeHintSelection(Hint hint, List<Key> newSelectedKeySequence) {
        HintMeshConfiguration hintMeshConfiguration = currentMode.hintMesh();
        hintJustSelected = true;
        logger.trace("Hint " + keyRedactor.keys(hint.keySequence()) + " selected");
        if (hintMeshConfiguration.visible())
            overlay.animateHintMatch(hint);
        hintMesh =
                hintMesh.builder()
                        .selectedKeySequence(newSelectedKeySequence)
                        .build();
        if (hintMeshConfiguration.modeAfterSelection() != null) {
            logger.warn(
                    currentMode.name() + ".overlay.mode-after-selection has been deprecated: " +
                    "use " + currentMode.name() + ".to." +
                    hintMeshConfiguration.modeAfterSelection() +
                    "=<combo> instead, along with " + currentMode.name() +
                    ".stop.combos=<combo>");
            modeController.switchMode(hintMeshConfiguration.modeAfterSelection());
        }
    }

    /** The histories that have their is<history>empty key: the others have a list for each key. */
    public List<String> positionHistoryNamesWithIsEmptyKey() {
        return positionHistoryConfigurationByName.entrySet().stream()
                .filter(entry -> entry.getValue().isolation() != Isolation.COMBO_COMPLETING_KEY)
                .map(Map.Entry::getKey)
                .toList();
    }

    public Set<String> fieldHistoryNames() {
        return fieldHistoryConfigurationByName.keySet();
    }

    public FieldHistory fieldHistory(String fieldHistoryName, Supplier<App> activeApp) {
        HistoryConfiguration configuration =
                fieldHistoryConfigurationByName.get(fieldHistoryName);
        HistoryKey key = new HistoryKey(fieldHistoryName,
                isolationKey(configuration.isolation(), activeApp, null));
        return fieldHistoryByKey.computeIfAbsent(key,
                historyKey -> new FieldHistory(configuration.maxCount()));
    }

    /** comboCompletingKey is that of the command, null outside of a command. */
    public PositionHistory positionHistory(String positionHistoryName, Supplier<App> activeApp,
                                    Key comboCompletingKey) {
        HistoryConfiguration configuration =
                positionHistoryConfigurationByName.get(positionHistoryName);
        HistoryKey key = new HistoryKey(positionHistoryName,
                isolationKey(configuration.isolation(), activeApp, comboCompletingKey));
        return positionHistoryByKey.computeIfAbsent(key,
                historyKey -> new PositionHistory(historyKey, configuration));
    }

    private static HistoryIsolationKey isolationKey(Isolation isolation, Supplier<App> activeApp,
                                                    Key comboCompletingKey) {
        return switch (isolation) {
            case NONE -> new NoneHistoryIsolationKey();
            case ACTIVE_APP -> new ActiveAppHistoryIsolationKey(activeApp.get());
            case COMBO_COMPLETING_KEY ->
                    new ComboCompletingKeyHistoryIsolationKey(comboCompletingKey);
        };
    }

    public void saveCurrentPosition(String positionHistoryName, Key comboCompletingKey) {
        PositionHistory positionHistory = positionHistory(positionHistoryName,
                activeAppFinder::activeApp, comboCompletingKey);
        positionHistory.save(targetPosition(positionHistory));
        showSavedPositions(positionHistoryName);
    }

    /**
     * Saves the hotspot of each hint that the typed selection keys keep, in the order of the
     * hints. Of more hints than the history holds, it saves the first ones.
     */
    public void saveHints(String positionHistoryName, Key comboCompletingKey) {
        PositionHistory positionHistory = positionHistory(positionHistoryName,
                activeAppFinder::activeApp, comboCompletingKey);
        if (hintMesh != null) {
            List<Key> selectedKeySequence = hintMesh.selectedKeySequence();
            List<Rectangle> cells = hintMesh.hints().stream()
                    .filter(hint -> hasCell(hint) && hint.startsWith(selectedKeySequence))
                    .map(hint -> unzoomedHintCell(hint, currentZoom))
                    .limit(positionHistory.configuration().maxCount())
                    .toList();
            Map<Rectangle, Point> hotspotByCell = hotspotByCell(cells);
            for (Rectangle cell : cells)
                positionHistory.save(
                        savedPosition(positionHistory, hotspotByCell.get(cell), cell, null));
        }
        showSavedPositions(positionHistoryName);
    }

    public void saveRange(String positionHistoryName, Key comboCompletingKey) {
        PositionHistory positionHistory = positionHistory(positionHistoryName,
                activeAppFinder::activeApp, comboCompletingKey);
        List<TextCharacter> characters = rangeCharacters().stream()
                                                          .filter(character ->
                                                                  !character.emptyLine())
                                                          .toList();
        Point target = target();
        Point otherEnd = rangeOtherEnd == null ? target : rangeOtherEnd;
        RecognizedText text = viewportOrAreaText();
        boolean targetSideIsEnd = currentMode.hintMesh().rangeRectangleEnabled() ?
                target.x() > otherEnd.x() :
                text.nearestCharacterIndex(target) > text.nearestCharacterIndex(otherEnd);
        for (int lineStart = 0; lineStart < characters.size(); ) {
            int lineEnd = lineStart + 1;
            while (lineEnd < characters.size() && characters.get(lineEnd).lineIndex() ==
                                                  characters.get(lineStart).lineIndex())
                lineEnd++;
            Point targetSide =
                    characters.get(targetSideIsEnd ? lineEnd - 1 : lineStart).cell().center();
            Point otherSide =
                    characters.get(targetSideIsEnd ? lineStart : lineEnd - 1).cell().center();
            positionHistory.save(savedPosition(positionHistory, targetSide, null,
                    new Offset((int) Math.round(otherSide.x() - targetSide.x()),
                            (int) Math.round(otherSide.y() - targetSide.y()))));
            lineStart = lineEnd;
        }
        showSavedPositions(positionHistoryName);
    }

    /** Saves the start of each line of the range, or of the text, that has a match of the
     *  match-pattern of the overlay, or that has none. */
    public void saveMatchLines(String positionHistoryName, boolean withMatch,
                               Key comboCompletingKey) {
        PositionHistory positionHistory = positionHistory(positionHistoryName,
                activeAppFinder::activeApp, comboCompletingKey);
        RecognizedText text = viewportOrAreaText();
        MatchPattern pattern = matchPattern(currentMode.hintMesh());
        Set<Integer> matchLineIndexes =
                pattern == null ? Set.of() : text.matchLineIndexes(pattern);
        for (List<TextCharacter> line : RecognizedText.lines(
                rangeOtherEnd == null ? text.characters() : rangeCharacters()))
            if (matchLineIndexes.contains(line.getFirst().lineIndex()) == withMatch)
                positionHistory.save(savedPosition(positionHistory,
                        line.getFirst().cell().center(), null, null));
        showSavedPositions(positionHistoryName);
    }

    public void unsaveCurrentPosition(String positionHistoryName, Key comboCompletingKey) {
        positionHistory(positionHistoryName, activeAppFinder::activeApp, comboCompletingKey)
                .unsave(target());
        showSavedPositions(positionHistoryName);
    }

    public void toggleSaveCurrentPosition(String positionHistoryName, Key comboCompletingKey) {
        PositionHistory positionHistory = positionHistory(positionHistoryName,
                activeAppFinder::activeApp, comboCompletingKey);
        Point position = target();
        if (positionHistory.positions().contains(position))
            positionHistory.unsave(position);
        else
            positionHistory.save(targetPosition(positionHistory));
        showSavedPositions(positionHistoryName);
    }

    public void clearPositionHistory(String positionHistoryName, Key comboCompletingKey) {
        positionHistory(positionHistoryName, activeAppFinder::activeApp, comboCompletingKey)
                .clear();
        showSavedPositions(positionHistoryName);
    }

    public void sortPositionsInReadingOrder(String positionHistoryName, Key comboCompletingKey) {
        if (recognizedText.empty()) {
            commandFailed = true;
            return;
        }
        positionHistory(positionHistoryName, activeAppFinder::activeApp, comboCompletingKey)
                .sortInReadingOrder(recognizedText);
    }

    public void cycleHint(boolean forward, int multiplier) {
        List<Rectangle> hintCells = hintMesh == null ? List.of() :
                hintMesh.hints().stream()
                        .filter(HintManager::hasCell)
                        .map(hint -> unzoomedHintCell(hint, currentZoom))
                        .toList();
        Map<Rectangle, Point> hotspotByCell = hotspotByCell(hintCells);
        HintMeshConfiguration hintMeshConfiguration = currentMode.hintMesh();
        CycledCell cycledCell = cycledCell(hintCells, hotspotByCell, target(),
                cycleOffset(forward, multiplier),
                hintMeshConfiguration.type().order() == UiHintOrder.READING,
                hintMeshConfiguration.cycleWrapEnabled());
        if (cycledCell == null) {
            commandFailed = true;
            return;
        }
        cycleWrapped = cycledCell.wrapped();
        moveTargetTo(hotspotByCell.get(cycledCell.cell()));
    }

    public void cyclePattern(String patternName, boolean forward, int multiplier) {
        PatternConfiguration pattern = patternConfigurationByName.get(patternName);
        CycledCell cycledCell = cycledMatchCell(textMatches(pattern), pattern, target(),
                cycleOffset(forward, multiplier));
        cycleWrapped = cycledCell != null && cycledCell.wrapped();
        moveTargetToMatch(patternName, forward, cycledCell == null ? null : cycledCell.cell());
    }

    public void cycleFirstOrLastPattern(String patternName, boolean first, int multiplier) {
        List<TextMatch> matches = textMatches(patternConfigurationByName.get(patternName));
        int index = Math.min(Math.max(1, multiplier), matches.size()) - 1;
        moveTargetToMatch(patternName, first, matches.isEmpty() ? null :
                matches.get(first ? index : matches.size() - 1 - index).matchCells().getFirst());
    }

    private void moveTargetToMatch(String patternName, boolean forward, Rectangle matchCell) {
        if (matchCell == null) {
            commandFailed = true;
            return;
        }
        Point target = target();
        Point matchTarget = matchTarget(matchCell, patternConfigurationByName.get(patternName));
        if (patternName.equals(currentMode.hintMesh().matchPattern()))
            moveMatchCycleStartPoint(target, matchTarget, matchCell, forward);
        moveTargetTo(matchTarget);
    }

    private static int cycleOffset(boolean forward, int multiplier) {
        return (forward ? 1 : -1) * Math.max(1, multiplier);
    }

    /** The match cycle then gives the match of cycledCell, while it matches the text. */
    private void moveMatchCycleStartPoint(Point target, Point hotspot, Rectangle cycledCell,
                                          boolean forward) {
        Follows targetFollows = currentMode.target().follows();
        boolean nextMatch = targetFollows == Follows.NEXT_MATCH;
        if (!nextMatch && targetFollows != Follows.PREVIOUS_MATCH)
            return;
        boolean wrapped = forward && compareInReadingOrder(hotspot, target) < 0;
        matchCycleStartPoint = forward == nextMatch && !wrapped ? target :
                recognizedText.movedCharacterRectangle(cycledCell, nextMatch ? -1 : 1).center();
    }

    private void moveTargetToFollowedMatch(Follows targetFollows) {
        if (targetFollows == Follows.NEXT_MATCH)
            moveTargetToCycledMatch(1);
        else if (targetFollows == Follows.PREVIOUS_MATCH)
            moveTargetToCycledMatch(-1);
    }

    private void moveTargetToCycledMatch(int offset) {
        List<TextMatch> matches = overlayTextMatches();
        int bestScore = matches.stream().mapToInt(TextMatch::score).max().orElse(0);
        CycledCell cycledCell = cycledMatchCell(
                matches.stream().filter(match -> match.score() == bestScore).toList(),
                overlayPattern, matchCycleStartPoint, offset);
        moveTargetTo(cycledCell == null ? matchCycleStartPoint :
                matchTarget(cycledCell.cell(), overlayPattern));
    }

    /** Null when the cycle finds no match. */
    private CycledCell cycledMatchCell(List<TextMatch> matches, PatternConfiguration pattern,
                                       Point point, int offset) {
        if (matches.isEmpty())
            return null;
        List<Rectangle> firstMatchCells =
                matches.stream().map(match -> match.matchCells().getFirst()).toList();
        Map<Rectangle, Point> startByCell = new HashMap<>();
        for (Rectangle firstMatchCell : firstMatchCells)
            startByCell.put(firstMatchCell,
                    new Point(firstMatchCell.x(), firstMatchCell.center().y()));
        Rectangle character = recognizedText.nearestCharacterRectangle(point);
        Point characterStart = new Point(character.x(), character.center().y());
        for (int triedOffset = offset; ; triedOffset += Integer.signum(offset)) {
            CycledCell cycledCell = cycledCell(firstMatchCells, startByCell, characterStart,
                    triedOffset, true, pattern.cycleWrapEnabled());
            if (cycledCell == null || !pattern.cycleMoveRequired() ||
                Math.abs(triedOffset - offset) == firstMatchCells.size() ||
                !recognizedText.nearestCharacterRectangle(
                        matchTarget(cycledCell.cell(), pattern)).equals(character))
                return cycledCell;
        }
    }
    private Map<Rectangle, Point> hotspotByCell(List<Rectangle> cells) {
        Map<Rectangle, Point> savedPositionByHintCell =
                savedPositionByHintCell(savedPositionHistory(currentMode.hintMesh()));
        Set<Screen> screens = screenManager.screens();
        Map<Rectangle, Point> hotspotByCell = new HashMap<>();
        for (Rectangle cell : cells) {
            Point savedPosition = savedPositionByHintCell.get(cell);
            hotspotByCell.put(cell, savedPosition != null ? savedPosition :
                    cellHotspot(cell, cell.center(), screens, currentMode.hintMesh().type()));
        }
        return hotspotByCell;
    }

    private record CycledCell(Rectangle cell, boolean wrapped) {
    }

    /** Null when the cycle has no cell to go to. */
    private CycledCell cycledCell(List<Rectangle> cells, Map<Rectangle, Point> hotspotByCell,
                                  Point point, int offset, boolean readingOrder,
                                  boolean wrapEnabled) {
        if (cells.isEmpty())
            return null;
        int cycledHintIndex = readingOrder ?
                cycledHintIndexInReadingOrder(cells, hotspotByCell, point, offset) :
                cycledHintIndexInRows(cells, hotspotByCell, point, offset);
        boolean wrapped = cycledHintIndex < 0 || cycledHintIndex >= cells.size();
        if (wrapped && !wrapEnabled)
            return null;
        return new CycledCell(cells.get(Math.floorMod(cycledHintIndex, cells.size())), wrapped);
    }

    private int cycledHintIndexInRows(List<Rectangle> cells, Map<Rectangle, Point> hotspotByCell,
                                      Point point, int offset) {
        int pointHintIndex = -1;
        double pointHintDistance = 0;
        for (int hintIndex = 0; hintIndex < cells.size(); hintIndex++) {
            Rectangle cell = cells.get(hintIndex);
            if (point.y() < cell.y() || point.y() >= cell.y() + cell.height())
                continue;
            double distance = Math.abs(cell.nearestPixel(point.x(), point.y()).x() - point.x());
            if (pointHintIndex == -1 || distance < pointHintDistance) {
                pointHintIndex = hintIndex;
                pointHintDistance = distance;
            }
        }
        if (pointHintIndex == -1) {
            int belowHintIndex = cells.size();
            for (int hintIndex = 0; hintIndex < cells.size(); hintIndex++) {
                if (cells.get(hintIndex).y() > point.y()) {
                    belowHintIndex = hintIndex;
                    break;
                }
            }
            return offset > 0 ? belowHintIndex + offset - 1 : belowHintIndex + offset;
        }
        double pointCellHotspotX = hotspotByCell.get(cells.get(pointHintIndex)).x();
        boolean hintAfterPoint = point.x() < pointCellHotspotX;
        boolean hintBeforePoint = point.x() > pointCellHotspotX;
        return offset > 0 ?
                (hintAfterPoint ? pointHintIndex : pointHintIndex + 1) + offset - 1 :
                (hintBeforePoint ? pointHintIndex : pointHintIndex - 1) + offset + 1;
    }

    private int cycledHintIndexInReadingOrder(List<Rectangle> cells,
                                              Map<Rectangle, Point> hotspotByCell,
                                              Point point, int offset) {
        IntFunction<Point> hotspot = hintIndex -> hotspotByCell.get(cells.get(hintIndex));
        int firstHintIndexAfterPoint = RecognizedText.firstIndexFailing(cells.size(),
                hintIndex -> compareInReadingOrder(hotspot.apply(hintIndex), point) <= 0);
        if (offset > 0)
            return firstHintIndexAfterPoint + offset - 1;
        int lastHintIndexBeforePoint = firstHintIndexAfterPoint - 1;
        while (lastHintIndexBeforePoint >= 0 &&
               compareInReadingOrder(hotspot.apply(lastHintIndexBeforePoint), point) == 0)
            lastHintIndexBeforePoint--;
        return lastHintIndexBeforePoint + offset + 1;
    }


    private int compareInReadingOrder(Point point, Point otherPoint) {
        int characterIndex = recognizedText.nearestCharacterIndex(point);
        int otherCharacterIndex = recognizedText.nearestCharacterIndex(otherPoint);
        return characterIndex != otherCharacterIndex ?
                Integer.compare(characterIndex, otherCharacterIndex) :
                Double.compare(point.x(), otherPoint.x());
    }

    public void cyclePosition(String positionHistoryName, Key comboCompletingKey, boolean forward,
                              int multiplier) {
        PositionHistory positionHistory = positionHistory(positionHistoryName,
                activeAppFinder::activeApp, comboCompletingKey);
        moveTargetToCycledPosition(positionHistory, positionHistory.cycle(
                cycleOffset(forward, multiplier), targetPosition(positionHistory)));
    }

    public void cycleFirstOrLastPosition(String positionHistoryName, Key comboCompletingKey,
                                         boolean first, int multiplier) {
        PositionHistory positionHistory = positionHistory(positionHistoryName,
                activeAppFinder::activeApp, comboCompletingKey);
        moveTargetToCycledPosition(positionHistory,
                positionHistory.cycleFirstOrLast(first, multiplier));
    }

    private void moveTargetToCycledPosition(PositionHistory positionHistory,
                                            SavedPosition savedPosition) {
        cycleWrapped = positionHistory.lastCycleWrapped();
        if (savedPosition == null)
            commandFailed = true;
        else if (savedPosition.textFollowState() == null ||
                 !readsText(currentMode.hintMesh())) {
            moveTargetTo(savedPosition.point());
            moveRangeOtherEndToSavedRange(savedPosition);
        }
        else
            moveTargetToLastCycledPosition(positionHistory, target(), Double.MAX_VALUE);
    }

    private void moveRangeOtherEndToSavedRange(SavedPosition savedPosition) {
        Offset offset = savedPosition.rangeOtherEndOffset();
        if (offset == null || rangeOtherEnd == null)
            return;
        Point target = target();
        rangeOtherEnd = new Point(target.x() + offset.x(), target.y() + offset.y());
        rangeKeptLines = List.of();
    }

    /**
     * Moves the target to the last cycled position. If the position is out of the viewport, scrolls
     * toward it: the scan after the scroll runs this method again. If the scroll did not bring the
     * position nearer to the viewport, the cycle fails. For example, the position was on line 400,
     * and the page now ends at line 200: without this check, it would scroll forever.
     */
    private void moveTargetToLastCycledPosition(PositionHistory positionHistory, Point from,
                                                double distanceBeforeScroll) {
        SavedPosition savedPosition = positionHistory.lastCycledPosition();
        TextFollowState textFollowState = savedPosition.textFollowState();
        Point point = savedPosition.point();
        boolean positionKnown = textFollowState.lastFollowedText() == recognizedText;
        Rectangle viewport =
                positionKnown || windowUnchangedSinceScroll() ? textFollowState.viewport() : null;
        // The position can be in another panel than the target.
        Rectangle area = viewport == null ? uiElementQueryArea : viewport;
        // A position known to be out of the viewport is not on the screen, even if its lines are:
        // these are a copy of them.
        if (!positionKnown || viewport == null || viewport.contains(point.x(), point.y())) {
            point = savedPosition.pointIn(recognizedText, area);
            if (point != null && viewport == null)
                positionHistory.moveLastCycledPosition(recognizedText, point);
            else if (point != null)
                // The other positions of the viewport are as many pixels off as this one was.
                moveSavedPositions(textFollowState.lastFollowedText(), new Offset(
                        (int) Math.round(point.x() - savedPosition.point().x()),
                        (int) Math.round(point.y() - savedPosition.point().y())), viewport);
        }
        // Null when the lines of the position are not on the screen.
        double distanceAfterScroll = point == null ? Double.MAX_VALUE :
                Math.abs(point.x() - area.center().x()) +
                Math.abs(point.y() - area.center().y());
        if (point != null && area.contains(point.x(), point.y())) {
            moveTargetTo(point);
            moveRangeOtherEndToSavedRange(savedPosition);
        }
        else if (viewport == null || distanceAfterScroll >= distanceBeforeScroll) {
            moveTargetTo(from);
            commandFailed = true;
        }
        else {
            scrollTo(point, viewport);
            pendingPositionCycle =
                    new PendingPositionCycle(positionHistory, from, distanceAfterScroll);
        }
    }

    private void scrollTo(Point point, Rectangle viewport) {
        // The wheel scrolls what is under the target.
        if (!viewport.contains(target().x(), target().y()))
            moveTargetTo(viewport.center());
        boolean horizontal = point.y() >= viewport.y() &&
                             point.y() < viewport.y() + viewport.height();
        double pixelCount = horizontal ? point.x() - viewport.center().x() :
                point.y() - viewport.center().y();
        // A longer scroll leaves no text of the scan before, and the range loses its text.
        double maxPixelCount = rangeOtherEnd == null ? Double.MAX_VALUE :
                maxRangeScrollViewportPercent *
                (horizontal ? viewport.width() : viewport.height());
        wheelBy(horizontal, pixelCount > 0, Math.min(Math.abs(pixelCount), maxPixelCount),
                NotchRounding.NEAREST);
        wheelNudge.setTargetFollows(Follows.NONE);
    }

    private void runPendingPositionCycle() {
        if (wheelNudge != null || pendingUiHintQuery != null || pendingPositionCycle == null)
            return;
        PendingPositionCycle pending = pendingPositionCycle;
        pendingPositionCycle = null;
        moveTargetToLastCycledPosition(pending.positionHistory(), pending.from(),
                pending.distanceBeforeScroll());
    }

    /**
     * After a scan, moves each saved position as far as its text moved. If the scan is one after a
     * scroll of a wheel nudge, nudgeOffset is how far the text moved, null if the scan could not
     * tell: the positions then move as far as the nudge asked for.
     */
    private void moveSavedPositionsWithText(RecognizedText previousText, boolean nudgeScan,
                                            Offset nudgeOffset, boolean scannedAfterWheel) {
        Set<RecognizedText> lastFollowedTexts = positionHistoryByKey.values().stream()
                .flatMap(positionHistory -> positionHistory.lastFollowedTexts().stream())
                .collect(Collectors.toSet());
        if (lastFollowedTexts.isEmpty())
            return;
        Offset previousTextOffset = nudgeOffset;
        if (!nudgeScan)
            previousTextOffset = previousText.areaOffsetIn(recognizedText, viewportOrArea(),
                    scannedAfterWheel ? null : new Offset(0, 0));
        else if (nudgeOffset == null)
            previousTextOffset = wheelNudge.expectedTextOffset();
        // Without an offset, the scan shows another text, as another tab: the positions stay.
        if (previousTextOffset != null && lastFollowedTexts.contains(previousText) &&
            previousText != recognizedText && !viewportOrAreaText().empty()) {
            RecognizedText text = viewportOrAreaText();
            for (PositionHistory positionHistory : positionHistoryByKey.values())
                positionHistory.moveWithoutNearbyText(previousText, recognizedText, text,
                        savedPositionNearbyLineCount);
            if (!nudgeScan && !scannedAfterWheel) {
                Map<TextCharacter, TextCharacter> newCharacterByCharacter =
                        previousText.newCharacterByCharacter(recognizedText);
                for (PositionHistory positionHistory : positionHistoryByKey.values())
                    positionHistory.moveWithEdit(previousText, recognizedText, text,
                            newCharacterByCharacter, savedPositionNearbyLineCount);
            }
        }
        for (RecognizedText lastFollowedText : lastFollowedTexts) {
            boolean previousTextFollowed = lastFollowedText == previousText;
            // An older text is tried only when this scan shows another text than the previous scan:
            // it can be a tab that shows again.
            if (!previousTextFollowed && previousTextOffset != null)
                continue;
            Offset textOffset = previousTextFollowed ? previousTextOffset :
                    lastFollowedText.areaOffsetIn(recognizedText, uiElementQueryArea,
                            new Offset(0, 0));
            if (textOffset == null)
                continue;
            Rectangle movedTextRectangle =
                    previousTextFollowed && scannedAfterWheel && windowUnchangedSinceScroll() ?
                            lastScrolledViewport :
                            lastFollowedText.movedTextRectangle(recognizedText, textOffset);
            if (movedTextRectangle != null || textOffset.equals(new Offset(0, 0)))
                moveSavedPositions(lastFollowedText, textOffset, movedTextRectangle);
        }
    }

    private void moveSavedPositions(RecognizedText lastFollowedText, Offset textOffset,
                                    Rectangle movedTextRectangle) {
        for (PositionHistory positionHistory : positionHistoryByKey.values())
            positionHistory.moveWithText(lastFollowedText, recognizedText, textOffset,
                    movedTextRectangle);
    }

}
