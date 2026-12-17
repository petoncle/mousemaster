package mousemaster.platform.macos;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.PointerByReference;

/** The accessibility API, which needs the Accessibility permission. */
public interface ApplicationServices extends Library {

    ApplicationServices INSTANCE =
            Native.load("ApplicationServices", ApplicationServices.class);

    int cgPointType = 1;
    int cgSizeType = 2;
    int cgRectType = 3;
    int cfRangeType = 4;

    /** Shows no prompt. */
    boolean AXIsProcessTrusted();

    Pointer AXUIElementCreateApplication(int processId);

    Pointer AXUIElementCreateSystemWide();

    /** 0 on success. */
    int AXUIElementCopyAttributeValue(Pointer element, Pointer attribute,
                                      PointerByReference value);

    /** 0 on success. */
    int AXUIElementCopyParameterizedAttributeValue(Pointer element, Pointer attribute,
                                                   Pointer parameter, PointerByReference value);

    /** 0 on success. */
    int AXUIElementCopyElementAtPosition(Pointer application, float x, float y,
                                         PointerByReference element);

    /** 0 on success. */
    int AXUIElementGetPid(Pointer element, int[] processId);

    /** 0 on success. Undocumented: gives the window number that SkyLight takes. */
    int _AXUIElementGetWindow(Pointer element, int[] windowId);

    /** Writes the components of a point, a size or a rectangle, avoiding a struct return. */
    boolean AXValueGetValue(Pointer value, int type, double[] components);

    Pointer AXValueCreate(int type, double[] components);

    Pointer AXValueCreate(int type, long[] components);

    /** 0 on success. */
    int AXUIElementCopyActionNames(Pointer element, PointerByReference names);

    /** 0 on success; Chromium answers not-implemented and acts on it anyway. */
    int AXUIElementSetAttributeValue(Pointer element, Pointer attribute, Pointer value);

}
