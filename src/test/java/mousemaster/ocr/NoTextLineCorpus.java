package mousemaster.ocr;

import mousemaster.platform.DesktopCapture;
import mousemaster.screen.Rectangle;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

import static mousemaster.platform.DesktopCapture.bytesPerPixel;

/**
 * Writes the lines without text of the script model of src/main/ocr-training/train_script.py. These
 * are the line boxes of the FAST engine on the pages of the captures that overlap no text and no
 * ignored area. {@code NoTextLineCorpus <output directory> <capture directory>...}: a capture
 * directory holds {@code pages/<worker>/<n>.png} with {@code <n>.tsv}, {@code <n>-all.tsv},
 * {@code <n>-ignore.tsv} and {@code <n>-ignore-all.tsv}. Their rows start with the left, top, right
 * and bottom of a box. The lines of a worker go to
 * {@code <output directory>/<capture directory name>-<worker>}, as {@code images/<n>-<index>.png}
 * and {@code labels.tsv}, with the text U+2400.
 */
public class NoTextLineCorpus {

    /** The lines taken from a page at most, at random: some pages are mostly icons. */
    private static final int maximumPageLineCount = 15;

    public static void main(String[] args) throws IOException {
        Path outputDirectory = Path.of(args[0]);
        Random random = new Random(3);
        for (int argument = 1; argument < args.length; argument++) {
            Path captureDirectory = Path.of(args[argument]);
            List<Path> workers;
            try (Stream<Path> paths = Files.list(captureDirectory.resolve("pages"))) {
                workers = paths.filter(Files::isDirectory).sorted().toList();
            }
            for (Path worker : workers) {
                Path directory = outputDirectory.resolve(
                        captureDirectory.getFileName() + "-" + worker.getFileName());
                List<String> labels = new ArrayList<>();
                List<Path> pages;
                try (Stream<Path> paths = Files.list(worker)) {
                    pages = paths.filter(path -> path.toString().endsWith(".png")).sorted()
                                 .toList();
                }
                for (Path page : pages)
                    labels.addAll(writeLines(page, directory, random));
                if (!labels.isEmpty())
                    Files.write(directory.resolve("labels.tsv"), labels);
                System.out.println(directory + ": " + labels.size() + " lines");
            }
        }
    }

    /** The labels of the lines without text of the page, written as images of the directory. */
    private static List<String> writeLines(Path page, Path directory, Random random)
            throws IOException {
        String name = page.getFileName().toString().replace(".png", "");
        List<Rectangle> areas = new ArrayList<>();
        for (String suffix : List.of(".tsv", "-all.tsv", "-ignore.tsv", "-ignore-all.tsv")) {
            Path file = page.resolveSibling(name + suffix);
            if (Files.exists(file))
                for (String row : Files.readAllLines(file)) {
                    String[] fields = row.split("\t");
                    int left = Integer.parseInt(fields[0]), top = Integer.parseInt(fields[1]);
                    areas.add(new Rectangle(left, top, Integer.parseInt(fields[2]) - left,
                            Integer.parseInt(fields[3]) - top));
                }
        }
        if (areas.isEmpty())
            return List.of();
        DesktopCapture capture = OnnxTextRecognizerTest.capture(page, 1);
        List<Rectangle> lines = new ArrayList<>(
                OnnxTextRecognizer.foundLineRectangles(capture, new ArrayList<>(),
                                          new ArrayList<>())
                .stream()
                .filter(line -> areas.stream()
                                     .allMatch(area -> line.intersection(area).isEmpty()))
                .toList());
        Collections.shuffle(lines, random);
        List<String> labels = new ArrayList<>();
        Files.createDirectories(directory.resolve("images"));
        for (Rectangle line : lines.subList(0, Math.min(maximumPageLineCount, lines.size()))) {
            BufferedImage image = new BufferedImage(line.width(), line.height(),
                    BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < line.height(); y++)
                for (int x = 0; x < line.width(); x++) {
                    int index =
                            ((line.y() + y) * capture.scaledWidth() + line.x() + x) * bytesPerPixel;
                    image.setRGB(x, y, (capture.scaledRgb()[index] & 0xff) << 16 |
                                       (capture.scaledRgb()[index + 1] & 0xff) << 8 |
                                       capture.scaledRgb()[index + 2] & 0xff);
                }
            String imagePath = "images/" + name + "-" + labels.size() + ".png";
            ImageIO.write(image, "png", directory.resolve(imagePath).toFile());
            labels.add(imagePath + "\t␀");
        }
        return labels;
    }

}
