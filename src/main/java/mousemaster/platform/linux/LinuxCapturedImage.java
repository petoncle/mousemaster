package mousemaster.platform.linux;

import io.qt.core.Qt;
import io.qt.gui.QImage;
import mousemaster.qt.ImageChunks;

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

    void flipVertically() {
        int rowByteCount = Integer.BYTES * width;
        byte[] row = new byte[rowByteCount];
        byte[] otherRow = new byte[rowByteCount];
        for (int y = 0; y < height / 2; y++) {
            pixels.get(rowByteCount * y, row).get(rowByteCount * (height - 1 - y), otherRow);
            pixels.put(rowByteCount * y, otherRow).put(rowByteCount * (height - 1 - y), row);
        }
    }

    LinuxCapturedImage scaled(int scaledWidth, int scaledHeight) {
        if (width == scaledWidth && height == scaledHeight)
            return this;
        QImage image = new QImage(width, height, QImage.Format.Format_RGB32);
        ImageChunks.pixels(image).put(pixels.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer());
        QImage scaledImage = image.scaled(scaledWidth, scaledHeight,
                Qt.AspectRatioMode.IgnoreAspectRatio,
                Qt.TransformationMode.SmoothTransformation);
        ByteBuffer scaledPixels = ByteBuffer.allocate(4 * scaledWidth * scaledHeight)
                                            .order(ByteOrder.LITTLE_ENDIAN);
        scaledPixels.asIntBuffer().put(ImageChunks.pixels(scaledImage));
        image.dispose();
        scaledImage.dispose();
        return new LinuxCapturedImage(scaledPixels, scaledWidth, scaledHeight);
    }

}
