package mousemaster.renderer;

import io.qt.core.QPointF;
import io.qt.core.Qt;
import io.qt.gui.QColor;
import io.qt.gui.QFontMetrics;
import io.qt.gui.QImage;
import io.qt.gui.QPainter;
import io.qt.gui.QPixmap;
import io.qt.widgets.QApplication;
import mousemaster.Color;
import mousemaster.Configuration;
import mousemaster.ConfigurationParser;
import mousemaster.FontStyle;
import mousemaster.FontStyle.FontStyleBuilder;
import mousemaster.FontVerticalAlignment;
import mousemaster.FontWeight;
import mousemaster.GradientColor;
import mousemaster.Hint;
import mousemaster.HintFontStyle;
import mousemaster.HintMesh;
import mousemaster.Key;
import mousemaster.KeyboardLayout;
import mousemaster.LabelCase;
import mousemaster.Mousemaster;
import mousemaster.MousemasterApplication;
import mousemaster.Os;
import mousemaster.PropertiesReader;
import mousemaster.QtManager;
import mousemaster.Rectangle;
import mousemaster.Screen;
import mousemaster.Zoom;
import mousemaster.qt.QtFontStyle;
import mousemaster.qt.QtHintFont;
import mousemaster.qt.QtHintFontStyle;
import mousemaster.qt.TransparentWindow;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class HintLabelAlignmentTest {

    private static final Color.LastSelectedHintColors white = new Color.LastSelectedHintColors(
            GradientColor.parse("#FFFFFF"), GradientColor.parse("#FFFFFF"));

    private static boolean qtAvailable;

    @BeforeAll
    static void initializeQt() {
        MousemasterApplication.tempDirectory =
                System.getProperty("java.io.tmpdir") + "/mousemaster-label-alignment-test";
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

    /** The space above the capitals and below them differ by the pixel the baseline is rounded to. */
    @Test
    void capitalsAreCenteredInTheirBox() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        double screenScale = screenScale();
        double qtScaleFactor = Os.windows ? 1 : screenScale;
        List<String> offCenter = new ArrayList<>();
        for (double size : new double[] {8, 10, 13, 18}) {
            for (FontWeight weight : new FontWeight[] {FontWeight.NORMAL, FontWeight.BOLD}) {
                QtFontStyle style = QtHintFont.qtFontStyle(
                        fontStyle(FontStyle.defaultName, size, weight), screenScale, white);
                int lineHeight = style.metrics().height();
                for (int boxHeight = lineHeight; boxHeight < lineHeight + 4; boxHeight++) {
                    double baseline = HintMeshRenderer.baselineY(
                            FontVerticalAlignment.CAP_HEIGHT, boxHeight, style.metrics(), 0, 0,
                            qtScaleFactor);
                    double[] gaps = gaps(style, boxHeight, baseline, qtScaleFactor);
                    if (Math.abs(gaps[0] - gaps[1]) > 1)
                        offCenter.add(String.format(
                                "size %s %s, box %d: %.2f pixels above, %.2f below", size,
                                weight, boxHeight, gaps[0], gaps[1]));
                }
            }
        }
        assertTrue(offCenter.isEmpty(), String.join("\n", offCenter));
    }

    /** A label is where Qt draws its text centered in the box, on the step a glyph is placed on. */
    @Test
    void labelsAreCenteredInTheirBox() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        double screenScale = screenScale();
        double qtScaleFactor = Os.windows ? 1 : screenScale;
        List<String> offCenter = new ArrayList<>();
        for (String name : new String[] {FontStyle.defaultName,
                Os.macos ? "Helvetica Neue" : "Segoe UI"}) {
            for (double size : new double[] {8, 10, 13, 18}) {
                for (FontWeight weight : new FontWeight[] {FontWeight.NORMAL, FontWeight.BOLD}) {
                    FontStyle fontStyle = fontStyle(name, size, weight);
                    QtHintFontStyle style = QtHintFont.qtHintFontStyle(
                            new HintFontStyle(fontStyle, 0, fontStyle, fontStyle, fontStyle), null,
                            screenScale, white);
                    QFontMetrics metrics = style.defaultStyle().metrics();
                    double glyphPositionsPerUnit = qtScaleFactor *
                            QtHintFont.glyphPositionsPerPixel(metrics, qtScaleFactor);
                    double baseline = HintMeshRenderer.baselineY(FontVerticalAlignment.CAP_HEIGHT,
                            metrics.height(), metrics, 0, 0, qtScaleFactor);
                    for (String label : new String[] {"uu", "uw", "vd", "vv", "nk", "aj", "wl",
                            "ft", "lv", "av", "ta", "ly"}) {
                        List<Key> keys = label.chars()
                                              .mapToObj(c -> Key.ofName(Character.toString(c)))
                                              .toList();
                        String text = keys.stream()
                                          .map(key -> key.hintLabel(LabelCase.UPPERCASE))
                                          .collect(Collectors.joining());
                        double labelXAdvance = QtHintFont.horizontalAdvance(metrics, text);
                        double hintKeyMaxXAdvance = keys.stream()
                                                        .map(key -> key.hintLabel(
                                                                LabelCase.UPPERCASE))
                                                        .mapToDouble(keyText ->
                                                                QtHintFont.horizontalAdvance(
                                                                        metrics, keyText))
                                                        .max()
                                                        .orElseThrow();
                        for (int boxWidth = (int) labelXAdvance + 4;
                             boxWidth < (int) labelXAdvance + 8; boxWidth++) {
                            HintMeshRenderer.HintLabel hintLabel = HintMeshRenderer.HintLabel.of(
                                    keys, LabelCase.UPPERCASE, boxWidth, metrics.height(), -1,
                                    style, hintKeyMaxXAdvance, -1, FontVerticalAlignment.CAP_HEIGHT,
                                    false, qtScaleFactor);
                            double[] gaps = horizontalGaps(hintLabel::paint, boxWidth,
                                    metrics.height(), qtScaleFactor);
                            double textX = Math.round((boxWidth - labelXAdvance) / 2d *
                                                      glyphPositionsPerUnit) / glyphPositionsPerUnit;
                            double[] qtGaps = horizontalGaps(painter -> {
                                painter.setFont(style.defaultStyle().font());
                                painter.setPen(new QColor(255, 255, 255));
                                painter.drawText(new QPointF(textX, baseline), text);
                            }, boxWidth, metrics.height(), qtScaleFactor);
                            if (Math.abs(gaps[0] - qtGaps[0]) > 1e-9 ||
                                Math.abs(gaps[1] - qtGaps[1]) > 1e-9)
                                offCenter.add(String.format(
                                        "%s %s %s, %s in a box %d wide: %.2f pixels left, %.2f right, Qt %.2f, %.2f",
                                        name, size, weight, label, boxWidth, gaps[0], gaps[1],
                                        qtGaps[0], qtGaps[1]));
                        }
                    }
                }
            }
        }
        assertTrue(offCenter.isEmpty(), String.join("\n", offCenter));
    }

    private static final List<String> boxLabels = List.of("ic", "ci", "ii", "mw");

    /** A grid's box narrower than its cell holds its keys, in columns as wide as the widest key. */
    @Test
    void aGridBoxHoldsTheColumnsOfItsKeys() throws IOException {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        double screenScale = screenScale();
        int cellWidth = (int) (200 * screenScale);
        int cellHeight = (int) (40 * screenScale);
        List<Hint> hints = new ArrayList<>();
        for (int labelIndex = 0; labelIndex < boxLabels.size(); labelIndex++)
            hints.add(new Hint(cellWidth * (labelIndex % 2 + 0.5),
                    cellHeight * (labelIndex / 2 + 0.5), cellWidth, cellHeight,
                    keys(boxLabels.get(labelIndex)), null));
        List<DrawnHint> drawnHints = drawnHints(
                boxProperties(0.5) + "hint-mode.overlay.box-width-percent=0\n", hints, List.of(),
                new Rectangle(0, 0, 2 * cellWidth, 2 * cellHeight), screenScale, cellWidth,
                cellHeight);
        List<String> wrongBoxes = inkOutsideBoxes(drawnHints, "");
        assertTrue(wrongBoxes.isEmpty(), String.join("\n", wrongBoxes));
        assertEquals(1, drawnHints.stream()
                                  .map(drawnHint -> drawnHint.box().width())
                                  .distinct()
                                  .count());
    }

    /** Outside a grid, a box holds its text, or from a spacing of 0.5 its columns as wide as the
     *  widest key, and the padding: a spacing above 0.5 acts as 0.5. A saved hint's box is
     *  measured in the saved font. */
    @Test
    void aBoxOutsideAGridHoldsItsTextOrItsColumns() throws IOException {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        double screenScale = screenScale();
        double qtScaleFactor = Os.windows ? 1 : screenScale;
        int areaWidth = (int) (300 * screenScale);
        List<Hint> hints = new ArrayList<>();
        for (int labelIndex = 0; labelIndex < boxLabels.size(); labelIndex++)
            hints.add(new Hint(areaWidth * (labelIndex + 0.5), areaWidth / 2d, -1, -1,
                    keys(boxLabels.get(labelIndex)), null));
        List<Hint> savedHints = List.of(hints.get(1), hints.get(3));
        int horizontalPadding = (int) Math.round(3 * screenScale);
        int verticalPadding = (int) Math.round(2 * screenScale);
        List<String> wrongBoxes = new ArrayList<>();
        for (double fontSpacingPercent : new double[] {0, 0.5, 0.7, 1}) {
            List<DrawnHint> drawnHints = drawnHints(boxProperties(fontSpacingPercent) + """
                            hint-mode.overlay.saved-font-size=14
                            hint-mode.overlay.box-vertical-padding=2
                            """, hints, savedHints,
                    new Rectangle(0, 0, boxLabels.size() * areaWidth, areaWidth), screenScale,
                    areaWidth, areaWidth);
            wrongBoxes.addAll(inkOutsideBoxes(drawnHints, " at spacing " + fontSpacingPercent));
            for (DrawnHint drawnHint : drawnHints) {
                FontStyle fontStyle = fontStyle(boxFontName(),
                        savedHints.contains(drawnHint.hint()) ? 14 : 10, FontWeight.BOLD);
                QFontMetrics metrics = QtHintFont.qtHintFontStyle(
                        new HintFontStyle(fontStyle, 0, fontStyle, fontStyle, fontStyle), null,
                        screenScale, white).defaultStyle().metrics();
                String text = drawnHint.hint().keySequence().stream()
                                       .map(key -> key.hintLabel(LabelCase.UPPERCASE))
                                       .collect(Collectors.joining());
                double columnsWidth = 2 * boxLabels.stream()
                                                   .flatMap(label -> keys(label).stream())
                                                   .map(key -> key.hintLabel(LabelCase.UPPERCASE))
                                                   .mapToDouble(keyText ->
                                                           QtHintFont.horizontalAdvance(metrics,
                                                                   keyText))
                                                   .max()
                                                   .orElseThrow();
                double width = fontSpacingPercent < 0.5 ?
                        QtHintFont.horizontalAdvance(metrics, text) : columnsWidth;
                int expectedBoxWidth =
                        (int) Math.ceil(width * qtScaleFactor) + 2 * horizontalPadding;
                int expectedBoxHeight =
                        (int) Math.round(metrics.height() * qtScaleFactor) + 2 * verticalPadding;
                if (drawnHint.box().width() != expectedBoxWidth ||
                    drawnHint.box().height() != expectedBoxHeight)
                    wrongBoxes.add(String.format("%s at spacing %s: box %dx%d, %dx%d expected",
                            text, fontSpacingPercent, drawnHint.box().width(),
                            drawnHint.box().height(), expectedBoxWidth, expectedBoxHeight));
            }
        }
        assertTrue(wrongBoxes.isEmpty(), String.join("\n", wrongBoxes));
    }

    /** In the font of the box, w is narrower than W. */
    @Test
    void aLabelOfExactCaseKeepsTheCaseOfEachKey() throws IOException {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        Hint hint = new Hint(100, 100, -1, -1, keys("w"), null);
        List<Integer> boxWidths = new ArrayList<>();
        for (String labelCase : List.of("uppercase", "exact"))
            boxWidths.add(drawn(boxProperties(0) +
                                "hint-mode.overlay.label-case=" + labelCase + "\n",
                    new HintMesh.HintMeshBuilder().hints(List.of(hint)),
                    new Screen(new Rectangle(0, 0, 200, 200), 96, screenScale()),
                    (image, hintMeshRenderer) ->
                            hintMeshRenderer.hintBoxRectangle(hint).width()));
        assertTrue(boxWidths.get(1) < boxWidths.get(0), boxWidths.toString());
    }

    /** The hint has no key: only the label of the decoration inks. Its w is narrower than its W. */
    @Test
    void aDecorationLabelOfExactCaseKeepsTheCaseOfEachKey() throws IOException {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        Rectangle area = new Rectangle(0, 0, 200, 200);
        HintMesh decoration = new HintMesh.HintMeshBuilder()
                .hints(List.of(new Hint(100, 100, 200, 200, keys("w"), null)))
                .backgroundArea(area)
                .build();
        List<Long> inkColumnCounts = new ArrayList<>();
        for (String labelCase : List.of("uppercase", "exact"))
            inkColumnCounts.add(drawn(boxProperties(0) + """
                            hint-mode.overlay.decoration-font-name=%s
                            hint-mode.overlay.decoration-font-size=40
                            hint-mode.overlay.decoration-box-border-opacity=0
                            hint-mode.overlay.decoration-label-case=%s
                            """.formatted(boxFontName(), labelCase),
                    new HintMesh.HintMeshBuilder()
                            .hints(List.of(new Hint(100, 100, 200, 200, List.of(), null)))
                            .decoration(decoration),
                    new Screen(area, 96, screenScale()),
                    (image, hintMeshRenderer) ->
                            IntStream.range(0, image.width())
                                     .filter(x -> IntStream.range(0, image.height())
                                                           .anyMatch(y -> (image.pixel(x, y) >>>
                                                                           24) != 0))
                                     .count()));
        assertTrue(inkColumnCounts.get(1) < inkColumnCounts.get(0), inkColumnCounts.toString());
    }

    /** The hints are centered on odd and even pixels, which a box on whole points misses by one
     *  where Qt paints in points. */
    @Test
    void aBoxIsCenteredOnItsHint() throws IOException {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        double screenScale = screenScale();
        List<Hint> hints = new ArrayList<>();
        for (int labelIndex = 0; labelIndex < boxLabels.size(); labelIndex++)
            hints.add(new Hint(101 * (labelIndex + 1), 100 + labelIndex, -1, -1,
                    keys(boxLabels.get(labelIndex)), null));
        List<String> offCenter = drawn(boxProperties(0),
                new HintMesh.HintMeshBuilder().hints(hints),
                new Screen(new Rectangle(0, 0, 600, 200), 96, screenScale),
                (image, hintMeshRenderer) -> {
                    List<String> found = new ArrayList<>();
                    for (Hint hint : hints) {
                        Rectangle hintBoxRectangle = hintMeshRenderer.hintBoxRectangle(hint);
                        double offsetX = hintBoxRectangle.x() + hintBoxRectangle.width() / 2d -
                                         hint.centerX();
                        double offsetY = hintBoxRectangle.y() + hintBoxRectangle.height() / 2d -
                                         hint.centerY();
                        if (Math.abs(offsetX) > 0.5 || Math.abs(offsetY) > 0.5)
                            found.add(String.format("%s at %s, %s: box center off by %s, %s",
                                    hint.keySequence(), hint.centerX(), hint.centerY(),
                                    offsetX, offsetY));
                    }
                    return found;
                });
        assertTrue(offCenter.isEmpty(), String.join("\n", offCenter));
    }

    private static String boxFontName() {
        return Os.macos ? "Helvetica Neue" : "Segoe UI";
    }

    /** Only the keys ink: no box fill, border or shadow. */
    private static String boxProperties(double fontSpacingPercent) {
        return """
                idle-mode.to.hint-mode=+u
                hint-mode.to.idle-mode=+esc
                hint-mode.overlay.selection-keys=c i m w
                hint-mode.overlay.font-name=%s
                hint-mode.overlay.font-size=10
                hint-mode.overlay.font-weight=bold
                hint-mode.overlay.font-shadow-opacity=0
                hint-mode.overlay.font-spacing-percent=%s
                hint-mode.overlay.box-horizontal-padding=3
                hint-mode.overlay.box-opacity=0
                hint-mode.overlay.box-border-opacity=0
                hint-mode.overlay.box-shadow-opacity=0
                hint-mode.overlay.fade-enabled=false
                hint-mode.overlay.transition-enabled=false
                """.formatted(boxFontName(), fontSpacingPercent);
    }

    private static List<Key> keys(String label) {
        return label.chars().mapToObj(c -> Key.ofName(Character.toString(c))).toList();
    }

    private record DrawnHint(Hint hint, Rectangle box, int inkLeft, int inkRight) {
    }

    private static List<String> inkOutsideBoxes(List<DrawnHint> drawnHints, String context) {
        List<String> inkOutsideBoxes = new ArrayList<>();
        for (DrawnHint drawnHint : drawnHints) {
            Rectangle box = drawnHint.box();
            if (drawnHint.inkLeft() > drawnHint.inkRight() || drawnHint.inkLeft() < box.x() ||
                drawnHint.inkRight() > box.x() + box.width())
                inkOutsideBoxes.add(String.format("%s%s: ink %d to %d, box %d to %d",
                        drawnHint.hint().keySequence(), context, drawnHint.inkLeft(),
                        drawnHint.inkRight(), box.x(), box.x() + box.width()));
        }
        return inkOutsideBoxes;
    }

    /** Each hint's box, and where its keys ink in the area around its center, from the mesh of
     *  the config's hint-mode drawn off the screen. */
    private static List<DrawnHint> drawnHints(String properties, List<Hint> hints,
                                              List<Hint> savedHints, Rectangle screenRectangle,
                                              double screenScale, int areaWidth, int areaHeight)
            throws IOException {
        return drawn(properties,
                new HintMesh.HintMeshBuilder().hints(hints).savedHints(savedHints),
                new Screen(screenRectangle, 96, screenScale), (image, hintMeshRenderer) -> {
                    List<DrawnHint> drawnHints = new ArrayList<>();
                    for (Hint hint : hints) {
                        int inkLeft = Integer.MAX_VALUE;
                        int inkRight = Integer.MIN_VALUE;
                        for (int x = (int) (hint.centerX() - areaWidth / 2d);
                             x < hint.centerX() + areaWidth / 2d; x++) {
                            for (int y = (int) (hint.centerY() - areaHeight / 2d);
                                 y < hint.centerY() + areaHeight / 2d; y++) {
                                if ((image.pixel(x, y) >>> 24) == 0)
                                    continue;
                                inkLeft = Math.min(inkLeft, x);
                                inkRight = Math.max(inkRight, x + 1);
                            }
                        }
                        drawnHints.add(new DrawnHint(hint,
                                hintMeshRenderer.hintBoxRectangle(hint), inkLeft, inkRight));
                    }
                    return drawnHints;
                });
    }

    /**
     * The scale that Qt draws the test windows at: that of the primary screen. On macOS, Qt
     * draws a window at the pixel ratio of its screen.
     */
    static double screenScale() {
        return Os.macos ? QApplication.primaryScreen().devicePixelRatio() :
                QApplication.primaryScreen().logicalDotsPerInchX() / 96;
    }

    static <T> T drawn(String properties, HintMesh.HintMeshBuilder hintMeshBuilder,
                       Screen screen, BiFunction<QImage, HintMeshRenderer, T> read)
            throws IOException {
        List<String> lines = PropertiesReader.readPropertiesFile(
                new BufferedReader(new StringReader(properties)));
        Configuration configuration = ConfigurationParser.parse(lines,
                KeyboardLayout.keyboardLayoutByShortName.get("us-qwerty"));
        HintMesh hintMesh = hintMeshBuilder
                .visible(true)
                .styleByFilter(configuration.modeMap().get("hint-mode").hintMesh()
                                            .styleByFilter())
                .build();
        HintMeshRenderer hintMeshRenderer = new HintMeshRenderer(() -> {
            TransparentWindow window = new TransparentWindow();
            window.setAttribute(Qt.WidgetAttribute.WA_DontShowOnScreen);
            return window;
        }, null, () -> {
        });
        hintMeshRenderer.setHintMesh(hintMesh,
                new Zoom(1, screen.rectangle().center(), screen.rectangle()), false,
                Set.of(screen));
        for (int frame = 0; frame < 10 || hintMeshRenderer.buildPending(); frame++) {
            QApplication.processEvents();
            hintMeshRenderer.update(Mousemaster.FRAME_INTERVAL);
            hintMeshRenderer.runPendingWork();
        }
        QImage image = new QImage(screen.rectangle().width(), screen.rectangle().height(),
                QImage.Format.Format_ARGB32_Premultiplied);
        image.fill(0);
        QPainter painter = new QPainter(image);
        for (TransparentWindow window : hintMeshRenderer.windows()) {
            if (!window.isVisible())
                continue;
            QPixmap pixmap = window.grab();
            painter.drawPixmap(window.xInPixels(), window.yInPixels(), pixmap);
            pixmap.dispose();
        }
        painter.end();
        T found = read.apply(image, hintMeshRenderer);
        painter.dispose();
        image.dispose();
        hintMeshRenderer.hideHintMesh(true);
        for (TransparentWindow window : hintMeshRenderer.windows())
            window.disposeLater();
        return found;
    }

    /** The box of a grid without selection keys is its cell, however small. */
    @Test
    void aLabelWithoutKeysHasNoHeight() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        FontStyle fontStyle = fontStyle(FontStyle.defaultName, 10, FontWeight.NORMAL);
        QtHintFontStyle style = QtHintFont.qtHintFontStyle(
                new HintFontStyle(fontStyle, 0, fontStyle, fontStyle, fontStyle), null, 1, white);
        HintMeshRenderer.HintLabel hintLabel = HintMeshRenderer.HintLabel.of(List.of(),
                LabelCase.UPPERCASE, 7, 7, -1, style, 0, -1, FontVerticalAlignment.CAP_HEIGHT,
                false, 1);
        assertEquals(0, hintLabel.tightHintBoxHeight);
    }

    /** In pixels, from the box's left to the ink and from the ink to the box's right. */
    private static double[] horizontalGaps(Consumer<QPainter> paint, int boxWidth,
                                           int boxHeight, double qtScaleFactor) {
        int width = (int) Math.round(boxWidth * qtScaleFactor);
        int height = (int) Math.round(boxHeight * qtScaleFactor);
        QImage image = new QImage(width, height, QImage.Format.Format_ARGB32_Premultiplied);
        image.setDevicePixelRatio(qtScaleFactor);
        image.fill(0);
        QPainter painter = new QPainter(image);
        paint.accept(painter);
        painter.end();
        double left = -1, right = -1;
        for (int x = 0; x < width; x++) {
            int alpha = 0;
            for (int y = 0; y < height; y++)
                alpha = Math.max(alpha, image.pixel(x, y) >>> 24);
            if (alpha == 0)
                continue;
            if (left == -1)
                left = x + 1 - alpha / 255d;
            right = x + alpha / 255d;
        }
        painter.dispose();
        image.dispose();
        return new double[] {left, width - right};
    }

    /** In pixels, from the box's top to the ink and from the ink to the box's bottom. */
    private static double[] gaps(QtFontStyle style, int boxHeight, double baseline,
                                 double qtScaleFactor) {
        int width = (int) Math.ceil(style.metrics().maxWidth() * 2 * qtScaleFactor);
        int height = (int) Math.round(boxHeight * qtScaleFactor);
        QImage image = new QImage(width, height, QImage.Format.Format_ARGB32_Premultiplied);
        image.setDevicePixelRatio(qtScaleFactor);
        image.fill(0);
        QPainter painter = new QPainter(image);
        painter.setRenderHint(QPainter.RenderHint.Antialiasing, true);
        painter.setRenderHint(QPainter.RenderHint.TextAntialiasing, true);
        painter.setFont(style.font());
        painter.setPen(new QColor(255, 255, 255));
        painter.drawText(new QPointF(0, baseline), "EF");
        painter.end();
        double top = -1, bottom = -1;
        for (int y = 0; y < height; y++) {
            int alpha = 0;
            for (int x = 0; x < width; x++)
                alpha = Math.max(alpha, image.pixel(x, y) >>> 24);
            if (alpha == 0)
                continue;
            if (top == -1)
                top = y + 1 - alpha / 255d;
            bottom = y + alpha / 255d;
        }
        painter.dispose();
        image.dispose();
        return new double[] {top, height - bottom};
    }

    private static FontStyle fontStyle(String name, double size, FontWeight weight) {
        FontStyleBuilder builder = new FontStyleBuilder()
                .name(name)
                .weight(weight)
                .size(size)
                .color(Color.parse("#FFFFFF"))
                .opacity(1d)
                .outlineThickness(0d)
                .outlineColor(Color.parse("#000000"))
                .outlineOpacity(0d)
                .verticalAlignment(FontVerticalAlignment.CAP_HEIGHT);
        builder.shadow()
               .blurRadius(0d)
               .color(Color.parse("#000000"))
               .opacity(0d)
               .horizontalOffset(0d)
               .verticalOffset(0d)
               .stackCount(1);
        return builder.build();
    }

}
