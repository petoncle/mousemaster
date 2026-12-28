package mousemaster.platform.linux;

import mousemaster.platform.linux.WaylandConnection.EventListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class WaylandClipboard implements LinuxClipboard {

    private static final Logger logger = LoggerFactory.getLogger(WaylandClipboard.class);

    private static final int createSourceRequest = 0;
    private static final int getDeviceRequest = 1;
    private static final int setSelectionRequest = 0;
    private static final int offerTypeRequest = 0;
    private static final int receiveRequest = 0;
    private static final int destroyRequest = 1;
    private static final int offerEvent = 0;
    private static final int selectionEvent = 1;
    private static final int primarySelectionEvent = 3;
    private static final int sendEvent = 0;
    private static final List<String> textTypes =
            List.of("text/plain;charset=utf-8", "UTF8_STRING", "text/plain");
    private static final String ownType =
            "application/x-mousemaster-" + ProcessHandle.current().pid();

    private record Offer(int object, Set<String> types) {
    }

    private final WaylandConnection connection;
    private final int manager;
    private final int device;
    /** The compositor tells the types of an offer before it says what the offer is for. */
    private Offer newOffer;
    private Offer clipboardOffer;
    private String ownText;
    private int source;
    private long changeCount;

    WaylandClipboard(WaylandConnection connection, WaylandSeat seat) {
        this.connection = connection;
        manager = connection.bind(connection.hasGlobal("ext_data_control_manager_v1") ?
                        "ext_data_control_manager_v1" : "zwlr_data_control_manager_v1", 1,
                EventListener.none);
        device = connection.newObject(this::deviceEvent);
        connection.request(manager, getDeviceRequest, device, seat.object());
    }

    private void deviceEvent(int eventCode, ByteBuffer arguments) {
        if (eventCode == offerEvent) {
            Offer createdOffer = new Offer(arguments.getInt(), new HashSet<>());
            connection.addCompositorObject(createdOffer.object, (offerEventCode, offerArguments) ->
                    createdOffer.types.add(WaylandConnection.readString(offerArguments)));
            newOffer = createdOffer;
        }
        else if (eventCode == selectionEvent) {
            if (clipboardOffer != null)
                connection.destroy(clipboardOffer.object, destroyRequest);
            clipboardOffer = arguments.getInt() == WaylandConnection.noObject ? null : newOffer;
            if (clipboardOffer == null || !clipboardOffer.types.contains(ownType))
                changeCount++;
        }
        else if (eventCode == primarySelectionEvent &&
                 arguments.getInt() != WaylandConnection.noObject)
            connection.destroy(newOffer.object, destroyRequest);
    }

    @Override
    public long changeCount() {
        return changeCount;
    }

    @Override
    public String text() {
        if (clipboardOffer == null)
            return "";
        if (clipboardOffer.types.contains(ownType))
            return ownText;
        String type = textTypes.stream().filter(clipboardOffer.types::contains).findFirst()
                               .orElse(null);
        if (type == null)
            return "";
        int[] pipe = new int[2];
        Libc.INSTANCE.pipe2(pipe, Libc.closeOnExec);
        connection.request(clipboardOffer.object, receiveRequest, type,
                new WaylandConnection.FileDescriptor(pipe[1]));
        Libc.INSTANCE.close(pipe[1]);
        byte[] bytes = Libc.readAll(pipe[0], readTimeout);
        Libc.INSTANCE.close(pipe[0]);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    @Override
    public void setText(String text) {
        int previousSource = source;
        ownText = text;
        source = connection.newObject((eventCode, arguments) -> {
            if (eventCode == sendEvent)
                sendText(text, connection.takeFileDescriptor());
        });
        connection.request(manager, createSourceRequest, source);
        connection.request(source, offerTypeRequest, ownType);
        for (String type : textTypes)
            connection.request(source, offerTypeRequest, type);
        connection.request(device, setSelectionRequest, source);
        // The listener stays: it takes the file descriptor of an event on its way.
        if (previousSource != WaylandConnection.noObject)
            connection.request(previousSource, destroyRequest);
        connection.waitForReplies();
    }

    /** On its own thread, because the app that pastes can read slowly. */
    private static void sendText(String text, int fileDescriptor) {
        Thread thread = new Thread(() -> {
            try (OutputStream outputStream =
                         new FileOutputStream("/proc/self/fd/" + fileDescriptor)) {
                outputStream.write(text.getBytes(StandardCharsets.UTF_8));
            }
            catch (IOException e) {
                logger.debug("The app stopped reading the clipboard", e);
            }
            finally {
                Libc.INSTANCE.close(fileDescriptor);
            }
        }, "clipboard");
        thread.setDaemon(true);
        thread.start();
    }

}
