package mousemaster.platform.windows;

import com.sun.jna.Native;
import com.sun.jna.win32.StdCallLibrary;

public interface Imm32 extends StdCallLibrary {

    Imm32 INSTANCE = Native.load("imm32", Imm32.class);

    boolean ImmDisableIME(int threadId);

}
