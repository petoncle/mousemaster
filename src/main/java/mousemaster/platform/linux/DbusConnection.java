package mousemaster.platform.linux;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * An array or a structure of D-Bus is a List here, and a dictionary is a Map. A variant that we
 * read is its value.
 */
final class DbusConnection {

    record Variant(String signature, Object value) {
    }

    record Message(int type, int flags, int serial, int replySerial, String sender, String path,
                   String interfaceName, String member, String errorName, List<Object> body) {
    }

    interface MessageListener {

        void messageReceived(Message message);

    }

    private record SignalListener(String interfaceName, String member, MessageListener listener) {
    }

    static final class DbusException extends RuntimeException {

        DbusException(String message) {
            super(message);
        }

    }

    private static final int callType = 1;
    private static final int replyType = 2;
    private static final int errorType = 3;
    private static final int signalType = 4;
    private static final byte pathField = 1;
    private static final byte interfaceField = 2;
    private static final byte memberField = 3;
    private static final byte errorNameField = 4;
    private static final byte replySerialField = 5;
    private static final byte destinationField = 6;
    private static final byte senderField = 7;
    private static final byte signatureField = 8;
    private static final byte fileDescriptorCountField = 9;
    private static final int noReplyFlag = 1;
    private static final int protocolVersion = 1;
    private static final int fixedHeaderSize = 16;
    private static final String headerSignature = "yyyyuua{yv}";
    static final String busService = "org.freedesktop.DBus";
    static final String busPath = "/org/freedesktop/DBus";
    static final String propertiesInterface = "org.freedesktop.DBus.Properties";
    static final Duration replyTimeout = Duration.ofSeconds(5);

    private final LinuxSocket socket;
    private final Set<Integer> awaitedSerials = new HashSet<>();
    private final Map<Integer, Message> replyBySerial = new HashMap<>();
    private final List<SignalListener> signalListeners = new ArrayList<>();
    private MessageListener callListener = message -> {
    };
    private int lastSerial;
    private ByteBuffer unparsedBytes = ByteBuffer.allocate(0);
    private final String uniqueName;

    static DbusConnection openSessionBus() {
        String address = System.getenv("DBUS_SESSION_BUS_ADDRESS");
        return new DbusConnection(address != null ? address : "unix:path=" +
                Path.of(System.getenv("XDG_RUNTIME_DIR")).resolve("bus"));
    }

    DbusConnection(String address) {
        String socketAddress = null;
        for (String keyAndValue : address.split(";")[0].substring("unix:".length()).split(","))
            if (keyAndValue.startsWith("path="))
                socketAddress = keyAndValue.substring("path=".length());
            else if (keyAndValue.startsWith("abstract="))
                socketAddress = "\0" + keyAndValue.substring("abstract=".length());
        socket = new LinuxSocket(socketAddress);
        String hexadecimalUserId = HexFormat.of().formatHex(
                String.valueOf(Libc.INSTANCE.getuid()).getBytes(StandardCharsets.US_ASCII));
        authenticate("\0AUTH EXTERNAL " + hexadecimalUserId + "\r\n", "OK");
        authenticate("NEGOTIATE_UNIX_FD\r\n", "AGREE_UNIX_FD");
        socket.send(ByteBuffer.wrap("BEGIN\r\n".getBytes(StandardCharsets.US_ASCII)), List.of());
        uniqueName = (String) call(busService, busPath, busService, "Hello", "").getFirst();
    }

    private void authenticate(String line, String expectedReply) {
        socket.send(ByteBuffer.wrap(line.getBytes(StandardCharsets.US_ASCII)), List.of());
        if (!socket.waitForInput(Instant.now().plus(replyTimeout)))
            throw new IllegalStateException("D-Bus does not answer");
        String reply = StandardCharsets.US_ASCII.decode(socket.receive(true)).toString();
        if (!reply.startsWith(expectedReply))
            throw new IllegalStateException("D-Bus refused the connection: " + reply);
    }

    String uniqueName() {
        return uniqueName;
    }

    void addSignalListener(String interfaceName, String member, MessageListener listener) {
        signalListeners.add(new SignalListener(interfaceName, member, listener));
        call(busService, busPath, busService, "AddMatch", "s",
                "type='signal',interface='" + interfaceName + "',member='" + member + "'");
    }

    void setCallListener(MessageListener callListener) {
        this.callListener = callListener;
    }

    List<Object> call(String destination, String path, String interfaceName, String member,
                      String signature, Object... arguments) {
        int serial =
                startCall(destination, path, interfaceName, member, signature, arguments);
        return waitForReply(serial, Instant.now().plus(replyTimeout));
    }

    int startCall(String destination, String path, String interfaceName, String member,
                  String signature, Object... arguments) {
        DbusWriter body = new DbusWriter();
        body.write(signature, arguments);
        send(callType, 0, Map.of(pathField, new Variant("o", path),
                interfaceField, new Variant("s", interfaceName),
                memberField, new Variant("s", member),
                destinationField, new Variant("s", destination),
                signatureField, new Variant("g", signature),
                fileDescriptorCountField, new Variant("u", body.fileDescriptors().size())), body);
        awaitedSerials.add(lastSerial);
        return lastSerial;
    }

    private void send(int type, int flags, Map<Byte, Variant> valueByField, DbusWriter body) {
        DbusWriter message = new DbusWriter();
        message.write(headerSignature, (int) 'l', type, flags, protocolVersion,
                body.writtenBytes().remaining(), ++lastSerial, valueByField);
        message.align(8);
        message.writeBytes(body.writtenBytes());
        socket.send(message.writtenBytes(), body.fileDescriptors());
    }

    boolean hasReply(int serial) {
        return replyBySerial.containsKey(serial);
    }

    List<Object> waitForReply(int serial, Instant endTime) {
        try {
            while (!replyBySerial.containsKey(serial))
                waitForMessages(endTime);
        }
        finally {
            awaitedSerials.remove(serial);
        }
        Message reply = replyBySerial.remove(serial);
        if (reply.type() == errorType)
            throw new DbusException(reply.errorName() + " " + reply.body());
        return reply.body();
    }

    void waitForMessages(Instant endTime) {
        if (!socket.waitForInput(endTime))
            throw new DbusException("The other program does not answer");
        dispatchMessages();
    }

    void dispatchMessages() {
        for (ByteBuffer receivedBytes;
             (receivedBytes = socket.receive(false)) != null; ) {
            unparsedBytes = LinuxSocket.joinedBytes(unparsedBytes, receivedBytes);
            while (unparsedBytes.remaining() >= fixedHeaderSize) {
                int start = unparsedBytes.position();
                unparsedBytes.order(unparsedBytes.get(start) == 'l' ?
                        ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
                int bodyLength = unparsedBytes.getInt(start + 4);
                int headerLength = Math.ceilDiv(
                        fixedHeaderSize + unparsedBytes.getInt(start + 12), 8) * 8;
                if (unparsedBytes.remaining() < headerLength + bodyLength)
                    break;
                unparsedBytes.position(start + headerLength + bodyLength);
                handleMessage(unparsedBytes.slice(start, headerLength).order(unparsedBytes.order()),
                        unparsedBytes.slice(start + headerLength, bodyLength)
                                .order(unparsedBytes.order()));
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void handleMessage(ByteBuffer header, ByteBuffer body) {
        List<Object> values = new DbusReader(header, socket).read(headerSignature);
        Map<Byte, Object> valueByField = (Map<Byte, Object>) values.get(6);
        Message message = new Message((Byte) values.get(1), (Byte) values.get(2),
                (Integer) values.get(5),
                (Integer) valueByField.getOrDefault(replySerialField, 0),
                (String) valueByField.get(senderField), (String) valueByField.get(pathField),
                (String) valueByField.get(interfaceField), (String) valueByField.get(memberField),
                (String) valueByField.get(errorNameField), new DbusReader(body, socket).read(
                (String) valueByField.getOrDefault(signatureField, "")));
        switch (message.type()) {
            case replyType, errorType -> {
                if (awaitedSerials.contains(message.replySerial()))
                    replyBySerial.put(message.replySerial(), message);
            }
            case signalType -> {
                for (SignalListener signalListener : signalListeners)
                    if (signalListener.interfaceName.equals(message.interfaceName()) &&
                        signalListener.member.equals(message.member()))
                        signalListener.listener.messageReceived(message);
            }
            default -> {
                if ((message.flags() & noReplyFlag) == 0)
                    send(replyType, noReplyFlag,
                            Map.of(replySerialField, new Variant("u", message.serial()),
                                    destinationField, new Variant("s", message.sender())),
                            new DbusWriter());
                callListener.messageReceived(message);
            }
        }
    }

}
