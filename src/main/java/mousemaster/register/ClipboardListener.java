package mousemaster.register;

public interface ClipboardListener {

    void clipboardChanged(String clipboardText, boolean copiedByOtherApp);

}
