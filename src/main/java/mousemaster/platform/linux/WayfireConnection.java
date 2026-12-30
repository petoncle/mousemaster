package mousemaster.platform.linux;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Needs the plugins ipc and ipc-rules of Wayfire. */
final class WayfireConnection {

    private static final String address = System.getenv("WAYFIRE_SOCKET");

    private final MessageSocket requestSocket = new MessageSocket();
    private final MessageSocket eventSocket = new MessageSocket();

    WayfireConnection(List<String> eventNames) {
        JsonArray events = new JsonArray();
        eventNames.forEach(events::add);
        JsonObject data = new JsonObject();
        data.add("events", events);
        eventSocket.send("window-rules/events/watch", data);
        checkedAnswer("window-rules/events/watch", eventSocket.receive(true));
    }

    static boolean available() {
        return address != null && Files.exists(Path.of(address));
    }

    /** The events that came since the last call. */
    List<JsonObject> receiveEvents() {
        List<JsonObject> events = new ArrayList<>();
        for (JsonElement event; (event = eventSocket.receive(false)) != null; )
            events.add(event.getAsJsonObject());
        return events;
    }

    JsonElement request(String method) {
        return request(method, new JsonObject());
    }

    JsonElement request(String method, JsonObject data) {
        requestSocket.send(method, data);
        return checkedAnswer(method, requestSocket.receive(true));
    }

    private static JsonElement checkedAnswer(String method, JsonElement answer) {
        if (answer.isJsonObject() && answer.getAsJsonObject().has("error"))
            throw new IllegalStateException("Wayfire answered \"" +
                                            answer.getAsJsonObject().get("error").getAsString() +
                                            "\" to " + method);
        return answer;
    }

    /** Each message is its size, then its text. */
    private static final class MessageSocket {

        private final LinuxSocket socket = new LinuxSocket(address);
        private ByteBuffer bytes = ByteBuffer.allocate(0);

        void send(String method, JsonObject data) {
            JsonObject message = new JsonObject();
            message.addProperty("method", method);
            message.add("data", data);
            ByteBuffer text = StandardCharsets.UTF_8.encode(message.toString());
            socket.send(LinuxSocket.joinedBytes(
                    ByteBuffer.allocate(Integer.BYTES).order(ByteOrder.nativeOrder())
                              .putInt(0, text.remaining()), text),
                    List.of());
        }

        /** Null when no whole message came and wait is false. */
        JsonElement receive(boolean wait) {
            while (bytes.remaining() < Integer.BYTES ||
                   bytes.remaining() < Integer.BYTES + bytes.getInt(bytes.position())) {
                if (!wait && !socket.hasInput())
                    return null;
                bytes = LinuxSocket.joinedBytes(bytes, socket.receive(true));
            }
            int size = bytes.getInt(bytes.position());
            JsonElement message = JsonParser.parseString(StandardCharsets.UTF_8.decode(
                    bytes.slice(bytes.position() + Integer.BYTES, size)).toString());
            bytes.position(bytes.position() + Integer.BYTES + size);
            return message;
        }

    }

}
