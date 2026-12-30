package mousemaster.platform.linux;

/** Puts a window of ours above the other windows, on its output, where it takes no focus. */
interface WaylandOverlayPlacer {

    /** Returns once the window with the tag is in place. False when it cannot be placed. */
    boolean place(String tag, String outputName);

}
