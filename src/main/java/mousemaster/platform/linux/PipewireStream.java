package mousemaster.platform.linux;

import com.sun.jna.CallbackReference;
import com.sun.jna.Memory;
import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

final class PipewireStream {

    private static final Pipewire pipewire = Pipewire.INSTANCE;
    private static final int idType = 3;
    private static final int intType = 4;
    private static final int rectangleType = 10;
    private static final int fractionType = 11;
    private static final int objectType = 15;
    private static final int choiceType = 19;
    private static final int rangeChoice = 1;
    private static final int enumChoice = 3;
    private static final int streamEventsVersion = 2;
    private static final int formatObject = 0x40003;
    private static final int metadataObject = 0x40005;
    private static final int enumeratedFormats = 3;
    private static final int bufferMetadata = 6;
    private static final int metadataTypeKey = 1;
    private static final int metadataSizeKey = 2;
    private static final int headerMetadata = 1;
    private static final int headerSize = 32;
    private static final int metadataStructureSize = 16;
    private static final int mediaTypeKey = 1;
    private static final int mediaSubtypeKey = 2;
    private static final int videoFormatKey = 0x20001;
    private static final int videoSizeKey = 0x20003;
    private static final int videoFrameRateKey = 0x20004;
    private static final int videoType = 2;
    private static final int rawSubtype = 1;
    private static final int bgrxFormat = 8;
    private static final int bgraFormat = 12;

    private static final Pointer threadLoop;
    private static final Pointer context;

    static {
        pipewire.pw_init(null, null);
        threadLoop = pipewire.pw_thread_loop_new("mousemaster-pipewire", null);
        context = pipewire.pw_context_new(pipewire.pw_thread_loop_get_loop(threadLoop), null,
                new NativeLong(0));
        pipewire.pw_thread_loop_start(threadLoop);
    }

    private final Pointer core;
    private final Pointer stream;
    /** PipeWire reads the listener and the events for as long as the stream lives. */
    private final Memory listener = new Memory(48);
    private final Memory events = new Memory(96);
    /** The thread of PipeWire calls it. */
    private final Pipewire.BufferListener bufferListener = this::bufferRemoved;
    private volatile Pointer lastBuffer;
    private long lastImageTime;

    PipewireStream(int nodeId) {
        listener.clear();
        events.clear();
        events.setInt(0, streamEventsVersion);
        events.setPointer(56, CallbackReference.getFunctionPointer(bufferListener));
        pipewire.pw_thread_loop_lock(threadLoop);
        try {
            core = pipewire.pw_context_connect(context, null, new NativeLong(0));
            if (core == null)
                throw new IllegalStateException("Unable to connect to PipeWire");
            stream = pipewire.pw_stream_new(core, "mousemaster", null);
            pipewire.pw_stream_add_listener(stream, listener, events, null);
            pipewire.pw_stream_connect(stream, Pipewire.inputDirection, nodeId,
                    Pipewire.autoconnect | Pipewire.mapBuffers, new Pointer[]{ format(), header() },
                    2);
        }
        finally {
            pipewire.pw_thread_loop_unlock(threadLoop);
        }
    }

    private static Memory format() {
        ByteBuffer properties = properties(formatObject, enumeratedFormats);
        putProperty(properties, mediaTypeKey, idType, videoType);
        putProperty(properties, mediaSubtypeKey, idType, rawSubtype);
        putChoice(properties, videoFormatKey, enumChoice, idType, 4, bgrxFormat, bgrxFormat,
                bgraFormat);
        putChoice(properties, videoSizeKey, rangeChoice, rectangleType, 8, 1920, 1080, 1, 1,
                1 << 14, 1 << 14);
        putChoice(properties, videoFrameRateKey, rangeChoice, fractionType, 8, 0, 1, 0, 1, 1000,
                1);
        return parameter(properties);
    }

    private static Memory header() {
        ByteBuffer properties = properties(metadataObject, bufferMetadata);
        putProperty(properties, metadataTypeKey, idType, headerMetadata);
        putProperty(properties, metadataSizeKey, intType, headerSize);
        return parameter(properties);
    }

    private static ByteBuffer properties(int object, int id) {
        return ByteBuffer.allocate(256).order(ByteOrder.nativeOrder()).putInt(object).putInt(id);
    }

    private static Memory parameter(ByteBuffer properties) {
        properties.flip();
        Memory parameter = new Memory(8 + properties.remaining());
        parameter.setInt(0, properties.remaining());
        parameter.setInt(4, objectType);
        parameter.getByteBuffer(8, properties.remaining()).put(properties);
        return parameter;
    }

    private static void putProperty(ByteBuffer properties, int key, int type, int... values) {
        properties.putInt(key).putInt(0).putInt(4 * values.length).putInt(type);
        for (int value : values)
            properties.putInt(value);
        properties.position(Math.ceilDiv(properties.position(), 8) * 8);
    }

    /** The first value is the default. */
    private static void putChoice(ByteBuffer properties, int key, int choice, int type, int size,
                                  int... values) {
        int[] choiceValues = new int[4 + values.length];
        choiceValues[0] = choice;
        choiceValues[2] = size;
        choiceValues[3] = type;
        System.arraycopy(values, 0, choiceValues, 4, values.length);
        putProperty(properties, key, choiceType, choiceValues);
    }

    private void bufferRemoved(Pointer data, Pointer buffer) {
        if (buffer.equals(lastBuffer))
            lastBuffer = null;
    }

    /** Keeps only the last image. The desktop writes the next images into the other buffers. */
    void receiveImages() {
        pipewire.pw_thread_loop_lock(threadLoop);
        try {
            for (Pointer buffer;
                 (buffer = pipewire.pw_stream_dequeue_buffer(stream)) != null; ) {
                Pointer image = buffer.getPointer(0);
                Pointer data = image.getPointer(16);
                boolean empty = data.getPointer(32).getInt(4) == 0;
                if (empty) {
                    pipewire.pw_stream_queue_buffer(stream, buffer);
                    continue;
                }
                if (lastBuffer != null)
                    pipewire.pw_stream_queue_buffer(stream, lastBuffer);
                lastBuffer = buffer;
                // PipeWire adds metadata of its own.
                for (int index = 0; index < image.getInt(0); index++) {
                    Pointer metadata = image.getPointer(8).share(metadataStructureSize * index);
                    if (metadata.getInt(0) == headerMetadata)
                        lastImageTime = metadata.getPointer(8).getLong(8);
                }
            }
        }
        finally {
            pipewire.pw_thread_loop_unlock(threadLoop);
        }
    }

    /** A System.nanoTime() reading. */
    long lastImageTime() {
        return lastImageTime;
    }

    boolean hasImage() {
        return lastBuffer != null;
    }

    /** A copy, because PipeWire can free the memory of a buffer at any time. */
    LinuxCapturedImage lastImage() {
        pipewire.pw_thread_loop_lock(threadLoop);
        try {
            if (lastBuffer == null)
                throw new IllegalStateException("GNOME removed the image of the screen");
            Pointer data = lastBuffer.getPointer(0).getPointer(16);
            Pointer chunk = data.getPointer(32);
            int width = chunk.getInt(8) / 4;
            byte[] pixels = data.getPointer(24).getByteArray(chunk.getInt(0), chunk.getInt(4));
            return new LinuxCapturedImage(ByteBuffer.wrap(pixels), width,
                    pixels.length / 4 / width);
        }
        finally {
            pipewire.pw_thread_loop_unlock(threadLoop);
        }
    }

    void close() {
        pipewire.pw_thread_loop_lock(threadLoop);
        try {
            pipewire.pw_stream_destroy(stream);
            pipewire.pw_core_disconnect(core);
        }
        finally {
            pipewire.pw_thread_loop_unlock(threadLoop);
        }
    }

}
