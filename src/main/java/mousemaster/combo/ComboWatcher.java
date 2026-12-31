package mousemaster.combo;

import mousemaster.animation.AnimationPlayer;
import mousemaster.animation.Timeline;
import mousemaster.combo.ComboMove.WaitComboMove;
import mousemaster.combo.ComboPrecondition.PressedKeyGroup;
import mousemaster.combo.ComboPrecondition.PressedKeyPrecondition;
import mousemaster.combo.MoveSet.KeyMoveSet;
import mousemaster.combo.MoveSet.WaitMoveSet;
import mousemaster.combo.ResolvedKeyComboMove.ResolvedPressComboMove;
import mousemaster.command.Command;
import mousemaster.command.CommandRunner;
import mousemaster.hint.HintManager;
import mousemaster.indicator.IndicatorConfiguration;
import mousemaster.indicator.IndicatorLayerConfiguration;
import mousemaster.keyboard.AliasResolution;
import mousemaster.keyboard.BuiltInVirtualKey;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyAlias;
import mousemaster.keyboard.KeyEvent;
import mousemaster.keyboard.KeyEventClock;
import mousemaster.keyboard.KeyRedactor;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.keyboard.KeyboardState;
import mousemaster.keyboard.ModifiedKeyPress;
import mousemaster.macro.CommandMacroMove;
import mousemaster.macro.Macro;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeListener;
import mousemaster.mode.ModeMap;
import mousemaster.mode.ModePropertyMutator;
import mousemaster.mode.ModePropertyPath;
import mousemaster.mouse.MouseState;
import mousemaster.platform.ActiveAppFinder;
import mousemaster.platform.App;
import mousemaster.platform.KeyboardController;
import mousemaster.platform.MouseController;
import mousemaster.screen.Screen;
import mousemaster.screen.ScreenFilter;
import mousemaster.screen.ScreenManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;

public class ComboWatcher {

    private static final Logger logger = LoggerFactory.getLogger(ComboWatcher.class);

    private static final long SLOW_KEY_EVENT_MS = 5;
    private static final long SLOW_COMMANDS_MS = 25;

    private final CommandRunner commandRunner;
    private final HintManager hintManager;
    private final ActiveAppFinder activeAppFinder;
    private final KeyboardController keyboard;
    private final MouseController mouse;
    private final ScreenManager screenManager;
    private final KeyEventClock clock;
    /**
     * Includes the modifier keys of the typed keys, so that currentlyPressedComboKeys holds them
     * when the modified key is pressed.
     */
    private final Set<Key> pressedComboPreconditionKeys;
    private final KeyRedactor keyRedactor;
    private final Set<Key> unpressedComboPreconditionKeys;
    /**
     * Includes the modifier keys of the mode's typed keys, so that holding one is not an
     * unhandled key press.
     */
    private final Map<String, Set<Key>> pressedPreconditionKeysByModeName;
    private final Map<String, Set<Key>> sequenceKeysByModeName;
    private final KeyboardLayout activeKeyboardLayout;
    private final Set<Key> sequenceModifierKeys;
    private final Map<Key, Key> modifiedTypedKeyByModifiedKey = new HashMap<>();
    private final Map<Key, String> typedTextByKey = new HashMap<>();
    private boolean capslockOn;
    private Map<String, String> waitingDeadKeyTable;
    private String waitingDeadKeyAccent;
    private String textAfterWaitingDeadKey;
    private boolean lastPressFollowedDeadKey;
    private Set<Key> currentModePressedPreconditionKeys;
    private Set<Key> currentModeSequenceKeys = Set.of();
    private final Map<String, Set<Key>> comboKeysByModeName;
    private Set<Key> currentModeComboKeys = Set.of();
    private final Map<String, ComboMap> unhandledKeyComboMapByModeName;
    private ComboMap currentModeUnhandledKeyComboMap = new ComboMap(Map.of());
    private List<ModeListener> modeListeners;
    private List<ComboListener> comboListeners = List.of();
    private Mode baseMode;
    private Mode leavingMode;
    private Mode mutatedMode;
    private Mode notifiedMutatedMode;
    private record ActiveModeMutation(Object newPropertyValue, Combo combo) {}
    private final Map<ModePropertyPath, ActiveModeMutation> activeMutations = new LinkedHashMap<>();
    private final Set<String> activeVariables;
    private final Set<String> initiallySetVariables;
    private final List<Integer> multiplierNumbers = new ArrayList<>();
    private boolean multiplierNumberEnded;
    private Instant endedWaitBeginTime;
    private boolean currentModeUsesARunningAnimation;
    private Set<String> registerNamesWithRecordingKeyPressed = Set.of();
    private String registerNameWithPlayingKeyPressed;
    private final Set<Key> virtualKeys;
    private final Map<Key, ScreenFilter> screenFilterByKey = new HashMap<>();
    private final Set<Key> builtInVirtualKeys;
    private Screen activeScreen;
    /**
     * Computed once on mode change: true if ALL MutateMode combos for this
     * field path are precondition-only (no sequence moves).
     */
    private final Map<ModePropertyPath, Boolean> preconditionOnlyByPropertyPath = new HashMap<>();
    private final Map<ModePropertyPath, Command.MutateMode> satisfiedMutateModeByPropertyPath =
            new LinkedHashMap<>();
    /**
     * Computed once on mode change: the virtual keys referenced by some
     * precondition-only mutation of the current mode. When a virtual key
     * changes but is not in here, no mutation can depend on it, so the
     * (relatively costly) mutation refresh is skipped.
     */
    private final Set<Key> virtualKeysReferencedByPreconditionOnlyMutations =
            new HashSet<>();
    private final Set<Key> virtualKeysReferencedByPreconditionOnlyNonMutationCombos =
            new HashSet<>();
    private boolean preconditionOnlyMutationRefreshPending;
    private boolean preconditionOnlyNonMutationComboRefreshPending;
    private int mutatedModeNotificationSuspensionCount;
    private boolean mutatedModeNotificationPending;
    private boolean modeJustTimedOut;
    private boolean entryCombosPending;
    private Instant modeSwitchTime;
    private Instant lastUpdateTime = Instant.MIN;
    private boolean lastPassSwitchedMode;
    private ComboPreparation comboPreparation;
    private PressKeyEventProcessingSet lastProcessingSet;
    private ComboMoveDuration previousComboMoveDuration;
    /**
     * Union of ignored wait moves across all partially-matching combos (they do not reset the preparation).
     * An event is ignored if it is matched by the wait in any matching combo.
     */
    private List<WaitComboMove> ignoredWaitMoves;
    private List<ComboWaitingForLastMoveToComplete> combosWaitingForLastMoveToComplete = new ArrayList<>();
    /**
     * Combos that have run their command for the preparation. Those ending with a wait stay
     * blocked until a key event it does not absorb, the others only for the evaluations that
     * re-read the preparation without a key event.
     */
    private Set<Combo> combosBlockedFromRerunningCommand = new HashSet<>();
    private List<Command> deferredCommands = new ArrayList<>();

    private Set<Key> currentlyPressedCompletedComboKeys = new HashSet<>();
    private Set<Key> currentlyPressedComboKeys = new HashSet<>();
    private Set<Key> currentlyPressedUnhandledKeys = new HashSet<>();
    private KeyEvent lastKeyEvent;
    /**
     * Last event time per key, used to find the last non-ignored event time
     * when initializing a wait's begin time.
     */
    private final Map<Key, Instant> lastEventTimeByKey = new HashMap<>();
    private Instant lastPressEventTime;
    private Instant lastReleaseEventTime;
    /**
     * Per combo with a leading wait, the time the wait began. Reset when a non-ignored key event occurs.
     */
    private Map<Combo, Instant> leadingWaitBeginTimeByCombo = new HashMap<>();
    private App lastActiveApp;

    private final Map<String, Duration> comboPreparationRetainDurationByModeName;
    private final Map<String, Integer> comboPreparationMinRetainEventCountByModeName;

    static Map<String, Duration> comboPreparationRetainDurationByModeName(ModeMap modeMap) {
        Map<String, Duration> result = new HashMap<>();
        for (Mode mode : modeMap.modes()) {
            Duration max = Duration.ZERO;
            boolean unbounded = false;
            for (Combo combo : mode.comboMap().commandsByCombo().keySet()) {
                List<MoveSet> moveSets = combo.sequence().moveSets();
                if (ComboSequence.allWaitMoveSets(moveSets))
                    continue;
                Duration waitDurationSum = Duration.ZERO;
                for (int i = 0; i < moveSets.size(); i++) {
                    MoveSet moveSet = moveSets.get(i);
                    WaitComboMove waitComboMove;
                    if (moveSet instanceof WaitMoveSet(WaitComboMove wm)) {
                        waitComboMove = wm;
                    }
                    else if (moveSet instanceof KeyMoveSet kms
                             && kms.canAbsorbEvents()) {
                        waitComboMove = kms.waitMove();
                    }
                    else {
                        continue;
                    }
                    ComboMoveDuration duration = waitComboMove.duration();
                    if (duration.max() != null) {
                        waitDurationSum = waitDurationSum.plus(duration.max());
                    }
                    else if (i == moveSets.size() - 1
                             && moveSet instanceof WaitMoveSet) {
                        // Trailing unbounded WaitMoveSet: combo fires at min
                        // via combosWaitingForLastMoveToComplete.
                        // KeyMoveSets don't fire at min — they match by suffix,
                        // so an unbounded absorbing wait means unbounded time span.
                        waitDurationSum = waitDurationSum.plus(duration.min());
                    }
                    else {
                        // Non-trailing unbounded wait: time span is unbounded,
                        // so time-based trimming cannot be used.
                        logger.warn("Combo " + combo + " has unbounded wait");
                        unbounded = true;
                        break;
                    }
                }
                if (unbounded)
                    break;
                if (waitDurationSum.compareTo(max) > 0)
                    max = waitDurationSum;
            }
            result.put(mode.name(), unbounded ? null : max);
        }
        return result;
    }

    static Map<String, Integer> comboPreparationMinRetainEventCountByModeName(ModeMap modeMap) {
        Map<String, Integer> result = new HashMap<>();
        for (Mode mode : modeMap.modes()) {
            int max = 0;
            for (Combo combo : mode.comboMap().commandsByCombo().keySet()) {
                int comboEventCount = 0;
                for (MoveSet moveSet : combo.sequence().moveSets())
                    comboEventCount += moveSet.maxMoveCount();
                if (comboEventCount > max)
                    max = comboEventCount;
            }
            result.put(mode.name(), max);
        }
        return result;
    }

    public ComboWatcher(CommandRunner commandRunner, HintManager hintManager,
                        ActiveAppFinder activeAppFinder,
                        KeyboardController keyboard,
                        MouseController mouse,
                        ScreenManager screenManager,
                        KeyEventClock clock,
                        Set<Key> unpressedComboPreconditionKeys,
                        Set<Key> pressedComboPreconditionKeys, KeyRedactor keyRedactor,
                        ModeMap modeMap, Set<String> initiallySetVariables,
                        Set<Key> virtualKeys, Set<Key> initiallyPressedVirtualKeys,
                        KeyboardLayout activeKeyboardLayout) {
        this.currentlyPressedComboKeys.addAll(initiallyPressedVirtualKeys);
        this.currentlyPressedComboKeys.add(BuiltInVirtualKey.CURRENT_OS_KEY);
        this.activeVariables = new HashSet<>(initiallySetVariables);
        this.initiallySetVariables = initiallySetVariables;
        this.virtualKeys = virtualKeys;
        Set<Key> builtInVirtualKeys = new HashSet<>(BuiltInVirtualKey.STATIC_KEYS);
        for (Key virtualKey : virtualKeys) {
            ScreenFilter screenFilter = BuiltInVirtualKey.screenFilter(virtualKey);
            if (screenFilter == null)
                continue;
            screenFilterByKey.put(virtualKey, screenFilter);
            builtInVirtualKeys.add(virtualKey);
        }
        this.builtInVirtualKeys = builtInVirtualKeys;
        this.commandRunner = commandRunner;
        this.hintManager = hintManager;
        this.activeAppFinder = activeAppFinder;
        this.keyboard = keyboard;
        this.mouse = mouse;
        this.screenManager = screenManager;
        this.clock = clock;
        this.unpressedComboPreconditionKeys =
                unpressedComboPreconditionKeys;
        this.keyRedactor = keyRedactor;
        this.activeKeyboardLayout = activeKeyboardLayout;
        this.comboPreparationRetainDurationByModeName = comboPreparationRetainDurationByModeName(modeMap);
        this.comboPreparationMinRetainEventCountByModeName = comboPreparationMinRetainEventCountByModeName(modeMap);
        for (Mode mode : modeMap.modes()) {
            Duration retainDuration = comboPreparationRetainDurationByModeName.get(mode.name());
            int minRetainEventCount = comboPreparationMinRetainEventCountByModeName.get(mode.name());
            logger.trace("Combo preparation for " + mode.name() +
                         " will retain events from the last " +
                         (retainDuration != null
                                 ? retainDuration.toMillis() + "ms"
                                 : "unlimited") +
                         ", min " + minRetainEventCount + " events");
        }
        this.comboPreparation = ComboPreparation.empty();
        Map<String, Set<Key>> preconditionKeysByModeName = new HashMap<>();
        Map<String, Set<Key>> sequenceKeysByModeName = new HashMap<>();
        Map<String, Set<Key>> comboKeysByModeName = new HashMap<>();
        Map<String, ComboMap> unhandledKeyComboMapByModeName = new HashMap<>();
        Set<Key> sequenceModifierKeys = new HashSet<>();
        for (Mode mode : modeMap.modes()) {
            Set<Key> keys = new HashSet<>();
            Set<Key> sequenceKeys = new HashSet<>();
            Set<Key> comboKeys = new HashSet<>();
            Map<Combo, List<Command>> unhandledKeyCommandsByCombo = new HashMap<>();
            for (Combo combo : mode.comboMap().commandsByCombo().keySet()) {
                keys.addAll(combo.precondition()
                                 .keyPrecondition()
                                 .pressedKeyPrecondition()
                                 .allKeys());
                keys.addAll(combo.sequence().modifierKeys());
                keys.addAll(preconditionModifierKeys(combo));
                sequenceKeys.addAll(combo.sequence().allKeys());
                sequenceModifierKeys.addAll(combo.sequence().modifierKeys());
                comboKeys.addAll(combo.precondition().keyPrecondition().unpressedKeySet());
                if (combo.sequence().aliasNames().contains(KeyAlias.UNHANDLED_KEY))
                    unhandledKeyCommandsByCombo.put(combo,
                            mode.comboMap().commandsByCombo().get(combo));
            }
            preconditionKeysByModeName.put(mode.name(), keys);
            sequenceKeysByModeName.put(mode.name(), sequenceKeys);
            comboKeys.addAll(keys);
            comboKeys.addAll(sequenceKeys);
            comboKeysByModeName.put(mode.name(), comboKeys);
            unhandledKeyComboMapByModeName.put(mode.name(),
                    new ComboMap(unhandledKeyCommandsByCombo));
        }
        this.pressedPreconditionKeysByModeName = preconditionKeysByModeName;
        this.sequenceKeysByModeName = sequenceKeysByModeName;
        this.comboKeysByModeName = comboKeysByModeName;
        this.unhandledKeyComboMapByModeName = unhandledKeyComboMapByModeName;
        this.sequenceModifierKeys = sequenceModifierKeys;
        Set<Key> allPressedComboPreconditionKeys = new HashSet<>(pressedComboPreconditionKeys);
        preconditionKeysByModeName.values().forEach(allPressedComboPreconditionKeys::addAll);
        this.pressedComboPreconditionKeys = allPressedComboPreconditionKeys;
        // Pressed before the first mode change, which applies the mutations that read them.
        updateScreenFilterKeys();
    }

    public void setModeListeners(List<ModeListener> modeListeners) {
        this.modeListeners = modeListeners;
    }

    public void setComboListeners(List<ComboListener> comboListeners) {
        this.comboListeners = comboListeners;
    }

    public Mode getMutatedMode() {
        return mutatedMode;
    }

    public boolean entryCombosPending() {
        return entryCombosPending;
    }

    public App lastActiveApp() {
        return lastActiveApp;
    }

    /** 0 when no number was written. */
    public int multiplier() {
        return multiplierNumbers.isEmpty() ? 0 : (int) product(multiplierNumbers);
    }

    private static long product(List<Integer> numbers) {
        return numbers.stream().mapToLong(Integer::longValue).reduce(1, (a, b) -> a * b);
    }

    /** Presses the built-in keys that follow the mouse, keyboard and hint state. The listeners
     *  are notified once all of them are set, so a click that grows the indicator and colors it
     *  through two different keys is not rendered half applied. */
    public void updateBuiltInVirtualKeys(MouseState mouseState,
                                         KeyboardState keyboardState,
                                         AnimationPlayer animationPlayer) {
        // The keys read the hint manager, which must have the mode first.
        notifyPendingMutatedMode();
        suspendMutatedModeNotification();
        setVirtualKeyPressed(BuiltInVirtualKey.IS_IDLING, mouseState.idling());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_MOVING, mouseState.moving());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_TARGET_MOVING, hintManager.targetMoving());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_WHEELING, mouseState.wheeling());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_MOUSE_PRESSED, mouseState.pressing());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_LEFT_MOUSE_PRESSED,
                mouseState.leftPressing());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_MIDDLE_MOUSE_PRESSED,
                mouseState.middlePressing());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_RIGHT_MOUSE_PRESSED,
                mouseState.rightPressing());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_UNHANDLED_KEY_PRESSED,
                keyboardState.pressingUnhandledKeyInCurrentMode());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_OVERLAY_EMPTY,
                hintManager.hintMeshEmpty());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_SCANNING,
                hintManager.waitingForUiElements());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_OVERLAY_STALE, hintManager.overlayStale());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_SCAN_FAILED,
                hintManager.scanFailed());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_SCREEN_SETTLED, hintManager.screenSettled());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_COMMAND_FAILED, hintManager.commandFailed());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_CYCLE_WRAPPED, hintManager.cycleWrapped());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_RANGE_LOST, hintManager.rangeLost());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_TARGET_AT_LINE_START,
                hintManager.targetAtLineStart());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_TARGET_ON_EMPTY_LINE,
                hintManager.targetOnEmptyLine());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_OVERLAY_AREA_MOVING,
                hintManager.overlayAreaMoving());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_HOTSPOTS_CENTERED,
                hintManager.hotspotsCentered());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_HOTSPOTS_MOVING,
                hintManager.hotspotsMoving());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_MULTIPLYING, !multiplierNumbers.isEmpty());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_COMMAND_RUNNING,
                commandRunner.commandRunning());
        // Before ismacrorunning: a combo that waits for the end of the macros of a play sees that
        // the play ended, or that a key stopped it.
        setVirtualKeyPressed(BuiltInVirtualKey.IS_PLAY_STOPPED,
                keyboardState.registerPlayStopped());
        String playingRegisterName = keyboardState.playingRegisterName();
        if (registerNameWithPlayingKeyPressed != null &&
            !registerNameWithPlayingKeyPressed.equals(playingRegisterName))
            setVirtualKeyPressed(
                    BuiltInVirtualKey.registerIsPlayingKey(registerNameWithPlayingKeyPressed),
                    false);
        if (playingRegisterName != null)
            setVirtualKeyPressed(BuiltInVirtualKey.registerIsPlayingKey(playingRegisterName),
                    true);
        registerNameWithPlayingKeyPressed = playingRegisterName;
        setVirtualKeyPressed(BuiltInVirtualKey.IS_PLAYING, playingRegisterName != null);
        setVirtualKeyPressed(BuiltInVirtualKey.IS_MACRO_RUNNING, commandRunner.macroRunning());
        Set<String> recordingRegisterNames = Set.copyOf(keyboardState.recordingRegisterNames());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_RECORDING, !recordingRegisterNames.isEmpty());
        for (String registerName : registerNamesWithRecordingKeyPressed)
            if (!recordingRegisterNames.contains(registerName))
                setVirtualKeyPressed(BuiltInVirtualKey.registerIsRecordingKey(registerName),
                        false);
        for (String registerName : recordingRegisterNames)
            setVirtualKeyPressed(BuiltInVirtualKey.registerIsRecordingKey(registerName), true);
        registerNamesWithRecordingKeyPressed = recordingRegisterNames;
        setVirtualKeyPressed(BuiltInVirtualKey.IS_OS_THEME_DARK, hintManager.osThemeDark());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_FIELD_EMPTY, hintManager.fieldEmpty());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_FIELD_INVALID, hintManager.fieldError() != null);
        setVirtualKeyPressed(BuiltInVirtualKey.IS_MATCH_PATTERN_EMPTY,
                hintManager.matchPatternEmpty());
        setVirtualKeyPressed(BuiltInVirtualKey.IS_NO_MATCH, hintManager.noMatch());
        for (String positionHistoryName : hintManager.positionHistoryNamesWithIsEmptyKey())
            setVirtualKeyPressed(BuiltInVirtualKey.historyIsEmptyKey(positionHistoryName),
                    hintManager.positionHistory(positionHistoryName, () -> lastActiveApp, null)
                                .positions().isEmpty());
        for (String fieldHistoryName : hintManager.fieldHistoryNames())
            setVirtualKeyPressed(BuiltInVirtualKey.historyIsEmptyKey(fieldHistoryName),
                    hintManager.fieldHistory(fieldHistoryName, () -> lastActiveApp)
                                .texts().isEmpty());
        currentModeUsesARunningAnimation = false;
        for (String animationName : animationPlayer.animationNames()) {
            Key animationKey = new Key(animationName, null, null);
            boolean running = animationPlayer.running(animationName);
            setVirtualKeyPressed(animationKey, running);
            currentModeUsesARunningAnimation |= running && currentModeUses(animationKey);
        }
        // Refreshed once all the keys are set, and before the tick moves the mouse, which
        // reads properties these keys can mutate.
        refreshPendingPreconditionOnlyMutations();
        resumeMutatedModeNotification();
    }

    public void refreshPendingPreconditionOnlyMutations() {
        if (preconditionOnlyMutationRefreshPending) {
            preconditionOnlyMutationRefreshPending = false;
            refreshPreconditionOnlyMutations();
        }
    }

    public void suspendMutatedModeNotification() {
        mutatedModeNotificationSuspensionCount++;
    }

    public void resumeMutatedModeNotification() {
        mutatedModeNotificationSuspensionCount--;
        if (mutatedModeNotificationSuspensionCount > 0)
            return;
        notifyPendingMutatedMode();
        notifyCombosRan();
    }

    private void notifyPendingMutatedMode() {
        if (!mutatedModeNotificationPending)
            return;
        mutatedModeNotificationPending = false;
        notifyModeListeners(mutatedMode);
    }

    /** Presses the screen filter keys the active screen matches and releases the others. */
    private void updateScreenFilterKeys() {
        if (screenFilterByKey.isEmpty())
            return;
        Screen newActiveScreen = screenManager.activeScreen();
        if (newActiveScreen.equals(activeScreen))
            return;
        activeScreen = newActiveScreen;
        for (Map.Entry<Key, ScreenFilter> entry : screenFilterByKey.entrySet())
            setVirtualKeyPressed(entry.getKey(), entry.getValue().matches(newActiveScreen));
    }

    /** A combo of the current mode has the key in its precondition or in its sequence. */
    public boolean currentModeUses(Key key) {
        return currentModeComboKeys.contains(key);
    }

    private void addEndedWait(Instant waitBeginTime) {
        if (endedWaitBeginTime == null || waitBeginTime.isBefore(endedWaitBeginTime))
            endedWaitBeginTime = waitBeginTime;
    }

    /** Null when no wait ended. */
    public Instant pollEndedWaitBeginTime() {
        Instant waitBeginTime = endedWaitBeginTime;
        endedWaitBeginTime = null;
        return waitBeginTime;
    }

    public boolean currentModeUsesARunningAnimation() {
        return currentModeUsesARunningAnimation;
    }

    public boolean waitingForAComboDuration(Instant now) {
        for (Combo combo : baseMode.comboMap().commandsByCombo().keySet()) {
            if (combo.sequence().allWaitMoveSets() ||
                !(combo.sequence().moveSets().getFirst() instanceof WaitMoveSet leadingWait))
                continue;
            WaitComboMove waitMove = leadingWait.waitMove();
            Instant waitBeginTime = leadingWaitBeginTimeByCombo.get(combo);
            if (waitBeginTime == null)
                waitBeginTime = lastNonIgnoredEventTime(waitMove, null);
            if (waitBeginTime != null && !waitMove.duration().passed(waitBeginTime, now))
                return true;
        }
        if (lastProcessingSet == null)
            return false;
        Set<Key> virtualKeysInPreparation = virtualKeysInPreparation();
        for (var entry : lastProcessingSet.processingByCombo().entrySet()) {
            if (!entry.getValue().isPartOfComboSequence())
                continue;
            Combo combo = entry.getKey();
            ComboPreparation visiblePreparation =
                    preparationVisibleTo(combo.sequence(), virtualKeysInPreparation);
            ComboSequenceMatch match = visiblePreparation.match(combo.sequence());
            if (match.hasMatch() && !durationAfterLastMatch(combo, match).passed(
                    visiblePreparation.events().get(match.lastMatchedKeyMoveEventIndex()).time(),
                    now))
                return true;
        }
        return false;
    }

    private static ComboMoveDuration durationAfterLastMatch(Combo combo,
                                                            ComboSequenceMatch match) {
        // If the last matched MoveSet is an absorbing wait, use the wait's max duration instead
        // of the move's.
        ComboMoveDuration duration = match.lastMatchedKeyMove().duration();
        if (match.matchedMoveSetCount() == 0)
            return duration;
        MoveSet lastMatchedMoveSet =
                combo.sequence().moveSets().get(match.matchedMoveSetCount() - 1);
        if (lastMatchedMoveSet instanceof WaitMoveSet waitMoveSet)
            return new ComboMoveDuration(duration.min(), waitMoveSet.waitMove().duration().max());
        if (lastMatchedMoveSet instanceof KeyMoveSet keyMoveSet && keyMoveSet.canAbsorbEvents())
            return new ComboMoveDuration(duration.min(), keyMoveSet.waitMove().duration().max());
        return duration;
    }

    public void setClipboardLinesVirtualKeyPressed(boolean pressed) {
        setVirtualKeyPressed(BuiltInVirtualKey.IS_CLIPBOARD_LINES, pressed);
    }

    public void setCapslockOn(boolean capslockOn) {
        this.capslockOn = capslockOn;
        setVirtualKeyPressed(BuiltInVirtualKey.IS_CAPSLOCK_ON, capslockOn);
    }

    /** Precondition-only combos are refreshed only when the key actually changes. */
    public void setVirtualKeyPressed(Key key, boolean pressed) {
        boolean changed = pressed ? currentlyPressedComboKeys.add(key) :
                currentlyPressedComboKeys.remove(key);
        if (!changed)
            return;
        if (virtualKeysReferencedByPreconditionOnlyMutations.contains(key))
            preconditionOnlyMutationRefreshPending = true;
        if (virtualKeysReferencedByPreconditionOnlyNonMutationCombos.contains(key))
            preconditionOnlyNonMutationComboRefreshPending = true;
        if (currentModeSequenceKeys.contains(key))
            keyEvent(pressed ? new KeyEvent.PressKeyEvent(clock.now(), key) :
                    new KeyEvent.ReleaseKeyEvent(clock.now(), key));
    }

    /**
     * The +isleavingmode combos of the mode left run first, then the +isenteringmode combos
     * of the mode entered. No key event reaches the combos: the other keys match as before.
     */
    private void runModeSwitchCombos() {
        runLeavingModeCombos();
        runModeSwitchCombos(baseMode, BuiltInVirtualKey.IS_ENTERING_MODE,
                activeAppFinder.activeApp());
    }

    /** The +isleavingmode combos of a switch that no combo made, such as a timeout or an
     *  unhandled key: before the built-in keys of the mode entered are set. */
    public void runLeavingModeCombos() {
        if (runLeavingModeCombos(activeAppFinder.activeApp()))
            stopCombos();
    }

    /**
     * The +isleavingmode combos of the mode left, if they have not run yet: a switch that a
     * combo makes runs them at once, before the mode entered sees the key event of the switch.
     * Returns whether one of them breaks the combo preparation.
     */
    private boolean runLeavingModeCombos(App activeApp) {
        if (leavingMode == null)
            return false;
        Mode mode = leavingMode;
        leavingMode = null;
        return runModeSwitchCombos(mode, BuiltInVirtualKey.IS_LEAVING_MODE, activeApp);
    }

    private boolean runModeSwitchCombos(Mode mode, Key key, App activeApp) {
        List<Command> commands = new ArrayList<>();
        for (Map.Entry<Combo, List<Command>> entry : mode.comboMap().commandsByCombo().entrySet()) {
            Combo combo = entry.getKey();
            if (combo.sequence().isPressOf(key) &&
                combo.precondition().appPrecondition().satisfied(activeApp) &&
                comboPreconditionSatisfied(combo, currentlyPressedComboKeys,
                        ComboSequenceMatch.noMatch()))
                commands.addAll(entry.getValue());
        }
        if (!commands.isEmpty())
            runCommands(commands.stream()
                                .distinct()
                                .sorted(Comparator.comparing(ComboWatcher::commandOrder))
                                .toList(), false, lastKeyEvent);
        return commands.stream().anyMatch(Command.StopCombos.class::isInstance);
    }

    public record ComboWatcherUpdateResult(List<ComboAndMatch> completedCombos,
                                           boolean hasComboPreparationBreaker,
                                           boolean comboPreparationAlreadyBroken,
                                           Key comboPreparationBreakerKey) {

    }

    public record ExpiredCombos(Set<Combo> combos, boolean preparationIsNotPrefixAnymore) {

    }

    /** The combos that waited too long for their next key. */
    public ExpiredCombos expireCombos() {
        boolean preparationIsNotPrefixAnymore = false;
        Set<Combo> expiredCombos = new HashSet<>();
        if (lastProcessingSet != null) {
            // Check if the preparation is still a prefix of at least one combo.
            // If it is not, then it means a key is being pressed for longer than what the combo expects,
            // and the key can be regurgitated (just like it is regurgitated upon key release).
            // (Regurgitate only +key, not #key.)
            boolean atLeastOneProcessingIsPartOfComboSequence = false;
            boolean preparationIsStillPrefixOfAtLeastOneCombo = false;
            Instant currentTime = clock.now();
            Set<Key> virtualKeysInPreparation = virtualKeysInPreparation();
            for (var entry : lastProcessingSet.processingByCombo().entrySet()) {
                Combo combo = entry.getKey();
                PressKeyEventProcessing processing = entry.getValue();
                if (processing.isPartOfComboSequence()) {
                    atLeastOneProcessingIsPartOfComboSequence = true;
                    ComboPreparation visiblePreparation = preparationVisibleTo(
                            combo.sequence(), virtualKeysInPreparation);
                    ComboSequenceMatch match = visiblePreparation.match(combo.sequence());
                    if (match.hasMatch()) {
                        KeyEvent lastMatchedEvent = visiblePreparation.events()
                                .get(match.lastMatchedKeyMoveEventIndex());
                        boolean tooMuch = durationAfterLastMatch(combo, match)
                                .tooMuchTimeHasPassed(lastMatchedEvent.time(), currentTime);
                        if (!tooMuch) {
                            preparationIsStillPrefixOfAtLeastOneCombo = true;
                        }
                        else {
                            expiredCombos.add(combo);
                        }
                    }
                }
            }
            if (atLeastOneProcessingIsPartOfComboSequence && !preparationIsStillPrefixOfAtLeastOneCombo) {
                preparationIsNotPrefixAnymore = true;
                comboPreparation = ComboPreparation.empty();
                leadingWaitBeginTimeByCombo.clear();
                combosBlockedFromRerunningCommand.removeIf(combo -> !combo.sequence().allWaitMoveSets());
                lastProcessingSet = null;
            }
        }
        return new ExpiredCombos(expiredCombos, preparationIsNotPrefixAnymore);
    }

    /** The end of the first wait that ends after the last update, or null. */
    public Instant nextWaitEndTime() {
        List<Instant> waitEndTimes = new ArrayList<>();
        for (ComboWaitingForLastMoveToComplete waiting : combosWaitingForLastMoveToComplete)
            if (waiting.comboMode.equals(baseMode))
                waitEndTimes.add(waiting.deadline);
        for (Combo combo : baseMode.comboMap().commandsByCombo().keySet()) {
            Instant waitEndTime = allWaitComboEndTime(combo, lastActiveApp);
            if (waitEndTime != null)
                waitEndTimes.add(waitEndTime);
        }
        return waitEndTimes.stream()
                           .filter(waitEndTime -> waitEndTime.isAfter(lastUpdateTime))
                           .min(Instant::compareTo)
                           .orElse(null);
    }

    /** Null when the combo has a key move, or cannot complete now. */
    private Instant allWaitComboEndTime(Combo combo, App activeApp) {
        ComboSequence comboSequence = combo.sequence();
        if (comboSequence.isEmpty() || !comboSequence.allWaitMoveSets() ||
            !combo.precondition().appPrecondition().satisfied(activeApp))
            return null;
        List<ResolvedKeyComboMove> noMatchedKeyMoves = List.of();
        if (findSatisfiedPressedPreconditionKeys(combo, currentlyPressedComboKeys,
                currentlyPressedCompletedComboKeys, noMatchedKeyMoves, Set.of()) == null)
            return null;
        if (!comboUnpressedPreconditionSatisfied(combo, currentlyPressedComboKeys, noMatchedKeyMoves))
            return null;
        // Begin time: last non-ignored key event time, or now if none.
        WaitComboMove waitMove = ((WaitMoveSet) comboSequence.moveSets().getFirst()).waitMove();
        Instant waitBeginTime = leadingWaitBeginTimeByCombo.computeIfAbsent(
                combo, k -> lastNonIgnoredEventTime(waitMove, clock.now()));
        if (combosBlockedFromRerunningCommand.contains(combo))
            return null;
        return waitBeginTime.plus(waitMove.duration().min());
    }

    public ComboWatcherUpdateResult update(double delta) {
        lastUpdateTime = clock.now();
        if (entryCombosPending) {
            Mode enteredMode = baseMode;
            clock.runAt(modeSwitchTime, this::runModeSwitchCombos);
            entryCombosPending = baseMode != enteredMode;
            if (entryCombosPending)
                leavingMode = enteredMode;
        }
        List<ComboAndCommands> completedComboAndCommands = new ArrayList<>();
        updateScreenFilterKeys();
        App activeApp = activeAppFinder.activeApp();
        if (preconditionOnlyMutationRefreshPending) {
            preconditionOnlyMutationRefreshPending = false;
            refreshPreconditionOnlyMutations(activeApp);
        }
        if (preconditionOnlyNonMutationComboRefreshPending) {
            preconditionOnlyNonMutationComboRefreshPending = false;
            processKeyEventForCurrentMode(null, false, LogTrigger.PRECONDITION_REFRESH,
                    activeApp);
        }
        // Handle combos that should be run when active app changes (no combo move).
        boolean activeAppChanged = !Objects.equals(activeApp, lastActiveApp);
        if (activeAppChanged) {
            lastActiveApp = activeApp;
            for (Map.Entry<Combo, List<Command>> entry : baseMode.comboMap()
                                                                    .commandsByCombo()
                                                                    .entrySet()) {
                Combo combo = entry.getKey();
                if (!combo.precondition().appPrecondition().satisfied(activeApp))
                    continue;
                if (!combo.sequence().isEmpty())
                    continue;
                List<ResolvedKeyComboMove> noMatchedKeyMoves = List.of();
                Set<Key> currentlyPressedKeys = currentlyPressedComboKeys;
                if (findSatisfiedPressedPreconditionKeys(combo, currentlyPressedKeys,
                            currentlyPressedCompletedComboKeys, noMatchedKeyMoves, Set.of()) == null)
                    continue;
                if (!comboUnpressedPreconditionSatisfied(combo, currentlyPressedComboKeys, noMatchedKeyMoves))
                    continue;
                completedComboAndCommands.add(
                        new ComboAndCommands(combo, entry.getValue(), ComboSequenceMatch.noMatch()));
            }
        }
        List<ComboWaitingForLastMoveToComplete> completedCombosWaitingForLastMoveToComplete = new ArrayList<>();
        Key comboPreparationBreakerKey = null;
        // Remove waiting combos that don't belong to the current mode.
        combosWaitingForLastMoveToComplete.removeIf(
                comboWaitingForLastMoveToComplete -> !comboWaitingForLastMoveToComplete.comboMode.equals(
                        baseMode));
        Instant waitCheckTime = clock.now();
        List<Instant> waitEndTimes = new ArrayList<>();
        for (ComboWaitingForLastMoveToComplete comboWaitingForLastMoveToComplete : combosWaitingForLastMoveToComplete) {
            if (!waitCheckTime.isBefore(comboWaitingForLastMoveToComplete.deadline)) {
                completedCombosWaitingForLastMoveToComplete.add(comboWaitingForLastMoveToComplete);
                Combo combo = comboWaitingForLastMoveToComplete.comboAndCommands.combo;
                ComboSequenceMatch waitingMatch = comboWaitingForLastMoveToComplete.comboAndCommands.match;
                if (!comboPreconditionSatisfied(combo, currentlyPressedComboKeys, waitingMatch))
                    continue;
                if (waitingMatch.hasMatch() &&
                    comboWaitingForLastMoveToComplete.comboAndCommands.commands.stream()
                                                                               .anyMatch(
                                                                                       Command.StopCombos.class::isInstance))
                    comboPreparationBreakerKey = waitingMatch.lastMatchedKeyMove().eventKey();
                addCurrentlyPressedCompletedComboKeys(combo, currentlyPressedComboKeys,
                        comboWaitingForLastMoveToComplete.comboAndCommands.match);
                // We tell KeyboardManager that a combo was completed,
                // and all the currently pressed keys are part of a completed combo,
                // and they should not be regurgitated.

                addEndedWait(comboWaitingForLastMoveToComplete.waitBeginTime);
                waitEndTimes.add(comboWaitingForLastMoveToComplete.deadline);
                completedComboAndCommands.add(comboWaitingForLastMoveToComplete.comboAndCommands);
                combosBlockedFromRerunningCommand.add(combo);
            }
        }
        // Handle bare/first wait-X combos (no preceding key-event moves).
        for (Map.Entry<Combo, List<Command>> entry : baseMode.comboMap()
                                                             .commandsByCombo()
                                                             .entrySet()) {
            Combo combo = entry.getKey();
            Instant waitEndTime = allWaitComboEndTime(combo, activeApp);
            if (waitEndTime == null || waitEndTime.isAfter(waitCheckTime))
                continue;
            WaitComboMove waitMove =
                    ((WaitMoveSet) combo.sequence().moveSets().getFirst()).waitMove();
            Instant waitBeginTime = leadingWaitBeginTimeByCombo.get(combo);
            if (waitMove.duration().max() != null &&
                waitBeginTime.plus(waitMove.duration().max()).isBefore(waitCheckTime))
                continue;
            addEndedWait(waitBeginTime);
            waitEndTimes.add(waitEndTime);
            completedComboAndCommands.add(
                    new ComboAndCommands(combo, entry.getValue(), ComboSequenceMatch.noMatch()));
            combosBlockedFromRerunningCommand.add(combo);
        }
        List<Command> commandsToRun = new ArrayList<>(deferredCommands);
        List<Command> completedCombosCommands = longestComboCommandsLastAndDeduplicate(completedComboAndCommands);
        commandsToRun.addAll(completedCombosCommands);
        List<ComboAndMatch> completedCombos =
                completedComboAndCommands.stream()
                                         .map(cac -> new ComboAndMatch(cac.combo, cac.match))
                                         .collect(Collectors.toCollection(ArrayList::new));
        if ((!completedCombosCommands.isEmpty() ||
             !commandsToRun.isEmpty() && !mustDefer(commandsToRun.getFirst())) &&
            logger.isDebugEnabled()) {
            StringBuilder message = new StringBuilder("Asynchronous combos");
            appendCombos(message, "completed", completedCombos.stream()
                                                              .map(ComboAndMatch::combo)
                                                              .toList(), baseMode);
            message.append(" -> ").append(summarizeCommands(commandsToRun));
            logger.debug(message.toString());
        }
        boolean hasComboPreparationBreaker =
                // Can be from a combo finishing with a wait move.
                commandsToRun.stream()
                             .anyMatch(Command.StopCombos.class::isInstance);
        boolean hasAsyncSelfSwitch =
                commandsToRun.stream()
                             .anyMatch(command -> command instanceof Command.SwitchMode switchMode &&
                                                  switchMode.modeName().equals(baseMode.name()));
        // Before the commands: a key of their macros updates the combos again.
        combosWaitingForLastMoveToComplete.removeAll(completedCombosWaitingForLastMoveToComplete);
        // The combos that complete at the end of their wait run at that time.
        Instant commandTime = waitEndTimes.stream().max(Instant::compareTo).orElse(waitCheckTime);
        boolean switchedMode = clock.getAt(commandTime,
                () -> runCommands(completedCombosCommands, false, lastKeyEvent));
        if (switchedMode)
            hasComboPreparationBreaker |= runLeavingModeCombos(activeApp);
        boolean comboPreparationAlreadyBroken = false;
        if (hasAsyncSelfSwitch) {
            stopCombos();
            comboPreparationAlreadyBroken = true;
            processKeyEventForCurrentMode(null, false, LogTrigger.MODE_SWITCHED, activeApp);
        }
        else if (switchedMode) {
            if (hasComboPreparationBreaker) {
                stopCombos();
                comboPreparationAlreadyBroken = true;
            }
            PressKeyEventProcessingSet processingSet =
                    processKeyEventForCurrentMode(null, true, LogTrigger.MODE_SWITCHED,
                            activeApp);
            completedCombos.addAll(processingSet.partOfCompletedComboSequenceCombosWithMatches());
        }
        refreshPreconditionOnlyMutations(activeApp);
        notifyCombosRan();
        return new ComboWatcherUpdateResult(completedCombos, hasComboPreparationBreaker,
                comboPreparationAlreadyBroken, comboPreparationBreakerKey);
    }

    /**
     * A sequence does not see its modifier keys, nor the virtual keys it does not name.
     */
    private boolean isVisibleTo(ComboSequence sequence, Key key) {
        return !sequence.modifierKeys().contains(key) &&
               (!virtualKeys.contains(key) || sequence.allKeys().contains(key));
    }

    private boolean isVisibleToSomeCombo(Key key) {
        return !virtualKeys.contains(key) || currentModeSequenceKeys.contains(key);
    }

    private Set<Key> virtualKeysInPreparation() {
        if (virtualKeys.isEmpty())
            return Set.of();
        Set<Key> keys = null;
        for (KeyEvent event : comboPreparation.events()) {
            if (!virtualKeys.contains(event.key()))
                continue;
            if (keys == null)
                keys = new HashSet<>();
            keys.add(event.key());
        }
        return keys == null ? Set.of() : keys;
    }

    private ComboPreparation preparationVisibleTo(ComboSequence sequence,
                                                  Set<Key> virtualKeysInPreparation) {
        if (virtualKeysInPreparation.isEmpty() && sequence.modifierKeys().isEmpty())
            return comboPreparation;
        Set<Key> hidden = new HashSet<>(virtualKeysInPreparation);
        hidden.removeAll(sequence.allKeys());
        // Hiding the last event would turn an older event into the suffix, matching a combo
        // that already completed.
        if (!hidden.isEmpty() && hidden.contains(comboPreparation.events().getLast().key()))
            hidden.clear();
        hidden.addAll(sequence.modifierKeys());
        return comboPreparation.without(hidden);
    }

    public PressKeyEventProcessingSet keyEvent(KeyEvent event) {
        return clock.getAt(event.time(), () -> {
            if (isVisibleToSomeCombo(event.key()))
                return runKeyEvent(matchKeyEvent(event));
            if (event.isPress())
                currentlyPressedComboKeys.add(event.key());
            else
                currentlyPressedComboKeys.remove(event.key());
            refreshPreconditionOnlyMutations();
            notifyCombosRan();
            return new PressKeyEventProcessingSet(new HashMap<>(), new HashMap<>());
        });
    }

    /** The combos of the mode that the key event matched. runKeyEvent runs their commands. */
    public record KeyEventMatch(KeyEvent event, App activeApp, PassMatch firstPass) {

        public PressKeyEventProcessingSet processingSet() {
            return firstPass.processingSet();
        }

    }

    /** For a key of the keyboard, or a virtual key that a sequence of the mode names. */
    public KeyEventMatch matchKeyEvent(KeyEvent event) {
        Key modifiedTypedKey;
        String typedText;
        if (event.isPress()) {
            modifiedTypedKey = activeKeyboardLayout.modifiedTypedKeyFromPress(event.key(),
                    currentlyPressedComboKeys);
            if (modifiedTypedKey == null)
                modifiedTypedKeyByModifiedKey.remove(event.key());
            else
                modifiedTypedKeyByModifiedKey.put(event.key(), modifiedTypedKey);
            typedText = pressTypedText(event.key());
            if (typedText == null)
                typedTextByKey.remove(event.key());
            else
                typedTextByKey.put(event.key(), typedText);
            setVirtualKeyPressed(BuiltInVirtualKey.IS_COMPOSING, waitingDeadKeyTable != null);
        }
        else {
            modifiedTypedKey = modifiedTypedKeyByModifiedKey.remove(event.key());
            typedText = typedTextByKey.remove(event.key());
        }
        return matchTypedKeyEvent(event.isPress() ?
                new KeyEvent.PressKeyEvent(event.time(), event.key(), modifiedTypedKey,
                        typedText, false) :
                new KeyEvent.ReleaseKeyEvent(event.time(), event.key(), modifiedTypedKey,
                        typedText, currentlyPressedUnhandledKeys.remove(event.key())));
    }

    /** A dead key types an empty text and waits for the text after it. */
    private String pressTypedText(Key key) {
        if (virtualKeys.contains(key))
            return null;
        String typedText =
                activeKeyboardLayout.typedText(key, currentlyPressedComboKeys, capslockOn);
        lastPressFollowedDeadKey = false;
        if (waitingDeadKeyTable != null) {
            if (typedText != null) {
                lastPressFollowedDeadKey = true;
                String textAfterDeadKey = textAfterWaitingDeadKey + typedText;
                String deadKeyText = waitingDeadKeyTable.get(textAfterDeadKey);
                if (deadKeyText == null && waitingDeadKeyTable.keySet().stream().anyMatch(
                        tableText -> tableText.startsWith(textAfterDeadKey))) {
                    textAfterWaitingDeadKey = textAfterDeadKey;
                    return "";
                }
                typedText = deadKeyText != null ? deadKeyText :
                        waitingDeadKeyAccent + textAfterDeadKey;
                waitingDeadKeyTable = null;
            }
            else if (!key.equals(Key.leftshift) && !key.equals(Key.rightshift) &&
                     !activeKeyboardLayout.isAltGr(key) && !key.equals(Key.capslock))
                waitingDeadKeyTable = null;
            return typedText;
        }
        Map<String, String> deadKeyTable =
                activeKeyboardLayout.deadKeyTable(key, currentlyPressedComboKeys, capslockOn);
        if (deadKeyTable == null || !mutatedMode.deadKeysEnabled())
            return typedText;
        waitingDeadKeyTable = deadKeyTable;
        waitingDeadKeyAccent = typedText;
        textAfterWaitingDeadKey = "";
        return "";
    }

    private KeyEventMatch matchTypedKeyEvent(KeyEvent event) {
        App activeApp = activeAppFinder.activeApp();
        lastKeyEvent = event;
        // Update wait begin times: only reset for non-ignored key events.
        for (Map.Entry<Combo, Instant> entry : leadingWaitBeginTimeByCombo.entrySet()) {
            Combo combo = entry.getKey();
            if (!isVisibleTo(combo.sequence(), event.key()))
                continue;
            WaitComboMove waitMove = ((WaitMoveSet) combo.sequence().moveSets().getFirst()).waitMove();
            if (waitMove.matchesEvent(event))
                continue;
            boolean allWait = combo.sequence().allWaitMoveSets();
            if (allWait) {
                // All-wait combos: always reset (they fire continuously from update()).
                logger.trace("Resetting leading wait (all-wait, non-ignored key " + event.key().name() +
                        "): " + combo.label());
                entry.setValue(event.time());
            }
            else {
                // Leading wait followed by event-based moves: only reset if the
                // wait hasn't elapsed yet (key interrupts the countdown).
                // If min has elapsed, only let through keys that could match a
                // subsequent move. Reset for all others (unrelated keys).
                Instant beginTime = entry.getValue();
                if (beginTime.plus(waitMove.duration().min()).isAfter(event.time())) {
                    logger.trace("Resetting leading wait (min not elapsed, non-ignored key " +
                            event.key().name() + "): " + combo.label());
                    entry.setValue(event.time());
                }
                else {
                    // Only let through keys that could match the first
                    // event-based MoveSet after the leading wait.
                    boolean couldMatchNextMove = false;
                    for (MoveSet ms : combo.sequence().moveSets()) {
                        if (ms instanceof WaitMoveSet)
                            continue;
                        KeyMoveSet keyMs = (KeyMoveSet) ms;
                        couldMatchNextMove = keyMs.requiredMoves().stream()
                                .anyMatch(m -> m.keyOrAlias().matchedKey(event) != null) ||
                                keyMs.optionalMoves().stream()
                                .anyMatch(m -> m.keyOrAlias().matchedKey(event) != null);
                        break;
                    }
                    if (!couldMatchNextMove) {
                        logger.trace("Resetting leading wait (unrelated key " +
                                event.key().name() + "): " + combo.label());
                        entry.setValue(event.time());
                    }
                }
            }
        }
        modeJustTimedOut = false;
        boolean isComboPreconditionKey = isComboPreconditionKey(event);
        if (event.isRelease()) {
            // The corresponding press event was either part of a combo sequence or part of a combo precondition,
            // otherwise this method would not have been called.
            currentlyPressedCompletedComboKeys.remove(event.key());
            currentlyPressedComboKeys.remove(event.key());
        }
        else {
            if (isComboPreconditionKey) {
                currentlyPressedComboKeys.add(event.key());
            }
        }
        // The commands of the key see the mode after its press or release.
        if (isComboPreconditionKey)
            refreshPreconditionOnlyMutations(activeApp);
        if (!combosWaitingForLastMoveToComplete.isEmpty()) {
            combosWaitingForLastMoveToComplete.removeIf(waiting -> {
                Combo combo = waiting.comboAndCommands.combo;
                if (!isVisibleTo(combo.sequence(), event.key()))
                    return false;
                WaitComboMove waitMove = waiting.lastWaitMove();
                if (waitMove == null)
                    return currentModeSequenceKeys.contains(event.key()) ||
                           event.modifiedTypedKey() != null &&
                           currentModeSequenceKeys.contains(event.modifiedTypedKey());
                return !waitMove.matchesEvent(event);
            });
        }
        // Clear combos blocked from rerunning whose trailing wait does not absorb this key.
        // idle-mode.macro.tap1=#!{f1}-250 +f1 #!{f1}-0-250 -f1 #!{f1}-250 -> +b -b
        if (!combosBlockedFromRerunningCommand.isEmpty()) {
            combosBlockedFromRerunningCommand.removeIf(combo -> {
                if (!isVisibleTo(combo.sequence(), event.key()))
                    return false;
                MoveSet lastMoveSet = combo.sequence().moveSets().getLast();
                if (!(lastMoveSet instanceof WaitMoveSet waitMoveSet))
                    return true;
                return !waitMoveSet.waitMove().matchesEvent(event);
            });
        }
        // A modifier key event types a key of sequences that do not see it, so it does not
        // break the gap between the events around it. A key event that waited for deferred
        // commands or a scan comes after the events of the wait, which are later than it.
        KeyEvent previousEvent = null;
        if (!sequenceModifierKeys.contains(event.key())) {
            List<KeyEvent> events = comboPreparation.events();
            for (int eventIndex = events.size() - 1;
                 eventIndex >= 0 && previousEvent == null; eventIndex--) {
                if (!sequenceModifierKeys.contains(events.get(eventIndex).key()) &&
                    !events.get(eventIndex).time().isAfter(event.time()))
                    previousEvent = events.get(eventIndex);
            }
        }
        if (previousEvent != null &&
            previousComboMoveDuration != null) {
            // If there are ignored keys (from a trailing wait),
            // and this key is ignored in all matching combos, don't reset the preparation.
            boolean skipDurationCheck = ignoredWaitMoves != null &&
                    ignoredWaitMoves.stream().anyMatch(wm -> wm.matchesEvent(event));
            if (!skipDurationCheck &&
                !previousComboMoveDuration.satisfied(previousEvent.time(), event.time())) {
                comboPreparation = ComboPreparation.empty();
                clearLeadingWaitBeginTimesExceptIgnored(event);
                combosBlockedFromRerunningCommand.removeIf(combo -> !combo.sequence().allWaitMoveSets());
            }
        }
        comboPreparation.events().add(event);
        List<KeyEvent> preparationEvents = comboPreparation.events();
        Duration retainDuration = comboPreparationRetainDurationByModeName.get(baseMode.name());
        int minRetainEventCount = comboPreparationMinRetainEventCountByModeName.getOrDefault(baseMode.name(), 0);
        // A virtual or modifier key event must not push a combo's own events out of the
        // preparation.
        for (KeyEvent preparationEvent : preparationEvents)
            if (virtualKeys.contains(preparationEvent.key()) ||
                sequenceModifierKeys.contains(preparationEvent.key()))
                minRetainEventCount++;
        if (retainDuration != null &&
            preparationEvents.size() > minRetainEventCount) {
            Instant cutoff = event.time().minus(retainDuration);
            int trimIndex = 0;
            int maxTrim = preparationEvents.size() - minRetainEventCount;
            while (trimIndex < maxTrim &&
                   preparationEvents.get(trimIndex).time().isBefore(cutoff)) {
                trimIndex++;
            }
            if (trimIndex > 0)
                preparationEvents.subList(0, trimIndex).clear();
        }
        PassMatch firstPass = matchCurrentMode(event, false, LogTrigger.KEY_EVENT, activeApp);
        boolean unhandledPress = event.isPress() && !virtualKeys.contains(event.key()) &&
                                 !firstPass.processingSet().isPartOfComboSequence() &&
                                 !leadingWaitProcessing(event).isIgnoredByLeadingWait() &&
                                 !isCurrentModePressedPreconditionKey(event.key());
        if (!unhandledPress || currentModeUnhandledKeyComboMap.commandsByCombo().isEmpty())
            return new KeyEventMatch(event, activeApp, firstPass);
        KeyEvent unhandledKeyEvent = new KeyEvent.PressKeyEvent(event.time(), event.key(),
                event.modifiedTypedKey(), event.typedText(), true);
        preparationEvents.set(preparationEvents.size() - 1, unhandledKeyEvent);
        PassMatch unhandledKeyPass = matchCurrentMode(unhandledKeyEvent, false,
                LogTrigger.UNHANDLED_KEY, activeApp);
        if (unhandledKeyPass.processingSet().isPartOfComboSequence())
            currentlyPressedUnhandledKeys.add(event.key());
        firstPass.processingSet().processingByCombo().putAll(
                unhandledKeyPass.processingSet().processingByCombo());
        firstPass.processingSet().matchByCombo().putAll(
                unhandledKeyPass.processingSet().matchByCombo());
        List<Command> commands = new ArrayList<>(firstPass.completeCombosCommandsToRun());
        commands.addAll(unhandledKeyPass.completeCombosCommandsToRun());
        return new KeyEventMatch(unhandledKeyEvent, activeApp,
                new PassMatch(firstPass.processingSet(), commands));
    }

    private PressKeyEventProcessing leadingWaitProcessing(KeyEvent pressEvent) {
        boolean ignoredByLeadingWait = false;
        boolean leadingWaitEatsEvents = false;
        for (Combo combo : leadingWaitBeginTimeByCombo.keySet()) {
            WaitComboMove waitMove =
                    ((WaitMoveSet) combo.sequence().moveSets().getFirst()).waitMove();
            // A key that a combo made only of a wait lets through is not part of that combo.
            if (combo.sequence().allWaitMoveSets() && !waitMove.ignoredKeysEatEvents())
                continue;
            if (waitMove.matchesEvent(pressEvent)) {
                ignoredByLeadingWait = true;
                if (waitMove.ignoredKeysEatEvents())
                    leadingWaitEatsEvents = true;
            }
        }
        return ignoredByLeadingWait ?
                PressKeyEventProcessing.ignoredByLeadingWait(leadingWaitEatsEvents) :
                PressKeyEventProcessing.unhandled();
    }

    private boolean isPressedComboPreconditionKey(KeyEvent event) {
        return pressedComboPreconditionKeys.contains(event.key()) ||
               event.modifiedTypedKey() != null &&
               pressedComboPreconditionKeys.contains(event.modifiedTypedKey());
    }

    private boolean isComboPreconditionKey(KeyEvent event) {
        return unpressedComboPreconditionKeys.contains(event.key()) ||
               event.modifiedTypedKey() != null &&
               unpressedComboPreconditionKeys.contains(event.modifiedTypedKey()) ||
               isPressedComboPreconditionKey(event);
    }

    public PressKeyEventProcessingSet runKeyEvent(KeyEventMatch keyEventMatch) {
        KeyEvent event = keyEventMatch.event();
        App activeApp = keyEventMatch.activeApp();
        runCommands(keyEventMatch.firstPass(), event);
        PressKeyEventProcessingSet processingSet = keyEventMatch.processingSet();
        boolean switchedMode = lastPassSwitchedMode;
        // A break of the mode left acts as if the combos of the switch had it.
        if (switchedMode && runLeavingModeCombos(activeApp))
            processingSet.processingByCombo().replaceAll((combo, processing) ->
                    processing.isPartOfCompletedComboSequence() ?
                            PressKeyEventProcessing.comboPreparationBreaker(
                                    processing.mustBeEaten()) : processing);
        if (switchedMode && !processingSet.isComboPreparationBreaker()) {
            // Second pass to give a chance to new mode's combos to run now.
            PressKeyEventProcessingSet secondPass =
                    processKeyEventForCurrentMode(event, true, LogTrigger.SECOND_PASS,
                            activeApp);
            processingSet.processingByCombo().putAll(secondPass.processingByCombo());
            processingSet.matchByCombo().putAll(secondPass.matchByCombo());
        }
        if (!processingSet.isPartOfComboSequence()) {
            boolean couldMatchOptional = event.isPress() &&
                                         keyPressCouldMatchOptionalMoveInFirstKeyMoveSet(
                                                 event);
            boolean couldBePartOfOptionalTap =
                    keyEventCouldBePartOfOptionalTapInAnyCombo(event);
            boolean ignoredByKeyMoveSet = keyEventIgnoredByFirstKeyMoveSetInAnyCombo(event);
            if (!couldMatchOptional && !couldBePartOfOptionalTap && !ignoredByKeyMoveSet &&
                !virtualKeys.contains(event.key())) {
                comboPreparation = ComboPreparation.empty();
                clearLeadingWaitBeginTimesExceptIgnored(event);
                combosBlockedFromRerunningCommand.removeIf(combo -> !combo.sequence().allWaitMoveSets());
            }
            PressKeyEventProcessing waitProcessing = PressKeyEventProcessing.unhandled();
            if (event.isPress())
                waitProcessing = leadingWaitProcessing(event);
            if (event.isPress() && (isComboPreconditionKey(event) ||
                                    waitProcessing.isIgnoredByLeadingWait())) {
                // We don't really need to know which combo(s) this is for, that is why
                // we use dummyCombo instead. But it would be cleaner if we knew the combos.
                PressKeyEventProcessing processing;
                // Leading wait always takes priority over precondition keys:
                // the key is specifically part of a leading wait's ignored set,
                // so it should be treated as handled (not as an unrelated
                // precondition key from another combo).
                if (waitProcessing.isIgnoredByLeadingWait())
                    processing = waitProcessing;
                else // isComboPreconditionKey must be true
                    processing = isPressedComboPreconditionKey(event) ?
                            PressKeyEventProcessing.partOfPressedComboPreconditionOnly() :
                            PressKeyEventProcessing.partOfUnpressedComboPreconditionOnly();
                processingSet = new PressKeyEventProcessingSet(
                        new HashMap<>(Map.of(PressKeyEventProcessingSet.dummyCombo, processing)),
                        new HashMap<>());
            }
        }
        else {
            if (event.isPress())
                currentlyPressedComboKeys.add(event.key());
        }
        // Update lastEventTimeByKey after all processing, so that
        // lastNonIgnoredEventTime() during processKeyEventForCurrentMode
        // reflects the state before the current event arrived.
        if (!virtualKeys.contains(event.key())) {
            lastEventTimeByKey.put(event.key(), event.time());
            if (event.isPress())
                lastPressEventTime = event.time();
            else
                lastReleaseEventTime = event.time();
        }
        lastProcessingSet = processingSet;
        refreshPreconditionOnlyMutations(activeApp);
        notifyCombosRan();
        return processingSet;
    }

    private enum LogTrigger {

        KEY_EVENT(null),
        SECOND_PASS("second pass in new mode"),
        UNHANDLED_KEY("unhandled key"),
        MODE_SWITCHED("Mode switched"),
        MODE_TIMED_OUT("Mode timed out"),
        PRECONDITION_REFRESH("Precondition refresh");

        private final String description;

        LogTrigger(String description) {
            this.description = description;
        }

    }

    /** The combos of the mode that a pass matched, and the commands of the completed ones. */
    record PassMatch(PressKeyEventProcessingSet processingSet,
                             List<Command> completeCombosCommandsToRun) {
    }

    private PressKeyEventProcessingSet processKeyEventForCurrentMode(
            KeyEvent event,
            boolean ignoreSwitchModeAndHintCommands,
            LogTrigger logTrigger,
            App activeApp) {
        PassMatch passMatch = matchCurrentMode(event, ignoreSwitchModeAndHintCommands,
                logTrigger, activeApp);
        runCommands(passMatch, event);
        return passMatch.processingSet();
    }

    private PassMatch matchCurrentMode(KeyEvent event, boolean ignoreSwitchModeAndHintCommands,
                                       LogTrigger logTrigger, App activeApp) {
        long beforeNanos = System.nanoTime();
        Mode beforeCommandsMode = baseMode;
        Map<Combo, PressKeyEventProcessing> processingByCombo = new HashMap<>();
        Map<Combo, ComboSequenceMatch> matchByCombo = new HashMap<>();
        List<ComboAndCommands> comboAndCommandsToRun = new ArrayList<>();
        Set<Key> virtualKeysInPreparation = virtualKeysInPreparation();
        Set<Key> currentlyPressedKeys = new HashSet<>(currentlyPressedComboKeys);
        if (event != null && event.isPress())
            currentlyPressedKeys.add(event.key());
        ComboMoveDuration newComboDuration = null;
        // Union of ignored wait moves across all partially-matching combos.
        List<WaitComboMove> newIgnoredWaitMoves = null;
        int matchCallCount = 0;
        long totalMatchNanos = 0;
        long totalPreMatchNanos = 0;
        long totalPostMatchNanos = 0;
        Instant now = clock.now();
        // The other combos of the mode already matched the press.
        ComboMap comboMap = baseMode.comboMap();
        if (event != null && event.isPress() && event.unhandled())
            comboMap = currentModeUnhandledKeyComboMap;
        for (Map.Entry<Combo, List<Command>> entry : comboMap.commandsByCombo().entrySet()) {
            // When a precondition key is pressed, and another key is pressed,
            // that other key should be processed only for combos that
            // contains the pressed precondition key.
            long comboIterationStartNanos = System.nanoTime();
            Combo combo = entry.getKey();
            List<Command> comboCommands = entry.getValue();
            if (!combo.precondition()
                      .appPrecondition()
                      .satisfied(activeApp))
                continue;
            if (combo.sequence().isEmpty()) {
                if (!combo.precondition().appPrecondition().isEmpty() &&
                    combo.precondition().variablePrecondition().isEmpty())
                    continue; // App-precondition-only combos are handled by update / async combos.
                // refreshPreconditionOnlyMutations applies MutateMode when it changes, whereas
                // running the command here rebuilds the mutated mode on every key event.
                comboCommands = comboCommands.stream()
                        .filter(c -> !(c instanceof Command.MutateMode))
                        .toList();
                if (comboCommands.isEmpty())
                    continue;
            }
            // Bare wait combos (all MoveSets are wait) are handled in update().
            if (!combo.sequence().isEmpty() && combo.sequence().allWaitMoveSets())
                continue;
            // Leading wait: skip until the wait duration has elapsed.
            if (!combo.sequence().isEmpty() &&
                combo.sequence().moveSets().getFirst() instanceof WaitMoveSet) {
                // If the combo's precondition is not currently satisfied,
                // remove stale wait entry and skip. This ensures the wait
                // restarts fresh when the precondition is re-satisfied.
                if (!combo.precondition().keyPrecondition().pressedKeyPrecondition().isEmpty()) {
                    boolean anySatisfied = combo.precondition().keyPrecondition()
                            .pressedKeyPrecondition().groups().stream()
                            .anyMatch(g -> g.allKeys().stream().allMatch(
                                    key -> isPressedOrModifiedTyped(key, currentlyPressedKeys)));
                    if (!anySatisfied) {
                        if (leadingWaitBeginTimeByCombo.remove(combo) != null)
                            logger.debug("Removing leading wait (pressed precondition unsatisfied): " + combo.label());
                        continue;
                    }
                }
                // A Shift or AltGr key that types the key of a matched move does not count as
                // pressed. This check runs before the match, so it cannot know the matched moves.
                // It skips each key that can type a key of the sequence. After the match,
                // comboPreconditionSatisfied checks that key.
                if (combo.precondition().keyPrecondition().unpressedKeySet().stream()
                        .anyMatch(key -> !combo.sequence().modifierKeys().contains(key) &&
                                         isPressedOrModifiedTyped(key, currentlyPressedKeys))) {
                    if (leadingWaitBeginTimeByCombo.remove(combo) != null)
                        logger.debug("Removing leading wait (unpressed precondition unsatisfied): " + combo.label());
                    continue;
                }
                WaitComboMove leadingWait =
                        ((WaitMoveSet) combo.sequence().moveSets().getFirst()).waitMove();
                // Fallback: no prior non-ignored events means the wait is
                // trivially satisfied (no interrupting keys ever occurred).
                // Use now minus min duration so beginTime + min <= now.
                Instant noEventsFallback = now.minus(leadingWait.duration().min());
                Instant beginTime = leadingWaitBeginTimeByCombo.computeIfAbsent(combo,
                        k -> lastNonIgnoredEventTime(leadingWait, noEventsFallback));
                if (beginTime.plus(leadingWait.duration().min()).isAfter(now))
                    continue;
                if (leadingWait.duration().max() != null &&
                    beginTime.plus(leadingWait.duration().max()).isBefore(now)) {
                    leadingWaitBeginTimeByCombo.remove(combo);
                    logger.debug("Removing leading wait (max expired): " + combo.label());
                    continue;
                }
            }
            totalPreMatchNanos += System.nanoTime() - comboIterationStartNanos;
            matchCallCount++;
            long matchBeforeNanos = System.nanoTime();
            ComboPreparation visiblePreparation =
                    preparationVisibleTo(combo.sequence(), virtualKeysInPreparation);
            ComboSequenceMatch match = visiblePreparation.match(combo.sequence());
            long matchElapsedNanos = System.nanoTime() - matchBeforeNanos;
            totalMatchNanos += matchElapsedNanos;
            long postMatchStartNanos = System.nanoTime();
            ResolvedKeyComboMove currentKeyMove = match.hasMatch() ?
                    match.lastMatchedKeyMove() : null;
            if (match.hasMatch()) {
                KeyEvent lastMatchedEvent = visiblePreparation.events()
                        .get(match.lastMatchedKeyMoveEventIndex());
                // +!a matches each key except a. A virtual key counts only if the combo names it.
                if (!isVisibleTo(combo.sequence(), lastMatchedEvent.key()))
                    continue;
            }
            if (!comboPreconditionSatisfied(combo, currentlyPressedKeys, match))
                continue;
            // A modifier key event keeps the combo alive, without being part of it.
            if (event != null && combo.sequence().modifierKeys().contains(event.key())) {
                if (match.hasMatch()) {
                    processingByCombo.put(combo,
                            PressKeyEventProcessing.partOfComboSequence(false, false, false));
                    matchByCombo.put(combo, match);
                }
                continue;
            }
            boolean mustBeEaten = false;
            boolean partOfComboSequence = false;
            if (match.hasMatch()) {
                boolean currentKeyMoveMustBeEaten =
                        currentKeyMove instanceof ResolvedPressComboMove pressMove &&
                        pressMove.eventMustBeEaten();
                mustBeEaten = currentKeyMoveMustBeEaten;
                partOfComboSequence = true;
                // Compute effective duration for this combo's match,
                // including any absorbing wait override.
                ComboMoveDuration effectiveDuration = currentKeyMove.duration();
                List<MoveSet> moveSets = combo.sequence().moveSets();
                MoveSet lastMatchedMoveSet = match.matchedMoveSetCount() > 0 ?
                        moveSets.get(match.matchedMoveSetCount() - 1) : null;
                if (lastMatchedMoveSet instanceof WaitMoveSet waitMoveSet) {
                    WaitComboMove wm = waitMoveSet.waitMove();
                    effectiveDuration = new ComboMoveDuration(
                            effectiveDuration.min(), wm.duration().max());
                    if (match.lastEventAbsorbedByWait()) {
                        mustBeEaten = wm.ignoredKeysEatEvents();
                    }
                }
                else if (lastMatchedMoveSet instanceof KeyMoveSet keyMoveSet
                         && keyMoveSet.canAbsorbEvents()) {
                    effectiveDuration = new ComboMoveDuration(
                            effectiveDuration.min(),
                            keyMoveSet.waitMove().duration().max());
                    if (match.lastEventAbsorbedByWait()) {
                        mustBeEaten = keyMoveSet.waitMove().ignoredKeysEatEvents();
                    }
                }
                // Partially-matched MoveSet: the event was absorbed by the
                // MoveSet currently being partially matched (at index
                // matchedMoveSetCount, not matchedMoveSetCount - 1).
                else if (match.lastEventAbsorbedByWait()
                         && match.matchedMoveSetCount() < moveSets.size()) {
                    MoveSet partialMoveSet = moveSets.get(match.matchedMoveSetCount());
                    if (partialMoveSet instanceof KeyMoveSet partialKeyMoveSet
                        && partialKeyMoveSet.canAbsorbEvents()) {
                        mustBeEaten = partialKeyMoveSet.waitMove().ignoredKeysEatEvents();
                        effectiveDuration = new ComboMoveDuration(
                                effectiveDuration.min(),
                                partialKeyMoveSet.waitMove().duration().max());
                    }
                }
                // Merge this combo's effective duration into the accumulated
                // duration using smallest min and largest max (null = no limit).
                if (newComboDuration == null) {
                    newComboDuration = effectiveDuration;
                }
                else {
                    Duration min = newComboDuration.min().compareTo(effectiveDuration.min()) > 0 ?
                            effectiveDuration.min() : newComboDuration.min();
                    Duration max;
                    if (newComboDuration.max() == null || effectiveDuration.max() == null)
                        max = null;
                    else
                        max = newComboDuration.max().compareTo(effectiveDuration.max()) < 0 ?
                                effectiveDuration.max() : newComboDuration.max();
                    newComboDuration = new ComboMoveDuration(min, max);
                }
                // Compute ignored wait move from the last matched or partially-matched MoveSet.
                // If it's an absorbing MoveSet, its wait move should not reset the preparation.
                WaitComboMove comboIgnoredWaitMove;
                if (lastMatchedMoveSet instanceof WaitMoveSet waitMoveSet2
                    && waitMoveSet2.canAbsorbEvents()) {
                    comboIgnoredWaitMove = waitMoveSet2.waitMove();
                }
                else if (lastMatchedMoveSet instanceof KeyMoveSet keyMoveSet2
                         && keyMoveSet2.canAbsorbEvents()) {
                    comboIgnoredWaitMove = keyMoveSet2.waitMove();
                }
                else if (match.lastEventAbsorbedByWait()
                         && match.matchedMoveSetCount() < moveSets.size()
                         && moveSets.get(match.matchedMoveSetCount()) instanceof KeyMoveSet partialKms
                         && partialKms.canAbsorbEvents()) {
                    comboIgnoredWaitMove = partialKms.waitMove();
                }
                else {
                    comboIgnoredWaitMove = null;
                }
                // Union: an event is ignored if matched by any combo's wait move.
                if (comboIgnoredWaitMove != null) {
                    if (newIgnoredWaitMoves == null)
                        newIgnoredWaitMoves = new ArrayList<>();
                    newIgnoredWaitMoves.add(comboIgnoredWaitMove);
                }
            }
            boolean preparationComplete = match.complete();
            ResolvedKeyComboMove comboLastMove = match.lastMatchedKeyMove();
            boolean lastMoveIsWaitingMove = comboLastMove != null &&
                                        !comboLastMove.duration().min().equals(Duration.ZERO);
            // Check if the last MoveSet in the sequence is a WaitMoveSet.
            boolean lastMoveSetIsWait = !combo.sequence().isEmpty() &&
                    combo.sequence().moveSets().getLast() instanceof WaitMoveSet;
            if (event != null) {
                if (partOfComboSequence) {
                    boolean comboPreparationBreaker = entry.getValue()
                                                           .stream()
                                                           .anyMatch(
                                                                   Command.StopCombos.class::isInstance);
                    PressKeyEventProcessing processing =
                            PressKeyEventProcessing.partOfComboSequence(mustBeEaten,
                                    preparationComplete && !lastMoveIsWaitingMove && !lastMoveSetIsWait,
                                    comboPreparationBreaker);
                    // This processingByCombo does not need to have entries about
                    // non-combo sequences (i.e. combo preconditions).
                    // That is because preconditions are managed by the caller (keyEvent)
                    // which checks across all modes, not just the current one. (isComboPreconditionKey)
                    processingByCombo.put(combo, processing);
                    matchByCombo.put(combo, match);
                }
            }
            if (!preparationComplete)
                continue;
            // The second pass must still run the combo for the new mode, so only the matching
            // done with no key event is stopped, plus the waits that absorb key events.
            if (combosBlockedFromRerunningCommand.contains(combo) &&
                (event == null || lastMoveSetIsWait || lastMoveIsWaitingMove))
                continue;
            // A key that the wait ignores keeps the wait: it does not start a second one.
            if ((lastMoveSetIsWait || lastMoveIsWaitingMove) && waitingForLastMove(combo))
                continue;
            if (lastMoveSetIsWait &&
                combo.sequence().moveSets().getLast() instanceof WaitMoveSet lastWaitMoveSet) {
                // Wait as last move: all event-based moves matched, now wait.
                WaitComboMove waitMove = lastWaitMoveSet.waitMove();
                List<Command> commands = comboCommands;
                ComboAndCommands comboAndCommands = new ComboAndCommands(combo, commands, match);
                combosWaitingForLastMoveToComplete.add(
                        new ComboWaitingForLastMoveToComplete(baseMode, comboAndCommands,
                                clock.now(), waitMove.duration().min()));
            }
            else if (lastMoveIsWaitingMove) {
                List<Command> commands = comboCommands;
                ComboAndCommands comboAndCommands = new ComboAndCommands(combo, commands, match);
                combosWaitingForLastMoveToComplete.add(
                        new ComboWaitingForLastMoveToComplete(baseMode, comboAndCommands,
                                clock.now(), comboLastMove.duration().min()));
            }
            else {
                List<Command> commands = comboCommands;
                // We never want to execute (un)select hint key if the key event just
                // switched the mode to a hint mode.
                Predicate<Command> switchModeOrHintPredicate =
                        c -> c instanceof Command.SwitchMode ||
                             c instanceof Command.SelectHintKey ||
                             c instanceof Command.DeselectHintKey ||
                             c instanceof Command.DeselectAllHintKeys;
                if (ignoreSwitchModeAndHintCommands &&
                    commands.stream()
                            .anyMatch(switchModeOrHintPredicate)) {
                    if (logger.isDebugEnabled())
                        logger.debug("Ignoring commands (mode just changed): " +
                                     summarizeCommands(commands.stream()
                                                               .filter(switchModeOrHintPredicate)
                                                               .toList()));
                    commands = commands.stream()
                                       .filter(Predicate.not(
                                               switchModeOrHintPredicate))
                                       .toList();
                }
                ComboAndCommands comboAndCommands = new ComboAndCommands(combo, commands, match);
                comboAndCommandsToRun.add(comboAndCommands);
                // A combo without a move matched no event of the preparation.
                if (!combo.sequence().isEmpty())
                    combosBlockedFromRerunningCommand.add(combo);
            }
            totalPostMatchNanos += System.nanoTime() - postMatchStartNanos;
        }
        if (newComboDuration != null) {
            previousComboMoveDuration = newComboDuration;
            ignoredWaitMoves = newIgnoredWaitMoves;
        }
        long afterLoopNanos = System.nanoTime();
        List<Command> commandsToRun = new ArrayList<>(deferredCommands);
        List<Command> completeCombosCommandsToRun =
                longestComboCommandsLastAndDeduplicate(comboAndCommandsToRun);
        commandsToRun.addAll(completeCombosCommandsToRun);
        long afterDeduplicateNanos = System.nanoTime();
        PressKeyEventProcessingSet processingSet =
                new PressKeyEventProcessingSet(processingByCombo, matchByCombo);
        long processKeyEventDurationMs = (long) ((System.nanoTime() - beforeNanos) / 1e6);
        long loopMs = (long) ((afterLoopNanos - beforeNanos) / 1e6);
        long deduplicateMs = (long) ((afterDeduplicateNanos - afterLoopNanos) / 1e6);
        if (logger.isDebugEnabled()) {
            StringBuilder message = new StringBuilder();
            if (event == null)
                message.append(logTrigger.description);
            else {
                message.append("Key ").append(keyRedactor.event(event));
                if (logTrigger.description != null)
                    message.append(" (").append(logTrigger.description).append(')');
            }
            if (processingSet.mustBeEaten())
                message.append(", eaten");
            // Built-in keys crowd out the ones actually typed, so only trace shows them.
            Set<Key> pressedKeys = logger.isTraceEnabled() ?
                    currentlyPressedComboKeys :
                    currentlyPressedComboKeys.stream()
                                             .filter(key -> !builtInVirtualKeys.contains(key))
                                             .collect(Collectors.toSet());
            if (!pressedKeys.isEmpty())
                message.append(", pressed ").append(keyRedactor.keys(pressedKeys));
            if (logger.isTraceEnabled())
                message.append(", buffered ")
                       .append(keyRedactor.comboPreparation(comboPreparation));
            else if (!comboPreparation.events().isEmpty())
                message.append(", buffered ")
                       .append(keyRedactor.comboPreparation(comboPreparation).events());
            appendCombos(message, "matching", processingByCombo.entrySet().stream()
                                                               .filter(e -> e.getValue()
                                                                             .isPartOfComboSequence())
                                                               .map(Map.Entry::getKey)
                                                               .toList(), beforeCommandsMode);
            // Includes commands deferred from an earlier event.
            if (!commandsToRun.isEmpty())
                message.append(" -> ").append(summarizeCommands(commandsToRun));
            if (processKeyEventDurationMs >= SLOW_KEY_EVENT_MS) {
                long totalMatchMs = (long) (totalMatchNanos / 1e6);
                long preMatchMs = (long) (totalPreMatchNanos / 1e6);
                long postMatchMs = (long) (totalPostMatchNanos / 1e6);
                message.append(", ran in ").append(processKeyEventDurationMs)
                       .append("ms(combosTested=").append(matchCallCount)
                       .append('/')
                       .append(beforeCommandsMode.comboMap().commandsByCombo().size())
                       .append(" loop=").append(loopMs)
                       .append(" preMatch=").append(preMatchMs)
                       .append(" match=").append(totalMatchMs)
                       .append(" postMatch=").append(postMatchMs)
                       .append(" deduplicate=").append(deduplicateMs)
                       .append(')');
            }
            logger.debug(message.toString());
        }
        if (!comboAndCommandsToRun.isEmpty()) {
            // Add completed combo keys before running commands so that if a
            // SwitchMode command triggers modeChanged -> refreshPreconditionOnlyMutations,
            // the completed combo keys are available for precondition checks.
            for (ComboAndCommands comboAndCommands : comboAndCommandsToRun) {
                addCurrentlyPressedCompletedComboKeys(comboAndCommands.combo,
                        currentlyPressedKeys, comboAndCommands.match);
            }
        }
        return new PassMatch(processingSet, completeCombosCommandsToRun);
    }

    private void runCommands(PassMatch passMatch, KeyEvent event) {
        long beforeRunCommandsNanos = System.nanoTime();
        lastPassSwitchedMode = runCommands(passMatch.completeCombosCommandsToRun(),
                event != null, event != null ? event : lastKeyEvent);
        long runCommandsMs = (long) ((System.nanoTime() - beforeRunCommandsNanos) / 1e6);
        if (runCommandsMs >= SLOW_COMMANDS_MS && logger.isDebugEnabled())
            logger.debug("Ran commands in " + runCommandsMs + "ms");
    }


    /** Returns false when the command fails. */
    public boolean runMacroCommand(Command command, KeyEvent comboCompletingKeyEvent, Instant time) {
        return clock.getAt(time, () -> !hintManager.commandsFail(() -> {
            if (runCommands(List.of(command), false, comboCompletingKeyEvent))
                runLeavingModeCombos();
        }));
    }

    /** Returns whether one of these commands switched the mode. A switch by a macro that they
     *  start does not count. */
    boolean runCommands(List<Command> newCommands, boolean ofKeyEvent,
                        KeyEvent comboCompletingKeyEvent) {
        List<Command> commands = new ArrayList<>(deferredCommands);
        deferredCommands.clear();
        int deferredCommandCount = commands.size();
        commands.addAll(newCommands);
        if (commands.isEmpty())
            return false;
        boolean switchedMode = false;
        // A key that selects and writes selects if it continues a label, else it only writes.
        if (ofKeyEvent && commands.stream().anyMatch(Command.SelectHintKey.class::isInstance) &&
            commands.stream().anyMatch(Command.WriteField.class::isInstance)) {
            if (hintManager.labelContinuesWith(comboCompletingKeyEvent) &&
                !lastPressFollowedDeadKey)
                commands.removeIf(Command.WriteField.class::isInstance);
            else
                commands.subList(deferredCommandCount, commands.size())
                        .removeIf(command -> !(command instanceof Command.WriteField));
        }
        // Run hint selection/deselection commands first, before variable and
        // mutation commands. If a hint command supersedes the other commands of
        // its key event, skip them: the commands deferred from earlier events run.
        for (int i = 0; i < commands.size(); i++) {
            Command command = commands.get(i);
            if (command instanceof Command.SelectHintKey ||
                command instanceof Command.DeselectHintKey ||
                command instanceof Command.DeselectAllHintKeys) {
                notifyPendingMutatedMode();
                commandRunner.run(command, comboCompletingKeyEvent, multiplier());
                commands.remove(i);
                i--;
                if (hintManager.pollLastHintCommandSupercedesOtherCommands() && ofKeyEvent) {
                    List<Command> supersededCommands =
                            commands.subList(deferredCommandCount, commands.size());
                    if (!supersededCommands.isEmpty() && logger.isDebugEnabled())
                        logger.debug("Ignoring commands (superseded by hint command): " +
                                     summarizeCommands(supersededCommands));
                    supersededCommands.clear();
                }
            }
        }
        for (Command command : commands)
            if (command instanceof Command.SetCopyDestinationTo ||
                command instanceof Command.SetPasteSourceTo)
                commandRunner.run(command, comboCompletingKeyEvent, multiplier());
        commands.removeIf(command -> command instanceof Command.SetCopyDestinationTo ||
                                     command instanceof Command.SetPasteSourceTo);
        if (commands.stream().anyMatch(Command.ClearMultiplier.class::isInstance))
            multiplierNumbers.clear();
        // Before the other commands: a key can write and then go to a match of the new text.
        boolean fieldCommandTakesMultiplier = false;
        for (Command command : commands) {
            if (command instanceof Command.FieldCommand)
                notifyPendingMutatedMode();
            if (command instanceof Command.WriteField) {
                if (comboCompletingKeyEvent != null && comboCompletingKeyEvent.typedText() != null)
                    hintManager.writeField(comboCompletingKeyEvent.typedText());
            }
            else if (command instanceof Command.FieldCommand) {
                commandRunner.run(command, comboCompletingKeyEvent, multiplier());
                fieldCommandTakesMultiplier |= CommandRunner.takesMultiplier(command);
            }
        }
        commands.removeIf(Command.FieldCommand.class::isInstance);
        if (commands.stream().anyMatch(Command.WriteMultiplier.class::isInstance))
            writeMultiplier(comboCompletingKeyEvent);
        else if (ofKeyEvent && !virtualKeys.contains(comboCompletingKeyEvent.key()) &&
                 !newCommands.stream().allMatch(Command.Noop.class::isInstance))
            multiplierNumberEnded = true;
        updateMultiplyingKey();
        int multiplier = multiplier();
        boolean takesMultiplier = fieldCommandTakesMultiplier ||
                                  commands.stream().anyMatch(command ->
                                          takesMultiplier(command, comboCompletingKeyEvent));
        // Batch all mutations so the mode is rebuilt only once.
        boolean anyMutation = false;
        boolean anyStateChange = false;
        // Process ResetVariables before Set/UnsetVariable so that
        // reset-variables + set-variable on the same combo resets first, then sets.
        for (Command command : commands) {
            if (command instanceof Command.ResetVariables) {
                // Back to the values the variables start with, not to nothing: a variable.<name>=true
                // is a configured value, not runtime state.
                anyStateChange |= activeVariables.removeIf(
                        variableName -> !initiallySetVariables.contains(variableName));
                anyStateChange |= activeVariables.addAll(initiallySetVariables);
            }
        }
        for (Command command : commands) {
            if (command instanceof Command.MutateMode mutateMode) {
                activeMutations.put(mutateMode.propertyPath(),
                        new ActiveModeMutation(mutateMode.newPropertyValue(),
                                mutateMode.combo()));
                anyMutation = true;
            }
            else if (command instanceof Command.SetVariable setVariable) {
                anyStateChange |= activeVariables.add(setVariable.variableName());
            }
            else if (command instanceof Command.UnsetVariable unsetVariable) {
                anyStateChange |= activeVariables.remove(unsetVariable.variableName());
            }
            else if (command instanceof Command.StartAnimation(String animationName)) {
                anyStateChange |=
                        currentlyPressedComboKeys.add(new Key(animationName, null, null));
                commandRunner.run(command, comboCompletingKeyEvent, multiplier);
            }
            else if (command instanceof Command.StopAnimation) {
                commandRunner.run(command, comboCompletingKeyEvent, multiplier);
            }
        }
        commands.removeIf(c -> c instanceof Command.SetVariable ||
                               c instanceof Command.UnsetVariable ||
                               c instanceof Command.ResetVariables ||
                               c instanceof Command.StartAnimation ||
                               c instanceof Command.StopAnimation);
        if (anyMutation) {
            commands.removeIf(Command.MutateMode.class::isInstance);
            Mode previousMutatedMode = mutatedMode;
            long t0 = System.nanoTime();
            rebuildMutatedMode();
            long t1 = System.nanoTime();
            boolean modeChanged = !mutatedMode.equals(previousMutatedMode);
            long t2 = System.nanoTime();
            if (modeChanged)
                notifyMutatedMode(previousMutatedMode);
            long t3 = System.nanoTime();
            long rebuildMs = (t1 - t0) / 1_000_000;
            long equalsMs = (t2 - t1) / 1_000_000;
            long notifyMs = (t3 - t2) / 1_000_000;
            if (rebuildMs > 0 || equalsMs > 0 || notifyMs > 0)
                logger.trace("Mutation: rebuild=" + rebuildMs + "ms, equals=" + equalsMs + "ms, notify=" + notifyMs + "ms, changed=" + modeChanged);
        }
        if (anyStateChange)
            refreshPreconditionOnlyMutations();
        while (!commands.isEmpty() && !mustDefer(commands.getFirst())) {
            Command command = commands.removeFirst();
            long commandBefore = System.nanoTime();
            Mode modeBeforeCommand = baseMode;
            if (needsPendingMode(command))
                notifyPendingMutatedMode();
            commandRunner.run(command, comboCompletingKeyEvent,
                    playsOnceWithoutMultiplier(command, comboCompletingKeyEvent) ? 0 :
                            multiplier);
            switchedMode |= command instanceof Command.SwitchMode && baseMode != modeBeforeCommand;
            long commandMs = (System.nanoTime() - commandBefore) / 1_000_000;
            if (commandMs > 1)
                logger.trace("Slow command: " + commandMs + "ms for " + command);
        }
        if (takesMultiplier && commands.stream().noneMatch(command ->
                takesMultiplier(command, comboCompletingKeyEvent))) {
            multiplierNumbers.clear();
            updateMultiplyingKey();
        }
        deferredCommands.addAll(commands);
        return switchedMode;
    }

    private boolean takesMultiplier(Command command, KeyEvent comboCompletingKeyEvent) {
        return CommandRunner.takesMultiplier(command) &&
               !playsOnceWithoutMultiplier(command, comboCompletingKeyEvent);
    }

    private boolean playsOnceWithoutMultiplier(Command command,
                                               KeyEvent comboCompletingKeyEvent) {
        return command instanceof Command.MacroCommand macroCommand &&
               macroCommand.macro().moves().allMatch(CommandMacroMove.class::isInstance) &&
               comboCompletingKeyEvent != null &&
               virtualKeys.contains(comboCompletingKeyEvent.key());
    }

    private void updateMultiplyingKey() {
        setVirtualKeyPressed(BuiltInVirtualKey.IS_MULTIPLYING, !multiplierNumbers.isEmpty());
    }

    private void writeMultiplier(KeyEvent comboCompletingKeyEvent) {
        List<Key> multiplierKeys = mutatedMode.multiplierKeys();
        int keyIndex = multiplierKeys.indexOf(comboCompletingKeyEvent.key());
        if (keyIndex < 0 && comboCompletingKeyEvent.modifiedTypedKey() != null)
            keyIndex = multiplierKeys.indexOf(comboCompletingKeyEvent.modifiedTypedKey());
        if (keyIndex < 0)
            return;
        boolean startsNumber = multiplierNumbers.isEmpty() || multiplierNumberEnded;
        List<Integer> earlierNumbers = startsNumber ? multiplierNumbers :
                multiplierNumbers.subList(0, multiplierNumbers.size() - 1);
        long number = (startsNumber ? 0 : multiplierNumbers.getLast() * 10L) + keyIndex % 10;
        if (number == 0 || number * product(earlierNumbers) > Integer.MAX_VALUE)
            return;
        if (!startsNumber)
            multiplierNumbers.removeLast();
        multiplierNumbers.add((int) number);
        multiplierNumberEnded = false;
    }

    public boolean commandsDeferred() {
        return !deferredCommands.isEmpty();
    }

    private boolean mustDefer(Command command) {
        return commandRunner.mouseJumping() && mustWaitForJump(command) || mustWaitForOs(command);
    }

    /**
     * The app can get a mouse event, and a scan can read the screen, before the keys sent
     * earlier. A release soon after a press can lose the click: a press releases the other
     * buttons, and stop.commands releases them all.
     */
    public boolean mustWaitForOs(Command command) {
        return (command instanceof Command.MouseCommand || command instanceof Command.Scan) &&
               keyboard.keyEventsForOsPending() ||
               (command instanceof Command.ButtonCommand ||
                command instanceof Command.StopCommands) && mouse.buttonPressedTooRecently();
    }

    /**
     * A command that changes only the state of mousemaster does not wait: a position history reads
     * the target, which is already the end of the jump.
     */
    private static boolean mustWaitForJump(Command command) {
        if (command instanceof Command.MacroCommand macroCommand)
            return macroCommand.macro().sendsToOs();
        return !(command instanceof Command.Noop ||
                 command instanceof Command.SwitchMode ||
                 command instanceof Command.StopCombos ||
                 command instanceof Command.SavePosition ||
                 command instanceof Command.SaveHints ||
                 command instanceof Command.SaveRange ||
                 command instanceof Command.SaveMatchLines ||
                 command instanceof Command.SaveNoMatchLines ||
                 command instanceof Command.UnsavePosition ||
                 command instanceof Command.ToggleSavePosition ||
                 command instanceof Command.ClearPositionHistory ||
                 command instanceof Command.NudgeHotspotsUp ||
                 command instanceof Command.NudgeHotspotsDown ||
                 command instanceof Command.NudgeHotspotsLeft ||
                 command instanceof Command.NudgeHotspotsRight ||
                 command instanceof Command.StartMoveHotspotsUp ||
                 command instanceof Command.StartMoveHotspotsDown ||
                 command instanceof Command.StartMoveHotspotsLeft ||
                 command instanceof Command.StartMoveHotspotsRight ||
                 command instanceof Command.StopMoveHotspotsUp ||
                 command instanceof Command.StopMoveHotspotsDown ||
                 command instanceof Command.StopMoveHotspotsLeft ||
                 command instanceof Command.StopMoveHotspotsRight);
    }

    private boolean comboPreconditionSatisfied(Combo combo, Set<Key> currentlyPressedKeys,
                                               ComboSequenceMatch match) {
        // If the combo has no explicit pressed precondition, we ignore the
        // currently pressed keys: the combo fires regardless of what's held.
        // Only combos with an explicit _{...} precondition check pressed keys.
        return (combo.precondition().keyPrecondition().pressedKeyPrecondition().isEmpty() ||
                findSatisfiedPressedPreconditionKeys(combo, currentlyPressedKeys,
                        currentlyPressedCompletedComboKeys, match.matchedKeyMoves(),
                        match.absorbedPressedKeys()) != null) &&
               comboUnpressedPreconditionSatisfied(combo, currentlyPressedComboKeys,
                       match.matchedKeyMoves()) &&
               combo.precondition().variablePrecondition().satisfiedBy(activeVariables);
    }

    private Set<Key> findSatisfiedPressedPreconditionKeys(Combo combo,
                                                       Set<Key> currentlyPressedKeys,
                                                       Set<Key> currentlyPressedCompletedComboKeys,
                                                       List<ResolvedKeyComboMove> matchedKeyMoves,
                                                       Set<Key> absorbedPressedKeys) {
        if (!combo.precondition().variablePrecondition().satisfiedBy(activeVariables))
            return null;
        PressedKeyPrecondition precondition = combo.precondition()
                                                   .keyPrecondition()
                                                   .pressedKeyPrecondition();
        // If the combo has a leading wait, keys ignored by that wait
        // could have been pressed before the combo started. Remove them
        // from candidates since they are unrelated to this combo, unless
        // the precondition names them.
        WaitComboMove leadingWait = null;
        if (!combo.sequence().isEmpty() &&
            combo.sequence().moveSets().getFirst() instanceof WaitMoveSet leadingWaitMoveSet)
            leadingWait = leadingWaitMoveSet.waitMove();
        // If the combo has a trailing wait, keys ignored by that wait
        // could have been pressed during the wait period. Remove them
        // from candidates since they are unrelated to this combo, unless
        // the precondition names them.
        WaitComboMove trailingWait = null;
        if (!combo.sequence().isEmpty() &&
            combo.sequence().moveSets().getLast() instanceof WaitMoveSet trailingWaitMoveSet)
            trailingWait = trailingWaitMoveSet.waitMove();
        boolean modeSwitchCombo = combo.sequence().isPressOf(BuiltInVirtualKey.IS_ENTERING_MODE) ||
                                  combo.sequence().isPressOf(BuiltInVirtualKey.IS_LEAVING_MODE);
        Set<Key> typingModifierKeys = typingModifierKeys(matchedKeyMoves);
        List<PressedKeyGroup> groups = precondition.groups();
        if (groups.isEmpty())
            groups = List.of(new PressedKeyGroup(List.of()));
        for (PressedKeyGroup group : groups) {
            Set<Key> allGroupKeys = group.allKeys();
            // Start with currently pressed keys.
            Set<Key> candidatePressedPreconditionKeys = new HashSet<>(currentlyPressedKeys);
            // Remove keys that were absorbed by a wait (pressed during the wait, not before).
            candidatePressedPreconditionKeys.removeAll(absorbedPressedKeys);
            if (leadingWait != null)
                removeIgnoredPressedKeys(leadingWait, candidatePressedPreconditionKeys,
                        allGroupKeys);
            if (trailingWait != null)
                removeIgnoredPressedKeys(trailingWait, candidatePressedPreconditionKeys,
                        allGroupKeys);
            // A combo of a mode switch has no key event: a key still held at the switch and not
            // listed in the braces of the precondition does not make the precondition false.
            if (modeSwitchCombo)
                candidatePressedPreconditionKeys.retainAll(allGroupKeys);
            // Remove completed combo keys that are NOT in allGroupKeys.
            for (Key completedKey : currentlyPressedCompletedComboKeys) {
                if (!allGroupKeys.contains(completedKey))
                    candidatePressedPreconditionKeys.remove(completedKey);
            }
            // A pressed virtual key is not a key the user is pressing, and a pressed modifier
            // key can type a key of the sequence, so they count as pressed only if the
            // precondition lists them. A modifier key that types the key of a matched move never
            // counts as pressed.
            candidatePressedPreconditionKeys.removeIf(
                    candidateKey -> typingModifierKeys.contains(candidateKey) ||
                                    (virtualKeys.contains(candidateKey) ||
                                     combo.sequence().modifierKeys().contains(candidateKey)) &&
                                    !allGroupKeys.contains(candidateKey));
            // Reverse-apply matched key moves: remove pressed keys, add released keys.
            for (int i = matchedKeyMoves.size() - 1; i >= 0; i--) {
                ResolvedKeyComboMove move = matchedKeyMoves.get(i);
                if (move.isPress())
                    candidatePressedPreconditionKeys.remove(move.eventKey());
                else if (allGroupKeys.contains(move.eventKey()))
                    // Only add back keys that are precondition keys to avoid polluting
                    // candidates with non-precondition keys.
                    candidatePressedPreconditionKeys.add(move.eventKey());
            }
            // Remove keys that could match press moves (required or optional)
            // in the combo's sequence. These keys are "explained" by the combo
            // even if not yet matched (e.g. partial match of a multi-move MoveSet).
            // For fully matched moves, the reverse-apply step above already removed
            // them, so this is redundant but harmless for those.
            // Skip negated moves: a negated move like #!alias matches any key NOT
            // in the alias. Its actual resolved key is already handled by
            // reverse-apply above. Checking the unresolved negated pattern here
            // would incorrectly remove unrelated precondition keys.
            candidatePressedPreconditionKeys.removeIf(candidateKey ->
                    combo.sequence().moveSets().stream()
                            .filter(ms -> ms instanceof KeyMoveSet)
                            .map(ms -> (KeyMoveSet) ms)
                            .anyMatch(kms ->
                                    kms.requiredMoves().stream()
                                            .anyMatch(move -> !move.negated() && (move.isPress() || move.isTap()) &&
                                                      optionalMoveMatchesKey(move, candidateKey)) ||
                                    kms.optionalMoves().stream()
                                            .anyMatch(move -> !move.negated() && (move.isPress() || move.isTap()) &&
                                                      optionalMoveMatchesKey(move, candidateKey))));
            if (group.satisfiedBy(typedCandidatePressedPreconditionKeys(
                    candidatePressedPreconditionKeys, allGroupKeys)))
                return candidatePressedPreconditionKeys;
        }
        return null;
    }

    /**
     * A candidate pressed precondition key that typed a key of the group is that key, and the
     * modifier keys that typed it count only where the group names them: on us-qwerty,
     * leftshift and / pressed after it are questionmark for _{questionmark}.
     */
    private Set<Key> typedCandidatePressedPreconditionKeys(
            Set<Key> candidatePressedPreconditionKeys, Set<Key> allGroupKeys) {
        Set<Key> keys = new HashSet<>(candidatePressedPreconditionKeys);
        for (Key candidateKey : candidatePressedPreconditionKeys) {
            Key modifiedTypedKey = modifiedTypedKeyByModifiedKey.get(candidateKey);
            if (modifiedTypedKey == null || !allGroupKeys.contains(modifiedTypedKey))
                continue;
            keys.remove(candidateKey);
            keys.add(modifiedTypedKey);
            ModifiedKeyPress modifiedKeyPress =
                    activeKeyboardLayout.modifiedKeyPressFromTypedKey(modifiedTypedKey);
            if (modifiedKeyPress == null)
                continue;
            for (Set<Key> modifierKeySet : modifiedKeyPress.modifierKeySets())
                for (Key modifierKey : modifierKeySet)
                    if (!allGroupKeys.contains(modifierKey))
                        keys.remove(modifierKey);
        }
        return keys;
    }

    /**
     * Whether the key is pressed, or a pressed key typed it with a modifier: questionmark while
     * / pressed after a shift is, on us-qwerty.
     */
    private boolean isPressedOrModifiedTyped(Key key, Set<Key> pressedKeys) {
        if (pressedKeys.contains(key))
            return true;
        for (Key pressedKey : pressedKeys)
            if (key.equals(modifiedTypedKeyByModifiedKey.get(pressedKey)))
                return true;
        return false;
    }

    /**
     * The modifier keys that type the keys of the matched moves: leftshift and rightshift for the
     * period of +. on fr-azerty.
     */
    private Set<Key> typingModifierKeys(List<ResolvedKeyComboMove> matchedKeyMoves) {
        Set<Key> modifierKeys = new HashSet<>();
        for (ResolvedKeyComboMove matchedKeyMove : matchedKeyMoves) {
            ModifiedKeyPress modifiedKeyPress =
                    activeKeyboardLayout.modifiedKeyPressFromTypedKey(matchedKeyMove.moveKey());
            if (modifiedKeyPress != null)
                modifiedKeyPress.modifierKeySets().forEach(modifierKeys::addAll);
        }
        return modifierKeys;
    }

    private boolean comboUnpressedPreconditionSatisfied(Combo combo,
                                                        Set<Key> currentlyPressedComboKeys,
                                                        List<ResolvedKeyComboMove> matchedKeyMoves) {
        Set<Key> typingModifierKeys = typingModifierKeys(matchedKeyMoves);
        for (Key unpressedPreconditionKey : combo.precondition()
                                                 .keyPrecondition()
                                                 .unpressedKeySet()) {
            if (!typingModifierKeys.contains(unpressedPreconditionKey) &&
                isPressedOrModifiedTyped(unpressedPreconditionKey, currentlyPressedComboKeys) &&
                !combo.keysPressedAfterMoves(Set.of(),
                        matchedKeyMoves).contains(unpressedPreconditionKey))
                return false;
        }
        return true;
    }

    private void addCurrentlyPressedCompletedComboKeys(Combo combo,
                                                       Set<Key> currentlyPressedKeys,
                                                       ComboSequenceMatch match) {
        Set<Key> satisfiedPressPreconditionKeys;
        if (combo.precondition().keyPrecondition().pressedKeyPrecondition().isEmpty()) {
            satisfiedPressPreconditionKeys = currentlyPressedKeys;
        }
        else {
            satisfiedPressPreconditionKeys =
                    findSatisfiedPressedPreconditionKeys(combo, currentlyPressedKeys,
                            currentlyPressedCompletedComboKeys,
                            match.matchedKeyMoves(), match.absorbedPressedKeys());
            if (satisfiedPressPreconditionKeys == null)
                throw new IllegalStateException();
        }
        Set<Key> keys =
                combo.keysPressedAfterMoves(
                        satisfiedPressPreconditionKeys,
                        match.matchedKeyMoves());
        // logger.info("Combo completed, pressed keys: " + keys);
        currentlyPressedCompletedComboKeys.addAll(keys);
    }

    private enum CommandOrder {
        RUN_FIRST,
        RUN_LAST;
    }

    private static void appendCombos(StringBuilder message, String label, List<Combo> combos,
                                     Mode mode) {
        if (combos.isEmpty())
            return;
        String modePrefix = mode.name() + ".";
        message.append(", ").append(label).append(" [");
        for (Combo combo : combos) {
            if (combo != combos.getFirst())
                message.append(", ");
            String comboString = logger.isTraceEnabled() ? combo.toString() : combo.label();
            message.append(comboString.startsWith(modePrefix) ?
                    comboString.substring(modePrefix.length()) : comboString);
        }
        message.append(']');
    }

    private static String summarizeCommands(List<Command> commands) {
        List<String> parts = new ArrayList<>();
        Map<String, int[]> mutationCounts = new LinkedHashMap<>();
        for (Command command : commands) {
            if (command instanceof Command.MutateMode mutateMode) {
                List<String> fieldNames = mutateMode.propertyPath().fieldNames();
                String lastField = fieldNames.getLast();
                String key = lastField + "=" + mutateMode.newPropertyValue();
                mutationCounts.computeIfAbsent(key, k -> new int[1])[0]++;
            }
            else {
                parts.add(command.toString());
            }
        }
        for (Map.Entry<String, int[]> entry : mutationCounts.entrySet()) {
            int count = entry.getValue()[0];
            parts.add("MutateMode[" + entry.getKey() +
                       (count > 1 ? " x" + count : "") + "]");
        }
        return String.join(", ", parts);
    }

    /** A mode switch, and a command of the overlay or the mouse, need the latest mode. */
    private static boolean needsPendingMode(Command command) {
        return !(command instanceof Command.MacroCommand ||
                 command instanceof Command.StopCombos ||
                 command instanceof Command.StopMacros ||
                 command instanceof Command.StopCommands ||
                 command instanceof Command.Noop ||
                 command instanceof Command.Exit ||
                 command instanceof Command.Restart);
    }

    private static CommandOrder commandOrder(Command command) {
        // Run StopCombos and SwitchMode last so the while loop
        // in runCommands processes other commands first.
        return switch (command) {
            case Command.StopCombos c -> CommandOrder.RUN_LAST;
            case Command.SwitchMode c -> CommandOrder.RUN_LAST;
            default -> CommandOrder.RUN_FIRST;
        };
    }

    /**
     * Assuming the following configuration:
     * - +up: start move up
     * - -up|+up -up +up: stop move up
     * - +up -up +up: start wheel up
     * When up is pressed, the move starts. Then, when up is released then pressed,
     * the wheel starts.
     * The 3 combos are completed, but we ultimately want the move to stop,
     * i.e. the stop move command (+up -up +up) should be run after the
     * start move command (+up).
     * Longest combos "have the last word".
     * Also deduplicate commands: if start-move-up is +up|#rightctrl +up: holding rightctrl
     * then up should not trigger two commands.
     * - Move the Switch commands last: useful for saving a mouse position then switching to position-history mode
     */
    private List<Command> longestComboCommandsLastAndDeduplicate(List<ComboAndCommands> commandsToRun) {
        // Resolve macro aliases before deduplication: each macro command's
        // aliases are resolved using the alias bindings from its combo match.
        attachAliasResolutions(commandsToRun);
        return commandsToRun.stream()
                            .sorted(Comparator.comparingInt(
                                    cac -> cac.match.matchedKeyMoves().size()))
                            .map(ComboAndCommands::commands)
                            .flatMap(Collection::stream)
                            .distinct()
                            .sorted(Comparator.comparing(ComboWatcher::commandOrder))
                            .toList();
    }

    private void attachAliasResolutions(List<ComboAndCommands> comboAndCommandsList) {
        for (int i = 0; i < comboAndCommandsList.size(); i++) {
            ComboAndCommands cac = comboAndCommandsList.get(i);
            AliasResolution resolution = cac.match.aliasResolution();
            List<Command> resolvedCommands = new ArrayList<>();
            boolean changed = false;
            for (Command command : cac.commands) {
                if (command instanceof Command.MacroCommand(Macro macro, var __)) {
                    // Resolve only aliases used in the macro output,
                    // so that combos with different input aliases but identical
                    // resolved output are deduplicated.
                    Set<String> usedAliases = macro.outputAliasNames();
                    Map<String, Key> outputNegatedMap = new HashMap<>();
                    Map<String, List<Key>> outputAliasMap = new HashMap<>();
                    for (String aliasName : usedAliases) {
                        List<Key> allKeys = macro.outputAliasAllKeys().get(aliasName);
                        // Pressed keys first, then combo-resolved keys.
                        Set<Key> merged = new LinkedHashSet<>();
                        if (allKeys != null) {
                            for (Key k : allKeys) {
                                if (currentlyPressedComboKeys.contains(k))
                                    merged.add(k);
                            }
                        }
                        List<Key> comboKeys = resolution.keysByAlias().get(aliasName);
                        if (comboKeys != null)
                            merged.addAll(comboKeys);
                        if (!merged.isEmpty())
                            outputAliasMap.put(aliasName, List.copyOf(merged));
                        else if (allKeys != null)
                            outputAliasMap.put(aliasName, allKeys);
                    }
                    for (String name : macro.outputNegatedNames()) {
                        Key key = resolution.negatedKeyByName().get(name);
                        if (key != null)
                            outputNegatedMap.put(name, key);
                    }
                    AliasResolution outputResolution = new AliasResolution(
                            outputNegatedMap, outputAliasMap);
                    resolvedCommands.add(new Command.MacroCommand(macro, outputResolution));
                    changed = true;
                }
                else if (command instanceof Command.MutateMode mutateMode &&
                         mutateMode.newPropertyValue() instanceof UnresolvedAliasComboPropertyValue unresolved) {
                    resolvedCommands.add(new Command.MutateMode(
                            mutateMode.modeName(), mutateMode.propertyPath(),
                            unresolved.resolve(resolution), mutateMode.combo(),
                            mutateMode.branchIndex()));
                    changed = true;
                }
                else {
                    resolvedCommands.add(command);
                }
            }
            if (changed) {
                comboAndCommandsList.set(i,
                        new ComboAndCommands(cac.combo, resolvedCommands, cac.match));
            }
        }
    }

    /**
     * Remove leading wait entries except those whose wait move ignores this event.
     * Bare wait combos like #{*}-2000 should not have their timer reset by
     * events they explicitly ignore.
     */
    private void clearLeadingWaitBeginTimesExceptIgnored(KeyEvent event) {
        leadingWaitBeginTimeByCombo.entrySet().removeIf(e -> {
            WaitComboMove waitMove =
                    ((WaitMoveSet) e.getKey().sequence().moveSets().getFirst()).waitMove();
            return !waitMove.matchesEvent(event);
        });
    }

    public void stopCombos() {
        if (logger.isDebugEnabled()) {
            StringBuilder message = new StringBuilder("Breaking combos, buffered ");
            message.append(logger.isTraceEnabled() ?
                    keyRedactor.comboPreparation(comboPreparation) :
                    keyRedactor.comboPreparation(comboPreparation).events());
            appendCombos(message, "waiting for last move",
                    combosWaitingForLastMoveToComplete.stream()
                                                      .map(waiting -> waiting.comboAndCommands()
                                                                             .combo())
                                                      .toList(), baseMode);
            logger.debug(message.toString());
        }
        comboPreparation = ComboPreparation.empty();
        combosWaitingForLastMoveToComplete.clear();
        leadingWaitBeginTimeByCombo.clear();
        combosBlockedFromRerunningCommand.removeIf(combo -> !combo.sequence().allWaitMoveSets());
        lastEventTimeByKey.clear();
        lastPressEventTime = null;
        lastReleaseEventTime = null;
        lastProcessingSet = null;
    }

    public void reset() {
        stopCombos();
        // When a mode times out to a new mode, the currentlyPressedComboKeys should not be reset.
        currentlyPressedCompletedComboKeys.clear();
        // Virtual keys are kept: these resets reconcile with the physical keyboard, and a
        // virtual key has nothing there to reconcile with.
        currentlyPressedComboKeys.removeIf(key -> !virtualKeys.contains(key));
        modifiedTypedKeyByModifiedKey.clear();
        typedTextByKey.clear();
        currentlyPressedUnhandledKeys.clear();
        waitingDeadKeyTable = null;
        setVirtualKeyPressed(BuiltInVirtualKey.IS_COMPOSING, false);
    }

    public void reset(Key comboPreparationBreakerKey) {
        stopCombos();
        // KeyManager won't notify ComboWatcher of the release of the comboPreparationBreakerKey.
        currentlyPressedCompletedComboKeys.remove(comboPreparationBreakerKey);
        currentlyPressedComboKeys.remove(comboPreparationBreakerKey);
        modifiedTypedKeyByModifiedKey.remove(comboPreparationBreakerKey);
        typedTextByKey.remove(comboPreparationBreakerKey);
        currentlyPressedUnhandledKeys.remove(comboPreparationBreakerKey);
        refreshPreconditionOnlyMutations();
        notifyCombosRan();
    }

    public boolean isVirtualKey(Key key) {
        return virtualKeys.contains(key);
    }

    public boolean isCurrentModePressedPreconditionKey(Key key) {
        Key modifiedTypedKey = modifiedTypedKeyByModifiedKey.get(key);
        return currentModePressedPreconditionKeys.contains(key) ||
               modifiedTypedKey != null &&
               currentModePressedPreconditionKeys.contains(modifiedTypedKey);
    }

    public void modeChanged(Mode newMode) {
        App activeApp = activeAppFinder.activeApp();
        if (!entryCombosPending) {
            leavingMode = baseMode;
            modeSwitchTime = clock.now();
        }
        entryCombosPending = true;
        baseMode = newMode;
        activeMutations.entrySet().removeIf(entry -> !mutates(newMode, entry.getKey(),
                entry.getValue()));
        Mode previousMutatedMode = mutatedMode;
        rebuildMutatedMode();
        currentModePressedPreconditionKeys =
                pressedPreconditionKeysByModeName.getOrDefault(newMode.name(), Set.of());
        currentModeSequenceKeys = sequenceKeysByModeName.getOrDefault(newMode.name(), Set.of());
        currentModeComboKeys = comboKeysByModeName.getOrDefault(newMode.name(), Set.of());
        currentModeUnhandledKeyComboMap = unhandledKeyComboMapByModeName.getOrDefault(
                newMode.name(), new ComboMap(Map.of()));
        computePreconditionOnlyByPropertyPath();
        if (!refreshPreconditionOnlyMutations(activeApp))
            notifyMutatedMode(previousMutatedMode);
        leadingWaitBeginTimeByCombo.clear();
        // The preparation survives the mode change, so only the leading waits restart.
        combosBlockedFromRerunningCommand.removeIf(
                combo -> combo.sequence().allWaitMoveSets());
        lastEventTimeByKey.clear();
        lastPressEventTime = null;
        lastReleaseEventTime = null;
        if (modeJustTimedOut) {
            modeJustTimedOut = false;
            processKeyEventForCurrentMode(null, false, LogTrigger.MODE_TIMED_OUT, activeApp);
        }
    }

    /**
     * Returns the time of the last non-ignored key event, or fallback if none found.
     * For PressWaitComboMove, ignored events are presses, so the last non-ignored is lastReleaseEventTime.
     * For ReleaseWaitComboMove, ignored events are releases, so the last non-ignored is lastPressEventTime.
     */
    private Instant lastNonIgnoredEventTime(WaitComboMove waitMove, Instant fallback) {
        return switch (waitMove) {
            case WaitComboMove.KeyWaitComboMove kwm -> {
                Instant latest = null;
                for (Map.Entry<Key, Instant> entry : lastEventTimeByKey.entrySet()) {
                    if (!kwm.ignoredKeySet().contains(entry.getKey()) &&
                        (latest == null || entry.getValue().isAfter(latest)))
                        latest = entry.getValue();
                }
                yield latest != null ? latest : fallback;
            }
            case WaitComboMove.PressWaitComboMove ignored ->
                    lastReleaseEventTime != null ? lastReleaseEventTime : fallback;
            case WaitComboMove.ReleaseWaitComboMove ignored ->
                    lastPressEventTime != null ? lastPressEventTime : fallback;
        };
    }

    public void modeTimedOut() {
        addEndedWait(clock.now().minus(getMutatedMode().timeout().duration()));
        for (ModeListener listener : modeListeners)
            listener.modeTimedOut();
        modeJustTimedOut = true;
        stopCombos();
    }

    /**
     * Returns true if the given key press could match an optional press move in
     * the first KeyMoveSet of any combo in the current mode. This is used to
     * avoid clearing the preparation when a key is pressed that doesn't satisfy
     * any required move but could be an optional part of an any-order MoveSet.
     */
    private boolean keyPressCouldMatchOptionalMoveInFirstKeyMoveSet(KeyEvent event) {
        for (Combo combo : baseMode.comboMap().commandsByCombo().keySet()) {
            if (combo.sequence().isEmpty())
                continue;
            MoveSet firstMoveSet = combo.sequence().moveSets().getFirst();
            if (!(firstMoveSet instanceof KeyMoveSet keyMoveSet))
                continue;
            for (ComboMove.KeyComboMove optMove : keyMoveSet.optionalMoves()) {
                if ((optMove.isPress() || optMove.isTap()) &&
                    optionalMoveMatchesEvent(optMove, event))
                    return true;
            }
        }
        return false;
    }

    /**
     * Returns true if the given event could match an optional tap move in the
     * first KeyMoveSet of any combo (skipping leading WaitMoveSets).
     */
    private boolean keyEventCouldBePartOfOptionalTapInAnyCombo(KeyEvent event) {
        for (Combo combo : baseMode.comboMap().commandsByCombo().keySet()) {
            if (combo.sequence().isEmpty())
                continue;
            for (MoveSet moveSet : combo.sequence().moveSets()) {
                if (moveSet instanceof WaitMoveSet)
                    continue;
                if (moveSet instanceof KeyMoveSet keyMoveSet) {
                    for (ComboMove.KeyComboMove optMove : keyMoveSet.optionalMoves()) {
                        if (optMove.isTap() && optionalMoveMatchesEvent(optMove, event))
                            return true;
                    }
                    break; // Only check the first KeyMoveSet.
                }
            }
        }
        return false;
    }

    /**
     * Returns true if the given event is ignored by the first absorbing
     * KeyMoveSet in any combo of the current mode, or could match one of
     * its moves. This prevents the preparation from being cleared.
     */
    private boolean keyEventIgnoredByFirstKeyMoveSetInAnyCombo(KeyEvent event) {
        for (Combo combo : baseMode.comboMap().commandsByCombo().keySet()) {
            if (combo.sequence().isEmpty())
                continue;
            MoveSet first = combo.sequence().moveSets().getFirst();
            if (!(first instanceof KeyMoveSet kms) || !kms.canAbsorbEvents())
                continue;
            if (kms.waitMove().matchesEvent(event))
                return true;
            if (ComboPreparation.anyMoveCouldMatchEvent(kms, event, Map.of(), Map.of()))
                return true;
        }
        return false;
    }

    /**
     * Removes pressed keys from candidates based on the wait move type, keeping the group's keys.
     * KeyWaitComboMove: removes keys in the ignored key set.
     * PressWaitComboMove: all presses are ignored, so remove all candidates.
     * ReleaseWaitComboMove: only releases are ignored, pressed keys are fine.
     */
    private static void removeIgnoredPressedKeys(WaitComboMove waitMove, Set<Key> candidates,
                                                 Set<Key> groupKeys) {
        switch (waitMove) {
            case WaitComboMove.KeyWaitComboMove kwm ->
                candidates.removeIf(key -> kwm.ignoredKeySet().contains(key) &&
                                           !groupKeys.contains(key));
            case WaitComboMove.PressWaitComboMove ignored -> candidates.retainAll(groupKeys);
            case WaitComboMove.ReleaseWaitComboMove ignored -> {} // no-op
        }
    }

    private static boolean optionalMoveMatchesKey(ComboMove.KeyComboMove optMove, Key key) {
        boolean matches = optMove.keyOrAlias().matchesKey(key);
        return optMove.negated() ? !matches : matches;
    }

    private static boolean optionalMoveMatchesEvent(ComboMove.KeyComboMove optMove,
                                                    KeyEvent event) {
        boolean matches = optMove.keyOrAlias().matchedKey(event) != null;
        return optMove.negated() ? !matches : matches;
    }

    private void computePreconditionOnlyByPropertyPath() {
        preconditionOnlyByPropertyPath.clear();
        virtualKeysReferencedByPreconditionOnlyMutations.clear();
        virtualKeysReferencedByPreconditionOnlyNonMutationCombos.clear();
        for (Map.Entry<Combo, List<Command>> entry : baseMode.comboMap()
                                                                 .commandsByCombo()
                                                                 .entrySet()) {
            Combo combo = entry.getKey();
            boolean isPreconditionOnly = combo.sequence().isEmpty();
            boolean hasNonMutationCommand = false;
            for (Command command : entry.getValue()) {
                if (command instanceof Command.MutateMode mutateMode) {
                    preconditionOnlyByPropertyPath.merge(mutateMode.propertyPath(),
                            isPreconditionOnly,
                            (existing, newVal) -> existing && newVal);
                    if (isPreconditionOnly)
                        virtualKeysReferencedByPreconditionOnlyMutations
                                .addAll(virtualKeysReferencedBy(combo));
                }
                else
                    hasNonMutationCommand = true;
            }
            if (isPreconditionOnly && hasNonMutationCommand)
                virtualKeysReferencedByPreconditionOnlyNonMutationCombos
                        .addAll(virtualKeysReferencedBy(combo));
        }
    }

    private Set<Key> virtualKeysReferencedBy(Combo combo) {
        Set<Key> keys = new HashSet<>(combo.precondition()
                                           .keyPrecondition()
                                           .pressedKeyPrecondition()
                                           .allKeys());
        keys.addAll(combo.precondition().keyPrecondition().unpressedKeySet());
        keys.retainAll(virtualKeys);
        return keys;
    }

    /**
     * The keys held to type the typed keys of the precondition: leftshift and rightshift for
     * _{questionmark} on us-qwerty.
     */
    private Set<Key> preconditionModifierKeys(Combo combo) {
        Set<Key> keys = new HashSet<>(combo.precondition()
                                           .keyPrecondition()
                                           .pressedKeyPrecondition()
                                           .allKeys());
        keys.addAll(combo.precondition().keyPrecondition().unpressedKeySet());
        Set<Key> modifierKeys = new HashSet<>();
        for (Key key : keys) {
            ModifiedKeyPress modifiedKeyPress =
                    activeKeyboardLayout.modifiedKeyPressFromTypedKey(key);
            if (modifiedKeyPress != null)
                modifiedKeyPress.modifierKeySets().forEach(modifierKeys::addAll);
        }
        return modifierKeys;
    }


    private boolean refreshPreconditionOnlyMutations() {
        return refreshPreconditionOnlyMutations(activeAppFinder.activeApp());
    }

    private boolean refreshPreconditionOnlyMutations(App activeApp) {
        boolean activeMutationsChanged = false;
        // Revert unsatisfied precondition-only mutations.
        Iterator<Map.Entry<ModePropertyPath, ActiveModeMutation>> activeMutationIterator =
                activeMutations.entrySet().iterator();
        while (activeMutationIterator.hasNext()) {
            Map.Entry<ModePropertyPath, ActiveModeMutation> entry = activeMutationIterator.next();
            ModePropertyPath path = entry.getKey();
            if (!preconditionOnlyByPropertyPath.getOrDefault(path, false))
                continue;
            ActiveModeMutation mutation = entry.getValue();
            if (!isMutationComboPreconditionSatisfied(mutation.combo(), activeApp)) {
                activeMutationIterator.remove();
                activeMutationsChanged = true;
            }
        }
        // Activate newly satisfied precondition-only mutations.
        satisfiedMutateModeByPropertyPath.clear();
        for (Map.Entry<Combo, List<Command>> entry : baseMode.comboMap()
                                                             .commandsByCombo()
                                                             .entrySet()) {
            Combo combo = entry.getKey();
            if (!combo.sequence().isEmpty())
                continue;
            if (!isMutationComboPreconditionSatisfied(combo, activeApp))
                continue;
            for (Command command : entry.getValue()) {
                if (command instanceof Command.MutateMode mutateMode)
                    satisfiedMutateModeByPropertyPath.merge(mutateMode.propertyPath(),
                            mutateMode, (existing, newMutateMode) ->
                                    newMutateMode.branchIndex() > existing.branchIndex() ?
                                            newMutateMode : existing);
            }
        }
        for (Command.MutateMode mutateMode : satisfiedMutateModeByPropertyPath.values()) {
            ActiveModeMutation mutation =
                    new ActiveModeMutation(mutateMode.newPropertyValue(), mutateMode.combo());
            activeMutationsChanged |= !mutation.equals(
                    activeMutations.put(mutateMode.propertyPath(), mutation));
        }
        // The mutated mode is a function of the base mode and the active mutations,
        // and the base mode only changes through modeChanged, which rebuilds it.
        if (!activeMutationsChanged)
            return false;
        Mode previousMutatedMode = mutatedMode;
        rebuildMutatedMode();
        boolean notified = !mutatedMode.equals(previousMutatedMode);
        if (notified)
            notifyMutatedMode(previousMutatedMode);
        return notified;
    }

    private static boolean mutates(Mode mode, ModePropertyPath propertyPath,
                                   ActiveModeMutation mutation) {
        List<Command> commands = mode.comboMap().commandsByCombo().get(mutation.combo());
        return commands != null && commands.stream().anyMatch(
                command -> command instanceof Command.MutateMode mutateMode &&
                           mutateMode.propertyPath().equals(propertyPath) &&
                           mutateMode.newPropertyValue().equals(mutation.newPropertyValue()));
    }

    private boolean isMutationComboPreconditionSatisfied(Combo combo, App activeApp) {
        if (!combo.precondition().appPrecondition().satisfied(activeApp))
            return false;
        PressedKeyPrecondition pressedPrecondition =
                combo.precondition().keyPrecondition().pressedKeyPrecondition();
        if (!pressedPrecondition.isEmpty()) {
            // Unlike findSatisfiedPressedPreconditionKeys, we don't require
            // that all currently pressed keys belong to the group. Extra
            // keys from other combos are irrelevant for mutation reversion.
            // For each keySet in the group, at least one key must be pressed.
            boolean anySatisfied = pressedPrecondition.groups().stream()
                    .anyMatch(g -> g.keySets().stream()
                            .allMatch(keySet -> keySet.stream()
                                    .anyMatch(key -> isPressedOrModifiedTyped(key,
                                            currentlyPressedComboKeys))));
            if (!anySatisfied)
                return false;
        }
        if (!comboUnpressedPreconditionSatisfied(combo, currentlyPressedComboKeys,
                List.of()))
            return false;
        if (!combo.precondition().variablePrecondition().satisfiedBy(activeVariables))
            return false;
        return true;
    }

    private void rebuildMutatedMode() {
        Mode newMutatedMode = baseMode;
        Map<ModePropertyPath, Timeline> timelineByPropertyPath =
                new HashMap<>(baseMode.timelineByPropertyPath());
        Map<String, IndicatorLayerConfiguration> layerByName =
                new LinkedHashMap<>(baseMode.indicator().layerByName());
        for (Map.Entry<ModePropertyPath, ActiveModeMutation> entry : activeMutations.entrySet()) {
            ModePropertyPath propertyPath = entry.getKey();
            Object newPropertyValue = entry.getValue().newPropertyValue();
            List<String> fieldNames = propertyPath.fieldNames();
            if (newPropertyValue instanceof Timeline timeline)
                timelineByPropertyPath.put(propertyPath, timeline);
            else if (fieldNames.size() > 3 && fieldNames.getFirst().equals("indicator") &&
                     fieldNames.get(1).equals("layerByName"))
                layerByName.put(fieldNames.get(2),
                        (IndicatorLayerConfiguration) ModePropertyMutator.mutateModeProperty(
                                layerByName.get(fieldNames.get(2)),
                                fieldNames.subList(3, fieldNames.size()), newPropertyValue,
                                propertyPath.screenFilter()));
            else
                newMutatedMode = newMutatedMode.mutate(propertyPath, newPropertyValue);
        }
        newMutatedMode = (Mode) ModePropertyMutator.createWithField(newMutatedMode, "indicator",
                new IndicatorConfiguration(newMutatedMode.indicator().renderAsCursor(),
                        newMutatedMode.indicator().excludeFromCapture(), layerByName));
        mutatedMode = (Mode) ModePropertyMutator.createWithField(newMutatedMode,
                "timelineByPropertyPath", Map.copyOf(timelineByPropertyPath));
    }

    /**
     * The listeners get the mode once, when the macro ends.
     * Example: range-enabled is on while a key is pressed. A macro releases the key, then presses
     * it again. When the macro ends, range-enabled is on, as before. The listeners see no change.
     * Thus, when a change gives back the mode of the listeners, they first get the mode before
     * that change: range-enabled off.
     */
    private void notifyMutatedMode(Mode previousMutatedMode) {
        if (mutatedModeNotificationSuspensionCount == 0) {
            notifyModeListeners(mutatedMode);
            return;
        }
        if (mutatedModeNotificationPending && mutatedMode.equals(notifiedMutatedMode))
            notifyModeListeners(previousMutatedMode);
        mutatedModeNotificationPending = true;
    }

    private void notifyModeListeners(Mode mode) {
        notifiedMutatedMode = mode;
        for (ModeListener listener : modeListeners)
            listener.modeChanged(mode);
    }

    private void notifyCombosRan() {
        if (entryCombosPending || mutatedModeNotificationSuspensionCount > 0)
            return;
        for (ComboListener listener : comboListeners)
            listener.combosRan();
    }

    private boolean waitingForLastMove(Combo combo) {
        for (ComboWaitingForLastMoveToComplete waiting : combosWaitingForLastMoveToComplete)
            if (waiting.comboAndCommands.combo == combo && waiting.comboMode.equals(baseMode))
                return true;
        return false;
    }

     private static final class ComboWaitingForLastMoveToComplete {
         private final Mode comboMode;
         private final ComboAndCommands comboAndCommands;
         private final Instant waitBeginTime;
         /** Wall-clock time the last move's wait elapses, so the countdown is unaffected by
          *  how long update() went without running (a delta could predate this combo). */
         private final Instant deadline;

         private ComboWaitingForLastMoveToComplete(Mode baseMode,
                                                   ComboAndCommands comboAndCommands,
                                                   Instant waitBeginTime,
                                                   Duration waitDuration) {
             comboMode = baseMode;
             this.comboAndCommands = comboAndCommands;
             this.waitBeginTime = waitBeginTime;
             deadline = waitBeginTime.plus(waitDuration);
         }

         /** Returns the wait move if the last MoveSet is a wait, null otherwise. */
         WaitComboMove lastWaitMove() {
             MoveSet lastMoveSet = comboAndCommands.combo.sequence().moveSets().getLast();
             return lastMoveSet instanceof WaitMoveSet waitMoveSet ?
                     waitMoveSet.waitMove() : null;
         }

        public ComboAndCommands comboAndCommands() {
            return comboAndCommands;
        }

        @Override
        public String toString() {
            return comboAndCommands.combo.label() + " until " + deadline;
        }
    }

    private record ComboAndCommands(Combo combo, List<Command> commands,
                                    ComboSequenceMatch match) {
    }

}
