package mousemaster.platform.linux;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

final class HyprlandConnection {

    private final Path instanceDirectory = Path.of(System.getenv("XDG_RUNTIME_DIR"), "hypr",
            System.getenv("HYPRLAND_INSTANCE_SIGNATURE"));
    private final LinuxSocket eventSocket =
            new LinuxSocket(instanceDirectory.resolve(".socket2.sock").toString());

    boolean hasEvents() {
        return eventSocket.hasInput();
    }

    void receiveEvents() {
        while (hasEvents())
            eventSocket.receive(true);
    }

    /** Hyprland answers one request on a connection, then closes it. */
    JsonElement request(String command) {
        try (LinuxSocket socket =
                     new LinuxSocket(instanceDirectory.resolve(".socket.sock").toString())) {
            socket.send(StandardCharsets.UTF_8.encode("j/" + command), List.of());
            return JsonParser.parseString(
                    StandardCharsets.UTF_8.decode(socket.receiveAll()).toString());
        }
    }

}
