package mousemaster.platform.windows;

import mousemaster.*;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.platform.win32.*;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;

import java.util.List;

public interface ExtendedUser32 extends User32 {
    // W32APIOptions.DEFAULT_OPTIONS is required for JNA to find DrawText().
    ExtendedUser32 INSTANCE =
            Native.load("user32", ExtendedUser32.class, W32APIOptions.DEFAULT_OPTIONS);

    boolean IsZoomed(HWND hWnd);

    /** True when the window is snapped. */
    boolean IsWindowArranged(HWND hWnd);

    int WS_EX_NOACTIVATE = 0x08000000;
    int WS_EX_TOOLWINDOW = 0x00000080;
    int WS_EX_LAYERED = 0x00080000;
    int WS_EX_TRANSPARENT = 0x00000020;

    int WS_EX_STATICEDGE = 0x00020000;

    int MOUSEEVENTF_MOVE = 0x0001;
    int MOUSEEVENTF_LEFTDOWN = 0x0002;
    int MOUSEEVENTF_LEFTUP = 0x0004;
    int MOUSEEVENTF_RIGHTDOWN = 0x0008;
    int MOUSEEVENTF_RIGHTUP = 0x0010;
    int MOUSEEVENTF_MIDDLEDOWN = 0x0020;
    int MOUSEEVENTF_MIDDLEUP = 0x0040;
    int MOUSEEVENTF_WHEEL = 0x0800;
    int WM_MOUSEWHEEL = 0x020A;
    int WM_MOUSEHWHEEL = 0x020E;
    int MOUSEEVENTF_HWHEEL = 0x01000;
    int MOUSEEVENTF_XDOWN = 0x0080;
    int MOUSEEVENTF_XUP = 0x0100;
    int WM_LBUTTONDOWN = 0x0201;
    int WM_LBUTTONUP = 0x0202;
    int WM_RBUTTONDOWN = 0x0204;
    int WM_RBUTTONUP = 0x0205;
    int WM_MBUTTONDOWN = 0x0207;
    int WM_MBUTTONUP = 0x0208;
    int WM_XBUTTONDOWN = 0x020B;
    int WM_XBUTTONUP = 0x020C;

    int LLKHF_INJECTED = 0x00000010;
    int LLMHF_INJECTED = 0x00000001;

    boolean GetCursorInfo(CURSORINFO pci);

    boolean GetIconInfo(HICON hIcon, WinGDI.ICONINFO piconinfo);

    class CURSORINFO extends Structure {
        public int cbSize;
        public int flags;
        public WinNT.HANDLE hCursor;
        public WinDef.POINT ptScreenPos;

        public CURSORINFO() {
            super();
            cbSize = this.size(); // Must initialize the size for the structure
        }

        @Override
        protected List<String> getFieldOrder() {
            return List.of("cbSize", "flags", "hCursor", "ptScreenPos");
        }

        public static class ByReference extends CURSORINFO
                implements Structure.ByReference {
        }
    }

    LRESULT CallNextHookEx(HHOOK hhk, int nCode, WPARAM wParam, WinUser.KBDLLHOOKSTRUCT lParam);
    LRESULT CallNextHookEx(HHOOK hhk, int nCode, WPARAM wParam, WinUser.MSLLHOOKSTRUCT lParam);

    short GetKeyState(int nVirtKey);

    boolean UpdateLayeredWindowIndirect(HWND hwnd, UPDATELAYEREDWINDOWINFO info);

    class UPDATELAYEREDWINDOWINFO extends Structure {
        public int cbSize;
        public HDC hdcDst;
        public Pointer pptDst;
        public Pointer psize;
        public HDC hdcSrc;
        public Pointer pptSrc;
        public int crKey;
        public Pointer pblend;
        public int dwFlags;
        public Pointer prcDirty;

        @Override
        protected List<String> getFieldOrder() {
            return List.of("cbSize", "hdcDst", "pptDst", "psize", "hdcSrc", "pptSrc", "crKey",
                    "pblend", "dwFlags", "prcDirty");
        }
    }

    class PAINTSTRUCT extends Structure {
        public WinDef.HDC hdc;
        public WinDef.BOOL fErase;
        public WinDef.RECT rcPaint;
        public WinDef.BOOL fRestore;
        public WinDef.BOOL fIncUpdate;
        public byte[] rgbReserved = new byte[32];

        @Override
        protected List<String> getFieldOrder() {
            return List.of("hdc", "fErase", "rcPaint", "fRestore", "fIncUpdate", "rgbReserved");
        }
    }

    HDC BeginPaint(HWND hWnd, PAINTSTRUCT lpPaint);
    boolean EndPaint(HWND hWnd, PAINTSTRUCT lpPaint);
    int FillRect(WinDef.HDC hDC, WinDef.RECT lprc, WinDef.HBRUSH hbr);

    boolean SetProcessDpiAwarenessContext(HANDLE dpiContext);
    long DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2 = -4L;

    int GetSystemMetricsForDpi(int nIndex, int dpi);

    HKL LoadKeyboardLayoutA(String pwszKLID, int Flags);

    HCURSOR CreateCursor(HINSTANCE hInst, int xHotSpot, int yHotSpot, int nWidth,
                         int nHeight, byte[] pvANDPlane, byte[] pvXORPlane);
    HANDLE CopyImage(HANDLE hImage, UINT uType, int cxDesired, int cyDesired, UINT fuFlags);

    HANDLE LoadImageW(WinDef.HINSTANCE hInst, Pointer name, int uType, int cx, int cy,
                      int fuLoad);

    int LR_SHARED = 0x00008000;

    WinDef.HICON CreateIconIndirect(WinGDI.ICONINFO piconinfo);

    boolean DestroyIcon(WinDef.HICON hIcon);

    int IMAGE_CURSOR = 2;

    boolean SetSystemCursor(HANDLE hcur, UINT id);

    boolean SystemParametersInfoA(UINT uiAction, UINT uiParam, Object pvParam, UINT fWinIni);

    static int systemParameter(int action) {
        WinDef.DWORD[] value = {new WinDef.DWORD(0)};
        INSTANCE.SystemParametersInfoA(new UINT(action), new UINT(0), value, new UINT(0));
        return value[0].intValue();
    }

    int SPI_SETCURSORS = 0x0057;
    int SPI_GETMOUSESPEED = 0x0070;
    int SPI_GETWHEELSCROLLLINES = 0x0068;
    int SPI_SETMOUSESPEED = 0x0071;
    int SPI_GETKEYBOARDSPEED = 0x000A;
    int SPI_GETKEYBOARDDELAY = 0x0016;
    // Constants for mouse thresholds and acceleration.
    int SPI_GETMOUSE = 0x0003;
    int SPI_SETMOUSE = 0x0004;

    HWND HWND_TOPMOST = new HWND(new Pointer(-1));
    HWND HWND_NOTOPMOST = new HWND(new Pointer(-2));

    int DrawText(HDC hdc, String lpchText, int cchText, RECT lprc, UINT format);

    HKL ActivateKeyboardLayout(HKL hkl, int flags);

    int GetKeyboardType(int typeFlag);

    /**
     * Determines whether the specified window is minimized (iconic).
     */
    boolean IsIconic(WinDef.HWND hWnd);

    boolean ValidateRect(WinDef.HWND hWnd, WinDef.RECT lpRect);

    boolean EnumThreadWindows(int dwThreadId, WinUser.WNDENUMPROC lpfn, Pointer lParam);

    HWND WindowFromPoint(WinDef.POINT.ByValue point);

    HANDLE OpenInputDesktop(int dwFlags, boolean fInherit, int dwDesiredAccess);
    boolean CloseDesktop(HANDLE hDesktop);
    int DESKTOP_SWITCHDESKTOP = 0x0100;

    boolean SetWindowDisplayAffinity(WinDef.HWND hWnd, int dwAffinity);
    int WDA_NONE = 0x00000000;
    int WDA_EXCLUDEFROMCAPTURE = 0x00000011;

    int MsgWaitForMultipleObjects(int nCount, PointerByReference pHandles, boolean fWaitAll,
                                  int dwMilliseconds, int dwWakeMask);
    int QS_ALLINPUT = 0x04FF;
    int PM_REMOVE = 1;

    /** The x and y of the cursor. */
    boolean GetCursorPos(int[] lpPoint);

    boolean DrawIconEx(HDC hdc, int xLeft, int yTop, HICON hIcon,
                       int cxWidth, int cyWidth, int istepIfAniCur,
                       WinDef.HBRUSH hbrFlickerFreeDraw, int diFlags);
    int DI_NORMAL = 0x0003;

    boolean DestroyCursor(HCURSOR hCursor);

    int GetDisplayConfigBufferSizes(int flags, IntByReference numPathArrayElements,
                                    IntByReference numModeInfoArrayElements);
    int QueryDisplayConfig(int flags, IntByReference numPathArrayElements, Pointer pathArray,
                           IntByReference numModeInfoArrayElements, Pointer modeInfoArray,
                           Pointer currentTopologyId);
    int DisplayConfigGetDeviceInfo(Pointer requestPacket);
    int QDC_ONLY_ACTIVE_PATHS = 0x00000002;
    int DISPLAYCONFIG_DEVICE_INFO_GET_SOURCE_NAME = 1;
    int DISPLAYCONFIG_DEVICE_INFO_GET_ADVANCED_COLOR_INFO = 9;
    int DISPLAYCONFIG_DEVICE_INFO_GET_SDR_WHITE_LEVEL = 11;

    boolean OpenClipboard(HWND hWndNewOwner);
    boolean EmptyClipboard();
    Pointer SetClipboardData(int uFormat, Pointer hMem);
    boolean CloseClipboard();
    int GetClipboardSequenceNumber();
    int CF_UNICODETEXT = 13;

}