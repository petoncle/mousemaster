package mousemaster.macro;

import mousemaster.Clock;
import mousemaster.combo.ComboWatcher;
import mousemaster.hint.HintManager;
import mousemaster.hint.ScreenSettle;
import mousemaster.hint.WaitCapture;
import mousemaster.keyboard.BuiltInVirtualKey;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyEvent;
import mousemaster.keyboard.KeyEvent.PressKeyEvent;
import mousemaster.keyboard.KeyEvent.ReleaseKeyEvent;
import mousemaster.keyboard.KeyOrAlias;
import mousemaster.keyboard.KeyRedactor;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.keyboard.KeyboardManager;
import mousemaster.keyboard.ModifiedKeyPress;
import mousemaster.platform.KeyboardController;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

public class MacroPlayer {

    private static final Logger logger = LoggerFactory.getLogger(MacroPlayer.class);

    private final Clock clock;
    private final ComboWatcher comboWatcher;
    private final HintManager hintManager;
    private final KeyboardManager keyboardManager;
    private final KeyboardController keyboard;
    private final KeyRedactor keyRedactor;
    private final KeyboardLayout activeKeyboardLayout;
    private final List<SubmittedMacro> macrosWaitingToSendToOs = new ArrayList<>();
    private SubmittedMacro macroSendingToOs;
    private final List<SubmittedMacro> macrosSendingNothingToOs = new ArrayList<>();
    private int mousemasterKeyEventDepth;
    private SubmittedMacro macroOfRunningMove;
    private final Set<Macro> playingMacros = new HashSet<>();
    private final Set<Key> keysPressedByMacro = new HashSet<>();
    /**
     * Used to prevent keyReleasedNotEaten from removing a key that was just pressed
     * by a macro during the same event processing (e.g. capsword: user's -leftshift
     * completes combo which triggers macro +leftshift, then keyReleasedNotEaten is
     * called for the same -leftshift event: we must not remove leftshift from
     * keysPressedByMacro because the macro just pressed it).
     */
    private final Set<Key> keysPressedByMacroDuringCurrentTick = new HashSet<>();
    /**
     * Keys where the user physically released the key before the macro's
     * pending press for that key executed. When the macro later presses
     * such a key, it sends a tap (+key -key) instead of a hold (+key with repeat).
     */
    private final Set<Key> earlyReleasedKeys = new HashSet<>();
    /**
     * Keys that a macro has released to the OS since the user's not-eaten press.
     * osHasPress returns true for a key that the user holds and whose press the OS
     * got. But if a macro later released that key,
     * it is no longer pressed at the OS level. This set tracks such releases so
     * that a subsequent macro press is not incorrectly treated as a noop.
     */
    private final Set<Key> macroReleasedKeys = new HashSet<>();
    /**
     * Keys where the user physically released the key while the macro held it
     * and the macro was still in progress. The release is eaten (deferred) to
     * keep the key held for subsequent macro parallels. When the macro finishes,
     * these keys are released at the OS level.
     */
    private final Set<Key> deferredUserReleases = new HashSet<>();

    public MacroPlayer(Clock clock, ComboWatcher comboWatcher, HintManager hintManager,
                       KeyboardManager keyboardManager, KeyboardController keyboard,
                       KeyRedactor keyRedactor, KeyboardLayout activeKeyboardLayout) {
        this.clock = clock;
        this.comboWatcher = comboWatcher;
        this.hintManager = hintManager;
        this.keyboardManager = keyboardManager;
        this.keyboard = keyboard;
        this.keyRedactor = keyRedactor;
        this.activeKeyboardLayout = activeKeyboardLayout;
    }

    private static class SubmittedMacro {
        private final ResolvedMacro macro;
        private final KeyEvent comboCompletingKeyEvent;
        private int currentIndex = -1;
        private Instant waitEndTime;
        private Instant waitCheckTime;
        private List<ResolvedMacroMove> waitingMoves = List.of();
        private Instant waitingMovesTime;
        /** The commands of a key of the macro are deferred. */
        private boolean keyCommandsDeferred;
        /** How long those commands stopped the current wait. */
        private Duration keyCommandsPause = Duration.ZERO;
        /** The moves after a command wait for its scrolls and its scans to end. */
        private boolean waitingForCommands;
        private boolean waitingForOs;
        private final Set<Key> mousemasterPressedKeys = new HashSet<>();
        /** The OS gets them after the macro's moves to the OS. */
        private final List<KeyEvent> deferredKeyEventsForOs = new ArrayList<>();
        private WaitCapture firstSettleCapture;
        private ScreenSettle screenSettle;
        private final boolean firstPlayStartedByMacro;
        private final SubmittedMacro startedBy;

        private SubmittedMacro(ResolvedMacro macro, KeyEvent comboCompletingKeyEvent,
                               Instant waitEndTime, boolean firstPlayStartedByMacro,
                               SubmittedMacro startedBy) {
            this.macro = macro;
            this.comboCompletingKeyEvent = comboCompletingKeyEvent;
            this.waitEndTime = waitEndTime;
            waitCheckTime = waitEndTime;
            this.firstPlayStartedByMacro = firstPlayStartedByMacro;
            this.startedBy = startedBy;
        }

        public ResolvedMacroParallel currentParallel() {
            return macro.output().parallels().get(currentIndex);
        }

        private void startWait(Instant time) {
            waitEndTime = time.plus(currentParallel().maxDuration());
            waitCheckTime = time;
            keyCommandsPause = Duration.ZERO;
        }
    }

    /** Plays the moves before the first wait now: they can complete combos and run commands
     *  before this returns. A key of mousemaster waits for the end of the key event that
     *  submits the macro. */
    public void submit(ResolvedMacro macro, KeyEvent comboCompletingKeyEvent, int playCount) {
        // A macro that sends nothing to the OS does not wait for its turn and does not hold back
        // the others. Its plays follow one another. Pressing it again starts it over.
        // A macro that restarts itself plays again at the next update.
        comboWatcher.suspendMutatedModeNotification();
        // A macro that ends before the built-in keys refresh still presses ismacrorunning.
        comboWatcher.setVirtualKeyPressed(BuiltInVirtualKey.IS_MACRO_RUNNING, true);
        List<SubmittedMacro> plays = new ArrayList<>();
        for (int playIndex = 0; playIndex < playCount; playIndex++)
            plays.add(new SubmittedMacro(macro, comboCompletingKeyEvent, clock.now(),
                    mousemasterKeyEventDepth > 0 && playIndex == 0, macroOfRunningMove));
        if (!sendsToOs(macro)) {
            macrosSendingNothingToOs.removeIf(
                    submittedMacro -> submittedMacro.macro.macro().equals(macro.macro()));
            macrosSendingNothingToOs.addAll(plays);
            SubmittedMacro started = plays.getFirst();
            if (!playingMacros.contains(macro.macro()) && !playDueParallels(started, true))
                macrosSendingNothingToOs.remove(started);
        }
        else {
            macrosWaitingToSendToOs.addAll(plays);
            if (macroSendingToOs == null) {
                startNextMacro();
                playDueParallels(macroSendingToOs, false);
                // Its moves can stop it with stop.macros.
                endMacroSendingToOsIfDone();
            }
        }
        comboWatcher.resumeMutatedModeNotification();
    }

    private static boolean sendsToOs(ResolvedMacro macro) {
        return macro.output()
                    .parallels()
                    .stream()
                    .flatMap(parallel -> parallel.moves().stream())
                    .anyMatch(move -> move.destination() == MacroMoveDestination.OS);
    }

    private List<SubmittedMacro> startedMacrosSendingNothingToOs() {
        Set<Macro> macros = new HashSet<>();
        return macrosSendingNothingToOs.stream()
                                       .filter(submittedMacro -> macros.add(
                                               submittedMacro.macro.macro()))
                                       .toList();
    }

    private SubmittedMacro startNextPlay(SubmittedMacro play, Instant time) {
        for (SubmittedMacro submittedMacro : macrosSendingNothingToOs) {
            if (submittedMacro.macro.macro().equals(play.macro.macro())) {
                submittedMacro.waitEndTime = time;
                submittedMacro.waitCheckTime = time;
                return submittedMacro;
            }
        }
        return null;
    }

    private void startNextMacro() {
        if (macroSendingToOs != null || macrosWaitingToSendToOs.isEmpty())
            return;
        macroSendingToOs = macrosWaitingToSendToOs.removeFirst();
        macroSendingToOs.waitEndTime = clock.now();
        macroSendingToOs.waitCheckTime = clock.now();
    }

    public boolean macroSendingToOs() {
        return macroSendingToOs != null;
    }

    public boolean playing(ResolvedMacro macro) {
        return submittedMacros().anyMatch(submittedMacro -> submittedMacro.macro == macro);
    }

    /** A play of a register that waits to start plays too: else a macro that waits for the end
     *  of the macros would run before it. */
    public boolean playing() {
        return macroSendingToOs != null || !macrosWaitingToSendToOs.isEmpty() ||
               !macrosSendingNothingToOs.isEmpty() || keyboardManager.registerPlayPending();
    }

    public boolean playingWithoutHolding(Key key) {
        return submittedMacros().anyMatch(
                submittedMacro -> !submittedMacro.mousemasterPressedKeys.contains(key));
    }

    public boolean waitingWhileHolding(Key key) {
        return submittedMacros().anyMatch(
                submittedMacro -> submittedMacro.mousemasterPressedKeys.contains(key) &&
                                  !submittedMacro.waitingMoves.isEmpty());
    }

    /** The plays of the macro that did not end, in the order that they play. */
    private List<SubmittedMacro> remainingPlays(ResolvedMacro macro) {
        return submittedMacros().filter(submittedMacro -> submittedMacro.macro == macro).toList();
    }

    private Stream<SubmittedMacro> submittedMacros() {
        return Stream.of(Stream.ofNullable(macroSendingToOs), macrosSendingNothingToOs.stream(),
                         macrosWaitingToSendToOs.stream())
                     .flatMap(submittedMacros -> submittedMacros);
    }

    /** The part of the playCount plays of the macro that is done: the part of their waits. */
    public double playPercent(ResolvedMacro macro, int playCount) {
        List<SubmittedMacro> remainingPlays = remainingPlays(macro);
        if (remainingPlays.isEmpty())
            return 1;
        return (playCount - remainingPlays.size() + playedPercent(remainingPlays.getFirst())) /
               playCount;
    }

    /** The part of the waits of the macro that is done, or of its parallels if it has no wait. */
    private double playedPercent(SubmittedMacro submittedMacro) {
        List<ResolvedMacroParallel> parallels = submittedMacro.macro.output().parallels();
        double duration = 0;
        double playedDuration = 0;
        for (int parallelIndex = 0; parallelIndex < parallels.size(); parallelIndex++) {
            double wait = parallels.get(parallelIndex).maxDuration().toNanos() / 1e9;
            duration += wait;
            if (parallelIndex < submittedMacro.currentIndex)
                playedDuration += wait;
            else if (parallelIndex == submittedMacro.currentIndex)
                playedDuration += Math.clamp(wait - Duration.between(clock.now(),
                        submittedMacro.waitEndTime).toNanos() / 1e9, 0, wait);
        }
        if (duration == 0)
            return (submittedMacro.currentIndex + 1) / (double) parallels.size();
        return playedDuration / duration;
    }

    public void stop(ResolvedMacro macro) {
        for (SubmittedMacro submittedMacro : remainingPlays(macro))
            stop(submittedMacro);
    }

    /** A macro waits before moves to the OS, or waits for its turn. */
    public boolean osMovesWaiting() {
        return !macrosWaitingToSendToOs.isEmpty() ||
               macroSendingToOs != null && osMovesLeft(macroSendingToOs);
    }

    /** A macro plays the moves of a parallel in more than one update. */
    public boolean playingParallel() {
        return macroSendingToOs != null && !macroSendingToOs.waitingMoves.isEmpty();
    }

    public boolean waitingBeforeNextMoves() {
        return !macrosWaitingBeforeNextMoves().isEmpty();
    }

    /** The later plays of a count do not wait for their turn here: stop.macros can stop them. */
    private List<SubmittedMacro> macrosWaitingBeforeNextMoves() {
        return Stream.concat(
                macrosWaitingToSendToOs.stream()
                        .filter(submittedMacro -> submittedMacro.firstPlayStartedByMacro),
                Stream.concat(Stream.ofNullable(macroSendingToOs),
                              startedMacrosSendingNothingToOs().stream())
                      .filter(submittedMacro -> submittedMacro.waitingForCommands ||
                                                submittedMacro.waitingForOs ||
                                                beforeMovesAfterSettle(submittedMacro)))
                .toList();
    }

    private boolean beforeMovesAfterSettle(SubmittedMacro submittedMacro) {
        return settling(submittedMacro) ||
               submittedMacro.currentIndex >= 0 && submittedMacro.currentParallel().settles() &&
               submittedMacro.currentIndex < submittedMacro.macro.output().parallels().size() - 1;
    }

    private boolean settling(SubmittedMacro submittedMacro) {
        return submittedMacro.currentIndex >= 0 && submittedMacro.currentParallel().settles() &&
               clock.now().isBefore(submittedMacro.waitEndTime);
    }

    private static boolean osMovesLeft(SubmittedMacro submittedMacro) {
        List<ResolvedMacroParallel> parallels = submittedMacro.macro.output().parallels();
        return Stream.concat(submittedMacro.waitingMoves.stream(),
                             parallels.subList(submittedMacro.currentIndex + 1, parallels.size())
                                      .stream()
                                      .flatMap(parallel -> parallel.moves().stream()))
                     .anyMatch(move -> move.destination() == MacroMoveDestination.OS);
    }

    /** keyEventsForOs go after the macro that is the last to send moves to the OS. */
    public void deferKeyEventsForOs(List<KeyEvent> keyEventsForOs) {
        (macrosWaitingToSendToOs.isEmpty() ? macroSendingToOs : macrosWaitingToSendToOs.getLast())
                .deferredKeyEventsForOs.addAll(keyEventsForOs);
    }

    private void sendPlayedMovesToOs(List<ResolvedMacroMove> osMoves) {
        keyboard.sendMovesInOrder(osMoves, true);
        keyboardManager.macroMovesSentToOs(osMoves);
    }

    private void sendDeferredKeyEventsForOs(SubmittedMacro submittedMacro) {
        if (submittedMacro.deferredKeyEventsForOs.isEmpty())
            return;
        logger.debug("Sending the keys that waited for the macro");
        keyboardManager.sendKeyEventsForOsInOrder(
                List.copyOf(submittedMacro.deferredKeyEventsForOs));
        submittedMacro.deferredKeyEventsForOs.clear();
    }

    public void stopMacros() {
        releaseKeysPressedByMacro();
        reset();
    }

    /** A macro that stops plays no more move, and the keys it pressed in mousemaster are
     *  released. The keys of the user that waited for it go to the OS. */
    public void reset() {
        if (macroSendingToOs != null)
            sendDeferredKeyEventsForOs(macroSendingToOs);
        for (SubmittedMacro submittedMacro : macrosWaitingToSendToOs)
            sendDeferredKeyEventsForOs(submittedMacro);
        Set<Key> stoppedMacroKeys = new LinkedHashSet<>();
        for (SubmittedMacro submittedMacro : macrosSendingNothingToOs)
            stoppedMacroKeys.addAll(submittedMacro.mousemasterPressedKeys);
        if (macroSendingToOs != null)
            stoppedMacroKeys.addAll(macroSendingToOs.mousemasterPressedKeys);
        macrosSendingNothingToOs.clear();
        macrosWaitingToSendToOs.clear();
        macroSendingToOs = null;
        clearKeysPressedByMacro();
        for (Key key : stoppedMacroKeys)
            playMousemasterKeyEvent(new ReleaseKeyEvent(clock.now(), key), null);
    }

    /** A macro stops as stop.macros stops it, and the other macros continue: when its command
     *  fails, or when a key of the keyboard stops a register play. */
    private void stop(SubmittedMacro submittedMacro) {
        if (submittedMacro == macroSendingToOs) {
            releaseKeysPressedByMacro();
            clearKeysPressedByMacro();
            macroSendingToOs = null;
        }
        macrosWaitingToSendToOs.remove(submittedMacro);
        macrosSendingNothingToOs.remove(submittedMacro);
        startNextPlay(submittedMacro, clock.now());
        sendDeferredKeyEventsForOs(submittedMacro);
        for (Key key : List.copyOf(submittedMacro.mousemasterPressedKeys))
            playMousemasterKeyEvent(new ReleaseKeyEvent(clock.now(), key), submittedMacro);
    }

    private void releaseKeysPressedByMacro() {
        if (keysPressedByMacro.isEmpty())
            return;
        List<ResolvedMacroMove> releases = new ArrayList<>();
        for (Key key : keysPressedByMacro)
            releases.add(new ResolvedKeyMacroMove(key, false, MacroMoveDestination.OS));
        keyboard.sendMovesInOrder(releases, false);
    }

    private void clearKeysPressedByMacro() {
        keysPressedByMacro.clear();
        keysPressedByMacroDuringCurrentTick.clear();
        earlyReleasedKeys.clear();
        macroReleasedKeys.clear();
        deferredUserReleases.clear();
    }

    /** The OS cannot get a virtual key. */
    private void playMousemasterKeyEvent(KeyEvent keyEvent, SubmittedMacro submittedMacro) {
        mousemasterKeyEventDepth++;
        SubmittedMacro previousMacroOfRunningMove = macroOfRunningMove;
        macroOfRunningMove = submittedMacro;
        try {
            if (comboWatcher.isVirtualKey(keyEvent.key()))
                comboWatcher.keyEvent(keyEvent);
            else
                keyboardManager.macroKeyEvent(keyEvent,
                        submittedMacro == null ? null : submittedMacro.macro);
        }
        finally {
            mousemasterKeyEventDepth--;
            macroOfRunningMove = previousMacroOfRunningMove;
        }
    }

    public List<ResolvedMacro> startingMacros() {
        List<ResolvedMacro> startingMacros = new ArrayList<>();
        for (SubmittedMacro submittedMacro = macroOfRunningMove; submittedMacro != null;
             submittedMacro = submittedMacro.startedBy)
            startingMacros.add(submittedMacro.macro);
        return startingMacros;
    }

    public void keyPressedNotEaten(Key key) {
        macroReleasedKeys.remove(key);
        keyboard.keyPressedNotEaten(key);
    }

    public void keyReleasedNotEaten(Key key) {
        if (!keysPressedByMacroDuringCurrentTick.contains(key))
            keysPressedByMacro.remove(key);
        macroReleasedKeys.remove(key);
        // Scenario where user-press-eaten, then macro-press (uneats the key), then user-release (not eaten as per rule 1).
        // The macro-press is a repeating SendInput that should be stopped when user releases the key.
        keyboard.keyReleasedNotEaten(key);
    }

    public void newKeyEvent() {
        keysPressedByMacroDuringCurrentTick.clear();
    }

    public boolean isKeyPressedByMacro(Key key) {
        return keysPressedByMacro.contains(key) &&
               !keysPressedByMacroDuringCurrentTick.contains(key);
    }

    /**
     * Records that the user physically released a key while the macro held it
     * and was still in progress. The actual OS release is deferred until the
     * macro finishes.
     */
    public void deferUserRelease(Key key) {
        deferredUserReleases.add(key);
    }

    /**
     * Clears a deferred release (e.g. when the user re-presses the key).
     */
    public void clearDeferredRelease(Key key) {
        deferredUserReleases.remove(key);
    }

    /**
     * After the macro finishes, release keys that the user physically released
     * while the macro was in progress.
     */
    private void processDeferredReleases() {
        if (deferredUserReleases.isEmpty())
            return;
        List<ResolvedMacroMove> releases = new ArrayList<>();
        for (Key key : deferredUserReleases) {
            if (keysPressedByMacro.remove(key)) {
                releases.add(new ResolvedKeyMacroMove(key, false,
                        MacroMoveDestination.OS));
            }
        }
        deferredUserReleases.clear();
        if (!releases.isEmpty()) {
            logger.debug("Processing deferred user releases: " +
                         keyRedactor.moves(releases));
            keyboard.sendMovesInOrder(releases, false);
        }
    }

    public void recordEarlyRelease(Key key) {
        keyboard.recordEarlyReleaseForQueuedPress(key);
        if (macroSendingToOs == null)
            return;
        for (int i = macroSendingToOs.currentIndex + 1;
             i < macroSendingToOs.macro.output().parallels().size(); i++) {
            for (ResolvedMacroMove move : macroSendingToOs.macro.output()
                                                               .parallels()
                                                               .get(i)
                                                               .moves()) {
                if (move instanceof ResolvedKeyMacroMove km &&
                    km.press() && km.key().equals(key) &&
                    km.destination() == MacroMoveDestination.OS) {
                    earlyReleasedKeys.add(key);
                    return;
                }
            }
        }
    }

    /**
     * Called by KeyboardManager on physical key press.
     * If the user re-presses a key after releasing it, the early release no longer applies.
     */
    public void clearEarlyRelease(Key key) {
        earlyReleasedKeys.remove(key);
        keyboard.clearEarlyReleaseForQueuedPress(key);
    }

    public void update() {
        // A played move can complete a combo, which can submit a macro.
        comboWatcher.suspendMutatedModeNotification();
        for (SubmittedMacro submittedMacro : startedMacrosSendingNothingToOs()) {
            SubmittedMacro play = submittedMacro;
            while (play != null && !advance(play, true)) {
                boolean playStopped = stopped(play);
                macrosSendingNothingToOs.remove(play);
                play = playStopped ? null : startNextPlay(play, play.waitEndTime);
            }
        }
        startNextMacro();
        if (macroSendingToOs != null && !advance(macroSendingToOs, false)) {
            macroSendingToOs = null;
            processDeferredReleases();
        }
        comboWatcher.resumeMutatedModeNotification();
    }

    /**
     * Plays the moves that waited at a key of mousemaster for the end of a key event, and those
     * that waited for the commands before them to end. A failed command stops its macro.
     */
    public void playWaitingMoves(boolean commandFailed) {
        comboWatcher.suspendMutatedModeNotification();
        List<SubmittedMacro> startedMacros = new ArrayList<>(startedMacrosSendingNothingToOs());
        if (macroSendingToOs != null)
            startedMacros.add(macroSendingToOs);
        boolean macroSendingToOsPlayed = false;
        for (SubmittedMacro submittedMacro : startedMacros) {
            Instant time = waitingMovesTime(submittedMacro);
            if (submittedMacro.waitingForCommands) {
                if (commandsRunning())
                    continue;
                submittedMacro.waitingForCommands = false;
                if (commandFailed) {
                    stop(submittedMacro);
                    continue;
                }
            }
            else if (submittedMacro.waitingMoves.isEmpty() ||
                     !isMousemasterKeyMove(submittedMacro.waitingMoves.getFirst()))
                continue;
            playMoves(submittedMacro, submittedMacro.waitingMoves, time);
            submittedMacro.startWait(clock.now());
            macroSendingToOsPlayed |= submittedMacro == macroSendingToOs;
        }
        if (macroSendingToOsPlayed)
            endMacroSendingToOsIfDone();
        comboWatcher.resumeMutatedModeNotification();
    }

    private void endMacroSendingToOsIfDone() {
        if (macroSendingToOs != null &&
            macroSendingToOs.currentIndex ==
            macroSendingToOs.macro.output().parallels().size() - 1 &&
            !clock.now().isBefore(macroSendingToOs.waitEndTime) &&
            macroSendingToOs.waitingMoves.isEmpty()) {
            macroSendingToOs = null;
            processDeferredReleases();
        }
    }

    /** A move, a press and a wheel run until a stop: a macro does not wait for them. */
    private boolean commandsRunning() {
        return hintManager.wheelNudging() || hintManager.waitingForUiElements() ||
               hintManager.convertingClipboard();
    }

    private boolean isMousemasterKeyMove(ResolvedMacroMove move) {
        return move instanceof ResolvedKeyMacroMove keyMove &&
               keyMove.destination() == MacroMoveDestination.MOUSEMASTER &&
               !comboWatcher.isVirtualKey(keyMove.key());
    }

    /** The moves that waited for the deferred commands of a key of their macro keep their due
     *  time. */
    private Instant waitingMovesTime(SubmittedMacro submittedMacro) {
        return submittedMacro.keyCommandsDeferred && !submittedMacro.waitingForCommands ?
                submittedMacro.waitingMovesTime : clock.now();
    }

    private boolean advance(SubmittedMacro submittedMacro, boolean playElapsedParallels) {
        if (comboWatcher.commandsDeferred() || submittedMacro.waitingForCommands) {
            // The wait does not count while commands are deferred or the macro waits for its
            // own commands.
            Duration pause = Duration.between(submittedMacro.waitCheckTime, clock.now());
            submittedMacro.waitEndTime = submittedMacro.waitEndTime.plus(pause);
            if (submittedMacro.keyCommandsDeferred && !submittedMacro.waitingForCommands)
                submittedMacro.keyCommandsPause = submittedMacro.keyCommandsPause.plus(pause);
            submittedMacro.waitCheckTime = clock.now();
            return true;
        }
        submittedMacro.waitCheckTime = clock.now();
        Instant waitingMovesTime = waitingMovesTime(submittedMacro);
        submittedMacro.keyCommandsDeferred = false;
        if (!submittedMacro.waitingMoves.isEmpty()) {
            playMoves(submittedMacro, submittedMacro.waitingMoves, waitingMovesTime);
            // The wait of the parallel starts after its last move.
            submittedMacro.startWait(clock.now());
            return !stopped(submittedMacro);
        }
        updateSettle(submittedMacro);
        return playDueParallels(submittedMacro, playElapsedParallels);
    }

    private void updateSettle(SubmittedMacro submittedMacro) {
        if (!settling(submittedMacro))
            return;
        if (submittedMacro.screenSettle == null) {
            WaitCapture firstCapture = submittedMacro.firstSettleCapture;
            // The settle compares the screen with the capture from before its moves.
            if (firstCapture != null && !firstCapture.done())
                return;
            ResolvedMacroParallel parallel = submittedMacro.currentParallel();
            submittedMacro.screenSettle = new ScreenSettle(
                    firstCapture == null ? null : firstCapture.desktopCapture(),
                    submittedMacro.waitEndTime.minus(parallel.maxDuration()),
                    parallel.minDuration());
        }
        hintManager.updateScreenSettle(submittedMacro.screenSettle);
        if (submittedMacro.screenSettle.stillTime() != null)
            submittedMacro.waitEndTime = clock.now();
    }

    /** The parallel has moves, and a settle comes after them before other moves. */
    private static boolean settlesAfterMoves(List<ResolvedMacroParallel> parallels,
                                             int parallelIndex) {
        if (parallelIndex == parallels.size() || parallels.get(parallelIndex).moves().isEmpty())
            return false;
        for (int index = parallelIndex; index < parallels.size(); index++) {
            if (parallels.get(index).settles())
                return true;
            if (index + 1 < parallels.size() && !parallels.get(index + 1).moves().isEmpty())
                return false;
        }
        return false;
    }

    /** Plays the parallel the wait was for, and returns false once there is none left. */
    private boolean playDueParallels(SubmittedMacro submittedMacro, boolean playElapsedParallels) {
        playingMacros.add(submittedMacro.macro.macro());
        boolean parallelLeft = true;
        do {
            if (clock.now().isBefore(submittedMacro.waitEndTime) ||
                comboWatcher.commandsDeferred())
                break;
            if (submittedMacro.currentIndex ==
                submittedMacro.macro.output().parallels().size() - 1) {
                parallelLeft = false;
                break;
            }
            submittedMacro.currentIndex++;
            ResolvedMacroParallel parallel = submittedMacro.currentParallel();
            submittedMacro.screenSettle = null;
            Instant parallelTime = playElapsedParallels ? submittedMacro.waitEndTime : clock.now();
            // After a wait that the deferred commands of a key of the macro stopped, the moves
            // keep their due time. The keys that you type while commands are deferred keep
            // theirs too.
            Instant movesTime = submittedMacro.keyCommandsPause.isPositive() ?
                    submittedMacro.waitEndTime.minus(submittedMacro.keyCommandsPause) :
                    parallelTime;
            submittedMacro.startWait(parallelTime);
            logger.debug("Playing macro parallel: " + parallel);
            List<ResolvedMacroMove> moves = expandTypedKeyMoves(parallel.moves());
            List<ResolvedMacroParallel> parallels = submittedMacro.macro.output().parallels();
            if (submittedMacro.currentIndex == 0 && settlesAfterMoves(parallels, 0))
                startFirstSettleCapture(submittedMacro);
            playMoves(submittedMacro, moves, movesTime);
            if (stopped(submittedMacro)) {
                parallelLeft = false;
                break;
            }
            // The capture before the moves of a settle starts at the wait before them, so that
            // it shows the screen before the moves.
            if (settlesAfterMoves(parallels, submittedMacro.currentIndex + 1))
                startFirstSettleCapture(submittedMacro);
            if (!submittedMacro.waitingMoves.isEmpty() || submittedMacro.waitingForCommands)
                break;
        } while (playElapsedParallels);
        playingMacros.remove(submittedMacro.macro.macro());
        return parallelLeft;
    }

    private void startFirstSettleCapture(SubmittedMacro submittedMacro) {
        submittedMacro.firstSettleCapture =
                new WaitCapture(hintManager.startScreenSettleCapture(), clock.now());
    }

    /**
     * The move of a key typed with modifier keys becomes the moves of the modifier keys and
     * of the modified key: +questionmark is +leftshift +/ on us-qwerty.
     */
    private List<ResolvedMacroMove> expandTypedKeyMoves(List<ResolvedMacroMove> moves) {
        List<ResolvedMacroMove> expandedMoves = new ArrayList<>();
        for (ResolvedMacroMove move : moves) {
            if (!(move instanceof ResolvedKeyMacroMove keyMove) ||
                keyMove.destination() != MacroMoveDestination.OS) {
                expandedMoves.add(move);
                continue;
            }
            ModifiedKeyPress modifiedKeyPress =
                    activeKeyboardLayout.modifiedKeyPressFromTypedKey(keyMove.key());
            if (modifiedKeyPress == null) {
                expandedMoves.add(move);
                continue;
            }
            List<ResolvedKeyMacroMove> modifierKeyMoves = new ArrayList<>();
            for (Key modifierKey : modifierKeys(modifiedKeyPress))
                modifierKeyMoves.add(new ResolvedKeyMacroMove(modifierKey, keyMove.press(),
                        MacroMoveDestination.OS));
            ResolvedKeyMacroMove modifiedKeyMove = new ResolvedKeyMacroMove(
                    modifiedKeyPress.modifiedKey(), keyMove.press(), MacroMoveDestination.OS);
            if (keyMove.press()) {
                expandedMoves.addAll(modifierKeyMoves);
                expandedMoves.add(modifiedKeyMove);
            }
            else {
                expandedMoves.add(modifiedKeyMove);
                expandedMoves.addAll(modifierKeyMoves.reversed());
            }
        }
        return expandedMoves;
    }

    private static List<Key> modifierKeys(ModifiedKeyPress modifiedKeyPress) {
        return modifiedKeyPress.modifierKeySets().stream()
                               .map(modifierKeySet -> modifierKeySet.contains(Key.leftshift) ?
                                       Key.leftshift : Key.rightalt)
                               .toList();
    }

    /**
     * Types text through the combos, as from the keyboard: each character is the key that types
     * it on the active keyboard layout, with its modifier keys. Null if no key types a character.
     */
    public Macro typedTextMacro(String name, String text) {
        List<MacroMove> moves = new ArrayList<>();
        for (int codePoint : text.codePoints().toArray()) {
            String character = Character.toString(codePoint);
            Key typedKey = character.equals(" ") ? Key.space : Key.ofCharacter(character);
            ModifiedKeyPress modifiedKeyPress =
                    activeKeyboardLayout.modifiedKeyPressFromTypedKey(typedKey);
            List<Key> keys = new ArrayList<>();
            if (modifiedKeyPress != null) {
                keys.addAll(modifierKeys(modifiedKeyPress));
                keys.add(modifiedKeyPress.modifiedKey());
            }
            else if (typedKey.character() == null || activeKeyboardLayout.containsKey(typedKey))
                keys.add(typedKey);
            else
                return null;
            for (Key key : keys)
                moves.add(new KeyMacroMove(new KeyOrAlias(key, null), false, true,
                        MacroMoveDestination.MOUSEMASTER));
            for (Key key : keys.reversed())
                moves.add(new KeyMacroMove(new KeyOrAlias(key, null), false, false,
                        MacroMoveDestination.MOUSEMASTER));
        }
        return new Macro(name, new MacroSequence(List.of(new MacroParallel(moves, null,
                Duration.ZERO))), Map.of(), Map.of());
    }

    private boolean stopped(SubmittedMacro submittedMacro) {
        return submittedMacro != macroSendingToOs &&
               !macrosSendingNothingToOs.contains(submittedMacro);
    }

    private void playMoves(SubmittedMacro submittedMacro, List<ResolvedMacroMove> moves,
                           Instant time) {
        submittedMacro.waitingMoves = List.of();
        submittedMacro.waitingForOs = false;
        submittedMacro.waitingMovesTime = time;
        // A tap that replaces a press goes in one SendInput.
        List<ResolvedMacroMove> osMoves = new ArrayList<>();
        boolean osMovesSent = false;
        for (int moveIndex = 0; moveIndex < moves.size(); moveIndex++) {
            ResolvedMacroMove move = moves.get(moveIndex);
            // As a key of the keyboard, a key waits for another macro.
            if (isMousemasterKeyMove(move) &&
                (keyboardManager.waitingForHints() || keyboardManager.handlingKeyEvent() ||
                 comboWatcher.commandsDeferred() ||
                 keyboardManager.registerPlayWaitingForScan() ||
                 submittedMacro != macroSendingToOs && osMovesWaiting() ||
                 macrosWaitingBeforeNextMoves().stream().anyMatch(
                         waitingMacro -> waitingMacro != submittedMacro))) {
                if (!osMoves.isEmpty())
                    sendPlayedMovesToOs(osMoves);
                submittedMacro.waitingMoves = moves.subList(moveIndex, moves.size());
                return;
            }
            // One key at each update, after the commands that wait: Notepad on Windows 11 can
            // handle the keys of one SendInput in another order, such as Backspace before Ctrl+V.
            if (move.destination() == MacroMoveDestination.OS &&
                (comboWatcher.commandsDeferred() || osMovesSent || !osMoves.isEmpty())) {
                if (!osMoves.isEmpty())
                    sendPlayedMovesToOs(osMoves);
                submittedMacro.waitingMoves = moves.subList(moveIndex, moves.size());
                return;
            }
            switch (move) {
                case StringMacroMove stringMove -> {
                    osMoves.add(stringMove);
                }
                case CommandMacroMove commandMove -> {
                    if (!osMoves.isEmpty()) {
                        sendPlayedMovesToOs(osMoves);
                        osMoves.clear();
                        osMovesSent = true;
                    }
                    if (comboWatcher.mustWaitForOs(commandMove.command())) {
                        submittedMacro.waitingForOs = true;
                        submittedMacro.waitingMoves = moves.subList(moveIndex, moves.size());
                        return;
                    }
                    SubmittedMacro previousMacroOfRunningMove = macroOfRunningMove;
                    macroOfRunningMove = submittedMacro;
                    boolean commandFailed = !comboWatcher.runMacroCommand(commandMove.command(),
                            submittedMacro.comboCompletingKeyEvent, time);
                    macroOfRunningMove = previousMacroOfRunningMove;
                    if (commandFailed)
                        stop(submittedMacro);
                    else if (commandsRunning()) {
                        submittedMacro.waitingForCommands = true;
                        submittedMacro.waitingMoves = moves.subList(moveIndex + 1, moves.size());
                        return;
                    }
                }
                case ResolvedKeyMacroMove keyMove -> {
                    KeyEvent event = keyMove.press()
                            ? new PressKeyEvent(time, keyMove.key())
                            : new ReleaseKeyEvent(time, keyMove.key());
                    if (keyMove.destination() == MacroMoveDestination.OS) {
                        keyboardManager.macroKeyEventForOs(event, submittedMacro.macro);
                        // Scenarios for macro press/release vs user press/release:
                        // 1. user-press-eaten, macro-press, user-release(not eat), macro-release(noop)
                        // 2. user-press-eaten, macro-press, macro-release, user-release(eat)
                        // 3. user-press-eaten, macro-release(noop), user-release(eat)
                        // 4. user-press-noneaten, macro-press(noop), user-release(not eat), macro-release(noop)
                        // 5. user-press-noneaten, macro-press(noop), macro-release, user-release(extra release)
                        // 6. user-press-noneaten, macro-release, user-release(extra release)
                        // 7. macro-press, user-press(eat), user-release(not eat), macro-release(noop)
                        // 8. macro-press, user-press(eat), macro-release, user-release(extra release)
                        // 9. macro-press, macro-release
                        // 10. macro-release(noop)
                        // 11. user-press-eaten, user-release(eat)
                        // 12. user-press-noneaten, user-release(not eat)
                        // 13. user-press-eaten, macro-press, regurgitate(noneaten), macro-release, macro-press(not noop via macroReleasedKeys)

                        // To decide if user-press should be eaten:
                        // processingSet.mustBeEaten || macroPressed
                        // To decide if user-release should be eaten:
                        // !macroPressed && processingSet.mustBeEaten
                        // The macro loses ownership when user releases: this allows the user
                        // to release a key the macro pressed (e.g. +leftalt +f -f, user releases alt).
                        if (keyMove.press()) {
                            // Macro-press is noop if user already has the key pressed at OS level.
                            // Not noop if a macro released the key since the user's not-eaten press.
                            boolean macroPressIsNoop =
                                    keyboardManager.osHasPress(keyMove.key()) &&
                                    !macroReleasedKeys.contains(keyMove.key());
                            macroReleasedKeys.remove(keyMove.key());
                            if (!macroPressIsNoop &&
                                earlyReleasedKeys.remove(keyMove.key())) {
                                // User already released this key before the macro
                                // pressed it. Tap instead of hold to avoid stuck repeat.
                                osMoves.add(keyMove);
                                osMoves.add(new ResolvedKeyMacroMove(
                                        keyMove.key(), false,
                                        MacroMoveDestination.OS));
                            }
                            else {
                                keysPressedByMacro.add(keyMove.key());
                                keysPressedByMacroDuringCurrentTick.add(
                                        keyMove.key());
                                if (!macroPressIsNoop)
                                    osMoves.add(keyMove);
                            }
                        }
                        else {
                            // Macro-release is noop if key is not pressed at OS level.
                            // keysPressedByMacro is kept in sync by keyReleasedNotEaten().
                            boolean macroReleaseIsNoop =
                                    !keysPressedByMacro.contains(keyMove.key()) &&
                                    !keyboardManager.osHasPress(keyMove.key());
                            keysPressedByMacro.remove(keyMove.key());
                            if (!macroReleaseIsNoop) {
                                osMoves.add(keyMove);
                                macroReleasedKeys.add(keyMove.key());
                            }
                        }
                    }
                    else {
                        // Flush any pending OS moves before sending to mousemaster.
                        if (!osMoves.isEmpty()) {
                            sendPlayedMovesToOs(osMoves);
                            osMoves.clear();
                            osMovesSent = true;
                        }
                        playMousemasterKeyEvent(event, submittedMacro);
                        // A press that stops its macro is released once it is processed.
                        if (stopped(submittedMacro)) {
                            if (keyMove.press())
                                playMousemasterKeyEvent(
                                        new ReleaseKeyEvent(time, keyMove.key()), submittedMacro);
                            return;
                        }
                        if (isMousemasterKeyMove(move) && comboWatcher.commandsDeferred())
                            submittedMacro.keyCommandsDeferred = true;
                        if (keyMove.press())
                            submittedMacro.mousemasterPressedKeys.add(keyMove.key());
                        else
                            submittedMacro.mousemasterPressedKeys.remove(keyMove.key());
                    }
                }
            }
            if (stopped(submittedMacro))
                return;
        }
        // Flush remaining OS moves.
        if (!osMoves.isEmpty()) {
            sendPlayedMovesToOs(osMoves);
        }
        if (!osMovesLeft(submittedMacro))
            sendDeferredKeyEventsForOs(submittedMacro);
    }

}
