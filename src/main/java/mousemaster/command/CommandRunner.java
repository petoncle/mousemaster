package mousemaster.command;

import mousemaster.animation.AnimationPlayer;
import mousemaster.hint.HintManager;
import mousemaster.keyboard.AliasResolution;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyEvent;
import mousemaster.keyboard.KeyboardManager;
import mousemaster.macro.CommandMacroMove;
import mousemaster.macro.Macro;
import mousemaster.macro.MacroMoveDestination;
import mousemaster.macro.MacroPlayer;
import mousemaster.mode.ModeController;
import mousemaster.mouse.MouseManager;
import mousemaster.ocr.RecognizedText.TextObject;
import mousemaster.pattern.ReplacedMatches;
import mousemaster.platform.Platform;
import mousemaster.register.TextConversion;

import static mousemaster.command.Command.*;

public class CommandRunner {

    private ModeController modeController;
    private final MouseManager mouseManager;
    private final HintManager hintManager;
    private final Platform platform;
    private MacroPlayer macroPlayer;
    private KeyboardManager keyboardManager;
    private AnimationPlayer animationPlayer;

    public CommandRunner(MouseManager mouseManager, HintManager hintManager,
                         Platform platform) {
        this.mouseManager = mouseManager;
        this.hintManager = hintManager;
        this.platform = platform;
    }

    public void setModeController(ModeController modeController) {
        this.modeController = modeController;
    }

    public void setMacroPlayer(MacroPlayer macroPlayer) {
        this.macroPlayer = macroPlayer;
    }

    public void setKeyboardManager(KeyboardManager keyboardManager) {
        this.keyboardManager = keyboardManager;
    }

    public void setAnimationPlayer(AnimationPlayer animationPlayer) {
        this.animationPlayer = animationPlayer;
    }

    public boolean mouseJumping() {
        return mouseManager.jumping();
    }

    public boolean commandRunning() {
        return movingOrWheeling() || mouseManager.leftPressing() ||
               mouseManager.middlePressing() || mouseManager.rightPressing();
    }

    public boolean movingOrWheeling() {
        return mouseManager.moving() || mouseManager.wheeling() || hintManager.targetMoving() ||
               hintManager.hotspotsMoving();
    }

    public boolean macroRunning() {
        return macroPlayer.playing();
    }

    public boolean macroRunningWithoutHolding(Key key) {
        return macroPlayer.playingWithoutHolding(key);
    }

    public boolean macroWaitingWhileHolding(Key key) {
        return macroPlayer.waitingWhileHolding(key);
    }

    /**
     * A macro plays n times when nothing in it takes the multiplier: its keys go to the OS, and
     * its commands do not take the multiplier.
     */
    public static boolean takesMultiplier(Command command) {
        if (command instanceof MacroCommand macroCommand)
            return macroCommand.macro().moves().allMatch(move ->
                    move instanceof CommandMacroMove commandMove ?
                            !takesMultiplier(commandMove.command()) :
                            move.destination() == MacroMoveDestination.OS);
        return command instanceof ConvertRegisterText convertRegisterText &&
               convertRegisterText.conversion().takesMultiplier() ||
               command instanceof MoveTargetToNextObjectStart ||
               command instanceof MoveTargetToPreviousObjectStart ||
               command instanceof MoveTargetToNextObjectEnd ||
               command instanceof MoveTargetToPreviousObjectEnd ||
               command instanceof MoveTargetToObjectStart ||
               command instanceof MoveTargetToObjectEnd ||
               command instanceof MoveTargetToObjectMiddle ||
               command instanceof MoveTargetToObjectColumn ||
               command instanceof MoveTargetToFirstObject ||
               command instanceof MoveTargetToMiddleObject ||
               command instanceof MoveTargetToLastObject ||
               command instanceof MoveTargetToBracketOuterStart ||
               command instanceof MoveTargetToBracketOuterEnd ||
               command instanceof MoveRangeToObject ||
               command instanceof MoveRangeToBracketPair ||
               command instanceof MoveRangeToQuotes ||
               command instanceof MoveRangeToTag ||
               command instanceof MoveRangeToMatch ||
               command instanceof WheelToViewportCenter || command instanceof WheelToViewportTop ||
               command instanceof WheelToViewportBottom ||
               command instanceof MoveToFirstHint || command instanceof MoveTargetToFirstHint ||
               command instanceof MoveTargetToSavedPosition ||
               command instanceof CycleNextHint || command instanceof CyclePreviousHint ||
               command instanceof CycleNextPosition ||
               command instanceof CyclePreviousPosition ||
               command instanceof CycleFirstPosition || command instanceof CycleLastPosition ||
               command instanceof CycleNextPattern || command instanceof CyclePreviousPattern ||
               command instanceof CycleFirstPattern || command instanceof CycleLastPattern ||
               command instanceof MoveCaretToNextObjectStart ||
               command instanceof MoveCaretToPreviousObjectStart ||
               command instanceof MoveCaretToNextObjectEnd ||
               command instanceof MoveCaretToPreviousObjectEnd ||
               command instanceof MoveCaretToObjectStart ||
               command instanceof MoveCaretToObjectEnd ||
               command instanceof DeleteFieldToNextObjectStart ||
               command instanceof DeleteFieldToPreviousObjectStart ||
               command instanceof DeleteFieldToNextObjectEnd ||
               command instanceof DeleteFieldToPreviousObjectEnd ||
               command instanceof DeleteFieldToObjectStart ||
               command instanceof DeleteFieldToObjectEnd ||
               command instanceof UndoField || command instanceof RedoField ||
               command instanceof CycleNextFieldText || command instanceof CyclePreviousFieldText ||
               command instanceof CycleNextCompletion || command instanceof CyclePreviousCompletion ||
               command instanceof NudgeUp || command instanceof NudgeDown ||
               command instanceof NudgeLeft || command instanceof NudgeRight ||
               command instanceof NudgeTargetUp || command instanceof NudgeTargetDown ||
               command instanceof NudgeTargetLeft || command instanceof NudgeTargetRight ||
               command instanceof NudgeHotspotsUp || command instanceof NudgeHotspotsDown ||
               command instanceof NudgeHotspotsLeft || command instanceof NudgeHotspotsRight ||
               command instanceof NudgeWheelUp || command instanceof NudgeWheelDown ||
               command instanceof NudgeWheelLeft || command instanceof NudgeWheelRight ||
               command instanceof StartRecording || command instanceof PlayRegister ||
               command instanceof ReplayRegister || command instanceof TypeRegister;
    }

    public void run(Command command, KeyEvent comboCompletingKeyEvent, int multiplier) {
        Key comboCompletingKey =
                comboCompletingKeyEvent == null ? null : comboCompletingKeyEvent.key();
        switch (command) {
            // @formatter:off
            case SwitchMode switchMode -> modeController.switchMode(switchMode.modeName());

            case StartMoveUp startMoveUp -> mouseManager.startMoveUp();
            case StartMoveDown startMoveDown -> mouseManager.startMoveDown();
            case StartMoveLeft startMoveLeft -> mouseManager.startMoveLeft();
            case StartMoveRight startMoveRight -> mouseManager.startMoveRight();

            case StopMoveUp stopMoveUp -> mouseManager.stopMoveUp();
            case StopMoveDown stopMoveDown -> mouseManager.stopMoveDown();
            case StopMoveLeft stopMoveLeft -> mouseManager.stopMoveLeft();
            case StopMoveRight stopMoveRight -> mouseManager.stopMoveRight();

            case StartMoveTargetUp startMoveTargetUp -> hintManager.startMoveTargetUp();
            case StartMoveTargetDown startMoveTargetDown -> hintManager.startMoveTargetDown();
            case StartMoveTargetLeft startMoveTargetLeft -> hintManager.startMoveTargetLeft();
            case StartMoveTargetRight startMoveTargetRight -> hintManager.startMoveTargetRight();

            case StopMoveTargetUp stopMoveTargetUp -> hintManager.stopMoveTargetUp();
            case StopMoveTargetDown stopMoveTargetDown -> hintManager.stopMoveTargetDown();
            case StopMoveTargetLeft stopMoveTargetLeft -> hintManager.stopMoveTargetLeft();
            case StopMoveTargetRight stopMoveTargetRight -> hintManager.stopMoveTargetRight();

            case StartMoveHotspotsUp startMoveHotspotsUp -> hintManager.startMoveHotspotsUp();
            case StartMoveHotspotsDown startMoveHotspotsDown -> hintManager.startMoveHotspotsDown();
            case StartMoveHotspotsLeft startMoveHotspotsLeft -> hintManager.startMoveHotspotsLeft();
            case StartMoveHotspotsRight startMoveHotspotsRight -> hintManager.startMoveHotspotsRight();

            case StopMoveHotspotsUp stopMoveHotspotsUp -> hintManager.stopMoveHotspotsUp();
            case StopMoveHotspotsDown stopMoveHotspotsDown -> hintManager.stopMoveHotspotsDown();
            case StopMoveHotspotsLeft stopMoveHotspotsLeft -> hintManager.stopMoveHotspotsLeft();
            case StopMoveHotspotsRight stopMoveHotspotsRight -> hintManager.stopMoveHotspotsRight();

            case PressLeft pressLeft -> mouseManager.pressLeft();
            case PressMiddle pressMiddle -> mouseManager.pressMiddle();
            case PressRight pressRight -> mouseManager.pressRight();

            case ReleaseLeft releaseLeft -> mouseManager.releaseLeft();
            case ReleaseMiddle releaseMiddle -> mouseManager.releaseMiddle();
            case ReleaseRight releaseRight -> mouseManager.releaseRight();

            case ToggleLeft toggleLeft -> mouseManager.toggleLeft();
            case ToggleMiddle toggleMiddle -> mouseManager.toggleMiddle();
            case ToggleRight toggleRight -> mouseManager.toggleRight();

            case StartWheelUp startWheelUp -> mouseManager.startWheelUp();
            case StartWheelDown startWheelDown -> mouseManager.startWheelDown();
            case StartWheelLeft startWheelLeft -> mouseManager.startWheelLeft();
            case StartWheelRight startWheelRight -> mouseManager.startWheelRight();

            case StopWheelUp stopWheelUp -> mouseManager.stopWheelUp();
            case StopWheelDown stopWheelDown -> mouseManager.stopWheelDown();
            case StopWheelLeft stopWheelLeft -> mouseManager.stopWheelLeft();
            case StopWheelRight stopWheelRight -> mouseManager.stopWheelRight();

            case ShrinkOverlayUp shrinkOverlayUp -> hintManager.shrinkOverlayUp();
            case ShrinkOverlayDown shrinkOverlayDown -> hintManager.shrinkOverlayDown();
            case ShrinkOverlayLeft shrinkOverlayLeft -> hintManager.shrinkOverlayLeft();
            case ShrinkOverlayRight shrinkOverlayRight -> hintManager.shrinkOverlayRight();

            case MoveOverlayToAreaAbove moveOverlayToAreaAbove -> hintManager.moveOverlayToAreaAbove();
            case MoveOverlayToAreaBelow moveOverlayToAreaBelow -> hintManager.moveOverlayToAreaBelow();
            case MoveOverlayToAreaLeft moveOverlayToAreaLeft -> hintManager.moveOverlayToAreaLeft();
            case MoveOverlayToAreaRight moveOverlayToAreaRight -> hintManager.moveOverlayToAreaRight();
            case Scan scan -> hintManager.scan();

            case MoveToTarget moveToTarget -> hintManager.moveToTarget();
            case MoveToLastSelectedHint moveToLastSelectedHint -> hintManager.moveToLastSelectedHint();
            case MoveToOverlayCenter moveToOverlayCenter -> hintManager.moveToOverlayCenter();
            case MoveToFirstHint moveToFirstHint -> hintManager.moveToFirstHint(multiplier);
            case MoveToRangeStart moveToRangeStart -> hintManager.moveToRangeStart();
            case MoveToRangeEnd moveToRangeEnd -> hintManager.moveToRangeEnd();
            case MoveToCellCenter moveToCellCenter -> hintManager.moveToCellCenter();
            case MoveToCellTop moveToCellTop -> hintManager.moveToCellTop();
            case MoveToCellBottom moveToCellBottom -> hintManager.moveToCellBottom();
            case MoveToCellLeft moveToCellLeft -> hintManager.moveToCellLeft();
            case MoveToCellRight moveToCellRight -> hintManager.moveToCellRight();

            case MoveTargetToMouse moveTargetToMouse -> hintManager.moveTargetToMouse();
            case MoveTargetToChangeStart moveTargetToChangeStart ->
                    hintManager.moveTargetToChangeStart();
            case MoveTargetToChangeEnd moveTargetToChangeEnd -> hintManager.moveTargetToChangeEnd();
            case MoveTargetToLastSelectedHint moveTargetToLastSelectedHint -> hintManager.moveTargetToLastSelectedHint();
            case MoveTargetToOverlayCenter moveTargetToOverlayCenter -> hintManager.moveTargetToOverlayCenter();
            case MoveTargetToFirstHint moveTargetToFirstHint -> hintManager.moveTargetToFirstHint(multiplier);
            case MoveTargetToSavedPosition moveTargetToSavedPosition ->
                    hintManager.moveTargetToSavedPosition(moveTargetToSavedPosition.forward(),
                            multiplier);
            case MoveTargetToCellCenter moveTargetToCellCenter -> hintManager.moveTargetToCellCenter();
            case MoveTargetToCellTop moveTargetToCellTop -> hintManager.moveTargetToCellTop();
            case MoveTargetToCellBottom moveTargetToCellBottom -> hintManager.moveTargetToCellBottom();
            case MoveTargetToCellLeft moveTargetToCellLeft -> hintManager.moveTargetToCellLeft();
            case MoveTargetToCellRight moveTargetToCellRight -> hintManager.moveTargetToCellRight();
            case MoveTargetToNextObjectStart moveTargetToNextObjectStart -> hintManager.moveTargetToNextObjectStart(moveTargetToNextObjectStart.textObject(), multiplier);
            case MoveTargetToPreviousObjectStart moveTargetToPreviousObjectStart -> hintManager.moveTargetToPreviousObjectStart(moveTargetToPreviousObjectStart.textObject(), multiplier);
            case MoveTargetToNextObjectEnd moveTargetToNextObjectEnd -> hintManager.moveTargetToNextObjectEnd(moveTargetToNextObjectEnd.textObject(), multiplier);
            case MoveTargetToPreviousObjectEnd moveTargetToPreviousObjectEnd -> hintManager.moveTargetToPreviousObjectEnd(moveTargetToPreviousObjectEnd.textObject(), multiplier);
            case MoveTargetToObjectStart moveTargetToObjectStart -> hintManager.moveTargetToObjectStart(moveTargetToObjectStart.textObject(), multiplier);
            case MoveTargetToObjectEnd moveTargetToObjectEnd -> hintManager.moveTargetToObjectEnd(moveTargetToObjectEnd.textObject(), multiplier);
            case MoveTargetToObjectMiddle moveTargetToObjectMiddle -> hintManager.moveTargetToObjectMiddle(moveTargetToObjectMiddle.textObject(), multiplier);
            case MoveTargetToObjectColumn moveTargetToObjectColumn -> hintManager.moveTargetToObjectColumn(moveTargetToObjectColumn.textObject(), multiplier);
            case MoveTargetToFirstObject moveTargetToFirstObject -> hintManager.moveTargetToFirstObject(moveTargetToFirstObject.textObject(), multiplier);
            case MoveTargetToMiddleObject moveTargetToMiddleObject -> hintManager.moveTargetToMiddleObject(moveTargetToMiddleObject.textObject(), multiplier);
            case MoveTargetToLastObject moveTargetToLastObject -> hintManager.moveTargetToLastObject(moveTargetToLastObject.textObject(), multiplier);
            case MoveTargetToMatchingBracket moveTargetToMatchingBracket -> hintManager.moveTargetToMatchingBracket();
            case MoveTargetToBracketOuterStart moveTargetToBracketOuterStart -> hintManager.moveTargetToBracketOuterStart(moveTargetToBracketOuterStart.bracketPair(), multiplier);
            case MoveTargetToBracketOuterEnd moveTargetToBracketOuterEnd -> hintManager.moveTargetToBracketOuterEnd(moveTargetToBracketOuterEnd.bracketPair(), multiplier);
            case MoveTargetToRangeStart moveTargetToRangeStart -> hintManager.moveTargetToRangeStart();
            case MoveTargetToRangeEnd moveTargetToRangeEnd -> hintManager.moveTargetToRangeEnd();
            case MoveRangeToObject moveRangeToObject -> hintManager.moveRangeToObject(moveRangeToObject.textObject(), moveRangeToObject.outer(), multiplier);
            case MoveRangeToBracketPair moveRangeToBracketPair -> hintManager.moveRangeToBracketPair(moveRangeToBracketPair.bracketPair(), moveRangeToBracketPair.outer(), multiplier);
            case MoveRangeToQuotes moveRangeToQuotes -> hintManager.moveRangeToQuotes(moveRangeToQuotes.quote(), moveRangeToQuotes.outer(), multiplier);
            case MoveRangeToTag moveRangeToTag -> hintManager.moveRangeToTag(moveRangeToTag.outer(), multiplier);
            case MoveRangeToMatch moveRangeToMatch -> hintManager.moveRangeToMatch(moveRangeToMatch.forward(), multiplier);
            case SwapRange swapRange -> hintManager.swapRange();
            case CopyRange copyRange -> hintManager.copyRange(platform);
            case CopyRangePattern copyRangePattern -> hintManager.copyRangePattern(copyRangePattern.wholeWord(), platform);
            case CopyObject(TextObject textObject) -> hintManager.copyObject(textObject, platform);
            case ConvertRegisterText(String registerName, TextConversion conversion) ->
                    hintManager.convertRegisterText(registerName, conversion, multiplier,
                            comboCompletingKey, platform);
            case CopyRegister(String registerName) ->
                    hintManager.copyRegister(registerName, comboCompletingKey, platform);
            case ReplaceRegisterMatches(String registerName, ReplacedMatches replacedMatches) ->
                    hintManager.replaceRegisterMatches(registerName, replacedMatches,
                            comboCompletingKey, platform);
            case ReplaceRegisterCharacters(String registerName) ->
                    hintManager.replaceRegisterCharacters(registerName, comboCompletingKey,
                            platform);
            case FormatRegisterText(String registerName) ->
                    hintManager.formatRegisterText(registerName, comboCompletingKey, platform);
            case MatchRegisterIndent(String registerName) ->
                    hintManager.matchRegisterIndent(registerName, comboCompletingKey, platform);
            case SortRegisterLines(String registerName) ->
                    hintManager.sortRegisterLines(registerName, comboCompletingKey, platform);
            case SwapRangeColumns swapRangeColumns -> hintManager.swapRangeColumns();

            case NudgeUp nudgeUp -> hintManager.nudgeUp(multiplier);
            case NudgeDown nudgeDown -> hintManager.nudgeDown(multiplier);
            case NudgeLeft nudgeLeft -> hintManager.nudgeLeft(multiplier);
            case NudgeRight nudgeRight -> hintManager.nudgeRight(multiplier);

            case NudgeTargetUp nudgeTargetUp -> hintManager.nudgeTargetUp(multiplier);
            case NudgeTargetDown nudgeTargetDown -> hintManager.nudgeTargetDown(multiplier);
            case NudgeTargetLeft nudgeTargetLeft -> hintManager.nudgeTargetLeft(multiplier);
            case NudgeTargetRight nudgeTargetRight -> hintManager.nudgeTargetRight(multiplier);

            case NudgeHotspotsUp nudgeHotspotsUp -> hintManager.nudgeHotspotsUp(multiplier);
            case NudgeHotspotsDown nudgeHotspotsDown -> hintManager.nudgeHotspotsDown(multiplier);
            case NudgeHotspotsLeft nudgeHotspotsLeft -> hintManager.nudgeHotspotsLeft(multiplier);
            case NudgeHotspotsRight nudgeHotspotsRight -> hintManager.nudgeHotspotsRight(multiplier);

            case NudgeWheelUp nudgeWheelUp -> hintManager.nudgeWheelUp(multiplier);
            case NudgeWheelDown nudgeWheelDown -> hintManager.nudgeWheelDown(multiplier);
            case NudgeWheelLeft nudgeWheelLeft -> hintManager.nudgeWheelLeft(multiplier);
            case NudgeWheelRight nudgeWheelRight -> hintManager.nudgeWheelRight(multiplier);

            case WheelToViewportCenter wheelToViewportCenter ->
                    hintManager.wheelToViewportCenter(multiplier);
            case WheelToViewportTop wheelToViewportTop ->
                    hintManager.wheelToViewportTop(multiplier);
            case WheelToViewportBottom wheelToViewportBottom ->
                    hintManager.wheelToViewportBottom(multiplier);
            case WheelToViewportLeft wheelToViewportLeft -> hintManager.wheelToViewportLeft();
            case WheelToViewportRight wheelToViewportRight -> hintManager.wheelToViewportRight();

            case SavePosition(String positionHistoryName) -> hintManager.saveCurrentPosition(positionHistoryName, comboCompletingKey);
            case SaveHints(String positionHistoryName) -> hintManager.saveHints(positionHistoryName, comboCompletingKey);
            case SaveRange(String positionHistoryName) -> hintManager.saveRange(positionHistoryName, comboCompletingKey);
            case SaveMatchLines(String positionHistoryName) -> hintManager.saveMatchLines(positionHistoryName, true, comboCompletingKey);
            case SaveNoMatchLines(String positionHistoryName) -> hintManager.saveMatchLines(positionHistoryName, false, comboCompletingKey);
            case UnsavePosition(String positionHistoryName) -> hintManager.unsaveCurrentPosition(positionHistoryName, comboCompletingKey);
            case ToggleSavePosition(String positionHistoryName) -> hintManager.toggleSaveCurrentPosition(positionHistoryName, comboCompletingKey);
            case ClearPositionHistory(String positionHistoryName) -> hintManager.clearPositionHistory(positionHistoryName, comboCompletingKey);
            case SortPositionsInReadingOrder(String positionHistoryName) -> hintManager.sortPositionsInReadingOrder(positionHistoryName, comboCompletingKey);
            case CycleNextPosition(String positionHistoryName) -> hintManager.cyclePosition(positionHistoryName, comboCompletingKey, true, multiplier);
            case CyclePreviousPosition(String positionHistoryName) -> hintManager.cyclePosition(positionHistoryName, comboCompletingKey, false, multiplier);
            case CycleFirstPosition(String positionHistoryName) -> hintManager.cycleFirstOrLastPosition(positionHistoryName, comboCompletingKey, true, multiplier);
            case CycleLastPosition(String positionHistoryName) -> hintManager.cycleFirstOrLastPosition(positionHistoryName, comboCompletingKey, false, multiplier);
            case CycleNextHint cycleNextHint -> hintManager.cycleHint(true, multiplier);
            case CyclePreviousHint cyclePreviousHint -> hintManager.cycleHint(false, multiplier);
            case CycleNextPattern(String patternName) -> hintManager.cyclePattern(patternName, true, multiplier);
            case CyclePreviousPattern(String patternName) -> hintManager.cyclePattern(patternName, false, multiplier);
            case CycleFirstPattern(String patternName) -> hintManager.cycleFirstOrLastPattern(patternName, true, multiplier);
            case CycleLastPattern(String patternName) -> hintManager.cycleFirstOrLastPattern(patternName, false, multiplier);

            case StartAnimation(String animationName) -> animationPlayer.start(animationName);
            case StopAnimation(String animationName) -> animationPlayer.stop(animationName);

            case MacroCommand(Macro macro, AliasResolution aliasResolution) ->
                    macroPlayer.submit(macro.resolve(aliasResolution), comboCompletingKeyEvent,
                            takesMultiplier(command) ? Math.max(1, multiplier) : 1);

            // Complex command that is manually handled by ComboWatcher and KeyManager.
            case StopCombos stopCombos -> {}

            // Handled by ComboWatcher directly (it holds the mode state for mutations).
            case MutateMode mutateMode -> {}

            // Handled by ComboWatcher directly (it holds the variable state).
            case SetVariable setVariable -> {}
            case UnsetVariable unsetVariable -> {}
            case ResetVariables resetVariables -> {}

            // Handled by ComboWatcher directly (it holds the multiplier).
            case WriteMultiplier writeMultiplier -> {}
            case ClearMultiplier clearMultiplier -> {}

            // Handled by ComboWatcher directly (it holds the key event and the pressed keys).
            case WriteField writeField -> {}
            case ClearField clearField -> hintManager.clearField();
            case MoveCaretToNextObjectStart(TextObject textObject) ->
                    hintManager.moveCaretTo(textObject, fieldText ->
                            fieldText.nextObjectStartIndex(textObject, multiplier));
            case MoveCaretToPreviousObjectStart(TextObject textObject) ->
                    hintManager.moveCaretTo(textObject, fieldText ->
                            fieldText.previousObjectStartIndex(textObject, multiplier));
            case MoveCaretToNextObjectEnd(TextObject textObject) ->
                    hintManager.moveCaretTo(textObject, fieldText ->
                            fieldText.nextObjectEndIndex(textObject, multiplier));
            case MoveCaretToPreviousObjectEnd(TextObject textObject) ->
                    hintManager.moveCaretTo(textObject, fieldText ->
                            fieldText.previousObjectEndIndex(textObject, multiplier));
            case MoveCaretToObjectStart(TextObject textObject) ->
                    hintManager.moveCaretTo(textObject, fieldText ->
                            fieldText.objectStartIndex(textObject, multiplier));
            case MoveCaretToObjectEnd(TextObject textObject) ->
                    hintManager.moveCaretTo(textObject, fieldText ->
                            fieldText.objectEndIndex(textObject, multiplier));
            case MoveFieldRangeToAll moveFieldRangeToAll -> hintManager.moveFieldRangeToAll();
            case DeleteFieldToNextObjectStart(TextObject textObject) ->
                    hintManager.deleteFieldTo(fieldText ->
                            fieldText.nextObjectStartIndex(textObject, multiplier));
            case DeleteFieldToPreviousObjectStart(TextObject textObject) ->
                    hintManager.deleteFieldTo(fieldText ->
                            fieldText.previousObjectStartIndex(textObject, multiplier));
            case DeleteFieldToNextObjectEnd(TextObject textObject) ->
                    hintManager.deleteFieldTo(fieldText ->
                            fieldText.nextObjectEndIndex(textObject, multiplier));
            case DeleteFieldToPreviousObjectEnd(TextObject textObject) ->
                    hintManager.deleteFieldTo(fieldText ->
                            fieldText.previousObjectEndIndex(textObject, multiplier));
            case DeleteFieldToObjectStart(TextObject textObject) ->
                    hintManager.deleteFieldTo(fieldText ->
                            fieldText.objectStartIndex(textObject, multiplier));
            case DeleteFieldToObjectEnd(TextObject textObject) ->
                    hintManager.deleteFieldTo(fieldText ->
                            fieldText.objectEndIndex(textObject, multiplier));
            case UndoField undoField -> hintManager.undoField(multiplier);
            case RedoField redoField -> hintManager.redoField(multiplier);
            case CopyField copyField -> hintManager.copyField(platform);
            case CutField cutField -> hintManager.cutField(platform);
            case PasteField pasteField -> hintManager.pasteField(platform);
            case CompleteField completeField -> hintManager.completeField(platform);
            case SetCopyDestinationTo setCopyDestinationTo ->
                    hintManager.setCopyDestinationTo(setCopyDestinationTo.registerName());
            case SetPasteSourceTo setPasteSourceTo ->
                    hintManager.setPasteSourceTo(setPasteSourceTo.registerName());
            case OpenRegister openRegister -> hintManager.openRegister(openRegister.registerName(),
                    comboCompletingKey, platform);
            case SaveRegister saveRegister ->
                    hintManager.saveRegister(saveRegister.registerName(), platform);
            case StartRecording startRecording ->
                    keyboardManager.startRecording(startRecording.registerName(),
                            comboCompletingKeyEvent, multiplier);
            case StopRecording stopRecording ->
                    keyboardManager.stopRecording(stopRecording.registerName());
            case CancelRecording cancelRecording ->
                    keyboardManager.cancelRecording(cancelRecording.registerName());
            case PlayRegister playRegister ->
                    keyboardManager.playRegister(playRegister.registerName(),
                            comboCompletingKeyEvent, multiplier);
            case ReplayRegister replayRegister ->
                    keyboardManager.replayRegister(replayRegister.registerName(), multiplier);
            case TypeRegister typeRegister ->
                    keyboardManager.typeRegister(typeRegister.registerName(),
                            comboCompletingKeyEvent, multiplier);
            case CycleNextFieldText cycleNextFieldText ->
                    hintManager.cycleFieldText(cycleNextFieldText.fieldHistoryName(),
                            true, multiplier, false);
            case CyclePreviousFieldText cyclePreviousFieldText ->
                    hintManager.cycleFieldText(cyclePreviousFieldText.fieldHistoryName(),
                            false, multiplier, false);
            case CycleNextCompletion cycleNextCompletion ->
                    hintManager.cycleFieldText(cycleNextCompletion.fieldHistoryName(),
                            true, multiplier, true);
            case CyclePreviousCompletion cyclePreviousCompletion ->
                    hintManager.cycleFieldText(cyclePreviousCompletion.fieldHistoryName(),
                            false, multiplier, true);
            case SaveFieldText saveFieldText ->
                    hintManager.saveFieldText(saveFieldText.fieldHistoryName());
            case UnsaveFieldText unsaveFieldText ->
                    hintManager.unsaveFieldText(unsaveFieldText.fieldHistoryName());
            case ToggleSaveFieldText toggleSaveFieldText ->
                    hintManager.toggleSaveFieldText(toggleSaveFieldText.fieldHistoryName());
            case ClearFieldHistory clearFieldHistory ->
                    hintManager.clearFieldHistory(clearFieldHistory.fieldHistoryName());

            case StopMacros stopMacros -> macroPlayer.stopMacros();
            case StopCommands stopCommands -> {
                mouseManager.stopCommands();
                hintManager.stopCommands();
            }

            case Exit exit -> platform.requestKillProcess();
            case Restart restart -> platform.requestRestartProcess();

            case Noop noop -> {}

            case SelectHintKey selectHintKey -> hintManager.selectHintKey(comboCompletingKeyEvent);
            case DeselectHintKey deselectHintKey -> hintManager.deselectHintKey();
            case DeselectAllHintKeys deselectAllHintKeys -> hintManager.deselectAllHintKeys();
            // @formatter:on
        }
    }
}
