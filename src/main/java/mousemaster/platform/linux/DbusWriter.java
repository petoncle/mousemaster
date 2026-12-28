package mousemaster.platform.linux;

import mousemaster.platform.linux.DbusConnection.Variant;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class DbusWriter {

    private ByteBuffer bytes = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN);
    private final List<Integer> fileDescriptors = new ArrayList<>();

    void write(String signature, Object... values) {
        int start = 0;
        for (Object value : values) {
            int end = typeEnd(signature, start);
            writeValue(signature.substring(start, end), value);
            start = end;
        }
    }

    static int typeEnd(String signature, int start) {
        return switch (signature.charAt(start)) {
            case 'a' -> typeEnd(signature, start + 1);
            case '(', '{' -> {
                int end = start + 1;
                while (signature.charAt(end) != ')' && signature.charAt(end) != '}')
                    end = typeEnd(signature, end);
                yield end + 1;
            }
            default -> start + 1;
        };
    }

    static int alignment(char type) {
        return switch (type) {
            case 'y', 'g', 'v' -> 1;
            case 'n', 'q' -> 2;
            case 'x', 't', 'd', '(', '{' -> 8;
            default -> 4;
        };
    }

    void align(int alignment) {
        int padding = Math.ceilDiv(bytes.position(), alignment) * alignment - bytes.position();
        reserve(padding);
        bytes.position(bytes.position() + padding);
    }

    private void reserve(int size) {
        if (bytes.remaining() < size)
            bytes = ByteBuffer.allocate(2 * (bytes.position() + size))
                              .order(ByteOrder.LITTLE_ENDIAN).put(bytes.flip());
    }

    private void writeValue(String type, Object value) {
        align(alignment(type.charAt(0)));
        reserve(8);
        switch (type.charAt(0)) {
            case 'y' -> bytes.put(((Number) value).byteValue());
            case 'b' -> bytes.putInt((Boolean) value ? 1 : 0);
            case 'i', 'u' -> bytes.putInt((Integer) value);
            case 'h' -> {
                bytes.putInt(fileDescriptors.size());
                fileDescriptors.add((Integer) value);
            }
            case 's', 'o', 'g' -> {
                byte[] stringBytes = ((String) value).getBytes(StandardCharsets.UTF_8);
                if (type.equals("g"))
                    bytes.put((byte) stringBytes.length);
                else
                    bytes.putInt(stringBytes.length);
                writeBytes(ByteBuffer.wrap(stringBytes));
                writeBytes(ByteBuffer.allocate(1));
            }
            case 'v' -> {
                Variant variant = (Variant) value;
                writeValue("g", variant.signature());
                writeValue(variant.signature(), variant.value());
            }
            case '{' -> {
                Map.Entry<?, ?> entry = (Map.Entry<?, ?>) value;
                write(type.substring(1, type.length() - 1), entry.getKey(), entry.getValue());
            }
            case 'a' -> {
                int lengthPosition = bytes.position();
                bytes.putInt(0);
                String valueType = type.substring(1);
                align(alignment(valueType.charAt(0)));
                int start = bytes.position();
                for (Object arrayValue : value instanceof Map<?, ?> valueByKey ?
                        valueByKey.entrySet() :
                        (List<?>) value)
                    writeValue(valueType, arrayValue);
                bytes.putInt(lengthPosition, bytes.position() - start);
            }
            default -> throw new IllegalArgumentException("Unknown D-Bus type " + type);
        }
    }

    void writeBytes(ByteBuffer otherBytes) {
        reserve(otherBytes.remaining());
        bytes.put(otherBytes);
    }

    ByteBuffer writtenBytes() {
        return bytes.duplicate().flip();
    }

    List<Integer> fileDescriptors() {
        return fileDescriptors;
    }

}
