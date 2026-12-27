import org.tukaani.xz.LZMA2Options;
import org.tukaani.xz.LZMAOutputStream;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;

/** Writes the payload that launcher.c reads. */
public class Packer {

    private static final int pathLength = 64;

    /** The path in the temp directory, and the bytes. */
    private record PackedFile(String path, byte[] bytes) {
    }

    /** Files compressed as one, which an x86-64 filter prepares when they are libraries. */
    private record PackedStream(List<PackedFile> files, boolean libraries, int contextBits,
                                int positionBits, int matchPositionBits) {

        byte[] bytes() {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            files.forEach(file -> bytes.writeBytes(file.bytes));
            return bytes.toByteArray();
        }

        byte[] pack() {
            byte[] bytes = bytes();
            if (libraries)
                makeCallsAbsolute(bytes);
            ByteArrayOutputStream packed = new ByteArrayOutputStream();
            try {
                LZMA2Options options = new LZMA2Options(9);
                options.setDictSize(Math.max(LZMA2Options.DICT_SIZE_MIN,
                        Integer.highestOneBit(bytes.length) << 1));
                options.setLcLp(contextBits, positionBits);
                options.setPb(matchPositionBits);
                options.setNiceLen(LZMA2Options.NICE_LEN_MAX);
                try (LZMAOutputStream lzma = new LZMAOutputStream(packed, options, false)) {
                    lzma.write(bytes);
                }
            }
            catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return packed.toByteArray();
        }

    }

    /** Calls of one function then have the same bytes. The launcher makes them relative again. */
    private static void makeCallsAbsolute(byte[] bytes) {
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        for (int offset = 0; offset + 5 <= bytes.length; offset++) {
            if ((bytes[offset] & 0xFE) != 0xE8)
                continue;
            int target = buffer.getInt(offset + 1);
            int next = offset + 5;
            if (target >= -next && target < bytes.length)
                buffer.putInt(offset + 1, target < bytes.length - next ? target + next :
                        target - bytes.length);
            offset += 4;
        }
    }

    private static PackedFile file(String path, Path source) throws IOException {
        if (!source.toString().endsWith(".gz"))
            return new PackedFile(path, Files.readAllBytes(source));
        try (GZIPInputStream stream = new GZIPInputStream(Files.newInputStream(source))) {
            return new PackedFile(path, stream.readAllBytes());
        }
    }

    private static List<Path> list(Path directory, String regex) throws IOException {
        try (Stream<Path> paths = Files.walk(directory)) {
            return paths.filter(path -> path.getFileName().toString().matches(regex))
                        .sorted()
                        .toList();
        }
    }

    /** Arguments: the target directory, the name of the native image, the directory of the
     *  VCRUNTIME140 libraries, and the payload to write. */
    public static void main(String[] args) throws Exception {
        Path targetDirectory = Path.of(args[0]), classes = targetDirectory.resolve("classes");
        List<PackedFile> images = new ArrayList<>(List.of(
                file("mousemaster.dll", targetDirectory.resolve(args[1] + ".dll")),
                file("onnx-text-recognizer.dll",
                        targetDirectory.resolve("onnx-text-recognizer.dll"))));
        List<PackedFile> qtLibraries = new ArrayList<>();
        for (Path path : list(Path.of(args[2]), ".*\\.dll"))
            qtLibraries.add(file(path.getFileName().toString(), path));
        for (Path path : list(classes.resolve("qt"), ".*\\.dll\\.gz"))
            qtLibraries.add(file(classes.relativize(path).toString().replace(".gz", ""), path));
        List<PackedStream> streams = new ArrayList<>(List.of(
                new PackedStream(images, true, 3, 0, 2),
                new PackedStream(qtLibraries, true, 3, 0, 2)));
        for (Path path : list(classes, "text-.*\\.(onnx|bin)"))
            streams.add(new PackedStream(List.of(file(path.getFileName().toString(), path)),
                    false, 0, 1, 1));
        List<byte[]> packedStreams = streams.parallelStream().map(PackedStream::pack).toList();
        List<PackedFile> files =
                streams.stream().flatMap(stream -> stream.files.stream()).toList();
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (PackedFile file : files) {
            digest.update(file.path.getBytes(StandardCharsets.UTF_8));
            digest.update(file.bytes);
        }
        String id = HexFormat.of().formatHex(digest.digest(), 0, 8);
        ByteBuffer header = ByteBuffer.allocate(34 + 8 + 16 * streams.size() +
                                                (2 * pathLength + 4) * files.size())
                                      .order(ByteOrder.LITTLE_ENDIAN);
        header.put((id + "\0").getBytes(StandardCharsets.UTF_16LE));
        header.putInt(streams.size()).putInt(files.size());
        for (int index = 0; index < streams.size(); index++) {
            PackedStream stream = streams.get(index);
            header.putInt(packedStreams.get(index).length)
                  .putInt(stream.files.stream().mapToInt(file -> file.bytes.length).sum())
                  .putInt(stream.libraries ? 1 : 0)
                  .put((byte) stream.contextBits)
                  .put((byte) stream.positionBits)
                  .put((byte) stream.matchPositionBits)
                  .put((byte) 0);
        }
        for (PackedFile file : files)
            header.put(Arrays.copyOf(file.path.getBytes(StandardCharsets.UTF_16LE),
                          2 * pathLength))
                  .putInt(file.bytes.length);
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        payload.writeBytes(header.array());
        packedStreams.forEach(payload::writeBytes);
        Files.write(Path.of(args[3]), payload.toByteArray());
        for (int index = 0; index < streams.size(); index++)
            System.out.printf("%-45s %6.2f -> %5.2f MB%n",
                    streams.get(index).files.getFirst().path, streams.get(index).bytes().length / 1e6,
                    packedStreams.get(index).length / 1e6);
        System.out.printf("%s: packed %.2f MB%n", id, payload.size() / 1e6);
    }

}
