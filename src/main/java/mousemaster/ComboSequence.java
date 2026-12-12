package mousemaster;

import mousemaster.ComboMove.KeyComboMove;
import mousemaster.MoveSet.KeyMoveSet;
import mousemaster.MoveSet.WaitMoveSet;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * modifierKeys are the keys held to type the sequence's typed keys, except the keys the
 * sequence names: on us-qwerty, +a +questionmark has leftshift and rightshift, and
 * +leftshift +questionmark has only rightshift. The sequence ignores their key events.
 */
public record ComboSequence(List<MoveSet> moveSets, Set<Key> modifierKeys) {

    public boolean isEmpty() {
        return moveSets.isEmpty();
    }

    public boolean anyMoveHasMinDuration() {
        for (MoveSet moveSet : moveSets) {
            List<ComboMove> moves = new ArrayList<>();
            switch (moveSet) {
                case KeyMoveSet keyMoveSet -> {
                    moves.addAll(keyMoveSet.requiredMoves());
                    moves.addAll(keyMoveSet.optionalMoves());
                    if (keyMoveSet.waitMove() != null)
                        moves.add(keyMoveSet.waitMove());
                }
                case WaitMoveSet waitMoveSet -> moves.add(waitMoveSet.waitMove());
            }
            if (moves.stream().anyMatch(move -> move.duration().min().isPositive()))
                return true;
        }
        return false;
    }

    public boolean allWaitMoveSets() {
        return allWaitMoveSets(moveSets);
    }

    static boolean allWaitMoveSets(List<MoveSet> moveSets) {
        for (MoveSet moveSet : moveSets)
            if (!(moveSet instanceof WaitMoveSet))
                return false;
        return true;
    }

    public Set<Key> allKeys() {
        return allKeys(moveSets);
    }

    /** The sequence is the press of this key and nothing else. */
    public boolean isPressOf(Key key) {
        return moveSets.size() == 1 &&
               moveSets.getFirst() instanceof KeyMoveSet keyMoveSet &&
               keyMoveSet.requiredMoves().size() == 1 &&
               keyMoveSet.optionalMoves().isEmpty() && keyMoveSet.waitMove() == null &&
               keyMoveSet.requiredMoves().getFirst().isPress() &&
               !keyMoveSet.requiredMoves().getFirst().negated() &&
               keyMoveSet.requiredMoves().getFirst().keyOrAlias().possibleKeys()
                         .equals(Set.of(key));
    }

    static Set<Key> allKeys(List<MoveSet> moveSets) {
        Set<Key> keys = new HashSet<>();
        for (MoveSet moveSet : moveSets) {
            switch (moveSet) {
                case WaitMoveSet waitMoveSet ->
                    addWaitMoveKeys(waitMoveSet.waitMove(), keys);
                case KeyMoveSet keyMoveSet -> {
                    Stream.concat(keyMoveSet.requiredMoves().stream(),
                                  keyMoveSet.optionalMoves().stream())
                          .flatMap(move -> move.keyOrAlias().possibleKeys().stream())
                          .forEach(keys::add);
                    if (keyMoveSet.waitMove() != null)
                        addWaitMoveKeys(keyMoveSet.waitMove(), keys);
                }
            }
        }
        return keys;
    }

    private static void addWaitMoveKeys(ComboMove.WaitComboMove waitMove, Set<Key> keys) {
        if (waitMove instanceof ComboMove.WaitComboMove.KeyWaitComboMove kwm) {
            switch (kwm.ignoredKeySet()) {
                case KeySet.Only only -> keys.addAll(only.keys());
                case KeySet.AllExcept allExcept -> keys.addAll(allExcept.keys());
            }
        }
        // PressWaitComboMove / ReleaseWaitComboMove: no specific keys to add.
    }

    public Set<String> aliasNames() {
        Set<String> names = new HashSet<>();
        for (MoveSet moveSet : moveSets) {
            if (moveSet instanceof KeyMoveSet kms) {
                for (KeyComboMove move : kms.requiredMoves())
                    addAliasName(move, names);
                for (KeyComboMove move : kms.optionalMoves())
                    addAliasName(move, names);
            }
        }
        // Include aliases that moves were expanded from.
        for (MoveSet moveSet : moveSets) {
            if (moveSet instanceof KeyMoveSet kms) {
                for (KeyComboMove move : kms.requiredMoves())
                    addExpandedFromAlias(move, names);
                for (KeyComboMove move : kms.optionalMoves())
                    addExpandedFromAlias(move, names);
            }
        }
        return names;
    }

    private static void addAliasName(KeyComboMove move, Set<String> names) {
        KeyOrAlias keyOrAlias = move.keyOrAlias();
        if (!move.negated() && keyOrAlias.isAlias())
            names.add(keyOrAlias.aliasName());
    }

    private static void addExpandedFromAlias(KeyComboMove move, Set<String> names) {
        if (move.expandedFromAlias() != null)
            names.add(move.expandedFromAlias());
    }

    /**
     * Returns names used in negated moves (alias name or key name).
     */
    public Set<String> negatedNames() {
        return moveSets.stream()
                       .filter(moveSet -> moveSet instanceof KeyMoveSet)
                       .map(moveSet -> (KeyMoveSet) moveSet)
                       .flatMap(moveSet -> Stream.concat(
                               moveSet.requiredMoves().stream(),
                               moveSet.optionalMoves().stream()))
                       .filter(KeyComboMove::negated)
                       .map(move -> {
                           KeyOrAlias koa = move.keyOrAlias();
                           return koa.isAlias() ? koa.aliasName() : koa.key().name();
                       })
                       .collect(Collectors.toSet());
    }

    public static ComboSequence ofMoves(List<KeyComboMove> moves) {
        List<MoveSet> moveSets = new ArrayList<>();
        for (KeyComboMove move : moves) {
            moveSets.add(new KeyMoveSet(List.of(move), List.of()));
        }
        return new ComboSequence(moveSets, Set.of());
    }

    @Override
    public String toString() {
        return moveSets.stream().map(Object::toString).collect(Collectors.joining(" "));
    }

}
