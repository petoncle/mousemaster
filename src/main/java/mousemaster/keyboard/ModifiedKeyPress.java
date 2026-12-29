package mousemaster.keyboard;

import java.util.List;
import java.util.Set;

/**
 * Pressing the modified key while a key of each modifier key set is held types the typed key: on
 * us-qwerty, / with leftshift or rightshift types ?.
 */
public record ModifiedKeyPress(Key modifiedKey, List<Set<Key>> modifierKeySets, Key typedKey) {
}
