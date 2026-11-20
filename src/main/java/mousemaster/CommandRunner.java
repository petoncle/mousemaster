package mousemaster;

import static mousemaster.Command.*;

public class CommandRunner {

    private ModeController modeController;
    private final MouseManager mouseManager;
    private final HintManager hintManager;
    private final Platform platform;
    private MacroPlayer macroPlayer;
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

    public void setAnimationPlayer(AnimationPlayer animationPlayer) {
        this.animationPlayer = animationPlayer;
    }

    public boolean mouseJumping() {
        return mouseManager.jumping();
    }

    public static boolean takesMultiplier(Command command) {
        return command instanceof NudgeUp || command instanceof NudgeDown ||
               command instanceof NudgeLeft || command instanceof NudgeRight ||
               command instanceof NudgeTargetUp || command instanceof NudgeTargetDown ||
               command instanceof NudgeTargetLeft || command instanceof NudgeTargetRight ||
               command instanceof NudgeHotspotsUp || command instanceof NudgeHotspotsDown ||
               command instanceof NudgeHotspotsLeft || command instanceof NudgeHotspotsRight;
    }

    public void run(Command command, KeyEvent comboCompletingKeyEvent, int multiplier) {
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
            case MoveToCellCenter moveToCellCenter -> hintManager.moveToCellCenter();
            case MoveToCellTop moveToCellTop -> hintManager.moveToCellTop();
            case MoveToCellBottom moveToCellBottom -> hintManager.moveToCellBottom();
            case MoveToCellLeft moveToCellLeft -> hintManager.moveToCellLeft();
            case MoveToCellRight moveToCellRight -> hintManager.moveToCellRight();

            case MoveTargetToMouse moveTargetToMouse -> hintManager.moveTargetToMouse();
            case MoveTargetToLastSelectedHint moveTargetToLastSelectedHint -> hintManager.moveTargetToLastSelectedHint();
            case MoveTargetToOverlayCenter moveTargetToOverlayCenter -> hintManager.moveTargetToOverlayCenter();
            case MoveTargetToCellCenter moveTargetToCellCenter -> hintManager.moveTargetToCellCenter();
            case MoveTargetToCellTop moveTargetToCellTop -> hintManager.moveTargetToCellTop();
            case MoveTargetToCellBottom moveTargetToCellBottom -> hintManager.moveTargetToCellBottom();
            case MoveTargetToCellLeft moveTargetToCellLeft -> hintManager.moveTargetToCellLeft();
            case MoveTargetToCellRight moveTargetToCellRight -> hintManager.moveTargetToCellRight();
            case MoveTargetToNextUnitStart moveTargetToNextUnitStart -> hintManager.moveTargetToNextUnitStart(moveTargetToNextUnitStart.ocrUnit());
            case MoveTargetToPreviousUnitStart moveTargetToPreviousUnitStart -> hintManager.moveTargetToPreviousUnitStart(moveTargetToPreviousUnitStart.ocrUnit());
            case MoveTargetToNextUnitEnd moveTargetToNextUnitEnd -> hintManager.moveTargetToNextUnitEnd(moveTargetToNextUnitEnd.ocrUnit());
            case MoveTargetToPreviousUnitEnd moveTargetToPreviousUnitEnd -> hintManager.moveTargetToPreviousUnitEnd(moveTargetToPreviousUnitEnd.ocrUnit());
            case MoveTargetToLineStart moveTargetToLineStart -> hintManager.moveTargetToLineStart();
            case MoveTargetToLineEnd moveTargetToLineEnd -> hintManager.moveTargetToLineEnd();
            case MoveTargetToLineMiddle moveTargetToLineMiddle -> hintManager.moveTargetToLineMiddle();
            case MoveTargetToFirstLine moveTargetToFirstLine -> hintManager.moveTargetToFirstLine();
            case MoveTargetToMiddleLine moveTargetToMiddleLine -> hintManager.moveTargetToMiddleLine();
            case MoveTargetToLastLine moveTargetToLastLine -> hintManager.moveTargetToLastLine();
            case MoveTargetToLastCharacter moveTargetToLastCharacter -> hintManager.moveTargetToLastCharacter();
            case MoveTargetToNextSentenceStart moveTargetToNextSentenceStart -> hintManager.moveTargetToNextSentenceStart();
            case MoveTargetToPreviousSentenceStart moveTargetToPreviousSentenceStart -> hintManager.moveTargetToPreviousSentenceStart();
            case MoveTargetToNextGapStart moveTargetToNextGapStart -> hintManager.moveTargetToNextGapStart();
            case MoveTargetToPreviousGapEnd moveTargetToPreviousGapEnd -> hintManager.moveTargetToPreviousGapEnd();
            case MoveTargetToMatchingBracket moveTargetToMatchingBracket -> hintManager.moveTargetToMatchingBracket();
            case MoveTargetToOuterStart moveTargetToOuterStart -> hintManager.moveTargetToOuterStart(moveTargetToOuterStart.bracketPair());
            case MoveTargetToOuterEnd moveTargetToOuterEnd -> hintManager.moveTargetToOuterEnd(moveTargetToOuterEnd.bracketPair());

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

            case SavePosition(String positionHistoryName) -> hintManager.saveCurrentPosition(positionHistoryName);
            case UnsavePosition(String positionHistoryName) -> hintManager.unsaveCurrentPosition(positionHistoryName);
            case ToggleSavePosition(String positionHistoryName) -> hintManager.toggleSaveCurrentPosition(positionHistoryName);
            case ClearPositionHistory(String positionHistoryName) -> hintManager.clearPositionHistory(positionHistoryName);
            case CycleNextPosition(String positionHistoryName) -> hintManager.cyclePosition(positionHistoryName, 1);
            case CyclePreviousPosition(String positionHistoryName) -> hintManager.cyclePosition(positionHistoryName, -1);

            case StartAnimation(String animationName) -> animationPlayer.start(animationName);
            case StopAnimation(String animationName) -> animationPlayer.stop(animationName);

            case MacroCommand(Macro macro, AliasResolution aliasResolution) ->
                    macroPlayer.submit(macro.resolve(aliasResolution), comboCompletingKeyEvent);

            // Complex command that is manually handled by ComboWatcher and KeyManager.
            case BreakComboPreparation breakComboPreparation -> {}

            // Handled by ComboWatcher directly (it holds the mode state for mutations).
            case MutateMode mutateMode -> {}

            // Handled by ComboWatcher directly (it holds the variable state).
            case SetVariable setVariable -> {}
            case UnsetVariable unsetVariable -> {}
            case ResetVariables resetVariables -> {}

            // Handled by ComboWatcher directly (it holds the multiplier).
            case WriteMultiplier writeMultiplier -> {}
            case ClearMultiplier clearMultiplier -> {}

            case BreakMacro breakMacro -> macroPlayer.breakMacro();
            case StopCommands stopCommands -> {
                mouseManager.stopCommands();
                hintManager.stopCommands();
            }

            case Exit exit -> platform.requestKillProcess();
            case Restart restart -> platform.requestRestartProcess();

            case Noop noop -> {}

            case SelectHintKey selectHintKey -> hintManager.selectHintKey(
                    comboCompletingKeyEvent == null ? null : comboCompletingKeyEvent.key());
            case DeselectHintKey deselectHintKey -> hintManager.deselectHintKey();
            case DeselectAllHintKeys deselectAllHintKeys -> hintManager.deselectAllHintKeys();
            // @formatter:on
        }
    }
}
