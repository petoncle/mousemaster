package mousemaster.platform.macos;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;

public interface CoreFoundation extends Library {

    CoreFoundation INSTANCE = Native.load("CoreFoundation", CoreFoundation.class);

    int utf8Encoding = 0x08000100;

    Pointer CFStringCreateWithCString(Pointer allocator, String string, int encoding);

    Pointer CFDictionaryGetValue(Pointer dictionary, Pointer key);

    boolean CFBooleanGetValue(Pointer value);

    int doubleType = 13;
    int intType = 9;

    boolean CFNumberGetValue(Pointer number, int type, double[] value);

    boolean CFNumberGetValue(Pointer number, int type, int[] value);

    Pointer CFNumberCreate(Pointer allocator, int type, int[] value);

    Pointer CFArrayCreate(Pointer allocator, Pointer[] values, long count, Pointer callBacks);

    long CFArrayGetCount(Pointer array);

    Pointer CFArrayGetValueAtIndex(Pointer array, long index);

    boolean CFStringGetCString(Pointer string, byte[] buffer, long size, int encoding);

    long CFStringGetLength(Pointer string);

    long CFStringGetTypeID();

    long CFGetTypeID(Pointer ref);

    boolean CFEqual(Pointer ref, Pointer otherRef);

    Pointer CFDataGetBytePtr(Pointer data);

    Pointer CFDataCreate(Pointer allocator, byte[] bytes, long length);

    /** Global variables, not functions. */
    NativeLibrary library = NativeLibrary.getInstance("CoreFoundation");

    Pointer anyHost = library.getGlobalVariableAddress("kCFPreferencesAnyHost").getPointer(0);

    Pointer booleanTrue = library.getGlobalVariableAddress("kCFBooleanTrue").getPointer(0);

    Pointer typeArrayCallBacks = library.getGlobalVariableAddress("kCFTypeArrayCallBacks");

    Pointer runLoopCommonModes =
            library.getGlobalVariableAddress("kCFRunLoopCommonModes").getPointer(0);

    /**
     * Reading another user's preference: running as root, the current user is root, whose
     * keyboard layout is not the one being typed on.
     */
    Pointer CFPreferencesCopyValue(Pointer key, Pointer applicationId, Pointer userName,
                                   Pointer hostName);

    Pointer CFRetain(Pointer ref);

    long CFHash(Pointer ref);

    void CFRelease(Pointer ref);

    Pointer CFMachPortCreateRunLoopSource(Pointer allocator, Pointer port, long order);

    Pointer CFRunLoopGetMain();

    void CFRunLoopAddSource(Pointer runLoop, Pointer source, Pointer mode);

}
