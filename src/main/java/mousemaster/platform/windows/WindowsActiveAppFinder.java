package mousemaster.platform.windows;

import com.sun.jna.Native;
import com.sun.jna.platform.win32.*;
import com.sun.jna.ptr.IntByReference;
import mousemaster.platform.ActiveAppFinder;
import mousemaster.platform.App;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;

public class WindowsActiveAppFinder implements ActiveAppFinder {

    private static final Logger logger = LoggerFactory.getLogger(WindowsActiveAppFinder.class);

    private IntByReference processId = new IntByReference();
    private char[] executableNameChars = new char[1024];
    String lastExecutableName;
    private WinDef.HWND lastHwnd;
    private String lastIgnoredExecutableName;
    private boolean lastAttemptFailed;

    @Override
    public App activeApp() {
        WinDef.HWND hwnd = User32.INSTANCE.GetForegroundWindow();
        if (hwnd != null && hwnd.equals(lastHwnd))
            return new App(lastExecutableName);
        lastHwnd = null;
        User32.INSTANCE.GetWindowThreadProcessId(hwnd, processId);
        WinNT.HANDLE processHandle = Kernel32.INSTANCE.OpenProcess(
                Kernel32.PROCESS_QUERY_INFORMATION | Kernel32.PROCESS_VM_READ,
                false, processId.getValue());
        if (processHandle == null) {
            if (!lastAttemptFailed)
                logger.info("Unable to find the name of the active app");
            lastAttemptFailed = true;
            lastExecutableName = null;
            return null;
        }
        if (ExtendedPsapi.INSTANCE.GetModuleBaseNameW(processHandle, null,
                executableNameChars,
                executableNameChars.length) == 0) {
            Kernel32.INSTANCE.CloseHandle(processHandle);
            if (!lastAttemptFailed)
                logger.info("Unable to find the name of the active app");
            lastAttemptFailed = true;
            lastExecutableName = null;
            return null;
        }
        lastAttemptFailed = false;
        String executableName = Native.toString(executableNameChars).replaceAll(" ", "");
        Kernel32.INSTANCE.CloseHandle(processHandle);
        WinDef.RECT windowRect = WindowsOverlay.windowRectExcludingShadow(hwnd);
        if (windowRect.right - windowRect.left == 0 ||
            windowRect.bottom - windowRect.top == 0) {
            if (!executableName.equals(lastIgnoredExecutableName)) {
                logger.debug(
                        "Ignoring active app change from " + lastExecutableName + " to " +
                        executableName + ", zero-sized window " +
                        windowSizeAndPosition(windowRect));
                lastIgnoredExecutableName = executableName;
            }
            return new App(lastExecutableName);
        }
        // IsIconic can return false for some minimized/off-screen windows.
        // Use MonitorFromRect to find out if a window intersects with a monitor.
        boolean isMinimized = ExtendedUser32.INSTANCE.IsIconic(hwnd) ||
                              User32.INSTANCE.MonitorFromRect(windowRect,
                                      WinUser.MONITOR_DEFAULTTONULL) == null;
        if (isMinimized) {
            if (!executableName.equals(lastIgnoredExecutableName)) {
                logger.debug(
                        "Ignoring active app change from " + lastExecutableName + " to " +
                        executableName + ", minimized window " +
                        windowSizeAndPosition(windowRect));
                lastIgnoredExecutableName = executableName;
            }
            return new App(lastExecutableName);
        }
        lastIgnoredExecutableName = null;
        if (!Objects.equals(executableName, lastExecutableName)) {
            logger.debug((lastExecutableName == null ?
                    "Detected active app " + executableName :
                    "Detected active app change from " + lastExecutableName + " to " +
                    executableName) + ", window " + windowSizeAndPosition(windowRect));
            lastExecutableName = executableName;
        }
        lastHwnd = hwnd;
        return new App(executableName);
    }

    private static String windowSizeAndPosition(WinDef.RECT rect) {
        return (rect.right - rect.left) + "x" + (rect.bottom - rect.top) +
               " at (" + rect.left + ", " + rect.top + ")";
    }

}
