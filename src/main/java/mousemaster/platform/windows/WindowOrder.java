package mousemaster.platform.windows;

import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinUser;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

/** Each thread orders only its own windows: a thread that moves a window of another thread
 *  waits until that thread pumps its messages. */
final class WindowOrder {

    private final Lock lock = new ReentrantLock();
    private List<WinDef.HWND> indicatorHwndsAboveOverlay = List.of();
    private List<WinDef.HWND> hintMeshHwnds = List.of();
    private List<WinDef.HWND> indicatorHwndsBelowOverlay = List.of();
    private WinDef.HWND zoomHwnd;

    void setIndicatorHwnds(List<WinDef.HWND> indicatorHwndsAboveOverlay,
                           List<WinDef.HWND> indicatorHwndsBelowOverlay, boolean zoomed) {
        lock.lock();
        try {
            this.indicatorHwndsAboveOverlay = indicatorHwndsAboveOverlay;
            this.indicatorHwndsBelowOverlay = indicatorHwndsBelowOverlay;
            Set<WinDef.HWND> ownHwnds = new HashSet<>(indicatorHwndsAboveOverlay);
            ownHwnds.addAll(indicatorHwndsBelowOverlay);
            enforceTopmost(ownHwnds, zoomed);
        }
        finally {
            lock.unlock();
        }
    }

    void setHintMeshAndZoomHwnds(List<WinDef.HWND> hintMeshHwnds, WinDef.HWND zoomHwnd,
                                 boolean zoomed) {
        lock.lock();
        try {
            this.hintMeshHwnds = hintMeshHwnds;
            this.zoomHwnd = zoomHwnd;
            Set<WinDef.HWND> ownHwnds = new HashSet<>(hintMeshHwnds);
            if (zoomHwnd != null)
                ownHwnds.add(zoomHwnd);
            enforceTopmost(ownHwnds, zoomed);
        }
        finally {
            lock.unlock();
        }
    }

    private void enforceTopmost(Set<WinDef.HWND> ownHwnds, boolean zoomed) {
        List<WinDef.HWND> hwnds = new ArrayList<>(indicatorHwndsAboveOverlay);
        hwnds.addAll(hintMeshHwnds);
        hwnds.addAll(indicatorHwndsBelowOverlay);
        if (zoomHwnd != null)
            hwnds.add(zoomHwnd);
        for (int index = 0; index < hwnds.size(); index++) {
            WinDef.HWND hwnd = hwnds.get(index);
            if (!ownHwnds.contains(hwnd))
                continue;
            // A window can lose the topmost style. During zoom, HWND_TOPMOST makes the
            // compositor redraw the desktop, which shows as a flicker of the indicator.
            if (!topmost(hwnd) || index == 0 && !zoomed)
                setWindowTopmost(hwnd);
            // Below a window that is not topmost, a window loses the topmost style.
            if (index > 0 && topmost(hwnds.get(index - 1)) &&
                !hwnd.equals(windowBelow(hwnds.get(index - 1), hwnds)))
                User32.INSTANCE.SetWindowPos(hwnd, hwnds.get(index - 1), 0, 0, 0, 0,
                        WinUser.SWP_NOMOVE | WinUser.SWP_NOSIZE | WinUser.SWP_NOACTIVATE);
        }
    }

    /** A window that shows nothing does not come between two of ours, as our hidden IME window
     *  directly above the overlay that owns it. */
    private static WinDef.HWND windowBelow(WinDef.HWND hwnd, List<WinDef.HWND> hwnds) {
        WinDef.HWND nextHwnd = hwnd;
        do {
            nextHwnd = User32.INSTANCE.GetWindow(nextHwnd,
                    new WinDef.DWORD(User32.GW_HWNDNEXT));
        } while (nextHwnd != null && !hwnds.contains(nextHwnd) && !showing(nextHwnd));
        return nextHwnd;
    }

    private static boolean showing(WinDef.HWND hwnd) {
        WinDef.RECT rect = new WinDef.RECT();
        User32.INSTANCE.GetWindowRect(hwnd, rect);
        return User32.INSTANCE.IsWindowVisible(hwnd) && !Dwmapi.isCloaked(hwnd) &&
               rect.right > rect.left && rect.bottom > rect.top;
    }

    static void setWindowTopmost(WinDef.HWND hwnd) {
        User32.INSTANCE.SetWindowPos(hwnd, ExtendedUser32.HWND_TOPMOST, 0, 0, 0, 0,
                WinUser.SWP_NOMOVE | WinUser.SWP_NOSIZE | WinUser.SWP_NOACTIVATE);
    }

    private static boolean topmost(WinDef.HWND hwnd) {
        return (User32.INSTANCE.GetWindowLongPtr(hwnd, WinUser.GWL_EXSTYLE).longValue() &
                User32.WS_EX_TOPMOST) != 0;
    }

}
