package mousemaster.platform.linux;

/**
 * The process id is null when the desktop does not tell it. We read the app id only when the desktop
 * does not tell the process id.
 */
record LinuxActiveWindow(long id, Integer processId, String appId) {
}
