#include <IOKit/IOKitLib.h>
#include <IOKit/hid/IOHIDLib.h>
#include <IOKit/hidsystem/IOHIDParameter.h>
#include <cstdio>
#include <cstdlib>
#include <initializer_list>
#include <poll.h>
#include <unistd.h>

struct DKEvent {
    uint64_t value;
    uint32_t page;
    uint32_t code;
    uint64_t deviceHash;
};

extern int fd[2];
extern CFRunLoopRef listener_loop;
int init_sink();
bool capture_device(IOHIDDeviceRef device, uint64_t deviceHash);
extern "C" {
    bool is_sink_ready();
    int send_key(DKEvent* event);
    int wait_key(DKEvent* event);
    void release_input_only();
    void release();
}

static void check(bool passed, const char* message) {
    if (passed)
        return;
    fprintf(stderr, "FAIL: %s\n", message);
    std::_Exit(1);
}

static io_service_t virtualKeyboard() {
    io_iterator_t devices;
    IOServiceGetMatchingServices(0, IOServiceMatching("IOHIDDevice"), &devices);
    io_service_t keyboard = 0;
    while (io_service_t device = IOIteratorNext(devices)) {
        auto product = static_cast<CFStringRef>(
                IORegistryEntryCreateCFProperty(device, CFSTR("Product"), nullptr, 0));
        if (product && CFStringHasPrefix(
                product, CFSTR("Karabiner DriverKit VirtualHIDKeyboard"))) {
            check(!keyboard, "more than one virtual keyboard");
            keyboard = device;
        }
        else
            IOObjectRelease(device);
        if (product)
            CFRelease(product);
    }
    IOObjectRelease(devices);
    return keyboard;
}

static void expect(uint32_t page, uint32_t code, uint64_t value) {
    pollfd input{fd[0], POLLIN, 0};
    DKEvent event;
    do {
        while (!poll(&input, 1, 0))
            CFRunLoopRunInMode(kCFRunLoopDefaultMode, 0.01, true);
        check(wait_key(&event), "input ended");
        // The virtual device also reports its HID array and the rollover flag.
    } while (event.code == UINT32_MAX || (event.page == 7 && event.code == 1));
    if (event.page != page || event.code != code || event.value != value) {
        fprintf(stderr, "Expected %x:%x=%llu, got %x:%x=%llu\n",
                page, code, value, event.page, event.code, event.value);
        std::_Exit(1);
    }
}

static void send(uint32_t page, uint32_t code, uint64_t value) {
    DKEvent event{value, page, code, 0};
    check(!send_key(&event), "could not send the test key");
}

int main() {
    alarm(15);
    check(!virtualKeyboard(), "another virtual keyboard is active");
    check(pipe(fd) == 0 && !init_sink(), "could not start the virtual keyboard");
    while (!is_sink_ready())
        usleep(10000);
    io_service_t keyboard = virtualKeyboard();
    check(keyboard, "no virtual keyboard");
    listener_loop = CFRunLoopGetCurrent();
    check(capture_device(IOHIDDeviceCreate(nullptr, keyboard), 1),
          "could not grab the test device");

    send(7, 0x3b, 1);
    expect(7, 0x3b, 1);
    send(7, 0x3b, 0);
    expect(7, 0x3b, 0);

    // MacBookPro18,4 FnFunctionUsageMap.
    CFStringRef map = CFSTR("0x0007003a,0x00ff0005,0x0007003b,0x00ff0004,0x0007003c,0xff010010,"
                            "0x0007003d,0x000c0221,0x0007003e,0x000c00cf,0x0007003f,0x0001009b,"
                            "0x00070040,0x000c00b4,0x00070041,0x000c00cd,0x00070042,0x000c00b3,"
                            "0x00070043,0x000c00e2,0x00070044,0x000c00ea,0x00070045,0x000c00e9");
    check(!IORegistryEntrySetCFProperty(keyboard, CFSTR(kFnFunctionUsageMapKey), map),
          "could not set the test keyboard map");
    IOObjectRelease(keyboard);
    io_service_t system = IOServiceGetMatchingService(0, IOServiceMatching("IOHIDSystem"));
    auto parameters = static_cast<CFDictionaryRef>(
            IORegistryEntryCreateCFProperty(system, CFSTR("HIDParameters"), nullptr, 0));
    int standard;
    auto mode = static_cast<CFNumberRef>(
            CFDictionaryGetValue(parameters, CFSTR(kIOHIDFKeyModeKey)));
    check(mode && CFNumberGetValue(mode, kCFNumberIntType, &standard),
          "no function key setting");
    CFRelease(parameters);
    IOObjectRelease(system);

    struct Usage { uint32_t page, code; };
    Usage functions[] = {{0xff, 5}, {0xff, 4}, {0xff01, 0x10}, {12, 0x221}, {12, 0xcf}, {1, 0x9b},
                         {12, 0xb4}, {12, 0xcd}, {12, 0xb3}, {12, 0xe2}, {12, 0xea}, {12, 0xe9}};
    for (uint32_t fnPage : {0xff, 0xff01}) {
        for (bool fn : {false, true}) {
            uint32_t key = 0x3a;
            for (Usage function : functions) {
                if (fn) {
                    send(fnPage, 3, 1);
                    expect(fnPage, 3, 1);
                }
                Usage usage = fn == standard ? function : Usage{7, key};
                send(7, key, 1);
                expect(usage.page, usage.code, 1);
                if (fn) {
                    send(fnPage, 3, 0);
                    expect(fnPage, 3, 0);
                }
                send(7, key, 0);
                expect(usage.page, usage.code, 0);
                key++;
            }
        }
    }
    if (standard) {
        send(0xff, 3, 1);
        expect(0xff, 3, 1);
    }
    send(7, 0xe3, 1);
    expect(7, 0xe3, 1);
    send(7, 0x3e, 1);
    expect(7, 0x3e, 1);
    send(7, 0x3e, 0);
    expect(7, 0x3e, 0);
    send(7, 0xe3, 0);
    expect(7, 0xe3, 0);
    send(7, 0x45, 1);
    expect(12, 0xe9, 1);
    release_input_only();
    expect(12, 0xe9, 0);
    if (standard)
        expect(0xff, 3, 0);
    release();
    puts("Function keys passed");
}
