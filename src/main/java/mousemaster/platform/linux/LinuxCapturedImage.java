package mousemaster.platform.linux;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

/**
 * Each pixel has 4 bytes, the blue first. This is not true yet for an image that needs
 * reduceColorsTo8Bits() or swapRedAndBlue().
 */
record LinuxCapturedImage(ByteBuffer pixels, int width, int height) {

    /** From a pixel with 10 bits for each color. */
    void reduceColorsTo8Bits() {
        IntBuffer pixelBuffer = pixels.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        for (int index = 0; index < pixelBuffer.limit(); index++) {
            int pixel = pixelBuffer.get(index);
            pixelBuffer.put(index, 0xff000000 | (pixel >>> 22 & 0xff) << 16 |
                                   (pixel >>> 12 & 0xff) << 8 | pixel >>> 2 & 0xff);
        }
    }

    void swapRedAndBlue() {
        for (int index = 0; index + 3 < pixels.limit(); index += 4) {
            byte red = pixels.get(index);
            pixels.put(index, pixels.get(index + 2)).put(index + 2, red);
        }
    }

}
