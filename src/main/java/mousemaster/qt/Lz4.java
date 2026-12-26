package mousemaster.qt;

import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.util.Arrays;

/**
 * Blocks in the LZ4 format, which are sequences of new bytes and of a copy of earlier bytes. Bytes
 * are copied 8 at a time and past the end of a copy, without the checks of an array. So each
 * position is checked first: an invalid block is refused, and nothing is written outside the
 * target.
 * The native image is built with --sun-misc-unsafe-memory-access=allow. Without this option, each
 * access also checks whether Java has shown its warning, and decompression takes twice as long.
 */
final class Lz4 {

    private static final Unsafe unsafe = unsafe();
    private static final int minCopyByteCount = 4;
    /** A count that does not fit in the 4 bits of a token goes on in the next bytes. */
    private static final int maxTokenCount = 15;

    private static Unsafe unsafe() {
        try {
            Field field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            return (Unsafe) field.get(null);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    /** Writes the bytes at an address in native memory. */
    static void decompress(byte[] block, long address, int byteCount) {
        int in = 0;
        int inEnd = block.length;
        long out = address;
        long outEnd = address + byteCount;
        while (true) {
            int token = block[in++] & 0xFF;
            int newByteCount = token >>> 4;
            if (newByteCount < maxTokenCount && in <= inEnd - 18 && out <= outEnd - 32) {
                copy16(block, in, out);
                in += newByteCount;
                out += newByteCount;
            }
            else {
                if (newByteCount == maxTokenCount) {
                    int more;
                    do {
                        more = block[in++] & 0xFF;
                        newByteCount += more;
                    } while (more == 255);
                }
                if (newByteCount < 0 || newByteCount > inEnd - in || newByteCount > outEnd - out)
                    throw new IllegalArgumentException("Invalid new byte count " + newByteCount);
                int nextIn = in + newByteCount;
                long nextOut = out + newByteCount;
                for (; in <= Math.min(nextIn, inEnd - 16) && out < Math.min(nextOut, outEnd - 16);
                     in += 16, out += 16)
                    copy16(block, in, out);
                for (; out < nextOut; in++, out++)
                    unsafe.putByte(out, block[in]);
                in = nextIn;
                out = nextOut;
                if (in == inEnd) {
                    if (out != outEnd)
                        throw new IllegalArgumentException("Missing " + (outEnd - out) + " bytes");
                    return;
                }
            }
            int distance = block[in++] & 0xFF | (block[in++] & 0xFF) << 8;
            if (distance == 0 || distance > out - address)
                throw new IllegalArgumentException("Invalid distance " + distance);
            int copyByteCount = token & maxTokenCount;
            if (copyByteCount < maxTokenCount && distance >= 8 && out <= outEnd - 32) {
                copy16(out - distance, out);
                unsafe.putLong(out + 16, unsafe.getLong(out + 16 - distance));
                out += copyByteCount + minCopyByteCount;
                continue;
            }
            if (copyByteCount == maxTokenCount) {
                int more;
                do {
                    more = block[in++] & 0xFF;
                    copyByteCount += more;
                } while (more == 255);
            }
            copyByteCount += minCopyByteCount;
            if (copyByteCount < 0 || copyByteCount > outEnd - out)
                throw new IllegalArgumentException("Invalid copy byte count " + copyByteCount);
            long copyEnd = out + copyByteCount;
            if (distance < 8) {
                // The bytes repeat, so they are also the same at a multiple of the distance.
                for (long end = Math.min(copyEnd, out + 8); out < end; out++)
                    unsafe.putByte(out, unsafe.getByte(out - distance));
                distance *= (8 + distance - 1) / distance;
            }
            for (long end = Math.min(copyEnd, outEnd - 64); out < end; out += 64) {
                copy16(out - distance, out);
                copy16(out + 16 - distance, out + 16);
                copy16(out + 32 - distance, out + 32);
                copy16(out + 48 - distance, out + 48);
            }
            for (; out < copyEnd; out++)
                unsafe.putByte(out, unsafe.getByte(out - distance));
            out = copyEnd;
        }
    }

    private static void copy16(byte[] block, int in, long out) {
        long offset = Unsafe.ARRAY_BYTE_BASE_OFFSET + in;
        unsafe.putLong(out, unsafe.getLong(block, offset));
        unsafe.putLong(out + 8, unsafe.getLong(block, offset + 8));
    }

    /** Copies the first 8 bytes before it reads the next 8, which they can overlap. */
    private static void copy16(long source, long out) {
        unsafe.putLong(out, unsafe.getLong(source));
        unsafe.putLong(out + 8, unsafe.getLong(source + 8));
    }

    static final class Compressor {

        private static final int hashBitCount = 13;
        private static final int maxDistance = 65_535;
        /** The format ends a block with new bytes. */
        private static final int minLastNewByteCount = 5;
        private static final int minByteCountAfterCopyStart = 12;

        /** The last position of the bytes with each hash. */
        private final int[] positions = new int[1 << hashBitCount];
        private final byte[] block;
        private int blockByteCount;

        Compressor(int maxByteCount) {
            block = new byte[maxByteCount + maxByteCount / 255 + 16];
        }

        byte[] compress(long address, int byteCount) {
            Arrays.fill(positions, 0);
            blockByteCount = 0;
            int newBytesStart = 0;
            int lastCopyStart = byteCount - minByteCountAfterCopyStart;
            long copiesEnd = address + byteCount - minLastNewByteCount;
            int position = 1;
            int missCount = 0;
            while (position <= lastCopyStart) {
                int hash = hash(address + position);
                int source = positions[hash];
                positions[hash] = position;
                if (position - source > maxDistance ||
                    unsafe.getInt(address + source) != unsafe.getInt(address + position)) {
                    // Bytes that do not repeat are passed faster and faster.
                    position += 1 + (missCount++ >> 6);
                    continue;
                }
                missCount = 0;
                int copyByteCount = equalByteCount(address + source, address + position, copiesEnd);
                while (position > newBytesStart && source > 0 &&
                       unsafe.getByte(address + position - 1) ==
                       unsafe.getByte(address + source - 1)) {
                    position--;
                    source--;
                    copyByteCount++;
                }
                addNewBytes(address, newBytesStart, position, copyByteCount - minCopyByteCount);
                block[blockByteCount++] = (byte) (position - source);
                block[blockByteCount++] = (byte) (position - source >> 8);
                addRestOfCount(copyByteCount - minCopyByteCount);
                position += copyByteCount;
                newBytesStart = position;
                if (position <= lastCopyStart)
                    positions[hash(address + position - 2)] = position - 2;
            }
            addNewBytes(address, newBytesStart, byteCount, 0);
            return Arrays.copyOf(block, blockByteCount);
        }

        /** Of 5 bytes. */
        private static int hash(long address) {
            return (int) ((unsafe.getLong(address) << 24) * 889_523_592_379L >>> 64 - hashBitCount);
        }

        private static int equalByteCount(long source, long address, long end) {
            long start = address;
            for (; address <= end - 8; source += 8, address += 8) {
                long difference = unsafe.getLong(source) ^ unsafe.getLong(address);
                if (difference != 0)
                    return (int) (address - start) + Long.numberOfTrailingZeros(difference) / 8;
            }
            for (; address < end && unsafe.getByte(source) == unsafe.getByte(address);
                 source++, address++) {
            }
            return (int) (address - start);
        }

        private void addNewBytes(long address, int start, int end, int copyCount) {
            int newByteCount = end - start;
            block[blockByteCount++] = (byte) (Math.min(newByteCount, maxTokenCount) << 4 |
                                              Math.min(copyCount, maxTokenCount));
            addRestOfCount(newByteCount);
            unsafe.copyMemory(null, address + start, block,
                    Unsafe.ARRAY_BYTE_BASE_OFFSET + blockByteCount, newByteCount);
            blockByteCount += newByteCount;
        }

        private void addRestOfCount(int count) {
            if (count < maxTokenCount)
                return;
            int rest = count - maxTokenCount;
            for (; rest >= 255; rest -= 255)
                block[blockByteCount++] = (byte) 255;
            block[blockByteCount++] = (byte) rest;
        }

    }

}
