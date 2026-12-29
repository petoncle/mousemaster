package mousemaster.ocr;

import mousemaster.platform.DesktopCapture;
import mousemaster.screen.Rectangle;
import mousemaster.vision.ConnectedComponentFinder;
import mousemaster.vision.Dilation;
import mousemaster.vision.InkDetector;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import static mousemaster.platform.DesktopCapture.bytesPerPixel;

/** The text lines of a capture, found in its ink without a model. */
public final class TextLineFinder {

    private static final int minimumWidthToHalve = 2560;
    /** A line taller than this would take in its neighbors once grown by its margins. */
    private static final int maximumGlyphHeight = 90;
    private static final int minimumGlyphHeight = 5;
    private static final int maximumSeparatorHeight = 3;
    private static final int minimumSeparatorAspectRatio = 12;
    /** Fewer alike marks in a row can be the marks of letters. */
    private static final int minimumDotCount = 5;
    /** A width or a height on the pixel grid rounds up or down. */
    private static final int maximumRoundingDifference = 1;
    /** 口 looks like a border, but a border around text is wider. */
    private static final double minimumBorderAspectRatio = 1.5;
    private static final int minimumBorderHeight = 8;
    private static final double minimumBorderEdgeInkPercent = 0.6;
    private static final int borderThickness = 3;
    private static final int maximumBorderPieceGap = 5;
    /** A run of touching Chinese characters looks like a border but inks its inside. */
    private static final double maximumBorderInnerInkPercent = 0.05;
    private static final int minimumPaneHeight = 12;
    private static final double minimumInnerComponentHeightPercent = 0.1;
    private static final int minimumPaneAspectRatio = 2;
    /** Ink this close to the background color is the edge of a fill, not a letter. */
    private static final int maximumEdgeInkColorDifference = 8;
    private static final int minimumPaneToInnerComponentHeightRatio = 2;
    private static final double minimumPaneEnclosedPercent = 0.15;
    /** The ink detector marks one row where a background meets the background under it. */
    private static final int backgroundEdgeRowCount = 1;
    private static final double minimumNarrowerPieceXOverlapPercent = 0.5;
    private static final double maximumStackedSizePercent = 0.6;
    private static final int minimumStripAspectRatio = 15;
    private static final double maximumStackGapToLargerPieceHeightRatio = 0.3;
    private static final double maximumSmallerPieceYOverlapPercent = 0.5;
    private static final double maximumGlyphToTallestPieceHeightRatio = 2.6;
    private static final double maximumJoinGapToTallerGlyphHeightRatio = 1.6;
    private static final double maximumJoinTallerToShorterGlyphHeightRatio = 2.5;
    private static final double minimumShorterCoreOverlapPercent = 0.5;
    private static final double minimumTallGlyphToMedianGlyphHeightRatio = 2.2;
    private static final double minimumTwoRowGroupToMedianPieceHeightRatio = 1.8;
    private static final double maximumDividingPixelRowCoveragePercent = 0.25;
    /** A piece taller than the maximum holds touching letters of two rows. */
    private static final double minimumLetterToMedianHeightRatio = 0.7,
            maximumLetterToMedianHeightRatio = 1.5;
    private static final double maximumJoinGapToTallerRowHeightRatio = 0.5;
    private static final double maximumJoinXOverlapToShorterRowHeightRatio = 0.5;
    private static final double minimumJoinShorterBandOverlapPercent = 0.5;
    private static final double maximumJoinTallerToShorterBandHeightRatio = 2.0;
    private static final double minimumWordGapToRowHeightRatio = 0.15;
    private static final double maximumWordGapToRowHeightRatio = 1.4;
    private static final int maximumBarWidth = 2;
    private static final double maximumBarWidthToHeightRatio = 0.15;
    private static final int inkColorTolerance = 90;
    private static final int backgroundColorTolerance = 90;
    private static final double minimumPictureRingPercent = 0.5;
    private static final double minimumColorChangeGapToRowHeightRatio = 0.2;
    private static final double minimumUnderscoreToGapWidthPercent = 0.5;
    private static final double maximumUnderscoreDepthToGlyphHeightRatio = 0.5;
    private static final double minimumIconToTextHeightRatio = 1.3;
    private static final double minimumIconGapToTextHeightRatio = 0.25;
    private static final double maximumIconWidthToHeightRatio = 1.5;
    private static final double maximumLetterGapToTextHeightRatio = 0.5;
    private static final double maximumRowToMedianGlyphHeightRatio = 2.2;
    private static final double minimumBandOverlapPercent = 0.3;
    private static final double maximumOffBandGlyphPercent = 0.1;
    private static final double minimumTwoRowGlyphToMedianGlyphHeightRatio = 1.6;
    private static final double maximumBandDistanceToMedianGlyphHeightRatio = 0.5;
    private static final double minimumRowCenterGapToMedianGlyphHeightRatio = 0.7;
    private static final double minimumOutlierToMedianGlyphHeightRatio = 2.5;
    private static final double minimumShorterLineYOverlapPercent = 0.6;
    private static final double maximumTallerToShorterLineHeightRatio = 1.4;
    private static final double maximumJoinedToTallerLineHeightRatio = 1.4;
    private static final double maximumBaselineShiftToMedianGlyphHeightRatio = 0.4;
    private static final double minimumShorterLineAreaOverlapPercent = 0.5;
    private static final double maximumTallerToShorterMedianGlyphHeightRatio = 1.3;
    private static final double minimumNarrowerLineXOverlapPercent = 0.5;
    private static final double maximumLineGapToMedianGlyphHeightRatio = 0.6;
    private static final double minimumValleyDistanceToMedianGlyphHeightRatio = 0.6;
    private static final double maximumValleyInkPercent = 0.35;
    private static final double maximumMarkYDistanceToLineHeightRatio = 1.0 / 3;
    private static final double maximumMarkXDistanceToLineHeightRatio = 0.4;
    private static final double maximumSignSizeToLineHeightRatio = 0.5;
    private static final double maximumEndSignSizeToLineHeightRatio = 0.4;
    /** An opening quote is close to its text, and a full-width colon has a gap on each side. */
    private static final double maximumLeftSignGapToLineHeightRatio = 0.15,
            maximumRightSignGapToLineHeightRatio = 0.6;
    private static final double maximumEdgeSignRiseToLineHeightRatio = 0.6,
            maximumLeftEdgeSignGapToLineHeightRatio = 0.4;
    private static final int maximumBottomSignGlyphCount = 2;
    private static final int minimumLineWidth = 4;
    private static final double maximumTrimmedShorterLineYOverlapPercent = 0.5;
    private static final double minimumTwoRowToRowHeightRatio = 1.6;
    private static final double minimumWidestRowWidthToHeightRatio = 4;

    private final byte[] rgb;
    private final int width;
    private final int height;
    private final int words;
    private final long[] ink;
    private final DesktopCapture capture;

    private TextLineFinder(byte[] rgb, int width, int height) {
        this.rgb = rgb;
        this.width = width;
        this.height = height;
        words = Dilation.words(width);
        ink = InkDetector.ink(rgb, width, height);
        capture = new DesktopCapture(new Rectangle(0, 0, width, height), rgb, width, height);
    }

    /** The rows can replace the lines: a line as tall as two rows holds rows that touch, or a
     *  picture. */
    public record LineDivision(List<Rectangle> replacedLines, List<Rectangle> rows) {
    }

    /** The rectangles around the ink of the lines of the RGB capture. The signs between two
     *  words, which are made of marks only, go to signRectangles. */
    public static List<Rectangle> lines(byte[] rgb, int width, int height,
                                        List<Rectangle> signRectangles,
                                        List<LineDivision> lineDivisions) {
        if (width < minimumWidthToHalve)
            return new TextLineFinder(rgb, width, height).lines(signRectangles, lineDivisions);
        List<Rectangle> halvedSignRectangles = new ArrayList<>();
        List<LineDivision> halvedLineDivisions = new ArrayList<>();
        List<Rectangle> halvedLineRectangles =
                new TextLineFinder(halvedRgb(rgb, width, height), width / 2, height / 2)
                        .lines(halvedSignRectangles, halvedLineDivisions);
        signRectangles.addAll(doubledRectangles(halvedSignRectangles));
        for (LineDivision halvedLineDivision : halvedLineDivisions)
            lineDivisions.add(
                    new LineDivision(doubledRectangles(halvedLineDivision.replacedLines()),
                            doubledRectangles(halvedLineDivision.rows())));
        return doubledRectangles(halvedLineRectangles);
    }

    private static List<Rectangle> doubledRectangles(List<Rectangle> rectangles) {
        return rectangles.stream()
                         .map(rectangle -> new Rectangle(rectangle.x() * 2, rectangle.y() * 2,
                                 rectangle.width() * 2, rectangle.height() * 2))
                         .toList();
    }

    private static byte[] halvedRgb(byte[] rgb, int width, int height) {
        int halfWidth = width / 2, halfHeight = height / 2;
        byte[] halvedRgb = new byte[halfWidth * halfHeight * bytesPerPixel];
        IntStream.range(0, halfHeight).parallel().forEach(y -> {
            for (int x = 0; x < halfWidth; x++)
                for (int channel = 0; channel < bytesPerPixel; channel++) {
                    int topLeft = (2 * y * width + 2 * x) * bytesPerPixel + channel;
                    int bottomLeft = topLeft + width * bytesPerPixel;
                    int sum = (rgb[topLeft] & 0xff) + (rgb[topLeft + bytesPerPixel] & 0xff) +
                              (rgb[bottomLeft] & 0xff) + (rgb[bottomLeft + bytesPerPixel] & 0xff);
                    halvedRgb[(y * halfWidth + x) * bytesPerPixel + channel] =
                            (byte) ((sum + 2) / 4);
                }
        });
        return halvedRgb;
    }

    private List<Rectangle> lines(List<Rectangle> signRectangles,
                                  List<LineDivision> lineDivisions) {
        List<Rectangle> components =
                ConnectedComponentFinder.boundingBoxes(ink, width, height, 1);
        List<Rectangle> sortedComponents = new ArrayList<>(components);
        sortedComponents.sort(Comparator.comparingInt(Rectangle::x));
        Set<Rectangle> dividedBorderPieces = dividedBorderPieces(sortedComponents);
        List<Rectangle> dottedSeparators = dottedSeparators(sortedComponents);
        List<Rectangle> pieces = new ArrayList<>();
        for (Rectangle component : components) {
            if (dividedBorderPieces.contains(component) || dottedSeparators.stream().anyMatch(
                    dottedSeparator -> dottedSeparator.contains(component)))
                continue;
            if (isGlyphPiece(component, sortedComponents))
                pieces.add(component);
            else if (component.height() <= maximumGlyphHeight &&
                     (isBorderAroundGlyphs(component, sortedComponents) ||
                      isPane(component, sortedComponents)))
                pieces.addAll(piecesTouchingFillEdges(component, sortedComponents));
        }
        List<Glyph> glyphs = new ArrayList<>();
        List<Rectangle> marks = new ArrayList<>();
        addGlyphsAndMarks(glyphs(pieces), glyphs, marks);
        List<List<Glyph>> rows = rows(glyphs);
        List<Glyph> unstackedGlyphs = unstackedGlyphs(rows);
        if (unstackedGlyphs != null) {
            glyphs.clear();
            addGlyphsAndMarks(unstackedGlyphs, glyphs, marks);
            rows = rows(glyphs);
        }
        int medianGlyphHeight = glyphs.isEmpty() ? 0 : TextBlock.median(
                glyphs.stream().map(glyph -> glyph.rectangle().height()).toList());
        List<Line> lines = new ArrayList<>();
        for (List<Glyph> row : joinedRows(rows))
            divideIntoLines(row, lines);
        lines = dividedNearLines(resolvedLines(dividedMultiRowLines(
                trimmedLines(lines, medianGlyphHeight))));
        List<Rectangle> sortedMarks = new ArrayList<>(marks);
        sortedMarks.sort(Comparator.comparingInt(Rectangle::x));
        lines = lines.stream()
                     .map(line -> withoutBorderSides(line, sortedMarks))
                     .filter(line -> line != null)
                     .toList();
        List<Rectangle> lineRectangles =
                lineRectanglesWithSigns(lines, sortedMarks, medianGlyphHeight);
        List<Rectangle> farMarks = new ArrayList<>();
        List<Rectangle> trimmedLineRectangles = trimmedLineRectangles(
                lineRectanglesWithMarks(lineRectangles, marks, farMarks)
                        .stream()
                        .filter(TextLineFinder::hasLineSize)
                        .toList());
        List<Rectangle> wordGapSigns = signRectanglesBetweenWords(farMarks, trimmedLineRectangles);
        signRectangles.addAll(wordGapSigns);
        List<Rectangle> endMarks = farMarks.stream()
                .filter(farMark -> wordGapSigns.stream().noneMatch(sign -> sign.contains(farMark)))
                .toList();
        List<Rectangle> signedLineRectangles = lineRectanglesWithEndColons(trimmedLineRectangles,
                endMarks, marks, medianGlyphHeight);
        lineDivisions.addAll(lineDivisions(signedLineRectangles));
        return signedLineRectangles;
    }

    private static void addGlyphsAndMarks(List<Glyph> stackedGlyphs, List<Glyph> glyphs,
                                          List<Rectangle> marks) {
        for (Glyph glyph : stackedGlyphs) {
            if (glyph.rectangle().height() >= minimumGlyphHeight)
                glyphs.add(glyph);
            else
                marks.add(glyph.rectangle());
        }
    }

    private List<List<Glyph>> rows(List<Glyph> glyphs) {
        List<List<Glyph>> rows = new ArrayList<>();
        for (List<Glyph> glyphGroup : glyphGroups(glyphs))
            divideIntoRows(glyphGroup, rows);
        return rows;
    }

    private boolean isGlyphPiece(Rectangle component, List<Rectangle> sortedComponents) {
        return component.height() <= maximumGlyphHeight && !isSeparator(component) &&
               !isBorderAroundGlyphs(component, sortedComponents) &&
               !isPane(component, sortedComponents);
    }

    private static boolean isSeparator(Rectangle rectangle) {
        return rectangle.height() <= maximumSeparatorHeight &&
               rectangle.width() > minimumSeparatorAspectRatio * rectangle.height();
    }

    /** The start of a rounded corner, or a dot across two pixel rows, makes a separator taller. */
    private static boolean isThinLine(Rectangle rectangle) {
        return rectangle.height() < minimumGlyphHeight &&
               rectangle.width() > minimumSeparatorAspectRatio * rectangle.height();
    }

    /** The ink detector divides a dotted or dashed separator into dots. */
    private static List<Rectangle> dottedSeparators(List<Rectangle> sortedComponents) {
        List<Rectangle> dots = sortedComponents.stream()
                .filter(component -> component.height() < minimumGlyphHeight)
                .toList();
        int[] parent = IntStream.range(0, dots.size()).toArray();
        for (int i = 0; i < dots.size(); i++) {
            Rectangle dot = dots.get(i);
            for (int j = i + 1; j < dots.size() &&
                                dots.get(j).x() <= dot.x() + dot.width() + maximumBorderPieceGap;
                 j++) {
                Rectangle otherDot = dots.get(j);
                if (otherDot.y() < dot.y() + dot.height() &&
                    dot.y() < otherDot.y() + otherDot.height() &&
                    Math.abs(otherDot.width() - dot.width()) <= maximumRoundingDifference &&
                    Math.abs(otherDot.height() - dot.height()) <= maximumRoundingDifference)
                    union(parent, i, j);
            }
        }
        return groups(dots, parent).stream()
                                   .filter(run -> run.size() >= minimumDotCount)
                                   .map(Rectangle::union)
                                   .filter(TextLineFinder::isThinLine)
                                   .toList();
    }

    /** The ink detector misses the pale pixels of a rounded corner, which divides its border. */
    private Set<Rectangle> dividedBorderPieces(List<Rectangle> sortedComponents) {
        List<Rectangle> borderEdges =
                sortedComponents.stream().filter(TextLineFinder::isThinLine).toList();
        Set<Rectangle> dividedBorderPieces = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Rectangle topEdge : borderEdges) {
            Rectangle bottomEdge = bottomBorderEdge(topEdge, borderEdges);
            if (bottomEdge == null)
                continue;
            List<Rectangle> edges = List.of(topEdge, bottomEdge);
            Rectangle edgeSpan = Rectangle.union(edges);
            List<Rectangle> outerPieces =
                    piecesLinkedTo(edges, piecesBeyondEdgeEnds(edgeSpan, sortedComponents));
            if (outerPieces.isEmpty())
                continue;
            Rectangle border = Rectangle.union(List.of(edgeSpan, Rectangle.union(outerPieces)));
            if (!isBorderAroundGlyphs(border, sortedComponents))
                continue;
            dividedBorderPieces.addAll(edges);
            for (Rectangle outerPiece : outerPieces)
                if (isSideOrCorner(outerPiece, border, edgeSpan))
                    dividedBorderPieces.add(outerPiece);
        }
        return dividedBorderPieces;
    }

    /** Null if no edge under the top edge has the same ends. */
    private static Rectangle bottomBorderEdge(Rectangle topEdge, List<Rectangle> borderEdges) {
        Rectangle bottomEdge = null;
        for (int i = RecognizedText.firstIndexFailing(borderEdges.size(),
                     index -> borderEdges.get(index).x() < topEdge.x() - borderThickness);
             i < borderEdges.size() && borderEdges.get(i).x() <= topEdge.x() + borderThickness;
             i++) {
            Rectangle edge = borderEdges.get(i);
            int borderHeight = edge.y() + edge.height() - topEdge.y();
            if (Math.abs(edge.x() + edge.width() - (topEdge.x() + topEdge.width())) <=
                borderThickness &&
                borderHeight >= minimumBorderHeight && borderHeight <= maximumGlyphHeight &&
                (bottomEdge == null || edge.y() < bottomEdge.y()))
                bottomEdge = edge;
        }
        return bottomEdge;
    }

    private static List<Rectangle> piecesBeyondEdgeEnds(Rectangle edgeSpan,
                                                        List<Rectangle> sortedComponents) {
        int reach = edgeSpan.height() / 2;
        int edgeRight = edgeSpan.x() + edgeSpan.width();
        List<Rectangle> pieces = new ArrayList<>();
        for (int i = RecognizedText.firstIndexFailing(sortedComponents.size(),
                     index -> sortedComponents.get(index).x() < edgeSpan.x() - reach);
             i < sortedComponents.size() && sortedComponents.get(i).x() <= edgeRight + reach;
             i++) {
            Rectangle component = sortedComponents.get(i);
            int componentRight = component.x() + component.width();
            if ((componentRight <= edgeSpan.x() ||
                 component.x() >= edgeRight && componentRight <= edgeRight + reach) &&
                component.y() >= edgeSpan.y() &&
                component.y() + component.height() <= edgeSpan.y() + edgeSpan.height())
                pieces.add(component);
        }
        return pieces;
    }

    private static List<Rectangle> piecesLinkedTo(List<Rectangle> edges,
                                                  List<Rectangle> pieces) {
        List<Rectangle> linkedPieces = new ArrayList<>();
        List<Rectangle> unlinkedPieces = new ArrayList<>(pieces);
        List<Rectangle> newlyLinkedPieces = edges;
        while (!newlyLinkedPieces.isEmpty()) {
            List<Rectangle> linkingPieces = newlyLinkedPieces;
            newlyLinkedPieces = new ArrayList<>();
            for (Rectangle piece : List.copyOf(unlinkedPieces))
                if (linkingPieces.stream().anyMatch(linkingPiece ->
                        gapBetween(linkingPiece, piece) <= maximumBorderPieceGap)) {
                    newlyLinkedPieces.add(piece);
                    unlinkedPieces.remove(piece);
                }
            linkedPieces.addAll(newlyLinkedPieces);
        }
        return linkedPieces;
    }

    private static int gapBetween(Rectangle rectangle, Rectangle otherRectangle) {
        int xGap = Math.max(otherRectangle.x() - (rectangle.x() + rectangle.width()),
                rectangle.x() - (otherRectangle.x() + otherRectangle.width()));
        int yGap = Math.max(otherRectangle.y() - (rectangle.y() + rectangle.height()),
                rectangle.y() - (otherRectangle.y() + otherRectangle.height()));
        return Math.max(xGap, yGap);
    }

    private static boolean isSideOrCorner(Rectangle piece, Rectangle border, Rectangle edgeSpan) {
        int pieceRight = piece.x() + piece.width(), borderRight = border.x() + border.width();
        boolean beforeEdges = pieceRight <= edgeSpan.x();
        boolean side = piece.height() >= border.height() / 2 &&
                       (beforeEdges ? piece.x() < border.x() + borderThickness :
                               pieceRight > borderRight - borderThickness);
        int cornerSize = borderThickness + (beforeEdges ? edgeSpan.x() - border.x() :
                borderRight - (edgeSpan.x() + edgeSpan.width()));
        return side || piece.y() + piece.height() <= border.y() + cornerSize ||
               piece.y() >= border.y() + border.height() - cornerSize;
    }

    private boolean isBorderAroundGlyphs(Rectangle component, List<Rectangle> sortedComponents) {
        if (!isBorder(component))
            return false;
        List<Rectangle> innerComponents = innerComponents(component, sortedComponents);
        return !innerComponents.isEmpty() &&
               innerInkPercent(component, innerComponents) <= maximumBorderInnerInkPercent;
    }

    private boolean isBorder(Rectangle component) {
        return component.width() >= minimumBorderAspectRatio * component.height() &&
               component.height() >= minimumBorderHeight &&
               inkedPixelRowPercent(component, component.y()) >= minimumBorderEdgeInkPercent &&
               inkedPixelRowPercent(component, component.y() + component.height() - 2) >=
               minimumBorderEdgeInkPercent;
    }

    /** A card or a selection around text is a pane, but 国 and an underlined link are not. */
    private boolean isPane(Rectangle component, List<Rectangle> sortedComponents) {
        if (component.height() < minimumPaneHeight)
            return false;
        int[] innerComponentHeights = tallInnerComponents(component, sortedComponents)
                .stream()
                .mapToInt(Rectangle::height)
                .toArray();
        return innerComponentHeights.length >= 2 &&
               (component.width() >= minimumPaneAspectRatio * component.height() ||
                component.height() >= minimumPaneToInnerComponentHeightRatio *
                                      Arrays.stream(innerComponentHeights).max().getAsInt()) &&
               (enclosedPercent(component) >= minimumPaneEnclosedPercent ||
                inkedPixelRowPercent(component, component.y()) >= minimumBorderEdgeInkPercent);
    }

    /** The inner components that are not marks, as a dot or a dash, or gaps. */
    private List<Rectangle> tallInnerComponents(Rectangle component,
                                                List<Rectangle> sortedComponents) {
        return innerComponents(component, sortedComponents)
                .stream()
                .filter(innerComponent -> innerComponent.height() >=
                                          Math.max(minimumGlyphHeight,
                                                  minimumInnerComponentHeightPercent *
                                                  component.height()) &&
                                          !isGap(innerComponent))
                .toList();
    }

    /** The median of the ink detector is dark between the thick strokes of large letters, so it
     *  marks the narrow gaps inside them: no pixel of a gap differs from the pixels around it. */
    private boolean isGap(Rectangle component) {
        int backgroundColor = TextBlock.backgroundColor(capture, component);
        for (int y = component.y(); y < component.y() + component.height(); y++)
            for (int x = component.x(); x < component.x() + component.width(); x++)
                if (TextBlock.colorDifference(TextBlock.color(capture, x, y), backgroundColor) >
                    InkDetector.inkThreshold)
                    return false;
        return true;
    }

    private static List<Rectangle> innerComponents(Rectangle component,
                                                   List<Rectangle> sortedComponents) {
        List<Rectangle> innerComponents = new ArrayList<>();
        int right = component.x() + component.width();
        for (int i = RecognizedText.firstIndexFailing(sortedComponents.size(),
                     index -> sortedComponents.get(index).x() < component.x());
             i < sortedComponents.size() && sortedComponents.get(i).x() < right; i++) {
            Rectangle sortedComponent = sortedComponents.get(i);
            if (sortedComponent != component && component.contains(sortedComponent))
                innerComponents.add(sortedComponent);
        }
        return innerComponents;
    }

    private double innerInkPercent(Rectangle border, List<Rectangle> innerComponents) {
        int left = border.x() + borderThickness, top = border.y() + borderThickness;
        int innerWidth = border.width() - 2 * borderThickness;
        int innerHeight = border.height() - 2 * borderThickness;
        boolean[] covered = new boolean[innerWidth * innerHeight];
        for (Rectangle innerComponent : innerComponents) {
            int fromX = Math.max(0, innerComponent.x() - left);
            int toX = Math.min(innerWidth, innerComponent.x() + innerComponent.width() + 1 - left);
            for (int y = Math.max(0, innerComponent.y() - top);
                 y < Math.min(innerHeight, innerComponent.y() + innerComponent.height() + 1 - top);
                 y++)
                for (int x = fromX; x < toX; x++)
                    covered[y * innerWidth + x] = true;
        }
        int inkedPixelCount = 0, uncoveredPixelCount = 0;
        for (int y = 0; y < innerHeight; y++)
            for (int x = 0; x < innerWidth; x++) {
                if (covered[y * innerWidth + x])
                    continue;
                uncoveredPixelCount++;
                if (Dilation.isSet(ink, words, left + x, top + y))
                    inkedPixelCount++;
            }
        return uncoveredPixelCount == 0 ? 0 : (double) inkedPixelCount / uncoveredPixelCount;
    }

    private double inkedPixelRowPercent(Rectangle component, int y) {
        int inkedPixelCount = 0;
        for (int x = component.x(); x < component.x() + component.width(); x++)
            if (Dilation.isSet(ink, words, x, y) ||
                y + 1 < component.y() + component.height() && Dilation.isSet(ink, words, x, y + 1))
                inkedPixelCount++;
        return (double) inkedPixelCount / component.width();
    }

    private double enclosedPercent(Rectangle component) {
        int componentWidth = component.width(), componentHeight = component.height();
        boolean[] open = new boolean[componentWidth * componentHeight];
        int[] stack = new int[open.length];
        int stackPixelCount = 0;
        for (int y = 0; y < componentHeight; y++)
            for (int x = 0; x < componentWidth; x++) {
                int pixelIndex = y * componentWidth + x;
                open[pixelIndex] =
                        !Dilation.isSet(ink, words, component.x() + x, component.y() + y);
                if (x == 0 || y == 0 || x == componentWidth - 1 || y == componentHeight - 1)
                    stackPixelCount = flood(pixelIndex, open, stack, stackPixelCount);
            }
        while (stackPixelCount > 0) {
            int pixelIndex = stack[--stackPixelCount];
            int x = pixelIndex % componentWidth;
            if (x > 0)
                stackPixelCount = flood(pixelIndex - 1, open, stack, stackPixelCount);
            if (x + 1 < componentWidth)
                stackPixelCount = flood(pixelIndex + 1, open, stack, stackPixelCount);
            if (pixelIndex >= componentWidth)
                stackPixelCount =
                        flood(pixelIndex - componentWidth, open, stack, stackPixelCount);
            if (pixelIndex + componentWidth < open.length)
                stackPixelCount =
                        flood(pixelIndex + componentWidth, open, stack, stackPixelCount);
        }
        int enclosedPixelCount = 0;
        for (boolean pixelOpen : open)
            if (pixelOpen)
                enclosedPixelCount++;
        return (double) enclosedPixelCount / open.length;
    }

    /** A letter can touch the edge of a highlight around a word. A pane two letters tall or more,
     *  or with more than one row inside, as a card, holds pictures that touch its edges. */
    private List<Rectangle> piecesTouchingFillEdges(Rectangle component,
                                                    List<Rectangle> sortedComponents) {
        List<Rectangle> tallInnerComponents = tallInnerComponents(component, sortedComponents);
        if (tallInnerComponents.isEmpty())
            return List.of();
        int tallestInnerComponentHeight =
                tallInnerComponents.stream().mapToInt(Rectangle::height).max().getAsInt();
        int lowestInnerComponentTop =
                tallInnerComponents.stream().mapToInt(Rectangle::y).max().getAsInt();
        int highestInnerComponentBottom =
                tallInnerComponents.stream()
                                   .mapToInt(innerComponent -> innerComponent.y() +
                                                               innerComponent.height())
                                   .min()
                                   .getAsInt();
        int fillColor = medianColor(component);
        int backgroundColor = TextBlock.medianColor(TextBlock.edgeColors(capture, component));
        int fillTop = component.y();
        while (fillTop < component.y() + component.height() &&
               !isFillRow(component, fillTop, fillColor, backgroundColor))
            fillTop++;
        int fillBottom = component.y() + component.height();
        while (fillBottom > fillTop &&
               !isFillRow(component, fillBottom - 1, fillColor, backgroundColor))
            fillBottom--;
        List<Rectangle> outsidePieces =
                piecesOutsideFill(component, fillTop, fillBottom, backgroundColor,
                        sortedComponents);
        if (component.height() >=
            minimumPaneToInnerComponentHeightRatio * tallestInnerComponentHeight ||
            lowestInnerComponentTop >= highestInnerComponentBottom)
            return outsidePieces;
        int componentWords = Dilation.words(component.width());
        long[] pieceInk = new long[componentWords * component.height()];
        for (int y = 0; y < component.height(); y++)
            for (int x = 0; x < component.width(); x++)
                // The ink of the edges and the corners of a fill has the colors between it and
                // the background.
                if (Dilation.isSet(ink, words, component.x() + x, component.y() + y) &&
                    !TextBlock.colorBetween(
                            TextBlock.color(capture, component.x() + x, component.y() + y),
                            fillColor, backgroundColor))
                    Dilation.set(pieceInk, componentWords, x, y);
        List<Rectangle> innerComponents = innerComponents(component, sortedComponents);
        List<Rectangle> touchingPieces = new ArrayList<>();
        for (Rectangle pieceComponent : ConnectedComponentFinder.boundingBoxes(pieceInk,
                component.width(), component.height(), 1)) {
            Rectangle piece = new Rectangle(component.x() + pieceComponent.x(),
                    component.y() + pieceComponent.y(), pieceComponent.width(),
                    pieceComponent.height());
            // A bar at the edge of a box reaches its top and its bottom, and a letter does not.
            boolean bar = piece.y() <= component.y() + backgroundEdgeRowCount &&
                          piece.y() + piece.height() >=
                          component.y() + component.height() - backgroundEdgeRowCount;
            if (!bar && innerComponents.stream().noneMatch(inner -> inner.contains(piece)) &&
                isGlyphPiece(piece, sortedComponents))
                touchingPieces.add(piece);
        }
        touchingPieces.addAll(outsidePieces);
        return touchingPieces;
    }

    private boolean isFillRow(Rectangle component, int y, int fillColor, int backgroundColor) {
        int fillPixelCount = 0;
        for (int x = component.x(); x < component.x() + component.width(); x++) {
            int color = TextBlock.color(capture, x, y);
            if (TextBlock.colorDifference(color, fillColor) <
                TextBlock.colorDifference(color, backgroundColor))
                fillPixelCount++;
        }
        return fillPixelCount * 2 >= component.width();
    }

    /** The pixels connect by their 8 neighbors, as in ConnectedComponentFinder. */
    private boolean[] ownInk(Rectangle component) {
        int componentWidth = component.width(), componentHeight = component.height();
        int[] seedByPixel = new int[componentWidth * componentHeight];
        int[] stack = new int[componentWidth * componentHeight];
        int ownSeed = 0;
        for (int seed = 1; seed <= componentWidth && ownSeed == 0; seed++) {
            if (seedByPixel[seed - 1] != 0 ||
                !Dilation.isSet(ink, words, component.x() + seed - 1, component.y()))
                continue;
            seedByPixel[seed - 1] = seed;
            stack[0] = seed - 1;
            int stackSize = 1, left = seed - 1, right = seed - 1, bottom = 0;
            while (stackSize > 0) {
                int pixel = stack[--stackSize];
                int x = pixel % componentWidth, y = pixel / componentWidth;
                left = Math.min(left, x);
                right = Math.max(right, x);
                bottom = Math.max(bottom, y);
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = x + dx, ny = y + dy;
                        if (nx < 0 || ny < 0 || nx >= componentWidth || ny >= componentHeight ||
                            seedByPixel[ny * componentWidth + nx] != 0 ||
                            !Dilation.isSet(ink, words, component.x() + nx, component.y() + ny))
                            continue;
                        seedByPixel[ny * componentWidth + nx] = seed;
                        stack[stackSize++] = ny * componentWidth + nx;
                    }
            }
            if (left == 0 && right == componentWidth - 1 && bottom == componentHeight - 1)
                ownSeed = seed;
        }
        boolean[] own = new boolean[componentWidth * componentHeight];
        for (int pixel = 0; pixel < own.length; pixel++)
            own[pixel] = seedByPixel[pixel] == ownSeed;
        return own;
    }

    private boolean hasInkOutsideRows(Rectangle component, int top, int bottom) {
        for (int y = component.y(); y < component.y() + component.height(); y++) {
            if (y >= top && y < bottom)
                continue;
            for (int x = component.x(); x < component.x() + component.width(); x++)
                if (Dilation.isSet(ink, words, x, y))
                    return true;
        }
        return false;
    }

    /** Letters of the next row that touch the fill: the ink above and below its rows. */
    private List<Rectangle> piecesOutsideFill(Rectangle component, int fillTop, int fillBottom,
                                              int backgroundColor,
                                              List<Rectangle> sortedComponents) {
        if (fillTop >= fillBottom ||
            !hasInkOutsideRows(component, fillTop - backgroundEdgeRowCount,
                    fillBottom + backgroundEdgeRowCount))
            return List.of();
        int componentWords = Dilation.words(component.width());
        long[] outsideInk = new long[componentWords * component.height()];
        boolean[] own = ownInk(component);
        for (int y = 0; y < component.height(); y++) {
            int captureY = component.y() + y;
            if (captureY >= fillTop - backgroundEdgeRowCount &&
                captureY < fillBottom + backgroundEdgeRowCount)
                continue;
            for (int x = 0; x < component.width(); x++) {
                int color = TextBlock.color(capture, component.x() + x, captureY);
                if (own[y * component.width() + x] &&
                    TextBlock.colorDifference(color, backgroundColor) >
                    maximumEdgeInkColorDifference)
                    Dilation.set(outsideInk, componentWords, x, y);
            }
        }
        List<Rectangle> outsidePieces = new ArrayList<>();
        for (Rectangle pieceComponent : ConnectedComponentFinder.boundingBoxes(outsideInk,
                component.width(), component.height(), 1)) {
            Rectangle piece = new Rectangle(component.x() + pieceComponent.x(),
                    component.y() + pieceComponent.y(), pieceComponent.width(),
                    pieceComponent.height());
            if (isGlyphPiece(piece, sortedComponents) &&
                sortedComponents.stream().noneMatch(other -> other != component &&
                                                             !other.contains(component) &&
                                                             other.intersection(piece).area() > 0))
                outsidePieces.add(piece);
        }
        return outsidePieces;
    }

    private int medianColor(Rectangle rectangle) {
        int[][] pixelCountByValueByChannel = new int[bytesPerPixel][256];
        for (int y = rectangle.y(); y < rectangle.y() + rectangle.height(); y++)
            for (int x = rectangle.x(); x < rectangle.x() + rectangle.width(); x++)
                for (int channel = 0; channel < bytesPerPixel; channel++) {
                    int value = rgb[(y * width + x) * bytesPerPixel + channel] & 0xff;
                    pixelCountByValueByChannel[channel][value]++;
                }
        int pixelCount = rectangle.width() * rectangle.height();
        int medianColor = 0;
        for (int[] pixelCountByValue : pixelCountByValueByChannel) {
            int value = 0;
            for (int pixelCountUpToValue = pixelCountByValue[0];
                 pixelCountUpToValue * 2 <= pixelCount;
                 pixelCountUpToValue += pixelCountByValue[value])
                value++;
            medianColor = medianColor << 8 | value;
        }
        return medianColor;
    }

    private static int flood(int pixelIndex, boolean[] open, int[] stack, int stackPixelCount) {
        if (!open[pixelIndex])
            return stackPixelCount;
        open[pixelIndex] = false;
        stack[stackPixelCount] = pixelIndex;
        return stackPixelCount + 1;
    }

    private record Glyph(Rectangle rectangle, List<Rectangle> pieces) {

        /** The largest piece: the pieces stacked on it are its marks. */
        private Rectangle body() {
            return pieces.stream()
                         .max(Comparator.comparingInt(Rectangle::height)
                                        .thenComparingInt(Rectangle::width))
                         .orElseThrow();
        }
    }

    /** Each piece joins one larger piece only, so a mark between two rows does not join them. */
    private static List<Glyph> glyphs(List<Rectangle> pieces) {
        List<Rectangle> sortedPieces = new ArrayList<>(pieces);
        sortedPieces.sort(Comparator.comparingInt(Rectangle::x));
        int[] largerPieceIndexByPieceIndex = new int[sortedPieces.size()];
        int[] largerPieceGapByPieceIndex = new int[sortedPieces.size()];
        Arrays.fill(largerPieceIndexByPieceIndex, -1);
        Arrays.fill(largerPieceGapByPieceIndex, Integer.MAX_VALUE);
        for (int i = 0; i < sortedPieces.size(); i++) {
            Rectangle piece = sortedPieces.get(i);
            for (int j = i + 1; j < sortedPieces.size(); j++) {
                Rectangle otherPiece = sortedPieces.get(j);
                if (otherPiece.x() > piece.x() + piece.width())
                    break;
                int xOverlap = Math.min(piece.x() + piece.width(),
                        otherPiece.x() + otherPiece.width()) - Math.max(piece.x(), otherPiece.x());
                if (xOverlap < minimumNarrowerPieceXOverlapPercent *
                               Math.min(piece.width(), otherPiece.width()))
                    continue;
                boolean pieceSmaller = piece.height() < otherPiece.height() ||
                                       piece.height() == otherPiece.height() &&
                                       piece.width() < otherPiece.width();
                Rectangle smallerPiece = pieceSmaller ? piece : otherPiece;
                Rectangle largerPiece = pieceSmaller ? otherPiece : piece;
                if (largerPiece.width() > minimumStripAspectRatio * largerPiece.height())
                    continue;
                if (smallerPiece.height() > maximumStackedSizePercent * largerPiece.height() &&
                    smallerPiece.width() > maximumStackedSizePercent * largerPiece.width())
                    continue;
                int gap = Math.max(piece.y(), otherPiece.y()) - Math.min(piece.y() + piece.height(),
                        otherPiece.y() + otherPiece.height());
                if (gap > maximumStackGapToLargerPieceHeightRatio * largerPiece.height() ||
                    -gap > maximumSmallerPieceYOverlapPercent * smallerPiece.height())
                    continue;
                int smallerPieceIndex = pieceSmaller ? i : j;
                if (gap < largerPieceGapByPieceIndex[smallerPieceIndex]) {
                    largerPieceGapByPieceIndex[smallerPieceIndex] = gap;
                    largerPieceIndexByPieceIndex[smallerPieceIndex] = pieceSmaller ? j : i;
                }
            }
        }
        int[] parent = IntStream.range(0, sortedPieces.size()).toArray();
        int[] tops = sortedPieces.stream().mapToInt(Rectangle::y).toArray();
        int[] bottoms =
                sortedPieces.stream().mapToInt(piece -> piece.y() + piece.height()).toArray();
        int[] tallestPieceHeights = sortedPieces.stream().mapToInt(Rectangle::height).toArray();
        Integer[] stackedPieceIndexes =
                IntStream.range(0, sortedPieces.size())
                         .filter(pieceIndex -> largerPieceIndexByPieceIndex[pieceIndex] >= 0)
                         .boxed()
                         .toArray(Integer[]::new);
        Arrays.sort(stackedPieceIndexes,
                Comparator.comparingInt(pieceIndex -> largerPieceGapByPieceIndex[pieceIndex]));
        for (int stackedPieceIndex : stackedPieceIndexes) {
            int root = find(parent, stackedPieceIndex);
            int largerPieceRoot = find(parent, largerPieceIndexByPieceIndex[stackedPieceIndex]);
            if (root == largerPieceRoot)
                continue;
            int top = Math.min(tops[root], tops[largerPieceRoot]);
            int bottom = Math.max(bottoms[root], bottoms[largerPieceRoot]);
            int tallestPieceHeight =
                    Math.max(tallestPieceHeights[root], tallestPieceHeights[largerPieceRoot]);
            if (bottom - top > Math.min(maximumGlyphHeight,
                    maximumGlyphToTallestPieceHeightRatio * tallestPieceHeight))
                continue;
            parent[root] = largerPieceRoot;
            tops[largerPieceRoot] = top;
            bottoms[largerPieceRoot] = bottom;
            tallestPieceHeights[largerPieceRoot] = tallestPieceHeight;
        }
        return groups(sortedPieces, parent)
                .stream()
                .map(glyphPieces -> new Glyph(Rectangle.union(glyphPieces), glyphPieces))
                .toList();
    }

    /**
     * The glyphs make groups from left to right: a glyph joins the group whose core, the mean top
     * and bottom of its glyphs, it overlaps most, so that a group cannot creep down a row one
     * descender at a time. A glyph about as tall as the core is part of the core. A glyph whose
     * body only is, as a letter with a letter of the next row stacked on it, joins by its body
     * and leaves the core as it is. A glyph far taller than most, or a strip, starts a group only
     * after the others.
     */
    private static List<List<Glyph>> glyphGroups(List<Glyph> glyphs) {
        if (glyphs.isEmpty())
            return List.of();
        int medianGlyphHeight = TextBlock.median(
                glyphs.stream().map(glyph -> glyph.rectangle().height()).toList());
        List<Glyph> sortedGlyphs = new ArrayList<>(glyphs);
        sortedGlyphs.sort(Comparator.comparingInt(glyph -> glyph.rectangle().x()));
        List<GlyphGroup> groups = new ArrayList<>();
        List<GlyphGroup> reachableGroups = new ArrayList<>();
        List<Glyph> tallGlyphs = new ArrayList<>();
        for (Glyph glyph : sortedGlyphs) {
            Rectangle glyphRectangle = glyph.rectangle();
            Rectangle body = glyph.body();
            boolean tall = glyphRectangle.height() >
                           minimumTallGlyphToMedianGlyphHeightRatio * medianGlyphHeight ||
                           glyphRectangle.width() >
                           minimumStripAspectRatio * glyphRectangle.height();
            reachableGroups.removeIf(group -> group.right() +
                                              maximumJoinGapToTallerGlyphHeightRatio *
                                              maximumGlyphHeight < glyphRectangle.x());
            GlyphGroup coreGroup = tall ? null :
                    mostOverlappedGroup(glyphRectangle, body, glyphRectangle.height(), false,
                            reachableGroups);
            GlyphGroup bodyGroup = coreGroup != null || glyph.pieces().size() == 1 && !tall ?
                    null :
                    mostOverlappedGroup(glyphRectangle, body, body.height(), tall, reachableGroups);
            if (coreGroup != null)
                coreGroup.add(glyph, true);
            else if (bodyGroup != null)
                bodyGroup.add(glyph, false);
            else if (tall)
                tallGlyphs.add(glyph);
            else {
                GlyphGroup newGroup = new GlyphGroup(glyph);
                groups.add(newGroup);
                reachableGroups.add(newGroup);
            }
        }
        for (Glyph glyph : tallGlyphs) {
            Rectangle body = glyph.body();
            GlyphGroup group =
                    mostOverlappedGroup(glyph.rectangle(), body, body.height(), true, groups);
            if (group != null)
                group.add(glyph, false);
            else
                groups.add(new GlyphGroup(glyph));
        }
        return groups.stream().map(GlyphGroup::glyphs).toList();
    }

    /**
     * The group near the glyph whose core overlaps its body most, of the groups whose core is
     * about letterHeight tall, and that hold the center of the body when centered. A shape far
     * taller than most, as a picture beside a row, joins a row only when centered on it.
     */
    private static GlyphGroup mostOverlappedGroup(Rectangle glyphRectangle, Rectangle body,
                                                  int letterHeight, boolean centered,
                                                  List<GlyphGroup> groups) {
        GlyphGroup mostOverlappedGroup = null;
        int largestOverlap = 0;
        for (GlyphGroup group : groups) {
            int coreTop = group.coreTop(), coreBottom = group.coreBottom();
            int tallerHeight = Math.max(letterHeight, coreBottom - coreTop);
            int shorterHeight = Math.min(letterHeight, coreBottom - coreTop);
            int gap = Math.max(glyphRectangle.x() - group.right(),
                    group.left() - (glyphRectangle.x() + glyphRectangle.width()));
            int overlap =
                    Math.min(coreBottom, body.y() + body.height()) - Math.max(coreTop, body.y());
            double bodyCenterY = body.y() + body.height() / 2d;
            if (gap > maximumJoinGapToTallerGlyphHeightRatio * tallerHeight ||
                centered && (bodyCenterY < coreTop || bodyCenterY > coreBottom) ||
                tallerHeight > maximumJoinTallerToShorterGlyphHeightRatio * shorterHeight ||
                overlap < minimumShorterCoreOverlapPercent * shorterHeight ||
                overlap <= largestOverlap)
                continue;
            mostOverlappedGroup = group;
            largestOverlap = overlap;
        }
        return mostOverlappedGroup;
    }

    private static final class GlyphGroup {

        private final List<Glyph> glyphs = new ArrayList<>();
        private int left = Integer.MAX_VALUE, right = Integer.MIN_VALUE;
        private long topSum, bottomSum;
        private int coreGlyphCount;

        private GlyphGroup() {
        }

        private GlyphGroup(Glyph glyph) {
            add(glyph, true);
        }

        /**
         * A row's core is the median top and bottom of the bodies of its glyphs, its letters, as
         * if one glyph.
         */
        private static GlyphGroup ofRow(List<Glyph> row) {
            GlyphGroup group = new GlyphGroup();
            for (Glyph glyph : row)
                group.add(glyph, false);
            List<Rectangle> bodies = row.stream().map(Glyph::body).toList();
            group.topSum = TextBlock.median(bodies.stream().map(Rectangle::y).toList());
            group.bottomSum = TextBlock.median(
                    bodies.stream().map(body -> body.y() + body.height()).toList());
            group.coreGlyphCount = 1;
            return group;
        }

        private void add(Glyph glyph, boolean inCore) {
            Rectangle glyphRectangle = glyph.rectangle();
            glyphs.add(glyph);
            left = Math.min(left, glyphRectangle.x());
            right = Math.max(right, glyphRectangle.x() + glyphRectangle.width());
            if (!inCore)
                return;
            topSum += glyphRectangle.y();
            bottomSum += glyphRectangle.y() + glyphRectangle.height();
            coreGlyphCount++;
        }

        private List<Glyph> glyphs() {
            return glyphs;
        }

        private int left() {
            return left;
        }

        private int right() {
            return right;
        }

        private int coreTop() {
            return (int) (topSum / coreGlyphCount);
        }

        private int coreBottom() {
            return (int) (bottomSum / coreGlyphCount);
        }

    }

    /** A glyph group spans two rows when a mark of one row is stacked on a glyph of the next. */
    private void divideIntoRows(List<Glyph> glyphGroup, List<List<Glyph>> rows) {
        Rectangle glyphGroupRectangle =
                Rectangle.union(glyphGroup.stream().map(Glyph::rectangle).toList());
        List<Rectangle> pieces =
                glyphGroup.stream().flatMap(glyph -> glyph.pieces().stream()).toList();
        List<Integer> pieceHeights = pieces.stream()
                                           .map(Rectangle::height)
                                           .filter(pieceHeight -> pieceHeight >= minimumGlyphHeight)
                                           .toList();
        if (pieceHeights.size() < 2) {
            rows.add(glyphGroup);
            return;
        }
        int medianPieceHeight = TextBlock.median(pieceHeights);
        if (glyphGroupRectangle.height() <=
            minimumTwoRowGroupToMedianPieceHeightRatio * medianPieceHeight) {
            rows.add(glyphGroup);
            return;
        }
        int[] coverage = new int[glyphGroupRectangle.height()];
        for (Rectangle piece : pieces)
            if (piece.height() >= minimumLetterToMedianHeightRatio * medianPieceHeight &&
                piece.height() <= maximumLetterToMedianHeightRatio * medianPieceHeight)
                for (int y = piece.y() - glyphGroupRectangle.y();
                     y < piece.y() + piece.height() - glyphGroupRectangle.y(); y++)
                    coverage[y]++;
        int maximumCoverage = Arrays.stream(coverage).max().getAsInt();
        int leastCoveredY = 0, minimumCoverage = Integer.MAX_VALUE;
        for (int y = medianPieceHeight / 2;
             y < glyphGroupRectangle.height() - medianPieceHeight / 2; y++)
            if (coverage[y] < minimumCoverage) {
                minimumCoverage = coverage[y];
                leastCoveredY = y;
            }
        if (minimumCoverage > maximumDividingPixelRowCoveragePercent * maximumCoverage) {
            rows.add(glyphGroup);
            return;
        }
        int leastCoveredEndY = leastCoveredY;
        while (leastCoveredEndY + 1 < glyphGroupRectangle.height() &&
               coverage[leastCoveredEndY + 1] == minimumCoverage)
            leastCoveredEndY++;
        int dividingY = glyphGroupRectangle.y() + (leastCoveredY + leastCoveredEndY + 1) / 2;
        List<Rectangle> upperPieces = new ArrayList<>(), lowerPieces = new ArrayList<>();
        int upperLetterCount = 0, lowerLetterCount = 0;
        for (Rectangle piece : pieces) {
            if (piece.height() > maximumLetterToMedianHeightRatio * medianPieceHeight &&
                piece.y() < dividingY && piece.y() + piece.height() > dividingY) {
                addInked(upperPieces, new Rectangle(piece.x(), piece.y(), piece.width(),
                        dividingY - piece.y()));
                addInked(lowerPieces, new Rectangle(piece.x(), dividingY, piece.width(),
                        piece.y() + piece.height() - dividingY));
                continue;
            }
            boolean upper = piece.y() + piece.height() / 2d < dividingY;
            (upper ? upperPieces : lowerPieces).add(piece);
            if (piece.height() >= minimumLetterToMedianHeightRatio * medianPieceHeight) {
                if (upper)
                    upperLetterCount++;
                else
                    lowerLetterCount++;
            }
        }
        if (upperLetterCount == 0 || lowerLetterCount == 0) {
            rows.add(glyphGroup);
            return;
        }
        divideIntoRows(glyphs(upperPieces), rows);
        divideIntoRows(glyphs(lowerPieces), rows);
    }

    /**
     * The glyphs of the rows, with each glyph that holds letters of two rows divided between them,
     * or null when no glyph does. A piece stacked on a glyph that stands in another row is a
     * letter of that row, as the "b" of a line stacked on the "ap" of "Japan" just above it. A
     * row of one glyph is no evidence of a row.
     */
    private static List<Glyph> unstackedGlyphs(List<List<Glyph>> rows) {
        List<GlyphGroup> rowGroups = rows.stream()
                                         .filter(row -> row.size() >= 2)
                                         .map(GlyphGroup::ofRow)
                                         .sorted(Comparator.comparingInt(GlyphGroup::coreTop))
                                         .toList();
        int[] coreTops = rowGroups.stream().mapToInt(GlyphGroup::coreTop).toArray();
        List<Glyph> unstackedGlyphs = new ArrayList<>();
        boolean unstacked = false;
        for (List<Glyph> row : rows)
            for (Glyph glyph : row) {
                List<List<Rectangle>> piecesByRow = piecesByRow(glyph, rowGroups, coreTops);
                if (piecesByRow == null) {
                    unstackedGlyphs.add(glyph);
                    continue;
                }
                unstacked = true;
                for (List<Rectangle> rowPieces : piecesByRow)
                    unstackedGlyphs.addAll(glyphs(rowPieces));
            }
        return unstacked ? unstackedGlyphs : null;
    }

    /**
     * The pieces of the glyph by the row they stand in, or null when they do not stand in two
     * rows. A mark, as a dot or an accent, stands in no row and goes with the body.
     */
    private static List<List<Rectangle>> piecesByRow(Glyph glyph, List<GlyphGroup> rowGroups,
                                                     int[] coreTops) {
        if (glyph.pieces().size() < 2)
            return null;
        Rectangle body = glyph.body();
        GlyphGroup bodyRowGroup = standingRowGroup(body, rowGroups, coreTops);
        boolean standsInTwoRows = false;
        for (Rectangle piece : glyph.pieces())
            if (piece != body && piece.height() >= minimumGlyphHeight) {
                GlyphGroup rowGroup = standingRowGroup(piece, rowGroups, coreTops);
                if (rowGroup != null && rowGroup != bodyRowGroup) {
                    standsInTwoRows = true;
                    break;
                }
            }
        if (!standsInTwoRows)
            return null;
        Map<GlyphGroup, List<Rectangle>> piecesByRowGroup = new LinkedHashMap<>();
        for (Rectangle piece : glyph.pieces()) {
            GlyphGroup rowGroup = piece.height() < minimumGlyphHeight ? null :
                    standingRowGroup(piece, rowGroups, coreTops);
            piecesByRowGroup.computeIfAbsent(rowGroup == null ? bodyRowGroup : rowGroup,
                    group -> new ArrayList<>()).add(piece);
        }
        return List.copyOf(piecesByRowGroup.values());
    }

    /** The row whose core holds the center of the piece and overlaps the piece most. */
    private static GlyphGroup standingRowGroup(Rectangle piece, List<GlyphGroup> rowGroups,
                                               int[] coreTops) {
        double centerY = piece.y() + piece.height() / 2d;
        int from = RecognizedText.firstIndexFailing(coreTops.length,
                index -> coreTops[index] < centerY - maximumGlyphHeight);
        int to = RecognizedText.firstIndexFailing(coreTops.length,
                index -> coreTops[index] <= centerY);
        return mostOverlappedGroup(piece, piece, piece.height(), true,
                rowGroups.subList(from, to));
    }

    /** Glyph groups break a line at punctuation and at touching rows. */
    private static List<List<Glyph>> joinedRows(List<List<Glyph>> rows) {
        int rowCount = rows.size();
        Rectangle[] rowRectangles = new Rectangle[rowCount];
        int[] bandTops = new int[rowCount], bandBottoms = new int[rowCount];
        for (int rowIndex = 0; rowIndex < rowCount; rowIndex++) {
            List<Glyph> row = rows.get(rowIndex);
            rowRectangles[rowIndex] = Rectangle.union(row.stream().map(Glyph::rectangle).toList());
            bandTops[rowIndex] =
                    TextBlock.median(row.stream().map(glyph -> glyph.rectangle().y()).toList());
            bandBottoms[rowIndex] = TextBlock.median(
                    row.stream()
                       .map(glyph -> glyph.rectangle().y() + glyph.rectangle().height())
                       .toList());
        }
        Integer[] sortedRowIndexes = IntStream.range(0, rowCount).boxed().toArray(Integer[]::new);
        Arrays.sort(sortedRowIndexes,
                Comparator.comparingInt(rowIndex -> rowRectangles[rowIndex].x()));
        int[] parent = IntStream.range(0, rowCount).toArray();
        for (int i = 0; i < rowCount; i++) {
            int rowIndex = sortedRowIndexes[i];
            Rectangle rowRectangle = rowRectangles[rowIndex];
            int rowRight = rowRectangle.x() + rowRectangle.width();
            int bandHeight = bandBottoms[rowIndex] - bandTops[rowIndex];
            int nearestRowIndex = -1, nearestGap = Integer.MAX_VALUE;
            for (int j = i + 1; j < rowCount; j++) {
                int otherRowIndex = sortedRowIndexes[j];
                Rectangle otherRowRectangle = rowRectangles[otherRowIndex];
                if (otherRowRectangle.x() >
                    rowRight + maximumJoinGapToTallerRowHeightRatio * maximumGlyphHeight)
                    break;
                int gap = otherRowRectangle.x() - rowRight;
                int otherBandHeight = bandBottoms[otherRowIndex] - bandTops[otherRowIndex];
                int tallerBandHeight = Math.max(bandHeight, otherBandHeight);
                int shorterBandHeight = Math.min(bandHeight, otherBandHeight);
                int bandOverlap = Math.min(bandBottoms[rowIndex], bandBottoms[otherRowIndex]) -
                                  Math.max(bandTops[rowIndex], bandTops[otherRowIndex]);
                if (gap < -maximumJoinXOverlapToShorterRowHeightRatio * shorterBandHeight ||
                    gap > maximumJoinGapToTallerRowHeightRatio * tallerBandHeight ||
                    bandOverlap < minimumJoinShorterBandOverlapPercent * shorterBandHeight ||
                    tallerBandHeight >
                    maximumJoinTallerToShorterBandHeightRatio * shorterBandHeight)
                    continue;
                if (gap < nearestGap) {
                    nearestGap = gap;
                    nearestRowIndex = otherRowIndex;
                }
            }
            if (nearestRowIndex >= 0)
                union(parent, rowIndex, nearestRowIndex);
        }
        return groups(rows, parent)
                .stream()
                .map(rowGroup -> rowGroup.stream().flatMap(List::stream).toList())
                .toList();
    }

    private void divideIntoLines(List<Glyph> row, List<Line> lines) {
        List<Glyph> sortedGlyphs = new ArrayList<>(row);
        sortedGlyphs.sort(Comparator.comparingInt(glyph -> glyph.rectangle().x()));
        int rowHeight = Rectangle.union(sortedGlyphs.stream().map(Glyph::rectangle).toList())
                                 .height();
        int[] gaps = new int[sortedGlyphs.size()];
        int right = Integer.MIN_VALUE;
        for (int i = 0; i < sortedGlyphs.size(); i++) {
            Rectangle glyphRectangle = sortedGlyphs.get(i).rectangle();
            gaps[i] = i == 0 ? 0 : glyphRectangle.x() - right;
            right = Math.max(right, glyphRectangle.x() + glyphRectangle.width());
        }
        List<Glyph> lineGlyphs = new ArrayList<>();
        for (int i = 0; i < sortedGlyphs.size(); i++) {
            if (i > 0 && i + 1 < sortedGlyphs.size() &&
                isBar(sortedGlyphs.get(i).rectangle(), sortedGlyphs.get(i - 1).rectangle(),
                        sortedGlyphs.get(i + 1).rectangle(), gaps[i], gaps[i + 1], rowHeight)) {
                if (!lineGlyphs.isEmpty())
                    lines.add(Line.of(lineGlyphs));
                lineGlyphs = new ArrayList<>();
                continue;
            }
            if (!lineGlyphs.isEmpty() &&
                (gaps[i] > maximumWordGapToRowHeightRatio * rowHeight ||
                 gaps[i] >= minimumColorChangeGapToRowHeightRatio * rowHeight &&
                 (TextBlock.colorDifference(averageInkColor(sortedGlyphs.get(i - 1)),
                         averageInkColor(sortedGlyphs.get(i))) > inkColorTolerance &&
                  !isUnderscoreBetween(sortedGlyphs.get(i - 1).rectangle(),
                          sortedGlyphs.get(i).rectangle(), gaps[i]) ||
                  TextBlock.colorDifference(
                          TextBlock.backgroundColor(capture, sortedGlyphs.get(i - 1).rectangle()),
                          TextBlock.backgroundColor(capture, sortedGlyphs.get(i).rectangle())) >
                  backgroundColorTolerance &&
                  (isOnPicture(sortedGlyphs.get(i - 1).rectangle()) ||
                   isOnPicture(sortedGlyphs.get(i).rectangle()))))) {
                lines.add(Line.of(lineGlyphs));
                lineGlyphs = new ArrayList<>();
            }
            lineGlyphs.add(sortedGlyphs.get(i));
        }
        lines.add(Line.of(lineGlyphs));
    }

    /** A highlight is one color around its letters and two at its edge, a picture more. */
    private boolean isOnPicture(Rectangle glyphRectangle) {
        int[] ringColors = TextBlock.edgeColors(capture, glyphRectangle);
        int[] otherColors = ringColors;
        for (int flatColorCount = 0; flatColorCount < 2 && otherColors.length > 0;
             flatColorCount++) {
            int flatColor = TextBlock.medianColor(otherColors);
            otherColors = Arrays.stream(otherColors)
                                .filter(color -> TextBlock.colorDifference(color, flatColor) >
                                                 maximumEdgeInkColorDifference)
                                .toArray();
        }
        return otherColors.length > minimumPictureRingPercent * ringColors.length;
    }

    /** An underscore is a stroke under the baseline, too thin for a glyph: it joins the glyphs
     *  on its two sides, whatever their colors. */
    private boolean isUnderscoreBetween(Rectangle previous, Rectangle next, int gap) {
        int top = Math.min(previous.y(), next.y());
        int baseline = Math.min(previous.y() + previous.height(), next.y() + next.height());
        int glyphHeight =
                Math.max(previous.y() + previous.height(), next.y() + next.height()) - top;
        Rectangle gapRectangle = new Rectangle(next.x() - gap, top, gap, Math.min(height - top,
                (int) (glyphHeight * (1 + maximumUnderscoreDepthToGlyphHeightRatio))));
        int backgroundColor = TextBlock.backgroundColor(capture, gapRectangle);
        int inkTop = -1;
        int inkBottom = -1;
        boolean spansGap = false;
        for (int y = top; y < top + gapRectangle.height(); y++) {
            int run = 0;
            for (int x = gapRectangle.x(); x < gapRectangle.x() + gap; x++) {
                if (TextBlock.colorDifference(TextBlock.color(capture, x, y), backgroundColor) >
                    InkDetector.inkThreshold) {
                    if (inkTop < 0)
                        inkTop = y;
                    inkBottom = y + 1;
                    run++;
                    spansGap |= run > minimumUnderscoreToGapWidthPercent * gap;
                }
                else
                    run = 0;
            }
        }
        if (!spansGap || inkTop < baseline)
            return false;
        // A border under the text runs on under the glyphs.
        for (int y = inkTop; y < inkBottom; y++)
            for (int x : new int[]{previous.x() + previous.width() / 2,
                                   next.x() + next.width() / 2})
                if (TextBlock.colorDifference(TextBlock.color(capture, x, y), backgroundColor) >
                    InkDetector.inkThreshold)
                    return false;
        return true;
    }

    private static boolean isBar(Rectangle glyphRectangle, Rectangle previousGlyphRectangle,
                                 Rectangle nextGlyphRectangle, int gapBefore, int gapAfter,
                                 int rowHeight) {
        if (glyphRectangle.width() >
            Math.max(maximumBarWidth, maximumBarWidthToHeightRatio * glyphRectangle.height()) ||
            Math.min(gapBefore, gapAfter) < minimumWordGapToRowHeightRatio * rowHeight)
            return false;
        Rectangle neighborsRectangle =
                Rectangle.union(List.of(previousGlyphRectangle, nextGlyphRectangle));
        return glyphRectangle.y() < neighborsRectangle.y() &&
               glyphRectangle.y() + glyphRectangle.height() >
               neighborsRectangle.y() + neighborsRectangle.height();
    }

    private int averageInkColor(Glyph glyph) {
        long redSum = 0, greenSum = 0, blueSum = 0;
        int inkPixelCount = 0;
        for (Rectangle piece : glyph.pieces())
            for (int y = piece.y(); y < piece.y() + piece.height(); y++)
                for (int x = piece.x(); x < piece.x() + piece.width(); x++)
                    if (Dilation.isSet(ink, words, x, y)) {
                        int pixelIndex = (y * width + x) * bytesPerPixel;
                        redSum += rgb[pixelIndex] & 0xff;
                        greenSum += rgb[pixelIndex + 1] & 0xff;
                        blueSum += rgb[pixelIndex + 2] & 0xff;
                        inkPixelCount++;
                    }
        return (int) (redSum / inkPixelCount) << 16 | (int) (greenSum / inkPixelCount) << 8 |
               (int) (blueSum / inkPixelCount);
    }

    private List<Line> trimmedLines(List<Line> lines, int medianGlyphHeight) {
        List<Line> trimmedLines = new ArrayList<>();
        for (Line line : lines) {
            List<Glyph> rest = new ArrayList<>(line.glyphs());
            rest.sort(Comparator.comparingInt(glyph -> glyph.rectangle().x()));
            boolean trimming = true;
            while (trimming && rest.size() >= 2) {
                trimming = false;
                for (boolean start : new boolean[]{true, false}) {
                    Rectangle endRectangle = rest.getFirst().rectangle();
                    if (!start)
                        for (Glyph glyph : rest)
                            if (glyph.rectangle().x() + glyph.rectangle().width() >
                                endRectangle.x() + endRectangle.width())
                                endRectangle = glyph.rectangle();
                    List<Glyph> endGlyphs = new ArrayList<>();
                    List<Glyph> textGlyphs = new ArrayList<>();
                    for (Glyph glyph : rest) {
                        if (endRectangle.contains(glyph.rectangle()))
                            endGlyphs.add(glyph);
                        else
                            textGlyphs.add(glyph);
                    }
                    // A button border encloses the shapes of its picture.
                    if (textGlyphs.isEmpty() || endGlyphs.size() > 1 &&
                        enclosedPercent(endRectangle) < minimumPaneEnclosedPercent)
                        continue;
                    Rectangle textRectangle =
                            Rectangle.union(textGlyphs.stream().map(Glyph::rectangle).toList());
                    int gap = start ?
                            textRectangle.x() - (endRectangle.x() + endRectangle.width()) :
                            endRectangle.x() - (textRectangle.x() + textRectangle.width());
                    if (endRectangle.height() >=
                        minimumIconToTextHeightRatio * textRectangle.height() &&
                        endRectangle.y() < textRectangle.y() &&
                        endRectangle.y() + endRectangle.height() >
                        textRectangle.y() + textRectangle.height() &&
                        gap >= minimumIconGapToTextHeightRatio * textRectangle.height() &&
                        !areTouchingLetters(endRectangle, textRectangle, gap, medianGlyphHeight)) {
                        trimmedLines.add(Line.of(endGlyphs));
                        rest = textGlyphs;
                        trimming = true;
                        break;
                    }
                }
            }
            trimmedLines.add(rest.size() < line.glyphs().size() ? Line.of(rest) : line);
        }
        return trimmedLines;
    }

    private static boolean areTouchingLetters(Rectangle endRectangle, Rectangle textRectangle,
                                              int gap, int medianGlyphHeight) {
        return endRectangle.width() > maximumIconWidthToHeightRatio * endRectangle.height() &&
               endRectangle.height() <=
               minimumTallGlyphToMedianGlyphHeightRatio * medianGlyphHeight &&
               endRectangle.width() > textRectangle.width() &&
               gap < maximumLetterGapToTextHeightRatio * textRectangle.height();
    }

    private record Line(List<Glyph> glyphs, Rectangle rectangle, int medianGlyphHeight,
                        int bandTop, int bandBottom) {

        private static Line of(List<Glyph> glyphs) {
            return new Line(glyphs, Rectangle.union(glyphs.stream().map(Glyph::rectangle).toList()),
                    TextBlock.median(
                            glyphs.stream().map(glyph -> glyph.rectangle().height()).toList()),
                    TextBlock.median(
                            glyphs.stream().map(glyph -> glyph.rectangle().y()).toList()),
                    TextBlock.median(
                            glyphs.stream()
                                  .map(glyph -> glyph.rectangle().y() + glyph.rectangle().height())
                                  .toList()));
        }

        private boolean isRow() {
            if (rectangle.height() > maximumRowToMedianGlyphHeightRatio * medianGlyphHeight)
                return false;
            int offBandGlyphCount = 0;
            for (Glyph glyph : glyphs) {
                Rectangle glyphRectangle = glyph.rectangle();
                // A sign, as a " of two strokes, stands above the band.
                if (glyphRectangle.height() <=
                    maximumSignSizeToLineHeightRatio * rectangle.height())
                    continue;
                int bandOverlap =
                        Math.min(bandBottom, glyphRectangle.y() + glyphRectangle.height()) -
                        Math.max(bandTop, glyphRectangle.y());
                if (bandOverlap < minimumBandOverlapPercent * (bandBottom - bandTop))
                    offBandGlyphCount++;
            }
            return offBandGlyphCount <= maximumOffBandGlyphPercent * glyphs.size();
        }

    }

    /** Returns the glyphs of the row of the line, and adds its other pieces to lines. */
    private List<Glyph> divideTwoRowGlyphs(Line line, List<Line> lines) {
        double maximumBandDistance =
                maximumBandDistanceToMedianGlyphHeightRatio * line.medianGlyphHeight();
        double rowTop = line.bandTop() - maximumBandDistance;
        double rowBottom = line.bandBottom() + maximumBandDistance;
        List<Glyph> rowGlyphs = new ArrayList<>();
        List<Rectangle> offRowPieces = new ArrayList<>();
        for (Glyph glyph : line.glyphs()) {
            if (glyph.rectangle().height() <=
                minimumTwoRowGlyphToMedianGlyphHeightRatio * line.medianGlyphHeight()) {
                rowGlyphs.add(glyph);
                continue;
            }
            List<Rectangle> rowPieces = new ArrayList<>();
            for (Rectangle piece : glyph.pieces()) {
                int top = piece.y(), bottom = piece.y() + piece.height();
                double pieceCenterY = (top + bottom) / 2d;
                if (piece.height() >
                    minimumTwoRowGlyphToMedianGlyphHeightRatio * line.medianGlyphHeight() &&
                    (top < rowTop || bottom > rowBottom)) {
                    int from = (int) Math.max(top, rowTop);
                    int to = (int) Math.min(bottom, rowBottom);
                    if (to > from)
                        addInked(rowPieces, new Rectangle(piece.x(), from, piece.width(),
                                to - from));
                    if (top < from)
                        addInked(offRowPieces, new Rectangle(piece.x(), top, piece.width(),
                                from - top));
                    if (bottom > to)
                        addInked(offRowPieces, new Rectangle(piece.x(), to, piece.width(),
                                bottom - to));
                }
                else if (pieceCenterY >= rowTop && pieceCenterY <= rowBottom)
                    rowPieces.add(piece);
                else
                    offRowPieces.add(piece);
            }
            rowGlyphs.addAll(glyphs(rowPieces));
        }
        if (!offRowPieces.isEmpty())
            divideIntoLines(glyphs(offRowPieces), lines);
        return rowGlyphs;
    }

    private List<Line> dividedMultiRowLines(List<Line> lines) {
        List<Line> dividedLines = new ArrayList<>();
        for (Line line : lines) {
            List<Glyph> glyphs = divideTwoRowGlyphs(line, dividedLines);
            Line lineWithoutTwoRowGlyphs = Line.of(glyphs);
            if (lineWithoutTwoRowGlyphs.isRow()) {
                dividedLines.add(lineWithoutTwoRowGlyphs);
                continue;
            }
            int medianGlyphHeight = lineWithoutTwoRowGlyphs.medianGlyphHeight();
            List<Glyph> sortedGlyphs = new ArrayList<>();
            for (Glyph glyph : glyphs)
                if (glyph.rectangle().height() >
                    minimumOutlierToMedianGlyphHeightRatio * medianGlyphHeight)
                    dividedLines.add(Line.of(List.of(glyph)));
                else
                    sortedGlyphs.add(glyph);
            sortedGlyphs.sort(Comparator.comparingDouble(
                    glyph -> glyph.rectangle().y() + glyph.rectangle().height() / 2d));
            List<Glyph> row = new ArrayList<>();
            double previousCenterY = Double.NaN;
            for (Glyph glyph : sortedGlyphs) {
                double glyphCenterY = glyph.rectangle().y() + glyph.rectangle().height() / 2d;
                if (!row.isEmpty() && glyphCenterY - previousCenterY >
                                      minimumRowCenterGapToMedianGlyphHeightRatio *
                                      medianGlyphHeight) {
                    divideIntoLines(row, dividedLines);
                    row = new ArrayList<>();
                }
                row.add(glyph);
                previousCenterY = glyphCenterY;
            }
            divideIntoLines(row, dividedLines);
        }
        return dividedLines;
    }

    private static List<Line> resolvedLines(List<Line> lines) {
        List<Line> resolvedLines = new ArrayList<>(lines);
        boolean resolved = true;
        while (resolved)
            resolved = resolveFirstOverlap(resolvedLines);
        return resolvedLines;
    }

    private static boolean resolveFirstOverlap(List<Line> lines) {
        lines.sort(Comparator.comparingInt(line -> line.rectangle().x()));
        for (int i = 0; i < lines.size(); i++) {
            Rectangle lineRectangle = lines.get(i).rectangle();
            for (int j = i + 1;
                 j < lines.size() &&
                 lines.get(j).rectangle().x() < lineRectangle.x() + lineRectangle.width(); j++) {
                Rectangle otherLineRectangle = lines.get(j).rectangle();
                long overlapArea = lineRectangle.intersection(otherLineRectangle).area();
                if (overlapArea == 0)
                    continue;
                int yOverlap = Math.min(lineRectangle.y() + lineRectangle.height(),
                        otherLineRectangle.y() + otherLineRectangle.height()) -
                               Math.max(lineRectangle.y(), otherLineRectangle.y());
                boolean lineShorter = lineRectangle.height() <= otherLineRectangle.height();
                Line shorterLine = lines.get(lineShorter ? i : j);
                Line tallerLine = lines.get(lineShorter ? j : i);
                Rectangle shorterRectangle = shorterLine.rectangle();
                Rectangle tallerRectangle = tallerLine.rectangle();
                if (yOverlap >= minimumShorterLineYOverlapPercent * shorterRectangle.height() &&
                    tallerRectangle.height() <=
                    maximumTallerToShorterLineHeightRatio * shorterRectangle.height()) {
                    List<Glyph> joinedGlyphs = new ArrayList<>(tallerLine.glyphs());
                    joinedGlyphs.addAll(shorterLine.glyphs());
                    Line joinedLine = Line.of(joinedGlyphs);
                    int baselineShift =
                            Math.abs(tallerLine.bandBottom() - shorterLine.bandBottom());
                    int medianGlyphHeight = Math.max(tallerLine.medianGlyphHeight(),
                            shorterLine.medianGlyphHeight());
                    if (joinedLine.rectangle().height() <=
                        maximumJoinedToTallerLineHeightRatio * tallerRectangle.height() &&
                        joinedLine.isRow() && baselineShift <=
                                              maximumBaselineShiftToMedianGlyphHeightRatio *
                                              medianGlyphHeight) {
                        lines.remove(tallerLine);
                        lines.remove(shorterLine);
                        lines.add(joinedLine);
                        return true;
                    }
                }
                if (overlapArea >=
                    minimumShorterLineAreaOverlapPercent * shorterRectangle.area()) {
                    // A taller line with fewer glyphs is a border around text.
                    boolean tallerLineGoes =
                            !tallerLine.isRow() ||
                            tallerLine.glyphs().size() < shorterLine.glyphs().size();
                    lines.remove(tallerLineGoes ? tallerLine : shorterLine);
                    return true;
                }
            }
        }
        return false;
    }

    private List<Line> dividedNearLines(List<Line> lines) {
        int[] parent = IntStream.range(0, lines.size()).toArray();
        for (int i = 0; i < lines.size(); i++)
            for (int j = i + 1; j < lines.size(); j++)
                if (near(lines.get(i), lines.get(j)))
                    union(parent, i, j);
        List<Line> dividedLines = new ArrayList<>();
        for (List<Line> lineGroup : groups(lines, parent))
            if (lineGroup.size() < 2)
                dividedLines.add(lineGroup.getFirst());
            else
                divideAtProfileValleys(lineGroup, dividedLines);
        return dividedLines;
    }

    private static boolean near(Line line, Line otherLine) {
        Rectangle lineRectangle = line.rectangle(), otherLineRectangle = otherLine.rectangle();
        int shorterGlyphHeight = Math.min(line.medianGlyphHeight(), otherLine.medianGlyphHeight());
        int tallerGlyphHeight = Math.max(line.medianGlyphHeight(), otherLine.medianGlyphHeight());
        int xOverlap = Math.min(lineRectangle.x() + lineRectangle.width(),
                otherLineRectangle.x() + otherLineRectangle.width()) -
                       Math.max(lineRectangle.x(), otherLineRectangle.x());
        int gap = Math.max(lineRectangle.y(), otherLineRectangle.y()) -
                  Math.min(lineRectangle.y() + lineRectangle.height(),
                          otherLineRectangle.y() + otherLineRectangle.height());
        return tallerGlyphHeight <=
               maximumTallerToShorterMedianGlyphHeightRatio * shorterGlyphHeight &&
               xOverlap >= minimumNarrowerLineXOverlapPercent *
                           Math.min(lineRectangle.width(), otherLineRectangle.width()) &&
               gap <= maximumLineGapToMedianGlyphHeightRatio * shorterGlyphHeight;
    }

    /**
     * The rows of each line as tall as two rows, between the valleys of its ink profile. A row
     * grows over the lines of its row of text, which it replaces. The divisions with rows in one
     * row of text are one division. The rows of a paragraph are about as tall as each other, and
     * one of them is wide. Most other lines as tall as two rows are pictures.
     */
    private List<LineDivision> lineDivisions(List<Rectangle> lineRectangles) {
        if (lineRectangles.isEmpty())
            return List.of();
        int medianLineHeight =
                TextBlock.median(lineRectangles.stream().map(Rectangle::height).toList());
        List<LineDivision> oneLineDivisions = new ArrayList<>();
        for (Rectangle line : lineRectangles) {
            if (line.height() < minimumTwoRowToRowHeightRatio * medianLineHeight)
                continue;
            List<Integer> rowEdgeYs = rowEdgeYs(line, medianLineHeight);
            if (rowEdgeYs.size() == 1)
                continue;
            rowEdgeYs.add(line.height());
            List<Rectangle> replacedLines = new ArrayList<>(List.of(line));
            List<Rectangle> rows = new ArrayList<>();
            for (int rowIndex = 0; rowIndex + 1 < rowEdgeYs.size(); rowIndex++) {
                Rectangle rowInLine = inkRectangle(
                        new Rectangle(line.x(), line.y() + rowEdgeYs.get(rowIndex), line.width(),
                                rowEdgeYs.get(rowIndex + 1) - rowEdgeYs.get(rowIndex)));
                Rectangle row = rowInLine;
                List<Rectangle> rowLines = new ArrayList<>();
                for (Rectangle otherLine : lineRectangles)
                    if (!otherLine.equals(line) && inOneRow(row, otherLine)) {
                        rowLines.add(otherLine);
                        int left = Math.min(row.x(), otherLine.x());
                        row = new Rectangle(left, row.y(), Math.max(row.x() + row.width(),
                                otherLine.x() + otherLine.width()) - left, row.height());
                    }
                // A line that holds this row and stays already is the row.
                if (lineRectangles.stream()
                                  .anyMatch(otherLine -> !otherLine.equals(line) &&
                                                         !rowLines.contains(otherLine) &&
                                                         otherLine.x() <= rowInLine.x() &&
                                                         otherLine.x() + otherLine.width() >=
                                                         rowInLine.x() + rowInLine.width() &&
                                                         atOneHeight(rowInLine, otherLine)))
                    continue;
                replacedLines.addAll(rowLines);
                rows.add(row);
            }
            if (!rows.isEmpty())
                oneLineDivisions.add(new LineDivision(replacedLines, rows));
        }
        int[] parent = IntStream.range(0, oneLineDivisions.size()).toArray();
        for (int i = 0; i < oneLineDivisions.size(); i++)
            for (int j = i + 1; j < oneLineDivisions.size(); j++)
                for (Rectangle row : oneLineDivisions.get(i).rows())
                    for (Rectangle otherRow : oneLineDivisions.get(j).rows())
                        if (inOneRow(row, otherRow))
                            union(parent, i, j);
        List<LineDivision> lineDivisions = new ArrayList<>();
        for (List<LineDivision> oneRowDivisions : groups(oneLineDivisions, parent)) {
            List<Rectangle> replacedLines = new ArrayList<>(), rows = new ArrayList<>();
            for (LineDivision oneLineDivision : oneRowDivisions) {
                for (Rectangle replacedLine : oneLineDivision.replacedLines())
                    if (!replacedLines.contains(replacedLine))
                        replacedLines.add(replacedLine);
                for (Rectangle row : oneLineDivision.rows())
                    joinToRow(rows, row);
            }
            rows.sort(Comparator.comparingInt(Rectangle::y));
            if (!areParagraphRows(rows))
                rows = rows.stream()
                           .map(row -> textRow(row, replacedLines, medianLineHeight))
                           .toList();
            if (areParagraphRows(rows))
                lineDivisions.add(new LineDivision(replacedLines, rows));
        }
        return lineDivisions;
    }

    private static boolean areParagraphRows(List<Rectangle> rows) {
        int shortestRowHeight = rows.stream().mapToInt(Rectangle::height).min().orElseThrow();
        return rows.stream().allMatch(row -> row.height() < minimumTwoRowToRowHeightRatio *
                                                            shortestRowHeight) &&
               rows.stream().anyMatch(row -> row.width() >= minimumWidestRowWidthToHeightRatio *
                                                            row.height());
    }

    /** A valley can leave the descenders of the lines of its row of text out of the row. */
    private static Rectangle textRow(Rectangle row, List<Rectangle> replacedLines,
                                     int medianLineHeight) {
        List<Rectangle> textRowRectangles = new ArrayList<>(List.of(row));
        for (Rectangle replacedLine : replacedLines)
            if (replacedLine.height() < minimumTwoRowToRowHeightRatio * medianLineHeight &&
                inOneRow(row, replacedLine))
                textRowRectangles.add(replacedLine);
        return Rectangle.union(textRowRectangles);
    }

    private Rectangle inkRectangle(Rectangle slice) {
        int sliceRight = slice.x() + slice.width();
        int left = sliceRight, top = slice.y() + slice.height();
        int right = slice.x(), bottom = slice.y();
        for (int y = slice.y(); y < slice.y() + slice.height(); y++)
            for (int word = slice.x() >>> 6; word * 64 < sliceRight; word++) {
                long bits = inkBits(y, word, slice.x(), sliceRight);
                if (bits == 0)
                    continue;
                left = Math.min(left, word * 64 + Long.numberOfTrailingZeros(bits));
                top = Math.min(top, y);
                right = Math.max(right, word * 64 + 64 - Long.numberOfLeadingZeros(bits));
                bottom = Math.max(bottom, y + 1);
            }
        return new Rectangle(left, top, right - left, bottom - top);
    }

    /** The rectangles are at most a word gap apart, about as tall and at one height. */
    private static boolean inOneRow(Rectangle rectangle, Rectangle otherRectangle) {
        int shorterHeight = Math.min(rectangle.height(), otherRectangle.height());
        int gap = Math.max(otherRectangle.x() - (rectangle.x() + rectangle.width()),
                rectangle.x() - (otherRectangle.x() + otherRectangle.width()));
        return Math.max(rectangle.height(), otherRectangle.height()) <
               minimumTwoRowToRowHeightRatio * shorterHeight &&
               gap <= maximumWordGapToRowHeightRatio * shorterHeight &&
               atOneHeight(rectangle, otherRectangle);
    }

    /** Each rectangle has the center of the other between its top and its bottom. */
    private static boolean atOneHeight(Rectangle rectangle, Rectangle otherRectangle) {
        double centerY = rectangle.y() + rectangle.height() / 2d;
        double otherCenterY = otherRectangle.y() + otherRectangle.height() / 2d;
        return centerY >= otherRectangle.y() &&
               centerY < otherRectangle.y() + otherRectangle.height() &&
               otherCenterY >= rectangle.y() && otherCenterY < rectangle.y() + rectangle.height();
    }

    /** Joins the rectangle to the row of its row of text, or else adds it as a row. */
    private static void joinToRow(List<Rectangle> rows, Rectangle rectangle) {
        for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++)
            if (inOneRow(rows.get(rowIndex), rectangle)) {
                rows.set(rowIndex, Rectangle.union(List.of(rows.get(rowIndex), rectangle)));
                return;
            }
        rows.add(rectangle);
    }

    /** The y of the row edges of the rectangle, from its top: 0, then the least inked pixel row
     *  of each valley of its ink profile. */
    private List<Integer> rowEdgeYs(Rectangle rectangle, int letterHeight) {
        int[] profile = new int[rectangle.height()];
        for (int y = 0; y < rectangle.height(); y++)
            profile[y] = inkCount(rectangle.y() + y, rectangle.x(),
                    rectangle.x() + rectangle.width());
        int valleyDistance = Math.max(1,
                (int) (minimumValleyDistanceToMedianGlyphHeightRatio * letterHeight));
        List<Integer> rowEdgeYs = new ArrayList<>();
        rowEdgeYs.add(0);
        for (int y = valleyDistance; y < rectangle.height() - valleyDistance; y++) {
            boolean leastInky = true;
            int maximumInkCount = 0;
            for (int otherY = Math.max(0, y - letterHeight);
                 otherY < Math.min(rectangle.height(), y + letterHeight + 1); otherY++) {
                if (Math.abs(otherY - y) <= valleyDistance && profile[otherY] < profile[y])
                    leastInky = false;
                maximumInkCount = Math.max(maximumInkCount, profile[otherY]);
            }
            if (leastInky && profile[y] <= maximumValleyInkPercent * maximumInkCount &&
                (rowEdgeYs.size() == 1 || y - rowEdgeYs.getLast() > valleyDistance))
                rowEdgeYs.add(y);
        }
        return rowEdgeYs;
    }

    private void divideAtProfileValleys(List<Line> lineGroup, List<Line> lines) {
        Rectangle lineGroupRectangle =
                Rectangle.union(lineGroup.stream().map(Line::rectangle).toList());
        int medianGlyphHeight =
                TextBlock.median(lineGroup.stream().map(Line::medianGlyphHeight).toList());
        List<Integer> rowEdgeYs = rowEdgeYs(lineGroupRectangle, medianGlyphHeight);
        if (rowEdgeYs.size() == 1) {
            lines.addAll(lineGroup);
            return;
        }
        rowEdgeYs.add(lineGroupRectangle.height());
        List<List<Rectangle>> piecesByRowIndex = new ArrayList<>();
        for (int rowIndex = 0; rowIndex + 1 < rowEdgeYs.size(); rowIndex++)
            piecesByRowIndex.add(new ArrayList<>());
        List<Rectangle> pieces = lineGroup.stream()
                                          .flatMap(line -> line.glyphs().stream())
                                          .flatMap(glyph -> glyph.pieces().stream())
                                          .toList();
        for (Rectangle piece : pieces) {
            int top = piece.y() - lineGroupRectangle.y(), bottom = top + piece.height();
            double pieceCenterY = (top + bottom) / 2d;
            for (int rowIndex = 0; rowIndex + 1 < rowEdgeYs.size(); rowIndex++) {
                int rowTop = rowEdgeYs.get(rowIndex), rowBottom = rowEdgeYs.get(rowIndex + 1);
                int from = Math.max(top, rowTop), to = Math.min(bottom, rowBottom);
                if (to <= from)
                    continue;
                boolean crossing = top < rowTop - 1 || bottom > rowBottom + 1;
                if (!crossing)
                    piecesByRowIndex.get(rowIndex).add(piece);
                else if (piece.height() > maximumLetterToMedianHeightRatio * medianGlyphHeight)
                    addInked(piecesByRowIndex.get(rowIndex), new Rectangle(piece.x(),
                            lineGroupRectangle.y() + from, piece.width(), to - from));
                else if (pieceCenterY >= rowTop && pieceCenterY < rowBottom)
                    piecesByRowIndex.get(rowIndex).add(piece);
            }
        }
        for (int rowIndex = 0; rowIndex < piecesByRowIndex.size(); rowIndex++)
            if (piecesByRowIndex.get(rowIndex)
                                .stream()
                                .noneMatch(piece -> piece.height() >=
                                                    minimumLetterToMedianHeightRatio *
                                                    medianGlyphHeight)) {
                int joinedRowIndex =
                        rowIndex + 1 < piecesByRowIndex.size() ? rowIndex + 1 : rowIndex - 1;
                piecesByRowIndex.get(joinedRowIndex).addAll(piecesByRowIndex.get(rowIndex));
                piecesByRowIndex.get(rowIndex).clear();
            }
        for (List<Rectangle> rowPieces : piecesByRowIndex)
            if (!rowPieces.isEmpty())
                divideIntoLines(glyphs(rowPieces), lines);
    }

    /** A small line is a sign, as a 。 or a quote, and joins the line beside it. */
    private List<Rectangle> lineRectanglesWithSigns(List<Line> lines,
                                                    List<Rectangle> sortedMarks,
                                                    int medianGlyphHeight) {
        List<Rectangle> lineRectangles =
                new ArrayList<>(lines.stream().map(Line::rectangle).toList());
        boolean[] lineIsRow = new boolean[lines.size()];
        for (int lineIndex = 0; lineIndex < lines.size(); lineIndex++)
            lineIsRow[lineIndex] = lines.get(lineIndex).isRow();
        MarkLineFinder markLineFinder =
                new MarkLineFinder(sortedMarks, List.copyOf(lineRectangles));
        boolean[] joined = new boolean[lines.size()];
        for (int signIndex = 0; signIndex < lines.size(); signIndex++) {
            Rectangle sign = lineRectangles.get(signIndex);
            int signGlyphCount = lines.get(signIndex).glyphs().size();
            int nearestIndex = -1, nearestGap = Integer.MAX_VALUE, hangingIndex = -1;
            for (int i = 0; i < lines.size(); i++) {
                if (joined[i])
                    continue;
                Rectangle lineRectangle = lineRectangles.get(i);
                if (hangingIndex < 0 && i != signIndex && lineIsRow[i] &&
                    isRowOfText(lines.get(i).rectangle(), medianGlyphHeight) &&
                    hangsBetweenGlyphs(sign, lines.get(i).rectangle()))
                    hangingIndex = i;
                int gap = lines.get(i).glyphs().size() > 1 &&
                          (signGlyphCount == 1 || standsAtTheTop(sign, lineRectangle)) ?
                        signGap(sign, lineRectangle) : -1;
                if (gap < 0 && i != signIndex && lineIsRow[i] &&
                    isRowOfText(lineRectangle, medianGlyphHeight)) {
                    // The lower dot of a colon is inside the line that grew with the upper dot.
                    if (lineRectangle.contains(sign) &&
                        Math.max(sign.width(), sign.height()) <=
                        maximumSignSizeToLineHeightRatio * lines.get(i).rectangle().height())
                        gap = 0;
                    else
                        gap = edgeSignGap(sign, lines.get(signIndex), lineRectangle, i,
                                lines.get(i), markLineFinder);
                }
                if (gap >= 0 && gap < nearestGap) {
                    nearestGap = gap;
                    nearestIndex = i;
                }
            }
            if (nearestIndex < 0)
                nearestIndex = hangingIndex;
            if (nearestIndex >= 0) {
                lineRectangles.set(nearestIndex,
                        Rectangle.union(List.of(lineRectangles.get(nearestIndex), sign)));
                joined[signIndex] = true;
            }
        }
        List<Rectangle> unjoinedLineRectangles = new ArrayList<>();
        for (int lineIndex = 0; lineIndex < lines.size(); lineIndex++)
            if (!joined[lineIndex])
                unjoinedLineRectangles.add(lineRectangles.get(lineIndex));
        return unjoinedLineRectangles;
    }

    /** A ", unlike icons beside a row of icons, stands at the top of a line of text. */
    private static boolean standsAtTheTop(Rectangle sign, Rectangle line) {
        return hasLineSize(line) && sign.y() <= line.y() + InkDetector.strokeWidth;
    }

    /**
     * The gap between the sign and the line beside it, or -1 when the sign is not of the line. A
     * sign stands in the line, as a 。, or hangs from it, as a comma. A large comma is too tall to
     * be a mark, and it can overlap the letters too little to join their row. Its head reaches a
     * stroke into the line, and the corner of a box under the line does not.
     */
    private static int signGap(Rectangle sign, Rectangle line) {
        double signCenterY = sign.y() + sign.height() / 2d;
        if (Math.max(sign.width(), sign.height()) >
            maximumSignSizeToLineHeightRatio * line.height() || signCenterY < line.y() ||
            sign.y() + InkDetector.strokeWidth > line.y() + line.height())
            return -1;
        boolean signOnLeft = sign.x() < line.x();
        int gap = signOnLeft ? line.x() - (sign.x() + sign.width()) :
                sign.x() - (line.x() + line.width());
        return gap <= (signOnLeft ? maximumLeftSignGapToLineHeightRatio :
                maximumRightSignGapToLineHeightRatio) * line.height() ? gap : -1;
    }

    /** A line far taller than the glyphs of the capture can be a picture. */
    private static boolean isRowOfText(Rectangle line, int medianGlyphHeight) {
        return hasLineSize(line) &&
               line.height() <= maximumRowToMedianGlyphHeightRatio * medianGlyphHeight;
    }

    /** A comma between two digits, as in 2,4, overlaps them too little to join their row. */
    private static boolean hangsBetweenGlyphs(Rectangle sign, Rectangle row) {
        double signCenterX = sign.x() + sign.width() / 2d;
        int rowBottom = row.y() + row.height();
        return signCenterX > row.x() && signCenterX < row.x() + row.width() &&
               sign.y() + InkDetector.strokeWidth <= rowBottom &&
               sign.y() + sign.height() > rowBottom &&
               Math.max(sign.width(), sign.height()) <=
               maximumSignSizeToLineHeightRatio * row.height();
    }

    /** -1 if the sign is not a quote at the top of the line or a low quote at its bottom. */
    private int edgeSignGap(Rectangle sign, Line signLine, Rectangle line, int lineIndex,
                            Line foundLine, MarkLineFinder markLineFinder) {
        int signGlyphCount = signLine.glyphs().size();
        double middleY = line.y() + line.height() / 2d;
        int signBottom = sign.y() + sign.height();
        int limitHeight;
        if (signBottom <= middleY) {
            if (signBottom + sign.height() / 2d < line.y() ||
                sign.y() < line.y() - maximumEdgeSignRiseToLineHeightRatio * line.height() ||
                signGlyphCount > 1 && !standsAtTheTop(sign, line))
                return -1;
            limitHeight = Rectangle.union(List.of(sign, line)).height();
        }
        else if (sign.y() >= middleY && signGlyphCount <= maximumBottomSignGlyphCount &&
                 (sign.x() > line.x() || sign.width() >= sign.height()) &&
                 sign.y() + InkDetector.strokeWidth <= line.y() + line.height())
            limitHeight = line.height();
        else
            return -1;
        if (sign.height() > maximumSignSizeToLineHeightRatio * limitHeight ||
            sign.width() > Math.min(limitHeight, line.width()))
            return -1;
        boolean signOnLeft = sign.x() < line.x();
        int gap = signOnLeft ? line.x() - (sign.x() + sign.width()) :
                sign.x() - markLineFinder.right(lineIndex, line, sign.x());
        double maximumGap = (signOnLeft ? maximumLeftEdgeSignGapToLineHeightRatio :
                maximumRightSignGapToLineHeightRatio) * limitHeight;
        if (gap < 0 || gap > maximumGap)
            return -1;
        Glyph nearGlyph = foundLine.glyphs()
                                   .stream()
                                   .min(Comparator.comparingInt(glyph -> signOnLeft ?
                                           glyph.rectangle().x() :
                                           -(glyph.rectangle().x() + glyph.rectangle().width())))
                                   .orElseThrow();
        return TextBlock.colorDifference(averageInkColor(signLine.glyphs().getFirst()),
                averageInkColor(nearGlyph)) <= inkColorTolerance ? gap : -1;
    }

    /** A mark joins a line as found, before the line takes in its signs. */
    private static final class MarkLineFinder {

        private final List<Rectangle> sortedMarks;
        private final List<Rectangle> foundLineRectangles;
        private final Integer[] lineIndexByMarkIndex;

        private MarkLineFinder(List<Rectangle> sortedMarks, List<Rectangle> foundLineRectangles) {
            this.sortedMarks = sortedMarks;
            this.foundLineRectangles = foundLineRectangles;
            lineIndexByMarkIndex = new Integer[sortedMarks.size()];
        }

        /** The right of the line with the marks before x that join it, as the period of "now.". */
        private int right(int lineIndex, Rectangle line, int x) {
            double maximumXDistance = maximumMarkXDistanceToLineHeightRatio * line.height();
            double maximumYDistance = maximumMarkYDistanceToLineHeightRatio * line.height();
            int lineRight = line.x() + line.width(), right = lineRight;
            for (int i = RecognizedText.firstIndexFailing(sortedMarks.size(),
                         index -> sortedMarks.get(index).x() < line.x());
                 i < sortedMarks.size() && sortedMarks.get(i).x() <= lineRight + maximumXDistance;
                 i++) {
                Rectangle mark = sortedMarks.get(i);
                if (mark.x() + mark.width() > x ||
                    Math.max(line.y() - (mark.y() + mark.height()),
                            mark.y() - (line.y() + line.height())) > maximumYDistance)
                    continue;
                if (lineIndexByMarkIndex[i] == null)
                    lineIndexByMarkIndex[i] = nearLineIndex(mark, foundLineRectangles);
                if (lineIndexByMarkIndex[i] < 0 || lineIndexByMarkIndex[i] == lineIndex)
                    right = Math.max(right, mark.x() + mark.width());
            }
            return right;
        }

    }

    private static boolean hasLineSize(Rectangle rectangle) {
        return rectangle.width() >= minimumLineWidth &&
               rectangle.height() >= minimumGlyphHeight &&
               rectangle.height() <= maximumGlyphHeight;
    }

    /** Adds the marks near no line, and the corner marks of a border, to farMarks. */
    private static List<Rectangle> lineRectanglesWithMarks(List<Rectangle> markFreeLineRectangles,
                                                           List<Rectangle> marks,
                                                           List<Rectangle> farMarks) {
        List<Rectangle> lineRectangles = new ArrayList<>(markFreeLineRectangles);
        List<List<Rectangle>> marksByLineIndex = markFreeLineRectangles.stream()
                .<List<Rectangle>>map(lineRectangle -> new ArrayList<>())
                .toList();
        for (Rectangle mark : marks) {
            int nearLineIndex = nearLineIndex(mark, lineRectangles);
            if (nearLineIndex < 0)
                farMarks.add(mark);
            else {
                lineRectangles.set(nearLineIndex,
                        Rectangle.union(List.of(lineRectangles.get(nearLineIndex), mark)));
                marksByLineIndex.get(nearLineIndex).add(mark);
            }
        }
        boolean[] borderPieceLines = new boolean[lineRectangles.size()];
        for (List<Integer> rowLineIndexes : rowLineIndexes(markFreeLineRectangles)) {
            Rectangle row = Rectangle.union(
                    rowLineIndexes.stream().map(markFreeLineRectangles::get).toList());
            if (!hasBorderCornerMarks(row, marks) ||
                hasOtherLineBeside(row, rowLineIndexes, markFreeLineRectangles))
                continue;
            for (int i = 0; i < lineRectangles.size(); i++)
                if (isBorderPieceLine(markFreeLineRectangles.get(i), row))
                    borderPieceLines[i] = true;
            for (int i : rowLineIndexes) {
                List<Rectangle> cornerMarks = marksByLineIndex.get(i).stream()
                        .filter(mark -> mark.x() + mark.width() <= row.x() ||
                                        mark.x() >= row.x() + row.width())
                        .toList();
                if (cornerMarks.isEmpty())
                    continue;
                List<Rectangle> keptRectangles = new ArrayList<>(marksByLineIndex.get(i));
                keptRectangles.removeAll(cornerMarks);
                keptRectangles.add(markFreeLineRectangles.get(i));
                lineRectangles.set(i, Rectangle.union(keptRectangles));
                farMarks.addAll(cornerMarks);
            }
        }
        return IntStream.range(0, lineRectangles.size())
                        .filter(i -> !borderPieceLines[i])
                        .mapToObj(lineRectangles::get)
                        .toList();
    }

    /** A line as thin as a border can be a side of it, and is in no row. */
    private static List<List<Integer>> rowLineIndexes(List<Rectangle> lineRectangles) {
        Integer[] sortedIndexes =
                IntStream.range(0, lineRectangles.size())
                         .filter(i -> lineRectangles.get(i).width() > borderThickness)
                         .boxed()
                         .toArray(Integer[]::new);
        Arrays.sort(sortedIndexes, Comparator.comparingInt(i -> lineRectangles.get(i).x()));
        int[] parent = IntStream.range(0, lineRectangles.size()).toArray();
        for (int i = 0; i < sortedIndexes.length; i++) {
            Rectangle lineRectangle = lineRectangles.get(sortedIndexes[i]);
            for (int j = i + 1; j < sortedIndexes.length &&
                                lineRectangles.get(sortedIndexes[j]).x() <=
                                lineRectangle.x() + lineRectangle.width() +
                                maximumWordGapToRowHeightRatio * lineRectangle.height(); j++)
                if (inOneRow(lineRectangle, lineRectangles.get(sortedIndexes[j])))
                    union(parent, sortedIndexes[i], sortedIndexes[j]);
        }
        return groups(IntStream.range(0, lineRectangles.size()).boxed().toList(), parent)
                .stream()
                .filter(row -> lineRectangles.get(row.getFirst()).width() > borderThickness)
                .toList();
    }

    /** A border whose edges the ink detector misses leaves the marks of its corners. */
    private static boolean hasBorderCornerMarks(Rectangle row, List<Rectangle> marks) {
        if (row.height() < minimumBorderHeight)
            return false;
        List<Rectangle> leftMarks = new ArrayList<>(), rightMarks = new ArrayList<>();
        int rowRight = row.x() + row.width(), rowBottom = row.y() + row.height();
        for (Rectangle mark : marks) {
            if (mark.y() + mark.height() < row.y() - row.height() ||
                mark.y() > rowBottom + row.height())
                continue;
            if (mark.x() + mark.width() <= row.x() &&
                mark.x() + mark.width() >= row.x() - row.height())
                leftMarks.add(mark);
            else if (mark.x() >= rowRight && mark.x() <= rowRight + row.height())
                rightMarks.add(mark);
        }
        if (leftMarks.isEmpty() || rightMarks.isEmpty())
            return false;
        Comparator<Rectangle> byTop = Comparator.comparingInt(Rectangle::y);
        Comparator<Rectangle> byBottom = Comparator.comparingInt(mark -> mark.y() + mark.height());
        Rectangle leftTop = leftMarks.stream().min(byTop).orElseThrow();
        Rectangle rightTop = rightMarks.stream().min(byTop).orElseThrow();
        Rectangle leftBottom = leftMarks.stream().max(byBottom).orElseThrow();
        Rectangle rightBottom = rightMarks.stream().max(byBottom).orElseThrow();
        return isClearCorner(leftTop, row, true, true) &&
               isClearCorner(rightTop, row, false, true) &&
               Math.abs(leftTop.y() - rightTop.y()) <= InkDetector.strokeWidth ||
               isClearCorner(leftBottom, row, true, false) &&
               isClearCorner(rightBottom, row, false, false) &&
               Math.abs(leftBottom.y() + leftBottom.height() -
                        (rightBottom.y() + rightBottom.height())) <= InkDetector.strokeWidth;
    }

    /** The corner of a border stands off the row, and the piece of a small letter does not. */
    private static boolean isClearCorner(Rectangle mark, Rectangle row, boolean onLeft,
                                         boolean above) {
        int rowBottom = row.y() + row.height(), markBottom = mark.y() + mark.height();
        int yGap = above ? row.y() - markBottom : mark.y() - rowBottom;
        int xGap = onLeft ? row.x() - (mark.x() + mark.width()) :
                mark.x() - (row.x() + row.width());
        return (above ? mark.y() < row.y() : markBottom > rowBottom) &&
               (yGap > InkDetector.strokeWidth || xGap > InkDetector.strokeWidth);
    }

    /** With another line beside it, the marks beside the row are no corners of a border. */
    private static boolean hasOtherLineBeside(Rectangle row, List<Integer> rowLineIndexes,
                                              List<Rectangle> lineRectangles) {
        return IntStream.range(0, lineRectangles.size())
                        .anyMatch(i -> !rowLineIndexes.contains(i) &&
                                       !isBorderPieceLine(lineRectangles.get(i), row) &&
                                       isBeside(lineRectangles.get(i), row));
    }

    private static boolean isBorderPieceLine(Rectangle lineRectangle, Rectangle row) {
        return isAtCorner(lineRectangle, row) ||
               lineRectangle.width() <= borderThickness && isBeside(lineRectangle, row);
    }

    private static boolean isBeside(Rectangle rectangle, Rectangle row) {
        int rowRight = row.x() + row.width(), right = rectangle.x() + rectangle.width();
        int reach = row.height() + InkDetector.strokeWidth;
        return rectangle.y() < row.y() + 2 * row.height() &&
               rectangle.y() + rectangle.height() > row.y() - row.height() &&
               (right >= row.x() - reach && rectangle.x() < row.x() ||
                rectangle.x() <= rowRight + reach && right > rowRight);
    }

    private static boolean isAtCorner(Rectangle rectangle, Rectangle row) {
        int rowRight = row.x() + row.width(), rowBottom = row.y() + row.height();
        double centerY = rectangle.y() + rectangle.height() / 2d;
        return rectangle.height() < row.height() &&
               (rectangle.x() + rectangle.width() <= row.x() &&
                rectangle.x() >= row.x() - row.height() ||
                rectangle.x() >= rowRight &&
                rectangle.x() + rectangle.width() <= rowRight + row.height()) &&
               (centerY < row.y() || centerY >= rowBottom) &&
               rectangle.y() >= row.y() - row.height() &&
               rectangle.y() + rectangle.height() <= rowBottom + row.height();
    }

    /** Null if the line holds nothing but sides of borders. */
    private static Line withoutBorderSides(Line line, List<Rectangle> sortedMarks) {
        List<Glyph> glyphs = new ArrayList<>(line.glyphs());
        glyphs.sort(Comparator.comparingInt(glyph -> glyph.rectangle().x()));
        while (!glyphs.isEmpty() && isBorderSide(glyphs.getFirst().rectangle(), sortedMarks))
            glyphs.removeFirst();
        while (!glyphs.isEmpty() && isBorderSide(glyphs.getLast().rectangle(), sortedMarks))
            glyphs.removeLast();
        if (glyphs.isEmpty())
            return null;
        return glyphs.size() == line.glyphs().size() ? line : Line.of(glyphs);
    }

    private static boolean isBorderSide(Rectangle bar, List<Rectangle> sortedMarks) {
        return bar.width() <= maximumBarWidth && bar.height() >= minimumBorderHeight &&
               (hasCornerMarksBeside(bar, true, sortedMarks) ||
                hasCornerMarksBeside(bar, false, sortedMarks));
    }

    private static boolean hasCornerMarksBeside(Rectangle bar, boolean onRight,
                                                List<Rectangle> sortedMarks) {
        int reach = bar.height() / 2;
        int barRight = bar.x() + bar.width(), barBottom = bar.y() + bar.height();
        int from = onRight ? barRight : bar.x() - reach, to = onRight ? barRight + reach : bar.x();
        boolean markOver = false, markUnder = false;
        for (int i = RecognizedText.firstIndexFailing(sortedMarks.size(),
                     index -> sortedMarks.get(index).x() < from);
             i < sortedMarks.size() && sortedMarks.get(i).x() < to; i++) {
            Rectangle mark = sortedMarks.get(i);
            if (mark.x() + mark.width() > to)
                continue;
            int markBottom = mark.y() + mark.height();
            if (markBottom <= bar.y() + 1 && markBottom >= bar.y() - reach)
                markOver = true;
            if (mark.y() >= barBottom - 1 && mark.y() <= barBottom + reach)
                markUnder = true;
        }
        return markOver && markUnder;
    }

    /** -1 if no line is near the mark. */
    private static int nearLineIndex(Rectangle mark, List<Rectangle> lineRectangles) {
        int nearestIndex = -1, nearestYDistance = Integer.MAX_VALUE;
        for (int i = 0; i < lineRectangles.size(); i++) {
            Rectangle lineRectangle = lineRectangles.get(i);
            double maximumXDistance =
                    maximumMarkXDistanceToLineHeightRatio * lineRectangle.height();
            if (mark.x() + mark.width() < lineRectangle.x() - maximumXDistance ||
                mark.x() > lineRectangle.x() + lineRectangle.width() + maximumXDistance)
                continue;
            int yDistance = Math.max(0,
                    Math.max(lineRectangle.y() - (mark.y() + mark.height()),
                            mark.y() - (lineRectangle.y() + lineRectangle.height())));
            if (yDistance <= maximumMarkYDistanceToLineHeightRatio * lineRectangle.height() &&
                yDistance < nearestYDistance) {
                nearestYDistance = yDistance;
                nearestIndex = i;
            }
        }
        return nearestIndex;
    }

    private record WordGap(Rectangle leftLineRectangle, Rectangle rightLineRectangle) {
    }

    /**
     * The rectangles of the signs between two words of a row, each as tall as the row. The bars
     * of an = with a space on each side are marks near no line. The model reads no space between
     * a word and a sign of its line, so the model reads the sign alone.
     */
    private static List<Rectangle> signRectanglesBetweenWords(List<Rectangle> farMarks,
                                                              List<Rectangle> lineRectangles) {
        Map<WordGap, List<Rectangle>> marksByWordGap = new LinkedHashMap<>();
        for (Rectangle farMark : farMarks) {
            double farMarkCenterY = farMark.y() + farMark.height() / 2d;
            Rectangle leftLineRectangle = null, rightLineRectangle = null;
            for (Rectangle lineRectangle : lineRectangles) {
                if (farMarkCenterY < lineRectangle.y() ||
                    farMarkCenterY >= lineRectangle.y() + lineRectangle.height())
                    continue;
                int lineRight = lineRectangle.x() + lineRectangle.width();
                if (lineRight <= farMark.x() && (leftLineRectangle == null ||
                    lineRight > leftLineRectangle.x() + leftLineRectangle.width()))
                    leftLineRectangle = lineRectangle;
                if (lineRectangle.x() >= farMark.x() + farMark.width() &&
                    (rightLineRectangle == null || lineRectangle.x() < rightLineRectangle.x()))
                    rightLineRectangle = lineRectangle;
            }
            if (leftLineRectangle != null && rightLineRectangle != null)
                marksByWordGap.computeIfAbsent(
                        new WordGap(leftLineRectangle, rightLineRectangle),
                        wordGap -> new ArrayList<>()).add(farMark);
        }
        List<Rectangle> signRectangles = new ArrayList<>();
        marksByWordGap.forEach((wordGap, marks) -> {
            Rectangle leftLineRectangle = wordGap.leftLineRectangle();
            Rectangle rightLineRectangle = wordGap.rightLineRectangle();
            int leftLineRight = leftLineRectangle.x() + leftLineRectangle.width();
            Rectangle marksRectangle = Rectangle.union(marks);
            Rectangle rowRectangle = Rectangle.union(
                    List.of(leftLineRectangle, marksRectangle, rightLineRectangle));
            Rectangle signRectangle = new Rectangle(marksRectangle.x(), rowRectangle.y(),
                    marksRectangle.width(), rowRectangle.height());
            // A line that grew after the test of a mark can be near it: the first - of --name.
            if (marksRectangle.x() - leftLineRight >
                maximumMarkXDistanceToLineHeightRatio * leftLineRectangle.height() &&
                rightLineRectangle.x() - (marksRectangle.x() + marksRectangle.width()) >
                maximumMarkXDistanceToLineHeightRatio * rightLineRectangle.height() &&
                widestGap(leftLineRight, marks, rightLineRectangle.x()) <=
                maximumWordGapToRowHeightRatio * rowRectangle.height() &&
                hasLineSize(signRectangle) && !isSeparator(marksRectangle) &&
                lineRectangles.stream().allMatch(
                        lineRectangle -> lineRectangle.intersection(signRectangle).isEmpty()))
                signRectangles.add(signRectangle);
        });
        return signRectangles;
    }

    /** A full-width colon, as in 時脈來源:, is farther from its row than a mark. */
    private static List<Rectangle> lineRectanglesWithEndColons(List<Rectangle> lineRectangles,
                                                               List<Rectangle> farMarks,
                                                               List<Rectangle> marks,
                                                               int medianGlyphHeight) {
        List<Rectangle> signedLineRectangles = new ArrayList<>(lineRectangles);
        for (Rectangle farMark : farMarks) {
            double farMarkCenterY = farMark.y() + farMark.height() / 2d;
            int endedIndex = -1, endedGap = Integer.MAX_VALUE, nextGap = Integer.MAX_VALUE;
            for (int i = 0; i < lineRectangles.size(); i++) {
                Rectangle lineRectangle = lineRectangles.get(i);
                if (farMarkCenterY < lineRectangle.y() ||
                    farMarkCenterY >= lineRectangle.y() + lineRectangle.height())
                    continue;
                int gap = farMark.x() - (lineRectangle.x() + lineRectangle.width());
                if (gap >= 0 && gap < endedGap &&
                    gap <= maximumRightSignGapToLineHeightRatio * lineRectangle.height() &&
                    Math.max(farMark.width(), farMark.height()) <=
                    maximumEndSignSizeToLineHeightRatio * lineRectangle.height() &&
                    isRowOfText(lineRectangle, medianGlyphHeight)) {
                    endedIndex = i;
                    endedGap = gap;
                }
                int gapAfter = lineRectangle.x() - (farMark.x() + farMark.width());
                if (gapAfter >= 0)
                    nextGap = Math.min(nextGap, gapAfter);
            }
            if (endedIndex < 0 || endedGap >= nextGap)
                continue;
            Rectangle endedRow = lineRectangles.get(endedIndex);
            if (marks.stream().anyMatch(mark -> isOtherColonDot(mark, farMark, endedRow)))
                signedLineRectangles.set(endedIndex, Rectangle.union(
                        List.of(signedLineRectangles.get(endedIndex), farMark)));
        }
        return signedLineRectangles;
    }

    private static boolean isOtherColonDot(Rectangle mark, Rectangle dot, Rectangle row) {
        double markCenterX = mark.x() + mark.width() / 2d;
        double markCenterY = mark.y() + mark.height() / 2d;
        return mark != dot && markCenterX >= dot.x() && markCenterX < dot.x() + dot.width() &&
               markCenterY >= row.y() && markCenterY < row.y() + row.height() &&
               (mark.y() >= dot.y() + dot.height() || mark.y() + mark.height() <= dot.y());
    }

    private static int widestGap(int left, List<Rectangle> marks, int right) {
        List<Rectangle> sortedMarks = new ArrayList<>(marks);
        sortedMarks.sort(Comparator.comparingInt(Rectangle::x));
        int widestGap = 0, end = left;
        for (Rectangle sortedMark : sortedMarks) {
            widestGap = Math.max(widestGap, sortedMark.x() - end);
            end = Math.max(end, sortedMark.x() + sortedMark.width());
        }
        return Math.max(widestGap, right - end);
    }

    /** A line grown by its margins would otherwise hold words of the line it overlaps. */
    private static List<Rectangle> trimmedLineRectangles(List<Rectangle> lineRectangles) {
        List<Rectangle> trimmedRectangles = new ArrayList<>(lineRectangles);
        trimmedRectangles.sort(Comparator.comparingInt(Rectangle::x));
        for (int i = 0; i < trimmedRectangles.size(); i++)
            for (int j = i + 1;
                 j < trimmedRectangles.size() &&
                 trimmedRectangles.get(j).x() <
                 trimmedRectangles.get(i).x() + trimmedRectangles.get(i).width();
                 j++) {
                Rectangle lineRectangle = trimmedRectangles.get(i);
                Rectangle otherLineRectangle = trimmedRectangles.get(j);
                boolean lineUpper = lineRectangle.y() + lineRectangle.height() / 2d <=
                                    otherLineRectangle.y() + otherLineRectangle.height() / 2d;
                Rectangle upper = lineUpper ? lineRectangle : otherLineRectangle;
                Rectangle lower = lineUpper ? otherLineRectangle : lineRectangle;
                int overlap = upper.y() + upper.height() - lower.y();
                if (overlap <= 0 || overlap >= maximumTrimmedShorterLineYOverlapPercent *
                                               Math.min(upper.height(), lower.height()))
                    continue;
                int middle = lower.y() + overlap / 2;
                trimmedRectangles.set(lineUpper ? i : j, new Rectangle(upper.x(), upper.y(),
                        upper.width(), middle - upper.y()));
                trimmedRectangles.set(lineUpper ? j : i, new Rectangle(lower.x(), middle,
                        lower.width(), lower.y() + lower.height() - middle));
            }
        return trimmedRectangles;
    }

    private void addInked(List<Rectangle> pieces, Rectangle slice) {
        for (int y = slice.y(); y < slice.y() + slice.height(); y++)
            if (inkCount(y, slice.x(), slice.x() + slice.width()) > 0) {
                pieces.add(slice);
                return;
            }
    }

    private int inkCount(int y, int left, int right) {
        int count = 0;
        for (int word = left >>> 6; word <= (right - 1) >>> 6; word++)
            count += Long.bitCount(inkBits(y, word, left, right));
        return count;
    }

    private long inkBits(int y, int word, int left, int right) {
        long bits = ink[y * words + word];
        if (word == left >>> 6)
            bits &= -1L << (left & 63);
        if (word == (right - 1) >>> 6 && (right & 63) != 0)
            bits &= -1L >>> (64 - (right & 63));
        return bits;
    }

    private static <T> List<List<T>> groups(List<T> items, int[] parent) {
        List<List<T>> groups = new ArrayList<>();
        int[] groupIndexByRoot = new int[items.size()];
        Arrays.fill(groupIndexByRoot, -1);
        for (int i = 0; i < items.size(); i++) {
            int root = find(parent, i);
            if (groupIndexByRoot[root] < 0) {
                groupIndexByRoot[root] = groups.size();
                groups.add(new ArrayList<>());
            }
            groups.get(groupIndexByRoot[root]).add(items.get(i));
        }
        return groups;
    }

    private static int find(int[] parent, int i) {
        while (parent[i] != i)
            i = parent[i] = parent[parent[i]];
        return i;
    }

    private static void union(int[] parent, int i, int j) {
        parent[find(parent, i)] = find(parent, j);
    }

}
