package mousemaster.qt;

import io.qt.core.QRect;
import io.qt.gui.QBrush;
import io.qt.gui.QColor;
import io.qt.gui.QImage;
import io.qt.gui.QPainter;
import mousemaster.MousemasterApplication;
import mousemaster.screen.Rectangle;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The ported blur has to stay bit-exact with the one it replaces, or shadows change appearance.
 */
class QtDropShadowFilterTest {

    private static final int WIDTH = 220, HEIGHT = 160;

    /** The CRC-32 of what QGraphicsDropShadowEffect of Qt 6.8.2 draws from the same source, by
     *  radius, offset and color. */
    private static final long[] qtChecksums = {
            0x825C0782L, 0xEC2F8856L, 0x9D6D0B42L, 0xD297C007L, 0x9D6D0B42L, 0xD297C007L,
            0x23615BF4L, 0x225B17E2L, 0xF784229CL, 0xA8963E5CL, 0xB11043D2L, 0x28864956L,
            0xB11043D2L, 0x28864956L, 0x34CEFBD4L, 0x51B97D62L, 0x3E20D5C7L, 0xF61560E2L,
            0x5ADF6FF3L, 0xBB53DBAEL, 0x5ADF6FF3L, 0xBB53DBAEL, 0xB8B676EDL, 0x87C4577EL,
            0xE4083379L, 0xC3246F4FL, 0xF0B0406EL, 0x1B70D1D2L, 0x115034D5L, 0x7AE73B5BL,
            0xEBD76484L, 0x3C17AF36L, 0x82485108L, 0x2F93FB14L, 0x6E7E884FL, 0x0C04E23BL,
            0x7CF5C504L, 0x2DFC86A5L, 0x38EAE4A2L, 0xA270CFC3L, 0x100988FBL, 0x28FC464CL,
            0xC4950D4AL, 0x73BDFB8AL, 0x67937A0BL, 0x913041A6L, 0x113456CDL, 0x7C1381ABL,
    };

    private static boolean qtAvailable;

    @BeforeAll
    static void initializeQt() {
        MousemasterApplication.tempDirectory =
                System.getProperty("java.io.tmpdir") + "/mousemaster-shadow-test";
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

    @Test
    void portedShadowMatchesQtsOwn() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        // Radii either side of 4, where Qt halves the image before blurring; offsets whole,
        // fractional and negative; shadow colors opaque and translucent.
        double[] radii = {0.5, 2, 3.9, 4, 6, 12};
        double[][] offsets = {{0, 0}, {1, 1}, {0.5, 0.5}, {-2, 3}};
        QColor[] colors = {new QColor(0, 0, 0, 255), new QColor(200, 30, 30, 128)};
        List<String> mismatches = new ArrayList<>();
        int checksumIndex = 0;
        for (double radius : radii)
            for (double[] offset : offsets)
                for (QColor color : colors) {
                    CRC32 checksum = new CRC32();
                    checksum.update(render(source(0xFFFFFF), radius, offset[0], offset[1], color,
                            true));
                    if (checksum.getValue() != qtChecksums[checksumIndex++])
                        mismatches.add(String.format("radius=%s offset=(%s,%s) alpha=%d",
                                radius, offset[0], offset[1], color.alpha()));
                }
        assertTrue(mismatches.isEmpty(),
                "the ported blur no longer matches Qt's:\n" + String.join("\n", mismatches));
    }

    /** A shadow that is not alpha only blurs each channel of the source the way the alpha is
     *  blurred, as qt_blurImage does: each of its channels is the shadow of a source whose alpha
     *  is that channel. Compared where the source is transparent, where only the shadow is. */
    @Test
    void shadowNotAlphaOnlyBlursEachChannelAsTheAlpha() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        QImage colored = source(0xE62814, 0x1EC85A, 0x283CFA);
        byte[] coloredBytes = new byte[WIDTH * HEIGHT * 4];
        colored.bits().get(0, coloredBytes, 0, coloredBytes.length);
        List<String> mismatches = new ArrayList<>();
        for (double radius : new double[]{2, 6, 12})
            for (int alpha : new int[]{255, 128}) {
                QColor color = new QColor(255, 255, 255, alpha);
                byte[] shadow = render(colored, radius, 2, 3, color, false);
                for (int channel = 0; channel < 4; channel++) {
                    byte[] channelBytes = new byte[coloredBytes.length];
                    for (int i = 0; i < channelBytes.length; i++)
                        channelBytes[i] = coloredBytes[i / 4 * 4 + channel];
                    byte[] channelShadow = render(new QImage(channelBytes, WIDTH, HEIGHT,
                            QImage.Format.Format_ARGB32_Premultiplied), radius, 2, 3, color, true);
                    int differing = 0;
                    for (int i = 0; i < shadow.length; i += 4)
                        if (coloredBytes[i + 3] == 0 &&
                            shadow[i + channel] != channelShadow[i + 3])
                            differing++;
                    if (differing != 0)
                        mismatches.add(String.format("radius=%s alpha=%d channel=%d: %d differ",
                                radius, alpha, channel, differing));
                }
            }
        assertTrue(mismatches.isEmpty(), String.join("\n", mismatches));
    }

    /** The source over its shadow. Qt blurs the area that both cover. */
    private static byte[] render(QImage source, double radius, double xOffset, double yOffset,
                                 QColor color, boolean alphaOnly) {
        double left = Math.min(0, xOffset - radius), top = Math.min(0, yOffset - radius);
        Rectangle area = Rectangle.covering(left, top,
                Math.max(WIDTH, WIDTH + xOffset + radius) - left,
                Math.max(HEIGHT, HEIGHT + yOffset + radius) - top);
        QImage areaImage = new QImage(area.width(), area.height(),
                QImage.Format.Format_ARGB32_Premultiplied);
        areaImage.fill(0);
        QPainter areaPainter = new QPainter(areaImage);
        areaPainter.drawImage(-area.x(), -area.y(), source);
        areaPainter.end();
        areaPainter.dispose();
        QImage shadow = QtDropShadowFilter.shadows(List.of(areaImage), area.height(), xOffset,
                yOffset, radius, color, null, alphaOnly, false).getFirst();
        QImage result = new QImage(WIDTH, HEIGHT, QImage.Format.Format_ARGB32_Premultiplied);
        result.fill(0);
        QPainter painter = new QPainter(result);
        painter.drawImage(area.x(), area.y(), shadow);
        painter.drawImage(0, 0, source);
        painter.end();
        painter.dispose();
        shadow.dispose();
        byte[] bytes = new byte[WIDTH * HEIGHT * 4];
        result.bits().get(0, bytes, 0, bytes.length);
        result.dispose();
        return bytes;
    }

    /** Antialiased edges and partial alpha, which is where the two paths could disagree. Shapes
     *  rather than text, so the test does not depend on an installed font. */
    private static QImage source(int... rgbs) {
        QImage image = new QImage(WIDTH, HEIGHT, QImage.Format.Format_ARGB32_Premultiplied);
        QColor transparent = new QColor(0, 0, 0, 0);
        image.fill(transparent);
        transparent.dispose();
        QPainter painter = new QPainter(image);
        painter.setRenderHint(QPainter.RenderHint.Antialiasing, true);
        for (int i = 0; i < 6; i++) {
            int rgb = rgbs[i % rgbs.length];
            painter.setPen(new QColor(rgb >> 16, rgb >> 8 & 0xFF, rgb & 0xFF, 255));
            painter.setBrush(new QBrush(new QColor(rgb >> 16, rgb >> 8 & 0xFF, rgb & 0xFF,
                    40 + i * 43)));
            painter.drawEllipse(12 + i * 32, 20 + (i % 3) * 34, 26, 22);
        }
        painter.fillRect(new QRect(0, HEIGHT - 12, WIDTH, 6),
                new QBrush(new QColor(rgbs[0] >> 16, rgbs[0] >> 8 & 0xFF, rgbs[0] & 0xFF, 255)));
        painter.end();
        painter.dispose();
        return image;
    }
}
