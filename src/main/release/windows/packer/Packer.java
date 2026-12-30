import org.tukaani.xz.FilterOptions;
import org.tukaani.xz.LZMA2Options;
import org.tukaani.xz.X86Options;
import org.tukaani.xz.XZOutputStream;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;

/** Compresses the libraries and the OCR models that PackedFiles unpacks. */
public class Packer {

    /** The path in the temp directory, and the bytes. */
    private record PackedFile(String path, byte[] bytes) {

        void pack(Path packedDirectory) {
            Path packedPath = packedDirectory.resolve(path + ".xz");
            try {
                Files.createDirectories(packedPath.getParent());
                LZMA2Options options = new LZMA2Options(9);
                options.setNiceLen(LZMA2Options.NICE_LEN_MAX);
                boolean library = path.endsWith(".dll");
                if (!library) {
                    options.setLcLp(0, 1);
                    options.setPb(1);
                }
                FilterOptions[] filters = library ?
                        new FilterOptions[] { new X86Options(), options } :
                        new FilterOptions[] { options };
                try (OutputStream stream = new XZOutputStream(Files.newOutputStream(packedPath),
                        filters)) {
                    stream.write(bytes);
                }
                System.out.printf("%-45s %6.2f -> %5.2f MB%n", path, bytes.length / 1e6,
                        Files.size(packedPath) / 1e6);
            }
            catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

    }

    private static byte[] unzippedBytes(Path path) throws IOException {
        try (GZIPInputStream stream = new GZIPInputStream(Files.newInputStream(path))) {
            return stream.readAllBytes();
        }
    }

    private static List<Path> list(Path directory, String regex) throws IOException {
        try (Stream<Path> paths = Files.list(directory)) {
            return paths.filter(path -> path.getFileName().toString().matches(regex))
                        .sorted()
                        .toList();
        }
    }

    /** Argument: the target directory. */
    public static void main(String[] args) throws Exception {
        Path targetDirectory = Path.of(args[0]), classes = targetDirectory.resolve("classes");
        List<PackedFile> files = new ArrayList<>();
        files.add(new PackedFile("onnx-text-recognizer.dll",
                Files.readAllBytes(targetDirectory.resolve("onnx-text-recognizer.dll"))));
        for (Path path : list(classes.resolve("qt/bin"), ".*\\.dll\\.gz"))
            files.add(new PackedFile(
                    "qt/bin/" + path.getFileName().toString().replace(".gz", ""),
                    unzippedBytes(path)));
        for (Path path : list(classes, "text-.*\\.(onnx|bin)"))
            files.add(new PackedFile(path.getFileName().toString(), Files.readAllBytes(path)));
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (PackedFile file : files) {
            digest.update(file.path.getBytes(StandardCharsets.UTF_8));
            digest.update(file.bytes);
        }
        Path packedDirectory = classes.resolve("packed");
        files.parallelStream().forEach(file -> file.pack(packedDirectory));
        List<String> lines = new ArrayList<>();
        lines.add(HexFormat.of().formatHex(digest.digest(), 0, 8));
        files.forEach(file -> lines.add(file.path));
        Files.write(packedDirectory.resolve("files.txt"), lines);
    }

}
