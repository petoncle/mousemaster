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
import java.util.List;

final class SwayConnection {

    private static final byte[] magic = "i3-ipc".getBytes(StandardCharsets.US_ASCII);
    private static final int headerSize = magic.length + 8;
    private static final int subscribeType = 2;
    private static final int treeType = 4;
    private static final int inputsType = 100;
    private static final String address = System.getenv("SWAYSOCK");

    private final LinuxSocket requestSocket = new LinuxSocket(address);
    private final LinuxSocket eventSocket = new LinuxSocket(address);

    SwayConnection() {
        send(eventSocket, subscribeType, "[\"input\", \"window\", \"workspace\"]");
        receive(eventSocket);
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

    JsonObject tree() {
        send(requestSocket, treeType, "");
        return receive(requestSocket).getAsJsonObject();
    }

    JsonArray inputs() {
        send(requestSocket, inputsType, "");
        return receive(requestSocket).getAsJsonArray();
    }

    private static void send(LinuxSocket socket, int type, String text) {
        byte[] textBytes = text.getBytes(StandardCharsets.UTF_8);
        socket.send(ByteBuffer.allocate(headerSize + textBytes.length)
                              .order(ByteOrder.nativeOrder()).put(magic).putInt(textBytes.length)
                              .putInt(type).put(textBytes).flip(), List.of());
    }

    private static JsonElement receive(LinuxSocket socket) {
        ByteBuffer message = socket.receive(true);
        int size = headerSize + message.getInt(magic.length);
        while (message.remaining() < size)
            message = LinuxSocket.joinedBytes(message, socket.receive(true));
        return JsonParser.parseString(StandardCharsets.UTF_8.decode(
                message.slice(headerSize, size - headerSize)).toString());
    }

}
