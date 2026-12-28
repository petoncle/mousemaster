package mousemaster.platform.linux;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class DbusReader {

    private final ByteBuffer bytes;
    private final LinuxSocket socket;

    /** The bytes start on a multiple of 8 bytes of the message. */
    DbusReader(ByteBuffer bytes, LinuxSocket socket) {
        this.bytes = bytes;
        this.socket = socket;
    }

    List<Object> read(String signature) {
        List<Object> values = new ArrayList<>();
        for (int start = 0; start < signature.length(); ) {
            int end = DbusWriter.typeEnd(signature, start);
            values.add(readValue(signature.substring(start, end)));
            start = end;
        }
        return values;
    }

    private void align(int alignment) {
        bytes.position(Math.ceilDiv(bytes.position(), alignment) * alignment);
    }

    private Object readValue(String type) {
        align(DbusWriter.alignment(type.charAt(0)));
        return switch (type.charAt(0)) {
            case 'y' -> bytes.get();
            case 'b' -> bytes.getInt() != 0;
            case 'n', 'q' -> bytes.getShort();
            case 'i', 'u' -> bytes.getInt();
            case 'x', 't' -> bytes.getLong();
            case 'd' -> bytes.getDouble();
            case 'h' -> {
                bytes.getInt();
                yield socket.takeFileDescriptor();
            }
            case 's', 'o' -> readString(bytes.getInt());
            case 'g' -> readString(bytes.get() & 0xff);
            case 'v' -> readValue(readString(bytes.get() & 0xff));
            case '(' -> read(type.substring(1, type.length() - 1));
            case 'a' -> {
                int length = bytes.getInt();
                String valueType = type.substring(1);
                align(DbusWriter.alignment(valueType.charAt(0)));
                int end = bytes.position() + length;
                if (valueType.charAt(0) == '{') {
                    Map<Object, Object> valueByKey = new LinkedHashMap<>();
                    while (bytes.position() < end) {
                        align(8);
                        List<Object> entry =
                                read(valueType.substring(1, valueType.length() - 1));
                        valueByKey.put(entry.getFirst(), entry.getLast());
                    }
                    yield valueByKey;
                }
                List<Object> arrayValues = new ArrayList<>();
                while (bytes.position() < end)
                    arrayValues.add(readValue(valueType));
                yield arrayValues;
            }
            default -> throw new IllegalArgumentException("Unknown D-Bus type " + type);
        };
    }

    private String readString(int length) {
        byte[] stringBytes = new byte[length];
        bytes.get(stringBytes);
        bytes.get();
        return new String(stringBytes, StandardCharsets.UTF_8);
    }

}
