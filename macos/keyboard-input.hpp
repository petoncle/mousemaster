#include <IOKit/hidsystem/IOHIDLib.h>
#include <IOKit/hidsystem/IOHIDParameter.h>
#include <iomanip>
#include <map>
#include <sstream>

struct HidUsage {
    uint32_t page;
    uint32_t code;

    auto operator<=>(const HidUsage&) const = default;
};

static bool useStandardFunctionKeys() {
    io_service_t system = IOServiceGetMatchingService(0, IOServiceMatching("IOHIDSystem"));
    io_connect_t connection;
    IOReturn result = IOServiceOpen(system, mach_task_self(), kIOHIDParamConnectType, &connection);
    IOObjectRelease(system);
    if (result != kIOReturnSuccess)
        return false;
    CFTypeRef mode = nullptr;
    IOHIDCopyCFTypeParameter(connection, CFSTR(kIOHIDFKeyModeKey), &mode);
    IOServiceClose(connection);
    int value = 0;
    if (mode) {
        CFNumberGetValue(static_cast<CFNumberRef>(mode), kCFNumberIntType, &value);
        CFRelease(mode);
    }
    return value != 0;
}

struct GrabbedKeyboard {
    IOHIDDeviceRef device;
    uint64_t deviceHash;
    std::map<uint32_t, HidUsage> functionUsageByCode;
    std::map<HidUsage, HidUsage> pressedUsageByKey;

    void readFunctionKeyMap() {
        // The event driver below the keyboard in the IORegistry supplies the map.
        CFTypeRef property = IORegistryEntrySearchCFProperty(
                IOHIDDeviceGetService(device), kIOServicePlane, CFSTR(kFnFunctionUsageMapKey),
                nullptr, kIORegistryIterateRecursively);
        if (!property)
            return;
        if (CFGetTypeID(property) == CFStringGetTypeID()) {
            std::istringstream pairs(CFStringToStdString(static_cast<CFStringRef>(property)));
            pairs >> std::setbase(0);
            uint32_t key, function;
            char comma;
            while (pairs >> key >> comma >> function && comma == ',') {
                // Karabiner accepts these Apple brightness usages but macOS ignores them.
                if (function == 0xff010020)
                    function = (kHIDPage_Consumer << 16) |
                               kHIDUsage_Csmr_DisplayBrightnessIncrement;
                if (function == 0xff010021)
                    function = (kHIDPage_Consumer << 16) |
                               kHIDUsage_Csmr_DisplayBrightnessDecrement;
                if ((key >> 16) == kHIDPage_KeyboardOrKeypad && function)
                    functionUsageByCode[key & 0xffff] = {function >> 16, function & 0xffff};
                if (!(pairs >> comma) || comma != ',')
                    break;
            }
        }
        CFRelease(property);
    }

    bool isAppleIso() const {
        io_iterator_t entries;
        IORegistryEntryCreateIterator(IOHIDDeviceGetService(device), kIOServicePlane,
                                      kIORegistryIterateRecursively, &entries);
        int type = kIOHIDStandardTypeUnspecified;
        while (io_service_t entry = IOIteratorNext(entries)) {
            CFTypeRef property = IORegistryEntryCreateCFProperty(
                    entry, CFSTR(kIOHIDStandardTypeKey), nullptr, 0);
            if (property) {
                if (IOObjectConformsTo(entry, "AppleHIDKeyboardEventDriverV2"))
                    CFNumberGetValue(static_cast<CFNumberRef>(property), kCFNumberIntType, &type);
                CFRelease(property);
            }
            IOObjectRelease(entry);
        }
        IOObjectRelease(entries);
        return type == kIOHIDStandardTypeISO;
    }

    HidUsage usageFromPress(HidUsage key) {
        // Apple's driver swaps these two keys of its ISO keyboards, and we read them before it.
        if (key.page == kHIDPage_KeyboardOrKeypad &&
            (key.code == kHIDUsage_KeyboardGraveAccentAndTilde ||
             key.code == kHIDUsage_KeyboardNonUSBackslash) && isAppleIso())
            return {key.page, key.code == kHIDUsage_KeyboardNonUSBackslash ?
                    kHIDUsage_KeyboardGraveAccentAndTilde : kHIDUsage_KeyboardNonUSBackslash};
        if (key.page != kHIDPage_KeyboardOrKeypad || key.code < kHIDUsage_KeyboardF1 ||
            key.code > kHIDUsage_KeyboardF12)
            return key;
        // macOS reserves Command+F5 for VoiceOver.
        if (key.code == kHIDUsage_KeyboardF5 &&
            (pressedUsageByKey.contains({key.page, kHIDUsage_KeyboardLeftGUI}) ||
             pressedUsageByKey.contains({key.page, kHIDUsage_KeyboardRightGUI})))
            return key;
        if (functionUsageByCode.empty())
            readFunctionKeyMap();
        auto function = functionUsageByCode.find(key.code);
        if (function == functionUsageByCode.end())
            return key;
        bool fnPressed = pressedUsageByKey.contains({0xff, 3}) ||
                         pressedUsageByKey.contains({0xff01, 3});
        return fnPressed == useStandardFunctionKeys() ? function->second : key;
    }

    void writeEvent(HidUsage usage, uint64_t value) const {
        DKEvent event{value, usage.page, usage.code, deviceHash};
        write(fd[1], &event, sizeof(event));
    }

    void writeKey(HidUsage key, uint64_t value) {
        auto pressed = pressedUsageByKey.find(key);
        if (pressed != pressedUsageByKey.end()) {
            writeEvent(pressed->second, value);
            if (value == 0)
                pressedUsageByKey.erase(pressed);
        }
        else if (value == 1) {
            HidUsage usage = usageFromPress(key);
            pressedUsageByKey.emplace(key, usage);
            writeEvent(usage, value);
        }
        else
            writeEvent(key, value);
    }

    void releaseKeys() {
        for (const auto& [key, usage] : pressedUsageByKey)
            writeEvent(usage, 0);
        pressedUsageByKey.clear();
    }
};

static std::unordered_map<IOHIDDeviceRef, GrabbedKeyboard> keyboardByDevice;

static void removeKeyboard(void* context, IOReturn, void*) {
    auto& keyboard = *static_cast<GrabbedKeyboard*>(context);
    keyboard.releaseKeys();
    IOHIDDeviceRef device = keyboard.device;
    keyboardByDevice.erase(device);
    CFRelease(device);
}
