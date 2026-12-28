package mousemaster.platform.linux;

import com.sun.jna.Memory;
import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

final class X11Clipboard implements LinuxClipboard, X11EventListener {

    private static final Xlib x11 = Xlib.INSTANCE;
    private static final int requestEventCode = 30;
    private static final int answerEventCode = 31;
    private static final int newValueState = 0;
    private static final int atomType = 4;
    private static final NativeLong none = new NativeLong(0);

    private final X11WindowSystem windowSystem;
    private final Pointer display;
    private final NativeLong window;
    private final NativeLong clipboardSelection;
    private final NativeLong typeListType;
    private final NativeLong textType;
    private final NativeLong incrementalType;
    private int receivedTextPropertyCount;
    private NativeLong receivedTextProperty;
    /** Null when we do not own the clipboard. */
    private String ownText;
    private long changeCount;

    X11Clipboard(X11WindowSystem windowSystem) {
        this.windowSystem = windowSystem;
        display = windowSystem.display();
        window = windowSystem.createWindow(Xlib.propertyChangeMask);
        clipboardSelection = windowSystem.atom("CLIPBOARD");
        typeListType = windowSystem.atom("TARGETS");
        textType = windowSystem.atom("UTF8_STRING");
        incrementalType = windowSystem.atom("INCR");
        createReceivedTextProperty();
        Xfixes.INSTANCE.XFixesSelectSelectionInput(display, window, clipboardSelection,
                new NativeLong(Xfixes.ownerChangeMask));
        windowSystem.addEventListener(this);
    }

    private void createReceivedTextProperty() {
        receivedTextPropertyCount++;
        receivedTextProperty =
                windowSystem.atom("MOUSEMASTER_CLIPBOARD_" + receivedTextPropertyCount);
    }

    @Override
    public void eventReceived(Memory event) {
        int eventCode = event.getInt(0);
        NativeLong owner = event.getNativeLong(48);
        if (eventCode == windowSystem.firstXfixesEventCode() &&
            event.getNativeLong(56).equals(clipboardSelection) && !owner.equals(window)) {
            changeCount++;
            // The event can be old. We can own the clipboard again.
            if (!x11.XGetSelectionOwner(display, clipboardSelection).equals(window))
                ownText = null;
        }
        else if (eventCode == requestEventCode)
            answer(event);
    }

    private void answer(Memory request) {
        NativeLong requestor = request.getNativeLong(40);
        NativeLong selection = request.getNativeLong(48);
        NativeLong type = request.getNativeLong(56);
        NativeLong property = request.getNativeLong(64);
        NativeLong time = request.getNativeLong(72);
        if (ownText != null && type.equals(typeListType)) {
            Memory types = new Memory(16);
            types.setNativeLong(0, typeListType);
            types.setNativeLong(8, textType);
            x11.XChangeProperty(display, requestor, property, new NativeLong(atomType), 32,
                    Xlib.replaceProperty, types, 2);
        }
        else if (ownText != null && type.equals(textType)) {
            byte[] bytes = ownText.getBytes(StandardCharsets.UTF_8);
            Memory text = new Memory(bytes.length + 1);
            text.write(0, bytes, 0, bytes.length);
            x11.XChangeProperty(display, requestor, property, textType, 8,
                    Xlib.replaceProperty, text, bytes.length);
        }
        else
            property = none;
        Memory answer = new Memory(Xlib.eventSize);
        answer.clear();
        answer.setInt(0, answerEventCode);
        answer.setNativeLong(32, requestor);
        answer.setNativeLong(40, selection);
        answer.setNativeLong(48, type);
        answer.setNativeLong(56, property);
        answer.setNativeLong(64, time);
        x11.XSendEvent(display, requestor, false, none, answer);
        x11.XFlush(display);
    }

    @Override
    public long changeCount() {
        return changeCount;
    }

    @Override
    public String text() {
        if (ownText != null)
            return ownText;
        Instant endTime = Instant.now().plus(readTimeout);
        x11.XConvertSelection(display, clipboardSelection, textType, receivedTextProperty,
                window, none);
        Memory event = new Memory(Xlib.eventSize);
        NativeLong answerProperty = null;
        while (!receivedTextProperty.equals(answerProperty)) {
            if (!windowSystem.waitForEvent(window, answerEventCode, event, endTime)) {
                createReceivedTextProperty();
                return "";
            }
            answerProperty = event.getNativeLong(56);
            if (answerProperty.equals(none))
                return "";
        }
        X11WindowSystem.Property property =
                X11WindowSystem.readProperty(display, window, receivedTextProperty, true);
        if (!property.type().equals(incrementalType))
            return new String(property.bytes(), StandardCharsets.UTF_8);
        // The owner sends a long text in pieces. An empty piece is the end.
        ByteArrayOutputStream text = new ByteArrayOutputStream();
        while (windowSystem.waitForEvent(window, Xlib.propertyEventCode, event, endTime)) {
            NativeLong changedProperty = event.getNativeLong(40);
            int state = event.getInt(56);
            if (!changedProperty.equals(receivedTextProperty) || state != newValueState)
                continue;
            X11WindowSystem.Property piece =
                    X11WindowSystem.readProperty(display, window, receivedTextProperty, true);
            // We already read the value of this event.
            if (piece.type().equals(none))
                continue;
            if (piece.bytes().length == 0)
                return text.toString(StandardCharsets.UTF_8);
            text.writeBytes(piece.bytes());
        }
        // The rest of the text must not reach the next request.
        createReceivedTextProperty();
        return "";
    }

    @Override
    public void setText(String text) {
        ownText = text;
        x11.XSetSelectionOwner(display, clipboardSelection, window, none);
        x11.XFlush(display);
    }

}
