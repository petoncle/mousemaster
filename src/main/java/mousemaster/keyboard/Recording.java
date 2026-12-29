package mousemaster.keyboard;

import mousemaster.keyboard.KeyEvent.PressKeyEvent;
import mousemaster.keyboard.KeyEvent.ReleaseKeyEvent;
import mousemaster.macro.KeyMacroMove;
import mousemaster.macro.Macro;
import mousemaster.macro.MacroMove;
import mousemaster.macro.MacroMoveDestination;
import mousemaster.macro.MacroParallel;
import mousemaster.macro.MacroSequence;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.SequencedSet;
import java.util.stream.Stream;

final class Recording {

    /** screenStillTime is null when the moves did not change the screen. */
    private record RecordedParallel(List<MacroMove> moves, Instant time,
                                    Instant screenStillTime, boolean screenChangedAfterStill) {
    }

    private record KeptWait(Instant start, Instant end) {
    }

    private final String registerName;
    private final Key comboCompletingKey;
    private final boolean idleWaitsKept;
    private final List<RecordedParallel> parallels = new ArrayList<>();
    private List<MacroMove> moves = new ArrayList<>();
    private Instant screenStillTime;
    private boolean screenChangedAfterStill;
    private final SequencedSet<Key> pressedKeys = new LinkedHashSet<>();
    private Instant lastKeyEventTime;
    private final List<KeptWait> keptWaits = new ArrayList<>();
    private Instant keptWaitStartTime;

    Recording(String registerName, Key comboCompletingKey, boolean idleWaitsKept) {
        this.registerName = registerName;
        this.comboCompletingKey = comboCompletingKey;
        this.idleWaitsKept = idleWaitsKept;
    }

    String registerName() {
        return registerName;
    }

    Key comboCompletingKey() {
        return comboCompletingKey;
    }

    void add(KeyEvent keyEvent) {
        Key key = keyEvent.key();
        if (keyEvent.isRelease() && !pressedKeys.remove(key))
            return;
        if (lastKeyEventTime != null && keyEvent.time().isAfter(lastKeyEventTime)) {
            parallels.add(new RecordedParallel(moves, lastKeyEventTime, screenStillTime,
                    screenChangedAfterStill));
            moves = new ArrayList<>();
            screenStillTime = null;
            screenChangedAfterStill = false;
        }
        lastKeyEventTime = keyEvent.time();
        if (keyEvent.isPress())
            pressedKeys.add(key);
        moves.add(keyMove(key, keyEvent.isPress()));
    }

    void screenChanged(Instant screenStillTime, boolean screenChangedAfterStill) {
        if (lastKeyEventTime == null)
            return;
        this.screenStillTime = screenStillTime;
        this.screenChangedAfterStill = screenChangedAfterStill;
    }

    void updateKeptWait(Instant now, boolean waitKept) {
        if (keptWaitStartTime != null)
            keepWait(keptWaitStartTime, now);
        keptWaitStartTime = waitKept ? now : null;
    }

    /** The kept waits stay in order and never overlap: a new one merges with those it touches. */
    void keepWait(Instant start, Instant end) {
        if (!end.isAfter(start))
            return;
        int index = keptWaits.size();
        while (index > 0 && keptWaits.get(index - 1).start().isAfter(end))
            index--;
        Instant mergedStart = start;
        Instant mergedEnd = end;
        while (index > 0 && !keptWaits.get(index - 1).end().isBefore(mergedStart)) {
            index--;
            KeptWait keptWait = keptWaits.remove(index);
            if (keptWait.start().isBefore(mergedStart))
                mergedStart = keptWait.start();
            if (keptWait.end().isAfter(mergedEnd))
                mergedEnd = keptWait.end();
        }
        keptWaits.add(index, new KeptWait(mergedStart, mergedEnd));
    }

    boolean empty() {
        return lastKeyEventTime == null;
    }

    List<KeyEvent> keyEvents(Instant time) {
        List<KeyEvent> keyEvents = new ArrayList<>();
        Stream.concat(parallels.stream().flatMap(parallel -> parallel.moves().stream()),
                      moves.stream())
              .map(KeyMacroMove.class::cast)
              .forEach(move -> keyEvents.add(move.press() ?
                      new PressKeyEvent(time, move.keyOrAlias().key()) :
                      new ReleaseKeyEvent(time, move.keyOrAlias().key())));
        for (Key key : pressedKeys.reversed())
            keyEvents.add(new ReleaseKeyEvent(time, key));
        return keyEvents;
    }

    String text() {
        List<MacroMove> movesWithReleases = new ArrayList<>(moves);
        for (Key key : pressedKeys.reversed())
            movesWithReleases.add(keyMove(key, false));
        List<RecordedParallel> parallelsWithReleases = new ArrayList<>(parallels);
        parallelsWithReleases.add(
                new RecordedParallel(movesWithReleases, lastKeyEventTime, null, false));
        List<MacroParallel> macroParallels = new ArrayList<>();
        for (int index = 0; index < parallelsWithReleases.size() - 1; index++) {
            RecordedParallel recordedParallel = parallelsWithReleases.get(index);
            Instant nextTime = parallelsWithReleases.get(index + 1).time();
            Duration recordedWaitDuration = Duration.between(recordedParallel.time(), nextTime);
            // A key that waited for a jump or a scan is recorded after the screen changes that
            // came after it: the wait still ends at the key.
            Instant screenStillTime = recordedParallel.screenStillTime() == null ||
                                      recordedParallel.screenStillTime().isBefore(nextTime) ?
                    recordedParallel.screenStillTime() : nextTime;
            if (idleWaitsKept)
                macroParallels.add(
                        new MacroParallel(recordedParallel.moves(), null, recordedWaitDuration));
            else if (screenStillTime == null)
                macroParallels.add(new MacroParallel(recordedParallel.moves(), null,
                        keptWaitDuration(recordedParallel.time(), nextTime)));
            else {
                Duration keptWaitDurationBeforeStill =
                        keptWaitDuration(recordedParallel.time(), screenStillTime);
                Duration keptWaitDurationAfterStill =
                        keptWaitDuration(screenStillTime, nextTime);
                Duration maxSettleDuration = Duration.ofMillis(recordedWaitDuration
                        .minus(keptWaitDurationBeforeStill).minus(keptWaitDurationAfterStill)
                        .toMillis());
                macroParallels.add(new MacroParallel(recordedParallel.moves(), null,
                        keptWaitDurationBeforeStill));
                Duration minSettleDuration = !recordedParallel.screenChangedAfterStill() ?
                        Duration.ZERO : Duration.ofMillis(Math.max(0, Duration.between(
                                recordedParallel.time(), screenStillTime)
                                .minus(keptWaitDurationBeforeStill).toMillis()));
                if (maxSettleDuration.isPositive())
                    macroParallels.add(new MacroParallel(List.of(), minSettleDuration,
                            maxSettleDuration));
                macroParallels.add(
                        new MacroParallel(List.of(), null, keptWaitDurationAfterStill));
            }
        }
        macroParallels.add(
                new MacroParallel(parallelsWithReleases.getLast().moves(), null, Duration.ZERO));
        return Macro.outputString(new MacroSequence(joinParallelsWithoutWait(macroParallels)));
    }

    /** Rounded up to the millisecond: a wait of the text is never shorter than its kept waits. */
    private Duration keptWaitDuration(Instant start, Instant end) {
        Duration duration = Duration.ZERO;
        for (KeptWait keptWait : keptWaits) {
            Instant keptStart = keptWait.start().isAfter(start) ? keptWait.start() : start;
            Instant keptEnd = keptWait.end().isBefore(end) ? keptWait.end() : end;
            if (keptEnd.isAfter(keptStart))
                duration = duration.plus(Duration.between(keptStart, keptEnd));
        }
        return Duration.ofMillis(Math.ceilDiv(duration.toNanos(), Duration.ofMillis(1).toNanos()));
    }

    private static List<MacroParallel> joinParallelsWithoutWait(List<MacroParallel> parallels) {
        List<MacroParallel> joinedParallels = new ArrayList<>();
        List<MacroMove> joinedMoves = new ArrayList<>();
        for (MacroParallel parallel : parallels) {
            joinedMoves.addAll(parallel.moves());
            if (parallel.maxDuration().isZero() && !parallel.settles())
                continue;
            joinedParallels.add(
                    new MacroParallel(joinedMoves, parallel.minDuration(),
                            parallel.maxDuration()));
            joinedMoves = new ArrayList<>();
        }
        if (!joinedMoves.isEmpty())
            joinedParallels.add(new MacroParallel(joinedMoves, null, Duration.ZERO));
        return joinedParallels;
    }

    private static KeyMacroMove keyMove(Key key, boolean press) {
        return new KeyMacroMove(KeyOrAlias.ofKey(key), false, press,
                MacroMoveDestination.MOUSEMASTER);
    }

}
