package mousemaster.platform.linux;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

final class NiriConnection {

    private static final String address = System.getenv("NIRI_SOCKET");

    private final LinuxSocket eventSocket = new LinuxSocket(address);

    NiriConnection() {
        eventSocket.send(StandardCharsets.UTF_8.encode("\"EventStream\"\n"), List.of());
    }

    static boolean available() {
        return address != null && Files.exists(Path.of(address));
    }

    boolean hasEvents() {
        return eventSocket.hasInput();
    }

    void receiveEvents() {
        while (hasEvents())
            eventSocket.receive(true);
    }

    /** niri answers a request with one line. */
    JsonElement request(String name) {
        try (LinuxSocket socket = new LinuxSocket(address)) {
            socket.send(StandardCharsets.UTF_8.encode("\"" + name + "\"\n"), List.of());
            ByteBuffer replyBytes = socket.receive(true);
            while (replyBytes.get(replyBytes.limit() - 1) != '\n')
                replyBytes = LinuxSocket.joinedBytes(replyBytes, socket.receive(true));
            JsonObject reply = JsonParser.parseString(
                    StandardCharsets.UTF_8.decode(replyBytes).toString()).getAsJsonObject();
            if (!reply.has("Ok"))
                throw new IllegalStateException("niri refuses " + name + ": " + reply.get("Err"));
            return reply.getAsJsonObject("Ok").get(name);
        }
    }

}
