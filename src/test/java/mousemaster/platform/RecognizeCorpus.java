package mousemaster.platform;

import mousemaster.HintMeshType.OcrEngine;
import mousemaster.MousemasterApplication;
import mousemaster.Os;
import mousemaster.Point;
import mousemaster.RecognizedText;
import mousemaster.Rectangle;
import mousemaster.platform.TextRecognizer.Word;
import mousemaster.platform.macos.MacosTextRecognizer;
import mousemaster.platform.windows.WindowsTextRecognizer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Scores a text recognizer on the pages of CaptureCorpus, CaptureWebsiteCorpus and
 * CaptureAppCorpus. A word of a page is right when one recognized word has its text and its
 * center in the rectangle of the word. A word of a page with spaces after NFKC, such as a row of
 * an app, counts each of its words: each is right when a recognized word in the rectangle has
 * its text.
 */
public class RecognizeCorpus {

    private record Score(int wordCount, int rightWordCount, int missedWordCount,
                         int wrongWordCount, int extraWordCount, int codePointCount,
                         int codePointErrorCount) {
        Score plus(Score other) {
            return new Score(wordCount + other.wordCount, rightWordCount + other.rightWordCount,
                    missedWordCount + other.missedWordCount,
                    wrongWordCount + other.wrongWordCount, extraWordCount + other.extraWordCount,
                    codePointCount + other.codePointCount,
                    codePointErrorCount + other.codePointErrorCount);
        }
    }

    /**
     * With a directory as the first argument, the recognized words of each page are the words
     * that another recognizer wrote there, in the format of the words of the page. With onnx or
     * onnx-fast as the first argument, OnnxTextRecognizer reads the pages with the ACCURATE or
     * the FAST engine. The other arguments keep the pages whose name starts with one of them. The
     * mistakes of the held-out pages are not printed. The recognizer reads the pages once for
     * their words, then three times in a random order for the fastest run of each page. So the
     * run before a page is of another page, and a recognizer that keeps the text of its last run
     * reads the page again.
     */
    public static void main(String[] args) throws IOException {
        Path recognizedWordDirectory = args.length > 0 && Files.isDirectory(Path.of(args[0])) ?
                Path.of(args[0]) : null;
        OcrEngine onnxEngine = args.length == 0 ? null : switch (args[0]) {
            case "onnx" -> OcrEngine.ACCURATE;
            case "onnx-fast" -> OcrEngine.FAST;
            default -> null;
        };
        boolean onnx = onnxEngine != null;
        List<String> prefixes = List.of(args).subList(
                recognizedWordDirectory == null && !onnx ? 0 : 1, args.length);
        TextRecognizer recognizer = recognizedWordDirectory != null ? null :
                onnx ? new OnnxTextRecognizer(MousemasterApplication::resourceStream) :
                        Os.macos ? new MacosTextRecognizer() : new WindowsTextRecognizer();
        Path directory = Path.of("src/test/resources/vision");
        List<String> pages;
        try (Stream<Path> files = Files.list(directory)) {
            pages = files.map(file -> file.getFileName().toString())
                         .filter(name -> name.endsWith("-words.tsv"))
                         .map(name -> name.substring(0, name.length() - "-words.tsv".length()))
                         .filter(page -> prefixes.isEmpty() ||
                                         prefixes.stream().anyMatch(page::startsWith))
                         .sorted()
                         .toList();
        }
        List<List<Word>> recognizedWordsOfPages = new ArrayList<>();
        Duration[] fastestRunTimes = new Duration[pages.size()];
        Duration firstRunTime = Duration.ZERO;
        if (recognizer == null)
            for (String page : pages)
                recognizedWordsOfPages.add(
                        words(recognizedWordDirectory.resolve(page + "-words.tsv")));
        else
            for (int round = 0; round < 4; round++) {
                List<Integer> pageIndexes =
                        new ArrayList<>(IntStream.range(0, pages.size()).boxed().toList());
                if (round > 0)
                    Collections.shuffle(pageIndexes, new Random(round));
                for (int pageIndex : pageIndexes) {
                    DesktopCapture capture = OnnxTextRecognizerTest.capture(
                            directory.resolve(pages.get(pageIndex) + ".png"), 1);
                    long start = System.nanoTime();
                    RecognizedText text = recognizer.recognize(List.of(capture), null, onnxEngine);
                    Duration runTime = Duration.ofNanos(System.nanoTime() - start);
                    if (round == 0) {
                        if (pageIndex == 0)
                            firstRunTime = runTime;
                        recognizedWordsOfPages.add(text.blocks()
                                                       .stream()
                                                       .flatMap(block -> block.lines().stream())
                                                       .flatMap(List::stream)
                                                       .toList());
                    }
                    else if (fastestRunTimes[pageIndex] == null ||
                             runTime.compareTo(fastestRunTimes[pageIndex]) < 0)
                        fastestRunTimes[pageIndex] = runTime;
                }
            }
        System.out.printf("%-20s %6s %6s %6s %6s %6s %6s %6s %6s %6s%n", "page", "words",
                "right", "missed", "wrong", "extra", "code points", "errors", "CER", "ms");
        Score total = new Score(0, 0, 0, 0, 0, 0, 0);
        for (int pageIndex = 0; pageIndex < pages.size(); pageIndex++) {
            String page = pages.get(pageIndex);
            List<String> mistakes = new ArrayList<>();
            Score score = score(words(directory.resolve(page + "-words.tsv")),
                    recognizedWordsOfPages.get(pageIndex), mistakes);
            total = total.plus(score);
            print(page, score, fastestRunTimes[pageIndex] == null ? "" :
                    String.valueOf(fastestRunTimes[pageIndex].toMillis()));
            if (!mistakes.isEmpty() && !page.startsWith("heldout-"))
                System.out.println("    " + String.join(", ", mistakes));
        }
        print("total", total, "");
        if (recognizer != null)
            System.out.println("first run: " + firstRunTime.toMillis() + " ms");
    }

    private static List<Word> words(Path file) throws IOException {
        return Files.readAllLines(file).stream().map(RecognizeCorpus::word).toList();
    }

    private static Score score(List<Word> pageWords, List<Word> recognizedWords,
                               List<String> mistakes) {
        int wordCount = 0, rightWordCount = 0, missedWordCount = 0, wrongWordCount = 0;
        int codePointCount = 0, codePointErrorCount = 0;
        for (Word pageWord : pageWords) {
            String pageText = Normalizer.normalize(pageWord.text(), Normalizer.Form.NFKC);
            List<String> pageTexts = List.of(pageText.split(" "));
            wordCount += pageTexts.size();
            List<Word> inside = recognizedWords.stream().filter(word -> {
                Point center = word.rectangle().center();
                return pageWord.rectangle().contains(center.x(), center.y());
            }).toList();
            String recognizedText;
            if (pageTexts.size() > 1) {
                List<String> recognizedTexts = inside.stream()
                                                     .map(word -> Normalizer.normalize(
                                                             word.text(), Normalizer.Form.NFKC))
                                                     .toList();
                List<String> unmatched = new ArrayList<>(recognizedTexts);
                int rowRightWordCount = 0;
                for (String text : pageTexts)
                    if (unmatched.remove(text))
                        rowRightWordCount++;
                int rowWrongWordCount =
                        Math.min(pageTexts.size(), recognizedTexts.size()) - rowRightWordCount;
                rightWordCount += rowRightWordCount;
                wrongWordCount += rowWrongWordCount;
                missedWordCount += pageTexts.size() - rowRightWordCount - rowWrongWordCount;
                recognizedText = String.join(" ", recognizedTexts);
            }
            else {
                List<Word> leftToRight = inside.stream()
                                               .sorted(Comparator.comparingInt(
                                                       word -> word.rectangle().x()))
                                               .toList();
                recognizedText = Normalizer.normalize(
                        String.join("", leftToRight.stream().map(Word::text).toList()),
                        Normalizer.Form.NFKC);
                Point pageWordCenter = pageWord.rectangle().center();
                if (leftToRight.isEmpty())
                    missedWordCount++;
                else if (leftToRight.size() == 1 && recognizedText.equals(pageText) &&
                         leftToRight.getFirst().rectangle().contains(pageWordCenter.x(),
                                 pageWordCenter.y()))
                    rightWordCount++;
                else
                    wrongWordCount++;
            }
            if (!recognizedText.equals(pageText) && mistakes.size() < 6)
                mistakes.add(pageText + " -> " + (recognizedText.isEmpty() ? "_" : recognizedText));
            codePointCount += pageText.codePointCount(0, pageText.length());
            codePointErrorCount += distance(pageText, recognizedText);
        }
        int extraWordCount = (int) recognizedWords.stream().filter(word -> {
            Point center = word.rectangle().center();
            return pageWords.stream().noneMatch(
                    pageWord -> pageWord.rectangle().contains(center.x(), center.y()));
        }).count();
        return new Score(wordCount, rightWordCount, missedWordCount, wrongWordCount,
                extraWordCount, codePointCount, codePointErrorCount);
    }

    private static void print(String page, Score score, String fastestRunTime) {
        System.out.printf("%-20s %6d %5.1f%% %6d %6d %6d %6d %6d %5.1f%% %6s%n", page,
                score.wordCount(), 100.0 * score.rightWordCount() / score.wordCount(),
                score.missedWordCount(), score.wrongWordCount(), score.extraWordCount(),
                score.codePointCount(), score.codePointErrorCount(),
                100.0 * score.codePointErrorCount() / score.codePointCount(), fastestRunTime);
    }

    private static Word word(String row) {
        String[] columns = row.split("\t", -1);
        int x = Integer.parseInt(columns[0]), y = Integer.parseInt(columns[1]);
        return new Word(columns[4], new Rectangle(x, y, Integer.parseInt(columns[2]) - x,
                Integer.parseInt(columns[3]) - y), List.of());
    }

    /** The Levenshtein distance between the code points of the texts. */
    private static int distance(String text, String other) {
        int[] codePoints = text.codePoints().toArray();
        int[] otherCodePoints = other.codePoints().toArray();
        int[] previous = new int[otherCodePoints.length + 1];
        int[] current = new int[otherCodePoints.length + 1];
        for (int otherIndex = 0; otherIndex <= otherCodePoints.length; otherIndex++)
            previous[otherIndex] = otherIndex;
        for (int index = 1; index <= codePoints.length; index++) {
            current[0] = index;
            for (int otherIndex = 1; otherIndex <= otherCodePoints.length; otherIndex++) {
                int substitution = codePoints[index - 1] == otherCodePoints[otherIndex - 1] ? 0 : 1;
                current[otherIndex] = Math.min(previous[otherIndex - 1] + substitution,
                        Math.min(current[otherIndex - 1], previous[otherIndex]) + 1);
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[otherCodePoints.length];
    }

}
