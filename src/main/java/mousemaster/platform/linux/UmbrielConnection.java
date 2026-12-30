package mousemaster.platform.linux;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Each message is a line of JSON. */
final class UmbrielConnection {

    private static final String address = System.getenv("UMBRIEL_SOCKET");

    private final LinuxSocket eventSocket = new LinuxSocket(address);
    private ByteBuffer eventBytes = ByteBuffer.allocate(0);

    UmbrielConnection(List<String> eventNames) {
        JsonArray events = new JsonArray();
        eventNames.forEach(events::add);
        JsonObject message = new JsonObject();
        message.addProperty("cmd", "subscribe");
        message.add("events", events);
        send(eventSocket, message);
    }

    static boolean available() {
        return address != null && Files.exists(Path.of(address));
    }

    /** The events that came since the last call. Umbriel first tells the state of each event. */
    List<JsonObject> receiveEvents() {
        while (eventSocket.hasInput())
            eventBytes = LinuxSocket.joinedBytes(eventBytes, eventSocket.receive(true));
        List<JsonObject> events = new ArrayList<>();
        for (int end; (end = lineEnd(eventBytes)) != -1; ) {
            events.add(JsonParser.parseString(StandardCharsets.UTF_8.decode(
                    eventBytes.slice(eventBytes.position(), end - eventBytes.position()))
                                                                   .toString()).getAsJsonObject());
            eventBytes.position(end + 1);
        }
        return events;
    }

    private static int lineEnd(ByteBuffer bytes) {
        for (int index = bytes.position(); index < bytes.limit(); index++)
            if (bytes.get(index) == '\n')
                return index;
        return -1;
    }

    /** Umbriel answers one request on a connection, then closes it. */
    JsonElement request(String command, String... arguments) {
        JsonObject message = new JsonObject();
        message.addProperty("cmd", command);
        if (arguments.length != 0) {
            JsonArray argumentArray = new JsonArray();
            for (String argument : arguments)
                argumentArray.add(argument);
            message.add("args", argumentArray);
        }
        try (LinuxSocket socket = new LinuxSocket(address)) {
            send(socket, message);
            JsonObject answer = JsonParser.parseString(
                    StandardCharsets.UTF_8.decode(socket.receiveAll()).toString())
                                          .getAsJsonObject();
            if (answer.has("error"))
                throw new IllegalStateException("Umbriel answered \"" +
                                                answer.get("error").getAsString() + "\" to " +
                                                command);
            return answer.get("ok");
        }
    }

    private static void send(LinuxSocket socket, JsonObject message) {
        socket.send(StandardCharsets.UTF_8.encode(message + "\n"), List.of());
    }

}
