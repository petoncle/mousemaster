package mousemaster;

import io.qt.gui.QImage;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.configuration.PropertiesReader;
import mousemaster.hint.HintRectangles;
import mousemaster.indicator.IndicatorConfiguration;
import mousemaster.indicator.IndicatorLayerConfiguration;
import mousemaster.indicator.IndicatorPosition;
import mousemaster.indicator.IndicatorPosition.PointIndicatorPosition;
import mousemaster.indicator.IndicatorPosition.PositionHistoryIndicatorPosition;
import mousemaster.indicator.LayerAnchor;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeMap;
import mousemaster.qt.QtManager;
import mousemaster.renderer.IndicatorRenderer;
import mousemaster.renderer.IndicatorRenderer.WindowImage;
import mousemaster.screen.Area;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import mousemaster.screen.ScreenManager;
import mousemaster.style.Color.LastSelectedHintColors;
import mousemaster.style.FontStyle;
import mousemaster.style.GradientColor;
import mousemaster.zoom.Zoom;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** A move that keeps the layers where they are relative to each other only moves the window. */
class IndicatorWindowImageTest {

    private static final Screen SCREEN = new Screen(new Rectangle(0, 0, 1920, 1080), 96, 1);

    private static boolean qtAvailable;

    @BeforeAll
    static void initializeQt() {
        MousemasterApplication.tempDirectory =
                System.getProperty("java.io.tmpdir") + "/mousemaster-indicator-test";
        try {
            QtManager.initialize();
        } catch (Throwable alreadyInitializedByAnotherTest) {
        }
        try {
            new QImage(1, 1, QImage.Format.Format_ARGB32_Premultiplied).dispose();
            qtAvailable = true;
        } catch (Throwable e) {
            qtAvailable = false;
        }
    }

    private static IndicatorConfiguration indicator(String... lines) {
        return ConfigurationParser.parse(List.of(lines),
                KeyboardLayout.keyboardLayoutFromName("00000409")).modeMap()
                .get(Mode.IDLE_MODE_NAME).indicator();
    }

    private static LastSelectedHintColors lastSelectedHintColors(String hexColor) {
        return new LastSelectedHintColors(GradientColor.parse(hexColor),
                GradientColor.parse(hexColor));
    }

    private static String proportionalFontName() {
        return Os.windows ? "Segoe UI" : Os.macos ? "Helvetica Neue" : "Sans Serif";
    }

    private static WindowImage render(IndicatorRenderer renderer,
                                      IndicatorConfiguration indicator,
                                      Map<String, LayerAnchor> layerAnchorByLayerName,
                                      int mouseX) {
        return renderer.renderWindowImage(indicator, layerAnchorByLayerName,
                layerAnchor(new Rectangle(mouseX, 500, 32, 32), Set.of(SCREEN)), null,
                lastSelectedHintColors("#000000"));
    }

    private static LayerAnchor layerAnchor(Rectangle mouseRectangle,
                                           Set<Screen> screens) {
        return new LayerAnchor(mouseRectangle, new Point(4, 4),
                ScreenManager.nearestScreenContaining(screens, mouseRectangle.x(),
                        mouseRectangle.y()), screens, Map.of(), Map.of(), Map.of());
    }

    private static WindowImage render(IndicatorConfiguration indicator,
                                      Map<IndicatorPosition, List<Point>> pointsByPosition) {
        return render(indicator, pointsByPosition, Map.of());
    }

    private static WindowImage render(IndicatorConfiguration indicator,
                                      Map<IndicatorPosition, List<Point>> pointsByPosition,
                                      Map<Point, HintRectangles> hintRectanglesByPoint) {
        Rectangle mouseRectangle = new Rectangle(100, 100, 32, 32);
        return new IndicatorRenderer().renderWindowImage(indicator, Map.of("indicator",
                        new LayerAnchor(mouseRectangle, new Point(4, 4), SCREEN,
                                Set.of(SCREEN), pointsByPosition, Map.of(),
                                hintRectanglesByPoint)),
                layerAnchor(mouseRectangle, Set.of(SCREEN)), null,
                lastSelectedHintColors("#000000"));
    }

    private static Map<IndicatorPosition, List<Point>> hintAndTarget(Point hint, Point target) {
        return Map.of(PointIndicatorPosition.LAST_SELECTED_HINT, List.of(hint),
                PointIndicatorPosition.TARGET, List.of(target));
    }

    private static boolean inked(WindowImage image, int x, int y) {
        return argb(image).argb()[(y - image.y()) * image.image().width() + x - image.x()] >>> 24 != 0;
    }

    private static WindowImage renderInWindow(IndicatorConfiguration indicator,
                                              Map<Area, List<Rectangle>> rectanglesByArea) {
        return renderInWindow(indicator, rectanglesByArea, Set.of(SCREEN));
    }

    private static WindowImage renderInWindow(IndicatorConfiguration indicator,
                                              Map<Area, List<Rectangle>> rectanglesByArea,
                                              Set<Screen> screens) {
        Rectangle mouseRectangle = new Rectangle(100, 100, 32, 32);
        LayerAnchor mouseLayerAnchor = layerAnchor(mouseRectangle, screens);
        return new IndicatorRenderer().renderWindowImage(indicator, Map.of("indicator",
                        new LayerAnchor(mouseRectangle, new Point(4, 4),
                                mouseLayerAnchor.activeScreen(), screens, Map.of(),
                                rectanglesByArea, Map.of())),
                mouseLayerAnchor, null, lastSelectedHintColors("#000000"));
    }

    private static int inkedHeight(WindowImage image, int x) {
        int inkedHeight = 0;
        for (int y = image.y(); y < image.y() + image.image().height(); y++)
            if (inked(image, x, y))
                inkedHeight++;
        return inkedHeight;
    }

    private static int inkedRowCount(WindowImage image) {
        int[] argb = argb(image).argb();
        int width = image.image().width();
        int inkedRowCount = 0;
        for (int y = 0; y < image.image().height(); y++)
            for (int x = 0; x < width; x++)
                if (argb[y * width + x] >>> 24 != 0) {
                    inkedRowCount++;
                    break;
                }
        return inkedRowCount;
    }

    private static WindowImage renderText(String text, String... lines) {
        return renderText(new IndicatorRenderer(), text, lines);
    }

    private static WindowImage renderText(IndicatorRenderer renderer, String text,
                                          String... lines) {
        List<String> layer = new ArrayList<>(List.of("idle-mode.indicator.shape=rectangle",
                "idle-mode.indicator.fill-opacity=0", "idle-mode.indicator.stroke-opacity=0",
                "idle-mode.indicator.text=" + text));
        layer.addAll(List.of(lines));
        return render(renderer, indicator(layer.toArray(String[]::new)), Map.of("indicator",
                layerAnchor(new Rectangle(100, 500, 32, 32), Set.of(SCREEN))), 100);
    }

    @Test
    void aLayerOnAnAreaWithNoRectangleDoesNotShow() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        IndicatorConfiguration indicator = indicator("idle-mode.indicator.area=target-line",
                "idle-mode.indicator.fill-opacity=1");
        WindowImage image = renderInWindow(indicator,
                Map.of(indicator.layerByName().get("indicator").area(), List.of()));
        assertTrue(image == null ||
                   Arrays.stream(argb(image).argb()).allMatch(pixel -> pixel >>> 24 == 0));
    }

    /** An l is higher than an o, and a … is no higher than an o. */
    @Test
    void aTextWiderThanItsMaxWidthGoesOnMoreLinesOrIsCutWithItsEllipsis() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        String lFirst = "ll ll ll ll oo oo oo oo";
        String oFirst = "oo oo oo oo ll ll ll ll";
        String textMaxWidth = "idle-mode.indicator.text-max-width=60";
        WindowImage wide = renderText(lFirst);
        WindowImage moreLines = renderText(lFirst, textMaxWidth);
        assertTrue(moreLines.image().width() < wide.image().width());
        assertTrue(moreLines.image().height() > wide.image().height());
        WindowImage cutAtStart =
                renderText(lFirst, textMaxWidth, "idle-mode.indicator.text-ellipsis=start");
        assertTrue(cutAtStart.image().width() < wide.image().width());
        assertEquals(wide.image().height(), cutAtStart.image().height());
        for (String text : List.of(lFirst, oFirst))
            assertEquals(text.equals(oFirst), inkedRowCount(renderText(text, textMaxWidth,
                    "idle-mode.indicator.text-ellipsis=start")) == inkedRowCount(wide), text);
        for (String text : List.of(lFirst, oFirst))
            assertEquals(text.equals(lFirst), inkedRowCount(renderText(text, textMaxWidth,
                    "idle-mode.indicator.text-ellipsis=end")) == inkedRowCount(wide), text);
        for (String text : List.of(lFirst, oFirst))
            assertEquals(inkedRowCount(wide), inkedRowCount(renderText(text, textMaxWidth,
                    "idle-mode.indicator.text-ellipsis=middle")), text);
        assertTrue(inkedRowCount(renderText(lFirst, textMaxWidth,
                "idle-mode.indicator.text-ellipsis=start",
                "idle-mode.indicator.text-ellipsis-text=L")) > inkedRowCount(cutAtStart));
        assertTrue(renderText(lFirst, textMaxWidth, "idle-mode.indicator.text-ellipsis=start",
                "idle-mode.indicator.text-ellipsis-text=<span></span>").image().width() <
                   wide.image().width());
    }

    @Test
    void aTextNarrowerThanItsMinWidthTakesThatWidth() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        String narrowText = "<table align=center><tr><td>oo</table>";
        String wideText = "<table align=center><tr><td>" + "oo ".repeat(20) + "</table>";
        String textMinWidthLine = "idle-mode.indicator.text-min-width=200";
        WindowImage widenedImage = renderText(narrowText, textMinWidthLine);
        assertTrue(renderText(narrowText).image().width() < widenedImage.image().width());
        assertEquals(widenedImage.image().width() + 100, renderText(narrowText,
                "idle-mode.indicator.text-min-width=300").image().width());
        Rectangle ink = inkBox(widenedImage);
        assertEquals(widenedImage.x() + widenedImage.image().width() / 2d,
                ink.x() + ink.width() / 2d, 1);
        assertEquals(renderText(wideText).image().width(),
                renderText(wideText, textMinWidthLine).image().width());
    }

    private static String markedFieldText(String text, int caretIndex) {
        String caretText = caretIndex == text.length() ? "&nbsp;" :
                text.substring(caretIndex, caretIndex + 1);
        return "<span class=field>" + text.substring(0, caretIndex) +
               "<span id=caret>" + caretText + "</span>" +
               text.substring(Math.min(caretIndex + 1, text.length())) + "</span>";
    }

    private static final String[] cutLines = {"idle-mode.indicator.text-max-width=60",
            "idle-mode.indicator.text-ellipsis=start"};

    /** The caret is on the only l, where each cut would be. */
    @Test
    void aCutDoesNotTakeTheCaret() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        int oRowCount = inkedRowCount(renderText("oo oo oo oo oo oo oo oo"));
        Map.of("start", markedFieldText("ol oo oo oo oo oo oo oo", 1),
                "middle", markedFieldText("oo oo oo ol oo oo oo oo", 10),
                "end", markedFieldText("oo oo oo oo oo oo oo lo", 21))
           .forEach((ellipsis, text) -> assertTrue(inkedRowCount(renderText(text,
                   "idle-mode.indicator.text-max-width=60",
                   "idle-mode.indicator.text-ellipsis=" + ellipsis)) > oRowCount, ellipsis));
    }

    /** The caret and its line are red, and an m is wider than an i. A line is as high as the
     *  line of text, so its column has the most red pixels. */
    @Test
    void aCaretLineIsBetweenTheCharacterBeforeTheCaretAndTheCaret() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        String redCaret = "idle-mode.indicator.text-style-sheet=#caret { color: #FF0000; }";
        String caretWidth = "idle-mode.indicator.text-caret-width=2";
        String font = "idle-mode.indicator.font-name=" + proportionalFontName();
        int[] afterM =
                redRowCounts(renderText(markedFieldText("mo", 1), redCaret, caretWidth, font));
        int[] afterI =
                redRowCounts(renderText(markedFieldText("io", 1), redCaret, caretWidth, font));
        int[] noLine = redRowCounts(renderText(markedFieldText("mo", 1), redCaret, font));
        assertTrue(Arrays.stream(afterM).max().getAsInt() >
                   Arrays.stream(noLine).max().getAsInt());
        assertTrue(tallestColumn(afterM) > tallestColumn(afterI));
    }

    /** The pen position of a glyph can be a part of a pixel. The caret is a blank with no ink. The
     *  text is black, or white with a dark theme. */
    @Test
    void aCaretLineCoversWholePixels() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        IndicatorConfiguration indicator = indicator("idle-mode.indicator.shape=rectangle",
                "idle-mode.indicator.fill-opacity=0", "idle-mode.indicator.stroke-opacity=0",
                "idle-mode.indicator.text=" + markedFieldText("mo", 2),
                "idle-mode.indicator.text-style-sheet=#caret { color: #FF0000; }",
                "idle-mode.indicator.text-caret-width=1");
        for (double scale : new double[] {1, 1.25, 1.5}) {
            WindowImage image = renderInWindow(indicator, Map.of(), Set.of(new Screen(
                    new Rectangle(0, 0, 3840, 2160), (int) (96 * scale), scale)));
            int[] redPixels = Arrays.stream(argb(image).argb()).filter(pixel ->
                    (pixel >> 16 & 0xFF) - (pixel >> 8 & 0xFF) > 16).toArray();
            assertTrue(redPixels.length > 0, "" + scale);
            assertTrue(Arrays.stream(redPixels).allMatch(pixel -> pixel >>> 24 == 255), "" + scale);
        }
    }

    /** The red rows of each column, from the first column with ink. */
    private static int[] redRowCounts(WindowImage image) {
        IndicatorRenderer.IndicatorImage argb = argb(image);
        int[] redRowCounts = new int[argb.width()];
        int firstInkedColumn = argb.width();
        for (int index = 0; index < argb.argb().length; index++) {
            int pixel = argb.argb()[index];
            if (pixel >>> 24 == 0)
                continue;
            firstInkedColumn = Math.min(firstInkedColumn, index % argb.width());
            if ((pixel >> 16 & 0xFF) > 128 && (pixel >> 8 & 0xFF) < 64)
                redRowCounts[index % argb.width()]++;
        }
        return Arrays.copyOfRange(redRowCounts, firstInkedColumn, argb.width());
    }

    private static int tallestColumn(int[] rowCounts) {
        int tallestColumn = 0;
        for (int column = 0; column < rowCounts.length; column++)
            if (rowCounts[column] > rowCounts[tallestColumn])
                tallestColumn = column;
        return tallestColumn;
    }

    /** The l is before or after the field, and the caret is at the other end of the field. */
    @Test
    void aCutOfAFieldKeepsTheTextAroundIt() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        String oText = "o".repeat(24);
        int oRowCount = inkedRowCount(renderText(oText));
        for (String text : List.of("l" + markedFieldText(oText, oText.length()),
                markedFieldText(oText, 0) + "l"))
            assertTrue(inkedRowCount(renderText(text, cutLines)) > oRowCount, text);
    }

    /** The caret goes left from the l at the end. */
    @Test
    void theKeptCharactersOfAFieldStayWhileTheCaretMovesInsideThem() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        IndicatorRenderer renderer = new IndicatorRenderer();
        String text = "o".repeat(23) + "l";
        int[] caretOnTheL = argb(renderText(renderer, markedFieldText(text, 23), cutLines)).argb();
        for (int caretIndex = 22; caretIndex >= 21; caretIndex--)
            assertArrayEquals(caretOnTheL, argb(renderText(renderer,
                    markedFieldText(text, caretIndex), cutLines)).argb());
    }

    /** The caret is at the end, and the last o is deleted. */
    @Test
    void aCutFieldKeepsItsWidthAfterADeletionAtItsEnd() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        IndicatorRenderer renderer = new IndicatorRenderer();
        String oText = "o".repeat(24);
        int width = renderText(renderer, markedFieldText(oText, 24), cutLines).image().width();
        assertEquals(width, renderText(renderer, markedFieldText(oText.substring(1), 23), cutLines)
                .image().width());
    }

    /** The caret goes left from the end, and at each character an l then an o are typed, then
     *  deleted. */
    @Test
    void aTypedCharacterIsNotCutByTheNextOne() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        String oText = "o".repeat(24);
        int oRowCount = inkedRowCount(renderText(oText));
        IndicatorRenderer renderer = new IndicatorRenderer();
        for (int caretIndex = oText.length(); caretIndex >= 0; caretIndex--) {
            String before = oText.substring(0, caretIndex);
            String after = oText.substring(caretIndex);
            renderText(renderer, markedFieldText(oText, caretIndex), cutLines);
            renderText(renderer, markedFieldText(before + "l" + after, caretIndex + 1), cutLines);
            assertTrue(inkedRowCount(renderText(renderer,
                    markedFieldText(before + "lo" + after, caretIndex + 2), cutLines)) >
                       oRowCount, before);
            renderText(renderer, markedFieldText(before + "l" + after, caretIndex + 1), cutLines);
            renderText(renderer, markedFieldText(oText, caretIndex), cutLines);
        }
    }

    @Test
    void aLayerBetweenTheTwoBottomCornersOfTheWindowIsAStripInsideItAsHighAsItsText() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        Rectangle window = new Rectangle(200, 300, 800, 400);
        String text = "idle-mode.indicator.text=<table cellpadding=6><tr><td>&nbsp;</table>";
        WindowImage strip = renderInWindow(indicator("idle-mode.indicator.shape=rectangle",
                "idle-mode.indicator.fill-opacity=1", "idle-mode.indicator.stroke-opacity=0",
                "idle-mode.indicator.position=active-window-bottom-left",
                "idle-mode.indicator.end-position=active-window-bottom-right", text),
                Map.of(Area.ACTIVE_WINDOW, List.of(window)));
        WindowImage textAtAPoint = renderInWindow(indicator("idle-mode.indicator.shape=rectangle",
                "idle-mode.indicator.fill-opacity=1", "idle-mode.indicator.stroke-opacity=0",
                "idle-mode.indicator.position=active-window-bottom-left", text),
                Map.of(Area.ACTIVE_WINDOW, List.of(window)));
        int bottom = window.y() + window.height();
        assertTrue(inked(strip, window.x(), bottom - 1));
        assertTrue(inked(strip, window.x() + window.width() - 1, bottom - 1));
        assertFalse(inked(strip, window.x() + window.width() / 2, bottom));
        assertEquals(inkedHeight(textAtAPoint, window.x() + 1),
                inkedHeight(strip, window.x() + window.width() / 2));
    }

    /** The rectangle is 40 wide, in the top-left corner of the window. */
    @Test
    void aRectangleRoundsEachCornerWithItsRadius() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        WindowImage image = renderInWindow(indicator("idle-mode.indicator.shape=rectangle",
                        "idle-mode.indicator.size=40", "idle-mode.indicator.fill-opacity=1",
                        "idle-mode.indicator.stroke-thickness=0",
                        "idle-mode.indicator.border-radius=0 0 12 12",
                        "idle-mode.indicator.position=active-window-top-left"),
                Map.of(Area.ACTIVE_WINDOW, List.of(new Rectangle(200, 300, 800, 400))));
        assertTrue(inked(image, 201, 301));
        assertTrue(inked(image, 238, 301));
        assertFalse(inked(image, 201, 338));
        assertFalse(inked(image, 238, 338));
        assertTrue(inked(image, 220, 338));
    }

    /**
     * The rectangle is 40 wide and 10 high, in the top-left corner of the window. As in CSS, the
     * radii shrink to 5: the top edge is straight from x 205.
     */
    @Test
    void radiiLongerThanTheirSideShrinkByOneFactorAndMakeAPill() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        WindowImage image = renderInWindow(indicator("idle-mode.indicator.shape=rectangle",
                        "idle-mode.indicator.size=40", "idle-mode.indicator.aspect-ratio=4",
                        "idle-mode.indicator.fill-opacity=1",
                        "idle-mode.indicator.stroke-thickness=0",
                        "idle-mode.indicator.border-radius=100",
                        "idle-mode.indicator.position=active-window-top-left"),
                Map.of(Area.ACTIVE_WINDOW, List.of(new Rectangle(200, 300, 800, 400))));
        assertTrue(inked(image, 206, 300));
        assertTrue(inked(image, 233, 300));
        assertFalse(inked(image, 200, 300));
    }

    /** The radii of each side, 10 and 10 on the top, 10 and 0 on the left, fit that side. */
    @Test
    void radiiThatFitTheirSidesKeepTheirLength() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        WindowImage image = renderInWindow(indicator("idle-mode.indicator.shape=rectangle",
                        "idle-mode.indicator.size=40", "idle-mode.indicator.aspect-ratio=4",
                        "idle-mode.indicator.fill-opacity=1",
                        "idle-mode.indicator.stroke-thickness=0",
                        "idle-mode.indicator.border-radius=10 10 0 0",
                        "idle-mode.indicator.position=active-window-top-left"),
                Map.of(Area.ACTIVE_WINDOW, List.of(new Rectangle(200, 300, 800, 400))));
        assertFalse(inked(image, 201, 301));
        assertTrue(inked(image, 200, 309));
    }

    @Test
    void aRectangleHasTheStrokeOnlyOnItsStrokeEdges() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        WindowImage image = renderInWindow(indicator("idle-mode.indicator.shape=rectangle",
                        "idle-mode.indicator.size=40", "idle-mode.indicator.fill-opacity=0",
                        "idle-mode.indicator.stroke-thickness=2",
                        "idle-mode.indicator.stroke-edges=top",
                        "idle-mode.indicator.position=active-window-top-left"),
                Map.of(Area.ACTIVE_WINDOW, List.of(new Rectangle(200, 300, 800, 400))));
        assertTrue(inked(image, 222, 302));
        assertFalse(inked(image, 202, 322));
        assertFalse(inked(image, 242, 322));
        assertFalse(inked(image, 222, 342));
    }

    /** A box gradient spans the rectangle, also when only its top edge has the stroke. */
    @Test
    void aBoxGradientOfTheStrokeEdgesSpansTheWholeRectangle() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        WindowImage image = renderInWindow(indicator("idle-mode.indicator.shape=rectangle",
                        "idle-mode.indicator.size=40", "idle-mode.indicator.fill-opacity=0",
                        "idle-mode.indicator.stroke-thickness=2",
                        "idle-mode.indicator.stroke-edges=top",
                        "idle-mode.indicator.stroke-color=" +
                        "across-box left-to-right #FF0000 #0000FF",
                        "idle-mode.indicator.position=active-window-top-left"),
                Map.of(Area.ACTIVE_WINDOW, List.of(new Rectangle(200, 300, 800, 400))));
        int[] argb = argb(image).argb();
        int left = argb[(302 - image.y()) * image.image().width() + 203 - image.x()];
        int right = argb[(302 - image.y()) * image.image().width() + 237 - image.x()];
        assertTrue((left >> 16 & 0xFF) > (left & 0xFF), Integer.toHexString(left));
        assertTrue((right & 0xFF) > (right >> 16 & 0xFF), Integer.toHexString(right));
    }

    @Test
    void aTextAtABottomCornerOfTheWindowKeepsItsTopAsItsWidthChanges() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        Set<Integer> tops = new HashSet<>();
        for (int width = 40; width <= 400; width += 2)
            tops.add(inkBox(renderInWindow(indicator("idle-mode.indicator.shape=rectangle",
                            "idle-mode.indicator.fill-opacity=1",
                            "idle-mode.indicator.stroke-thickness=0",
                            "idle-mode.indicator.position=active-window-bottom-left",
                            "idle-mode.indicator.font-size=6",
                            "idle-mode.indicator.text=<table width=" + width +
                            "><tr><td>o</table>"),
                    Map.of(Area.ACTIVE_WINDOW, List.of(new Rectangle(200, 300, 800, 400))))).y());
        assertEquals(1, tops.size(), tops.toString());
    }

    /** A strip with a stroke on its top edge only reaches the bottom of the window. */
    @Test
    void aStripOnTheBottomEdgeOfTheWindowReachesItsBottom() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        WindowImage image = renderInWindow(indicator("idle-mode.indicator.shape=rectangle",
                        "idle-mode.indicator.position=active-window-bottom-left",
                        "idle-mode.indicator.end-position=active-window-bottom-right",
                        "idle-mode.indicator.text=a", "idle-mode.indicator.fill-opacity=1",
                        "idle-mode.indicator.stroke-thickness=2",
                        "idle-mode.indicator.stroke-edges=top"),
                Map.of(Area.ACTIVE_WINDOW, List.of(new Rectangle(0, 0, 1920, 1080))));
        assertTrue(inked(image, 960, 1079));
    }

    private static Rectangle stripTextInk(Rectangle window, String textStyleSheet,
                                          String text) {
        return inkBox(renderInWindow(indicator("idle-mode.indicator.shape=rectangle",
                        "idle-mode.indicator.fill-opacity=0",
                        "idle-mode.indicator.stroke-opacity=0",
                        "idle-mode.indicator.position=active-window-bottom-left",
                        "idle-mode.indicator.end-position=active-window-bottom-right",
                        "idle-mode.indicator.text-ellipsis=end",
                        "idle-mode.indicator.text-style-sheet=" + textStyleSheet,
                        "idle-mode.indicator.text=" + text),
                Map.of(Area.ACTIVE_WINDOW, List.of(window))));
    }

    @Test
    void aTextInAStripTakesTheLengthOfTheStripAsItsWidth() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        Rectangle window = new Rectangle(200, 300, 800, 400);
        String margins = "table { margin-left: 40px; margin-right: 300px; }";
        Rectangle left = stripTextInk(window, margins, "<table><tr><td>oo</table>");
        Rectangle right = stripTextInk(window, margins, "<table align=right><tr><td>oo</table>");
        Rectangle cut = stripTextInk(window, margins,
                "<table><tr><td>" + "oo ".repeat(100) + "</table>");
        assertTrue(left.x() >= 240 && left.x() < 250, left.toString());
        assertTrue(right.x() + right.width() > 680 && right.x() + right.width() <= 700,
                right.toString());
        assertTrue(cut.x() + cut.width() > 680 && cut.x() + cut.width() <= 700,
                cut.toString());
    }

    /** A font of 6 points is 8 pixels high, and a font of 12 points is 16 pixels high. */
    @Test
    void anEmOfAStyleSheetIsTheFontSizeOfItsLayer() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        assertEquals(marginLeftTextInk("40px", 6), marginLeftTextInk("5em", 6));
        assertEquals(marginLeftTextInk("80px", 12), marginLeftTextInk("5em", 12));
    }

    private static Rectangle marginLeftTextInk(String marginLeft, int fontSize) {
        return inkBox(renderInWindow(indicator("idle-mode.indicator.shape=rectangle",
                        "idle-mode.indicator.fill-opacity=0",
                        "idle-mode.indicator.stroke-opacity=0",
                        "idle-mode.indicator.position=active-window-bottom-left",
                        "idle-mode.indicator.end-position=active-window-bottom-right",
                        "idle-mode.indicator.font-size=" + fontSize,
                        "idle-mode.indicator.text-style-sheet=table { margin-left: " +
                        marginLeft + "; }",
                        "idle-mode.indicator.text=<table><tr><td>oo</table>"),
                Map.of(Area.ACTIVE_WINDOW, List.of(new Rectangle(200, 300, 800, 400)))));
    }

    /** The margins leave no room for the field. A / is higher than an e and a …. */
    @Test
    void aTextWhoseShortestCutIsWiderThanItsMaxWidthDoesNotWrap() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        Rectangle window = new Rectangle(200, 300, 800, 400);
        String text = "<table><tr><td>/" + markedFieldText("err", 3) + "</table>";
        Rectangle wide = stripTextInk(window, "table { margin-left: 40px; }", text);
        Rectangle cut = stripTextInk(window,
                "table { margin-left: 40px; margin-right: 760px; }", text);
        assertEquals(wide.height(), cut.height(), cut.toString());
        assertEquals(wide.x(), cut.x(), cut.toString());
    }

    /** Moved onto the screen, the strip would start at 0 and its text at 140. */
    @Test
    void aStripThatReachesOutOfTheScreenStaysOnItsPoints() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        Rectangle text = stripTextInk(new Rectangle(-100, 300, 800, 400),
                "table { margin-left: 140px; }", "<table><tr><td>oo</table>");
        assertTrue(text.x() >= 40 && text.x() < 50, text.toString());
    }

    @Test
    void aTextOnAnAreaStartsAtTheLeftOfTheAreaUpToItsMaxWidth() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        Rectangle text = inkBox(renderInWindow(indicator("idle-mode.indicator.shape=rectangle",
                        "idle-mode.indicator.fill-opacity=0",
                        "idle-mode.indicator.stroke-opacity=0",
                        "idle-mode.indicator.area=active-window",
                        "idle-mode.indicator.text-max-width=200",
                        "idle-mode.indicator.text-style-sheet=table { margin-left: 40px; }",
                        "idle-mode.indicator.text=<table><tr><td>oo</table>"),
                Map.of(Area.ACTIVE_WINDOW, List.of(new Rectangle(200, 300, 800, 400)))));
        assertTrue(text.x() >= 240 && text.x() < 250, text.toString());
    }

    /** The text is about 1500 wide: it takes two lines of the strip. */
    @Test
    void aTextThatGoesOnMoreLinesInAStripMakesItAsHighAsTheLines() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        Rectangle window = new Rectangle(200, 300, 800, 400);
        List<String> stripLines = List.of("idle-mode.indicator.shape=rectangle",
                "idle-mode.indicator.fill-opacity=1", "idle-mode.indicator.stroke-opacity=0",
                "idle-mode.indicator.position=active-window-bottom-left",
                "idle-mode.indicator.end-position=active-window-bottom-right");
        int oneLineHeight = inkedHeight(renderInWindow(indicator(Stream.concat(
                stripLines.stream(), Stream.of("idle-mode.indicator.text=oo"))
                .toArray(String[]::new)), Map.of(Area.ACTIVE_WINDOW, List.of(window))), 600);
        int twoLineHeight = inkedHeight(renderInWindow(indicator(Stream.concat(
                stripLines.stream(), Stream.of("idle-mode.indicator.text=" + "oo ".repeat(100)))
                .toArray(String[]::new)), Map.of(Area.ACTIVE_WINDOW, List.of(window))), 600);
        assertTrue(twoLineHeight > oneLineHeight && twoLineHeight < 3 * oneLineHeight,
                oneLineHeight + " " + twoLineHeight);
    }

    @Test
    void aLayerOnAnAreaWithManyRectanglesShowsOnEachOne() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        IndicatorConfiguration indicator = indicator("idle-mode.indicator.shape=rectangle",
                "idle-mode.indicator.fill-opacity=1", "idle-mode.indicator.stroke-opacity=0",
                "idle-mode.indicator.area=matches");
        WindowImage image = renderInWindow(indicator,
                Map.of(indicator.layerByName().get("indicator").area(),
                        List.of(new Rectangle(220, 320, 40, 20), new Rectangle(600, 500, 40, 20))));
        assertTrue(inked(image, 240, 330));
        assertTrue(inked(image, 620, 510));
        assertFalse(inked(image, 400, 400));
    }

    /** At 300%, as at 100%, the line has no pixel in the match: it does not cover the letters. */
    @Test
    void theLinesBelowAMatchOfTheVimFileDoNotCoverTheMatch() throws IOException {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        Map<String, IndicatorLayerConfiguration> layerByName = ConfigurationParser.parse(
                PropertiesReader.readPropertiesFile(
                        Files.newBufferedReader(Path.of("src/test/resources/vim-only.properties"))),
                KeyboardLayout.keyboardLayoutFromName("00000409")).modeMap().get("vim-mode")
                .indicator().layerByName();
        assertLineBelowMatch(layerByName.get("match-gaps-indicator"));
        assertLineBelowMatch(layerByName.get("match-fragments-indicator"));
    }

    /** At each width of the rectangle. */
    @Test
    void theDashesOfOneEdgeAreWholeAndAsFarFromItsEndsAsFromEachOther() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        IndicatorConfiguration indicator = indicator("idle-mode.indicator.shape=rectangle",
                "idle-mode.indicator.fill-opacity=0", "idle-mode.indicator.stroke-edges=bottom",
                "idle-mode.indicator.stroke-thickness=2",
                "idle-mode.indicator.stroke-dash-length=4",
                "idle-mode.indicator.stroke-dash-gap=2", "idle-mode.indicator.area=matches");
        for (int width = 4; width < 40; width++) {
            Rectangle rectangle = new Rectangle(220, 320, width, 20);
            WindowImage image = renderInWindow(indicator,
                    Map.of(indicator.layerByName().get("indicator").area(), List.of(rectangle)));
            String row = IntStream.range(rectangle.x(), rectangle.x() + width)
                                  .mapToObj(x -> inked(image, x, 339) ? "#" : ".")
                                  .collect(Collectors.joining());
            int[] gapLengths = Arrays.stream(row.split("####", -1)).mapToInt(String::length)
                                     .sorted().toArray();
            assertEquals(0, row.replace("####", "").replace(".", "").length(), row);
            assertTrue(gapLengths.length > 1, row);
            assertTrue(gapLengths[gapLengths.length - 1] - gapLengths[0] <= 1, row);
            if (width >= 14)
                assertTrue(gapLengths[0] >= 1 && gapLengths[gapLengths.length - 1] <= 3, row);
        }
    }

    private static void assertLineBelowMatch(IndicatorLayerConfiguration layer) {
        IndicatorConfiguration indicator = new IndicatorConfiguration(false, false,
                Map.of("indicator", layer));
        for (int scale : new int[]{1, 3}) {
            Rectangle match = new Rectangle(100 * scale, 100 * scale, 50 * scale, 20 * scale);
            WindowImage image = renderInWindow(indicator, Map.of(layer.area(), List.of(match)),
                    Set.of(new Screen(new Rectangle(0, 0, 1920 * scale, 1080 * scale),
                            96 * scale, scale)));
            int matchBottom = match.y() + match.height();
            assertTrue(IntStream.range(match.x(), match.x() + match.width())
                                .anyMatch(x -> inked(image, x, matchBottom)), "" + scale);
            for (int y = image.y(); y < matchBottom; y++)
                for (int x = match.x(); x < match.x() + match.width(); x++)
                    assertFalse(image.rectangle().contains(x, y) && inked(image, x, y),
                            scale + " " + x + " " + y);
        }
    }

    @Test
    void aLayerWithAnAreaAndATextCoversTheArea() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        IndicatorConfiguration indicator = indicator("idle-mode.indicator.shape=rectangle",
                "idle-mode.indicator.fill-opacity=1", "idle-mode.indicator.stroke-opacity=0",
                "idle-mode.indicator.area=active-window", "idle-mode.indicator.text=a");
        Rectangle window = new Rectangle(200, 300, 800, 400);
        WindowImage image = renderInWindow(indicator,
                Map.of(indicator.layerByName().get("indicator").area(), List.of(window)));
        assertTrue(inked(image, window.x() + 1, window.y() + 1));
        assertTrue(inked(image, window.x() + window.width() - 2,
                window.y() + window.height() - 2));
    }

    @Test
    void aLayerAtACornerOfTheActiveWindowIsInsideTheWindowAtThatCorner() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        Rectangle window = new Rectangle(200, 300, 800, 400);
        for (String corner : List.of("top-left", "top-right", "bottom-left", "bottom-right")) {
            IndicatorConfiguration indicator = indicator("idle-mode.indicator.shape=rectangle",
                    "idle-mode.indicator.size=40",
                    "idle-mode.indicator.position=active-window-" + corner);
            WindowImage image = renderInWindow(indicator,
                    Map.of(Area.ACTIVE_WINDOW, List.of(window)));
            int sizeWithStroke = 42;
            int left = corner.endsWith("left") ? window.x() :
                    window.x() + window.width() - sizeWithStroke;
            int top = corner.startsWith("top") ? window.y() :
                    window.y() + window.height() - sizeWithStroke;
            assertTrue(inked(image, left + 5, top + 5), corner);
            assertTrue(inked(image, left + sizeWithStroke - 6, top + sizeWithStroke - 6), corner);
        }
    }

    @Test
    void aLayerSweptAcrossTheScreenIsDrawnAgainOnlyWhenItMoves() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        IndicatorConfiguration indicator = indicator("idle-mode.indicator.enabled=true",
                "idle-mode.indicator.follows=false",
                "idle-mode.indicator.fill-color=across-screen per-pixel center-to-edge" +
                " #FF0000 #0000FF");
        IndicatorRenderer renderer = new IndicatorRenderer();
        Map<String, LayerAnchor> layerAnchorByLayerName = Map.of("indicator",
                layerAnchor(new Rectangle(500, 500, 32, 32), Set.of(SCREEN)));
        WindowImage image = render(renderer, indicator, layerAnchorByLayerName, 500);
        assertSame(image.image(),
                render(renderer, indicator, layerAnchorByLayerName, 600).image());
        assertNotSame(image.image(), render(renderer, indicator, Map.of("indicator",
                        layerAnchor(new Rectangle(600, 500, 32, 32), Set.of(SCREEN))),
                600).image());
    }

    @Test
    void layersThatFollowTheMouseOnlyMove() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        IndicatorConfiguration indicator = indicator("idle-mode.indicator.enabled=true",
                "idle-mode.ripple-indicator.size=40");
        IndicatorRenderer renderer = new IndicatorRenderer();
        WindowImage before = render(renderer, indicator, Map.of(), 500);
        WindowImage after = render(renderer, indicator, Map.of(), 600);
        assertSame(before.image(), after.image());
        assertEquals(before.x() + 100, after.x());
    }

    /** A faint pixel at the edge of a letter at scale 1 would be 3 pixels at scale 3. */
    @Test
    void aTextOnAShapeIsColoredByItsStyleSheetAndLaidOutTheSameAtEveryScale() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        int[] inkWidths = new int[2];
        for (int scaleIndex = 0; scaleIndex < 2; scaleIndex++) {
            double scale = scaleIndex == 0 ? 1 : 3;
            IndicatorConfiguration indicator = indicator("idle-mode.indicator.shape=rectangle",
                    "idle-mode.indicator.text-style-sheet=td { color: #0000FF } .key { color: #00FF00 }",
                    "idle-mode.indicator.text=<table><tr><td class=key>abc<td>de</table>",
                    "idle-mode.indicator.fill-opacity=0",
                    "idle-mode.indicator.stroke-thickness=0");
            IndicatorRenderer.IndicatorImage image = argb(new IndicatorRenderer().renderWindowImage(
                    indicator, Map.of(), layerAnchor(new Rectangle(500, 500, 32, 32),
                            Set.of(new Screen(new Rectangle(0, 0, 3840, 2160), (int) (96 * scale),
                                    scale))), null, lastSelectedHintColors("#000000")));
            boolean green = false, blue = false;
            for (int argb : image.argb()) {
                green |= (argb >> 8 & 255) > 200 && (argb & 255) < 50;
                blue |= (argb & 255) > 200 && (argb >> 8 & 255) < 50;
            }
            assertTrue(green && blue, "scale " + scale);
            inkWidths[scaleIndex] = ink(image, 128).width();
        }
        assertEquals(inkWidths[0] * 3, inkWidths[1], 3);
    }

    @Test
    void aSpanOfARichTextHasTheBackgroundColorAndTheFontWeightOfItsStyleSheet() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        int[] inkWidths = new int[2];
        for (int boldIndex = 0; boldIndex < 2; boldIndex++) {
            IndicatorConfiguration indicator = indicator("idle-mode.indicator.shape=rectangle",
                    "idle-mode.indicator.font-name=" + proportionalFontName(),
                    "idle-mode.indicator.font-size=20",
                    "idle-mode.indicator.text-style-sheet=td { color: #0000FF } " +
                    ".target { background-color: #FF0000; " +
                    (boldIndex == 0 ? "" : "font-weight: bold; ") + "}",
                    "idle-mode.indicator.text=<table><tr><td>m<span class=target>mmm</span>m" +
                    "</table>",
                    "idle-mode.indicator.fill-opacity=0",
                    "idle-mode.indicator.stroke-thickness=0");
            IndicatorRenderer.IndicatorImage image = argb(render(new IndicatorRenderer(),
                    indicator, Map.of(), 500));
            boolean red = false;
            for (int argb : image.argb())
                red |= (argb >> 16 & 255) > 200 && (argb >> 8 & 255) < 50 && (argb & 255) < 50;
            assertTrue(red);
            inkWidths[boldIndex] = ink(image).width();
        }
        assertTrue(inkWidths[1] > inkWidths[0], inkWidths[0] + " " + inkWidths[1]);
    }

    @Test
    void aLayerAtTheTopOfTheTargetCellIsAboveItOrBelowItWhereItDoesNotFitAbove() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        IndicatorConfiguration indicator = indicator("idle-mode.indicator.shape=rectangle",
                "idle-mode.indicator.position=target-cell-top", "idle-mode.indicator.size=20",
                "idle-mode.indicator.fill-opacity=1", "idle-mode.indicator.stroke-thickness=0");
        assertEquals(new Rectangle(495, 480, 20, 20),
                inkBox(render(indicator, new Rectangle(500, 500, 10, 30))));
        assertEquals(new Rectangle(495, 35, 20, 20),
                inkBox(render(indicator, new Rectangle(500, 5, 10, 30))));
    }

    @Test
    void aLayerAtTheLeftOfTheTargetCellIsLeftOfItOrRightOfItWhereItDoesNotFitLeft() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        IndicatorConfiguration indicator = indicator("idle-mode.indicator.shape=rectangle",
                "idle-mode.indicator.position=target-cell-left", "idle-mode.indicator.size=20",
                "idle-mode.indicator.fill-opacity=1", "idle-mode.indicator.stroke-thickness=0");
        assertEquals(new Rectangle(480, 505, 20, 20),
                inkBox(render(indicator, new Rectangle(500, 500, 10, 30))));
        assertEquals(new Rectangle(15, 505, 20, 20),
                inkBox(render(indicator, new Rectangle(5, 500, 10, 30))));
    }

    private static WindowImage render(IndicatorConfiguration indicator, Rectangle targetCell) {
        return renderInWindow(indicator, Map.of(Area.TARGET_CELL, List.of(targetCell)));
    }

    @Test
    void aTextIsKeptOnTheScreenAndAShapeIsNot() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        String[] label = {"idle-mode.indicator.shape=text",
                "idle-mode.indicator.text=a label near the edge",
                "idle-mode.indicator.font-size=16", "idle-mode.indicator.fill-opacity=1"};
        assertTrue(inkRight(render(new IndicatorRenderer(), indicator(label), Map.of(),
                1910)) <= 1920);
        String[] rotatedLabel = Arrays.copyOf(label, label.length + 1);
        rotatedLabel[label.length] = "idle-mode.indicator.rotation=30";
        assertTrue(inkRight(render(new IndicatorRenderer(), indicator(rotatedLabel), Map.of(),
                1910)) <= 1920);
        WindowImage zoomed = new IndicatorRenderer().renderWindowImage(indicator(label), Map.of(),
                layerAnchor(new Rectangle(1700, 500, 32, 32), Set.of(SCREEN)),
                new Zoom(3, new Point(1400, 540), SCREEN.rectangle()),
                lastSelectedHintColors("#000000"));
        assertTrue(inkRight(zoomed) <= 1920);
        assertTrue(inkRight(render(new IndicatorRenderer(), indicator(
                "idle-mode.indicator.size=100", "idle-mode.indicator.fill-opacity=1"), Map.of(),
                1910)) > 1920);
    }

    @Test
    void aLayerWithAnEndPositionRunsFromItsPositionToItsEndPosition() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        Rectangle lineInk = inkBox(render(indicator(
                        "idle-mode.indicator.enabled=true", "idle-mode.indicator.shape=line",
                        "idle-mode.indicator.position=last-selected-hint",
                        "idle-mode.indicator.end-position=target"),
                hintAndTarget(new Point(500, 500), new Point(700, 600))));
        assertEquals(500, lineInk.x(), 1);
        assertEquals(500, lineInk.y(), 1);
        assertEquals(700, lineInk.x() + lineInk.width(), 1);
        assertEquals(600, lineInk.y() + lineInk.height(), 1);
        Rectangle circleInk = inkBox(render(indicator(
                        "idle-mode.indicator.enabled=true",
                        "idle-mode.indicator.position=last-selected-hint",
                        "idle-mode.indicator.end-position=target",
                        "idle-mode.indicator.size=40", "idle-mode.indicator.fill-opacity=1"),
                hintAndTarget(new Point(500, 500), new Point(600, 500))));
        assertEquals(500, circleInk.x(), 1);
        assertEquals(480, circleInk.y(), 1);
        assertEquals(600, circleInk.x() + circleInk.width(), 1);
        assertEquals(520, circleInk.y() + circleInk.height(), 1);
    }

    @Test
    void aLineEndsOnItsEndPosition() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        IndicatorConfiguration line = indicator("idle-mode.indicator.enabled=true",
                "idle-mode.indicator.shape=line",
                "idle-mode.indicator.position=last-selected-hint",
                "idle-mode.indicator.end-position=target");
        for (int targetX : new int[]{700, 900}) {
            Rectangle ink = inkBox(render(line,
                    hintAndTarget(new Point(500, 500), new Point(targetX, 500))));
            assertEquals(500, ink.x(), 1);
            assertEquals(targetX, ink.x() + ink.width(), 1);
        }
    }

    @Test
    void aLayerFromAPositionHistoryToItselfRunsFromEachPointToTheNext() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        WindowImage lines = render(indicator("idle-mode.save.position-history=+f1",
                        "idle-mode.indicator.enabled=true", "idle-mode.indicator.shape=line",
                        "idle-mode.indicator.position=position-history",
                        "idle-mode.indicator.end-position=position-history"),
                Map.of(new PositionHistoryIndicatorPosition("position-history"),
                        List.of(new Point(500, 500), new Point(700, 500), new Point(700, 700))));
        Rectangle ink = inkBox(lines);
        assertEquals(500, ink.x(), 1);
        assertEquals(700, ink.x() + ink.width(), 1);
        assertEquals(500, ink.y(), 1);
        assertEquals(700, ink.y() + ink.height(), 1);
        assertTrue(inked(lines, 600, 500));
        assertTrue(inked(lines, 700, 600));
        assertFalse(inked(lines, 600, 600));
    }

    @Test
    void aLayerFromAPositionHistoryToAPositionRunsFromEachPointToIt() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        WindowImage lines = render(indicator("idle-mode.save.position-history=+f1",
                        "idle-mode.indicator.enabled=true", "idle-mode.indicator.shape=line",
                        "idle-mode.indicator.position=position-history",
                        "idle-mode.indicator.end-position=target"),
                Map.of(new PositionHistoryIndicatorPosition("position-history"),
                        List.of(new Point(500, 500), new Point(500, 700)),
                        PointIndicatorPosition.TARGET, List.of(new Point(700, 600))));
        assertTrue(inked(lines, 600, 550));
        assertTrue(inked(lines, 600, 650));
        assertFalse(inked(lines, 600, 600));
        assertFalse(inked(lines, 500, 600));
    }

    @Test
    void aLayerWithoutAnEndPositionIsDrawnOnEachPointOfAPositionHistory() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        WindowImage circles = render(indicator("idle-mode.save.position-history=+f1",
                        "idle-mode.indicator.enabled=true", "idle-mode.indicator.size=40",
                        "idle-mode.indicator.fill-opacity=1",
                        "idle-mode.indicator.position=position-history"),
                Map.of(new PositionHistoryIndicatorPosition("position-history"),
                        List.of(new Point(500, 500), new Point(700, 500))));
        assertTrue(inked(circles, 500, 500));
        assertTrue(inked(circles, 700, 500));
        assertFalse(inked(circles, 600, 500));
    }

    @Test
    void aLayerTakesTheScaleOfTheScreenItIsOn() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        IndicatorConfiguration indicator = indicator("idle-mode.save.position-history=+f1",
                "idle-mode.indicator.enabled=true", "idle-mode.indicator.shape=rectangle",
                "idle-mode.indicator.size=40", "idle-mode.indicator.fill-opacity=1",
                "idle-mode.indicator.stroke-thickness=0",
                "idle-mode.indicator.position=position-history");
        Set<Screen> screens =
                Set.of(SCREEN, new Screen(new Rectangle(1920, 0, 2560, 1440), 96, 2));
        for (int mouseX : new int[]{100, 2000}) {
            Rectangle mouseRectangle = new Rectangle(mouseX, 500, 32, 32);
            LayerAnchor layerAnchor = new LayerAnchor(mouseRectangle,
                    new Point(4, 4), ScreenManager.nearestScreenContaining(screens, mouseX, 500),
                    screens, Map.of(new PositionHistoryIndicatorPosition("position-history"),
                            List.of(new Point(500, 500), new Point(3000, 500))), Map.of(),
                    Map.of());
            WindowImage squares = new IndicatorRenderer().renderWindowImage(indicator,
                    Map.of("indicator", layerAnchor),
                    layerAnchor(mouseRectangle, screens), null,
                    lastSelectedHintColors("#000000"));
            assertEquals(new Rectangle(480, 460, 2560, 80), inkBox(squares));
            assertTrue(inked(squares, 500, 519));
            assertFalse(inked(squares, 500, 521));
        }
    }

    /** On macOS, the screens are arranged in points: y 500 of the first screen is y 1000 of the
     *  second one. */
    @Test
    void aLayerThatRunsOntoAnotherScreenTakesTheScaleOfEachScreen() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        Screen secondScreen = new Screen(new Rectangle(1920, 0, 2560, 1440), 96, 2);
        Point target = ScreenManager.inOtherScreen(new Point(2500, 500), SCREEN, secondScreen);
        Rectangle mouseRectangle = new Rectangle(100, 100, 32, 32);
        Set<Screen> screens = Set.of(SCREEN, secondScreen);
        WindowImage line = new IndicatorRenderer().renderWindowImage(indicator(
                        "idle-mode.indicator.enabled=true", "idle-mode.indicator.shape=line",
                        "idle-mode.indicator.position=last-selected-hint",
                        "idle-mode.indicator.end-position=target",
                        "idle-mode.indicator.stroke-thickness=4"),
                Map.of("indicator", new LayerAnchor(mouseRectangle, new Point(4, 4), SCREEN,
                        screens, hintAndTarget(new Point(1500, 500), target), Map.of(),
                        Map.of())),
                layerAnchor(mouseRectangle, screens), null,
                lastSelectedHintColors("#000000"));
        assertTrue(inked(line, 1700, 498));
        assertFalse(inked(line, 1700, 497));
        assertTrue(inked(line, 2200, (int) target.y() - 4));
    }

    private static final List<Point> hintCenters =
            List.of(new Point(500, 500), new Point(500, 700), new Point(700, 700));

    private static WindowImage renderThroughHints(String positionAnchor,
                                                  String endPositionAnchor, List<Point> points,
                                                  Map<Point, HintRectangles> hintRectanglesByPoint) {
        return render(indicator("idle-mode.save.position-history=+f1",
                        "idle-mode.indicator.enabled=true", "idle-mode.indicator.shape=line",
                        "idle-mode.indicator.position=position-history",
                        "idle-mode.indicator.end-position=position-history",
                        "idle-mode.indicator.position-anchor=" + positionAnchor,
                        "idle-mode.indicator.end-position-anchor=" + endPositionAnchor),
                Map.of(new PositionHistoryIndicatorPosition("position-history"), points),
                hintRectanglesByPoint);
    }

    @Test
    void anEdgeAnchorRunsALayerBetweenTheEdgesOfTheHintBoxes() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        WindowImage lines =
                renderThroughHints("hint-box-edge", "hint-box-edge", hintCenters, boxes());
        assertFalse(inked(lines, 500, 505));
        assertTrue(inked(lines, 500, 515));
        assertTrue(inked(lines, 500, 685));
        assertFalse(inked(lines, 500, 695));
        assertFalse(inked(lines, 515, 700));
        assertTrue(inked(lines, 525, 700));
        assertTrue(inked(lines, 675, 700));
        assertFalse(inked(lines, 685, 700));
    }

    @Test
    void anEndPositionAnchorSetsOnlyWhereTheLayerStops() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        WindowImage lines = renderThroughHints("hint-box-edge", "point", hintCenters, boxes());
        assertFalse(inked(lines, 500, 505));
        assertTrue(inked(lines, 500, 695));
        assertFalse(inked(lines, 515, 700));
        assertTrue(inked(lines, 695, 700));
    }

    @Test
    void anEdgeAnchorTakesThePointWhenItIsOutsideTheHintBox() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        WindowImage lines = renderThroughHints("hint-box-edge", "hint-box-edge",
                List.of(new Point(500, 580), new Point(500, 780), new Point(700, 780)),
                Map.of(new Point(500, 580), new HintRectangles(new Rectangle(450, 450, 100, 100),
                                new Rectangle(480, 490, 40, 20)),
                        new Point(500, 780), new HintRectangles(new Rectangle(450, 650, 100, 100),
                                new Rectangle(480, 690, 40, 20)),
                        new Point(700, 780), new HintRectangles(new Rectangle(650, 650, 100, 100),
                                new Rectangle(680, 690, 40, 20))));
        assertEquals(580, inkBox(lines).y(), 1);
        assertTrue(inked(lines, 500, 600));
        assertTrue(inked(lines, 500, 760));
        assertTrue(inked(lines, 510, 780));
    }

    private static Map<Point, HintRectangles> boxes() {
        return Map.of(
                new Point(500, 500), new HintRectangles(new Rectangle(450, 450, 100, 100),
                        new Rectangle(480, 490, 40, 20)),
                new Point(500, 700), new HintRectangles(new Rectangle(450, 650, 100, 100),
                        new Rectangle(480, 690, 40, 20)),
                new Point(700, 700), new HintRectangles(new Rectangle(650, 650, 100, 100),
                        new Rectangle(680, 690, 40, 20)));
    }

    @Test
    void aBoxEdgeAnchorTakesTheCellWhenNoBoxIsDrawnAndAPointAnchorTakesThePoints() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        Map<Point, HintRectangles> cells = Map.of(
                new Point(500, 500), new HintRectangles(new Rectangle(450, 450, 100, 100), null),
                new Point(500, 700), new HintRectangles(new Rectangle(450, 650, 100, 100), null),
                new Point(700, 700), new HintRectangles(new Rectangle(650, 650, 100, 100), null));
        WindowImage cellEdges =
                renderThroughHints("hint-box-edge", "hint-box-edge", hintCenters, cells);
        assertFalse(inked(cellEdges, 500, 545));
        assertTrue(inked(cellEdges, 500, 560));
        assertFalse(inked(cellEdges, 545, 700));
        assertTrue(inked(cellEdges, 560, 700));
        WindowImage points = renderThroughHints("point", "point", hintCenters, cells);
        assertTrue(inked(points, 500, 545));
        assertTrue(inked(points, 545, 700));
    }

    @Test
    void anEdgeAnchorPutsALayerWithOnePositionOverTheCellOrTheBoxOfEachHint() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        WindowImage cells = renderOverHints("hint-cell-edge");
        assertTrue(inked(cells, 450, 500));
        assertTrue(inked(cells, 650, 700));
        assertFalse(inked(cells, 500, 500));
        assertFalse(inked(cells, 480, 500));
        WindowImage boxes = renderOverHints("hint-box-edge");
        assertTrue(inked(boxes, 480, 500));
        assertTrue(inked(boxes, 680, 700));
        assertFalse(inked(boxes, 450, 500));
        assertFalse(inked(boxes, 500, 500));
    }

    @Test
    void anAreaInsetMovesTheEdgesOfALayerOverAHint() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        WindowImage cells = renderOverHints("hint-cell-edge",
                "idle-mode.indicator.area-left-inset=-1", "idle-mode.indicator.area-right-inset=-1",
                "idle-mode.indicator.area-top-inset=-1", "idle-mode.indicator.area-bottom-inset=-1");
        assertTrue(inked(cells, 448, 500));
        assertFalse(inked(cells, 450, 500));
        assertTrue(inked(cells, 551, 500));
        assertFalse(inked(cells, 549, 500));
    }

    @Test
    void aLayerTakesTheColorOfTheGradientAtItsCenter() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        WindowImage outlines = renderOnATopAndABottomCell(
                "idle-mode.indicator.fill-opacity=0",
                "idle-mode.indicator.stroke-thickness=4",
                "idle-mode.indicator.stroke-color=across-screen top-to-bottom #FF0000 #0000FF");
        int top = argbAt(outlines, 450, 100);
        int bottom = argbAt(outlines, 450, 900);
        assertEquals(top, argbAt(outlines, 500, 50));
        assertEquals(top, argbAt(outlines, 500, 150));
        assertEquals(bottom, argbAt(outlines, 500, 850));
        assertTrue((top >> 16 & 0xFF) > (top & 0xFF), Integer.toHexString(top));
        assertTrue((bottom & 0xFF) > (bottom >> 16 & 0xFF), Integer.toHexString(bottom));
    }

    @Test
    void aLayerCastsAShadowInTheColorOfTheGradientAtItsCenter() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        WindowImage boxes = renderOnATopAndABottomCell(
                "idle-mode.indicator.fill-opacity=1",
                "idle-mode.indicator.shadow-color=across-screen top-to-bottom #FF0000 #0000FF",
                "idle-mode.indicator.shadow-opacity=1",
                "idle-mode.indicator.shadow-blur-radius=2",
                "idle-mode.indicator.shadow-horizontal-offset=20");
        int top = argbAt(boxes, 560, 100);
        int bottom = argbAt(boxes, 560, 900);
        assertTrue((top >> 16 & 0xFF) > (top & 0xFF), Integer.toHexString(top));
        assertTrue((bottom & 0xFF) > (bottom >> 16 & 0xFF), Integer.toHexString(bottom));
    }

    @Test
    void aLayerThatFollowsTheMouseTakesTheColorOfTheGradientAtItsCenterNotAtTheCursor() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        WindowImage box = render(new IndicatorRenderer(), indicator(
                "idle-mode.indicator.enabled=true", "idle-mode.indicator.shape=rectangle",
                "idle-mode.indicator.size=40", "idle-mode.indicator.fill-opacity=1",
                "idle-mode.indicator.fill-color=across-screen top-to-bottom #FF0000 #0000FF",
                "idle-mode.indicator.y=-450"), Map.of(), 500);
        int center = argbAt(box, 504, 54);
        assertTrue((center >> 16 & 0xFF) > (center & 0xFF), Integer.toHexString(center));
    }

    @Test
    void anAcrossBoxColorBlendsInsideTheLayer() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        WindowImage box = render(new IndicatorRenderer(), indicator(
                "idle-mode.indicator.enabled=true", "idle-mode.indicator.shape=rectangle",
                "idle-mode.indicator.size=40", "idle-mode.indicator.fill-opacity=1",
                "idle-mode.indicator.stroke-thickness=0",
                "idle-mode.indicator.fill-color=across-box top-to-bottom #FF0000 #0000FF"),
                Map.of(), 500);
        int top = argbAt(box, 504, 488);
        int bottom = argbAt(box, 504, 520);
        assertTrue((top >> 16 & 0xFF) - (top & 0xFF) > 0x80, Integer.toHexString(top));
        assertTrue((bottom & 0xFF) - (bottom >> 16 & 0xFF) > 0x80, Integer.toHexString(bottom));
    }

    private static WindowImage renderOnATopAndABottomCell(String... lines) {
        List<String> allLines = new ArrayList<>(List.of("idle-mode.save.position-history=+f1",
                "idle-mode.indicator.enabled=true",
                "idle-mode.indicator.shape=rectangle",
                "idle-mode.indicator.position=position-history",
                "idle-mode.indicator.position-anchor=hint-cell-edge"));
        allLines.addAll(List.of(lines));
        return render(indicator(allLines.toArray(String[]::new)),
                Map.of(new PositionHistoryIndicatorPosition("position-history"),
                        List.of(new Point(500, 100), new Point(500, 900))),
                Map.of(new Point(500, 100), new HintRectangles(new Rectangle(450, 50, 100, 100), null),
                        new Point(500, 900), new HintRectangles(new Rectangle(450, 850, 100, 100), null)));
    }

    private static int argbAt(WindowImage windowImage, int x, int y) {
        IndicatorRenderer.IndicatorImage image = argb(windowImage);
        return image.argb()[(y - windowImage.y()) * image.width() + x - windowImage.x()];
    }

    private static WindowImage renderOverHints(String positionAnchor, String... lines) {
        List<String> allLines = new ArrayList<>(List.of("idle-mode.save.position-history=+f1",
                "idle-mode.indicator.enabled=true",
                "idle-mode.indicator.shape=rectangle",
                "idle-mode.indicator.fill-opacity=0",
                "idle-mode.indicator.stroke-thickness=2",
                "idle-mode.indicator.position=position-history",
                "idle-mode.indicator.position-anchor=" + positionAnchor));
        allLines.addAll(List.of(lines));
        return render(indicator(allLines.toArray(String[]::new)),
                Map.of(new PositionHistoryIndicatorPosition("position-history"),
                        List.of(new Point(500, 500), new Point(500, 700), new Point(700, 700))),
                boxes());
    }

    @Test
    void aRotationTurnsALayerWithAnEndPositionFromTheDirectionOfItsPositions() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        Rectangle lineInk = inkBox(render(indicator(
                        "idle-mode.indicator.enabled=true", "idle-mode.indicator.shape=line",
                        "idle-mode.indicator.position=last-selected-hint",
                        "idle-mode.indicator.end-position=target",
                        "idle-mode.indicator.rotation=90"),
                hintAndTarget(new Point(500, 500), new Point(700, 500))));
        assertEquals(600, lineInk.x() + lineInk.width() / 2.0, 1);
        assertEquals(400, lineInk.y(), 1);
        assertEquals(600, lineInk.y() + lineInk.height(), 1);
    }

    @Test
    void aLayerWithAnAreaPutsItsStrokeOnTheInsetEdges() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        IndicatorConfiguration indicator = indicator("idle-mode.indicator.enabled=true",
                "idle-mode.indicator.shape=rectangle", "idle-mode.indicator.fill-opacity=0",
                "idle-mode.indicator.area=last-selected-hint-cell",
                "idle-mode.indicator.area-top-inset=-0.5",
                "idle-mode.indicator.area-bottom-inset=-0.5",
                "idle-mode.indicator.area-left-inset=-0.5",
                "idle-mode.indicator.area-right-inset=-0.5");
        Rectangle mouseRectangle = new Rectangle(100, 100, 32, 32);
        WindowImage box = new IndicatorRenderer().renderWindowImage(indicator,
                Map.of("indicator", new LayerAnchor(mouseRectangle, new Point(4, 4), SCREEN,
                        Set.of(SCREEN), Map.of(),
                        Map.of(indicator.layerByName().get("indicator").area(),
                                List.of(new Rectangle(500, 400, 101, 50))), Map.of())),
                layerAnchor(mouseRectangle, Set.of(SCREEN)), null,
                lastSelectedHintColors("#000000"));
        assertEquals(new Rectangle(499, 399, 103, 52), inkBox(box));
        assertEquals(255, alpha(box, 499, 420));
        assertEquals(0, alpha(box, 500, 420));
        assertEquals(255, alpha(box, 601, 420));
        assertEquals(0, alpha(box, 600, 420));
    }

    private static int alpha(WindowImage windowImage, int x, int y) {
        IndicatorRenderer.IndicatorImage image = argb(windowImage);
        return image.argb()[(y - windowImage.y()) * image.width() + x - windowImage.x()] >>> 24;
    }

    private static Rectangle inkBox(WindowImage image) {
        Rectangle ink = ink(argb(image));
        return new Rectangle(image.x() + ink.x(), image.y() + ink.y(), ink.width(),
                ink.height());
    }

    private static int inkRight(WindowImage image) {
        Rectangle ink = ink(argb(image));
        return image.x() + ink.x() + ink.width();
    }

    @Test
    void aTextKeepsItsBaselineWhateverItsLetters() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        for (String fontVerticalAlignment : new String[] {"cap-height", "baseline"}) {
            int[] inkTops = new int[2];
            String[] texts = {"x", "xy"};
            for (int textIndex = 0; textIndex < 2; textIndex++) {
                WindowImage image = render(new IndicatorRenderer(), indicator(
                        "idle-mode.indicator.shape=text",
                        "idle-mode.indicator.text=" + texts[textIndex],
                        "idle-mode.indicator.font-size=16",
                        "idle-mode.indicator.font-vertical-alignment=" + fontVerticalAlignment,
                        "idle-mode.indicator.fill-opacity=1",
                        "idle-mode.indicator.stroke-thickness=0"), Map.of(), 500);
                inkTops[textIndex] = image.y() + ink(argb(image)).y();
            }
            assertEquals(inkTops[0], inkTops[1], fontVerticalAlignment);
        }
    }

    /** The spaces above and below the green letters in their red box differ by at most the pixel
     *  that Qt rounds the baseline to. */
    @Test
    void theCapitalsOrTheLettersOfATextAreAtTheMiddleOfItsLayer() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        Map<String, String> textByFontVerticalAlignment =
                Map.of("cap-height", "EF", "middle", "xz");
        List<String> offCenter = new ArrayList<>();
        for (String shape : new String[] {"rectangle", "text"})
            for (String fontName : new String[] {FontStyle.defaultName, proportionalFontName()})
                for (int fontSize : new int[] {10, 30})
                    for (double scale : new double[] {1, 2})
                        for (String fontVerticalAlignment : textByFontVerticalAlignment.keySet()) {
                            String text = textByFontVerticalAlignment.get(fontVerticalAlignment);
                            List<String> lines = new ArrayList<>(List.of(
                                    "idle-mode.indicator.shape=" + shape,
                                    "idle-mode.indicator.font-name=" + fontName,
                                    "idle-mode.indicator.font-size=" + fontSize,
                                    "idle-mode.indicator.font-vertical-alignment=" +
                                    fontVerticalAlignment,
                                    "idle-mode.indicator.fill-opacity=1",
                                    "idle-mode.indicator.stroke-thickness=0"));
                            if (shape.equals("rectangle"))
                                lines.addAll(List.of(
                                        "idle-mode.indicator.text-style-sheet=" +
                                        "td { color: #00FF00 }",
                                        "idle-mode.indicator.text=<table cellpadding=3><tr><td>" +
                                        text + "</table>"));
                            else
                                lines.addAll(List.of(
                                        "idle-mode.indicator.text=" + text,
                                        "idle-mode.indicator.fill-color=#00FF00",
                                        "idle-mode.indicator.z=1",
                                        "idle-mode.box-indicator.enabled=true",
                                        "idle-mode.box-indicator.shape=rectangle",
                                        "idle-mode.box-indicator.size=" + fontSize * 4,
                                        "idle-mode.box-indicator.fill-opacity=1",
                                        "idle-mode.box-indicator.stroke-thickness=0"));
                            IndicatorRenderer.IndicatorImage image = argb(
                                    new IndicatorRenderer().renderWindowImage(
                                            indicator(lines.toArray(String[]::new)), Map.of(),
                                            layerAnchor(new Rectangle(500, 500, 32, 32),
                                                    Set.of(new Screen(
                                                            new Rectangle(0, 0, 3840, 2160),
                                                            (int) (96 * scale), scale))),
                                            null, lastSelectedHintColors("#000000")));
                            Rectangle boxRectangle = ink(image, 128);
                            double letterTop = -1, letterBottom = -1;
                            for (int y = 0; y < image.height(); y++) {
                                int green = 0;
                                for (int x = 0; x < image.width(); x++)
                                    green = Math.max(green,
                                            image.argb()[y * image.width() + x] >> 8 & 255);
                                if (green == 0)
                                    continue;
                                if (letterTop == -1)
                                    letterTop = y + 1 - green / 255d;
                                letterBottom = y + green / 255d;
                            }
                            double topGap = letterTop - boxRectangle.y();
                            double bottomGap =
                                    boxRectangle.y() + boxRectangle.height() - letterBottom;
                            if (Math.abs(topGap - bottomGap) > 1)
                                offCenter.add(String.format(
                                        "%s %s %d at %.0fx, %s: top gap %.2f, bottom gap %.2f",
                                        shape, fontName, fontSize, scale, fontVerticalAlignment,
                                        topGap, bottomGap));
                        }
        assertTrue(offCenter.isEmpty(), String.join("\n", offCenter));
    }

    @Test
    void aTextWrapsAtTheWidthOfItsTable() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        Rectangle[] boxes = new Rectangle[2];
        String[] texts = {"<table><tr><td>aaa bbb ccc ddd eee</table>",
                "<table width=60><tr><td>aaa bbb ccc ddd eee</table>"};
        for (int textIndex = 0; textIndex < 2; textIndex++)
            boxes[textIndex] = ink(argb(render(new IndicatorRenderer(), indicator(
                    "idle-mode.indicator.shape=rectangle",
                    "idle-mode.indicator.text=" + texts[textIndex],
                    "idle-mode.indicator.fill-opacity=1",
                    "idle-mode.indicator.stroke-thickness=0"), Map.of(), 500)));
        assertEquals(60, boxes[1].width(), 1);
        assertTrue(boxes[1].height() > boxes[0].height() * 2,
                boxes[0].height() + " " + boxes[1].height());
    }

    @Test
    void aShapeWithATextIsSizedByIt() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        int[] boxWidths = new int[2];
        String[] texts = {"ab", "abcdef"};
        for (int textIndex = 0; textIndex < 2; textIndex++) {
            IndicatorRenderer.IndicatorImage image = argb(render(new IndicatorRenderer(), indicator(
                    "idle-mode.indicator.shape=rectangle",
                    "idle-mode.indicator.text=" + texts[textIndex],
                    "idle-mode.indicator.fill-color=#FF0000", "idle-mode.indicator.fill-opacity=1",
                    "idle-mode.indicator.stroke-thickness=0"), Map.of(), 500));
            Rectangle box = ink(image);
            assertEquals(0xFFFF0000, image.argb()[box.y() * image.width() + box.x()]);
            boxWidths[textIndex] = box.width();
        }
        assertTrue(boxWidths[1] > boxWidths[0] * 2, boxWidths[0] + " " + boxWidths[1]);
    }

    /** The text is 19 by 28 pixels on Windows and 20 by 29 pixels on macOS. */
    @Test
    void aShapeSizedByATextOfAnOddSizeHasNoHalfCoveredPixel() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        IndicatorRenderer.IndicatorImage image = argb(render(new IndicatorRenderer(), indicator(
                "idle-mode.indicator.shape=rectangle",
                "idle-mode.indicator.text=<table cellpadding=6><tr><td>&nbsp;</table>",
                "idle-mode.indicator.fill-opacity=1", "idle-mode.indicator.stroke-thickness=0"),
                Map.of(), 500));
        assertArrayEquals(new int[]{0, 255},
                Arrays.stream(image.argb()).map(argb -> argb >>> 24).distinct().sorted().toArray());
    }

    private static IndicatorRenderer.IndicatorImage argb(WindowImage windowImage) {
        return IndicatorRenderer.indicatorImage(windowImage.image());
    }

    private static Rectangle ink(IndicatorRenderer.IndicatorImage image) {
        return ink(image, 1);
    }

    private static Rectangle ink(IndicatorRenderer.IndicatorImage image, int minimumAlpha) {
        int minX = image.width(), maxX = -1, minY = image.height(), maxY = -1;
        for (int y = 0; y < image.height(); y++)
            for (int x = 0; x < image.width(); x++)
                if (image.argb()[y * image.width() + x] >>> 24 >= minimumAlpha) {
                    minX = Math.min(minX, x);
                    maxX = Math.max(maxX, x);
                    minY = Math.min(minY, y);
                    maxY = Math.max(maxY, y);
                }
        return new Rectangle(minX, minY, maxX - minX + 1, maxY - minY + 1);
    }

    @Test
    void aLayerIsOffsetByADistanceAtAnAngleClockwiseFromTwelveOClock() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        String[][] polarAndCartesian = {{"distance=30", "angle=90", "x=30"},
                {"distance=30", "angle=180", "y=30"}};
        for (String[] offsets : polarAndCartesian) {
            WindowImage polar = render(new IndicatorRenderer(), indicator(
                    "idle-mode.indicator.enabled=true", "idle-mode.indicator." + offsets[0],
                    "idle-mode.indicator." + offsets[1]), Map.of(), 500);
            WindowImage cartesian = render(new IndicatorRenderer(), indicator(
                    "idle-mode.indicator.enabled=true", "idle-mode.indicator." + offsets[2]),
                    Map.of(), 500);
            assertEquals(cartesian.x(), polar.x(), offsets[2]);
            assertEquals(cartesian.y(), polar.y(), offsets[2]);
        }
    }

    @Test
    void aScreenCenterLayerIsCenteredOnTheScreenWhereverTheMouseIs() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        IndicatorConfiguration indicator = indicator("idle-mode.indicator.size=40",
                "idle-mode.indicator.position=active-screen-center");
        for (int mouseX : new int[] {100, 1500}) {
            WindowImage image = render(new IndicatorRenderer(), indicator, Map.of(), mouseX);
            assertEquals(960, image.x() + image.image().width() / 2);
            assertEquals(540, image.y() + image.image().height() / 2);
        }
    }

    @Test
    void aScreenCornerLayerIsInThatCornerOfTheScreenAndMovedAwayFromTheEdgesByItsOffset() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        Rectangle ink = inkBox(render(new IndicatorRenderer(), indicator(
                "idle-mode.indicator.enabled=true", "idle-mode.indicator.shape=rectangle",
                "idle-mode.indicator.size=40", "idle-mode.indicator.fill-opacity=1",
                "idle-mode.indicator.position=active-screen-bottom-left",
                "idle-mode.indicator.x=50", "idle-mode.indicator.y=-100"), Map.of(), 1500));
        assertEquals(50, ink.x(), 1);
        assertEquals(1080 - 100, ink.y() + ink.height(), 1);
    }

    @Test
    void aBorderRadiusRoundsTheCornersOfATriangle() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        int[] inkHeights = new int[2];
        for (int borderRadius = 0; borderRadius < 2; borderRadius++)
            inkHeights[borderRadius] = ink(argb(render(new IndicatorRenderer(), indicator(
                    "idle-mode.indicator.shape=triangle", "idle-mode.indicator.size=40",
                    "idle-mode.indicator.border-radius=" + borderRadius * 8,
                    "idle-mode.indicator.fill-opacity=1",
                    "idle-mode.indicator.stroke-thickness=0"), Map.of(), 500))).height();
        assertTrue(inkHeights[1] < inkHeights[0], inkHeights[0] + " " + inkHeights[1]);
    }

    @Test
    void aPathKeepsTheProportionsOfItsPoints() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        Rectangle ink = ink(argb(render(new IndicatorRenderer(), indicator(
                "idle-mode.indicator.shape=path", "idle-mode.indicator.points=0,0 10,0 5,8",
                "idle-mode.indicator.size=40", "idle-mode.indicator.fill-opacity=1",
                "idle-mode.indicator.stroke-thickness=0"), Map.of(), 500)));
        assertEquals(40, ink.width(), 1);
        assertEquals(32, ink.height(), 1);
    }

    @Test
    void anAnchoredLayerIsDrawnAgainWhereItWas() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        IndicatorConfiguration indicator = indicator("idle-mode.indicator.enabled=true",
                "idle-mode.ripple-indicator.size=40",
                "idle-mode.ripple-indicator.follows=false");
        IndicatorRenderer renderer = new IndicatorRenderer();
        Map<String, LayerAnchor> layerAnchorByLayerName = Map.of("ripple-indicator",
                layerAnchor(new Rectangle(500, 500, 32, 32), Set.of(SCREEN)));
        WindowImage before = render(renderer, indicator, layerAnchorByLayerName, 500);
        int beforeWidth = before.image().width();
        WindowImage after = render(renderer, indicator, layerAnchorByLayerName, 600);
        assertNotSame(before.image(), after.image());
        assertEquals(before.x(), after.x());
        assertTrue(after.image().width() > beforeWidth);
    }

    private static int centerArgb(WindowImage windowImage) {
        IndicatorRenderer.IndicatorImage image = argb(windowImage);
        return image.argb()[image.height() / 2 * image.width() + image.width() / 2];
    }

    @Test
    void aColorAcrossTheScreenIsDrawnAgainWhereTheIndicatorMoved() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        IndicatorConfiguration indicator = indicator(
                "idle-mode.indicator.fill-color=across-screen left-to-right #FF0000 #0000FF",
                "idle-mode.indicator.fill-opacity=1");
        IndicatorRenderer renderer = new IndicatorRenderer();
        int left = centerArgb(render(renderer, indicator, Map.of(), 0));
        int right = centerArgb(render(renderer, indicator, Map.of(), 1880));
        assertTrue((left >> 16 & 0xFF) > 0xE0 && (left & 0xFF) < 0x20, Integer.toHexString(left));
        assertTrue((right & 0xFF) > 0xE0 && (right >> 16 & 0xFF) < 0x20, Integer.toHexString(right));
    }

    private static int alphaAt(WindowImage windowImage, int x, int y) {
        IndicatorRenderer.IndicatorImage image = argb(windowImage);
        return image.argb()[(y - windowImage.y()) * image.width() + x - windowImage.x()] >>> 24;
    }

    @Test
    void aLayerCastsOnlyItsOwnShadow() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        IndicatorConfiguration indicator = indicator("idle-mode.indicator.enabled=true",
                "idle-mode.indicator.shadow-opacity=1",
                "idle-mode.ripple-indicator.enabled=true", "idle-mode.ripple-indicator.x=100");
        WindowImage image = render(new IndicatorRenderer(), indicator, Map.of(), 500);
        assertTrue(alphaAt(image, 504, 504 + 14) > 0x20);
        assertEquals(0, alphaAt(image, 604, 504 + 14));
    }

    @Test
    void theLastSelectedHintBoxColorIsDrawnAgainWhenItChanges() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        IndicatorConfiguration indicator = indicator(
                "idle-mode.indicator.fill-color=last-selected-hint-box-color",
                "idle-mode.indicator.fill-opacity=1");
        IndicatorRenderer renderer = new IndicatorRenderer();
        LayerAnchor layerAnchor =
                layerAnchor(new Rectangle(500, 500, 32, 32), Set.of(SCREEN));
        int red = centerArgb(renderer.renderWindowImage(indicator, Map.of(),
                layerAnchor, null, lastSelectedHintColors("#FF0000")));
        int blue = centerArgb(renderer.renderWindowImage(indicator, Map.of(),
                layerAnchor, null, lastSelectedHintColors("#0000FF")));
        assertTrue((red >> 16 & 0xFF) > 0xE0 && (red & 0xFF) < 0x20, Integer.toHexString(red));
        assertTrue((blue & 0xFF) > 0xE0 && (blue >> 16 & 0xFF) < 0x20, Integer.toHexString(blue));
    }

    @Test
    void theLastSelectedHintBoxColorIsItsGradientAndItsCenterColorIsOneColor() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        LastSelectedHintColors lastSelectedHintColors = new LastSelectedHintColors(
                GradientColor.parse("across-screen per-pixel left-to-right #FF0000 #0000FF"),
                GradientColor.parse("#00FF00"));
        IndicatorConfiguration gradient = indicator(
                "idle-mode.indicator.fill-color=last-selected-hint-box-color",
                "idle-mode.indicator.fill-opacity=1");
        int left = centerArgb(new IndicatorRenderer().renderWindowImage(gradient, Map.of(),
                layerAnchor(new Rectangle(20, 500, 32, 32), Set.of(SCREEN)), null,
                lastSelectedHintColors));
        int right = centerArgb(new IndicatorRenderer().renderWindowImage(gradient, Map.of(),
                layerAnchor(new Rectangle(1870, 500, 32, 32), Set.of(SCREEN)), null,
                lastSelectedHintColors));
        assertTrue((left >> 16 & 0xFF) > 0xE0 && (left & 0xFF) < 0x20, Integer.toHexString(left));
        assertTrue((right & 0xFF) > 0xE0 && (right >> 16 & 0xFF) < 0x20,
                Integer.toHexString(right));
        IndicatorConfiguration center = indicator(
                "idle-mode.indicator.fill-color=last-selected-hint-box-center-color",
                "idle-mode.indicator.fill-opacity=1");
        for (int mouseX : List.of(20, 1870)) {
            int argb = centerArgb(new IndicatorRenderer().renderWindowImage(center, Map.of(),
                    layerAnchor(new Rectangle(mouseX, 500, 32, 32), Set.of(SCREEN)),
                    null, lastSelectedHintColors));
            assertEquals(0xFF00FF00, argb, Integer.toHexString(argb));
        }
    }

    /** The filled chip and the outlined chip, at 100% and at 200%. */
    @Test
    void theTwoModeChipsOfTheVimFileHaveTheSameInk() throws IOException {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        ModeMap modeMap = vimModeMap();
        for (int scale : new int[]{1, 2})
            assertEquals(layerInk(modeMap, "vim-mode", "mode-indicator", scale),
                    layerInk(modeMap, "vim-character-search-mode", "mode-indicator", scale),
                    "" + scale);
    }

    private static ModeMap vimModeMap(String... lines) throws IOException {
        List<String> properties = new ArrayList<>(PropertiesReader.readPropertiesFile(
                Files.newBufferedReader(Path.of("src/test/resources/vim-only.properties"))));
        properties.addAll(List.of(lines));
        return ConfigurationParser.parse(properties,
                KeyboardLayout.keyboardLayoutFromName("00000409")).modeMap();
    }

    /** With a font of 16 points, COMMAND is wider than the chip of NORMAL. */
    @Test
    void aModeChipOfTheVimFileGetsWiderForANameThatDoesNotFit() throws IOException {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        ModeMap modeMap = vimModeMap("_vim-status-style-mode.mode-indicator.font-size=16");
        Rectangle normalInk = layerInk(modeMap, "vim-mode", "mode-indicator", 1);
        Rectangle commandInk =
                layerInk(modeMap, "vim-character-search-mode", "mode-indicator", 1);
        assertEquals(normalInk.height(), commandInk.height());
        assertTrue(commandInk.width() > normalInk.width(), normalInk + " " + commandInk);
    }

    @Test
    void theMatchCountOfTheVimFileStaysLeftOfScanningWithALargerFont() throws IOException {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        for (int fontSize : new int[]{10, 16}) {
            ModeMap modeMap = vimModeMap(
                    "_vim-status-style-mode.count-indicator.font-size=" + fontSize,
                    "_vim-status-style-mode.scanning-indicator.font-size=" + fontSize);
            Rectangle countInk = layerInk(modeMap, "vim-mode", "count-indicator", 1);
            Rectangle scanningInk = layerInk(modeMap, "vim-mode", "scanning-indicator", 1);
            assertTrue(countInk.x() + countInk.width() < scanningInk.x(),
                    countInk + " " + scanningInk);
        }
    }

    private static Rectangle layerInk(ModeMap modeMap, String modeName, String layerName,
                                      int scale) {
        IndicatorLayerConfiguration layer = modeMap.get(modeName).indicator().layerByName()
                .get(layerName).builder().enabled(true).build();
        WindowImage image = renderInWindow(
                new IndicatorConfiguration(false, false, Map.of("indicator", layer)),
                Map.of(Area.ACTIVE_WINDOW,
                        List.of(new Rectangle(0, 0, 800 * scale, 400 * scale))),
                Set.of(new Screen(new Rectangle(0, 0, 1920 * scale, 1080 * scale), 96 * scale,
                        scale)));
        int[] argb = argb(image).argb();
        int width = image.image().width();
        int left = Integer.MAX_VALUE, top = Integer.MAX_VALUE, right = -1, bottom = -1;
        for (int index = 0; index < argb.length; index++) {
            if (argb[index] >>> 24 == 0)
                continue;
            left = Math.min(left, index % width);
            right = Math.max(right, index % width);
            top = Math.min(top, index / width);
            bottom = Math.max(bottom, index / width);
        }
        return new Rectangle(image.x() + left, image.y() + top, right - left + 1, bottom - top + 1);
    }
}
