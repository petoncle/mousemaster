package mousemaster.platform.macos;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/** The matrix product of the Accelerate framework of macOS. On Apple silicon, it runs on the
 *  matrix units of the processor, which Java cannot use. */
public final class Accelerate {

    private static final int rowMajor = 101, noTranspose = 111;
    private static final MethodHandle sgemm = Linker.nativeLinker().downcallHandle(
            SymbolLookup.libraryLookup(
                    "/System/Library/Frameworks/Accelerate.framework/Accelerate", Arena.global())
                        .find("cblas_sgemm").orElseThrow(),
            FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT,
                    JAVA_FLOAT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT,
                    JAVA_FLOAT, ADDRESS, JAVA_INT),
            Linker.Option.critical(true));

    private Accelerate() {
    }

    public static void addMatrixProduct(float[] a, int rowCount, int innerSize, float[] b,
                                        int bStart, int bStride, float[] c, int cStart,
                                        int cStride, int columnCount) {
        try {
            sgemm.invokeExact(rowMajor, noTranspose, noTranspose, rowCount, columnCount, innerSize,
                    1f, MemorySegment.ofArray(a), innerSize,
                    MemorySegment.ofArray(b).asSlice(JAVA_FLOAT.byteSize() * bStart), bStride,
                    1f, MemorySegment.ofArray(c).asSlice(JAVA_FLOAT.byteSize() * cStart), cStride);
        }
        catch (Throwable e) {
            throw new IllegalStateException(e);
        }
    }

}
