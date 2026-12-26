package mousemaster.qt;

import io.qt.core.QRect;
import io.qt.gui.QImage;
import io.qt.gui.QPainter;
import io.qt.gui.QRegion;
import mousemaster.MousemasterApplication;
import mousemaster.QtManager;
import mousemaster.Rectangle;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.IntBinaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class PackedImageTest {

    private static final int background = 0xFF102030;

    private static boolean qtAvailable;

    @BeforeAll
    static void initializeQt() {
        MousemasterApplication.tempDirectory =
                System.getProperty("java.io.tmpdir") + "/mousemaster-packed-image-test";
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

    private static QImage image(int width, int height, IntBinaryOperator color) {
        QImage image = new QImage(width, height, QImage.Format.Format_ARGB32_Premultiplied);
        for (int y = 0; y < height; y++)
            for (int x = 0; x < width; x++)
                image.setPixel(x, y, color.applyAsInt(x, y));
        return image;
    }

    /** Boxes with a border and pixels of their own, as a grid has. */
    private static int gridColor(int x, int y) {
        if (x % 40 == 0 || y % 25 == 0)
            return 0xFFFFFFFF;
        if (x % 40 > 10 && x % 40 < 20 && y % 25 > 8 && y % 25 < 16)
            return 0xFF000000 | (x * 31 + y / 25 * 17 + x / 40 * y) % 251 * 0x010101;
        return 0xFF404040;
    }

    /** Images of 700 pixels a row, packed in bands of 93 rows. */
    private static void assertUnpacks(IntBinaryOperator color, int x, int y, Rectangle area) {
        PackedImage packedImage = PackedImage.pack(List.of(image(700, 130, color),
                image(700, 90, (column, row) -> color.applyAsInt(column, row + 130))));
        assertEquals(700, packedImage.width());
        assertEquals(220, packedImage.height());
        QImage target = image(800, 300, (column, row) -> background);
        packedImage.unpack(target, x, y, area);
        for (int row = 0; row < target.height(); row++)
            for (int column = 0; column < target.width(); column++) {
                boolean unpacked = area.contains(column, row) && column >= x &&
                                   column < x + 700 && row >= y && row < y + 220;
                assertEquals(unpacked ? color.applyAsInt(column - x, row - y) : background,
                        target.pixel(column, row), column + " " + row);
            }
    }

    @Test
    void aGridUnpacksToItsPixels() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        assertUnpacks(PackedImageTest::gridColor, 50, 40, new Rectangle(0, 0, 800, 300));
    }

    @Test
    void onlyTheAreaChanges() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        assertUnpacks(PackedImageTest::gridColor, 50, 40, new Rectangle(133, 121, 57, 71));
    }

    /** The image of a box that a crop shows starts above and left of the target. */
    @Test
    void anImageCanStartOutsideTheTarget() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        assertUnpacks(PackedImageTest::gridColor, -60, -110, new Rectangle(0, 0, 800, 300));
    }

    @Test
    void pixelsThatDoNotRepeatUnpackToThemselves() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        assertUnpacks((x, y) -> 0xFF000000 | (y * 700 + x) * 0x9E3779B1 >>> 8, 0, 0,
                new Rectangle(0, 0, 800, 300));
    }

    /** Paints as Qt does the image that was packed, in a target of 2 pixels for a point. */
    private static void assertPaintsAsQt(double devicePixelRatio, boolean replacesPixels) {
        QImage image = image(300, 200, PackedImageTest::gridColor);
        image.setDevicePixelRatio(devicePixelRatio);
        PackedImage packedImage = PackedImage.pack(List.of(image));
        QImage expected = image(800, 600, (x, y) -> 0), actual = image(800, 600, (x, y) -> 0);
        QRect rect = new QRect(5, 7, 90, 60);
        for (QImage target : List.of(expected, actual)) {
            target.setDevicePixelRatio(2);
            QPainter painter = new QPainter(target);
            painter.translate(30, 20);
            painter.setClipRect(rect);
            if (target == expected)
                painter.drawImage(0, 0, image);
            else {
                assertEquals(replacesPixels, packedImage.replacesPixels(painter));
                packedImage.paint(painter, new QRegion(new QRect(0, 0, 150, 40)), rect);
            }
            painter.end();
        }
        for (int y = 0; y < 600; y++)
            for (int x = 0; x < 800; x++) {
                boolean inRegion = !replacesPixels || y < 2 * (20 + 40);
                assertEquals(inRegion ? expected.pixel(x, y) : 0, actual.pixel(x, y), x + " " + y);
            }
    }

    @Test
    void anImageOfTwoPixelsForAPointReplacesThePixels() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        assertPaintsAsQt(2, true);
    }

    @Test
    void anImageOfAnotherRatioIsDrawn() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        assertPaintsAsQt(1, false);
    }

    @Test
    void anImageOfOneColorUnpacksToIt() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        assertUnpacks((x, y) -> 0, 10, 10, new Rectangle(0, 0, 800, 300));
    }

}
