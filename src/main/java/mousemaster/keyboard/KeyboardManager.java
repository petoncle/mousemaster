package mousemaster.keyboard;

import mousemaster.IdleMemoryReleaser;
import mousemaster.combo.Combo;
import mousemaster.combo.ComboAndMatch;
import mousemaster.combo.ComboSequenceMatch;
import mousemaster.combo.ComboWatcher;
import mousemaster.combo.ComboWatcher.ComboWatcherUpdateResult;
import mousemaster.combo.ComboWatcher.ExpiredCombos;
import mousemaster.combo.ComboWatcher.KeyEventMatch;
import mousemaster.combo.PressKeyEventProcessing;
import mousemaster.combo.PressKeyEventProcessingSet;
import mousemaster.combo.ResolvedKeyComboMove;
import mousemaster.command.CommandRunner;
import mousemaster.configuration.MacroOutputParser;
import mousemaster.hint.HintManager;
import mousemaster.hint.ScreenSettle;
import mousemaster.keyboard.KeyEvent.ReleaseKeyEvent;
import mousemaster.macro.Macro;
import mousemaster.macro.MacroPlayer;
import mousemaster.macro.ResolvedKeyMacroMove;
import mousemaster.macro.ResolvedMacro;
import mousemaster.macro.ResolvedMacroMove;
import mousemaster.macro.StringMacroMove;
import mousemaster.mode.ModeController;
import mousemaster.register.ClipboardListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class KeyboardManager implements ClipboardListener {

    private static final Logger logger = LoggerFactory.getLogger(KeyboardManager.class);

    private final ComboWatcher comboWatcher;
    private final HintManager hintManager;
    private final KeyRegurgitator keyRegurgitator;
    private final KeyRepeat keyRepeat;
    private final IdleMemoryReleaser idleMemoryReleaser;
    private final KeyEventClock clock;
    private static final Duration maxOsAutoRepeatDelay = Duration.ofSeconds(1);
    private KeyEvent lastOsAutoRepeat;
    private static final Duration lastKeyEventsRetainDuration = Duration.ofSeconds(15);
    private static final int lastKeyEventsMinRetainCount = 128;
    private final List<KeyEventAndEaten> lastKeyEvents = new ArrayList<>();
    private final List<KeyEvent> bufferedKeyEvents = new ArrayList<>();
    private boolean keyEventsWaitingForScan;
    /**
     * LinkedHashMap preserves insertion (press) order for correct regurgitation order
     * (e.g. shift before a, not a before shift).
     */
    private final Map<Key, PressKeyEventProcessingSet> currentlyPressedKeys = new LinkedHashMap<>();
    private final Set<Key> keysPressedInOs = new HashSet<>();
    /**
     * All eaten keys in press order.
     * If the combo later fails, these keys are regurgitated in press order.
     * If a combo completes, only eaten keys whose combos are all completed are removed.
     */
    private final Map<Key, Eat> eatenKeys = new LinkedHashMap<>();
    private MacroPlayer macroPlayer;
    private CommandRunner commandRunner;
    private ModeController modeController;
    private MacroOutputParser macroOutputParser;
    private final Map<String, RunningRecording> runningRecordingByRegisterName =
            new LinkedHashMap<>();
    private String replayRegisterName;
    private Key replayComboCompletingKey;
    private RegisterPlay pendingRegisterPlay;
    private RegisterPlay submittedRegisterPlay;
    /** The platform eats each of their key events until their release. */
    private final Set<Key> keysThatStoppedARegisterPlay = new HashSet<>();
    /** When the press of a held key or a mode change made the key unhandled. */
    private Instant unhandledKeyTime;
    private boolean handlingKeyEvent;

    /** key is the key of the text of the register, with combo-completing-key. */
    private record RegisterPlay(String registerName, ResolvedMacro macro, Key key, int count) {
    }

    /**
     * press is null when the OS got the press, and release is null while the user holds the
     * key.
     */
    private record Eat(KeyEvent.PressKeyEvent press, KeyEvent.ReleaseKeyEvent release,
                       PressKeyEventProcessingSet processingSet) {
    }

    public KeyboardManager(ComboWatcher comboWatcher, HintManager hintManager,
                           KeyRegurgitator keyRegurgitator, KeyRepeat keyRepeat,
                           IdleMemoryReleaser idleMemoryReleaser, KeyEventClock clock) {
        this.comboWatcher = comboWatcher;
        this.hintManager = hintManager;
        this.keyRegurgitator = keyRegurgitator;
        this.keyRepeat = keyRepeat;
        this.idleMemoryReleaser = idleMemoryReleaser;
        this.clock = clock;
    }

    public void setMacroPlayer(MacroPlayer macroPlayer) {
        this.macroPlayer = macroPlayer;
    }

    public void setCommandRunner(CommandRunner commandRunner) {
        this.commandRunner = commandRunner;
    }

    public void setModeController(ModeController modeController) {
        this.modeController = modeController;
    }

    public void setMacroOutputParser(MacroOutputParser macroOutputParser) {
        this.macroOutputParser = macroOutputParser;
    }

    @Override
    public void clipboardChanged(String clipboardText, boolean copiedByOtherApp) {
        comboWatcher.setClipboardLinesVirtualKeyPressed(clipboardText.endsWith("\n"));
        hintManager.clipboardChanged(clipboardText, copiedByOtherApp);
    }

    public boolean clipboardTextNeeded() {
        return comboWatcher.currentModeUses(BuiltInVirtualKey.IS_CLIPBOARD_LINES) ||
               hintManager.convertingClipboard();
    }

    public void setCapslockOn(boolean capslockOn) {
        comboWatcher.setCapslockOn(capslockOn);
    }

    public void update(double delta) {
        if (delta > 10) {
            logger.info("Tick took " + delta + "s, skipping update, clearing currentlyPressedKeys, and breaking combos");
            reset();
        }
        else {
            macroPlayer.playWaitingMoves(hintManager.commandFailed());
            submitPendingRegisterPlay();
            replayBufferedKeyEvents();
            keyRepeat.update();
            updateCombosAtWaitEnds();
            updateCombos(delta);
            runEntryCombos();
            updateRecordings();
        }
    }

    private static final class RunningRecording {

        private final Recording recording;
        private final int count;
        private final List<ResolvedMacro> startingMacros;
        /** Without settles, the recording does not watch the screen. */
        private final boolean settlesKept;
        private ScreenSettle screenSettle;

        private RunningRecording(Recording recording, int count,
                                 List<ResolvedMacro> startingMacros, boolean settlesKept,
                                 Instant now) {
            this.recording = recording;
            this.count = count;
            this.startingMacros = startingMacros;
            this.settlesKept = settlesKept;
            screenSettle = new ScreenSettle(null, now, Duration.ZERO);
        }

    }

    private void updateRecordings() {
        Instant endedWaitBeginTime = comboWatcher.pollEndedWaitBeginTime();
        Instant now = clock.now();
        for (RunningRecording runningRecording : runningRecordingByRegisterName.values()) {
            runningRecording.recording.updateKeptWait(now, waitKept(now));
            if (endedWaitBeginTime != null)
                runningRecording.recording.keepWait(endedWaitBeginTime, now);
            if (runningRecording.settlesKept)
                hintManager.updateScreenSettle(runningRecording.screenSettle);
        }
    }

    private boolean waitKept(Instant now) {
        return commandRunner.macroRunning() || commandRunner.movingOrWheeling() ||
               hintManager.waitingForUiElements() || keyRepeat.keyHeld() ||
               comboWatcher.currentModeUsesARunningAnimation() ||
               comboWatcher.waitingForAComboDuration(now);
    }

    /** The entry combos of a mode switched to run at once: before the mouse moves, the
     *  indicator is drawn or the next key event comes. The built-in keys are updated first, so
     *  that the combos and the first draw of the mode see what the switch changed. The
     *  +isleavingmode combos that the switch did not run come before that update. */
    public void runEntryCombos() {
        // Two modes that switch to each other when they start would never end the loop.
        Set<String> enteredModeNames = new HashSet<>();
        while (comboWatcher.entryCombosPending() &&
               enteredModeNames.add(comboWatcher.getMutatedMode().name())) {
            comboWatcher.runLeavingModeCombos();
            modeController.updateBuiltInVirtualKeys();
            updateCombos(0);
        }
    }

    private void updateCombosAtWaitEnds() {
        Instant now = clock.now();
        Instant waitEndTime = comboWatcher.nextWaitEndTime();
        while (waitEndTime != null && !waitEndTime.isAfter(now)) {
            clock.runAt(waitEndTime, () -> {
                switchModeAfterUnhandledKey();
                updateCombos(0);
                runEntryCombos();
            });
            waitEndTime = comboWatcher.nextWaitEndTime();
        }
    }

    /** Runs before the next key event or wait end: the OS first gets the unhandled key. */
    public void switchModeAfterUnhandledKey() {
        Instant switchTime = unhandledKeyTime;
        unhandledKeyTime = null;
        String modeName = comboWatcher.getMutatedMode().modeAfterUnhandledKeyPress();
        if (switchTime == null || modeName == null)
            return;
        logger.debug("Unhandled key press, switching to " + modeName);
        clock.runAt(switchTime, () -> {
            modeController.switchMode(modeName);
            runEntryCombos();
        });
    }

    private void updateUnhandledKeyTime() {
        if (unhandledKeyTime == null && pressingUnhandledKeyInCurrentMode())
            unhandledKeyTime = clock.now();
    }

    /** The eaten keys of the combos that expired go to the OS before the commands of the update. */
    private void updateCombos(double delta) {
        releaseKeyTheOsStoppedRepeating();
        ExpiredCombos expiredCombos = comboWatcher.expireCombos();
        if (!expiredCombos.combos().isEmpty())
            sendOrDeferKeyEventsForOs(handleDeadEatingCombos(expiredCombos.combos()));
        if (expiredCombos.preparationIsNotPrefixAnymore())
            regurgitatePressedKeys();
        ComboWatcherUpdateResult watcherUpdateResult = comboWatcher.update(delta);
        if (!watcherUpdateResult.completedCombos().isEmpty()) {
            markOtherKeysOfTheseCombosAsCompleted(
                    watcherUpdateResult.completedCombos(),
                    watcherUpdateResult.hasComboPreparationBreaker());
            clearFullyCompletedEatenKeys();
        }
        if (watcherUpdateResult.hasComboPreparationBreaker()) {
            regurgitatePressedKeys();
            if (!watcherUpdateResult.comboPreparationAlreadyBroken()) {
                if (watcherUpdateResult.comboPreparationBreakerKey() != null)
                    comboWatcher.reset(watcherUpdateResult.comboPreparationBreakerKey());
                else
                    comboWatcher.stopCombos();
            }
        }
        updateUnhandledKeyTime();
    }

    public boolean pressingKeys() {
        return !currentlyPressedKeys.isEmpty();
    }

    public void reset() {
        reset(true);
    }

    public void reset(boolean regurgitate) {
        if (regurgitate)
            regurgitatePressedKeys();
        currentlyPressedKeys.clear();
        keysPressedInOs.clear();
        keysThatStoppedARegisterPlay.clear();
        eatenKeys.clear();
        lastOsAutoRepeat = null;
        unhandledKeyTime = null;
        keyRepeat.reset();
        comboWatcher.reset();
        macroPlayer.reset();
        bufferedKeyEvents.clear();
        keyEventsWaitingForScan = false;
    }

    private void releaseKeyTheOsStoppedRepeating() {
        if (lastOsAutoRepeat == null ||
            !lastOsAutoRepeat.time().plus(maxOsAutoRepeatDelay).isBefore(clock.now()))
            return;
        logger.info("Releasing a key the OS stopped repeating");
        Key key = lastOsAutoRepeat.key();
        lastOsAutoRepeat = null;
        keyEvent(new ReleaseKeyEvent(clock.now(), key));
    }

    public void regurgitatePressedKeys() {
        sendOrDeferKeyEventsForOs(buildRegurgitates(Set.of()));
    }

    /**
     * The combos of a key run at once, so that stop.macros can stop a macro during its wait.
     * What the key sends to the OS goes after the keys that a macro sends after its wait: else
     * the OS would get it between them. The keys that the key regurgitates go to the OS before
     * its commands run. While a macro waits, they go after the keys of the macro, and the
     * commands still run at once. A key event waits while a macro plays the moves of a
     * parallel, settles, or waits for its commands. It also waits while a macro that another macro
     * started waits for its turn. Its combos then see what the moves did, such as a mode switch.
     * It also waits during a hint build: else its combos could render the hints again in the
     * middle of the build.
     * Returns whether the platform eats the key event.
     */
    public boolean keyEvent(KeyEvent keyEvent) {
        idleMemoryReleaser.inputReceived();
        if (stopRegisterPlay(keyEvent))
            return true;
        if (waitingForHints() || comboWatcher.commandsDeferred() || macroPlayer.playingParallel() ||
            macroPlayer.waitingBeforeNextMoves() || !bufferedKeyEvents.isEmpty()) {
            keyEventsWaitingForScan |= hintManager.bufferingKeyEvents();
            bufferedKeyEvents.add(keyEvent);
            return true;
        }
        switchModeAfterUnhandledKey();
        runEntryCombos();
        boolean deferred = macroPlayer.osMovesWaiting();
        List<RunningRecording> recordingsBeforeKeyEvent =
                List.copyOf(runningRecordingByRegisterName.values());
        boolean eaten = processKeyEvent(keyEvent);
        recordKeyEvent(recordingsBeforeKeyEvent, keyEvent);
        if (eaten) {
            if (keyEvent.isRelease())
                keysPressedInOs.remove(keyEvent.key());
            return true;
        }
        if (deferred) {
            sendOrDeferKeyEventsForOs(List.of(keyEvent));
            return true;
        }
        updateKeysPressedInOs(List.of(keyEvent));
        if (keyEvent.isPress())
            hintManager.keyPressesSentToApp(List.of(keyEvent.key()));
        return false;
    }

    /** Returns whether the key event stops a register play, or its key stopped one. */
    private boolean stopRegisterPlay(KeyEvent keyEvent) {
        if (keysThatStoppedARegisterPlay.contains(keyEvent.key())) {
            if (keyEvent.isRelease()) {
                keysThatStoppedARegisterPlay.remove(keyEvent.key());
                // The press and the release can come before the next update: combos see each.
                clock.runAt(keyEvent.time(), modeController::updateBuiltInVirtualKeys);
            }
            return true;
        }
        if (!keyEvent.isPress() || osAutoRepeat(keyEvent) ||
            !registerPlayRunning() && pendingRegisterPlay == null)
            return false;
        keysThatStoppedARegisterPlay.add(keyEvent.key());
        pendingRegisterPlay = null;
        if (registerPlayRunning())
            macroPlayer.stop(submittedRegisterPlay.macro());
        clock.runAt(keyEvent.time(), modeController::updateBuiltInVirtualKeys);
        return true;
    }

    /** The platform ate these key events: the OS gets what they give it from mousemaster. */
    private void replayBufferedKeyEvents() {
        boolean pressesDropped = keyEventsWaitingForScan && !hintManager.bufferingKeyEvents() &&
                hintManager.lastScanFoundNoElement();
        while (!bufferedKeyEvents.isEmpty() && !hintManager.bufferingKeyEvents() &&
               !comboWatcher.commandsDeferred() && !macroPlayer.playingParallel() &&
               !macroPlayer.waitingBeforeNextMoves() && !registerPlayRunning()) {
            KeyEvent keyEvent = bufferedKeyEvents.removeFirst();
            // The end of the macro that the key waited for can ask for a play: the key stops it.
            clock.runAt(keyEvent.time(), modeController::updateBuiltInVirtualKeys);
            if (stopRegisterPlay(keyEvent))
                continue;
            if (!pressesDropped ||
                keyEvent.isRelease() && currentlyPressedKeys.containsKey(keyEvent.key())) {
                List<RunningRecording> recordingsBeforeKeyEvent =
                        List.copyOf(runningRecordingByRegisterName.values());
                replayKeyEvent(keyEvent, true);
                recordKeyEvent(recordingsBeforeKeyEvent, keyEvent);
            }
        }
        if (bufferedKeyEvents.isEmpty())
            keyEventsWaitingForScan = false;
    }

    /** A key of a macro that the combos of the key event start waits for its end, as a key of
     *  the keyboard does. */
    public boolean handlingKeyEvent() {
        return handlingKeyEvent;
    }

    /** A key event waits for the hints that it acts on: those of a build, or those of a scan
     *  that buffer-key-events-until-scan waits for. */
    public boolean waitingForHints() {
        return hintManager.hintMeshBuildRunning() || hintManager.bufferingKeyEvents();
    }

    private void recordKeyEvent(List<RunningRecording> recordingsBeforeKeyEvent,
                                KeyEvent keyEvent) {
        for (RunningRecording runningRecording : recordingsBeforeKeyEvent) {
            if (runningRecordingByRegisterName.get(runningRecording.recording.registerName()) !=
                runningRecording)
                continue;
            // A capture that started before the key event shows the screen before it.
            ScreenSettle screenSettle = runningRecording.screenSettle;
            screenSettle.addDoneCapture();
            if (screenSettle.changed())
                runningRecording.recording.screenChanged(screenSettle.lastChangeTime(),
                        screenSettle.changedAfterStill());
            runningRecording.recording.add(keyEvent);
            runningRecording.recording.updateKeptWait(keyEvent.time(), waitKept(keyEvent.time()));
            runningRecording.screenSettle = new ScreenSettle(null, keyEvent.time(), Duration.ZERO);
        }
    }

    public Set<String> recordingRegisterNames() {
        return runningRecordingByRegisterName.keySet();
    }

    public Key perKeyRecordingKey() {
        Key recordingKey = null;
        for (RunningRecording runningRecording : runningRecordingByRegisterName.values())
            if (hintManager.comboCompletingKeyIsolated(runningRecording.recording.registerName()))
                recordingKey = runningRecording.recording.comboCompletingKey();
        return recordingKey;
    }

    public void startRecording(String registerName, KeyEvent comboCompletingKeyEvent,
                               int multiplier) {
        stopRecording(registerName);
        runningRecordingByRegisterName.put(registerName, new RunningRecording(
                new Recording(registerName,
                        comboCompletingKeyEvent == null ? null : comboCompletingKeyEvent.key(),
                        comboWatcher.getMutatedMode().keepIdleWaitsInRecording()),
                Math.max(1, multiplier), macroPlayer.startingMacros(),
                hintManager.keepSettlesInRecording(registerName), clock.now()));
    }

    public void stopRecording(String registerName) {
        RunningRecording runningRecording = runningRecordingByRegisterName.remove(registerName);
        if (runningRecording == null || runningRecording.recording.empty())
            return;
        hintManager.setRegisterText(registerName, runningRecording.recording.comboCompletingKey(),
                runningRecording.recording.text());
        for (int run = 1; run < runningRecording.count; run++)
            for (KeyEvent keyEvent : runningRecording.recording.keyEvents(clock.now()))
                replayKeyEvent(keyEvent, true);
    }

    public void cancelRecording(String registerName) {
        runningRecordingByRegisterName.remove(registerName);
    }

    public void playRegister(String registerName, KeyEvent comboCompletingKeyEvent,
                              int multiplier) {
        replayRegisterName = registerName;
        replayComboCompletingKey =
                comboCompletingKeyEvent == null ? null : comboCompletingKeyEvent.key();
        playRegisterText(registerName, replayComboCompletingKey, multiplier);
    }

    public void replayRegister(String registerName, int multiplier) {
        if (registerName.equals(replayRegisterName))
            playRegisterText(registerName, replayComboCompletingKey, multiplier);
    }

    private void playRegisterText(String registerName, Key comboCompletingKey, int multiplier) {
        String text = hintManager.registerText(registerName, comboCompletingKey);
        if (text.isEmpty())
            return;
        Macro macro;
        try {
            macro = macroOutputParser.parse(registerName, text);
        }
        catch (IllegalArgumentException e) {
            logger.warn("Unable to play the text of " + registerName + ": " +
                        e.getMessage());
            return;
        }
        pendingRegisterPlay = new RegisterPlay(registerName,
                macro.resolve(new AliasResolution(Map.of())), comboCompletingKey,
                Math.max(1, multiplier));
    }

    public void typeRegister(String registerName, KeyEvent comboCompletingKeyEvent,
                             int multiplier) {
        Key comboCompletingKey =
                comboCompletingKeyEvent == null ? null : comboCompletingKeyEvent.key();
        String text = hintManager.registerText(registerName, comboCompletingKey);
        if (text.isEmpty())
            return;
        Macro macro = macroPlayer.typedTextMacro(registerName, text);
        if (macro == null) {
            logger.warn("Unable to type the text of " + registerName +
                        ": no key of the keyboard layout types one of its characters");
            return;
        }
        pendingRegisterPlay = new RegisterPlay(registerName,
                macro.resolve(new AliasResolution(Map.of())), comboCompletingKey,
                Math.max(1, multiplier));
    }

    private void submitPendingRegisterPlay() {
        // A pressed key would combine with the played keys, as Shift does with l.
        if (pendingRegisterPlay == null || !currentlyPressedKeys.isEmpty())
            return;
        submittedRegisterPlay = pendingRegisterPlay;
        pendingRegisterPlay = null;
        macroPlayer.submit(submittedRegisterPlay.macro(), null, submittedRegisterPlay.count());
    }

    /** From the press of a key that stopped a register play to its release. */
    public boolean registerPlayStopped() {
        return !keysThatStoppedARegisterPlay.isEmpty();
    }

    public boolean registerPlayPending() {
        return pendingRegisterPlay != null;
    }

    public boolean registerPlayRunning() {
        return submittedRegisterPlay != null &&
               macroPlayer.playing(submittedRegisterPlay.macro());
    }

    /** Null when no play of a register runs. */
    public String playingRegisterName() {
        return registerPlayRunning() ? submittedRegisterPlay.registerName() : null;
    }

    public Key registerPlayKey() {
        return registerPlayRunning() ? submittedRegisterPlay.key() : null;
    }

    public double registerPlayPercent() {
        return registerPlayRunning() ? macroPlayer.playPercent(submittedRegisterPlay.macro(),
                submittedRegisterPlay.count()) : 0;
    }

    /** A key of a register play waits for a scan: you typed it once the scan had read the
     *  screen. */
    public boolean registerPlayWaitingForScan() {
        return registerPlayRunning() && hintManager.waitingForUiElements();
    }

    /** A key event of a macro runs as a key event of the keyboard. The macro gave the OS its
     *  moves before this one. */
    public void macroKeyEvent(KeyEvent keyEvent, ResolvedMacro macro) {
        List<RunningRecording> recordingsBeforeKeyEvent = recordingsStartedBy(macro);
        replayKeyEvent(keyEvent, false);
        recordKeyEvent(recordingsBeforeKeyEvent, keyEvent);
    }

    public void macroKeyEventForOs(KeyEvent keyEvent, ResolvedMacro macro) {
        recordKeyEvent(recordingsStartedBy(macro), keyEvent);
    }

    private List<RunningRecording> recordingsStartedBy(ResolvedMacro macro) {
        return runningRecordingByRegisterName.values()
                                             .stream()
                                             .filter(runningRecording ->
                                                     runningRecording.startingMacros
                                                             .stream()
                                                             .anyMatch(startingMacro ->
                                                                     startingMacro == macro))
                                             .toList();
    }

    private void replayKeyEvent(KeyEvent keyEvent, boolean waitsForMacroMovesToOs) {
        clock.runAt(keyEvent.time(), () -> {
            switchModeAfterUnhandledKey();
            runEntryCombos();
            // Replayed key events come in one tick, the keys of the keyboard in several: each
            // one sees what the ones before it changed.
            modeController.updateBuiltInVirtualKeys();
        });
        boolean deferred = waitsForMacroMovesToOs && macroPlayer.osMovesWaiting();
        boolean eaten = processKeyEvent(keyEvent);
        if (eaten) {
            if (keyEvent.isRelease())
                keysPressedInOs.remove(keyEvent.key());
        }
        else if (deferred)
            sendOrDeferKeyEventsForOs(List.of(keyEvent));
        else
            sendKeyEventsForOsInOrder(List.of(keyEvent));
    }

    private void sendOrDeferKeyEventsForOs(List<KeyEvent> keyEventsForOs) {
        if (macroPlayer.osMovesWaiting())
            macroPlayer.deferKeyEventsForOs(keyEventsForOs);
        else
            sendKeyEventsForOsInOrder(keyEventsForOs);
    }

    public void macroMovesSentToOs(List<ResolvedMacroMove> moves) {
        List<Key> pressedKeys = moves.stream()
                .filter(move -> move instanceof ResolvedKeyMacroMove keyMove && keyMove.press())
                .map(move -> ((ResolvedKeyMacroMove) move).key())
                .toList();
        if (moves.stream().anyMatch(move -> move instanceof StringMacroMove))
            hintManager.inputSentToApp();
        else if (!pressedKeys.isEmpty())
            hintManager.keyPressesSentToApp(pressedKeys);
    }

    public void sendKeyEventsForOsInOrder(List<KeyEvent> keyEventsForOs) {
        keyRegurgitator.regurgitate(keyEventsForOs);
        updateKeysPressedInOs(keyEventsForOs);
        List<Key> pressedKeys =
                keyEventsForOs.stream().filter(KeyEvent::isPress).map(KeyEvent::key).toList();
        if (!pressedKeys.isEmpty())
            hintManager.keyPressesSentToApp(pressedKeys);
    }

    /** The OS gets keyEventsForOs now. */
    private void updateKeysPressedInOs(List<KeyEvent> keyEventsForOs) {
        for (KeyEvent keyEventForOs : keyEventsForOs) {
            if (keyEventForOs.isPress())
                keysPressedInOs.add(keyEventForOs.key());
            else
                keysPressedInOs.remove(keyEventForOs.key());
        }
    }

    /** The OS repeats a held key as presses: a repeat is not a new press. */
    private boolean osAutoRepeat(KeyEvent keyEvent) {
        return keyEvent.isPress() && currentlyPressedKeys.containsKey(keyEvent.key());
    }

    /** Returns whether the key event is eaten. The repeats and the waits that end before the
     *  key run first. */
    private boolean processKeyEvent(KeyEvent keyEvent) {
        return clock.getAt(keyEvent.time(), () -> {
            keyRepeat.update();
            updateCombosAtWaitEnds();
            updateCombos(0);
            boolean osAutoRepeat = osAutoRepeat(keyEvent);
            lastOsAutoRepeat = osAutoRepeat ? keyEvent : null;
            handlingKeyEvent = true;
            boolean eaten = singleKeyEvent(keyEvent);
            handlingKeyEvent = false;
            if (!osAutoRepeat) {
                if (keyEvent.isPress())
                    keyRepeat.press(keyEvent.key(), eaten);
                else
                    keyRepeat.stop(keyEvent.key());
                lastKeyEvents.add(new KeyEventAndEaten(keyEvent, eaten));
                Instant cutoff = keyEvent.time().minus(lastKeyEventsRetainDuration);
                while (lastKeyEvents.size() > lastKeyEventsMinRetainCount &&
                       lastKeyEvents.getFirst().event().time().isBefore(cutoff))
                    lastKeyEvents.removeFirst();
            }
            runEntryCombos();
            macroPlayer.playWaitingMoves(hintManager.commandFailed());
            updateUnhandledKeyTime();
            return eaten;
        });
    }

    public record KeyEventAndEaten(KeyEvent event, boolean eaten) {
        @Override
        public String toString() {
            return prefix() + event.key();
        }

        private String prefix() {
            if (event.isRelease())
                return "-";
            return eaten ? "+" : "#";
        }
    }

    public List<KeyEventAndEaten> lastKeyEvents() {
        return lastKeyEvents;
    }

    /** Returns whether the key event is eaten. */
    private boolean singleKeyEvent(KeyEvent keyEvent) {
        macroPlayer.newKeyEvent();
        hintManager.resetCommandFailed();
        hintManager.resetCycleWrapped();
        hintManager.resetRangeLost();
        Key key = keyEvent.key();
        PressKeyEventProcessingSet processingSet = currentlyPressedKeys.get(key);
        if (keyEvent instanceof KeyEvent.PressKeyEvent pressEvent) {
            if (processingSet == null) {
                if (!pressingUnhandledKey()) {
                    KeyEventMatch keyEventMatch = comboWatcher.matchKeyEvent(keyEvent);
                    sendOrDeferKeyEventsForOs(
                            buildDeadComboRegurgitates(keyEvent, keyEventMatch.processingSet()));
                    PressKeyEventProcessingSet comboWatcherProcessingSet =
                            comboWatcher.runKeyEvent(keyEventMatch);
                    Map<Combo, PressKeyEventProcessing> processingByCombo =
                            new HashMap<>(comboWatcherProcessingSet.processingByCombo());
                    processingSet = new PressKeyEventProcessingSet(processingByCombo,
                            new HashMap<>(comboWatcherProcessingSet.matchByCombo()));
                }
                else {
                    processingSet = new PressKeyEventProcessingSet(Map.of(), Map.of());
                    sendOrDeferKeyEventsForOs(buildDeadComboRegurgitates(keyEvent, processingSet));
                }
                currentlyPressedKeys.put(key, processingSet);
                macroPlayer.clearEarlyRelease(key);
                macroPlayer.clearDeferredRelease(key);
                if (processingSet.mustBeEaten()) {
                    eatenKeys.put(key, new Eat(pressEvent, null, processingSet));
                }
                if (processingSet.isPartOfCompletedComboSequence()) {
                    markOtherKeysOfTheseCombosAsCompleted(
                            processingSet.partOfCompletedComboSequenceCombosWithMatches(), false);
                    clearFullyCompletedEatenKeys();
                }
                if (processingSet.isComboPreparationBreaker()) {
                    comboWatcher.reset(key);
                }
            }
            boolean mustBeEaten = processingSet.mustBeEaten() ||
                                  macroPlayer.isKeyPressedByMacro(key);
            if (!mustBeEaten)
                macroPlayer.keyPressedNotEaten(key);
            return mustBeEaten;
        }
        else {
            KeyEvent.ReleaseKeyEvent releaseEvent = (KeyEvent.ReleaseKeyEvent) keyEvent;
            eatenKeys.computeIfPresent(key, (eatenKey, eat) ->
                    new Eat(eat.press(), releaseEvent, eat.processingSet()));
            if (processingSet != null) {
                macroPlayer.recordEarlyRelease(key);
                if (processingSet.handled() ||
                    processingSet.isPartOfUnpressedComboPreconditionOnly()) {
                    List<KeyEvent> regurgitates = List.of();
                    // Avoid passing release event to comboWatcher if the key was a combo preparation breaker.
                    // We could add a property for choosing whether we want to ignore
                    // the release of the combo preparation breaker key. But for now,
                    // we always ignore it.
                    if (!processingSet.isComboPreparationBreaker()) {
                        if (processingSet.isPartOfCombo() ||
                            processingSet.isIgnoredByLeadingWait()) {
                            KeyEventMatch keyEventMatch = comboWatcher.matchKeyEvent(keyEvent);
                            regurgitates = buildDeadComboRegurgitates(keyEvent,
                                    keyEventMatch.processingSet());
                            sendOrDeferKeyEventsForOs(regurgitates);
                            PressKeyEventProcessingSet releaseProcessingSet =
                                    comboWatcher.runKeyEvent(keyEventMatch);
                            if (releaseProcessingSet.isPartOfCompletedComboSequence()) {
                                for (Map.Entry<Combo, PressKeyEventProcessing> entry : releaseProcessingSet.processingByCombo()
                                                                                                           .entrySet()) {
                                    // Mark current combo as completed (so it is not regurgitated, e.g. +rightalt -rightalt).
                                    processingSet.processingByCombo()
                                                 .compute(entry.getKey(),
                                                         (combo, existingProcessing) -> {
                                                             return existingProcessing ==
                                                                    null ?
                                                                     entry.getValue() :
                                                                     PressKeyEventProcessing.partOfComboSequence(
                                                                             existingProcessing.mustBeEaten(),
                                                                             entry.getValue()
                                                                                  .isPartOfCompletedComboSequence(),
                                                                             existingProcessing.isComboPreparationBreaker()
                                                                             || entry.getValue().isComboPreparationBreaker());
                                                         });
                                }
                                markOtherKeysOfTheseCombosAsCompleted(
                                        releaseProcessingSet.partOfCompletedComboSequenceCombosWithMatches(),
                                        false);
                                clearFullyCompletedEatenKeys();
                            }
                        }
                        if (processingSet.isComboPreparationBreaker()) {
                            comboWatcher.reset(key);
                        }
                    }
                    PressKeyEventProcessingSet pressedProcessingSet = currentlyPressedKeys.remove(key);
//                    logger.info("Removed key " + key, new Exception());
                    boolean macroHoldsKey = macroPlayer.isKeyPressedByMacro(key);
                    boolean mustBeEaten;
                    if (macroHoldsKey && macroPlayer.macroSendingToOs()) {
                        // Macro is still executing — eat the release and defer it
                        // so the key stays held for subsequent macro parallels.
                        mustBeEaten = pressedProcessingSet.mustBeEaten();
                        if (mustBeEaten)
                            macroPlayer.deferUserRelease(key);
                    }
                    else {
                        mustBeEaten =
                                !macroHoldsKey &&
                                pressedProcessingSet.mustBeEaten();
                    }
                    // Track released eaten keys that are part of a partial combo
                    // for future regurgitation if the combo fails.
                    if (mustBeEaten &&
                        !pressedProcessingSet.isPartOfCompletedComboSequenceAndMustBeEaten()) {
                        Eat existingEat = eatenKeys.get(key);
                        eatenKeys.put(key, new Eat(existingEat == null ? null : existingEat.press(),
                                releaseEvent, pressedProcessingSet));
                    }
                    if (!mustBeEaten)
                        macroPlayer.keyReleasedNotEaten(key);
                    // A release that is not eaten reaches the OS before the regurgitated press.
                    return mustBeEaten || releases(regurgitates, key);
                }
                else {
                    currentlyPressedKeys.remove(key);
//                    logger.info("Removed key " + key, new Exception());
                    macroPlayer.keyReleasedNotEaten(key);
                    List<KeyEvent> regurgitates = buildRegurgitates(Set.of());
                    sendOrDeferKeyEventsForOs(regurgitates);
                    return releases(regurgitates, key);
                }
            }
            else {
                macroPlayer.keyReleasedNotEaten(key);
                return false;
            }
        }
    }

    /**
     * The eaten keys whose combos the key event ended. The OS gets them before the commands of
     * the key event run: the user pressed these keys first.
     */
    private List<KeyEvent> buildDeadComboRegurgitates(KeyEvent keyEvent,
                                                      PressKeyEventProcessingSet processingSet) {
        List<KeyEvent> regurgitates = new ArrayList<>();
        if (keyEvent.isPress())
            regurgitates.addAll(buildPressRegurgitates(processingSet));
        else if (!processingSet.handled())
            // No combo recognizes the release: the combo system lost track of this key.
            regurgitates.addAll(buildRegurgitates(Set.of()));
        regurgitates.addAll(handleDeadEatingCombos(computeDeadCombos(processingSet)));
        return regurgitates;
    }

    private static boolean releases(List<KeyEvent> keyEvents, Key key) {
        return keyEvents.stream()
                        .anyMatch(keyEvent -> keyEvent.isRelease() && keyEvent.key().equals(key));
    }

    private boolean markOtherKeysOfTheseCombosAsCompleted(List<ComboAndMatch> completedCombos,
                                                          boolean forceIsComboPreparationBreaker) {
        boolean completedCombosHavePressedKeys = false;
        for (ComboAndMatch comboAndMatch : completedCombos) {
            Combo combo = comboAndMatch.combo();
            ComboSequenceMatch match = comboAndMatch.match();
            // Collect all keys that were pressed at any point during the combo
            // (not just keys still pressed at the end), so that keys pressed
            // and released during the combo (e.g. +space +n -space -n) are also
            // marked as completed and not regurgitated.
            Set<Key> pressedKeysInCompletedCombo = new HashSet<>();
            for (ResolvedKeyComboMove move : match.matchedKeyMoves()) {
                if (move.isPress())
                    pressedKeysInCompletedCombo.add(move.eventKey());
            }
            // Absorbed pressed keys (e.g. +d in {+a -a +b -b +{d}}) are also
            // part of the completed combo and should not be regurgitated.
            pressedKeysInCompletedCombo.addAll(match.absorbedPressedKeys());
            completedCombosHavePressedKeys |= !pressedKeysInCompletedCombo.isEmpty();

            for (Key key : pressedKeysInCompletedCombo) {
                PressKeyEventProcessingSet processingSet = currentlyPressedKeys.get(key);
                if (processingSet == null) {
                    Eat eat = eatenKeys.get(key);
                    if (eat != null)
                        processingSet = eat.processingSet();
                }
                if (processingSet == null)
                    continue;
                Map<Combo, PressKeyEventProcessing> processingByCombo =
                        processingSet.processingByCombo();
                PressKeyEventProcessing processing = processingByCombo.get(combo);
                // Can be null with (when going from temp-screen-snap-mode.to.idle-mode,
                // , is pressed and idle-mode's alttab combo is not registered for +rightalt):
                // idle-mode.remapping.alttab=+rightalt-0 +, | _{rightalt} +, -> +leftalt +tab -tab -leftalt
                // temp-screen-snap-mode.remapping.alttab=_{rightalt} +, -> +leftalt +tab -tab -leftalt
                // temp-screen-snap-mode.to.idle-mode=_{rightalt} +,
                // Better solution could be to create the missing processing for that key.
                if (processing != null)
                    processingByCombo.put(combo,
                            PressKeyEventProcessing.partOfComboSequence(
                                    processing.mustBeEaten(), true,
                                    processing.isComboPreparationBreaker() || forceIsComboPreparationBreaker));
            }
        }
        return completedCombosHavePressedKeys;
    }

    /** The eaten keys that no combo of the pressed key uses. */
    private List<KeyEvent> buildPressRegurgitates(PressKeyEventProcessingSet processingSet) {
        if (!processingSet.isPartOfComboSequence())
            return buildRegurgitates(Set.of());
        return buildRegurgitates(processingSet.processingByCombo().keySet());
    }

    /**
     * Builds a regurgitation list in press order from eatenKeys.
     * @param retainCombos skip keys associated with these combos (pass empty set for all)
     */
    private List<KeyEvent> buildRegurgitates(Set<Combo> retainCombos) {
        if (eatenKeys.isEmpty())
            return List.of();
        List<KeyEvent> regurgitates = new ArrayList<>();
        Set<Key> keysToRemove = new HashSet<>();
        for (Map.Entry<Key, Eat> entry : eatenKeys.entrySet()) {
            Key eatenKey = entry.getKey();
            Eat eat = entry.getValue();
            PressKeyEventProcessingSet processingSet = eat.processingSet();
            if (!retainCombos.isEmpty() &&
                processingSet.processingByCombo().entrySet().stream()
                   .anyMatch(e -> retainCombos.contains(e.getKey()) &&
                                  e.getValue().mustBeEaten()))
                continue;
            if (eat.release() != null)
                keysToRemove.add(eatenKey);
            addRegurgitate(processingSet, regurgitates, eat.press(), eat.release());
        }
        keysToRemove.forEach(eatenKeys::remove);
        return regurgitates;
    }

    /** press is null when the OS got it, and release is null while the user holds the key. */
    private void addRegurgitate(PressKeyEventProcessingSet processingSet,
                                List<KeyEvent> regurgitates, KeyEvent.PressKeyEvent press,
                                KeyEvent.ReleaseKeyEvent release) {
        // One of the combo is mustBeEaten, and there is no mustBeEaten combo that is completed.
        if (processingSet.mustBeEaten() && !processingSet.isPartOfCompletedComboSequenceAndMustBeEaten()) {
            if (press != null) {
                regurgitates.add(press);
                keyRepeat.stop(press.key());
            }
            if (release != null)
                regurgitates.add(release);
            // Change the key's processing to must not be eaten
            // so that it cannot be regurgitated a second time.
            for (Map.Entry<Combo, PressKeyEventProcessing> entry : Set.copyOf(
                    processingSet.processingByCombo().entrySet())) {
                Combo combo = entry.getKey();
                PressKeyEventProcessing processing = entry.getValue();
                if (processing.isPartOfComboSequence())
                    processingSet.processingByCombo()
                                 .put(combo,
                                         PressKeyEventProcessing.partOfComboSequence(
                                                 false,
                                                 processing.isPartOfCompletedComboSequence(),
                                                 false));
            }
        }
    }

    public boolean pressingUnhandledKey() {
        for (PressKeyEventProcessingSet processingSet : currentlyPressedKeys.values()) {
            if (!processingSet.handled())
                return true;
        }
        return false;
    }

    /**
     * Used for mode-after-unhandled-key-press and active indicator, where we care about
     * the current mode's perspective.
     */
    public boolean pressingUnhandledKeyInCurrentMode() {
        for (Map.Entry<Key, PressKeyEventProcessingSet> entry : currentlyPressedKeys.entrySet()) {
            PressKeyEventProcessingSet processingSet = entry.getValue();
            if (!processingSet.handled())
                return true;
            if (processingSet.isPartOfPressedComboPreconditionOnly() &&
                !comboWatcher.isCurrentModePressedPreconditionKey(entry.getKey()))
                return true;
        }
        return false;
    }

    public void clearUnhandledKeyTime() {
        unhandledKeyTime = null;
    }

    /**
     * True if the user holds the key and the OS got its press. A key event that waits for a
     * macro changes this when the macro sends it, not when the combos decide that it passes.
     */
    public boolean osHasPress(Key key) {
        return keysPressedInOs.contains(key);
    }

    /**
     * Find combos that are eating in some eaten key's processing set
     * but no longer viable in the latest processing set.
     */
    private Set<Combo> computeDeadCombos(PressKeyEventProcessingSet latestProcessingSet) {
        Set<Combo> viableCombos = new HashSet<>();
        for (Map.Entry<Combo, PressKeyEventProcessing> entry :
                latestProcessingSet.processingByCombo().entrySet()) {
            if (entry.getValue().isPartOfComboSequence())
                viableCombos.add(entry.getKey());
        }
        Set<Combo> deadCombos = new HashSet<>();
        for (Eat eat : eatenKeys.values()) {
            for (Map.Entry<Combo, PressKeyEventProcessing> entry :
                    eat.processingSet().processingByCombo().entrySet()) {
                if (entry.getValue().isPartOfComboSequenceMustBeEaten() &&
                    !viableCombos.contains(entry.getKey())) {
                    deadCombos.add(entry.getKey());
                }
            }
        }
        return deadCombos;
    }

    /**
     * For each eaten key, check if any eating combos are in deadCombos.
     * If ALL eating combos are dead, regurgitate the key.
     * If some are dead but others remain, mark dead ones as non-eating.
     */
    private List<KeyEvent> handleDeadEatingCombos(Set<Combo> deadCombos) {
        if (eatenKeys.isEmpty() || deadCombos.isEmpty()) return List.of();
        List<KeyEvent> regurgitates = new ArrayList<>();
        for (Map.Entry<Key, Eat> entry : eatenKeys.entrySet()) {
            Key eatenKey = entry.getKey();
            Eat eat = entry.getValue();
            PressKeyEventProcessingSet ps = eat.processingSet();
            // Check if any viable (non-dead) eating combo remains.
            boolean hasViableEatingCombo = ps.processingByCombo().entrySet()
                    .stream()
                    .anyMatch(e -> e.getValue().isPartOfComboSequenceMustBeEaten()
                                && !deadCombos.contains(e.getKey()));
            if (!hasViableEatingCombo && ps.mustBeEaten()) {
                // All eating combos are dead. Regurgitate.
                addRegurgitate(ps, regurgitates, eat.press(), eat.release());
            }
            else {
                // Mark dead combos as non-eating for clearFullyCompletedEatenKeys.
                for (Map.Entry<Combo, PressKeyEventProcessing> ce :
                        ps.processingByCombo().entrySet()) {
                    if (ce.getValue().isPartOfComboSequenceMustBeEaten() &&
                        deadCombos.contains(ce.getKey())) {
                        ce.setValue(PressKeyEventProcessing.partOfComboSequence(
                                false,
                                ce.getValue().isPartOfCompletedComboSequence(),
                                ce.getValue().isComboPreparationBreaker()));
                    }
                }
            }
        }
        return regurgitates;
    }

    /**
     * Remove eaten keys only when all their eating combos are completed.
     * Keys with any in-progress eating combo remain for potential regurgitation.
     * Non-eating combos do not prevent removal.
     */
    private void clearFullyCompletedEatenKeys() {
        eatenKeys.entrySet().removeIf(entry ->
                entry.getValue().processingSet().processingByCombo().values().stream()
                     .allMatch(p -> !p.isPartOfComboSequence() ||
                                    p.isPartOfCompletedComboSequence() ||
                                    !p.mustBeEaten()));
    }

}
