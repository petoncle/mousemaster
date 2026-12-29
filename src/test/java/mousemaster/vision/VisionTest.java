package mousemaster.vision;

import mousemaster.ocr.OcrEngine;
import mousemaster.ocr.OcrUnit;
import mousemaster.ocr.RecognizedText;
import mousemaster.platform.DesktopCapture;
import mousemaster.platform.DesktopChanges;
import mousemaster.platform.Overlay;
import mousemaster.platform.UiAutomation.UiElement;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import org.junit.jupiter.api.Test;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

public class VisionTest {

    private static final int density = Vision.densities;
    private static final int defaultDensity = 6;

    private static final int width = 400, height = 300;

    private static final Rectangle screenRectangle = new Rectangle(0, 0, 1920, 1080);
    private static final Set<Screen> screens = Set.of(new Screen(screenRectangle, 96, 1));
    private static final List<Rectangle> textArea = List.of(new Rectangle(100, 100, 400, 300));
    /** A window with a popup that goes past its bottom right corner. */
    private static final List<Rectangle> windowAndPopup = List.of(
            new Rectangle(100, 100, 400, 300), new Rectangle(400, 300, 300, 200));

    private final DesktopChanges desktopChanges = new DesktopChanges();
    private byte[] screenPixels = {0};
    private int captureCount;
    private int detectionCount;
    private List<DesktopCapture> recognizedCaptures;

    private static BufferedImage screen(Color background) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D pen = pen(image);
        pen.setColor(background);
        pen.fillRect(0, 0, width, height);
        pen.dispose();
        return image;
    }

    private static Graphics2D pen(BufferedImage image) {
        Graphics2D pen = image.createGraphics();
        pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                RenderingHints.VALUE_ANTIALIAS_ON);
        pen.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        pen.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 16));
        return pen;
    }

    private static BufferedImage captured(BufferedImage drawn) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        image.getGraphics().drawImage(
                drawn.getScaledInstance(width, height, Image.SCALE_AREA_AVERAGING), 0, 0,
                null);
        return image;
    }

    private static List<UiElement> elements(BufferedImage image, int density) {
        return elements(image, 1, density);
    }

    private static List<UiElement> elements(BufferedImage image, int scale, int density) {
        return elements(image, scale, density, 0);
    }

    private static List<UiElement> elements(BufferedImage image, int scale, int density,
                                            double minSize) {
        byte[] rgb = new byte[width * height * 3];
        for (int y = 0, i = 0; y < height; y++)
            for (int x = 0; x < width; x++) {
                int pixel = image.getRGB(x, y);
                rgb[i++] = (byte) (pixel >> 16);
                rgb[i++] = (byte) (pixel >> 8);
                rgb[i++] = (byte) pixel;
            }
        return new Vision(null, null).findElements(
                new DesktopCapture(new Rectangle(0, 0, width * scale, height * scale), rgb,
                        width, height), scale, density, minSize);
    }

    private static long within(List<UiElement> elements, int x, int y, int right,
                               int bottom) {
        return elements.stream()
                       .filter(element -> element.centerX() >= x
                                          && element.centerX() <= right
                                          && element.centerY() >= y
                                          && element.centerY() <= bottom)
                       .count();
    }

    private Vision visionOfAWatchedScreen() {
        desktopChanges.watch(screenRectangle);
        return vision();
    }

    private Vision vision() {
        Overlay overlay = (Overlay) Proxy.newProxyInstance(Overlay.class.getClassLoader(),
                new Class<?>[] {Overlay.class}, (proxy, method, args) ->
                        switch (method.getName()) {
                            case "desktopChanges" -> desktopChanges;
                            case "startDesktopCapture" -> {
                                captureCount++;
                                yield CompletableFuture.completedFuture(new DesktopCapture(
                                        (Rectangle) args[0], screenPixels, (int) args[1],
                                        (int) args[2]));
                            }
                            default -> null;
                        });
        return new Vision(overlay, () -> (captures, language, engine) -> {
            detectionCount++;
            recognizedCaptures = captures;
            return new RecognizedText(List.of());
        });
    }

    @Test
    public void flatIconIsHintedOnceAtItsCentre() {
        BufferedImage image = screen(new Color(0x2E3035));
        Graphics2D pen = pen(image);
        pen.setColor(new Color(0x5865F2));
        pen.fillRoundRect(150, 100, 100, 100, 30, 30);
        pen.dispose();
        List<UiElement> elements = elements(image, density);
        assertEquals(1, elements.size(), "a flat icon is one thing to click");
        assertEquals(1, within(elements, 185, 135, 215, 165),
                "the hint belongs at the centre, not on the corners of the outline");
    }

    @Test
    public void elementIsItsInkWithoutTheEdgeAroundIt() {
        BufferedImage image = screen(Color.WHITE);
        Graphics2D pen = pen(image);
        pen.setColor(new Color(0x3C3C3C));
        pen.fillRect(100, 100, 40, 40);
        pen.dispose();
        for (int density : new int[] {defaultDensity, VisionTest.density})
            assertEquals(List.of(new Rectangle(100, 100, 40, 40)),
                    elements(image, density).stream().map(UiElement::rectangle).toList());
    }

    @Test
    public void colourThatKeepsTheBrightnessIsContent() {
        BufferedImage image = screen(new Color(0x767676));
        Graphics2D pen = pen(image);
        pen.setColor(new Color(0x0078D4));
        pen.fillRect(160, 130, 80, 40);
        pen.dispose();
        assertEquals(1, within(elements(image, density), 160, 130, 240, 170));
    }

    @Test
    public void borderedPanelSplitsIntoItsControls() {
        BufferedImage image = screen(Color.WHITE);
        Graphics2D pen = pen(image);
        pen.setColor(new Color(0x3A76D8));
        pen.setStroke(new BasicStroke(1));
        pen.drawRoundRect(40, 100, 320, 100, 8, 8);
        pen.setColor(new Color(0x333333));
        pen.drawString("Save", 80, 158);
        pen.drawString("Cancel", 180, 158);
        pen.drawString("Help", 290, 158);
        pen.dispose();
        List<UiElement> elements = elements(image, density);
        assertTrue(within(elements, 70, 140, 130, 170) >= 1, "Save");
        assertTrue(within(elements, 170, 140, 240, 170) >= 1, "Cancel");
        assertTrue(within(elements, 280, 140, 340, 170) >= 1, "Help");
    }

    @Test
    public void smallFilledButtonBesideTextIsHinted() {
        BufferedImage image = screen(Color.WHITE);
        Graphics2D pen = pen(image);
        pen.setColor(new Color(0xFF6766));
        pen.fillRoundRect(44, 100, 62, 15, 7, 7);
        pen.setColor(Color.WHITE);
        pen.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 10));
        pen.drawString("LEAVE", 54, 111);
        pen.setColor(new Color(0x333333));
        pen.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 15));
        pen.drawString("Show my flair on this subreddit", 44, 130);
        pen.dispose();
        assertTrue(within(elements(image, density), 44, 96, 106, 120) >= 1);
    }

    @Test
    public void textIsNotOneHintPerGlyph() {
        BufferedImage image = screen(Color.WHITE);
        Graphics2D pen = pen(image);
        pen.setColor(new Color(0x222222));
        pen.drawString("The quick brown fox", 40, 80);
        pen.drawString("jumps over the lazy dog", 40, 140);
        pen.drawString("Pack my box with jugs", 40, 200);
        pen.dispose();
        List<UiElement> elements = elements(image, density);
        assertTrue(within(elements, 40, 60, 360, 85) >= 1, "first line");
        assertTrue(within(elements, 40, 120, 360, 145) >= 1, "second line");
        assertTrue(within(elements, 40, 180, 360, 205) >= 1, "third line");
        assertTrue(elements.size() <= 30,
                "three lines of text, not sixty glyphs: " + elements.size());
    }

    @Test
    public void frameOnePixelWideIsScannedAtEveryDensity() {
        for (int density = 1; density <= Vision.densities; density++) {
            int scanned = density;
            assertDoesNotThrow(() -> new Vision(null, null).findElements(
                    new DesktopCapture(new Rectangle(0, 0, 1, 5), new byte[15], 1, 5), 1,
                    scanned, 0), "density " + scanned);
        }
    }

    @Test
    public void linkInASentenceIsHintedApart() {
        BufferedImage image = screen(Color.WHITE);
        Graphics2D pen = pen(image);
        FontMetrics metrics = pen.getFontMetrics();
        int linkX = 40 + metrics.stringWidth("Before you start, read the ");
        int linkRight = linkX + metrics.stringWidth("guide");
        pen.setColor(new Color(0x202122));
        pen.drawString("Before you start, read the ", 40, 150);
        pen.setColor(new Color(0x3366CC));
        pen.drawString("guide", linkX, 150);
        pen.dispose();
        assertEquals(1,
                within(elements(image, defaultDensity), linkX, 130, linkRight, 160));
    }

    @Test
    public void lineOnTheEdgeOfTheScreenIsScannedAtEveryDensity() {
        BufferedImage image = screen(Color.WHITE);
        Graphics2D pen = pen(image);
        pen.setColor(new Color(0x333333));
        pen.drawLine(0, 100, 0, 200);
        pen.drawLine(width - 1, 100, width - 1, 200);
        pen.dispose();
        for (int density = 1; density <= Vision.densities; density++) {
            int scanned = density;
            assertDoesNotThrow(() -> elements(image, scanned), "density " + scanned);
        }
    }

    @Test
    public void firstDensityHintsAFaintButtonButNotTheTextBesideIt() {
        BufferedImage image = screen(Color.BLACK);
        Graphics2D pen = pen(image);
        pen.setColor(new Color(0x0E100E));
        pen.drawRoundRect(40, 100, 90, 32, 12, 12);
        pen.setColor(new Color(0xF0F6FC));
        pen.drawString("Sign in", 60, 122);
        pen.drawString("Assigned to me", 180, 122);
        pen.dispose();
        List<UiElement> elements = elements(image, 1);
        assertEquals(1, within(elements, 40, 100, 130, 132), "the button");
        assertEquals(0, within(elements, 180, 100, 360, 132), "the text");
    }

    @Test
    public void capturedWordAloneIsLeftOutAtTheFirstDensity() {
        BufferedImage drawn = new BufferedImage(3 * width, 3 * height,
                BufferedImage.TYPE_INT_RGB);
        Graphics2D pen = pen(drawn);
        pen.setColor(new Color(0xF6F6EF));
        pen.fillRect(0, 0, 3 * width, 3 * height);
        pen.setColor(new Color(0x828282));
        pen.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 39));
        pen.drawString("past", 300, 450);
        pen.dispose();
        assertEquals(0, elements(captured(drawn), 3, 1).size());
    }

    @Test
    public void faintCardOutlineIsNotHintedAtAnyDensity() {
        BufferedImage drawn = new BufferedImage(3 * width, 3 * height,
                BufferedImage.TYPE_INT_RGB);
        Graphics2D pen = pen(drawn);
        pen.setColor(new Color(0x0D1117));
        pen.fillRect(0, 0, 3 * width, 3 * height);
        pen.setColor(new Color(0x3D444D));
        pen.fillRoundRect(120, 300, 960, 186, 36, 36);
        pen.setColor(new Color(0x0D1117));
        pen.fillRoundRect(123, 303, 954, 180, 30, 30);
        pen.setColor(new Color(0xF0F6FC));
        pen.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 48));
        pen.drawString("Native dialogs on Windows", 180, 384);
        pen.dispose();
        BufferedImage image = captured(drawn);
        for (int density = 1; density <= Vision.densities; density++) {
            List<UiElement> elements = elements(image, 3, density);
            assertEquals(0, within(elements, 114, 294, 129, 492)
                            + within(elements, 1071, 294, 1086, 492)
                            + within(elements, 114, 294, 1086, 309)
                            + within(elements, 114, 477, 1086, 492),
                    "density " + density);
        }
    }

    @Test
    public void darkThemeOutlineIsInk() {
        BufferedImage image = screen(new Color(0x17191A));
        Graphics2D pen = pen(image);
        pen.setColor(new Color(0x3E3E3F));
        pen.setStroke(new BasicStroke(2));
        pen.drawRoundRect(193, 143, 14, 14, 4, 4);
        pen.dispose();
        assertEquals(1, within(elements(image, density), 190, 140, 210, 160));
    }

    @Test
    public void rowMenuOfThreeDotsIsHinted() {
        BufferedImage image = screen(Color.WHITE);
        Graphics2D pen = pen(image);
        pen.setColor(new Color(0x333333));
        for (int dot = 0; dot < 3; dot++)
            pen.fillOval(190 + dot * 4, 150, 2, 2);
        pen.dispose();
        assertEquals(1, within(elements(image, defaultDensity), 185, 140, 210, 160));
    }

    @Test
    public void menuOfThreeLinesIsHinted() {
        BufferedImage image = screen(new Color(0x181818));
        Graphics2D pen = pen(image);
        pen.setColor(new Color(0xCCCCCC));
        for (int line = 0; line < 3; line++)
            pen.fillRect(190, 150 + line * 4, 16, 1);
        pen.dispose();
        assertEquals(1, within(elements(image, density), 185, 145, 210, 165));
    }

    @Test
    public void greyTextBesideBlackIsHintedApart() {
        BufferedImage image = screen(new Color(0xF6F6EF));
        Graphics2D pen = pen(image);
        FontMetrics metrics = pen.getFontMetrics();
        int domainX = 40 + metrics.stringWidth("Black hole singularity ");
        int domainRight = domainX + metrics.stringWidth("(arxiv.org)");
        pen.setColor(Color.BLACK);
        pen.drawString("Black hole singularity ", 40, 150);
        pen.setColor(new Color(0x828282));
        pen.drawString("(arxiv.org)", domainX, 150);
        pen.dispose();
        assertEquals(1,
                within(elements(image, defaultDensity), domainX, 130, domainRight, 160));
    }

    @Test
    public void subpixelTextIsNotCutInsideAWord() {
        BufferedImage image = screen(new Color(0x0D1117));
        Graphics2D pen = pen(image);
        pen.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
        pen.setFont(new Font("Segoe UI", Font.PLAIN, 16));
        pen.setColor(new Color(0x9198A1));
        FontMetrics metrics = pen.getFontMetrics();
        String text = "and a collaborative community";
        pen.drawString(text, 40, 150);
        pen.dispose();
        List<UiElement> elements = elements(image, defaultDensity);
        int x = 40;
        for (String word : text.split(" ")) {
            int right = x + metrics.stringWidth(word);
            assertTrue(within(elements, x, 130, right, 160) <= 1, word);
            x = right + metrics.stringWidth(" ");
        }
    }

    @Test
    public void barThinnerThanTheMinSizeIsNotHinted() {
        BufferedImage drawn = new BufferedImage(3 * width, 3 * height,
                BufferedImage.TYPE_INT_RGB);
        Graphics2D pen = pen(drawn);
        pen.setColor(new Color(0x202020));
        pen.fillRect(0, 0, 3 * width, 3 * height);
        pen.setColor(new Color(0xCCCCCC));
        pen.fillRect(12, 300, 6, 75);
        pen.setColor(new Color(0x0078D4));
        pen.fillRoundRect(33, 300, 72, 72, 12, 12);
        pen.dispose();
        BufferedImage image = captured(drawn);
        assertEquals(1, within(elements(image, 3, defaultDensity), 0, 290, 30, 385),
                "the bar without a min size");
        List<UiElement> elements = elements(image, 3, defaultDensity, 6);
        assertEquals(0, within(elements, 0, 290, 30, 385), "the bar");
        assertEquals(1, within(elements, 33, 300, 105, 372), "the icon");
    }

    @Test
    public void iconsBesideAWindowBorderAreHintedApart() {
        BufferedImage image = screen(new Color(0x242225));
        Graphics2D pen = pen(image);
        pen.setColor(new Color(0x1A1A1A));
        pen.fillRect(0, 0, 48, height);
        pen.setColor(new Color(0x757575));
        pen.fillRect(48, 0, 1, height);
        int[] colors = {0xDC3C32, 0x2F7BDB, 0x3BB35C, 0xF0B32F, 0x9550C8};
        for (int icon = 0; icon < colors.length; icon++) {
            pen.setColor(new Color(colors[icon]));
            pen.fillRect(8, 20 + 50 * icon, 32, 32);
        }
        pen.dispose();
        for (int density = 1; density <= Vision.densities; density++) {
            List<UiElement> elements = elements(image, density);
            for (int icon = 0; icon < colors.length; icon++)
                assertEquals(1, within(elements, 8, 20 + 50 * icon, 40, 52 + 50 * icon),
                        "density " + density + ", icon " + icon);
            assertEquals(0, within(elements, 44, 0, 52, height),
                    "density " + density + ", the border");
        }
    }

    @Test
    public void iconOnAGrainyGradientBarIsHintedOnce() {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Random grain = new Random(0);
        for (int y = 0; y < height; y++)
            for (int x = 0; x < width; x++)
                image.setRGB(x, y, new Color(40 + x / 8 + grain.nextInt(7),
                        50 + y / 4 + grain.nextInt(7), 60 + grain.nextInt(7)).getRGB());
        Graphics2D pen = pen(image);
        pen.setColor(new Color(0x5865F2));
        pen.fillRoundRect(180, 130, 40, 40, 12, 12);
        pen.dispose();
        for (int density = 1; density <= Vision.densities; density++) {
            List<UiElement> elements = elements(image, density);
            assertEquals(1, elements.size(), "density " + density);
            assertEquals(1, within(elements, 180, 130, 220, 170), "density " + density);
        }
    }

    @Test
    public void aScanOfAnAreaThatDidNotChangeTakesTheTextOfTheLastScan() throws Exception {
        Vision vision = visionOfAWatchedScreen();
        vision.startReadText(screens, textArea, OcrUnit.WORD, null, OcrEngine.ACCURATE).get();
        vision.startReadText(screens, textArea, OcrUnit.WORD, null, OcrEngine.ACCURATE).get();
        assertEquals(1, captureCount);
        assertEquals(1, detectionCount);
    }

    @Test
    public void aScanOfAnAreaThatChangedReadsItAgain() throws Exception {
        Vision vision = visionOfAWatchedScreen();
        vision.startReadText(screens, textArea, OcrUnit.WORD, null, OcrEngine.ACCURATE).get();
        desktopChanges.add(List.of(new Rectangle(450, 350, 100, 100)));
        screenPixels = new byte[] {1};
        vision.startReadText(screens, textArea, OcrUnit.WORD, null, OcrEngine.ACCURATE).get();
        assertEquals(2, captureCount);
        assertEquals(2, detectionCount);
    }

    @Test
    public void aScanOfAnAreaThatChangedBackToItsPixelsTakesTheTextOfTheLastScan()
            throws Exception {
        Vision vision = visionOfAWatchedScreen();
        vision.startReadText(screens, textArea, OcrUnit.WORD, null, OcrEngine.ACCURATE).get();
        desktopChanges.add(List.of(new Rectangle(450, 350, 100, 100)));
        vision.startReadText(screens, textArea, OcrUnit.WORD, null, OcrEngine.ACCURATE).get();
        assertEquals(2, captureCount);
        assertEquals(1, detectionCount);
    }

    @Test
    public void aScanOfAnAreaAfterAChangeOutsideItTakesTheTextOfTheLastScan() throws Exception {
        Vision vision = visionOfAWatchedScreen();
        vision.startReadText(screens, textArea, OcrUnit.WORD, null, OcrEngine.ACCURATE).get();
        desktopChanges.add(List.of(new Rectangle(1800, 1040, 120, 40)));
        vision.startReadText(screens, textArea, OcrUnit.WORD, null, OcrEngine.ACCURATE).get();
        assertEquals(1, captureCount);
    }

    @Test
    public void aScanOfAnAreaOnAScreenThatNoStreamWatchesCapturesItAgain() throws Exception {
        Vision vision = visionOfAWatchedScreen();
        Set<Screen> twoScreens = Set.of(new Screen(screenRectangle, 96, 1),
                new Screen(new Rectangle(1920, 0, 1920, 1080), 96, 1));
        List<Rectangle> area = List.of(new Rectangle(1800, 100, 400, 300));
        vision.startReadText(twoScreens, area, OcrUnit.WORD, null, OcrEngine.ACCURATE).get();
        vision.startReadText(twoScreens, area, OcrUnit.WORD, null, OcrEngine.ACCURATE).get();
        assertEquals(4, captureCount);
    }

    @Test
    public void aSecondWatchOfTheScreenKeepsTheTextOfTheLastScan() throws Exception {
        Vision vision = visionOfAWatchedScreen();
        vision.startReadText(screens, textArea, OcrUnit.WORD, null, OcrEngine.ACCURATE).get();
        desktopChanges.watch(screenRectangle);
        vision.startReadText(screens, textArea, OcrUnit.WORD, null, OcrEngine.ACCURATE).get();
        assertEquals(1, captureCount);
    }

    @Test
    public void aScanBeforeTheWatchGivesNoTextWithoutACapture() throws Exception {
        Vision vision = vision();
        vision.startReadText(screens, textArea, OcrUnit.WORD, null, OcrEngine.ACCURATE).get();
        desktopChanges.watch(screenRectangle);
        vision.startReadText(screens, textArea, OcrUnit.WORD, null, OcrEngine.ACCURATE).get();
        assertEquals(2, captureCount);
    }

    @Test
    public void aScanWithAnotherEngineReadsTheAreaAgain() throws Exception {
        Vision vision = visionOfAWatchedScreen();
        vision.startReadText(screens, textArea, OcrUnit.WORD, null, OcrEngine.ACCURATE).get();
        vision.startReadText(screens, textArea, OcrUnit.WORD, null, OcrEngine.FAST).get();
        assertEquals(2, captureCount);
        assertEquals(2, detectionCount);
    }

    @Test
    public void aScanOfAWindowAndItsPopupAfterAChangeAroundThemTakesTheTextOfTheLastScan()
            throws Exception {
        Vision vision = visionOfAWatchedScreen();
        screenPixels = new byte[600 * 400 * DesktopCapture.bytesPerPixel];
        vision.startReadText(screens, windowAndPopup, OcrUnit.WORD, null, OcrEngine.ACCURATE)
              .get();
        desktopChanges.add(List.of(new Rectangle(150, 450, 50, 30)));
        vision.startReadText(screens, windowAndPopup, OcrUnit.WORD, null, OcrEngine.ACCURATE)
              .get();
        assertEquals(1, captureCount);
    }

    @Test
    public void aScanAfterAPopupClosesInTheSameCaptureReadsTheRectanglesAgain()
            throws Exception {
        Vision vision = visionOfAWatchedScreen();
        screenPixels = new byte[600 * 400 * DesktopCapture.bytesPerPixel];
        Rectangle closingPopup = new Rectangle(150, 420, 100, 50);
        List<Rectangle> withClosingPopup = List.of(windowAndPopup.get(0),
                windowAndPopup.get(1), closingPopup);
        vision.startReadText(screens, withClosingPopup, OcrUnit.WORD, null,
                OcrEngine.ACCURATE).get();
        desktopChanges.add(List.of(closingPopup));
        vision.startReadText(screens, windowAndPopup, OcrUnit.WORD, null, OcrEngine.ACCURATE)
              .get();
        assertEquals(2, detectionCount);
    }

    @Test
    public void theTextRecognizerSeesBlackAroundAWindowAndItsPopup() throws Exception {
        Vision vision = visionOfAWatchedScreen();
        screenPixels = new byte[600 * 400 * DesktopCapture.bytesPerPixel];
        Arrays.fill(screenPixels, (byte) 7);
        vision.startReadText(screens, windowAndPopup, OcrUnit.WORD, null, OcrEngine.ACCURATE)
              .get();
        DesktopCapture capture = recognizedCaptures.getFirst();
        assertEquals(new Rectangle(100, 100, 600, 400), capture.rectangle());
        // The window, the popup, then the corner that neither covers.
        assertEquals(7, capture.scaledRgb()[(50 * 600 + 50) * DesktopCapture.bytesPerPixel]);
        assertEquals(7, capture.scaledRgb()[(350 * 600 + 550) * DesktopCapture.bytesPerPixel]);
        assertEquals(0, capture.scaledRgb()[(350 * 600 + 50) * DesktopCapture.bytesPerPixel]);
    }

    @Test
    public void theElementsOfAWindowAndItsPopupLeaveOutTheElementsAroundThem()
            throws Exception {
        BufferedImage image = new BufferedImage(600, 400, BufferedImage.TYPE_INT_RGB);
        Graphics2D pen = pen(image);
        pen.setColor(new Color(0x2E3035));
        pen.fillRect(0, 0, 600, 400);
        pen.setColor(new Color(0x5865F2));
        // An icon in the window, then one in the corner that neither covers.
        pen.fillRoundRect(80, 80, 40, 40, 12, 12);
        pen.fillRoundRect(80, 330, 40, 40, 12, 12);
        pen.dispose();
        screenPixels = new byte[600 * 400 * DesktopCapture.bytesPerPixel];
        for (int y = 0, i = 0; y < 400; y++)
            for (int x = 0; x < 600; x++) {
                int pixel = image.getRGB(x, y);
                screenPixels[i++] = (byte) (pixel >> 16);
                screenPixels[i++] = (byte) (pixel >> 8);
                screenPixels[i++] = (byte) pixel;
            }
        List<UiElement> elements = vision().startFindElements(screens, windowAndPopup,
                defaultDensity, 0).get();
        assertEquals(1, elements.size());
        assertEquals(1, within(elements, 190, 190, 210, 210));
    }

    @Test
    public void aScanTakesTheTextOfTheBackgroundScan() throws Exception {
        Vision vision = visionOfAWatchedScreen();
        vision.startBackgroundScan(screens, textArea, null, OcrEngine.ACCURATE);
        assertEquals(1, captureCount);
        vision.startReadText(screens, textArea, OcrUnit.WORD, null, OcrEngine.ACCURATE).get();
        assertEquals(1, captureCount);
        assertEquals(1, detectionCount);
    }
}
