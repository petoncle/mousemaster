package mousemaster.platform;

import mousemaster.MousemasterApplication;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextContextModelTest {

    private final TextContextModel contextModel;

    TextContextModelTest() throws IOException {
        try (InputStream stream = MousemasterApplication.resourceStream("text-context.bin")) {
            contextModel = new TextContextModel(stream.readAllBytes());
        }
    }

    private String likeliestLookAlike(String text, int index, float... logits) {
        return contextModel.likeliestLookAlike(List.of(text.split("")), index, logits);
    }

    @Test
    void theCharactersAroundDecideWhenTheLogitsAreEqual() {
        assertEquals("I", likeliestLookAlike("windowlmage", 6, 0, 0, 0));
        assertEquals("I", likeliestLookAlike("Open lmage", 5, 0, 0, 0));
        assertEquals("l", likeliestLookAlike("a waInut tree", 4, 0, 0, 0));
        assertEquals("l", likeliestLookAlike("speII", 4, 0, 0, 0));
        assertEquals("1", likeliestLookAlike("l23 files", 0, 0, 0, 0));
        assertEquals("1", likeliestLookAlike("version 2.l7", 10, 0, 0, 0));
        assertEquals("Í", likeliestLookAlike("ĺslenska", 0, 0, 0));
        assertEquals("ĺ", likeliestLookAlike("stÍpec", 2, 0, 0));
    }

    /** The training text has no sentence of these pages. */
    @Test
    void theCharactersAroundTellMoreThan99PercentOfTheLookAlikesOfThePagesApart()
            throws IOException {
        int lookAlikeCount = 0, rightCount = 0;
        try (DirectoryStream<Path> pages = Files.newDirectoryStream(
                Path.of("src/test/resources/vision"), "language-*.html")) {
            for (Path page : pages)
                for (Element element : Jsoup.parse(page).body().getAllElements()) {
                    String text = element.ownText();
                    for (int index = 0; index < text.length(); index++) {
                        String character = text.substring(index, index + 1);
                        int logitCount = TextContextModel.lookAlikes(character).length();
                        if (logitCount == 0)
                            continue;
                        lookAlikeCount++;
                        if (likeliestLookAlike(text, index, new float[logitCount]).equals(
                                character))
                            rightCount++;
                    }
                }
        }
        assertTrue(rightCount * 100 > lookAlikeCount * 99, rightCount + " of " + lookAlikeCount);
    }

    @Test
    void aMuchLargerLogitDecidesAgainstTheCharactersAround() {
        assertEquals("I", likeliestLookAlike("a waInut tree", 4, 20, 0, 0));
        assertEquals("l", likeliestLookAlike("windowlmage", 6, 0, 20, 0));
    }

}
