package mousemaster.qt;

import org.junit.jupiter.api.Test;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Lz4Test {

    private static final int guardByteCount = 64;
    private static final byte guard = 0x5A;

    /** Decompresses between bytes that must not change. */
    private static byte[] decompressed(byte[] block, int byteCount) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment memory = arena.allocate(byteCount + 2 * guardByteCount).fill(guard);
            try {
                Lz4.decompress(block, memory.address() + guardByteCount, byteCount);
            } finally {
                for (int i = 0; i < guardByteCount; i++) {
                    assertEquals(guard, memory.get(ValueLayout.JAVA_BYTE, i));
                    assertEquals(guard, memory.get(ValueLayout.JAVA_BYTE,
                            guardByteCount + byteCount + i));
                }
            }
            return memory.asSlice(guardByteCount, byteCount).toArray(ValueLayout.JAVA_BYTE);
        }
    }

    private static byte[] compressed(Lz4.Compressor compressor, byte[] bytes) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment memory = arena.allocate(Math.max(1, bytes.length));
            MemorySegment.copy(bytes, 0, memory, ValueLayout.JAVA_BYTE, 0, bytes.length);
            return compressor.compress(memory.address(), bytes.length);
        }
    }

    /** Runs of one byte, of earlier bytes and of bytes that do not repeat. */
    private static byte[] randomBytes(Random random, int byteCount) {
        byte[] bytes = new byte[byteCount];
        for (int i = 0; i < byteCount; ) {
            int maxRunByteCount = random.nextInt(8) == 0 ? 3000 : 40;
            int end = Math.min(byteCount, i + 1 + random.nextInt(maxRunByteCount));
            int distance = 1 + random.nextInt(random.nextBoolean() ? 20 : 70_000);
            int kind = random.nextInt(3);
            for (; i < end; i++)
                bytes[i] = kind == 0 ? (byte) random.nextInt() :
                        kind == 1 && i >= distance ? bytes[i - distance] : 7;
        }
        return bytes;
    }

    @Test
    void aBlockOfTheFormatDecompresses() {
        byte[] block = {0x1F, 'a', 1, 0, 3, 0x50, 'b', 'c', 'd', 'e', 'f'};
        assertEquals("a".repeat(23) + "bcdef",
                new String(decompressed(block, 28), StandardCharsets.US_ASCII));
    }

    @Test
    void aBlockDecompressesToItsBytes() {
        Random random = new Random(1);
        Lz4.Compressor compressor = new Lz4.Compressor(200_000);
        for (int i = 0; i < 1_500; i++) {
            byte[] bytes = randomBytes(random, i < 200 ? i : random.nextInt(200_000));
            assertArrayEquals(bytes, decompressed(compressed(compressor, bytes), bytes.length));
        }
    }

    @Test
    void bytesThatRepeatTakeFewBytes() {
        assertTrue(compressed(new Lz4.Compressor(100_000), new byte[100_000]).length < 500);
    }

    @Test
    void anInvalidBlockWritesNothingOutsideItsTarget() {
        Random random = new Random(2);
        Lz4.Compressor compressor = new Lz4.Compressor(5_000);
        for (int i = 0; i < 20_000; i++) {
            byte[] bytes = randomBytes(random, random.nextInt(5_000));
            byte[] block = compressed(compressor, bytes);
            block[random.nextInt(block.length)] = (byte) random.nextInt();
            byte[] invalidBlock = Arrays.copyOf(block, block.length - random.nextInt(2));
            try {
                decompressed(invalidBlock, bytes.length);
            } catch (IllegalArgumentException | ArrayIndexOutOfBoundsException refused) {
            }
        }
    }

    @Test
    void aBlockOfAnotherByteCountIsRefused() {
        byte[] block = compressed(new Lz4.Compressor(1_000), new byte[1_000]);
        assertThrows(IllegalArgumentException.class, () -> decompressed(block, 999));
        assertThrows(IllegalArgumentException.class, () -> decompressed(block, 1_001));
    }

}
