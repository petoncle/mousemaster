package mousemaster.platform;

import mousemaster.HintMeshType.OcrEngine;
import mousemaster.MousemasterApplication;
import mousemaster.Point;
import mousemaster.RecognizedText;
import mousemaster.Rectangle;
import mousemaster.TextBlock;
import mousemaster.platform.TextRecognizer.Word;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class OnnxTextRecognizerTest {

    private static final Path visionDirectory = Path.of("src/test/resources/vision");

    private final TextRecognizer recognizer =
            new OnnxTextRecognizer(MousemasterApplication::resourceStream);

    @Test
    void eachEngineGivesAWordItsBoxInDesktopCoordinates() throws IOException {
        for (OcrEngine engine : OcrEngine.values())
            assertTrue(recognizer.recognize(
                                       List.of(capture(visionDirectory.resolve("hn.png"), 2)),
                                       null, engine)
                               .blocks()
                               .stream()
                               .flatMap(block -> block.lines().stream())
                               .flatMap(List::stream)
                               .anyMatch(word -> word.text().equals("News") &&
                                                 word.rectangle().contains(624, 61)),
                       engine.name());
    }

    /** The rectangle of a line grows around its text and stops at the edges of the capture. The
     *  bottom edge of this page goes through its last line. */
    @Test
    void eachWordIsInsideItsCapture() throws IOException {
        DesktopCapture capture = capture(visionDirectory.resolve("github.png"), 2);
        for (TextBlock block :
                recognizer.recognize(List.of(capture), null, OcrEngine.ACCURATE).blocks())
            for (List<Word> line : block.lines())
                for (Word word : line)
                    assertEquals(word.rectangle(), word.rectangle().intersection(capture.rectangle()));
    }

    /** The words of a line are in their order on the screen, from the left. */
    @Test
    void eachLineIsReadInItsScript() throws IOException {
        List<String> lines = new ArrayList<>();
        for (TextBlock block : recognizer.recognize(
                List.of(capture(visionDirectory.resolve("scripts.png"), 2)), null,
                OcrEngine.ACCURATE).blocks())
            for (List<Word> line : block.lines())
                lines.add(String.join(" ", line.stream().map(Word::text).toList()));
        assertEquals(List.of("The quick brown fox jumps over the lazy dog.",
                "我们今天去公园散步，天气很好。", "東京は日本の首都です。ひらがなとカタカナ。",
                "오늘은 날씨가 정말 좋습니다.", "Съешь же ещё этих мягких французских булок.",
                "البسيط الاختبار هذا في بكم مرحبا", "total = sum(a, b) + foo_bar.baz();"), lines);
    }

    private List<String> words(String page, OcrEngine engine) throws IOException {
        return recognizer.recognize(List.of(capture(visionDirectory.resolve(page + ".png"), 1)),
                                 null, engine)
                         .blocks()
                         .stream()
                         .flatMap(block -> block.lines().stream())
                         .flatMap(List::stream)
                         .map(Word::text)
                         .toList();
    }

    @Test
    void aCodeNameKeepsItsCapitalI() throws IOException {
        for (OcrEngine engine : OcrEngine.values())
            assertTrue(words("code-light-150", engine).contains("lastIndex(List<String>"),
                    engine.name());
    }

    /** The font of the page draws I and l the same. */
    @Test
    void theCharactersAroundAnIOrAnLTellThemApart() throws IOException {
        for (OcrEngine engine : OcrEngine.values())
            assertTrue(words("ui-light-200", engine).containsAll(List.of("All", "I've")),
                    engine.name());
    }

    /** The text recognition model reads the first letter of Ім’я as the Latin I. */
    @Test
    void aCyrillicWordKeepsItsCyrillicI() throws IOException {
        assertTrue(words("ukrainian", OcrEngine.ACCURATE).contains("Ім’я"));
    }

    /** The data-block elements of blocks.html, in their order. */
    private static List<Rectangle> htmlBlocks() throws IOException {
        List<Rectangle> htmlBlocks = new ArrayList<>();
        for (String row : Files.readAllLines(
                visionDirectory.resolve("blocks-blocks.tsv"))) {
            String[] parts = row.split("\t");
            int x = Integer.parseInt(parts[0]), y = Integer.parseInt(parts[1]);
            htmlBlocks.add(new Rectangle(x, y, Integer.parseInt(parts[2]) - x,
                    Integer.parseInt(parts[3]) - y));
        }
        return htmlBlocks;
    }

    @Test
    void theBlocksOfAPageAreItsHtmlBlocksInOrder() throws IOException {
        List<Rectangle> htmlBlocks = htmlBlocks();
        List<Set<Integer>> htmlBlockIndexesOfBlocks = new ArrayList<>();
        for (TextBlock block : recognizer.recognize(
                List.of(capture(visionDirectory.resolve("blocks.png"), 2)), null,
                OcrEngine.ACCURATE).blocks()) {
            Set<Integer> htmlBlockIndexes = new TreeSet<>();
            for (List<Word> line : block.lines())
                for (Word word : line)
                    for (int htmlBlockIndex = 0; htmlBlockIndex < htmlBlocks.size();
                         htmlBlockIndex++)
                        if (htmlBlocks.get(htmlBlockIndex).contains(
                                word.rectangle().center().x(), word.rectangle().center().y()))
                            htmlBlockIndexes.add(htmlBlockIndex);
            if (!htmlBlockIndexes.isEmpty())
                htmlBlockIndexesOfBlocks.add(htmlBlockIndexes);
        }
        assertEquals(IntStream.range(0, htmlBlocks.size()).mapToObj(Set::of).toList(),
                htmlBlockIndexesOfBlocks);
    }

    @Test
    void fewerThan2PercentOfTheCharacterCentersOfThePagesAreOutsideTheirCharacter()
            throws IOException {
        int characterCount = 0, offCharacterCount = 0;
        for (String page : List.of("characters", "blocks")) {
            List<String[]> pageCharacters = Files.readAllLines(
                    visionDirectory.resolve(page + "-characters.tsv")).stream()
                                                 .map(row -> row.split("\t", -1))
                                                 .toList();
            DesktopCapture capture = capture(visionDirectory.resolve(page + ".png"), 2);
            for (TextBlock block :
                    recognizer.recognize(List.of(capture), null, OcrEngine.ACCURATE).blocks()) {
                for (List<Word> line : block.lines()) {
                    for (Word word : line) {
                        List<String[]> wordCharacters = new ArrayList<>();
                        for (String[] pageCharacter : pageCharacters)
                            if (word.rectangle().contains(
                                    (Integer.parseInt(pageCharacter[0]) +
                                     Integer.parseInt(pageCharacter[2])) / 2.0,
                                    (Integer.parseInt(pageCharacter[1]) +
                                     Integer.parseInt(pageCharacter[3])) / 2.0))
                                wordCharacters.add(pageCharacter);
                        wordCharacters.sort(
                                Comparator.comparingInt(wordCharacter -> Integer.parseInt(
                                        wordCharacter[0])));
                        if (!word.text().equals(String.join("", wordCharacters.stream()
                                .map(wordCharacter -> wordCharacter[4]).toList())) ||
                            wordCharacters.size() != word.characterRectangles().size())
                            continue;
                        for (int characterIndex = 0; characterIndex < wordCharacters.size();
                             characterIndex++) {
                            double centerX = word.characterRectangles()
                                                 .get(characterIndex).center().x();
                            String[] wordCharacter = wordCharacters.get(characterIndex);
                            characterCount++;
                            if (centerX < Integer.parseInt(wordCharacter[0]) ||
                                centerX >= Integer.parseInt(wordCharacter[2]))
                                offCharacterCount++;
                        }
                    }
                }
            }
        }
        assertTrue(offCharacterCount * 50 < characterCount,
                offCharacterCount + " of " + characterCount);
    }

    /** Scaled down as Vision does: by 2 for a screen at 300%, not for a screen at 100%. */
    static DesktopCapture capture(Path file, int downscale) throws IOException {
        BufferedImage source = ImageIO.read(file.toFile());
        int width = source.getWidth() / downscale, height = source.getHeight() / downscale;
        BufferedImage scaled = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        scaled.getGraphics().drawImage(
                source.getScaledInstance(width, height, Image.SCALE_AREA_AVERAGING), 0, 0, null);
        byte[] rgb = new byte[width * height * 3];
        for (int y = 0, i = 0; y < height; y++)
            for (int x = 0; x < width; x++) {
                int pixel = scaled.getRGB(x, y);
                rgb[i++] = (byte) (pixel >> 16);
                rgb[i++] = (byte) (pixel >> 8);
                rgb[i++] = (byte) pixel;
            }
        return new DesktopCapture(new Rectangle(0, 0, source.getWidth(), source.getHeight()),
                rgb, width, height);
    }

}
