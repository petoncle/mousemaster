package mousemaster.platform.windows;

import mousemaster.Rectangle;
import mousemaster.TextContainer;
import mousemaster.platform.DesktopCapture;
import mousemaster.platform.TextRecognizer.Word;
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
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class WindowsTextRecognizerTest {

    private final WindowsTextRecognizer recognizer = new WindowsTextRecognizer();

    @Test
    void aWordHasItsBoxInDesktopCoordinates() throws IOException {
        List<Word> firstLine = recognizer.recognize(List.of(capture("hn.png")), null)
                                         .containers().getFirst().lines().getFirst();
        assertTrue(firstLine.stream().anyMatch(word -> word.text().equals("News") &&
                                                       word.rectangle().contains(624, 61)));
    }

    @Test
    void aLanguageThatIsNotTheFirstOfTheProfileReads() throws IOException {
        assertFalse(recognizer.recognize(List.of(capture("hn.png")), Locale.forLanguageTag("fr-FR"))
                .containers().isEmpty());
    }

    @Test
    void aLanguageWithNoOpticalCharacterRecognitionReadsNothing() throws IOException {
        assertEquals(List.of(),
                recognizer.recognize(List.of(capture("hn.png")), Locale.JAPANESE).containers());
    }

    @Test
    void theContainersOfAPageAreItsBlocksInOrder() throws IOException {
        List<Rectangle> blocks = new ArrayList<>();
        for (String row : Files.readAllLines(
                Path.of("src/test/resources/vision/containers-containers.tsv"))) {
            String[] parts = row.split("\t");
            int x = Integer.parseInt(parts[0]), y = Integer.parseInt(parts[1]);
            blocks.add(new Rectangle(x, y, Integer.parseInt(parts[2]) - x,
                    Integer.parseInt(parts[3]) - y));
        }
        List<Set<Integer>> blockIndexesOfContainers = new ArrayList<>();
        for (TextContainer container : recognizer.recognize(
                List.of(capture("containers.png")), null).containers()) {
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

    @Test
    void fewerThan2PercentOfTheCharactersOfThePagesAreOnePlaceOff() throws IOException {
        int characterCount = 0, offCharacterCount = 0;
        for (String page : List.of("characters", "containers")) {
            List<String[]> pageCharacters = Files.readAllLines(
                    Path.of("src/test/resources/vision/" + page + "-characters.tsv")).stream()
                                                 .map(row -> row.split("\t", -1))
                                                 .toList();
            for (TextContainer container : recognizer.recognize(
                    List.of(capture(page + ".png")), null).containers()) {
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

    /** At half resolution, as Vision reads a screen at 300%. */
    private static DesktopCapture capture(String name) throws IOException {
        BufferedImage source = ImageIO.read(new File("src/test/resources/vision/" + name));
        int width = source.getWidth() / 2, height = source.getHeight() / 2;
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
