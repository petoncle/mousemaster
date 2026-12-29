package mousemaster.platform.linux;

import mousemaster.screen.Rectangle;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

final class LinuxCursorTheme {

    private static final int imageType = 0xfffd0002;
    private static final int defaultSize = 24;

    private final LinuxSettingsPortal settingsPortal;
    private String lastThemeName;
    private ByteBuffer arrowFile;
    private final Map<Double, Rectangle> arrowRectangleBySize = new HashMap<>();

    LinuxCursorTheme(LinuxSettingsPortal settingsPortal) {
        this.settingsPortal = settingsPortal;
    }

    /** Relative to the hotspot. Null when no theme has an arrow, or when we cannot read it. */
    Rectangle arrowRectangle(double scale) {
        String themeName = System.getenv("XCURSOR_THEME");
        if (themeName == null || themeName.isEmpty())
            themeName = (String) settingsPortal.value(LinuxSettingsPortal.desktopInterfaceNamespace,
                    "cursor-theme");
        if (themeName == null)
            themeName = "default";
        if (!themeName.equals(lastThemeName)) {
            lastThemeName = themeName;
            arrowRectangleBySize.clear();
            Path arrowPath = arrowPath(themeName);
            try {
                arrowFile = arrowPath == null ? null :
                        ByteBuffer.wrap(Files.readAllBytes(arrowPath))
                                  .order(ByteOrder.LITTLE_ENDIAN);
            }
            catch (IOException e) {
                arrowFile = null;
            }
        }
        if (arrowFile == null)
            return null;
        String environmentSize = System.getenv("XCURSOR_SIZE");
        Integer themeSize = environmentSize != null && environmentSize.matches("[1-9]\\d{0,3}") ?
                Integer.valueOf(environmentSize) :
                (Integer) settingsPortal.value(LinuxSettingsPortal.desktopInterfaceNamespace,
                        "cursor-size");
        return arrowRectangleBySize.computeIfAbsent(
                (themeSize == null ? defaultSize : themeSize) * scale, this::readArrowRectangle);
    }

    private Rectangle readArrowRectangle(double size) {
        try {
            LinuxCursorImage arrowImage = readArrowImage(size);
            return arrowImage == null ? null : arrowImage.drawnRectangle();
        }
        catch (IndexOutOfBoundsException e) {
            // The file is shorter than its header says.
            return null;
        }
    }

    private LinuxCursorImage readArrowImage(double size) {
        Integer imageStart = null;
        double smallestDifference = Double.POSITIVE_INFINITY;
        int entryStart = arrowFile.getInt(4);
        for (int index = 0; index < arrowFile.getInt(12); index++, entryStart += 12) {
            double difference = Math.abs(arrowFile.getInt(entryStart + 4) - size);
            if (arrowFile.getInt(entryStart) == imageType && difference < smallestDifference) {
                smallestDifference = difference;
                imageStart = arrowFile.getInt(entryStart + 8);
            }
        }
        if (imageStart == null)
            return null;
        int width = arrowFile.getInt(imageStart + 16);
        int height = arrowFile.getInt(imageStart + 20);
        IntBuffer pixelBuffer = arrowFile.slice(imageStart + 36, 4 * width * height)
                                         .order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        int[] pixels = new int[pixelBuffer.remaining()];
        pixelBuffer.get(pixels);
        return new LinuxCursorImage(width, height, arrowFile.getInt(imageStart + 24),
                arrowFile.getInt(imageStart + 28), pixels);
    }

    private static Path arrowPath(String themeName) {
        List<Path> iconDirectories = iconDirectories();
        Deque<String> remainingNames = new ArrayDeque<>(List.of(themeName, "default"));
        Set<String> searchedNames = new HashSet<>();
        while (!remainingNames.isEmpty()) {
            String remainingName = remainingNames.removeFirst();
            if (!searchedNames.add(remainingName))
                continue;
            for (Path iconDirectory : iconDirectories) {
                Path themeDirectory = iconDirectory.resolve(remainingName);
                for (String arrowName : List.of("default", "left_ptr")) {
                    Path arrowPath = themeDirectory.resolve("cursors").resolve(arrowName);
                    if (Files.isRegularFile(arrowPath))
                        return arrowPath;
                }
                inheritedNames(themeDirectory).reversed().forEach(remainingNames::addFirst);
            }
        }
        return null;
    }

    private static List<Path> iconDirectories() {
        String home = System.getProperty("user.home");
        List<Path> iconDirectories = new ArrayList<>(
                List.of(Path.of(home, ".local/share/icons"), Path.of(home, ".icons")));
        String dataDirectories = System.getenv("XDG_DATA_DIRS");
        if (dataDirectories == null || dataDirectories.isEmpty())
            dataDirectories = "/usr/local/share:/usr/share";
        for (String dataDirectory : dataDirectories.split(":"))
            iconDirectories.add(Path.of(dataDirectory, "icons"));
        return iconDirectories;
    }

    private static List<String> inheritedNames(Path themeDirectory) {
        Path indexPath = themeDirectory.resolve("index.theme");
        if (!Files.isReadable(indexPath))
            return List.of();
        try (Stream<String> lines = Files.lines(indexPath, StandardCharsets.ISO_8859_1)) {
            return lines.filter(line -> line.matches("Inherits\\s*=.*"))
                        .flatMap(line -> Stream.of(
                                line.substring(line.indexOf('=') + 1).split("[,;]")))
                        .map(String::strip)
                        .toList();
        }
        catch (IOException | UncheckedIOException e) {
            return List.of();
        }
    }

}
