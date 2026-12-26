package mousemaster.platform;

import mousemaster.ConnectedComponentFinder;
import mousemaster.HintMeshType.OcrEngine;
import mousemaster.Rectangle;
import mousemaster.RecognizedText;
import mousemaster.TextBlock;
import mousemaster.TextLineFinder;
import mousemaster.TextLineFinder.LineDivision;
import mousemaster.platform.OnnxModel.ArrayPool;
import mousemaster.platform.OnnxModel.Tensor;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.text.Bidi;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IntSummaryStatistics;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static mousemaster.platform.DesktopCapture.bytesPerPixel;

/**
 * Reads the text as PaddleOCR does with the ACCURATE engine. A text detection model finds the
 * lines, and a text recognition model for each group of scripts reads them. Without a language,
 * a script model chooses the text recognition model of each line. The FAST engine finds the lines
 * with TextLineFinder, and smaller text recognition models read the Latin, Cyrillic and Korean
 * lines.
 */
public class OnnxTextRecognizer implements TextRecognizer {

    private static final int maxDetectionSide = 1440;
    private static final float[] detectionAverages = {0.485f, 0.456f, 0.406f};
    private static final float[] detectionDeviations = {0.229f, 0.224f, 0.225f};
    private static final float[] recognitionAverages = {0.5f, 0.5f, 0.5f};
    private static final float[] recognitionDeviations = {0.5f, 0.5f, 0.5f};
    private static final float maxNonTextProbability = 0.2f, minLineProbability = 0.4f,
            growRatio = 1.4f;
    /** PaddleOCR drops a box with a side shorter than this in the map, or than this plus 2 once
     *  grown. */
    private static final int minBoxSide = 3;
    /** The limits of an icon at the start of a box of the text detection model, and of a
     *  separator row in that box. A pixel is ink when its luminance is farther than
     *  maxBackgroundLuminanceDistance from the most common one of the box. */
    private static final int maxBackgroundLuminanceDistance = 48, minIconHeight = 10,
            minIconToTextLuminanceDistance = 40;
    private static final double minIconToTextHeightRatio = 1.15, minIconWidthToHeightRatio = 0.75,
            maxIconWidthToHeightRatio = 1.35, minIconGapToIconHeightRatio = 0.4,
            minSeparatorInkPercent = 0.9;
    private static final int maxReadWidth = 3200;
    /** A class with a logit this far below the best adds under 1e-7 to the probabilities of a
     *  step, so the confidence leaves it out. */
    private static final float maxLogitDistance = 27;
    private static final double maxDotWidthToLineHeightRatio = 0.3;
    private static final double maxDotHeightToWidthRatio = 1.5;
    private static final int ellipsisDotCount = 3;
    /** An underscore can be this far below the line of the text detection model. */
    private static final double maxUnderscoreDistanceToLineHeightRatio = 0.15;
    private static final double minUnreadInkToCharacterPitchRatio = 2.5;
    private static final double endPadToInputHeightRatio = 0.25;
    /** A letter is read near its right edge, so ink reaches farther before the first character. */
    private static final double minUnreadLeftInkToCharacterPitchRatio = 1.5,
            minUnreadRightInkToCharacterPitchRatio = 1, maxUnreadEndInkToCharacterPitchRatio = 3;
    /** A left-out last letter touches its word, and an icon after a word stands farther. */
    private static final double maxUnreadInkGapToLineHeightRatio = 0.2;
    /** Past its antialiased first column, a left-out letter has nearly the contrast of its line. */
    private static final int unreadInkEdgeColumnCount = 2;
    private static final double minUnreadInkToLineInkContrastRatio = 0.8;
    private static final double wordMarginToLineHeightRatio = 0.25;
    private static final double maxCandidateLetterLogitDistance = 1;
    /** The fewest lines that the script model gives to the Arabic or the Thai model on a capture
     *  of that script. */
    private static final int minScriptGroupLineCount = 10;
    private static final int captureScriptSampleLineCount = 8;
    /** Another model reads again a line with a lower confidence. */
    private static final double minKeptConfidence = 0.9;
    /** The ACCURATE model reads again a line under this confidence that has an unsure word. */
    private static final double maxUnsureWordLineConfidence = 0.95;
    /** A line with a lower confidence is not text, such as an icon. A short line is more often an
     *  icon, so it needs a higher confidence. */
    private static final double minTextConfidence = 0.3, minShortTextConfidence = 0.5;
    /** The FAST engine finds its lines with TextLineFinder, which finds icons too. */
    private static final double textConfidenceStepPerCharacter = 0.15;
    private static final int maxShortTextCharacterCount = 3;
    private static final double minLabelWidthToHeightRatio = 1.6, maxLabelWidthToHeightRatio = 6,
            maxLabelCharacterCountToWidthRatio = 1.7;
    /** Letters that look alike in Latin, Cyrillic and Greek in every font, and the digit 3, which
     *  counts as Latin, with the Cyrillic З. */
    private static final List<String> exactLookAlikeGroups = List.of("AАΑ", "BВΒ", "CС", "EЕΕ",
            "HНΗ", "IІΙ", "JЈ", "KКΚ", "MМΜ", "NΝ", "OОΟ", "PРΡ", "SЅ", "TТΤ", "XХΧ", "YУΥ", "ZΖ",
            "ГΓ", "ПΠ", "ФΦ", "aа", "cс", "eе", "iі", "jј", "oоο", "pрρ", "sѕ", "vν", "xх", "yу",
            "3З");
    /** The FAST model reads a lone 0 of some fonts as one of these letters, and the ACCURATE
     *  model does not. */
    private static final List<String> zeroLookAlikeLetters = List.of("o", "ο");
    /** Latin letters and the Cyrillic letters that look like them in their Bulgarian or italic
     *  forms. */
    private static final List<String> variantFormLookAlikeGroups = List.of("gд", "mт", "nп", "uи");
    private static final Map<String, Map<Character.UnicodeScript, String>>
            exactLookAlikeByScriptByLetter =
                    lookAlikeByScriptByLetterFromGroups(exactLookAlikeGroups),
            lookAlikeByScriptByLetter = lookAlikeByScriptByLetterFromGroups(Stream.concat(
                    exactLookAlikeGroups.stream(), variantFormLookAlikeGroups.stream()).toList());
    /** With this many runs of letters in variant forms in a capture, the letters of
     *  variantFormLookAlikeGroups vote for the scripts of their look-alikes. */
    private static final int minVariantFormRunCount = 3;
    /** The letters that Persian or Urdu writes and Arabic does not, and the reverse. */
    private static final String persianOrUrduOnlyLetters = "پچژگٹڈڑںے", arabicOnlyLetters = "ة";
    private static final String urduOnlyLetters = "ٹڈڑںھہےۓ";
    private static final String hamzaCarrierLetters = "اوىيیےهہة";
    private static final double minUrduWordShare = 0.25;
    /** Nastaliq stacks its letters: the Nastaliq model reads a line this many times as wide. */
    private static final int nastaliqWidthFactor = 2;
    /** Romanian writes ș and ț with a comma below, and Turkish writes ş with a cedilla. Latvian
     *  writes ģ with a comma above, and Maltese writes ġ with a dot above. */
    private static final List<OrthographyPair> latinOrthographyPairs = List.of(
            new OrthographyPair("ăĂșȘțȚ", "ğĞıİ", Map.of("ş", "ș", "Ş", "Ș", "ţ", "ț", "Ţ", "Ț"),
                    Map.of("ș", "ş", "Ș", "Ş")),
            new OrthographyPair("āēīķļņĀĒĪĶĻŅ", "ċħĊĦ", Map.of("ġ", "ģ"), Map.of("ģ", "ġ")));
    /** The Latin and Cyrillic lowercase letters that look like their capital but for their
     *  size. */
    private static final String sizeCaseLetters = "cosuvwxzвгджзийклмнопстхцчшщъыьэюяєґїѓќљњџѕ";
    /** These lowercase letters are as tall as the x-height but for their dot. */
    private static final Map<String, String> dottedLowercaseByCapital =
            Map.of("I", "i", "İ", "i", "І", "і");
    /** Lowercase letters whose capitals have other shapes, and characters as tall as a capital. */
    private static final String xHeightLetters = "aemnrае",
            capHeightLetters = "ABDEFGHKLMNPRTbdhklАБЕРФб0123456789";
    /** Fonts set capitals about 1.3 to 1.5 times as tall as their x-height. */
    private static final double capitalToXHeightRatio = 1.3;
    private static final double allowedCenterDistanceToLineHeightRatio = 0.25;
    private static final double allowedHeightDifferenceToLineHeightRatio = 0.2;
    private static final double defaultCharacterWidthToLineHeightRatio = 0.5;
    private static final double minWordGapToLineHeightRatio = 0.2;
    private static final double minWordGapToLineHeightRatioWithoutSpaces = 0.25;
    private static final double minWordGapToMedianSpaceRatio = 0.8;
    private static final double letterGapPercentile = 0.75;
    private static final int minWordGapToLetterGapRatio = 2;
    /** A narrow letter, as I, has wide gaps but no longer pitch. */
    private static final double minWordPitchToLetterPitchRatio = 1.2;

    /** The lines of the text detection model have these margins around their ink, and the text
     *  recognition models were trained on such lines. */
    private static final double leftMarginToInkHeightRatio = 0.2,
            topMarginToInkHeightRatio = 0.16666667, rightMarginToInkHeightRatio = 0.10526316,
            bottomMarginToInkHeightRatio = 0.04347826;
    private static final String detectionResourcePath = "text-detection.onnx",
            scriptResourcePath = "text-script.onnx", contextResourcePath = "text-context.bin",
            nastaliqResourcePath = "text-recognition-nastaliq.onnx";

    private final Function<String, InputStream> openResource;
    private final Map<String, OnnxModel> modelByResourcePath = new ConcurrentHashMap<>();
    private final Map<ScriptGroup, List<String>> charactersByScriptGroup =
            new ConcurrentHashMap<>();
    private TextContextModel contextModel;
    /** The line texts of the last scan: a scan does not read again a line with the same
     *  pixels. */
    private Map<LineKey, LineText> lastLineTextByKey = Map.of();
    private Map<LineKey, ScriptGuess> lastScriptGuessByWordKey = Map.of();

    /** Two languages that write a letter in two forms that look alike. The pair holds the letters
     *  that only the first writes and the letters that only the second writes. It also holds the
     *  form that each language gives to the other form of the letter. */
    private record OrthographyPair(String firstOnlyLetters, String secondOnlyLetters,
                                   Map<String, String> firstFormByLetter,
                                   Map<String, String> secondFormByLetter) {

        /** The text with the forms of the language that the line, or else the capture, leans
         *  to. */
        List<String> oneOrthography(List<String> text, int captureLeaning) {
            int leaning = leaning(text, firstOnlyLetters, secondOnlyLetters, captureLeaning);
            Map<String, String> formByLetter = leaning > 0 ? firstFormByLetter :
                    leaning < 0 ? secondFormByLetter : Map.of();
            return text.stream()
                       .map(character -> formByLetter.getOrDefault(character, character))
                       .toList();
        }

    }

    /** The groups of scripts of the text recognition models, in the order of the outputs of the
     *  script model. Its last output is for a line without text. */
    private enum ScriptGroup {

        LATIN_CYRILLIC("text-recognition-latin-cyrillic", Set.of(Character.UnicodeScript.LATIN,
                Character.UnicodeScript.CYRILLIC, Character.UnicodeScript.GREEK)),
        CJK("text-recognition-cjk", Set.of(Character.UnicodeScript.HAN,
                Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA)),
        KOREAN("text-recognition-korean", Set.of(Character.UnicodeScript.HANGUL)),
        ARABIC("text-recognition-arabic",
                Set.of(Character.UnicodeScript.ARABIC, Character.UnicodeScript.HEBREW)),
        THAI("text-recognition-thai", Set.of(Character.UnicodeScript.THAI));

        private final String resourceName;
        private final Set<Character.UnicodeScript> letterScripts;

        ScriptGroup(String resourceName, Set<Character.UnicodeScript> letterScripts) {
            this.resourceName = resourceName;
            this.letterScripts = letterScripts;
        }

        String modelResourcePath(OcrEngine engine) {
            boolean smallerModel =
                    engine == OcrEngine.FAST && (this == LATIN_CYRILLIC || this == KOREAN);
            return resourceName + (smallerModel ? "-fast" : "") + ".onnx";
        }

        String characterResourcePath() {
            return resourceName + ".txt";
        }

    }

    private record RecognitionModel(OnnxModel onnxModel, List<String> characters) {
    }

    /** Null characters when the word keeps its own. */
    private record WordReread(List<LineCharacter> characters, boolean accurateLatinLineRead) {
    }

    private static final WordReread keptWord = new WordReread(null, false);

    /** lookAlikeLogits has the logit at the step of each of TextContextModel.lookAlikes(text). */
    private record LineCharacter(String text, int step, float[] lookAlikeLogits,
                                 Map<Character.UnicodeScript, String> candidateLetterByScript,
                                 double probability) {
    }

    /** stepWidth is in the pixels of the line, and confidence is the average probability of the
     *  characters. */
    private record LineText(ScriptGroup scriptGroup, OcrEngine engine,
                            List<LineCharacter> characters, double stepWidth, double confidence) {

        List<String> text() {
            return characters.stream().map(LineCharacter::text).toList();
        }

    }

    /** The pixels of a line of a capture, and the engine and the script group of the model that
     *  reads it: a null script group when the script model chooses. */
    private record LineKey(int width, int widthFactor, OcrEngine engine, ScriptGroup scriptGroup,
                           byte[] pixels) {

        @Override
        public boolean equals(Object other) {
            return other instanceof LineKey key && width == key.width &&
                   widthFactor == key.widthFactor && engine == key.engine &&
                   scriptGroup == key.scriptGroup && Arrays.equals(pixels, key.pixels);
        }

        @Override
        public int hashCode() {
            return 31 * (31 * (31 * (31 * width + widthFactor) + engine.hashCode()) +
                         Objects.hashCode(scriptGroup)) + Arrays.hashCode(pixels);
        }

    }

    /** The script group that the script model gives to a line, and whether the script model finds
     *  text in the line: an icon or a picture has none. */
    private record ScriptGuess(ScriptGroup scriptGroup, boolean hasText) {
    }

    public OnnxTextRecognizer(Function<String, InputStream> openResource) {
        this.openResource = openResource;
    }

    private OnnxModel model(String resourcePath, boolean parallel) {
        return modelByResourcePath.computeIfAbsent(resourcePath,
                path -> new OnnxModel(bytes(openResource.apply(path)), parallel));
    }

    private RecognitionModel recognitionModel(ScriptGroup scriptGroup, OcrEngine engine) {
        return new RecognitionModel(model(scriptGroup.modelResourcePath(engine), false),
                charactersByScriptGroup.computeIfAbsent(scriptGroup, group ->
                        characters(openResource.apply(group.characterResourcePath()))));
    }

    @Override
    public RecognizedText recognize(List<DesktopCapture> captures, Locale language,
                                    OcrEngine engine) {
        RecognizedText recognizedText = new RecognizedText(blocks(captures, language, engine));
        // A full collection gives the memory of the dead arrays back: an idle program runs none.
        System.gc();
        return recognizedText;
    }

    public List<TextBlock> blocks(List<DesktopCapture> captures, Locale language,
                                  OcrEngine engine) {
        if (contextModel == null)
            contextModel = new TextContextModel(bytes(openResource.apply(contextResourcePath)));
        List<TextBlock> blocks = new ArrayList<>();
        ScriptGroup languageScriptGroup = scriptGroup(language);
        Map<LineKey, LineText> lineTextByKey = new ConcurrentHashMap<>();
        Map<LineKey, ScriptGuess> scriptGuessByWordKey = new ConcurrentHashMap<>();
        for (DesktopCapture capture : captures) {
            ArrayPool arrayPool = new ArrayPool();
            List<Rectangle> signRectangles = new ArrayList<>();
            List<LineDivision> lineDivisions = new ArrayList<>();
            List<Rectangle> lineRectangles = engine == OcrEngine.FAST ?
                    foundLineRectangles(capture, signRectangles, lineDivisions) :
                    detectedLineRectangles(capture, arrayPool);
            lineRectangles.sort(Comparator.comparingInt(Rectangle::width).reversed());
            int lineCount = lineRectangles.size();
            for (LineDivision lineDivision : lineDivisions)
                lineRectangles.addAll(lineDivision.rows());
            List<LineText> modelLineTexts = engine == OcrEngine.FAST ?
                    fastLineTexts(capture, lineRectangles, lineCount, languageScriptGroup,
                            arrayPool, lineTextByKey) :
                    accurateLineTexts(capture, lineRectangles, languageScriptGroup, arrayPool,
                            lineTextByKey);
            List<LineText> dividedLineTexts =
                    dividedLineTexts(lineRectangles, modelLineTexts, lineDivisions);
            List<LineText> readLineTexts = nastaliqLineTexts(capture, lineRectangles,
                    languageScriptGroup != null ? dividedLineTexts :
                            cjkLabelLineTexts(capture, lineRectangles, dividedLineTexts, engine,
                                    arrayPool, lineTextByKey), engine, arrayPool, lineTextByKey);
            List<LineText> bestLineTexts = lineTexts(lineRectangles.size(), index -> {
                LineText lineText = withoutGapUnderscores(capture, lineRectangles.get(index),
                        readLineTexts.get(index));
                return languageScriptGroup != null ? lineText :
                        lineTextWithSurerWords(capture, lineRectangles.get(index),
                                lineText, engine, arrayPool, lineTextByKey,
                                scriptGuessByWordKey);
            });
            Map<String, Map<Character.UnicodeScript, String>> votingLookAlikeByScriptByLetter =
                    bestLineTexts.stream()
                                 .filter(lineText -> lineText.scriptGroup() ==
                                                     ScriptGroup.LATIN_CYRILLIC)
                                 .mapToInt(lineText -> variantFormRunCount(lineText.text()))
                                 .sum() >= minVariantFormRunCount ? lookAlikeByScriptByLetter :
                            exactLookAlikeByScriptByLetter;
            List<String> captureLatinCyrillicText =
                    scriptGroupText(bestLineTexts, ScriptGroup.LATIN_CYRILLIC);
            Character.UnicodeScript captureLetterScript = mostVotedScript(
                    voteByScript(captureLatinCyrillicText, votingLookAlikeByScriptByLetter),
                    Character.UnicodeScript.LATIN);
            Map<OrthographyPair, Integer> captureLeaningByOrthographyPair = new HashMap<>();
            for (OrthographyPair orthographyPair : latinOrthographyPairs)
                captureLeaningByOrthographyPair.put(orthographyPair,
                        leaning(captureLatinCyrillicText, orthographyPair.firstOnlyLetters(),
                                orthographyPair.secondOnlyLetters(), 0));
            int capturePersianLeaning = leaning(scriptGroupText(bestLineTexts, ScriptGroup.ARABIC),
                    persianOrUrduOnlyLetters, arabicOnlyLetters, 0);
            List<List<String>> casedTexts = pairedQuoteTexts(lineRectangles, bestLineTexts,
                    casedTexts(lineRectangles, bestLineTexts));
            List<List<Word>> lines = Stream.concat(
                    IntStream.range(0, lineRectangles.size())
                             .filter(index -> bestLineTexts.get(index).confidence() >=
                                              minTextConfidence(bestLineTexts.get(index), engine))
                             .filter(index -> engine != OcrEngine.FAST ||
                                              !isCharacterOfFastModelOnly(capture,
                                                      lineRectangles.get(index),
                                                      bestLineTexts.get(index), arrayPool,
                                                      lineTextByKey))
                             .mapToObj(index -> words(capture, engine, lineRectangles.get(index),
                                     bestLineTexts.get(index), casedTexts.get(index),
                                     votingLookAlikeByScriptByLetter, captureLetterScript,
                                     captureLeaningByOrthographyPair, capturePersianLeaning)),
                    signWords(capture, signRectangles, languageScriptGroup, arrayPool,
                            lineTextByKey).stream())
                                           .filter(line -> !line.isEmpty())
                                           .toList();
            blocks.addAll(TextBlock.blocks(lines, capture));
        }
        lastLineTextByKey = lineTextByKey;
        lastScriptGuessByWordKey = scriptGuessByWordKey;
        return blocks;
    }

    private static double minTextConfidence(LineText lineText, OcrEngine engine) {
        if (!fastLineRulesHold(lineText, engine))
            return lineText.characters().size() <= maxShortTextCharacterCount ?
                    minShortTextConfidence : minTextConfidence;
        List<String> characters =
                lineText.text().stream().filter(character -> !character.isBlank()).toList();
        boolean digits = characters.stream()
                                   .allMatch(character -> Character.isDigit(
                                           character.codePointAt(0)));
        return Math.min(digits ? minShortTextConfidence : 1, Math.max(minTextConfidence,
                1 - textConfidenceStepPerCharacter * characters.size()));
    }

    /** The FAST model reads a lone brace or quote as a letter, and the ACCURATE model as a sign. */
    private static boolean fastLineRulesHold(LineText lineText, OcrEngine engine) {
        return engine == OcrEngine.FAST &&
               (lineText.engine() == OcrEngine.FAST ||
                lineText.text().stream().filter(character -> !character.isBlank()).anyMatch(
                        character -> Character.isLetterOrDigit(character.codePointAt(0))));
    }

    /** An icon can look like a character to the FAST model only. */
    private boolean isCharacterOfFastModelOnly(DesktopCapture capture, Rectangle line,
                                               LineText lineText, ArrayPool arrayPool,
                                               Map<LineKey, LineText> lineTextByKey) {
        List<String> characters =
                lineText.text().stream().filter(character -> !character.isBlank()).toList();
        if (lineText.scriptGroup() != ScriptGroup.LATIN_CYRILLIC || characters.size() != 1)
            return false;
        LineText accurateLineText = readLine(capture, line, pixels(capture, line),
                ScriptGroup.LATIN_CYRILLIC, OcrEngine.ACCURATE, arrayPool, lineTextByKey);
        List<String> accurateCharacters =
                accurateLineText.text().stream().filter(character -> !character.isBlank()).toList();
        return accurateCharacters.isEmpty() ||
               accurateCharacters.size() == 1 && !accurateCharacters.equals(characters) &&
               accurateLineText.confidence() < minKeptConfidence;
    }

    /** A line as tall as two rows can be a picture. The rows of a division replace its lines
     *  only when the FAST model is sure of each row. The texts that go become empty. */
    private static List<LineText> dividedLineTexts(List<Rectangle> lineRectangles,
                                                   List<LineText> lineTexts,
                                                   List<LineDivision> lineDivisions) {
        List<LineText> dividedLineTexts = new ArrayList<>(lineTexts);
        for (LineDivision lineDivision : lineDivisions) {
            // The rows are after the lines in lineRectangles.
            List<Integer> rowIndexes =
                    lineDivision.rows().stream().map(lineRectangles::lastIndexOf).toList();
            boolean sureOfRows = rowIndexes.stream().allMatch(
                    rowIndex -> lineTexts.get(rowIndex).confidence() >= minKeptConfidence);
            List<Integer> goneIndexes = sureOfRows ?
                    lineDivision.replacedLines().stream().map(lineRectangles::indexOf).toList() :
                    rowIndexes;
            for (int goneIndex : goneIndexes)
                dividedLineTexts.set(goneIndex,
                        new LineText(lineTexts.get(goneIndex).scriptGroup(),
                                lineTexts.get(goneIndex).engine(), List.of(),
                                lineTexts.get(goneIndex).stepWidth(), 0));
        }
        return dividedLineTexts;
    }

    private List<LineText> accurateLineTexts(DesktopCapture capture,
                                             List<Rectangle> lineRectangles,
                                             ScriptGroup languageScriptGroup, ArrayPool arrayPool,
                                             Map<LineKey, LineText> lineTextByKey) {
        byte[][] linePixels = new byte[lineRectangles.size()][];
        List<LineText> lineTexts = lineTexts(lineRectangles.size(), index -> {
            linePixels[index] = pixels(capture, lineRectangles.get(index));
            return readLine(capture, lineRectangles.get(index), linePixels[index],
                    languageScriptGroup, OcrEngine.ACCURATE, arrayPool, lineTextByKey);
        });
        if (languageScriptGroup != null)
            return lineTexts;
        List<ScriptGroup> captureScriptGroups =
                Stream.of(ScriptGroup.THAI, ScriptGroup.ARABIC)
                      .filter(scriptGroup -> lineCount(lineTexts, scriptGroup) >=
                                             minScriptGroupLineCount)
                      .toList();
        ScriptGroup mostLinesScriptGroup = ScriptGroup.LATIN_CYRILLIC;
        for (ScriptGroup scriptGroup : ScriptGroup.values())
            if (lineCount(lineTexts, scriptGroup) > lineCount(lineTexts, mostLinesScriptGroup))
                mostLinesScriptGroup = scriptGroup;
        List<ScriptGroup> rereadScriptGroups = captureScriptGroups.isEmpty() ?
                List.of(mostLinesScriptGroup) : captureScriptGroups;
        // The script model can give bold Thai to Latin, prices to Arabic and gray text to CJK.
        return lineTexts(lineRectangles.size(), index -> {
            LineText lineText = lineTexts.get(index);
            if (captureScriptGroups.isEmpty() &&
                lineText.scriptGroup() != ScriptGroup.THAI &&
                lineText.scriptGroup() != ScriptGroup.ARABIC &&
                lineText.confidence() >= minKeptConfidence)
                return lineText;
            LineText bestLineText = lineText;
            for (ScriptGroup rereadScriptGroup : rereadScriptGroups)
                if (rereadScriptGroup != lineText.scriptGroup()) {
                    LineText rereadLineText = readLine(capture,
                            lineRectangles.get(index), linePixels[index],
                            rereadScriptGroup, OcrEngine.ACCURATE, arrayPool,
                            lineTextByKey);
                    if (rereadLineText.confidence() > bestLineText.confidence())
                        bestLineText = rereadLineText;
                }
            return bestLineText;
        });
    }

    /**
     * The script model can give a short Chinese or Japanese label to another script group, and the
     * FAST engine does not ask it about an empty line or a line read with a high confidence. So on
     * a capture with a CJK line, the CJK model reads such lines again. Its text must have two
     * letters or more, all CJK.
     */
    private List<LineText> cjkLabelLineTexts(DesktopCapture capture,
                                             List<Rectangle> lineRectangles,
                                             List<LineText> lineTexts, OcrEngine engine,
                                             ArrayPool arrayPool,
                                             Map<LineKey, LineText> lineTextByKey) {
        if (lineTexts.stream().noneMatch(lineText -> isSureText(lineText, ScriptGroup.CJK)))
            return lineTexts;
        return lineTexts(lineRectangles.size(), index -> {
            Rectangle line = lineRectangles.get(index);
            LineText lineText = lineTexts.get(index);
            if (lineText.scriptGroup() == ScriptGroup.CJK || !canBeCjkLabel(line, lineText) ||
                engine == OcrEngine.FAST && (!isEmptyOrSure(lineText) ||
                scriptGuess(input(capture, line, model(scriptResourcePath, false), 1, 0), arrayPool)
                        .scriptGroup() != ScriptGroup.CJK))
                return lineText;
            LineText cjkLineText = readLine(capture, line, pixels(capture, line), ScriptGroup.CJK,
                    engine, arrayPool, lineTextByKey);
            return isSureText(cjkLineText, ScriptGroup.CJK) ? cjkLineText : lineText;
        });
    }

    private List<LineText> nastaliqLineTexts(DesktopCapture capture,
                                             List<Rectangle> lineRectangles,
                                             List<LineText> lineTexts, OcrEngine engine,
                                             ArrayPool arrayPool,
                                             Map<LineKey, LineText> lineTextByKey) {
        if (!leansUrdu(lineTexts))
            return lineTexts;
        return lineTexts(lineRectangles.size(), index -> {
            LineText lineText = lineTexts.get(index);
            if (lineText.scriptGroup() != ScriptGroup.ARABIC || lineText.characters().isEmpty())
                return lineText;
            LineText nastaliqLineText = nastaliqLineText(capture, lineRectangles.get(index),
                    engine, arrayPool, lineTextByKey);
            return nastaliqLineText.confidence() > lineText.confidence() ? nastaliqLineText :
                    lineText;
        });
    }

    private static boolean leansUrdu(List<LineText> lineTexts) {
        long arabicLineCount = lineCount(lineTexts, ScriptGroup.ARABIC);
        long readLineCount =
                lineTexts.stream().filter(lineText -> !lineText.characters().isEmpty()).count();
        // A picture can give lines of Urdu letters.
        if (arabicLineCount < minScriptGroupLineCount || arabicLineCount * 2 <= readLineCount)
            return false;
        int wordCount = 0, urduWordCount = 0;
        for (LineText lineText : lineTexts) {
            if (lineText.scriptGroup() != ScriptGroup.ARABIC)
                continue;
            for (String word : String.join("", lineText.text()).split(" ")) {
                if (word.codePoints().noneMatch(codePoint -> Character.isLetter(codePoint) &&
                        Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.ARABIC))
                    continue;
                wordCount++;
                if (word.codePoints().anyMatch(codePoint ->
                        urduOnlyLetters.indexOf(codePoint) >= 0))
                    urduWordCount++;
            }
        }
        // A Hebrew capture has no Arabic-script word.
        return urduWordCount > 0 && urduWordCount >= minUrduWordShare * wordCount;
    }

    private LineText nastaliqLineText(DesktopCapture capture, Rectangle line, OcrEngine engine,
                                      ArrayPool arrayPool, Map<LineKey, LineText> lineTextByKey) {
        byte[] pixels = pixels(capture, line);
        LineKey key = new LineKey(line.width(), nastaliqWidthFactor, engine, ScriptGroup.ARABIC,
                pixels);
        LineText lineText = lineTextByKey.get(key);
        if (lineText == null)
            lineText = lastLineTextByKey.get(key);
        if (lineText == null) {
            RecognitionModel recognitionModel = new RecognitionModel(
                    model(nastaliqResourcePath, false),
                    recognitionModel(ScriptGroup.ARABIC, engine).characters());
            lineText = lineTextWithEndLetters(capture, line, modelLineText(capture, line,
                    input(capture, line, recognitionModel.onnxModel(), nastaliqWidthFactor, 0),
                    ScriptGroup.ARABIC, engine, recognitionModel, nastaliqWidthFactor, 0,
                    arrayPool), recognitionModel, nastaliqWidthFactor, arrayPool);
        }
        lineTextByKey.put(key, lineText);
        return lineText;
    }

    private static boolean isEmptyOrSure(LineText lineText) {
        return lineText.text().isEmpty() || lineText.confidence() >= minKeptConfidence;
    }

    /** A label has two CJK characters or more. The letters of the other scripts are narrower, so a
     *  text with more characters for its width is of its own script. */
    private static boolean canBeCjkLabel(Rectangle line, LineText lineText) {
        double widthToHeightRatio = (double) line.width() / line.height();
        long characterCount =
                lineText.text().stream().filter(character -> !character.isBlank()).count();
        return widthToHeightRatio >= minLabelWidthToHeightRatio &&
               widthToHeightRatio <= maxLabelWidthToHeightRatio &&
               characterCount <= maxLabelCharacterCountToWidthRatio * widthToHeightRatio;
    }

    /** The ー of カラー is of the common script. */
    private static boolean isSureText(LineText lineText, ScriptGroup scriptGroup) {
        List<Character.UnicodeScript> letterScripts =
                lineText.text()
                        .stream()
                        .map(character -> character.codePointAt(0))
                        .filter(Character::isLetter)
                        .map(Character.UnicodeScript::of)
                        .filter(script -> script != Character.UnicodeScript.COMMON)
                        .toList();
        return lineText.confidence() >= minKeptConfidence && letterScripts.size() >= 2 &&
               scriptGroup.letterScripts.containsAll(letterScripts);
    }

    /** Without a language, the script model guesses the script group of the widest lines. When
     *  it gives one group to most of them, the model of that group reads every line. The FAST
     *  model reads a lone character from its shape alone, so a line of one character is read
     *  again, as a line read with a low confidence is. */
    /** The rectangles after the first lineCount are rows of line divisions. A row gets no second
     *  opinion: it replaces lines only when the FAST model is sure of it. */
    private List<LineText> fastLineTexts(DesktopCapture capture, List<Rectangle> lineRectangles,
                                         int lineCount, ScriptGroup languageScriptGroup,
                                         ArrayPool arrayPool,
                                         Map<LineKey, LineText> lineTextByKey) {
        List<ScriptGuess> sampleScriptGuesses = languageScriptGroup != null ? List.of() :
                IntStream.range(0, Math.min(captureScriptSampleLineCount, lineRectangles.size()))
                         .parallel()
                         .mapToObj(index -> scriptGuess(input(capture, lineRectangles.get(index),
                                 model(scriptResourcePath, false), 1, 0), arrayPool))
                         .toList();
        List<ScriptGroup> sureSampleScriptGroups = sureSampleScriptGroups(capture,
                lineRectangles, sampleScriptGuesses, arrayPool, lineTextByKey);
        List<ScriptGroup> sampleScriptGroups =
                !sureSampleScriptGroups.isEmpty() ? sureSampleScriptGroups :
                        sampleScriptGuesses.stream().map(ScriptGuess::scriptGroup).toList();
        boolean koreanCapture = (languageScriptGroup != null ? List.of(languageScriptGroup) :
                sampleScriptGroups).contains(ScriptGroup.KOREAN);
        ScriptGroup readScriptGroup = languageScriptGroup != null ? languageScriptGroup :
                sampleScriptGroups.stream()
                                  .filter(scriptGroup -> Collections.frequency(sampleScriptGroups,
                                          scriptGroup) * 2 > sampleScriptGroups.size())
                                  .findFirst()
                                  .orElse(null);
        List<LineText> lineTexts = lineTexts(lineRectangles.size(), index -> {
            Rectangle line = lineRectangles.get(index);
            byte[] pixels = pixels(capture, line);
            LineText lineText = readLine(capture, line, pixels, readScriptGroup, OcrEngine.FAST,
                    arrayPool, lineTextByKey);
            if (isEmptyOrSure(lineText) && lineText.characters().size() != 1 ||
                index >= lineCount)
                return lineText;
            ScriptGuess scriptGuess = languageScriptGroup != null || readScriptGroup == null ?
                    new ScriptGuess(lineText.scriptGroup(), true) :
                    index < sampleScriptGuesses.size() ? sampleScriptGuesses.get(index) :
                    scriptGuess(input(capture, line, model(scriptResourcePath, false), 1, 0),
                            arrayPool);
            return surerLineText(capture, line, pixels, lineText, scriptGuess, koreanCapture,
                    arrayPool, lineTextByKey);
        });
        // The models of the other script groups read the Latin letters too.
        if (languageScriptGroup != null || readScriptGroup != ScriptGroup.LATIN_CYRILLIC)
            return lineTexts;
        Set<ScriptGroup> otherScriptGroups = new HashSet<>(sureSampleScriptGroups);
        for (LineText lineText : lineTexts)
            if (isSureText(lineText, lineText.scriptGroup()))
                otherScriptGroups.add(lineText.scriptGroup());
        otherScriptGroups.remove(ScriptGroup.LATIN_CYRILLIC);
        return otherScriptGroups.isEmpty() ? lineTexts :
                otherScriptGroupLineTexts(capture, lineRectangles, lineTexts, otherScriptGroups,
                        arrayPool, lineTextByKey);
    }

    /**
     * The script groups of the sure texts of the sample lines. A picture has wide lines without
     * text, and the script model gives them to any group. So when its guesses differ, the model
     * of each guess reads its line, and only a sure text counts. Empty when the guesses agree or
     * when no text is sure: then every guess counts.
     */
    private List<ScriptGroup> sureSampleScriptGroups(DesktopCapture capture,
                                                     List<Rectangle> lineRectangles,
                                                     List<ScriptGuess> sampleScriptGuesses,
                                                     ArrayPool arrayPool,
                                                     Map<LineKey, LineText> lineTextByKey) {
        if (sampleScriptGuesses.stream().map(ScriptGuess::scriptGroup).distinct().count() <= 1)
            return List.of();
        int[] textLineIndexes =
                IntStream.range(0, sampleScriptGuesses.size())
                         .filter(index -> sampleScriptGuesses.get(index).hasText())
                         .toArray();
        return lineTexts(textLineIndexes.length, index -> {
            Rectangle line = lineRectangles.get(textLineIndexes[index]);
            return readLine(capture, line, pixels(capture, line),
                    sampleScriptGuesses.get(textLineIndexes[index]).scriptGroup(),
                    OcrEngine.FAST, arrayPool, lineTextByKey);
        }).stream()
          .filter(lineText -> isSureText(lineText, lineText.scriptGroup()))
          .map(LineText::scriptGroup)
          .toList();
    }

    /**
     * The Latin and Cyrillic model reads nothing in some lines of another script group, such as
     * an Arabic paragraph, and the FAST engine does not ask the script model about an empty
     * line. So on a capture with a sure line of another group, the script model is asked about
     * each empty line.
     */
    private List<LineText> otherScriptGroupLineTexts(DesktopCapture capture,
                                                     List<Rectangle> lineRectangles,
                                                     List<LineText> lineTexts,
                                                     Set<ScriptGroup> otherScriptGroups,
                                                     ArrayPool arrayPool,
                                                     Map<LineKey, LineText> lineTextByKey) {
        return lineTexts(lineRectangles.size(), index -> {
            LineText lineText = lineTexts.get(index);
            if (!lineText.text().isEmpty())
                return lineText;
            Rectangle line = lineRectangles.get(index);
            ScriptGuess scriptGuess = scriptGuess(
                    input(capture, line, model(scriptResourcePath, false), 1, 0), arrayPool);
            if (!scriptGuess.hasText() || !otherScriptGroups.contains(scriptGuess.scriptGroup()))
                return lineText;
            LineText otherLineText = readLine(capture, line, pixels(capture, line),
                    scriptGuess.scriptGroup(), OcrEngine.FAST, arrayPool, lineTextByKey);
            return isSureText(otherLineText, otherLineText.scriptGroup()) ? otherLineText :
                    lineText;
        });
    }

    /**
     * A line can be of another script group than the model that reads it with a low confidence,
     * such as the Korean labels of an app around an English text. The script model finds no text
     * in a lone brace, so the ACCURATE model reads every Latin or Cyrillic line again.
     */
    private LineText surerLineText(DesktopCapture capture, Rectangle line, byte[] pixels,
                                   LineText lineText, ScriptGuess scriptGuess,
                                   boolean koreanCapture, ArrayPool arrayPool,
                                   Map<LineKey, LineText> lineTextByKey) {
        LineText surerLineText = lineText;
        if (scriptGuess.scriptGroup() != lineText.scriptGroup() && scriptGuess.hasText()) {
            LineText guessedLineText = readLine(capture, line, pixels, scriptGuess.scriptGroup(),
                    OcrEngine.FAST, arrayPool, lineTextByKey);
            if (guessedLineText.confidence() > lineText.confidence()) {
                Set<Character.UnicodeScript> guessedLetterScripts =
                        letterScripts(guessedLineText);
                if (!Collections.disjoint(guessedLetterScripts,
                        guessedLineText.scriptGroup().letterScripts))
                    surerLineText = guessedLineText;
                else if (guessedLetterScripts.isEmpty()) {
                    LineText accurateLineText = readLine(capture, line, pixels,
                            ScriptGroup.LATIN_CYRILLIC, OcrEngine.ACCURATE, arrayPool,
                            lineTextByKey);
                    return accurateLineText.confidence() > lineText.confidence() &&
                           letterScripts(accurateLineText).isEmpty() ? accurateLineText :
                            lineText;
                }
            }
        }
        if (lineText.scriptGroup() == ScriptGroup.LATIN_CYRILLIC) {
            LineText accurateLineText = readLine(capture, line, pixels,
                    ScriptGroup.LATIN_CYRILLIC, OcrEngine.ACCURATE, arrayPool, lineTextByKey);
            if (accurateLineText.confidence() > surerLineText.confidence() ||
                zeroLookAlikeLetters.contains(String.join("", surerLineText.text())))
                surerLineText = accurateLineText;
        }
        if (!koreanCapture || surerLineText.scriptGroup() != ScriptGroup.KOREAN)
            return surerLineText;
        LineText accurateLineText = readLine(capture, line, pixels, ScriptGroup.KOREAN,
                OcrEngine.ACCURATE, arrayPool, lineTextByKey);
        // The ACCURATE Korean model reads pictures with a lower confidence.
        return accurateLineText.scriptGroup() == ScriptGroup.KOREAN &&
               accurateLineText.confidence() >= minKeptConfidence &&
               accurateLineText.confidence() > surerLineText.confidence() ? accurateLineText :
                surerLineText;
    }

    private ScriptGuess scriptGuess(Tensor input, ArrayPool arrayPool) {
        Tensor output = model(scriptResourcePath, false).run(input, arrayPool);
        int scriptGroupCount = ScriptGroup.values().length;
        int scriptGroupIndex = OnnxModel.largestIndex(output.data(), 0, scriptGroupCount);
        boolean hasText = output.data()[scriptGroupCount] <= output.data()[scriptGroupIndex];
        arrayPool.add(output.data());
        return new ScriptGuess(ScriptGroup.values()[scriptGroupIndex], hasText);
    }

    /** The lines of TextLineFinder, with the margins of the lines of the text detection model.
     *  Its signs go to signRectangles and its line divisions to lineDivisions, with the same
     *  margins. */
    static List<Rectangle> foundLineRectangles(DesktopCapture capture,
                                               List<Rectangle> signRectangles,
                                               List<LineDivision> lineDivisions) {
        List<Rectangle> signInks = new ArrayList<>();
        List<LineDivision> inkDivisions = new ArrayList<>();
        List<Rectangle> lineInks = TextLineFinder.lines(capture.scaledRgb(),
                capture.scaledWidth(), capture.scaledHeight(), signInks, inkDivisions);
        signRectangles.addAll(rectanglesWithMargins(capture, signInks));
        List<Rectangle> lineRectangles = rectanglesWithMargins(capture, lineInks);
        for (LineDivision inkDivision : inkDivisions) {
            List<Rectangle> rowInks = inkDivision.rows();
            List<Rectangle> rows = rectanglesWithMargins(capture, rowInks);
            // The margins of a row stay out of the ink of the rows next to it.
            for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
                Rectangle row = rows.get(rowIndex), rowInk = rowInks.get(rowIndex);
                int top = rowIndex == 0 ? row.y() : Math.clamp(
                        rowInks.get(rowIndex - 1).y() + rowInks.get(rowIndex - 1).height(),
                        row.y(), rowInk.y());
                int bottom = rowIndex + 1 == rows.size() ? row.y() + row.height() :
                        Math.clamp(rowInks.get(rowIndex + 1).y(), rowInk.y() + rowInk.height(),
                                row.y() + row.height());
                rows.set(rowIndex, new Rectangle(row.x(), top, row.width(), bottom - top));
            }
            lineDivisions.add(new LineDivision(
                    inkDivision.replacedLines()
                               .stream()
                               .map(line -> lineRectangles.get(lineInks.indexOf(line)))
                               .toList(), rows));
        }
        return lineRectangles;
    }

    private static List<Rectangle> rectanglesWithMargins(DesktopCapture capture,
                                                         List<Rectangle> inks) {
        List<Rectangle> rectangles = new ArrayList<>();
        for (Rectangle ink : inks) {
            int left = Math.max(0,
                    (int) Math.floor(ink.x() - leftMarginToInkHeightRatio * ink.height()));
            int top = Math.max(0,
                    (int) Math.floor(ink.y() - topMarginToInkHeightRatio * ink.height()));
            int right = Math.min(capture.scaledWidth(), (int) Math.ceil(
                    ink.x() + ink.width() + rightMarginToInkHeightRatio * ink.height()));
            int bottom = Math.min(capture.scaledHeight(), (int) Math.ceil(
                    ink.y() + ink.height() + bottomMarginToInkHeightRatio * ink.height()));
            rectangles.add(new Rectangle(left, top, right - left, bottom - top));
        }
        return rectangles;
    }

    private LineText readLine(DesktopCapture capture, Rectangle line, byte[] pixels,
                              ScriptGroup scriptGroup, OcrEngine engine, ArrayPool arrayPool,
                              Map<LineKey, LineText> lineTextByKey) {
        LineKey key = new LineKey(line.width(), 1, engine, scriptGroup, pixels);
        LineText lineText = lineTextByKey.get(key);
        if (lineText == null)
            lineText = lastLineTextByKey.get(key);
        if (lineText == null) {
            lineText = lineText(capture, line, scriptGroup, engine, arrayPool);
            lineText = lineTextWithEndLetters(capture, line, lineText,
                    recognitionModel(lineText.scriptGroup(), engine), 1, arrayPool);
        }
        lineTextByKey.put(key, lineText);
        return lineText;
    }

    /** The model can leave out the letter at an end of a line, as the B of Breyta. */
    private LineText lineTextWithEndLetters(DesktopCapture capture, Rectangle line,
                                            LineText lineText, RecognitionModel recognitionModel,
                                            int widthFactor, ArrayPool arrayPool) {
        List<Integer> characterIndexes = nonBlankCharacterIndexes(lineText);
        List<LineCharacter> characters =
                characterIndexes.stream().map(lineText.characters()::get).toList();
        if (characters.size() < 2 || lineText.confidence() < minKeptConfidence)
            return lineText;
        List<Integer> stepGaps = new ArrayList<>();
        for (int index = 1; index < characters.size(); index++)
            stepGaps.add(characters.get(index).step() - characters.get(index - 1).step());
        stepGaps.sort(null);
        double pitch = stepGaps.get(stepGaps.size() / 2) * lineText.stepWidth();
        int backgroundColor = TextBlock.backgroundColor(capture, line);
        int inkLeft = line.x(), inkRight = line.x() + line.width();
        while (inkLeft < inkRight &&
               TextBlock.blankColumn(capture, line, inkLeft, backgroundColor))
            inkLeft++;
        while (inkRight > inkLeft &&
               TextBlock.blankColumn(capture, line, inkRight - 1, backgroundColor))
            inkRight--;
        int firstCenter = (int) (line.x() + (characters.getFirst().step() + 0.5) *
                                            lineText.stepWidth());
        int lastCenter = (int) (line.x() + (characters.getLast().step() + 0.5) *
                                           lineText.stepWidth());
        double unreadLeftInk = (firstCenter - inkLeft) / pitch;
        double unreadRightInk = (inkRight - lastCenter) / pitch;
        boolean leftInkUnread = unreadLeftInk >= minUnreadLeftInkToCharacterPitchRatio &&
                                unreadLeftInk < maxUnreadEndInkToCharacterPitchRatio;
        boolean rightInkUnread = unreadRightInk >= minUnreadRightInkToCharacterPitchRatio &&
                                 unreadRightInk < maxUnreadEndInkToCharacterPitchRatio &&
                                 widestBlankRun(capture, line, lastCenter, inkRight,
                                         backgroundColor) <=
                                 maxUnreadInkGapToLineHeightRatio * line.height();
        if (!leftInkUnread && !rightInkUnread)
            return lineText;
        double minUnreadInkContrast = minUnreadInkToLineInkContrastRatio *
                TextBlock.inkContrast(capture, line, inkLeft, inkRight, backgroundColor);
        leftInkUnread &= TextBlock.inkContrast(capture, line, inkLeft,
                Math.min(inkRight, inkLeft + unreadInkEdgeColumnCount), backgroundColor) >=
                         minUnreadInkContrast;
        rightInkUnread &= TextBlock.inkContrast(capture, line,
                Math.max(inkLeft, inkRight - unreadInkEdgeColumnCount), inkRight,
                backgroundColor) >= minUnreadInkContrast;
        if (!leftInkUnread && !rightInkUnread)
            return lineText;
        OnnxModel model = recognitionModel.onnxModel();
        int height = model.inputShape()[2];
        int stepColumnCount = (int) Math.round(
                lineText.stepWidth() * readWidth(line, height, widthFactor) / line.width());
        int padColumnCount = stepColumnCount *
                (int) Math.max(1, Math.round(endPadToInputHeightRatio * height / stepColumnCount));
        LineText paddedLineText = modelLineText(capture, line,
                input(capture, line, model, widthFactor, padColumnCount), lineText.scriptGroup(),
                lineText.engine(), recognitionModel, widthFactor, padColumnCount, arrayPool);
        List<LineCharacter> paddedCharacters = paddedLineText.characters();
        List<Integer> paddedCharacterIndexes = nonBlankCharacterIndexes(paddedLineText);
        List<String> text = characters.stream().map(LineCharacter::text).toList();
        int textIndex = Collections.indexOfSubList(paddedCharacterIndexes.stream()
                .map(index -> paddedCharacters.get(index).text()).toList(), text);
        if (textIndex < 0 || paddedCharacterIndexes.size() == text.size())
            return lineText;
        for (int index = 1; index < characterIndexes.size(); index++)
            if (characterIndexes.get(index) - characterIndexes.get(index - 1) > 1 &&
                paddedCharacterIndexes.get(textIndex + index) -
                paddedCharacterIndexes.get(textIndex + index - 1) == 1)
                return lineText;
        List<LineCharacter> leftCharacters = paddedCharacters.subList(
                paddedCharacterIndexes.getFirst(), paddedCharacterIndexes.get(textIndex));
        List<LineCharacter> rightCharacters = paddedCharacters.subList(
                paddedCharacterIndexes.get(textIndex + text.size() - 1) + 1,
                paddedCharacterIndexes.getLast() + 1);
        // The line keeps its confidence: the model is less sure of a letter it nearly left out.
        return (leftCharacters.isEmpty() ||
                leftInkUnread && goOnWithWord(leftCharacters, text.getFirst())) &&
               (rightCharacters.isEmpty() ||
                rightInkUnread && goOnWithWord(rightCharacters, text.getLast())) ?
                new LineText(paddedLineText.scriptGroup(), paddedLineText.engine(),
                        paddedCharacters, paddedLineText.stepWidth(), lineText.confidence()) :
                lineText;
    }

    private static List<Integer> nonBlankCharacterIndexes(LineText lineText) {
        return IntStream.range(0, lineText.characters().size())
                        .filter(index -> !lineText.characters().get(index).text().isBlank())
                        .boxed()
                        .toList();
    }

    private static int widestBlankRun(DesktopCapture capture, Rectangle line, int fromX, int toX,
                                      int backgroundColor) {
        int widestRun = 0, run = 0;
        for (int x = fromX; x < toX; x++) {
            run = TextBlock.blankColumn(capture, line, x, backgroundColor) ? run + 1 : 0;
            widestRun = Math.max(widestRun, run);
        }
        return widestRun;
    }

    private static boolean goOnWithWord(List<LineCharacter> characters, String wordCharacter) {
        int wordCodePoint = wordCharacter.codePointAt(0);
        return characters.stream().allMatch(character -> {
            int codePoint = character.text().codePointAt(0);
            return character.probability() >= minTextConfidence &&
                   (Character.isDigit(wordCodePoint) && Character.isDigit(codePoint) ||
                    Character.isLetter(wordCodePoint) && Character.isLetter(codePoint) &&
                    Character.UnicodeScript.of(wordCodePoint) ==
                    Character.UnicodeScript.of(codePoint));
        });
    }

    /** The RGB values of the line in the capture, row after row. */
    private static byte[] pixels(DesktopCapture capture, Rectangle line) {
        int rowLength = bytesPerPixel * line.width();
        byte[] pixels = new byte[rowLength * line.height()];
        for (int row = 0; row < line.height(); row++)
            System.arraycopy(capture.scaledRgb(),
                    bytesPerPixel * ((line.y() + row) * capture.scaledWidth() + line.x()), pixels,
                    row * rowLength, rowLength);
        return pixels;
    }

    private static List<LineText> lineTexts(int lineCount, IntFunction<LineText> readLineAt) {
        LineText[] lineTexts = new LineText[lineCount];
        AtomicInteger nextLineIndex = new AtomicInteger();
        IntStream.range(0, OnnxModel.threadCount).parallel().forEach(thread -> {
            for (int lineIndex; (lineIndex = nextLineIndex.getAndIncrement()) < lineCount; )
                lineTexts[lineIndex] = readLineAt.apply(lineIndex);
        });
        return List.of(lineTexts);
    }

    private static long lineCount(List<LineText> lineTexts, ScriptGroup scriptGroup) {
        return lineTexts.stream().filter(lineText -> lineText.scriptGroup() == scriptGroup).count();
    }

    private static List<String> scriptGroupText(List<LineText> lineTexts, ScriptGroup scriptGroup) {
        return lineTexts.stream()
                        .filter(lineText -> lineText.scriptGroup() == scriptGroup)
                        .flatMap(lineText -> lineText.text().stream())
                        .toList();
    }

    /** The text detection model finds shrunk areas of text, so each area grows back. */
    private List<Rectangle> detectedLineRectangles(DesktopCapture capture, ArrayPool arrayPool) {
        int width = capture.scaledWidth(), height = capture.scaledHeight();
        double ratio = Math.min(1, (double) maxDetectionSide / Math.max(width, height));
        int mapWidth = Math.max(32, (int) Math.rint((int) (width * ratio) / 32d) * 32);
        int mapHeight = Math.max(32, (int) Math.rint((int) (height * ratio) / 32d) * 32);
        OnnxModel detectionModel = model(detectionResourcePath, true);
        float[] map = detectionModel.run(tensor(capture, new Rectangle(0, 0, width, height),
                mapWidth, mapHeight, mapWidth, 0, detectionAverages, detectionDeviations,
                detectionModel), arrayPool).data();
        boolean[] rowHasText = new boolean[mapHeight];
        IntStream.range(0, mapHeight).parallel().forEach(y -> {
            for (int index = y * mapWidth; index < (y + 1) * mapWidth && !rowHasText[y]; index++)
                rowHasText[y] = map[index] > maxNonTextProbability;
        });
        boolean[] visited = new boolean[mapWidth * mapHeight];
        int[] stack = new int[1024];
        List<Rectangle> lineRectangles = new ArrayList<>();
        for (int seedY = 0; seedY < mapHeight; seedY++) {
            if (!rowHasText[seedY])
                continue;
            for (int seed = seedY * mapWidth; seed < (seedY + 1) * mapWidth; seed++) {
                if (visited[seed] || map[seed] <= maxNonTextProbability)
                    continue;
                visited[seed] = true;
                int stackSize = 0;
                stack[stackSize++] = seed;
                int minX = mapWidth, maxX = 0, minY = mapHeight, maxY = 0;
                while (stackSize > 0) {
                    int index = stack[--stackSize];
                    int x = index % mapWidth, y = index / mapWidth;
                    minX = Math.min(minX, x);
                    maxX = Math.max(maxX, x);
                    minY = Math.min(minY, y);
                    maxY = Math.max(maxY, y);
                    for (int neighborY = Math.max(0, y - 1);
                         neighborY <= Math.min(mapHeight - 1, y + 1); neighborY++)
                        for (int neighborX = Math.max(0, x - 1);
                             neighborX <= Math.min(mapWidth - 1, x + 1); neighborX++) {
                            int neighbor = neighborY * mapWidth + neighborX;
                            if (!visited[neighbor] && map[neighbor] > maxNonTextProbability) {
                                visited[neighbor] = true;
                                if (stackSize == stack.length)
                                    stack = Arrays.copyOf(stack, 2 * stack.length);
                                stack[stackSize++] = neighbor;
                            }
                        }
                }
                double sum = 0;
                for (int y = minY; y <= maxY; y++)
                    for (int x = minX; x <= maxX; x++)
                        sum += map[y * mapWidth + x];
                int boxWidth = maxX - minX, boxHeight = maxY - minY;
                if (Math.min(boxWidth, boxHeight) < minBoxSide ||
                    sum / ((boxWidth + 1) * (boxHeight + 1)) < minLineProbability)
                    continue;
                double grow =
                        (double) boxWidth * boxHeight * growRatio / (2 * (boxWidth + boxHeight));
                if (Math.min(boxWidth, boxHeight) + 2 * grow < minBoxSide + 2)
                    continue;
                int left = (int) Math.max(0, Math.rint((minX - grow) * width / mapWidth));
                int top = (int) Math.max(0, Math.rint((minY - grow) * height / mapHeight));
                int right = (int) Math.min(width, Math.rint((maxX + grow) * width / mapWidth));
                int bottom = (int) Math.min(height, Math.rint((maxY + grow) * height / mapHeight));
                int lineWidth = Math.min(width, Math.max(right - left, bottom - top));
                int lineLeft =
                        Math.max(0, Math.min((left + right - lineWidth) / 2, width - lineWidth));
                lineRectangles.add(new Rectangle(lineLeft, top, lineWidth, bottom - top));
            }
        }
        return lineRectangles.parallelStream()
                             .map(line -> withoutLeadingIcon(capture, line))
                             .collect(Collectors.toCollection(ArrayList::new));
    }

    /**
     * The text detection model takes an icon before a text into the box of the text, such as the
     * icon of a file in a list. The box is then as tall as the icon, and the letters of the text
     * too small for the reader. So the box leaves the icon out, and has the margins of the model
     * around the rest of the ink. The icon is the first ink of the box, about as wide as tall,
     * taller than the rest of the ink, set apart from it and of another color. A row of ink across
     * the box is a separator, such as the edge of a table header, and no ink.
     */
    private static Rectangle withoutLeadingIcon(DesktopCapture capture, Rectangle line) {
        int width = line.width(), height = line.height();
        byte[] rgb = capture.scaledRgb();
        int[] luminances = new int[width * height];
        int[] luminanceCounts = new int[256];
        for (int y = 0; y < height; y++)
            for (int x = 0; x < width; x++) {
                int index =
                        bytesPerPixel * ((line.y() + y) * capture.scaledWidth() + line.x() + x);
                int luminance = ((rgb[index] & 0xff) * 299 + (rgb[index + 1] & 0xff) * 587 +
                                 (rgb[index + 2] & 0xff) * 114) / 1000;
                luminances[y * width + x] = luminance;
                luminanceCounts[luminance]++;
            }
        int backgroundLuminance = 0;
        for (int luminance = 1; luminance < luminanceCounts.length; luminance++)
            if (luminanceCounts[luminance] > luminanceCounts[backgroundLuminance])
                backgroundLuminance = luminance;
        boolean[] ink = new boolean[width * height];
        for (int y = 0; y < height; y++) {
            int inkCount = 0;
            for (int x = 0; x < width; x++) {
                ink[y * width + x] = Math.abs(luminances[y * width + x] - backgroundLuminance) >
                                     maxBackgroundLuminanceDistance;
                if (ink[y * width + x])
                    inkCount++;
            }
            if (inkCount >= minSeparatorInkPercent * width)
                Arrays.fill(ink, y * width, (y + 1) * width, false);
        }
        int[] columnTops = new int[width], columnBottoms = new int[width];
        for (int x = 0; x < width; x++) {
            columnTops[x] = height;
            columnBottoms[x] = -1;
            for (int y = 0; y < height; y++)
                if (ink[y * width + x]) {
                    columnTops[x] = Math.min(columnTops[x], y);
                    columnBottoms[x] = y;
                }
        }
        int iconLeft = 0;
        while (iconLeft < width && columnBottoms[iconLeft] < 0)
            iconLeft++;
        int iconRight = iconLeft;
        while (iconRight + 1 < width && columnBottoms[iconRight + 1] >= 0)
            iconRight++;
        int textLeft = iconRight + 1;
        while (textLeft < width && columnBottoms[textLeft] < 0)
            textLeft++;
        if (textLeft >= width)
            return line;
        int textRight = width - 1;
        while (columnBottoms[textRight] < 0)
            textRight--;
        Rectangle iconRectangle = inkRectangle(columnTops, columnBottoms, iconLeft, iconRight);
        Rectangle textRectangle = inkRectangle(columnTops, columnBottoms, textLeft, textRight);
        if (iconRectangle.height() < minIconHeight ||
            iconRectangle.height() < minIconToTextHeightRatio * textRectangle.height() ||
            iconRectangle.width() < minIconWidthToHeightRatio * iconRectangle.height() ||
            iconRectangle.width() > maxIconWidthToHeightRatio * iconRectangle.height() ||
            iconRectangle.width() > textRectangle.width() ||
            textLeft - iconRight - 1 < minIconGapToIconHeightRatio * iconRectangle.height() ||
            Math.abs(peakLuminance(luminances, width, iconRectangle) -
                     peakLuminance(luminances, width, textRectangle)) <
            minIconToTextLuminanceDistance)
            return line;
        int left = (int) Math.floor(line.x() + textRectangle.x() -
                                    leftMarginToInkHeightRatio * textRectangle.height());
        int top = Math.max(line.y(), (int) Math.floor(line.y() + textRectangle.y() -
                                                      topMarginToInkHeightRatio *
                                                      textRectangle.height()));
        int bottom = Math.min(line.y() + height, (int) Math.ceil(
                line.y() + textRectangle.y() + textRectangle.height() +
                bottomMarginToInkHeightRatio * textRectangle.height()));
        return new Rectangle(left, top, line.x() + width - left, bottom - top);
    }

    /** The rectangle of the ink of the columns from left to right, in the box of the columns. */
    private static Rectangle inkRectangle(int[] columnTops, int[] columnBottoms, int left,
                                          int right) {
        int top = Integer.MAX_VALUE, bottom = -1;
        for (int x = left; x <= right; x++) {
            top = Math.min(top, columnTops[x]);
            bottom = Math.max(bottom, columnBottoms[x]);
        }
        return new Rectangle(left, top, right - left + 1, bottom - top + 1);
    }

    /** The luminance of the area farthest from its median: the color of its ink, when the median
     *  is its background. */
    private static int peakLuminance(int[] luminances, int width, Rectangle area) {
        int[] luminanceCounts = new int[256];
        for (int y = area.y(); y < area.y() + area.height(); y++)
            for (int x = area.x(); x < area.x() + area.width(); x++)
                luminanceCounts[luminances[y * width + x]]++;
        int medianLuminance = 0, count = luminanceCounts[0];
        while (count <= area.width() * area.height() / 2)
            count += luminanceCounts[++medianLuminance];
        int peakLuminance = medianLuminance;
        for (int luminance = 0; luminance < luminanceCounts.length; luminance++)
            if (luminanceCounts[luminance] > 0 &&
                Math.abs(luminance - medianLuminance) > Math.abs(peakLuminance - medianLuminance))
                peakLuminance = luminance;
        return peakLuminance;
    }

    /** The Arabic or the Thai model can get a Latin line, such as a price in zloty, and read only
     *  Latin letters. The CJK or the Korean model can get one too, and the surer text stays. */
    private LineText lineText(DesktopCapture capture, Rectangle line, ScriptGroup scriptGroup,
                              OcrEngine engine, ArrayPool arrayPool) {
        Tensor input = input(capture, line, model(scriptGroup != null ?
                scriptGroup.modelResourcePath(engine) : scriptResourcePath, false), 1, 0);
        ScriptGroup readScriptGroup = scriptGroup != null ? scriptGroup :
                scriptGuess(input, arrayPool).scriptGroup();
        LineText lineText = modelLineText(capture, line, input, readScriptGroup, engine,
                recognitionModel(readScriptGroup, engine), 1, 0, arrayPool);
        Set<Character.UnicodeScript> letterScripts = letterScripts(lineText);
        if ((lineText.scriptGroup() == ScriptGroup.ARABIC ||
             lineText.scriptGroup() == ScriptGroup.THAI) &&
            Collections.disjoint(letterScripts, lineText.scriptGroup().letterScripts) &&
            letterScripts.contains(Character.UnicodeScript.LATIN))
            return modelLineText(capture, line, input, ScriptGroup.LATIN_CYRILLIC, engine,
                    recognitionModel(ScriptGroup.LATIN_CYRILLIC, engine), 1, 0, arrayPool);
        if ((lineText.scriptGroup() == ScriptGroup.CJK ||
             lineText.scriptGroup() == ScriptGroup.KOREAN) && !letterScripts.isEmpty() &&
            ScriptGroup.LATIN_CYRILLIC.letterScripts.containsAll(letterScripts)) {
            LineText latinLineText = modelLineText(capture, line, input,
                    ScriptGroup.LATIN_CYRILLIC, engine,
                    recognitionModel(ScriptGroup.LATIN_CYRILLIC, engine), 1, 0, arrayPool);
            return latinLineText.confidence() > lineText.confidence() ? latinLineText : lineText;
        }
        return lineText;
    }

    private static Set<Character.UnicodeScript> letterScripts(LineText lineText) {
        Set<Character.UnicodeScript> letterScripts = new HashSet<>();
        for (LineCharacter character : lineText.characters())
            if (Character.isLetter(character.text().codePointAt(0)))
                letterScripts.add(Character.UnicodeScript.of(character.text().codePointAt(0)));
        return letterScripts;
    }

    /** The line scaled to the input height of the model. Zeros fill the columns up to a multiple
     *  of 32, as in the training of the models. */
    private static Tensor input(DesktopCapture capture, Rectangle line, OnnxModel model,
                                int widthFactor, int padColumnCount) {
        int height = model.inputShape()[2], width = readWidth(line, height, widthFactor);
        Tensor input = tensor(capture, line, width, height,
                (width + 2 * padColumnCount + 31) / 32 * 32, padColumnCount,
                recognitionAverages, recognitionDeviations, model);
        if (padColumnCount == 0)
            return input;
        int backgroundColor = TextBlock.backgroundColor(capture, line);
        int columnCount = input.shape()[3];
        for (int channel = 0; channel < 3; channel++) {
            float value = (backgroundColor >> 8 * channel & 0xff) / 255f;
            float padValue =
                    (value - recognitionAverages[channel]) / recognitionDeviations[channel];
            for (int y = 0; y < height; y++) {
                int rowStart = (channel * height + y) * columnCount;
                Arrays.fill(input.data(), rowStart, rowStart + padColumnCount, padValue);
                Arrays.fill(input.data(), rowStart + padColumnCount + width,
                        rowStart + 2 * padColumnCount + width, padValue);
            }
        }
        return input;
    }

    /** The width of the line scaled to the height. */
    private static int readWidth(Rectangle line, int height, int widthFactor) {
        return Math.min(maxReadWidth,
                (int) Math.ceil((double) widthFactor * height * line.width() / line.height()));
    }

    /** The words of the text of the line, in desktop coordinates. */
    private List<Word> words(DesktopCapture capture, OcrEngine engine, Rectangle line,
                             LineText lineText, List<String> casedText,
                             Map<String, Map<Character.UnicodeScript, String>>
                                     votingLookAlikeByScriptByLetter,
                             Character.UnicodeScript captureLetterScript,
                             Map<OrthographyPair, Integer> captureLeaningByOrthographyPair,
                             int capturePersianLeaning) {
        if (lineText.scriptGroup() != ScriptGroup.LATIN_CYRILLIC)
            return textWords(capture, line, lineText, withoutUnsureLoneCharacters(lineText,
                    lineText.scriptGroup() == ScriptGroup.ARABIC ?
                            oneArabicOrthography(casedText, capturePersianLeaning) : casedText,
                    engine));
        List<String> text = new ArrayList<>(oneLatinOrthography(tBeforeApostrophes(
                likeliestLookAlikes(lowercasedText(capture, line, lineText,
                        oneScriptPerRun(capitalCasedText(capture, line, lineText, casedText),
                                lineText.characters(), votingLookAlikeByScriptByLetter,
                                captureLetterScript)),
                        lineText.characters())), captureLeaningByOrthographyPair));
        // An icon can look like a letter of a script that the capture does not have, such as в or
        // Θ: the model must be sure of a word of one letter of another script.
        for (int index = 0; index < text.size(); index++)
            if (isLoneCharacter(text, index) &&
                Character.isLetter(text.get(index).codePointAt(0)) &&
                letterScript(text.get(index)) != captureLetterScript &&
                lineText.characters().get(index).probability() < minKeptConfidence)
                text.set(index, " ");
        return textWords(capture, line, lineText,
                withoutUnsureLoneCharacters(lineText, text, engine));
    }

    private static boolean isLoneCharacter(List<String> text, int index) {
        return (index == 0 || text.get(index - 1).isBlank()) &&
               (index + 1 == text.size() || text.get(index + 1).isBlank());
    }

    /** A lone letter or sign in a short line of the FAST engine can be an icon beside a word. */
    private static List<String> withoutUnsureLoneCharacters(LineText lineText, List<String> text,
                                                            OcrEngine engine) {
        if (!fastLineRulesHold(lineText, engine) ||
            minTextConfidence(lineText, engine) <= minTextConfidence)
            return text;
        List<String> result = new ArrayList<>(text);
        // A lone digit is often a count beside a label.
        for (int index = 0; index < text.size(); index++)
            if (isLoneCharacter(text, index) &&
                !Character.isDigit(text.get(index).codePointAt(0)) &&
                lineText.characters().get(index).probability() < 1 - textConfidenceStepPerCharacter)
                result.set(index, " ");
        return result;
    }

    /**
     * The words of the signs of a capture. A sign is made of marks, which are too small for a
     * letter or a digit: a text with one is of a picture. A sign is of no script, so the Latin
     * and Cyrillic model reads it when no language is set.
     */
    private List<List<Word>> signWords(DesktopCapture capture, List<Rectangle> signRectangles,
                                       ScriptGroup languageScriptGroup, ArrayPool arrayPool,
                                       Map<LineKey, LineText> lineTextByKey) {
        ScriptGroup scriptGroup =
                languageScriptGroup != null ? languageScriptGroup : ScriptGroup.LATIN_CYRILLIC;
        List<LineText> signTexts = lineTexts(signRectangles.size(), index -> {
            Rectangle sign = signRectangles.get(index);
            byte[] pixels = pixels(capture, sign);
            LineText signText = readLine(capture, sign, pixels, scriptGroup, OcrEngine.FAST,
                    arrayPool, lineTextByKey);
            return isEmptyOrSure(signText) ? signText :
                    surerLineText(capture, sign, pixels, signText,
                            new ScriptGuess(scriptGroup, true), false, arrayPool, lineTextByKey);
        });
        List<List<Word>> signWords = new ArrayList<>();
        for (int index = 0; index < signRectangles.size(); index++) {
            LineText signText = signTexts.get(index);
            if (signText.text().stream().noneMatch(
                    character -> Character.isLetterOrDigit(character.codePointAt(0))))
                signWords.add(textWords(capture, signRectangles.get(index), signText,
                        signText.text()));
        }
        return signWords;
    }

    private static List<Word> textWords(DesktopCapture capture, Rectangle line,
                                        LineText readLineText, List<String> readText) {
        LineText lineText = withInkDotCount(capture, line, readLineText, readText);
        List<String> text = lineText.text();
        double[] centers = new double[text.size()];
        for (int index = 0; index < centers.length; index++) {
            int step = lineText.characters().get(index).step();
            centers[index] = line.x() + (step + 0.5) * lineText.stepWidth();
        }
        double characterWidth = characterWidth(text, centers, line);
        boolean[] unreadSpaces = unreadSpaces(capture, line, text, centers);
        List<Word> words = new ArrayList<>();
        int start = -1;
        for (int index = 0; index <= text.size(); index++) {
            boolean space = index == text.size() || text.get(index).isBlank();
            if ((space || unreadSpaces[index]) && start >= 0) {
                double left = Math.max(line.x(), centers[start] - characterWidth / 2);
                double right = Math.min(line.x() + line.width(),
                        centers[index - 1] + characterWidth / 2);
                String word = String.join("", text.subList(start, index));
                words.add(new Word(
                        lineText.scriptGroup() == ScriptGroup.ARABIC ? logical(word) : word,
                        capture.desktopRectangle(left, line.y(), right, line.y() + line.height()),
                        lineText.scriptGroup() == ScriptGroup.ARABIC ? List.of() :
                                characterRectangles(capture, line,
                                        Arrays.copyOfRange(centers, start, index),
                                        lineText.stepWidth())));
                start = -1;
            }
            if (!space && start < 0)
                start = index;
        }
        return words;
    }

    /** Whether there is a space before each character that the model did not read, as in 36 KB. */
    private static boolean[] unreadSpaces(DesktopCapture capture, Rectangle line,
                                          List<String> text, double[] centers) {
        boolean[] unreadSpaces = new boolean[text.size() + 1];
        boolean[] blankColumns = TextBlock.blankColumns(capture, line);
        int[] gaps = new int[text.size()];
        List<Integer> letterGaps = new ArrayList<>(), spaceGaps = new ArrayList<>();
        List<Double> letterPitches = new ArrayList<>();
        for (int index = 1; index < text.size(); index++) {
            int previous = text.get(index - 1).isBlank() ? index - 2 : index - 1;
            if (text.get(index).isBlank() || previous < 0 || text.get(previous).isBlank())
                continue;
            int gap = widestBlankRun(blankColumns, line, centers[previous], centers[index]);
            if (previous < index - 1) {
                if (gap > 0)
                    spaceGaps.add(gap);
            }
            else {
                gaps[index] = gap;
                letterGaps.add(gap);
                letterPitches.add(centers[index] - centers[index - 1]);
            }
        }
        if (letterGaps.isEmpty())
            return unreadSpaces;
        letterGaps.sort(null);
        spaceGaps.sort(null);
        letterPitches.sort(null);
        double letterPitch = letterPitches.get((letterPitches.size() - 1) / 2);
        int letterGap = letterGaps.get((int) (letterGapPercentile * (letterGaps.size() - 1)));
        double minGap = spaceGaps.isEmpty() ?
                minWordGapToLineHeightRatioWithoutSpaces * line.height() :
                Math.max(minWordGapToLineHeightRatio * line.height(),
                        minWordGapToMedianSpaceRatio * spaceGaps.get((spaceGaps.size() - 1) / 2));
        for (int index = 1; index < text.size(); index++) {
            int previousCodePoint = text.get(index - 1).codePointAt(0);
            int codePoint = text.get(index).codePointAt(0);
            // Han, kana and Hangul have wide gaps inside words, and so has a 1 beside a digit.
            unreadSpaces[index] = gaps[index] > minWordGapToLetterGapRatio * letterGap &&
                                  gaps[index] >= minGap &&
                                  centers[index] - centers[index - 1] >=
                                  minWordPitchToLetterPitchRatio * letterPitch &&
                                  Character.isLetterOrDigit(previousCodePoint) &&
                                  Character.isLetterOrDigit(codePoint) &&
                                  !(hasCjkWidth(text.get(index - 1)) &&
                                    hasCjkWidth(text.get(index))) &&
                                  !(Character.isDigit(previousCodePoint) &&
                                    Character.isDigit(codePoint));
        }
        return unreadSpaces;
    }

    private static int widestBlankRun(boolean[] blankColumns, Rectangle line, double leftCenter,
                                      double rightCenter) {
        int widestRun = 0, run = 0;
        for (int x = (int) Math.ceil(leftCenter);
             x <= (int) Math.floor(rightCenter) && x < line.x() + line.width(); x++) {
            run = blankColumns[x - line.x()] ? run + 1 : 0;
            widestRun = Math.max(widestRun, run);
        }
        return widestRun;
    }

    private static boolean hasCjkWidth(String character) {
        int codePoint = character.codePointAt(0);
        Character.UnicodeScript script = Character.UnicodeScript.of(codePoint);
        Character.UnicodeBlock block = Character.UnicodeBlock.of(codePoint);
        return ScriptGroup.CJK.letterScripts.contains(script) ||
               ScriptGroup.KOREAN.letterScripts.contains(script) ||
               block == Character.UnicodeBlock.CJK_SYMBOLS_AND_PUNCTUATION ||
               block == Character.UnicodeBlock.KATAKANA ||
               block == Character.UnicodeBlock.HALFWIDTH_AND_FULLWIDTH_FORMS;
    }

    /** The model can read two periods for the three dots of an ellipsis, or six. */
    private static LineText withInkDotCount(DesktopCapture capture, Rectangle line,
                                            LineText lineText, List<String> text) {
        List<LineCharacter> characters = new ArrayList<>();
        for (int index = 0; index < text.size(); index++) {
            boolean periodRun = text.get(index).equals(".") || text.get(index).equals("…");
            int end = index;
            while (periodRun && end + 1 < text.size() &&
                   (text.get(end + 1).equals(".") || text.get(end + 1).equals("…")))
                end++;
            List<Double> dotCenterXs = !periodRun ? null : inkDotCenterXs(capture, line,
                    index == 0 ? null : stepCenterX(line, lineText, index - 1),
                    end + 1 == text.size() ? null : stepCenterX(line, lineText, end + 1));
            int readDotCount = 0;
            for (int runIndex = index; runIndex <= end; runIndex++)
                readDotCount += text.get(runIndex).equals("…") ? ellipsisDotCount : 1;
            // A dot can touch the letter before it: only a run past an ellipsis loses periods.
            boolean counted = dotCenterXs != null && dotCenterXs.size() >= 2 &&
                              (dotCenterXs.size() > readDotCount ||
                               dotCenterXs.size() < readDotCount &&
                               readDotCount > ellipsisDotCount);
            for (int runIndex = index; !counted && runIndex <= end; runIndex++) {
                LineCharacter character = lineText.characters().get(runIndex);
                characters.add(new LineCharacter(text.get(runIndex), character.step(),
                        character.lookAlikeLogits(), character.candidateLetterByScript(),
                        character.probability()));
            }
            for (int dot = 0; counted && dot < dotCenterXs.size(); dot++)
                characters.add(new LineCharacter(".",
                        (int) ((dotCenterXs.get(dot) - line.x()) / lineText.stepWidth()),
                        new float[0], Map.of(), lineText.characters().get(index).probability()));
            index = end;
        }
        return new LineText(lineText.scriptGroup(), lineText.engine(), characters,
                lineText.stepWidth(), lineText.confidence());
    }

    private static double stepCenterX(Rectangle line, LineText lineText, int index) {
        return line.x() + (lineText.characters().get(index).step() + 0.5) * lineText.stepWidth();
    }

    /** Null when ink other than dots is between the two centers. */
    private static List<Double> inkDotCenterXs(DesktopCapture capture, Rectangle line,
                                               Double fromCenterX, Double toCenterX) {
        int fromX = fromCenterX == null ? line.x() : (int) Math.ceil(fromCenterX);
        int toX = toCenterX == null ? line.x() + line.width() :
                (int) Math.min(line.x() + line.width(), Math.floor(toCenterX) + 1);
        int width = toX - fromX, height = line.height();
        if (width <= 0)
            return null;
        int backgroundColor = TextBlock.backgroundColor(capture, line);
        int words = (width + 63) >>> 6;
        long[] ink = new long[words * height];
        for (int y = 0; y < height; y++)
            for (int x = 0; x < width; x++)
                if (!TextBlock.blankColumn(capture, new Rectangle(fromX + x, line.y() + y, 1, 1),
                        fromX + x, backgroundColor))
                    ink[y * words + (x >>> 6)] |= 1L << x;
        List<Rectangle> pieces = ConnectedComponentFinder.boundingBoxes(ink, width, height, 1)
                .stream()
                .map(piece -> new Rectangle(fromX + piece.x(), line.y() + piece.y(),
                        piece.width(), piece.height()))
                .toList();
        List<Rectangle> characterPieces = pieces.stream()
                .filter(piece -> piece.x() == fromX && fromCenterX != null ||
                                 piece.x() + piece.width() == toX && toCenterX != null)
                .toList();
        List<Rectangle> dots = new ArrayList<>();
        for (Rectangle piece : pieces) {
            if (characterPieces.contains(piece))
                continue;
            if (piece.width() > maxDotWidthToLineHeightRatio * height ||
                piece.height() > maxDotHeightToWidthRatio * piece.width() + 1 ||
                piece.y() < line.y() + height / 2d)
                return null;
            // The dot of ج in ج.م is in the box of its letter.
            if (characterPieces.stream().noneMatch(characterPiece -> characterPiece.contains(
                    piece.x() + piece.width() / 2, piece.y() + piece.height() / 2)))
                dots.add(piece);
        }
        IntSummaryStatistics bottoms =
                dots.stream().mapToInt(dot -> dot.y() + dot.height()).summaryStatistics();
        IntSummaryStatistics heights =
                dots.stream().mapToInt(Rectangle::height).summaryStatistics();
        // A comma after a period is taller.
        if (bottoms.getMax() - bottoms.getMin() > 1 || heights.getMax() - heights.getMin() > 1)
            return null;
        return dots.stream().map(dot -> dot.x() + dot.width() / 2d).sorted().toList();
    }

    /** The model reads "_" in some wide gaps between words. A gap has only the background color
     *  in the column of the step, down to where an underscore can be. */
    private static LineText withoutGapUnderscores(DesktopCapture capture, Rectangle line,
                                                  LineText lineText) {
        if (!lineText.text().contains("_"))
            return lineText;
        Rectangle underscoreArea = new Rectangle(line.x(), line.y(), line.width(),
                Math.min(capture.scaledHeight() - line.y(), (int) Math.ceil(
                        (1 + maxUnderscoreDistanceToLineHeightRatio) * line.height())));
        int backgroundColor = TextBlock.backgroundColor(capture, underscoreArea);
        List<LineCharacter> characters = new ArrayList<>();
        for (LineCharacter character : lineText.characters()) {
            boolean gap = character.text().equals("_") && TextBlock.blankColumn(capture,
                    underscoreArea, (int) Math.min(line.x() + line.width() - 1,
                            line.x() + (character.step() + 0.5) * lineText.stepWidth()),
                    backgroundColor);
            characters.add(gap ?
                    new LineCharacter(" ", character.step(), new float[0], Map.of(), 1) :
                    character);
        }
        return new LineText(lineText.scriptGroup(), lineText.engine(), characters,
                lineText.stepWidth(), lineText.confidence());
    }

    private LineText lineTextWithSurerWords(DesktopCapture capture, Rectangle line,
                                            LineText lineText, OcrEngine engine,
                                            ArrayPool arrayPool,
                                            Map<LineKey, LineText> lineTextByKey,
                                            Map<LineKey, ScriptGuess> scriptGuessByWordKey) {
        List<LineCharacter> characters = lineText.characters();
        if (lineText.scriptGroup() != ScriptGroup.LATIN_CYRILLIC &&
            lineText.scriptGroup() != ScriptGroup.KOREAN || characters.size() < 2 ||
            lineText.confidence() < minKeptConfidence)
            return lineText;
        List<Integer> stepGaps = new ArrayList<>();
        for (int characterIndex = 1; characterIndex < characters.size(); characterIndex++)
            stepGaps.add(characters.get(characterIndex).step() -
                         characters.get(characterIndex - 1).step());
        stepGaps.sort(null);
        double minUnreadStepCount =
                minUnreadInkToCharacterPitchRatio * stepGaps.get(stepGaps.size() / 2);
        int lastStep = (int) (line.width() / lineText.stepWidth());
        List<LineCharacter> result = new ArrayList<>();
        boolean replaced = false, otherScriptGroupWord = false, accurateLatinLineRead = false;
        int wordStartCharacterIndex = 0;
        for (int characterIndex = 0; characterIndex <= characters.size(); characterIndex++) {
            if (characterIndex < characters.size() &&
                !characters.get(characterIndex).text().isBlank())
                continue;
            List<LineCharacter> wordCharacters =
                    characters.subList(wordStartCharacterIndex, characterIndex);
            int fromStep = wordStartCharacterIndex == 0 ? -1 :
                    characters.get(wordStartCharacterIndex - 1).step();
            int toStep = characterIndex == characters.size() ? lastStep + 1 :
                    characters.get(characterIndex).step();
            // The Latin and Cyrillic model reads no letter or an unsure one in a word such as 深圳.
            // The FAST model can be sure of a period for the comma of 233,882.
            boolean unsureWord =
                    wordCharacters.stream().anyMatch(character ->
                            character.probability() < minKeptConfidence) ||
                    hasDigitSeparator(wordCharacters) ||
                    hasUnreadInk(capture, line, lineText, wordCharacters, fromStep, toStep,
                            minUnreadStepCount);
            WordReread wordReread = unsureWord ?
                    wordReread(capture, line, lineText, wordCharacters, fromStep, toStep,
                            engine, arrayPool, lineTextByKey, scriptGuessByWordKey) : keptWord;
            List<LineCharacter> surerWordCharacters = wordReread.characters();
            accurateLatinLineRead |= wordReread.accurateLatinLineRead() ||
                                     engine == OcrEngine.FAST && unsureWord &&
                                     lineText.confidence() < maxUnsureWordLineConfidence;
            result.addAll(surerWordCharacters == null ? wordCharacters : surerWordCharacters);
            replaced |= surerWordCharacters != null;
            otherScriptGroupWord |= surerWordCharacters != null && surerWordCharacters.stream()
                    .anyMatch(character -> Character.isLetter(character.text().codePointAt(0)) &&
                            !ScriptGroup.LATIN_CYRILLIC.letterScripts.contains(
                                    letterScript(character.text())));
            if (characterIndex < characters.size())
                result.add(characters.get(characterIndex));
            wordStartCharacterIndex = characterIndex + 1;
        }
        LineText accurateLineText = !accurateLatinLineRead || otherScriptGroupWord ||
                                    lineText.scriptGroup() != ScriptGroup.LATIN_CYRILLIC ? null :
                readLine(capture, line, pixels(capture, line), ScriptGroup.LATIN_CYRILLIC,
                        OcrEngine.ACCURATE, arrayPool, lineTextByKey);
        // The FAST model misreads some letters that it is sure of.
        if (accurateLineText != null && accurateLineText.confidence() > lineText.confidence())
            return withoutGluedSigns(withoutGapUnderscores(capture, line, accurateLineText),
                    lineText);
        return replaced ? new LineText(lineText.scriptGroup(), lineText.engine(), result,
                lineText.stepWidth(), lineText.confidence()) : lineText;
    }

    /** The ACCURATE model reads some icons beside a word as a sign glued to it, such as ▼ or ©. */
    private static LineText withoutGluedSigns(LineText accurateLineText, LineText fastLineText) {
        List<String> fastText = fastLineText.text();
        List<LineCharacter> keptCharacters = new ArrayList<>();
        for (int index = 0; index < accurateLineText.characters().size(); index++) {
            String character = accurateLineText.characters().get(index).text();
            if (!isSymbolOrBullet(character) ||
                !isGluedSign(accurateLineText.text(), index) ||
                IntStream.range(0, fastText.size())
                         .anyMatch(fastIndex -> fastText.get(fastIndex).equals(character) &&
                                                isGluedSign(fastText, fastIndex)))
                keptCharacters.add(accurateLineText.characters().get(index));
        }
        return new LineText(accurateLineText.scriptGroup(), accurateLineText.engine(),
                keptCharacters, accurateLineText.stepWidth(), accurateLineText.confidence());
    }

    private static boolean isGluedSign(List<String> text, int index) {
        boolean wordStart = index == 0 || text.get(index - 1).isBlank();
        boolean wordEnd = index + 1 == text.size() || text.get(index + 1).isBlank();
        return wordStart && !wordEnd &&
               Character.isLetterOrDigit(text.get(index + 1).codePointAt(0)) ||
               wordEnd && !wordStart &&
               Character.isLetterOrDigit(text.get(index - 1).codePointAt(0));
    }

    private static boolean isSymbolOrBullet(String character) {
        int type = Character.getType(character.codePointAt(0));
        return character.equals("•") || type == Character.MATH_SYMBOL ||
               type == Character.CURRENCY_SYMBOL || type == Character.MODIFIER_SYMBOL ||
               type == Character.OTHER_SYMBOL;
    }

    /** A period or a comma between two digits. */
    private static boolean hasDigitSeparator(List<LineCharacter> characters) {
        for (int index = 1; index + 1 < characters.size(); index++)
            if ((characters.get(index).text().equals(".") ||
                 characters.get(index).text().equals(",")) &&
                Character.isDigit(characters.get(index - 1).text().codePointAt(0)) &&
                Character.isDigit(characters.get(index + 1).text().codePointAt(0)))
                return true;
        return false;
    }

    private static double letterAndDigitConfidence(List<LineCharacter> characters) {
        return characters.stream()
                         .filter(character -> Character.isLetterOrDigit(
                                 character.text().codePointAt(0)))
                         .mapToDouble(LineCharacter::probability)
                         .average()
                         .orElse(minKeptConfidence);
    }

    private static boolean hasUnreadInk(DesktopCapture capture, Rectangle line, LineText lineText,
                                        List<LineCharacter> wordCharacters, int fromStep,
                                        int toStep, double minUnreadStepCount) {
        int previousStep = fromStep;
        for (int characterIndex = 0; characterIndex <= wordCharacters.size(); characterIndex++) {
            int step = characterIndex < wordCharacters.size() ?
                    wordCharacters.get(characterIndex).step() : toStep;
            if (step - previousStep - 1 >= minUnreadStepCount) {
                int backgroundColor = TextBlock.backgroundColor(capture, line);
                int inkedStepCount = 0;
                for (int unreadStep = previousStep + 1; unreadStep < step; unreadStep++)
                    if (!TextBlock.blankColumn(capture, line, (int) Math.min(
                            line.x() + line.width() - 1,
                            line.x() + (unreadStep + 0.5) * lineText.stepWidth()),
                            backgroundColor) &&
                        ++inkedStepCount >= minUnreadStepCount)
                        return true;
            }
            previousStep = step;
        }
        return false;
    }

    private WordReread wordReread(DesktopCapture capture, Rectangle line, LineText lineText,
                                  List<LineCharacter> wordCharacters, int fromStep, int toStep,
                                  OcrEngine engine, ArrayPool arrayPool,
                                  Map<LineKey, LineText> lineTextByKey,
                                  Map<LineKey, ScriptGuess> scriptGuessByWordKey) {
        double margin = wordMarginToLineHeightRatio * line.height();
        int left = (int) Math.max(0, fromStep < 0 ? line.x() - margin :
                line.x() + (fromStep + 0.5) * lineText.stepWidth());
        int right = (int) Math.min(capture.scaledWidth(),
                Math.ceil(line.x() + (toStep + 0.5) * lineText.stepWidth() +
                          (toStep * lineText.stepWidth() >= line.width() ? margin : 0)));
        if (right - left < line.height())
            return keptWord;
        Rectangle wordRectangle = new Rectangle(left, line.y(), right - left, line.height());
        byte[] wordPixels = pixels(capture, wordRectangle);
        LineKey wordKey = new LineKey(wordRectangle.width(), 1, engine, null, wordPixels);
        ScriptGuess scriptGuess = scriptGuessByWordKey.get(wordKey);
        if (scriptGuess == null)
            scriptGuess = lastScriptGuessByWordKey.get(wordKey);
        if (scriptGuess == null)
            scriptGuess = scriptGuess(input(capture, wordRectangle,
                    model(scriptResourcePath, false), 1, 0), arrayPool);
        scriptGuessByWordKey.put(wordKey, scriptGuess);
        if (!scriptGuess.hasText())
            return keptWord;
        if (scriptGuess.scriptGroup() == ScriptGroup.LATIN_CYRILLIC ||
            scriptGuess.scriptGroup() == ScriptGroup.KOREAN &&
            lineText.scriptGroup() == ScriptGroup.KOREAN)
            return engine != OcrEngine.FAST ? keptWord : new WordReread(
                    accurateWordCharacters(capture, line, lineText, wordCharacters, left, right,
                            scriptGuess.scriptGroup(), arrayPool, lineTextByKey),
                    scriptGuess.scriptGroup() == ScriptGroup.LATIN_CYRILLIC);
        LineText wordLineText = readLine(capture, wordRectangle, wordPixels,
                scriptGuess.scriptGroup(), engine, arrayPool, lineTextByKey);
        if (wordLineText.scriptGroup() == lineText.scriptGroup())
            return keptWord;
        List<LineCharacter> wordLineTextLetters =
                wordLineText.characters()
                            .stream()
                            .filter(character -> Character.isLetter(
                                    character.text().codePointAt(0)))
                            .toList();
        long groupLetterCount =
                wordLineTextLetters.stream()
                                   .filter(letter -> wordLineText.scriptGroup().letterScripts
                                           .contains(letterScript(letter.text())))
                                   .count();
        // The Thai model reads the ế of nếu as Thai marks around the Latin letters.
        // The Thai model reads для as ฒ and an unsure 3: the digits count too.
        // The punctuation of a word of another script can be unsure: ）looks like ).
        if (2 * groupLetterCount <= wordLineTextLetters.size() ||
            letterAndDigitConfidence(wordLineText.characters()) <=
            letterAndDigitConfidence(wordCharacters))
            // Then the word is Latin: the line takes the ACCURATE Latin read.
            return new WordReread(null, engine == OcrEngine.FAST);
        List<LineCharacter> characters = new ArrayList<>();
        for (LineCharacter character : wordLineText.characters()) {
            double centerX = left + (character.step() + 0.5) * wordLineText.stepWidth();
            characters.add(new LineCharacter(character.text(),
                    (int) ((centerX - line.x()) / lineText.stepWidth()), new float[0],
                    Map.of(), character.probability()));
        }
        return new WordReread(characters, false);
    }

    /**
     * The characters that the ACCURATE model reads between left and right in the line, when they
     * are surer. The FAST model reads Борис in an English line as 5opnc. A word read alone loses
     * the line around it. Null if the word keeps its characters.
     */
    private List<LineCharacter> accurateWordCharacters(DesktopCapture capture, Rectangle line,
                                                       LineText lineText,
                                                       List<LineCharacter> wordCharacters,
                                                       int left, int right,
                                                       ScriptGroup scriptGroup, ArrayPool arrayPool,
                                                       Map<LineKey, LineText> lineTextByKey) {
        LineText accurateLineText = withoutGapUnderscores(capture, line, readLine(capture, line,
                pixels(capture, line), scriptGroup, OcrEngine.ACCURATE, arrayPool,
                lineTextByKey));
        List<LineCharacter> characters = new ArrayList<>();
        for (LineCharacter character : accurateLineText.characters()) {
            double centerX = line.x() + (character.step() + 0.5) * accurateLineText.stepWidth();
            if (centerX >= left && centerX < right && !character.text().isBlank())
                characters.add(new LineCharacter(character.text(),
                        (int) ((centerX - line.x()) / lineText.stepWidth()),
                        character.lookAlikeLogits(), character.candidateLetterByScript(),
                        character.probability()));
        }
        if (characters.stream()
                      .noneMatch(character -> Character.isLetterOrDigit(
                              character.text().codePointAt(0))) ||
            letterAndDigitConfidence(characters) <= letterAndDigitConfidence(wordCharacters))
            return null;
        return characters;
    }

    /** The steps of the line where the model read the characters of a word. */
    private static List<Rectangle> characterRectangles(DesktopCapture capture, Rectangle line,
                                                       double[] centers, double stepWidth) {
        List<Rectangle> characterRectangles = new ArrayList<>();
        for (double center : centers)
            characterRectangles.add(capture.desktopRectangle(center - stepWidth / 2, line.y(),
                    center + stepWidth / 2, line.y() + line.height()));
        return characterRectangles;
    }

    /** The input has padColumnCount columns before and after the line. */
    private LineText modelLineText(DesktopCapture capture, Rectangle line, Tensor input,
                                   ScriptGroup scriptGroup, OcrEngine engine,
                                   RecognitionModel recognitionModel, int widthFactor,
                                   int padColumnCount, ArrayPool arrayPool) {
        Tensor lineInput = input.shape()[2] == recognitionModel.onnxModel().inputShape()[2] ?
                input : input(capture, line, recognitionModel.onnxModel(), widthFactor,
                padColumnCount);
        Tensor output = recognitionModel.onnxModel().run(lineInput, arrayPool);
        List<String> characters = recognitionModel.characters();
        int readWidth = readWidth(line, lineInput.shape()[2], widthFactor);
        int classCount = output.shape()[2];
        int stepColumnCount = lineInput.shape()[3] / output.shape()[1];
        int stepCount = (readWidth + 2 * padColumnCount + stepColumnCount - 1) / stepColumnCount;
        int padStepCount = padColumnCount / stepColumnCount;
        int lineStepCount = (readWidth + stepColumnCount - 1) / stepColumnCount;
        int[] classIndexes = new int[stepCount];
        for (int step = 0; step < stepCount; step++)
            classIndexes[step] =
                    OnnxModel.largestIndex(output.data(), step * classCount, classCount);
        List<LineCharacter> lineCharacters =
                lineCharacters(output.data(), classIndexes, classCount, characters, scriptGroup);
        // A picture read as an unsure line keeps its classes.
        if (confidence(lineCharacters) >= minKeptConfidence &&
            readSpreadCharacters(output.data(), classIndexes, classCount, characters))
            lineCharacters = lineCharacters(output.data(), classIndexes, classCount, characters,
                    scriptGroup);
        // Some bold Thai and Arabic fonts have letters that look like Latin letters.
        boolean thaiOrArabic = scriptGroup == ScriptGroup.THAI || scriptGroup == ScriptGroup.ARABIC;
        for (int index = 1; thaiOrArabic && index + 1 < lineCharacters.size(); index++) {
            Character.UnicodeScript script =
                    Character.UnicodeScript.of(lineCharacters.get(index - 1).text().codePointAt(0));
            if (Character.UnicodeScript.of(lineCharacters.get(index).text().codePointAt(0)) ==
                Character.UnicodeScript.LATIN && scriptGroup.letterScripts.contains(script) &&
                Character.UnicodeScript.of(lineCharacters.get(index + 1).text().codePointAt(0)) ==
                script) {
                int step = lineCharacters.get(index).step(), bestClassIndex = -1;
                for (int classIndex = 1; classIndex < classCount - 1; classIndex++) {
                    int classCodePoint = characters.get(classIndex - 1).codePointAt(0);
                    if (Character.UnicodeScript.of(classCodePoint) == script &&
                        (bestClassIndex < 0 || output.data()[step * classCount + classIndex] >
                                               output.data()[step * classCount + bestClassIndex]))
                        bestClassIndex = classIndex;
                }
                lineCharacters.set(index, new LineCharacter(characters.get(bestClassIndex - 1),
                        step, new float[0], Map.of(), lineCharacters.get(index).probability()));
            }
        }
        arrayPool.add(output.data());
        for (int index = 0; padStepCount > 0 && index < lineCharacters.size(); index++) {
            LineCharacter character = lineCharacters.get(index);
            lineCharacters.set(index, new LineCharacter(character.text(),
                    Math.clamp(character.step() - padStepCount, 0, lineStepCount - 1),
                    character.lookAlikeLogits(), character.candidateLetterByScript(),
                    character.probability()));
        }
        return new LineText(scriptGroup, engine, lineCharacters,
                (double) stepColumnCount * line.width() / readWidth,
                confidence(lineCharacters));
    }

    private static double confidence(List<LineCharacter> lineCharacters) {
        double probabilitySum = 0;
        for (LineCharacter character : lineCharacters)
            probabilitySum += character.probability();
        return lineCharacters.isEmpty() ? 0 : probabilitySum / lineCharacters.size();
    }

    private static List<LineCharacter> lineCharacters(float[] logits, int[] classIndexes,
                                                      int classCount, List<String> characters,
                                                      ScriptGroup scriptGroup) {
        List<LineCharacter> lineCharacters = new ArrayList<>();
        int previousClassIndex = 0;
        for (int step = 0; step < classIndexes.length; step++) {
            int classIndex = classIndexes[step];
            if (classIndex != 0 && classIndex != previousClassIndex) {
                String character =
                        classIndex == classCount - 1 ? " " : characters.get(classIndex - 1);
                boolean latinCyrillicLetter = scriptGroup == ScriptGroup.LATIN_CYRILLIC &&
                                              Character.isLetter(character.codePointAt(0));
                Map<Character.UnicodeScript, Integer> candidateClassIndexByScript =
                        new HashMap<>();
                int stepLogitIndex = step * classCount;
                double sum = 0;
                for (int otherClassIndex = 0; otherClassIndex < classCount; otherClassIndex++) {
                    float difference = logits[step * classCount + otherClassIndex] -
                                       logits[step * classCount + classIndex];
                    if (difference > -maxLogitDistance)
                        sum += Math.exp(difference);
                    if (latinCyrillicLetter && difference >= -maxCandidateLetterLogitDistance &&
                        otherClassIndex != classIndex && otherClassIndex != 0 &&
                        otherClassIndex != classCount - 1) {
                        String otherCharacter = characters.get(otherClassIndex - 1);
                        Character.UnicodeScript otherScript = letterScript(otherCharacter);
                        if (Character.isLetter(otherCharacter.codePointAt(0)) &&
                            otherScript != letterScript(character) &&
                            scriptGroup.letterScripts.contains(otherScript))
                            candidateClassIndexByScript.merge(otherScript, otherClassIndex,
                                    (candidateClassIndex, newClassIndex) ->
                                            logits[stepLogitIndex + newClassIndex] >
                                            logits[stepLogitIndex + candidateClassIndex] ?
                                                    newClassIndex : candidateClassIndex);
                    }
                }
                double probability = 1 / sum;
                Map<Character.UnicodeScript, String> candidateLetterByScript = new HashMap<>();
                candidateClassIndexByScript.forEach((script, candidateClassIndex) ->
                        candidateLetterByScript.put(script,
                                characters.get(candidateClassIndex - 1)));
                String lookAlikes = scriptGroup == ScriptGroup.LATIN_CYRILLIC ?
                        TextContextModel.lookAlikes(character) : "";
                float[] lookAlikeLogits = new float[lookAlikes.length()];
                for (int index = 0; index < lookAlikeLogits.length; index++)
                    lookAlikeLogits[index] = logits[step * classCount + 1 +
                            characters.indexOf(lookAlikes.substring(index, index + 1))];
                lineCharacters.add(new LineCharacter(character, step, lookAlikeLogits,
                        candidateLetterByScript, probability));
            }
            previousClassIndex = classIndex;
        }
        return lineCharacters;
    }

    /** The classes of the spread letters and digits change in classIndexes; whether one did. */
    private static boolean readSpreadCharacters(float[] logits, int[] classIndexes, int classCount,
                                                List<String> characters) {
        boolean read = false;
        for (int step = 0; step + 1 < classIndexes.length; step++) {
            if (classIndexes[step] != 0 || classIndexes[step + 1] != 0)
                continue;
            int spreadClassIndex = secondClassIndex(logits, step * classCount, classCount);
            if (spreadClassIndex == classCount - 1 ||
                step > 0 && classIndexes[step - 1] == spreadClassIndex ||
                step + 2 < classIndexes.length && classIndexes[step + 2] == spreadClassIndex ||
                !Character.isLetterOrDigit(characters.get(spreadClassIndex - 1).codePointAt(0)) ||
                secondClassIndex(logits, (step + 1) * classCount, classCount) != spreadClassIndex)
                continue;
            int nextStep = step + 2;
            while (nextStep < classIndexes.length && classIndexes[nextStep] == 0)
                nextStep++;
            if (nextStep == classIndexes.length || classIndexes[nextStep] == classCount - 1 ||
                !Character.isLetterOrDigit(
                        characters.get(classIndexes[nextStep] - 1).codePointAt(0)))
                continue;
            double firstToBlank = Math.exp(logits[step * classCount + spreadClassIndex] -
                                           logits[step * classCount]);
            double nextToBlank = Math.exp(logits[(step + 1) * classCount + spreadClassIndex] -
                                          logits[(step + 1) * classCount]);
            // The reads that hold the character are likelier than the blank read.
            if ((1 + firstToBlank) * (1 + nextToBlank) <= 2)
                continue;
            double first = firstToBlank / blankStepSum(logits, step * classCount, classCount);
            double next =
                    nextToBlank / blankStepSum(logits, (step + 1) * classCount, classCount);
            classIndexes[first >= next ? step : step + 1] = spreadClassIndex;
            read = true;
            step++;
        }
        return read;
    }

    /** The second class of a step whose best class is blank. */
    private static int secondClassIndex(float[] logits, int offset, int classCount) {
        int second = 1;
        for (int classIndex = 2; classIndex < classCount; classIndex++)
            if (logits[offset + classIndex] > logits[offset + second])
                second = classIndex;
        return second;
    }

    private static double blankStepSum(float[] logits, int offset, int classCount) {
        double sum = 0;
        for (int classIndex = 0; classIndex < classCount; classIndex++)
            sum += Math.exp(logits[offset + classIndex] - logits[offset]);
        return sum;
    }

    /** 3 and З look alike in every font, so a run of only these is digits. */
    private static List<String> oneScriptPerRun(List<String> text,
                                                List<LineCharacter> characters,
                                                Map<String, Map<Character.UnicodeScript, String>>
                                                        votingLookAlikeByScriptByLetter,
                                                Character.UnicodeScript captureLetterScript) {
        Character.UnicodeScript lineScript = mostVotedScript(
                voteByScript(text, votingLookAlikeByScriptByLetter), captureLetterScript);
        Map<Character.UnicodeScript, Integer> lineVoteByScript =
                voteByScriptWithCandidateLetters(text, characters,
                        votingLookAlikeByScriptByLetter, lineScript);
        List<String> result = new ArrayList<>(text);
        for (int start = 0, end; start < text.size(); start = end + 1) {
            boolean digits = true;
            for (end = start; end < text.size() &&
                              (Character.isLetter(text.get(end).codePointAt(0)) ||
                               text.get(end).equals("3")); end++)
                digits &= text.get(end).equals("3") || text.get(end).equals("З");
            if (end == start)
                continue;
            int wordStart = start, wordEnd = end;
            while (wordStart > 0 && !text.get(wordStart - 1).isBlank())
                wordStart--;
            while (wordEnd < text.size() && !text.get(wordEnd).isBlank())
                wordEnd++;
            Set<Character.UnicodeScript> readLetterScripts = new HashSet<>();
            for (String letter : text.subList(start, end))
                readLetterScripts.add(letterScript(letter));
            // The model reads acronyms such as BBC and TOP in Cyrillic too.
            boolean latinCapitals = captureLetterScript == Character.UnicodeScript.LATIN &&
                                    end - start >= 2 &&
                                    text.subList(start, end)
                                        .stream()
                                        .allMatch(OnnxTextRecognizer::canBeLatinCapital);
            Character.UnicodeScript undecidedRunScript =
                    latinCapitals ? Character.UnicodeScript.LATIN :
                    readLetterScripts.size() == 1 ? readLetterScripts.iterator().next() :
                            captureLetterScript;
            Map<Character.UnicodeScript, Integer> runVoteByScript =
                    voteByScriptWithCandidateLetters(text.subList(start, end),
                            characters.subList(start, end), votingLookAlikeByScriptByLetter,
                            lineScript);
            Map<Character.UnicodeScript, Integer> wordVoteByScript =
                    voteByScriptWithCandidateLetters(text.subList(wordStart, wordEnd),
                            characters.subList(wordStart, wordEnd),
                            votingLookAlikeByScriptByLetter, lineScript);
            Character.UnicodeScript runScript = mostVotedScript(runVoteByScript,
                    mostVotedScript(wordVoteByScript,
                            mostVotedScript(lineVoteByScript, undecidedRunScript)));
            for (int index = start; index < end; index++) {
                String lookAlike = lookAlikeByScriptByLetter.getOrDefault(text.get(index), Map.of())
                                                            .get(runScript);
                String candidateLetter =
                        characters.get(index).candidateLetterByScript().get(runScript);
                // For the Macedonian ѕ, read as s, the candidate з loses to the look-alike ѕ.
                if (lookAlike == null && candidateLetter != null) {
                    int letterCodePoint = text.get(index).codePointAt(0);
                    lookAlike = Character.isUpperCase(letterCodePoint) ?
                            candidateLetter.toUpperCase(Locale.ROOT) :
                            Character.isLowerCase(letterCodePoint) ?
                                    candidateLetter.toLowerCase(Locale.ROOT) : candidateLetter;
                }
                if (digits)
                    result.set(index, "3");
                else if (lookAlike != null)
                    result.set(index, lookAlike);
            }
        }
        return result;
    }

    private static boolean canBeLatinCapital(String letter) {
        return Character.isUpperCase(letter.codePointAt(0)) &&
               (letterScript(letter) == Character.UnicodeScript.LATIN ||
                lookAlikeByScriptByLetter.getOrDefault(letter, Map.of())
                                         .containsKey(Character.UnicodeScript.LATIN));
    }

    private List<String> likeliestLookAlikes(List<String> text,
                                             List<LineCharacter> lineCharacters) {
        List<String> result = new ArrayList<>(text);
        for (int index = 0; index < text.size(); index++) {
            LineCharacter lineCharacter = lineCharacters.get(index);
            if (lineCharacter.lookAlikeLogits().length > 0 &&
                text.get(index).equals(lineCharacter.text()))
                result.set(index, contextModel.likeliestLookAlike(text, index,
                        lineCharacter.lookAlikeLogits()));
        }
        return result;
    }

    /** The characters with each ť before an apostrophe as t: the caron of ť looks like an
     *  apostrophe. */
    private static List<String> tBeforeApostrophes(List<String> text) {
        List<String> result = new ArrayList<>(text);
        for (int index = 0; index + 1 < text.size(); index++)
            if (text.get(index).equals("ť") &&
                (text.get(index + 1).equals("’") || text.get(index + 1).equals("'")))
                result.set(index, "t");
        return result;
    }

    /** The sizeCaseLetters of a Cyrillic word take the case of its other letters. A line of only
     *  such letters takes the case of the lines of its row. */
    private static List<List<String>> casedTexts(List<Rectangle> lines, List<LineText> lineTexts) {
        List<List<String>> wordCasedTexts = lineTexts.stream().map(lineText ->
                lineText.scriptGroup() != ScriptGroup.LATIN_CYRILLIC ? lineText.text() :
                wordCasedText(lineText.text())).toList();
        List<List<String>> casedTexts = new ArrayList<>(wordCasedTexts);
        for (int index = 0; index < wordCasedTexts.size(); index++) {
            List<String> text = wordCasedTexts.get(index);
            if (lineTexts.get(index).scriptGroup() != ScriptGroup.LATIN_CYRILLIC ||
                !isSizeCase(text) || isTitleCase(text))
                continue;
            Rectangle line = lines.get(index);
            boolean rowCapitals = false, rowLowercase = false;
            for (int otherIndex = 0; otherIndex < wordCasedTexts.size(); otherIndex++) {
                Rectangle otherLine = lines.get(otherIndex);
                if (Math.abs(line.y() + line.height() / 2d - otherLine.y() -
                             otherLine.height() / 2d) <=
                    line.height() * allowedCenterDistanceToLineHeightRatio &&
                    Math.abs(line.height() - otherLine.height()) <=
                    Math.max(line.height(), otherLine.height()) *
                    allowedHeightDifferenceToLineHeightRatio &&
                    lineTexts.get(otherIndex).scriptGroup() == ScriptGroup.LATIN_CYRILLIC &&
                    !isSizeCase(wordCasedTexts.get(otherIndex)))
                    for (String character : wordCasedTexts.get(otherIndex))
                        if (isCased(character)) {
                            rowCapitals |= Character.isUpperCase(character.codePointAt(0));
                            rowLowercase |= !Character.isUpperCase(character.codePointAt(0));
                        }
            }
            boolean capitals = rowCapitals;
            if (rowCapitals != rowLowercase)
                casedTexts.set(index, text.stream().map(character -> capitals ?
                        character.toUpperCase(Locale.ROOT) :
                        character.toLowerCase(Locale.ROOT)).toList());
        }
        return casedTexts;
    }

    /** The models read some curly quotes of small text as straight ones. */
    private static List<List<String>> pairedQuoteTexts(List<Rectangle> lines,
                                                       List<LineText> lineTexts,
                                                       List<List<String>> texts) {
        int sixClosingCount = 0, nineClosingCount = 0;
        for (List<String> text : texts)
            for (int index = 1; index < text.size(); index++)
                if (Character.isLetterOrDigit(text.get(index - 1).codePointAt(0)) ||
                    ".,!?…".contains(text.get(index - 1))) {
                    sixClosingCount += text.get(index).equals("“") ? 1 : 0;
                    nineClosingCount += text.get(index).equals("”") ? 1 : 0;
                }
        String lowOpeningClosing = sixClosingCount > nineClosingCount ? "“" : "”";
        List<List<String>> pairedQuoteTexts = new ArrayList<>();
        for (List<String> text : texts)
            pairedQuoteTexts.add(new ArrayList<>(text));
        List<Integer> readingOrder = IntStream.range(0, lines.size()).boxed().sorted(
                Comparator.comparingInt((Integer index) -> lines.get(index).y() +
                                                           lines.get(index).height() / 2)
                          .thenComparingInt(index -> lines.get(index).x())).toList();
        // A quotation can go on in the next line.
        String opening = null;
        for (int lineIndex : readingOrder) {
            List<String> text = pairedQuoteTexts.get(lineIndex);
            if (lineTexts.get(lineIndex).scriptGroup() == ScriptGroup.ARABIC)
                continue;
            boolean curlyApostrophe = false;
            for (int index = 1; index < text.size(); index++)
                curlyApostrophe |= text.get(index).equals("’") &&
                                   Character.isLetterOrDigit(text.get(index - 1).codePointAt(0));
            for (int index = 0; index < text.size(); index++) {
                String character = text.get(index);
                boolean afterLetter = index > 0 &&
                        Character.isLetterOrDigit(text.get(index - 1).codePointAt(0));
                boolean beforeLetter = index + 1 < text.size() &&
                        Character.isLetterOrDigit(text.get(index + 1).codePointAt(0));
                if (character.equals("„") || character.equals("“") && !afterLetter)
                    opening = character;
                else if (character.equals("”") || character.equals("“"))
                    opening = null;
                else if (character.equals("\"")) {
                    boolean opens = !afterLetter && beforeLetter;
                    if (opening != null && !opens) {
                        text.set(index, opening.equals("„") ? lowOpeningClosing : "”");
                        opening = null;
                    }
                    else if (opening == null && opens &&
                             text.subList(index + 1, text.size()).contains("”")) {
                        text.set(index, "“");
                        opening = "“";
                    }
                }
                else if (character.equals("'") && curlyApostrophe && afterLetter)
                    text.set(index, "’");
            }
        }
        return pairedQuoteTexts;
    }

    /** A letter with a diacritic above, such as й, is taller by it, and so is ґ by its upturn. */
    private static boolean isCyrillicSizeCaseLetter(String character) {
        String lowercase = character.toLowerCase(Locale.ROOT);
        return sizeCaseLetters.contains(lowercase) && !lowercase.equals("ґ") &&
               Character.UnicodeScript.of(lowercase.codePointAt(0)) ==
               Character.UnicodeScript.CYRILLIC &&
               Normalizer.normalize(lowercase, Normalizer.Form.NFD).length() == 1;
    }

    /** The model reads some lowercase letters of a word as capitals, and then often one after its
     *  first letter. */
    private static boolean isLowercaseCandidate(List<String> text, int index) {
        Predicate<String> lowercaseLookAlike = character ->
                Character.isUpperCase(character.codePointAt(0)) &&
                (sizeCaseLetters.contains(Normalizer.normalize(character.toLowerCase(Locale.ROOT),
                        Normalizer.Form.NFD).substring(0, 1)) ||
                 dottedLowercaseByCapital.containsKey(character));
        if (!lowercaseLookAlike.test(text.get(index)))
            return false;
        int start = index, end = index;
        while (start > 0 && !text.get(start - 1).isBlank())
            start--;
        while (end < text.size() && !text.get(end).isBlank())
            end++;
        return text.subList(start, end).stream()
                   .anyMatch(other -> Character.isLowerCase(other.codePointAt(0))) &&
               text.subList(firstLetterIndex(text, index) + 1, end).stream()
                   .anyMatch(lowercaseLookAlike);
    }

    /** The body rows of the characters of a line, and the ink tops of those that one run of ink
     *  holds alone. */
    private record LetterInk(int[] tops, int[] bottoms, int[] inkTops) {
    }

    private static LetterInk letterInk(DesktopCapture capture, Rectangle line, LineText lineText,
                                       List<String> text) {
        boolean[] ink = lineInk(capture, line);
        int width = line.width(), height = line.height();
        boolean[] inkColumns = new boolean[width];
        for (int x = 0; x < width; x++)
            for (int y = 0; y < height && !inkColumns[x]; y++)
                inkColumns[x] = ink[y * width + x];
        int[] tops = new int[text.size()], bottoms = new int[text.size()],
                inkTops = new int[text.size()];
        Arrays.fill(tops, -1);
        Arrays.fill(inkTops, -1);
        for (int start = 0, end; start < text.size(); start = end + 1) {
            for (end = start; end < text.size() && !text.get(end).isBlank(); end++)
                ;
            if (end == start)
                continue;
            int left = start == 0 ? 0 : (int) Math.round(
                    (lineText.characters().get(start - 1).step() + 0.5) * lineText.stepWidth());
            int right = end == text.size() ? width : (int) Math.round(
                    (lineText.characters().get(end).step() + 0.5) * lineText.stepWidth());
            // The steps of the model are only near the glyphs.
            List<int[]> runs = new ArrayList<>();
            for (int x = Math.max(0, left); x < Math.min(width, right); x++)
                if (inkColumns[x] && (runs.isEmpty() || runs.getLast()[1] != x))
                    runs.add(new int[]{x, x + 1});
                else if (inkColumns[x])
                    runs.getLast()[1] = x + 1;
            if (runs.size() == end - start) {
                for (int index = start; index < end; index++) {
                    int[] run = runs.get(index - start);
                    double center = (lineText.characters().get(index).step() + 0.5) *
                                    lineText.stepWidth();
                    // A glyph of two runs and two glyphs of one run keep the count.
                    if (runs.stream().anyMatch(other ->
                            other != run && center >= other[0] && center < other[1]))
                        continue;
                    setBodyRows(ink, width, run[0], run[1], tops, bottoms, index);
                    for (inkTops[index] = 0; !inkRow(ink, width, run[0], run[1], inkTops[index]);
                         inkTops[index]++)
                        ;
                }
                continue;
            }
            for (int[] run : runs) {
                List<Integer> runCharacterIndexes = new ArrayList<>();
                for (int index = start; index < end; index++) {
                    double center = (lineText.characters().get(index).step() + 0.5) *
                                    lineText.stepWidth();
                    if (center >= run[0] && center < run[1])
                        runCharacterIndexes.add(index);
                }
                if (runCharacterIndexes.size() == 1)
                    setBodyRows(ink, width, run[0], run[1], tops, bottoms,
                            runCharacterIndexes.getFirst());
            }
        }
        return new LetterInk(tops, bottoms, inkTops);
    }

    /** The first letter of a lowercase Cyrillic word as tall as a capital is a capital. */
    private static List<String> capitalCasedText(DesktopCapture capture, Rectangle line,
                                                 LineText lineText, List<String> text) {
        if (text.stream().noneMatch(OnnxTextRecognizer::isCyrillicSizeCaseLetter))
            return text;
        LetterInk letterInk = letterInk(capture, line, lineText, text);
        int[] tops = letterInk.tops(), bottoms = letterInk.bottoms();
        TextMetric metric = textMetric(text, tops, bottoms, 0, text.size());
        if (metric == null)
            return text;
        List<String> capitalCasedText = new ArrayList<>(text);
        for (int index = 0; index < text.size(); index++)
            if (tops[index] >= 0 && bottoms[index] >= metric.baseline() - 1 &&
                isCyrillicSizeCaseLetter(text.get(index)) &&
                Math.abs(tops[index] - metric.capTop()) < Math.abs(tops[index] - metric.xTop()) &&
                index == firstLetterIndex(text, index) && isLowercaseWordRest(text, index))
                capitalCasedText.set(index, text.get(index).toUpperCase(Locale.ROOT));
        return capitalCasedText;
    }

    /** A capital as tall as the x-height of its word is lowercase. */
    private static List<String> lowercasedText(DesktopCapture capture, Rectangle line,
                                               LineText lineText, List<String> text) {
        // The edge of the capture can hide the tops of a line.
        if (line.y() == 0 ||
            IntStream.range(0, text.size()).noneMatch(index -> isLowercaseCandidate(text, index)))
            return text;
        LetterInk letterInk = letterInk(capture, line, lineText, text);
        int[] tops = letterInk.tops(), bottoms = letterInk.bottoms(), inkTops = letterInk.inkTops();
        List<String> lowercasedText = new ArrayList<>(text);
        for (int start = 0, end; start < text.size(); start = end + 1) {
            for (end = start; end < text.size() && !text.get(end).isBlank(); end++)
                ;
            // A misread icon can set the capital height of a line.
            TextMetric metric = textMetric(text, tops, bottoms, start, end);
            if (metric == null)
                continue;
            for (int index = start; index < end; index++) {
                // A faint stroke can end the body of a capital at the x-height: only its dot makes
                // an I an i.
                boolean dotted = dottedLowercaseByCapital.containsKey(text.get(index));
                int top = dotted ? tops[index] : inkTops[index];
                if (inkTops[index] >= 0 && bottoms[index] >= metric.baseline() - 1 &&
                    (!dotted || inkTops[index] < tops[index]) &&
                    isLowercaseCandidate(text, index) &&
                    Math.abs(top - metric.xTop()) < Math.abs(top - metric.capTop()))
                    lowercasedText.set(index, dottedLowercaseByCapital.getOrDefault(
                            text.get(index), text.get(index).toLowerCase(Locale.ROOT)));
            }
        }
        return lowercasedText;
    }

    private record TextMetric(int baseline, int xTop, int capTop) {
    }

    private static TextMetric textMetric(List<String> text, int[] tops, int[] bottoms,
                                         int start, int end) {
        List<Integer> bottomList = new ArrayList<>();
        for (int index = start; index < end; index++)
            if (tops[index] >= 0)
                bottomList.add(bottoms[index]);
        if (bottomList.isEmpty())
            return null;
        bottomList.sort(null);
        int baseline = bottomList.get(bottomList.size() / 2);
        List<Integer> xTops = new ArrayList<>(), capTops = new ArrayList<>();
        for (int index = start; index < end; index++)
            if (tops[index] >= 0 && Math.abs(bottoms[index] - baseline) <= 1) {
                if (xHeightLetters.contains(text.get(index)))
                    xTops.add(tops[index]);
                else if (capHeightLetters.contains(text.get(index)))
                    capTops.add(tops[index]);
            }
        if (xTops.isEmpty())
            return null;
        xTops.sort(null);
        capTops.sort(null);
        int xTop = xTops.get(xTops.size() / 2);
        int capTop = !capTops.isEmpty() ? capTops.get(capTops.size() / 2) :
                (int) Math.round(baseline + 1 - capitalToXHeightRatio * (baseline + 1 - xTop));
        if (capTop >= xTop - 1)
            return null;
        return new TextMetric(baseline, xTop, capTop);
    }

    private static boolean isLowercaseWordRest(List<String> text, int firstLetterIndex) {
        int letterCount = 0;
        for (int other = firstLetterIndex + 1;
             other < text.size() && !text.get(other).isBlank(); other++)
            if (Character.isLetter(text.get(other).codePointAt(0))) {
                if (!Character.isLowerCase(text.get(other).codePointAt(0)))
                    return false;
                letterCount++;
            }
        return letterCount > 0;
    }

    private static int firstLetterIndex(List<String> text, int index) {
        int start = index;
        while (start > 0 && !text.get(start - 1).isBlank())
            start--;
        while (!Character.isLetter(text.get(start).codePointAt(0)))
            start++;
        return start;
    }

    /** The dot of an i and an accent stay out of the body. */
    private static void setBodyRows(boolean[] ink, int width, int left, int right, int[] tops,
                                    int[] bottoms, int index) {
        int bottom = ink.length / width - 1;
        while (bottom >= 0 && !inkRow(ink, width, left, right, bottom))
            bottom--;
        if (bottom < 0)
            return;
        int top = bottom;
        while (top > 0 && inkRow(ink, width, left, right, top - 1))
            top--;
        tops[index] = top;
        bottoms[index] = bottom;
    }

    private static boolean inkRow(boolean[] ink, int width, int left, int right, int y) {
        for (int x = left; x < right; x++)
            if (ink[y * width + x])
                return true;
        return false;
    }

    private static boolean[] lineInk(DesktopCapture capture, Rectangle line) {
        byte[] rgb = capture.scaledRgb();
        int[] luminances = new int[line.width() * line.height()];
        int[] luminanceCounts = new int[256];
        for (int y = 0; y < line.height(); y++)
            for (int x = 0; x < line.width(); x++) {
                int index =
                        bytesPerPixel * ((line.y() + y) * capture.scaledWidth() + line.x() + x);
                int luminance = ((rgb[index] & 0xff) * 299 + (rgb[index + 1] & 0xff) * 587 +
                                 (rgb[index + 2] & 0xff) * 114) / 1000;
                luminances[y * line.width() + x] = luminance;
                luminanceCounts[luminance]++;
            }
        int backgroundLuminance = 0;
        for (int luminance = 1; luminance < luminanceCounts.length; luminance++)
            if (luminanceCounts[luminance] > luminanceCounts[backgroundLuminance])
                backgroundLuminance = luminance;
        int maxLuminanceDistance = 0;
        for (int luminance : luminances)
            maxLuminanceDistance =
                    Math.max(maxLuminanceDistance, Math.abs(luminance - backgroundLuminance));
        // The faint edges of two glyphs touch.
        int minInkLuminanceDistance =
                Math.max(maxBackgroundLuminanceDistance, maxLuminanceDistance / 2);
        boolean[] ink = new boolean[luminances.length];
        for (int index = 0; index < luminances.length; index++)
            ink[index] = Math.abs(luminances[index] - backgroundLuminance) >
                         minInkLuminanceDistance;
        return ink;
    }

    private static List<String> wordCasedText(List<String> text) {
        List<String> casedText = new ArrayList<>(text);
        int start = 0;
        while (start < text.size()) {
            int end = start;
            while (end < text.size() && Character.isLetter(text.get(end).codePointAt(0)) &&
                   Character.UnicodeScript.of(text.get(end).codePointAt(0)) ==
                   Character.UnicodeScript.CYRILLIC)
                end++;
            boolean capitals = false, lowercase = false, shapeCapitals = false,
                    shapeLowercase = false;
            for (String character : text.subList(Math.min(start + 1, end), end))
                if (isCased(character)) {
                    boolean capital = Character.isUpperCase(character.codePointAt(0));
                    capitals |= capital;
                    lowercase |= !capital;
                    if (!sizeCaseLetters.contains(character.toLowerCase(Locale.ROOT))) {
                        shapeCapitals |= capital;
                        shapeLowercase |= !capital;
                    }
                }
            if (capitals && lowercase && shapeCapitals != shapeLowercase)
                for (int index = shapeCapitals ? start : start + 1; index < end; index++)
                    casedText.set(index, shapeCapitals ? text.get(index).toUpperCase(Locale.ROOT) :
                            text.get(index).toLowerCase(Locale.ROOT));
            start = Math.max(end, start + 1);
        }
        return casedText;
    }

    /** Whether the text has a letter with two cases, and all such letters are
     *  sizeCaseLetters. */
    private static boolean isSizeCase(List<String> text) {
        boolean cased = false;
        for (String character : text)
            if (isCased(character)) {
                if (!sizeCaseLetters.contains(character.toLowerCase(Locale.ROOT)))
                    return false;
                cased = true;
            }
        return cased;
    }

    /** Whether the first letter with two cases of the text is a capital, and the others are
     *  lowercase. */
    private static boolean isTitleCase(List<String> text) {
        int casedLetterCount = 0;
        for (String character : text)
            if (isCased(character)) {
                if (Character.isUpperCase(character.codePointAt(0)) != (casedLetterCount == 0))
                    return false;
                casedLetterCount++;
            }
        return casedLetterCount > 1;
    }

    private static boolean isCased(String character) {
        int codePoint = character.codePointAt(0);
        return Character.toUpperCase(codePoint) != Character.toLowerCase(codePoint);
    }

    /** The letters that only the first language writes, minus those that only the second
     *  writes, or else captureLeaning. */
    private static int leaning(List<String> characters, String firstOnlyLetters,
                               String secondOnlyLetters, int captureLeaning) {
        int leaning = 0;
        for (String character : characters)
            leaning += firstOnlyLetters.contains(character) ? 1 :
                    secondOnlyLetters.contains(character) ? -1 : 0;
        return leaning != 0 ? leaning : captureLeaning;
    }

    private static List<String> oneLatinOrthography(
            List<String> text, Map<OrthographyPair, Integer> captureLeaningByOrthographyPair) {
        List<String> result = text;
        for (OrthographyPair orthographyPair : latinOrthographyPairs)
            result = orthographyPair.oneOrthography(result,
                    captureLeaningByOrthographyPair.get(orthographyPair));
        return result;
    }

    /** Inside a word, the Persian and the Arabic forms of kaf and yeh look the same, as do most
     *  digits. */
    private static List<String> oneArabicOrthography(List<String> readText,
                                                     int capturePersianLeaning) {
        List<String> text = new ArrayList<>(readText);
        // Arabic puts no hamza over ة: a hamza before it is the Persian heh with hamza.
        for (int index = 0; index < text.size(); index++)
            if (text.get(index).equals("\u0629") &&
                index > 0 && text.get(index - 1).equals("\u0654"))
                text.set(index, "\u0647");
        int leaning = leaning(text, persianOrUrduOnlyLetters, arabicOnlyLetters,
                capturePersianLeaning);
        List<String> result = new ArrayList<>(text);
        for (int index = 0; index < text.size(); index++) {
            boolean beforeLetter = index + 1 < text.size() &&
                                   Character.isLetter(text.get(index + 1).codePointAt(0));
            // The model reads the heh with hamza that ends a Persian word as ة, as its hamza
            // alone, or as heh with a tanwin.
            if (leaning > 0)
                result.set(index, switch (text.get(index)) {
                    case "ك" -> "ک";
                    case "ي", "ى" -> "ی";
                    case "\u0629" -> atWordEnd(text, index) && !withArticle(text, index) ?
                            "\u0654\u0647" : "\u0629";
                    case "\u0654" -> beforeLetter &&
                                     !hamzaCarrierLetters.contains(text.get(index + 1)) ?
                            "\u0654\u0647" : "\u0654";
                    case "\u064B" -> beforeLetter && text.get(index + 1).equals("\u0647") ?
                            "\u0654" : "\u064B";
                    default -> otherDigit(text.get(index), '\u0660', '\u06F0');
                });
            else if (leaning < 0)
                result.set(index, switch (text.get(index)) {
                    case "ک" -> "ك";
                    case "ی" -> atWordEnd(text, index) ? "ى" : "ي";
                    default -> otherDigit(text.get(index), '\u06F0', '\u0660');
                });
        }
        return result;
    }

    private static String otherDigit(String character, char zero, char otherZero) {
        char digit = character.charAt(0);
        return character.length() == 1 && digit >= zero && digit <= zero + 9 ?
                String.valueOf((char) (otherZero + digit - zero)) : character;
    }

    /** Whether the letter at the index ends its word, in a line of right-to-left text read from
     *  left to right. */
    private static boolean atWordEnd(List<String> text, int index) {
        int left = index - 1;
        while (left >= 0 && Character.getType(text.get(left).codePointAt(0)) ==
                            Character.NON_SPACING_MARK)
            left--;
        return left < 0 || !Character.isLetter(text.get(left).codePointAt(0));
    }

    /** Whether the word at the index starts with the Arabic article ال, in a line of
     *  right-to-left text read from left to right. */
    private static boolean withArticle(List<String> text, int index) {
        int start = index;
        while (start + 1 < text.size() && !text.get(start + 1).isBlank())
            start++;
        return start > 0 && text.get(start).equals("ا") && text.get(start - 1).equals("ل");
    }

    /** The script of a letter, with 3 as Latin. */
    private static Character.UnicodeScript letterScript(String letter) {
        return letter.equals("3") ? Character.UnicodeScript.LATIN :
                Character.UnicodeScript.of(letter.codePointAt(0));
    }

    /** The look-alike of each letter of the groups in each other script of its group. */
    private static Map<String, Map<Character.UnicodeScript, String>>
            lookAlikeByScriptByLetterFromGroups(List<String> groups) {
        Map<String, Map<Character.UnicodeScript, String>> groupLookAlikeByScriptByLetter =
                new HashMap<>();
        for (String group : groups)
            for (String letter : group.split(""))
                for (String lookAlike : group.split(""))
                    if (!lookAlike.equals(letter))
                        groupLookAlikeByScriptByLetter
                                .computeIfAbsent(letter, key -> new HashMap<>())
                                .put(letterScript(lookAlike), lookAlike);
        return groupLookAlikeByScriptByLetter;
    }

    /** The runs of letters of the text with a Cyrillic letter that has no look-alike and a Latin
     *  letter of variantFormLookAlikeGroups. The text recognition model read such runs in the
     *  Bulgarian or italic forms. */
    private static int variantFormRunCount(List<String> text) {
        int runCount = 0;
        boolean cyrillic = false, variantForm = false;
        for (String character : text) {
            if (Character.isLetter(character.codePointAt(0))) {
                cyrillic |= letterScript(character) == Character.UnicodeScript.CYRILLIC &&
                            !lookAlikeByScriptByLetter.containsKey(character);
                variantForm |= variantFormLookAlikeGroups.stream()
                                                         .anyMatch(group -> group.startsWith(
                                                                 character));
                continue;
            }
            if (cyrillic && variantForm)
                runCount++;
            cyrillic = false;
            variantForm = false;
        }
        return cyrillic && variantForm ? runCount + 1 : runCount;
    }

    /** The votes of the letters of the characters for each script that they can be in: their own
     *  and the scripts of their look-alikes. */
    private static Map<Character.UnicodeScript, Integer> voteByScript(
            List<String> characters,
            Map<String, Map<Character.UnicodeScript, String>> votingLookAlikeByScriptByLetter) {
        Map<Character.UnicodeScript, Integer> voteByScript = new HashMap<>();
        for (String character : characters) {
            if (!Character.isLetter(character.codePointAt(0)))
                continue;
            voteByScript.merge(letterScript(character), 1, Integer::sum);
            for (Character.UnicodeScript lookAlikeScript :
                    votingLookAlikeByScriptByLetter.getOrDefault(character, Map.of()).keySet())
                voteByScript.merge(lookAlikeScript, 1, Integer::sum);
        }
        return voteByScript;
    }

    private static Map<Character.UnicodeScript, Integer> voteByScriptWithCandidateLetters(
            List<String> text, List<LineCharacter> characters,
            Map<String, Map<Character.UnicodeScript, String>> votingLookAlikeByScriptByLetter,
            Character.UnicodeScript lineScript) {
        Map<Character.UnicodeScript, Integer> voteByScript =
                voteByScript(text, votingLookAlikeByScriptByLetter);
        for (int characterIndex = 0; characterIndex < text.size(); characterIndex++) {
            if (!Character.isLetter(text.get(characterIndex).codePointAt(0)))
                continue;
            Set<Character.UnicodeScript> lookAlikeScripts =
                    votingLookAlikeByScriptByLetter.getOrDefault(text.get(characterIndex),
                            Map.of()).keySet();
            // The other letters of a line pull the model to their script: Г for F in Ukrainian.
            for (Character.UnicodeScript candidateScript :
                    characters.get(characterIndex).candidateLetterByScript().keySet())
                if (candidateScript != lineScript && !lookAlikeScripts.contains(candidateScript))
                    voteByScript.merge(candidateScript, 1, Integer::sum);
        }
        return voteByScript;
    }

    /** The script of Latin, Cyrillic and Greek with the most votes. Of scripts with as many votes,
     *  the fallback, or else Latin, or else the first. Without votes, the fallback. */
    private static Character.UnicodeScript mostVotedScript(
            Map<Character.UnicodeScript, Integer> voteByScript,
            Character.UnicodeScript fallback) {
        List<Character.UnicodeScript> mostVotedScripts = new ArrayList<>();
        int mostVoteCount = 0;
        for (Character.UnicodeScript script : List.of(Character.UnicodeScript.LATIN,
                Character.UnicodeScript.CYRILLIC, Character.UnicodeScript.GREEK)) {
            int voteCount = voteByScript.getOrDefault(script, 0);
            if (voteCount > mostVoteCount) {
                mostVotedScripts.clear();
                mostVoteCount = voteCount;
            }
            if (voteCount == mostVoteCount && voteCount > 0)
                mostVotedScripts.add(script);
        }
        if (mostVotedScripts.isEmpty() || mostVotedScripts.contains(fallback))
            return fallback;
        return mostVotedScripts.contains(Character.UnicodeScript.LATIN) ?
                Character.UnicodeScript.LATIN : mostVotedScripts.getFirst();
    }

    private static ScriptGroup scriptGroup(Locale language) {
        if (language == null)
            return null;
        return switch (language.getLanguage()) {
            case "zh", "yue", "ja" -> ScriptGroup.CJK;
            case "ko" -> ScriptGroup.KOREAN;
            case "ar", "ars", "fa", "ur", "he" -> ScriptGroup.ARABIC;
            case "th" -> ScriptGroup.THAI;
            default -> ScriptGroup.LATIN_CYRILLIC;
        };
    }

    /**
     * The logical order of a word that the text recognition model read from left to right in a
     * line of right-to-left text. The runs of the word take the order of the Unicode
     * bidirectional algorithm, and the right-to-left runs are reversed.
     */
    private static String logical(String word) {
        Bidi bidi = new Bidi(word, Bidi.DIRECTION_RIGHT_TO_LEFT);
        int runCount = bidi.getRunCount();
        byte[] levels = new byte[runCount];
        Integer[] runs = new Integer[runCount];
        for (int run = 0; run < runCount; run++) {
            levels[run] = (byte) bidi.getRunLevel(run);
            runs[run] = run;
        }
        Bidi.reorderVisually(levels, 0, runs, 0, runCount);
        StringBuilder logical = new StringBuilder();
        for (int run : runs) {
            String text = word.substring(bidi.getRunStart(run), bidi.getRunLimit(run));
            logical.append(bidi.getRunLevel(run) % 2 == 0 ? text :
                    new StringBuilder(text).reverse());
        }
        return logical.toString();
    }

    /** The average distance between two characters next to each other in a word. */
    private static double characterWidth(List<String> text, double[] centers, Rectangle line) {
        double sum = 0;
        int count = 0;
        for (int index = 1; index < text.size(); index++)
            if (!text.get(index).isBlank() && !text.get(index - 1).isBlank()) {
                sum += centers[index] - centers[index - 1];
                count++;
            }
        return count == 0 ? line.height() * defaultCharacterWidthToLineHeightRatio : sum / count;
    }

    /**
     * The area of the capture scaled to width and height as OpenCV does it: bilinear, from the
     * centers of the pixels. The channels are in the blue, green, red order, each normalized with
     * its average and deviation. Each row has columnCount values: 0 before firstColumn and after
     * the width.
     */
    private static Tensor tensor(DesktopCapture capture, Rectangle area, int width, int height,
                                 int columnCount, int firstColumn, float[] averages,
                                 float[] deviations, OnnxModel model) {
        byte[] rgb = capture.scaledRgb();
        int captureWidth = capture.scaledWidth();
        float[] data = new float[3 * height * columnCount];
        int[] x0s = new int[width], x1s = new int[width];
        float[] xWeights = new float[width];
        for (int x = 0; x < width; x++) {
            double sourceX = Math.max(0, (x + 0.5) * area.width() / width - 0.5);
            x0s[x] = Math.min(area.width() - 1, (int) sourceX);
            x1s[x] = Math.min(area.width() - 1, x0s[x] + 1);
            xWeights[x] = (float) (sourceX - (int) sourceX);
        }
        model.overRange(height, (long) width * height, (fromY, toY) -> {
            for (int y = fromY; y < toY; y++) {
                double sourceY = Math.max(0, (y + 0.5) * area.height() / height - 0.5);
                int y0 = Math.min(area.height() - 1, (int) sourceY);
                int y1 = Math.min(area.height() - 1, y0 + 1);
                float yWeight = (float) (sourceY - (int) sourceY);
                int row0 = (area.y() + y0) * captureWidth + area.x();
                int row1 = (area.y() + y1) * captureWidth + area.x();
                for (int x = 0; x < width; x++) {
                    for (int channel = 0; channel < 3; channel++) {
                        int rgbChannel = 2 - channel;
                        float top =
                                (rgb[(row0 + x0s[x]) * bytesPerPixel + rgbChannel] & 0xff) *
                                (1 - xWeights[x]) +
                                (rgb[(row0 + x1s[x]) * bytesPerPixel + rgbChannel] & 0xff) *
                                xWeights[x];
                        float bottom =
                                (rgb[(row1 + x0s[x]) * bytesPerPixel + rgbChannel] & 0xff) *
                                (1 - xWeights[x]) +
                                (rgb[(row1 + x1s[x]) * bytesPerPixel + rgbChannel] & 0xff) *
                                xWeights[x];
                        float value = (top * (1 - yWeight) + bottom * yWeight) / 255;
                        data[(channel * height + y) * columnCount + firstColumn + x] =
                                (value - averages[channel]) / deviations[channel];
                    }
                }
            }
        });
        return new Tensor(new int[]{1, 3, height, columnCount}, data);
    }

    private static byte[] bytes(InputStream resourceStream) {
        try (resourceStream) {
            return resourceStream.readAllBytes();
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<String> characters(InputStream resourceStream) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(resourceStream,
                StandardCharsets.UTF_8))) {
            return reader.lines().toList();
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

}
