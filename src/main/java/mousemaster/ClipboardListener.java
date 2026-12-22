package mousemaster;

public interface ClipboardListener {

    void clipboardChanged(String clipboardText, boolean copiedByOtherApp);

}
