package mousemaster.platform.linux;

/** The process id is null when the X server does not know it. */
record LinuxActiveWindow(long id, Integer processId) {
}
