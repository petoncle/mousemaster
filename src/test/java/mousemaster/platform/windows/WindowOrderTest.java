package mousemaster.platform.windows;

import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinUser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledOnOs(OS.WINDOWS)
class WindowOrderTest {

    @Test
    void eachThreadOrdersItsOwnWindowsWithoutWaitingForTheOtherThread() throws Exception {
        WindowOrder windowOrder = new WindowOrder();
        List<WindowsLayeredWindow> mainWindows = List.of(overlayWindow(), overlayWindow());
        WinDef.HWND hintMeshHwnd = mainWindows.get(0).hwnd();
        WinDef.HWND zoomHwnd = mainWindows.get(1).hwnd();
        ExecutorService indicatorThread = Executors.newSingleThreadExecutor();
        // As in WindowsIndicatorLoop.run: the first window of the thread would own its IME
        // window, which tests that run before this one can create.
        List<WindowsLayeredWindow> indicatorWindows = indicatorThread.submit(() -> {
            Imm32.INSTANCE.ImmDisableIME(Kernel32.INSTANCE.GetCurrentThreadId());
            return List.of(overlayWindow(), overlayWindow());
        }).get();
        WinDef.HWND indicatorHwndAboveOverlay = indicatorWindows.get(0).hwnd();
        WinDef.HWND indicatorHwndBelowOverlay = indicatorWindows.get(1).hwnd();
        try {
            indicatorThread.submit(() -> windowOrder.setIndicatorHwnds(
                    List.of(indicatorHwndAboveOverlay), List.of(indicatorHwndBelowOverlay),
                    false)).get();
            Duration busyDuration = Duration.ofSeconds(1);
            CountDownLatch indicatorThreadBusy = new CountDownLatch(1);
            CountDownLatch mainThreadDone = new CountDownLatch(1);
            indicatorThread.submit(() -> {
                indicatorThreadBusy.countDown();
                Thread.sleep(busyDuration);
                WinUser.MSG message = new WinUser.MSG();
                while (!mainThreadDone.await(1, TimeUnit.MILLISECONDS))
                    while (User32.INSTANCE.PeekMessage(message, null, 0, 0,
                            ExtendedUser32.PM_REMOVE))
                        User32.INSTANCE.DispatchMessage(message);
                return null;
            });
            indicatorThreadBusy.await();
            // As Qt does when it shows a window without the stay-on-top flag.
            User32.INSTANCE.SetWindowPos(hintMeshHwnd, ExtendedUser32.HWND_NOTOPMOST, 0, 0,
                    0, 0, WinUser.SWP_NOMOVE | WinUser.SWP_NOSIZE | WinUser.SWP_NOACTIVATE);
            long before = System.nanoTime();
            windowOrder.setHintMeshAndZoomHwnds(List.of(hintMeshHwnd), zoomHwnd,
                    false);
            long orderDuration = System.nanoTime() - before;
            mainThreadDone.countDown();
            assertTrue(orderDuration < busyDuration.toNanos() / 2);
            assertEquals(List.of(indicatorHwndAboveOverlay, hintMeshHwnd,
                            indicatorHwndBelowOverlay, zoomHwnd),
                    zOrder(List.of(hintMeshHwnd, zoomHwnd, indicatorHwndAboveOverlay,
                            indicatorHwndBelowOverlay)));
            for (WinDef.HWND hwnd : List.of(indicatorHwndAboveOverlay, hintMeshHwnd,
                    indicatorHwndBelowOverlay, zoomHwnd))
                assertTrue((User32.INSTANCE.GetWindowLongPtr(hwnd, WinUser.GWL_EXSTYLE)
                                           .longValue() & User32.WS_EX_TOPMOST) != 0);
        }
        finally {
            indicatorThread.submit(() -> indicatorWindows.forEach(
                    window -> User32.INSTANCE.DestroyWindow(window.hwnd()))).get();
            indicatorThread.shutdown();
            mainWindows.forEach(window -> User32.INSTANCE.DestroyWindow(window.hwnd()));
        }
    }

    /** Hidden: it cannot take the focus. */
    private static WindowsLayeredWindow overlayWindow() {
        WindowsLayeredWindow window = new WindowsLayeredWindow(false);
        WindowsOverlay.applyOverlayExStyles(window.hwnd());
        return window;
    }

    /** Top first. */
    private static List<WinDef.HWND> zOrder(List<WinDef.HWND> hwnds) {
        List<WinDef.HWND> orderedHwnds = new ArrayList<>();
        for (WinDef.HWND hwnd = User32.INSTANCE.GetWindow(hwnds.getFirst(),
                new WinDef.DWORD(User32.GW_HWNDFIRST)); hwnd != null;
             hwnd = User32.INSTANCE.GetWindow(hwnd, new WinDef.DWORD(User32.GW_HWNDNEXT)))
            if (hwnds.contains(hwnd))
                orderedHwnds.add(hwnd);
        return orderedHwnds;
    }

}
