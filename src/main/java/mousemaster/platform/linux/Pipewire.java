package mousemaster.platform.linux;

import com.sun.jna.Callback;
import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;

public interface Pipewire extends Library {

    Pipewire INSTANCE = Native.load("pipewire-0.3", Pipewire.class);

    int inputDirection = 0;
    int autoconnect = 1;
    int mapBuffers = 1 << 2;

    interface BufferListener extends Callback {

        void bufferRemoved(Pointer data, Pointer buffer);

    }

    void pw_init(Pointer argumentCount, Pointer arguments);

    Pointer pw_thread_loop_new(String name, Pointer properties);

    Pointer pw_thread_loop_get_loop(Pointer threadLoop);

    int pw_thread_loop_start(Pointer threadLoop);

    void pw_thread_loop_lock(Pointer threadLoop);

    void pw_thread_loop_unlock(Pointer threadLoop);

    Pointer pw_context_new(Pointer loop, Pointer properties, NativeLong userDataSize);

    Pointer pw_context_connect(Pointer context, Pointer properties, NativeLong userDataSize);

    int pw_core_disconnect(Pointer core);

    Pointer pw_stream_new(Pointer core, String name, Pointer properties);

    void pw_stream_add_listener(Pointer stream, Pointer listener, Pointer events, Pointer data);

    int pw_stream_connect(Pointer stream, int direction, int targetId, int flags,
                          Pointer[] parameters, int parameterCount);

    Pointer pw_stream_dequeue_buffer(Pointer stream);

    int pw_stream_queue_buffer(Pointer stream, Pointer buffer);

    void pw_stream_destroy(Pointer stream);

}
