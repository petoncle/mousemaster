package mousemaster.combo;

import mousemaster.keyboard.Key;

/**
 * A move of a combo, such as +., that a key event matched. eventKey is the key that the event
 * presses or releases. moveKey is the key that the move names. For an alias, it is the key of the
 * alias that the event matched. Example on fr-azerty: Shift and ; type the period, so the move +.
 * gets ; as eventKey and the period as moveKey.
 */
public sealed interface ResolvedKeyComboMove {

    Key eventKey();
    Key moveKey();
    ComboMoveDuration duration();

    default boolean isPress() {
        return this instanceof ResolvedPressComboMove;
    }

    default boolean isRelease() {
        return !isPress();
    }

    record ResolvedPressComboMove(Key eventKey, Key moveKey, boolean eventMustBeEaten,
                                  ComboMoveDuration duration)
            implements ResolvedKeyComboMove {
    }

    record ResolvedReleaseComboMove(Key eventKey, Key moveKey, ComboMoveDuration duration)
            implements ResolvedKeyComboMove {
    }

}
