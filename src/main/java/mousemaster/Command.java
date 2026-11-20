package mousemaster;

import mousemaster.HintMeshType.OcrUnit;
import mousemaster.RecognizedText.BracketPair;

public sealed interface Command {

    record SwitchMode(String modeName) implements Command {}

    record StartMoveUp() implements Command {}
    record StartMoveDown() implements Command {}
    record StartMoveLeft() implements Command {}
    record StartMoveRight() implements Command {}

    record StopMoveUp() implements Command {}
    record StopMoveDown() implements Command {}
    record StopMoveLeft() implements Command {}
    record StopMoveRight() implements Command {}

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

    record PressLeft() implements Command {}
    record PressMiddle() implements Command {}
    record PressRight() implements Command {}

    record ReleaseLeft() implements Command {}
    record ReleaseMiddle() implements Command {}
    record ReleaseRight() implements Command {}

    record ToggleLeft() implements Command {}
    record ToggleMiddle() implements Command {}
    record ToggleRight() implements Command {}

    record StartWheelUp() implements Command {}
    record StartWheelDown() implements Command {}
    record StartWheelLeft() implements Command {}
    record StartWheelRight() implements Command {}

    record StopWheelUp() implements Command {}
    record StopWheelDown() implements Command {}
    record StopWheelLeft() implements Command {}
    record StopWheelRight() implements Command {}

    record ShrinkOverlayUp() implements Command {}
    record ShrinkOverlayDown() implements Command {}
    record ShrinkOverlayLeft() implements Command {}
    record ShrinkOverlayRight() implements Command {}

    record MoveOverlayToAreaAbove() implements Command {}
    record MoveOverlayToAreaBelow() implements Command {}
    record MoveOverlayToAreaLeft() implements Command {}
    record MoveOverlayToAreaRight() implements Command {}
    record Scan() implements Command {}

    record MoveToTarget() implements Command {}
    record MoveToLastSelectedHint() implements Command {}
    record MoveToOverlayCenter() implements Command {}
    record MoveToCellCenter() implements Command {}
    record MoveToCellTop() implements Command {}
    record MoveToCellBottom() implements Command {}
    record MoveToCellLeft() implements Command {}
    record MoveToCellRight() implements Command {}

    record MoveTargetToMouse() implements Command {}
    record MoveTargetToLastSelectedHint() implements Command {}
    record MoveTargetToOverlayCenter() implements Command {}
    record MoveTargetToCellCenter() implements Command {}
    record MoveTargetToCellTop() implements Command {}
    record MoveTargetToCellBottom() implements Command {}
    record MoveTargetToCellLeft() implements Command {}
    record MoveTargetToCellRight() implements Command {}
    record MoveTargetToNextUnitStart(OcrUnit ocrUnit) implements Command {}
    record MoveTargetToPreviousUnitStart(OcrUnit ocrUnit) implements Command {}
    record MoveTargetToNextUnitEnd(OcrUnit ocrUnit) implements Command {}
    record MoveTargetToPreviousUnitEnd(OcrUnit ocrUnit) implements Command {}
    record MoveTargetToLineStart() implements Command {}
    record MoveTargetToLineEnd() implements Command {}
    record MoveTargetToLineMiddle() implements Command {}
    record MoveTargetToLineColumn() implements Command {}
    record MoveTargetToFirstLine() implements Command {}
    record MoveTargetToMiddleLine() implements Command {}
    record MoveTargetToLastLine() implements Command {}
    record MoveTargetToFirstCharacter() implements Command {}
    record MoveTargetToMiddleCharacter() implements Command {}
    record MoveTargetToLastCharacter() implements Command {}
    record MoveTargetToNextSentenceStart() implements Command {}
    record MoveTargetToPreviousSentenceStart() implements Command {}
    record MoveTargetToNextGapStart() implements Command {}
    record MoveTargetToPreviousGapEnd() implements Command {}
    record MoveTargetToMatchingBracket() implements Command {}
    record MoveTargetToOuterStart(BracketPair bracketPair) implements Command {}
    record MoveTargetToOuterEnd(BracketPair bracketPair) implements Command {}

    record NudgeUp() implements Command {}
    record NudgeDown() implements Command {}
    record NudgeLeft() implements Command {}
    record NudgeRight() implements Command {}

    record NudgeTargetUp() implements Command {}
    record NudgeTargetDown() implements Command {}
    record NudgeTargetLeft() implements Command {}
    record NudgeTargetRight() implements Command {}

    record NudgeHotspotsUp() implements Command {}
    record NudgeHotspotsDown() implements Command {}
    record NudgeHotspotsLeft() implements Command {}
    record NudgeHotspotsRight() implements Command {}

    record SavePosition(String positionHistoryName) implements Command {}
    record UnsavePosition(String positionHistoryName) implements Command {}
    record ToggleSavePosition(String positionHistoryName) implements Command {}
    record ClearPositionHistory(String positionHistoryName) implements Command {}
    record CycleNextPosition(String positionHistoryName) implements Command {}
    record CyclePreviousPosition(String positionHistoryName) implements Command {}

    record StartAnimation(String animationName) implements Command {}
    record StopAnimation(String animationName) implements Command {}

    record MacroCommand(Macro macro, AliasResolution aliasResolution) implements Command {
        @Override
        public String toString() {
            return "MacroCommand[" + macro.name() + "]";
        }
    }

    record BreakComboPreparation() implements Command {}

    record BreakMacro() implements Command {}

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

}
