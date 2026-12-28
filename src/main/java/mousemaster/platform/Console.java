package mousemaster.platform;

/** On macOS and Linux, the terminal belongs to another app. */
public interface Console {

    default void show() {
    }

    default void hide() {
    }

}
