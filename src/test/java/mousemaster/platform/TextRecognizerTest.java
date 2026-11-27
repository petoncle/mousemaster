package mousemaster.platform;

import mousemaster.Os;
import mousemaster.Point;
import mousemaster.RecognizedText;
import mousemaster.Rectangle;
import mousemaster.TextContainer;
import mousemaster.platform.TextRecognizer.Word;
import mousemaster.platform.macos.MacosTextRecognizer;
import mousemaster.platform.windows.WindowsTextRecognizer;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** The text recognizer of the OS on the corpus. */
class TextRecognizerTest {

    private final TextRecognizer recognizer =
            Os.macos ? new MacosTextRecognizer() : new WindowsTextRecognizer();

    @Test
    void aWordHasItsBoxInDesktopCoordinates() throws IOException {
        List<Word> firstLine = recognizer.recognize(List.of(capture("hn.png", 2)), null)
                                         .containers().getFirst().lines().getFirst();
        assertTrue(firstLine.stream().anyMatch(word -> word.text().equals("News") &&
                                                       word.rectangle().contains(624, 61)));
    }

    @Test
    void aLanguageThatIsNotTheFirstOfTheProfileReads() throws IOException {
        assertFalse(recognizer.recognize(List.of(capture("hn.png", 2)),
                        Locale.forLanguageTag("fr-FR"))
                .containers().isEmpty());
    }

    @Test
    void aLanguageWithNoOpticalCharacterRecognitionReadsNothing() throws IOException {
        assumeFalse(Os.macos, "Apple Vision reads Japanese");
        assertEquals(List.of(),
                recognizer.recognize(List.of(capture("hn.png", 2)), Locale.JAPANESE).containers());
    }

    /** Apple Vision puts the title of this window half a pixel above the capture. */
    @Test
    void eachWordIsInsideItsCapture() throws IOException {
        DesktopCapture capture = capture("textedit.png", 1);
        for (TextContainer container : recognizer.recognize(List.of(capture), null).containers())
            for (List<Word> line : container.lines())
                for (Word word : line)
                    assertEquals(word.rectangle(), word.rectangle().intersection(capture.rectangle()));
    }

    /** The words of a line are in their order on the screen, from the left. */
    @Test
    void appleVisionReadsEachLineInItsScript() throws IOException {
        assumeTrue(Os.macos);
        List<String> lines = new ArrayList<>();
        for (TextContainer container : recognizer.recognize(
                List.of(capture("scripts.png", 2)), null).containers())
            for (List<Word> line : container.lines())
                lines.add(String.join(" ", line.stream().map(Word::text).toList()));
        assertEquals(List.of("The quick brown fox jumps over the lazy dog.",
                "我们今天去公园散步，天气很好。", "東京は日本の首都です。ひらがなとカタカナ。",
                "오늘은 날씨가 정말 좋습니다.", "Съешь же ещё этих мягких французских булок.",
                "البسيط الاختبار هذا في بكم مرحبا", "total = sum(a, b) + foo_bar.baz();"), lines);
    }

    /** The data-container elements of containers.html, in their order. */
    private static List<Rectangle> blocks() throws IOException {
        List<Rectangle> blocks = new ArrayList<>();
        for (String row : Files.readAllLines(
                Path.of("src/test/resources/vision/containers-containers.tsv"))) {
            String[] parts = row.split("\t");
            int x = Integer.parseInt(parts[0]), y = Integer.parseInt(parts[1]);
            blocks.add(new Rectangle(x, y, Integer.parseInt(parts[2]) - x,
                    Integer.parseInt(parts[3]) - y));
        }
        return blocks;
    }

    @Test
    void theContainersOfAPageAreItsBlocksInOrder() throws IOException {
        assumeFalse(Os.macos, "Apple Vision does not read the column of line numbers");
        List<Rectangle> blocks = blocks();
        List<Set<Integer>> blockIndexesOfContainers = new ArrayList<>();
        for (TextContainer container : recognizer.recognize(
                List.of(capture("containers.png", 2)), null).containers()) {
            Set<Integer> blockIndexes = new TreeSet<>();
            for (List<Word> line : container.lines())
                for (Word word : line)
                    for (int blockIndex = 0; blockIndex < blocks.size(); blockIndex++)
                        if (blocks.get(blockIndex).contains(word.rectangle().center().x(),
                                word.rectangle().center().y()))
                            blockIndexes.add(blockIndex);
            if (!blockIndexes.isEmpty())
                blockIndexesOfContainers.add(blockIndexes);
        }
        assertEquals(IntStream.range(0, blocks.size()).mapToObj(Set::of).toList(),
                blockIndexesOfContainers);
    }

    /**
     * The region of each block, drawn by hand: the bar at the top for its two blocks, the region
     * under the bar for the side bar, the article, the listing of the article, the column of the
     * cards, and the settings.
     */
    @Test
    void theRegionOfEachContainerOfAPageIsTheGroupOfBlocksAroundIt() throws IOException {
        assumeFalse(Os.macos, "Apple Vision does not read the column of line numbers");
        List<Rectangle> blocks = blocks();
        Set<Integer> bar = Set.of(0, 1), underTheBar = Set.of(2, 3, 4, 5, 6, 7, 8, 9, 10),
                article = Set.of(3, 4, 5), listing = Set.of(4, 5),
                cards = Set.of(6, 7, 8, 9, 10), settings = Set.of(8, 9, 10);
        List<TextContainer> containers =
                recognizer.recognize(List.of(capture("containers.png", 2)), null).containers();
        RecognizedText text = new RecognizedText(containers);
        List<Point> firstWordCenters = containers.stream()
                .map(container -> container.lines().getFirst().getFirst().rectangle().center())
                .toList();
        List<Set<Integer>> regionBlockIndexes = new ArrayList<>();
        for (Point firstWordCenter : firstWordCenters) {
            Rectangle region = text.regionRectangle(firstWordCenter);
            regionBlockIndexes.add(IntStream.range(0, blocks.size())
                    .filter(blockIndex -> firstWordCenters.stream().anyMatch(center ->
                            region.contains(center.x(), center.y()) &&
                            blocks.get(blockIndex).contains(center.x(), center.y())))
                    .boxed().collect(Collectors.toSet()));
        }
        assertEquals(List.of(bar, bar, underTheBar, article, listing, listing, cards, cards,
                settings, settings, settings), regionBlockIndexes);
    }

    @Test
    void fewerThan2PercentOfTheCharacterCentersOfThePagesAreOutsideTheirCharacter()
            throws IOException {
        int characterCount = 0, offCharacterCount = 0;
        for (String page : List.of("characters", "containers")) {
            List<String[]> pageCharacters = Files.readAllLines(
                    Path.of("src/test/resources/vision/" + page + "-characters.tsv")).stream()
                                                 .map(row -> row.split("\t", -1))
                                                 .toList();
            for (TextContainer container : recognizer.recognize(
                    List.of(capture(page + ".png", 2)), null).containers()) {
                for (List<Word> line : container.lines()) {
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
    private static DesktopCapture capture(String name, int downscale) throws IOException {
        BufferedImage source = ImageIO.read(new File("src/test/resources/vision/" + name));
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
