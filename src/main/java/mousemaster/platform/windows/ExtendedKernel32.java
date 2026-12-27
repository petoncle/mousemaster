package mousemaster.platform.windows;

import mousemaster.*;

import com.sun.jna.Native;
import com.sun.jna.WString;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.WinBase;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.win32.StdCallLibrary;

public interface ExtendedKernel32 extends StdCallLibrary {
    ExtendedKernel32 INSTANCE = Native.load("kernel32", ExtendedKernel32.class);

    int ABOVE_NORMAL_PRIORITY_CLASS = 0x8000;

    boolean SetPriorityClass(WinNT.HANDLE hProcess, int dwPriorityClass);

    long GetTickCount64();

    void GetStartupInfoW(WinBase.STARTUPINFO startupinfo);

    WString GetCommandLineW();

    int GetCurrentDirectoryW(int nBufferLength, char[] lpBuffer);

    boolean SetConsoleCtrlHandler(PhandlerRoutine handlerRoutine, boolean add);

    int GMEM_MOVEABLE = 0x0002;

    Pointer GlobalAlloc(int uFlags, long dwBytes);

    Pointer GlobalLock(Pointer hMem);

    boolean GlobalUnlock(Pointer hMem);

    int HeapOptimizeResources = 3;

    Pointer GetProcessHeap();

    boolean HeapSetInformation(Pointer HeapHandle, int HeapInformationClass,
                               int[] HeapInformation, long HeapInformationLength);

    long HeapCompact(Pointer hHeap, int dwFlags);

    interface PhandlerRoutine extends StdCallCallback {
        boolean callback(int dwCtrlType);
    }
}