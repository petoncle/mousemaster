package mousemaster.command;

import mousemaster.combo.Combo;
import mousemaster.keyboard.AliasResolution;
import mousemaster.macro.Macro;
import mousemaster.mode.ModePropertyPath;
import mousemaster.ocr.RecognizedText.BracketPair;
import mousemaster.ocr.RecognizedText.TextObject;
import mousemaster.pattern.ReplacedMatches;
import mousemaster.register.TextConversion;

public sealed interface Command {

    record SwitchMode(String modeName) implements Command {}

    sealed interface MouseCommand extends Command {}

    sealed interface ButtonCommand extends MouseCommand {}

    record StartMoveUp() implements MouseCommand {}
    record StartMoveDown() implements MouseCommand {}
    record StartMoveLeft() implements MouseCommand {}
    record StartMoveRight() implements MouseCommand {}

    record StopMoveUp() implements MouseCommand {}
    record StopMoveDown() implements MouseCommand {}
    record StopMoveLeft() implements MouseCommand {}
    record StopMoveRight() implements MouseCommand {}

    record StartMoveTargetUp() implements Command {}
    record StartMoveTargetDown() implements Command {}
    record StartMoveTargetLeft() implements Command {}
    record StartMoveTargetRight() implements Command {}

    record StopMoveTargetUp() implements Command {}
    record StopMoveTargetDown() implements Command {}
    record StopMoveTargetLeft() implements Command {}
    record StopMoveTargetRight() implements Command {}

    record StartMoveHotspotsUp() implements Command {}
    record StartMoveHotspotsDown() implements Command {}
    record StartMoveHotspotsLeft() implements Command {}
    record StartMoveHotspotsRight() implements Command {}

    record StopMoveHotspotsUp() implements Command {}
    record StopMoveHotspotsDown() implements Command {}
    record StopMoveHotspotsLeft() implements Command {}
    record StopMoveHotspotsRight() implements Command {}

    record PressLeft() implements ButtonCommand {}
    record PressMiddle() implements ButtonCommand {}
    record PressRight() implements ButtonCommand {}

    record ReleaseLeft() implements ButtonCommand {}
    record ReleaseMiddle() implements ButtonCommand {}
    record ReleaseRight() implements ButtonCommand {}

    record ToggleLeft() implements ButtonCommand {}
    record ToggleMiddle() implements ButtonCommand {}
    record ToggleRight() implements ButtonCommand {}

    record StartWheelUp() implements MouseCommand {}
    record StartWheelDown() implements MouseCommand {}
    record StartWheelLeft() implements MouseCommand {}
    record StartWheelRight() implements MouseCommand {}

    record StopWheelUp() implements MouseCommand {}
    record StopWheelDown() implements MouseCommand {}
    record StopWheelLeft() implements MouseCommand {}
    record StopWheelRight() implements MouseCommand {}

    record ShrinkOverlayUp() implements Command {}
    record ShrinkOverlayDown() implements Command {}
    record ShrinkOverlayLeft() implements Command {}
    record ShrinkOverlayRight() implements Command {}

    record MoveOverlayToAreaAbove() implements Command {}
    record MoveOverlayToAreaBelow() implements Command {}
    record MoveOverlayToAreaLeft() implements Command {}
    record MoveOverlayToAreaRight() implements Command {}
    record Scan() implements Command {}

    record MoveToTarget() implements MouseCommand {}
    record MoveToLastSelectedHint() implements MouseCommand {}
    record MoveToOverlayCenter() implements MouseCommand {}
    record MoveToFirstHint() implements MouseCommand {}
    record MoveToRangeStart() implements MouseCommand {}
    record MoveToRangeEnd() implements MouseCommand {}
    record MoveToCellCenter() implements MouseCommand {}
    record MoveToCellTop() implements MouseCommand {}
    record MoveToCellBottom() implements MouseCommand {}
    record MoveToCellLeft() implements MouseCommand {}
    record MoveToCellRight() implements MouseCommand {}

    record MoveTargetToMouse() implements Command {}
    record MoveTargetToChangeStart() implements Command {}
    record MoveTargetToChangeEnd() implements Command {}
    record MoveTargetToLastSelectedHint() implements Command {}
    record MoveTargetToOverlayCenter() implements Command {}
    record MoveTargetToFirstHint() implements Command {}
    record MoveTargetToSavedPosition(boolean forward) implements Command {}
    record MoveTargetToCellCenter() implements Command {}
    record MoveTargetToCellTop() implements Command {}
    record MoveTargetToCellBottom() implements Command {}
    record MoveTargetToCellLeft() implements Command {}
    record MoveTargetToCellRight() implements Command {}
    record MoveTargetToNextObjectStart(TextObject textObject) implements Command {}
    record MoveTargetToPreviousObjectStart(TextObject textObject) implements Command {}
    record MoveTargetToNextObjectEnd(TextObject textObject) implements Command {}
    record MoveTargetToPreviousObjectEnd(TextObject textObject) implements Command {}
    record MoveTargetToObjectStart(TextObject textObject) implements Command {}
    record MoveTargetToObjectEnd(TextObject textObject) implements Command {}
    record MoveTargetToObjectMiddle(TextObject textObject) implements Command {}
    record MoveTargetToObjectColumn(TextObject textObject) implements Command {}
    record MoveTargetToFirstObject(TextObject textObject) implements Command {}
    record MoveTargetToMiddleObject(TextObject textObject) implements Command {}
    record MoveTargetToLastObject(TextObject textObject) implements Command {}
    record MoveTargetToMatchingBracket() implements Command {}
    record MoveTargetToBracketOuterStart(BracketPair bracketPair) implements Command {}
    record MoveTargetToBracketOuterEnd(BracketPair bracketPair) implements Command {}
    record MoveTargetToRangeStart() implements Command {}
    record MoveTargetToRangeEnd() implements Command {}

    record MoveRangeToObject(TextObject textObject, boolean outer) implements Command {}
    record MoveRangeToBracketPair(BracketPair bracketPair, boolean outer) implements Command {}
    record MoveRangeToQuotes(String quote, boolean outer) implements Command {}
    record MoveRangeToTag(boolean outer) implements Command {}
    record MoveRangeToMatch(boolean forward) implements Command {}
    record SwapRange() implements Command {}
    record CopyRange() implements Command {}
    record CopyRangePattern(boolean wholeWord) implements Command {}
    record CopyObject(TextObject textObject) implements Command {}
    record ReplaceRegisterMatches(String registerName, ReplacedMatches replacedMatches)
            implements Command {}
    record ReplaceRegisterCharacters(String registerName) implements Command {}
    record FormatRegisterText(String registerName) implements Command {}
    record MatchRegisterIndent(String registerName) implements Command {}
    record SortRegisterLines(String registerName) implements Command {}
    record CopyRegister(String registerName) implements Command {}
    record ConvertRegisterText(String registerName, TextConversion conversion)
            implements Command {}
    record SwapRangeColumns() implements Command {}

    record NudgeUp() implements MouseCommand {}
    record NudgeDown() implements MouseCommand {}
    record NudgeLeft() implements MouseCommand {}
    record NudgeRight() implements MouseCommand {}

    record NudgeTargetUp() implements Command {}
    record NudgeTargetDown() implements Command {}
    record NudgeTargetLeft() implements Command {}
    record NudgeTargetRight() implements Command {}

    record NudgeHotspotsUp() implements Command {}
    record NudgeHotspotsDown() implements Command {}
    record NudgeHotspotsLeft() implements Command {}
    record NudgeHotspotsRight() implements Command {}

    record NudgeWheelUp() implements MouseCommand {}
    record NudgeWheelDown() implements MouseCommand {}
    record NudgeWheelLeft() implements MouseCommand {}
    record NudgeWheelRight() implements MouseCommand {}

    record WheelToViewportCenter() implements MouseCommand {}
    record WheelToViewportTop() implements MouseCommand {}
    record WheelToViewportBottom() implements MouseCommand {}
    record WheelToViewportLeft() implements MouseCommand {}
    record WheelToViewportRight() implements MouseCommand {}

    record SavePosition(String positionHistoryName) implements Command {}
    record SaveHints(String positionHistoryName) implements Command {}
    record SaveRange(String positionHistoryName) implements Command {}
    record SaveMatchLines(String positionHistoryName) implements Command {}
    record SaveNoMatchLines(String positionHistoryName) implements Command {}
    record UnsavePosition(String positionHistoryName) implements Command {}
    record ToggleSavePosition(String positionHistoryName) implements Command {}
    record ClearPositionHistory(String positionHistoryName) implements Command {}
    record SortPositionsInReadingOrder(String positionHistoryName) implements Command {}
    record CycleNextPosition(String positionHistoryName) implements Command {}
    record CyclePreviousPosition(String positionHistoryName) implements Command {}
    record CycleFirstPosition(String positionHistoryName) implements Command {}
    record CycleLastPosition(String positionHistoryName) implements Command {}
    record CycleNextHint() implements Command {}
    record CyclePreviousHint() implements Command {}
    record CycleNextPattern(String patternName) implements Command {}
    record CyclePreviousPattern(String patternName) implements Command {}
    record CycleFirstPattern(String patternName) implements Command {}
    record CycleLastPattern(String patternName) implements Command {}

    record StartAnimation(String animationName) implements Command {}
    record StopAnimation(String animationName) implements Command {}

    record MacroCommand(Macro macro, AliasResolution aliasResolution) implements Command {
        @Override
        public String toString() {
            return "MacroCommand[" + macro.name() + "]";
        }
    }

    record StopCombos() implements Command {}

    record StopMacros() implements Command {}

    record StopCommands() implements Command {}

    record Exit() implements Command {}

    record Restart() implements Command {}

    record Noop(String name) implements Command {}

    record SelectHintKey() implements Command {}
    record DeselectHintKey() implements Command {}
    record DeselectAllHintKeys() implements Command {}

    record MutateMode(String modeName, ModePropertyPath propertyPath, Object newPropertyValue, Combo combo, int branchIndex) implements Command {
        @Override
        public boolean equals(Object o) {
            // Ignore combo and branchIndex.
            if (this == o) return true;
            if (!(o instanceof MutateMode m)) return false;
            return modeName.equals(m.modeName) &&
                   propertyPath.equals(m.propertyPath) &&
                   newPropertyValue.equals(m.newPropertyValue);
        }

        @Override
        public int hashCode() {
            int h = modeName.hashCode();
            h = 31 * h + propertyPath.hashCode();
            h = 31 * h + newPropertyValue.hashCode();
            return h;
        }

        @Override
        public String toString() {
            return "MutateMode[" + propertyPath + "=" + newPropertyValue + "]";
        }
    }

    record SetVariable(String variableName) implements Command {}
    record UnsetVariable(String variableName) implements Command {}
    record ResetVariables() implements Command {}

    record WriteMultiplier() implements Command {}
    record ClearMultiplier() implements Command {}

    sealed interface FieldCommand extends Command {}

    record WriteField() implements FieldCommand {}
    record ClearField() implements FieldCommand {}
    record MoveCaretToNextObjectStart(TextObject textObject) implements FieldCommand {}
    record MoveCaretToPreviousObjectStart(TextObject textObject) implements FieldCommand {}
    record MoveCaretToNextObjectEnd(TextObject textObject) implements FieldCommand {}
    record MoveCaretToPreviousObjectEnd(TextObject textObject) implements FieldCommand {}
    record MoveCaretToObjectStart(TextObject textObject) implements FieldCommand {}
    record MoveCaretToObjectEnd(TextObject textObject) implements FieldCommand {}
    record MoveFieldRangeToAll() implements FieldCommand {}
    record DeleteFieldToNextObjectStart(TextObject textObject) implements FieldCommand {}
    record DeleteFieldToPreviousObjectStart(TextObject textObject) implements FieldCommand {}
    record DeleteFieldToNextObjectEnd(TextObject textObject) implements FieldCommand {}
    record DeleteFieldToPreviousObjectEnd(TextObject textObject) implements FieldCommand {}
    record DeleteFieldToObjectStart(TextObject textObject) implements FieldCommand {}
    record DeleteFieldToObjectEnd(TextObject textObject) implements FieldCommand {}
    record UndoField() implements FieldCommand {}
    record RedoField() implements FieldCommand {}
    record CopyField() implements FieldCommand {}
    record CutField() implements FieldCommand {}
    record PasteField() implements FieldCommand {}
    record CompleteField() implements FieldCommand {}
    record OpenRegister(String registerName) implements FieldCommand {}
    record SaveRegister(String registerName) implements FieldCommand {}
    record CycleNextFieldText(String fieldHistoryName) implements FieldCommand {}
    record CyclePreviousFieldText(String fieldHistoryName) implements FieldCommand {}
    record CycleNextCompletion(String fieldHistoryName) implements FieldCommand {}
    record CyclePreviousCompletion(String fieldHistoryName) implements FieldCommand {}

    record SaveFieldText(String fieldHistoryName) implements Command {}
    record UnsaveFieldText(String fieldHistoryName) implements Command {}
    record ToggleSaveFieldText(String fieldHistoryName) implements Command {}
    record ClearFieldHistory(String fieldHistoryName) implements Command {}

    record SetCopyDestinationTo(String registerName) implements Command {}
    record SetPasteSourceTo(String registerName) implements Command {}
    record StartRecording(String registerName) implements Command {}
    record StopRecording(String registerName) implements Command {}
    record CancelRecording(String registerName) implements Command {}
    record PlayRegister(String registerName) implements Command {}
    record ReplayRegister(String registerName) implements Command {}
    record TypeRegister(String registerName) implements Command {}

}
