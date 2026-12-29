package mousemaster.history;

import mousemaster.hint.HintRectangles;
import mousemaster.ocr.RecognizedText;
import mousemaster.ocr.RecognizedText.TextCharacter;
import mousemaster.screen.Offset;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class PositionHistory {

    private static final Logger logger = LoggerFactory.getLogger(PositionHistory.class);

    /**
     * hintCell is the cell of the hint the position was saved at (see {@link HintRectangles}),
     * null if it was not saved at a hint. textFollowState is null if the position follows no text.
     * rangeOtherEndOffset is null if the position has no range.
     */
    public record SavedPosition(Point point, Rectangle hintCell, TextFollowState textFollowState,
                                Offset rangeOtherEndOffset) {

        /**
         * True when the two are one place: at most half of a line apart in the same text, or on the
         * same pixel without a text.
         */
        boolean near(SavedPosition other) {
            double maxPixelCount = textFollowState == null ? 0.5 :
                    Objects.requireNonNullElse(textFollowState.nearbyText,
                                    textFollowState.lastFollowedText)
                           .linePitch(textFollowState.nearbyTextPoint) / 2d;
            return inSameText(other) &&
                   Math.abs(point.x() - other.point.x()) <= maxPixelCount &&
                   Math.abs(point.y() - other.point.y()) <= maxPixelCount;
        }

        /** Two places can have the same point, as the same line of the window in two tabs. */
        boolean inSameText(SavedPosition other) {
            return textFollowState == null || other.textFollowState == null ?
                    textFollowState == other.textFollowState :
                    textFollowState.lastFollowedText == other.textFollowState.lastFollowedText;
        }

        /**
         * Finds the lines around the position in text, and returns where the position is then. Null
         * if text does not have these lines. If it has them twice, the point tells which ones
         * to take, when text is lastFollowedText.
         */
        public Point pointIn(RecognizedText text, Rectangle area) {
            if (textFollowState.nearbyText == null)
                return point;
            Point nearbyTextPoint = textFollowState.nearbyTextPoint;
            Offset expectedOffset = textFollowState.lastFollowedText != text ? null : new Offset(
                    (int) Math.round(point.x() - nearbyTextPoint.x()),
                    (int) Math.round(point.y() - nearbyTextPoint.y()));
            Offset offset =
                    textFollowState.nearbyText.offsetOfAllWordsIn(text, area, expectedOffset);
            return offset == null ? null : new Point(nearbyTextPoint.x() + offset.x(),
                    nearbyTextPoint.y() + offset.y());
        }

        /**
         * The position after a scan, whose text is newText: see moveWithText. The point moves too
         * if the position is in movedTextRectangle, or if an earlier scroll moved it out of there.
         */
        SavedPosition positionAfterScan(RecognizedText newText, Offset textOffset,
                                        Rectangle movedTextRectangle) {
            Rectangle viewport = textFollowState.viewport;
            boolean moved = movedTextRectangle != null &&
                            (viewport == null || viewport.contains(point.x(), point.y()) ?
                                    movedTextRectangle.contains(point.x(), point.y()) :
                                    !movedTextRectangle.intersection(viewport).isEmpty());
            return new SavedPosition(
                    moved ? new Point(point.x() + textOffset.x(), point.y() + textOffset.y()) :
                            point,
                    hintCell,
                    new TextFollowState(textFollowState.nearbyText,
                            textFollowState.nearbyTextPoint, newText,
                            moved ? movedTextRectangle : viewport),
                    rangeOtherEndOffset);
        }

        SavedPosition positionIn(Point newPoint, RecognizedText newNearbyText,
                                 RecognizedText newText) {
            return new SavedPosition(newPoint, hintCell, new TextFollowState(newNearbyText,
                    newPoint, newText, textFollowState.viewport), rangeOtherEndOffset);
        }

    }

    /**
     * What a position needs to stay on its text when the text moves.
     * nearbyText has the lines around the position at its save or after its last edit, when it was
     * at nearbyTextPoint, null when the position was saved after its text changed, before a scan.
     * lastFollowedText is the last text that the position followed, with its point moved as far as
     * the words that are also in the text before. A text without these words, as after a switch to
     * another tab, changes neither of them. viewport is the area that scrolls the position, null
     * before its first scroll.
     */
    public record TextFollowState(RecognizedText nearbyText, Point nearbyTextPoint,
                                  RecognizedText lastFollowedText, Rectangle viewport) {
    }

    private final HistoryKey key;
    private final HistoryConfiguration configuration;
    private final List<SavedPosition> savedPositions = new ArrayList<>();
    /**
     * The index of the position of the last cycle. Without cycle-wrap-enabled, a save puts it after
     * the last position.
     */
    private int cycleIndex = 0;
    private boolean cycleBetweenLastAndFirst;
    /**
     * Null before the first cycle. A scroll to it goes on after a save or a clear, which can remove
     * it from savedPositions.
     */
    private SavedPosition lastCycledPosition;
    private boolean lastCycleWrapped;

    public PositionHistory(HistoryKey key, HistoryConfiguration configuration) {
        this.key = key;
        this.configuration = configuration;
    }

    public HistoryConfiguration configuration() {
        return configuration;
    }

    public List<SavedPosition> savedPositions() {
        return savedPositions;
    }

    public List<Point> positions() {
        return savedPositions.stream().map(SavedPosition::point).toList();
    }

    public List<Rectangle> hintCells() {
        return savedPositions.stream()
                             .map(SavedPosition::hintCell)
                             .filter(Objects::nonNull)
                             .toList();
    }

    /**
     * Without cycle-wrap-enabled, each place is in the history once: a new save of it puts it at
     * the end.
     */
    public void save(SavedPosition savedPosition) {
        if (!configuration.cycleWrapEnabled())
            savedPositions.removeIf(savedPosition::near);
        else if (savedPositions.stream().anyMatch(
                other -> other.point().equals(savedPosition.point()) &&
                         other.inSameText(savedPosition)))
            return;
        if (savedPositions.size() == configuration.maxCount())
            savedPositions.removeFirst();
        savedPositions.add(savedPosition);
        moveCycleToEnd();
        logger.debug("Saved position (" + savedPosition.point().x() + ", " +
                     savedPosition.point().y() + ") to " + key);
    }

    public void unsave(Point position) {
        if (!savedPositions.removeIf(
                savedPosition -> savedPosition.point().equals(position)))
            return;
        cycleIndex = Math.min(cycleIndex, savedPositions.size());
        cycleBetweenLastAndFirst = true;
    }

    public void sortInReadingOrder(RecognizedText text) {
        savedPositions.sort(Comparator.comparingInt(
                savedPosition -> text.nearestCharacterIndex(savedPosition.point())));
        moveCycleToEnd();
    }

    private void moveCycleToEnd() {
        cycleIndex = configuration.cycleWrapEnabled() ? savedPositions.size() - 1 :
                savedPositions.size();
        cycleBetweenLastAndFirst = false;
    }

    public void clear() {
        savedPositions.clear();
        cycleIndex = 0;
        logger.debug("Reset " + key);
    }

    /**
     * The position that the cycle goes to, null if there is none.
     * Without cycle-wrap-enabled, a cycle back from the end also saves from, the place that it
     * leaves: a cycle forward can then return to it.
     */
    public SavedPosition cycle(int offset, SavedPosition from) {
        lastCycleWrapped = false;
        if (!configuration.cycleWrapEnabled()) {
            if (offset < 0 && cycleIndex == savedPositions.size()) {
                save(from);
                cycleIndex = savedPositions.size() - 1;
            }
            int newCycleIndex = cycleIndex + offset;
            if (newCycleIndex < 0 || newCycleIndex >= savedPositions.size())
                return null;
            cycleIndex = newCycleIndex;
            return cycled(savedPositions.get(cycleIndex));
        }
        if (savedPositions.isEmpty())
            return null;
        if (cycleBetweenLastAndFirst)
            cycleIndex = offset > 0 ? -1 : savedPositions.size();
        cycleBetweenLastAndFirst = false;
        for (int positionIndex = 0; positionIndex < savedPositions.size(); positionIndex++) {
            Point point = savedPositions.get(positionIndex).point();
            if (Math.round(point.x()) == Math.round(from.point().x()) &&
                Math.round(point.y()) == Math.round(from.point().y())) {
                cycleIndex = positionIndex;
                break;
            }
        }
        int newCycleIndex = cycleIndex + offset;
        lastCycleWrapped = newCycleIndex < 0 || newCycleIndex >= savedPositions.size();
        cycleIndex = Math.floorMod(newCycleIndex, savedPositions.size());
        return cycled(savedPositions.get(cycleIndex));
    }

    /** With multiplier 2, the second position from the first one or from the last one. Null if
     *  there is none. */
    public SavedPosition cycleFirstOrLast(boolean first, int multiplier) {
        lastCycleWrapped = false;
        cycleBetweenLastAndFirst = false;
        if (savedPositions.isEmpty())
            return null;
        int index = Math.min(Math.max(1, multiplier), savedPositions.size()) - 1;
        cycleIndex = first ? index : savedPositions.size() - 1 - index;
        return cycled(savedPositions.get(cycleIndex));
    }

    /** With cycle-unsave-enabled, a cycle unsaves its position, even if it fails because the text
     *  of the position is not on the screen any more. */
    private SavedPosition cycled(SavedPosition savedPosition) {
        lastCycledPosition = savedPosition;
        if (configuration.cycleUnsaveEnabled())
            unsave(savedPosition.point());
        return savedPosition;
    }

    public SavedPosition lastCycledPosition() {
        return lastCycledPosition;
    }

    public boolean lastCycleWrapped() {
        return lastCycleWrapped;
    }

    /** The last cycled position is at that point in newText. Its viewport is not known. */
    public void moveLastCycledPosition(RecognizedText newText, Point point) {
        TextFollowState textFollowState = lastCycledPosition.textFollowState();
        SavedPosition movedPosition = new SavedPosition(point, lastCycledPosition.hintCell(),
                new TextFollowState(textFollowState.nearbyText(),
                        textFollowState.nearbyTextPoint(), newText, null),
                lastCycledPosition.rangeOtherEndOffset());
        savedPositions.replaceAll(savedPosition ->
                savedPosition.equals(lastCycledPosition) ? movedPosition : savedPosition);
        lastCycledPosition = movedPosition;
    }

    /** The lastFollowedText of each position that follows its text. */
    public Set<RecognizedText> lastFollowedTexts() {
        return Stream.concat(savedPositions.stream(), Stream.ofNullable(lastCycledPosition))
                     .map(SavedPosition::textFollowState)
                     .filter(Objects::nonNull)
                     .map(TextFollowState::lastFollowedText)
                     .collect(Collectors.toSet());
    }

    /**
     * After a scan, whose text is newText, moves each position whose lastFollowedText is text.
     * textOffset is how far the words moved from text to newText. Only the words in
     * movedTextRectangle moved: not those of a tab bar above a page that scrolls. It is null when
     * no words moved.
     */
    public void moveWithText(RecognizedText text, RecognizedText newText, Offset textOffset,
                             Rectangle movedTextRectangle) {
        UnaryOperator<SavedPosition> move = savedPosition ->
                savedPosition.textFollowState() == null ||
                savedPosition.textFollowState().lastFollowedText() != text ? savedPosition :
                        savedPosition.positionAfterScan(newText, textOffset, movedTextRectangle);
        savedPositions.replaceAll(move);
        if (lastCycledPosition != null)
            lastCycledPosition = move.apply(lastCycledPosition);
    }

    public void moveWithoutNearbyText(RecognizedText text, RecognizedText newText,
                                      RecognizedText viewportText, int nearbyLineCount) {
        UnaryOperator<SavedPosition> move = savedPosition -> {
            TextFollowState textFollowState = savedPosition.textFollowState();
            if (textFollowState == null || textFollowState.lastFollowedText() != text ||
                textFollowState.nearbyText() != null)
                return savedPosition;
            Point newPoint = viewportText.nearestCharacterRectangle(savedPosition.point()).center();
            return savedPosition.positionIn(newPoint,
                    viewportText.nearbyText(newPoint, nearbyLineCount), newText);
        };
        savedPositions.replaceAll(move);
        if (lastCycledPosition != null)
            lastCycledPosition = move.apply(lastCycledPosition);
    }

    public void moveWithEdit(RecognizedText text, RecognizedText newText,
                             RecognizedText viewportText,
                             Map<TextCharacter, TextCharacter> newCharacterByCharacter,
                             int nearbyLineCount) {
        UnaryOperator<SavedPosition> move = savedPosition -> {
            if (savedPosition.textFollowState() == null ||
                savedPosition.textFollowState().lastFollowedText() != text)
                return savedPosition;
            Point point = savedPosition.point();
            TextCharacter character = text.nearestCharacter(point);
            TextCharacter newCharacter = newCharacterByCharacter.get(character);
            if (newCharacter == null || !character.cell().contains(point.x(), point.y()))
                return savedPosition;
            Point newPoint = newCharacter.cell().center();
            return savedPosition.positionIn(newPoint,
                    viewportText.nearbyText(newPoint, nearbyLineCount), newText);
        };
        savedPositions.replaceAll(move);
        if (lastCycledPosition != null)
            lastCycledPosition = move.apply(lastCycledPosition);
    }

}
