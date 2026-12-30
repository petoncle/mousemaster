package mousemaster.platform.windows;

import org.tukaani.xz.XZInputStream;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * The libraries and the OCR models of mousemaster.exe, which Packer.java compressed. The first start
 * of a build unpacks them in a directory of the temp directory, and deletes the directories of the
 * other builds that no instance uses.
 */
public final class PackedFiles {

    /** Kept open: Windows does not delete an open file, so no other build deletes the directory. */
    private static FileInputStream lock;

    private PackedFiles() {
    }

    /** The directory of the unpacked files. */
    public static Path unpack(Path tempDirectory) throws IOException {
        List<String> lines;
        try (InputStream stream = resourceStream("files.txt")) {
            lines = new String(stream.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
        }
        String buildId = lines.getFirst();
        Path directory = tempDirectory.resolve(buildId);
        if (!Files.exists(directory)) {
            Files.createDirectories(tempDirectory);
            deleteUnusedDirectories(tempDirectory);
            // The directory gets its name once it has all the files. When another instance is
            // first, its files are the same.
            Path unfinishedDirectory =
                    tempDirectory.resolve(buildId + "-" + ProcessHandle.current().pid());
            lines.stream().skip(1).parallel()
                 .forEach(path -> unpackFile(path, unfinishedDirectory.resolve(path)));
            Files.write(unfinishedDirectory.resolve("lock"), new byte[0]);
            try {
                Files.move(unfinishedDirectory, directory);
            }
            catch (FileAlreadyExistsException e) {
                deleteDirectory(unfinishedDirectory);
            }
        }
        lock = new FileInputStream(directory.resolve("lock").toFile());
        return directory;
    }

    private static InputStream resourceStream(String path) {
        return PackedFiles.class.getClassLoader().getResourceAsStream("packed/" + path);
    }

    private static void unpackFile(String path, Path file) {
        try (InputStream stream = new XZInputStream(resourceStream(path + ".xz"))) {
            Files.createDirectories(file.getParent());
            Files.copy(stream, file, StandardCopyOption.REPLACE_EXISTING);
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void deleteUnusedDirectories(Path tempDirectory) throws IOException {
        for (File directory : tempDirectory.toFile().listFiles())
            if (directory.getName().matches("[0-9a-f]{16}") &&
                new File(directory, "lock").delete())
                deleteDirectory(directory.toPath());
    }

    private static void deleteDirectory(Path directory) throws IOException {
        try (Stream<Path> paths = Files.walk(directory)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        }
    }

}
