package mousemaster;

import java.util.List;
import java.util.Map;

public record Mode(String name, boolean pushModeToHistoryStack,
                   String modeAfterUnhandledKeyPress, String fieldRegister,
                   boolean fieldRangeEnabled, FieldSyntax fieldSyntax,
                   String fieldCaretText, List<Key> multiplierKeys,
                   boolean keepIdleWaitsInRecording, boolean deadKeysEnabled,
                   KeyRepeatConfiguration keyRepeat,
                   ComboMap comboMap, MovementConfiguration mouse,
                   MovementConfiguration target, HotspotConfiguration hotspots,
                   Wheel wheel,
                   HintMeshConfiguration hintMesh,
                   ModeTimeout timeout, IndicatorConfiguration indicator,
                   HideCursor hideCursor, ZoomConfiguration zoom,
                   Map<ModePropertyPath, Timeline> timelineByPropertyPath) {
    public static final String IDLE_MODE_NAME = "idle-mode";
    public static final String PREVIOUS_MODE_FROM_HISTORY_STACK_IDENTIFIER =
            "previous-mode-from-history-stack";

    public Mode mutate(ModePropertyPath propertyPath, Object newPropertyValue) {
        return ModePropertyMutator.mutateModeProperty(this, propertyPath, newPropertyValue);
    }

}
