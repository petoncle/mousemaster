package mousemaster.platform.linux;

import mousemaster.screen.Rectangle;

record LinuxCursorImage(int width, int height, int hotspotX, int hotspotY, int[] pixels) {

    private static final int minDrawnAlpha = 128;

    /** Relative to the hotspot. */
    Rectangle drawnRectangle() {
        int left = width, top = height, right = -1, bottom = -1;
        for (int y = 0; y < height; y++)
            for (int x = 0; x < width; x++)
                if (pixels[y * width + x] >>> 24 >= minDrawnAlpha) {
                    left = Math.min(left, x);
                    top = Math.min(top, y);
                    right = Math.max(right, x + 1);
                    bottom = Math.max(bottom, y + 1);
                }
        if (right == -1)
            return new Rectangle(0, 0, 0, 0);
        return new Rectangle(left - hotspotX, top - hotspotY, right - left, bottom - top);
    }

}
