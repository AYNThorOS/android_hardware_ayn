/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#include "Gamepad.h"

#include <android-base/file.h>
#include <android-base/logging.h>
#include <android-base/parsedouble.h>
#include <android-base/parseint.h>
#include <android-base/stringprintf.h>
#include <android-base/strings.h>

#include <algorithm>
#include <cerrno>
#include <cmath>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <map>
#include <optional>

#include "Status.h"
#include "Sysfs.h"

namespace aidl::vendor::ayn::hardware::handheld {

namespace {

// kernel/ayn/common-modules/moorechip-joystick.c
constexpr char kJoystickDir[] = "/sys/class/moorechip-joystick/joystick/";

constexpr char kNodeLayout[] = "layout";
constexpr char kNodeTriggers[] = "triggers";
constexpr char kNodeThreshold[] = "digital_trigger_threshold";
constexpr char kNodeM0[] = "m0_function";
constexpr char kNodeM1[] = "m1_function";
constexpr char kNodeIgnoreMask[] = "ignore_mask";
constexpr char kNodeFirmware[] = "firmware_version";
constexpr char kNodeRaw[] = "raw";
constexpr char kNodeCalibration[] = "calibration";

constexpr char kKeyLayout[] = "gamepad.layout";
constexpr char kKeyTriggers[] = "gamepad.triggers";
constexpr char kKeyThreshold[] = "gamepad.digital_trigger_threshold";
constexpr char kKeyM0[] = "gamepad.m0_function";
constexpr char kKeyM1[] = "gamepad.m1_function";
constexpr char kKeyIgnoreMask[] = "gamepad.ignore_mask";
constexpr char kKeyCalibration[] = "gamepad.calibration";

const std::vector<std::string> kLayouts = {"xbox", "nintendo"};
const std::vector<std::string> kTriggerModes = {"both", "analog", "digital"};
// MOORECHIP_MAX_TRIGGER_MAG
constexpr int kMaxTriggerThreshold = 255;

// The driver's moorechip_function_map, in its order.
const std::vector<std::string> kMappableFunctions = {
        "none",
        "home",
        "select",
        "start",
        "back",
        "a",
        "b",
        "x",
        "y",
        "l1",
        "l2",
        "l3",
        "r1",
        "r2",
        "r3",
        "down",
        "up",
        "left",
        "right",
        "c",
        "z",
        "mode",
        "assist",
        "app_switch",
        "dnd",
        "brightness_down",
        "brightness_up",
        "volume_down",
        "volume_up",
        "screenshot",
        "power",
};

// MOORECHIP_CALIB_NUM_FIELDS: min:max:center:deadzone for left X, left Y,
// right X, right Y, then min:max for the left and right triggers.
constexpr size_t kCalibrationFields = 20;

bool Contains(const std::vector<std::string>& list, const std::string& value) {
    return std::find(list.begin(), list.end(), value) != list.end();
}

std::optional<std::vector<int>> ParseCalibration(const std::string& text) {
    auto fields = ::android::base::Split(::android::base::Trim(text), ":");
    if (fields.size() != kCalibrationFields) return std::nullopt;
    std::vector<int> values;
    for (const auto& field : fields) {
        int value;
        if (!::android::base::ParseInt(field, &value)) return std::nullopt;
        values.push_back(value);
    }
    return values;
}

// moorechip_abs_calib_valid()
bool IsValidAxis(int min, int max, int center, int deadzone) {
    if (min < INT16_MIN || max > INT16_MAX) return false;
    if (deadzone < 0) return false;
    if (min >= center || max <= center) return false;
    return center - min > deadzone && max - center > deadzone;
}

// moorechip_trigger_calib_valid(): min is the raw value fully pressed and max
// the one at rest, in either order.
bool IsValidTrigger(int min, int max) {
    return min >= 0 && min <= UINT16_MAX && max >= 0 && max <= UINT16_MAX && min != max;
}

bool IsValidCalibration(const std::vector<int>& v) {
    for (size_t axis = 0; axis < 4; axis++) {
        const size_t i = axis * 4;
        if (!IsValidAxis(v[i], v[i + 1], v[i + 2], v[i + 3])) return false;
    }
    return IsValidTrigger(v[16], v[17]) && IsValidTrigger(v[18], v[19]);
}

// AYN's per-unit calibration, written at the factory (or by the stock firmware's
// calibration), as "name=value" lines: left_x_min, left_x_max, left_x_center, ...,
// l2_min (raw value fully pressed), l2_max (at rest), r2_min, r2_max.
constexpr const char* kFactoryCalibrationPaths[] = {
        "/mnt/vendor/persist/odin/joys",
        "/mnt/vendor/persist/retrostation/joys",
};

// Each end of a factory trigger range is pulled in by this share of the travel, like
// the Thor Center wizard does, so that a released trigger reads 0 and a full press
// reaches the top. The rest position drifts by several percent (the Thor's left
// trigger rests 60 counts below its factory value), hence the wider rest margin.
constexpr double kTriggerRestMargin = 0.10;
constexpr double kTriggerPressedMargin = 0.03;

std::optional<std::map<std::string, double>> ReadFactoryCalibration() {
    for (const char* path : kFactoryCalibrationPaths) {
        std::string content;
        if (!::android::base::ReadFileToString(path, &content)) continue;
        std::map<std::string, double> values;
        for (const auto& line : ::android::base::Split(content, "\n")) {
            const auto fields = ::android::base::Split(line, "=");
            double value;
            if (fields.size() != 2 ||
                !::android::base::ParseDouble(::android::base::Trim(fields[1]), &value)) {
                continue;
            }
            values[::android::base::Trim(fields[0])] = value;
        }
        if (!values.empty()) return values;
    }
    return std::nullopt;
}

// The factory calibration in the driver's format, with the deadzones of base (the
// kernel's current calibration). Nullopt if a value is missing or the result is invalid.
std::optional<std::vector<int>> FactoryCalibration(const std::map<std::string, double>& factory,
                                                   std::vector<int> base) {
    auto get = [&](const std::string& name) -> std::optional<double> {
        auto it = factory.find(name);
        if (it == factory.end()) return std::nullopt;
        return it->second;
    };

    const char* axes[] = {"left_x", "left_y", "right_x", "right_y"};
    for (size_t axis = 0; axis < 4; axis++) {
        const std::string prefix = axes[axis];
        auto min = get(prefix + "_min");
        auto max = get(prefix + "_max");
        auto center = get(prefix + "_center");
        if (!min || !max || !center) return std::nullopt;
        base[axis * 4] = static_cast<int>(std::lround(*min));
        base[axis * 4 + 1] = static_cast<int>(std::lround(*max));
        base[axis * 4 + 2] = static_cast<int>(std::lround(*center));
    }

    const char* triggers[] = {"l2", "r2"};
    for (size_t trigger = 0; trigger < 2; trigger++) {
        const std::string prefix = triggers[trigger];
        auto pressed = get(prefix + "_min");
        auto rest = get(prefix + "_max");
        if (!pressed || !rest) return std::nullopt;
        const double travel = *rest - *pressed;
        base[16 + trigger * 2] = static_cast<int>(std::lround(*pressed + travel * kTriggerPressedMargin));
        base[17 + trigger * 2] = static_cast<int>(std::lround(*rest - travel * kTriggerRestMargin));
    }

    if (!IsValidCalibration(base)) return std::nullopt;
    return base;
}

std::string JoinCalibration(const std::vector<int>& values) {
    std::vector<std::string> fields;
    for (int value : values) fields.push_back(std::to_string(value));
    return ::android::base::Join(fields, ":");
}

std::optional<uint32_t> ParseHex(const std::string& text) {
    if (text.empty()) return std::nullopt;
    errno = 0;
    char* end = nullptr;
    unsigned long value = strtoul(text.c_str(), &end, 16);
    if (errno != 0 || end == text.c_str() || *end != '\0' || value > UINT32_MAX) {
        return std::nullopt;
    }
    return static_cast<uint32_t>(value);
}

std::string NodePath(const std::string& node) {
    return kJoystickDir + node;
}

}  // namespace

Gamepad::Gamepad(std::shared_ptr<Storage> storage) : storage_(std::move(storage)) {
    std::lock_guard<std::mutex> lock(mutex_);
    Restore();
}

void Gamepad::Restore() {
    if (!NodeExists(kJoystickDir)) {
        LOG(WARNING) << "No moorechip joystick";
        return;
    }

    // Same settings, and order, as AynParts restored at boot.
    const std::pair<const char*, const char*> simple[] = {
            {kNodeLayout, kKeyLayout},
            {kNodeTriggers, kKeyTriggers},
            {kNodeThreshold, kKeyThreshold},
            {kNodeM0, kKeyM0},
            {kNodeM1, kKeyM1},
            {kNodeIgnoreMask, kKeyIgnoreMask},
    };
    for (const auto& [node, key] : simple) {
        auto value = storage_->Get(key);
        if (value && NodeExists(NodePath(node))) WriteNodeLogged(NodePath(node), *value);
    }

    // The whole calibration, triggers included: it was saved by setCalibration(),
    // so it is what the user calibrated.
    if (auto saved = storage_->Get(kKeyCalibration)) {
        auto values = ParseCalibration(*saved);
        if (values && IsValidCalibration(*values)) {
            WriteNodeLogged(NodePath(kNodeCalibration), JoinCalibration(*values));
        } else {
            LOG(WARNING) << "Not restoring invalid joystick calibration";
        }
    } else if (auto factory = ReadFactoryCalibration()) {
        // Nothing calibrated yet: start from the unit's factory calibration rather than
        // the driver's defaults, which assume a wider stick range than most units have.
        auto current = ReadNode(NodePath(kNodeCalibration));
        auto currentValues = current ? ParseCalibration(*current) : std::nullopt;
        auto values = currentValues ? FactoryCalibration(*factory, *currentValues) : std::nullopt;
        if (values) {
            WriteNodeLogged(NodePath(kNodeCalibration), JoinCalibration(*values));
            LOG(INFO) << "Applied the factory joystick calibration";
        } else {
            LOG(WARNING) << "Not applying incomplete or invalid factory joystick calibration";
        }
    }
}

ndk::ScopedAStatus Gamepad::ReadLocked(const std::string& node, std::string* value) {
    const std::string path = NodePath(node);
    if (!NodeExists(path)) return Unsupported("No joystick node " + node);
    auto content = ReadNode(path);
    if (!content) return IllegalState("Failed to read joystick node " + node);
    *value = *content;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Gamepad::WriteLocked(const std::string& node, const std::string& value,
                                        const std::string& key) {
    const std::string path = NodePath(node);
    if (!NodeExists(path)) return Unsupported("No joystick node " + node);
    int err = WriteNode(path, value);
    if (err == EINVAL) return IllegalArgument("Rejected by the driver: " + value);
    if (err != 0) {
        LOG(ERROR) << "Failed to write '" << value << "' to " << path << ": " << strerror(err);
        return IllegalState("Failed to write joystick node " + node);
    }
    storage_->Set(key, value);
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Gamepad::getLayout(std::string* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    return ReadLocked(kNodeLayout, _aidl_return);
}

ndk::ScopedAStatus Gamepad::setLayout(const std::string& layout) {
    if (!Contains(kLayouts, layout)) return IllegalArgument("Unknown layout " + layout);
    std::lock_guard<std::mutex> lock(mutex_);
    return WriteLocked(kNodeLayout, layout, kKeyLayout);
}

ndk::ScopedAStatus Gamepad::getTriggerMode(std::string* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    return ReadLocked(kNodeTriggers, _aidl_return);
}

ndk::ScopedAStatus Gamepad::setTriggerMode(const std::string& mode) {
    if (!Contains(kTriggerModes, mode)) return IllegalArgument("Unknown trigger mode " + mode);
    std::lock_guard<std::mutex> lock(mutex_);
    return WriteLocked(kNodeTriggers, mode, kKeyTriggers);
}

ndk::ScopedAStatus Gamepad::getDigitalTriggerThreshold(int32_t* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    std::string value;
    auto status = ReadLocked(kNodeThreshold, &value);
    if (!status.isOk()) return status;
    if (!::android::base::ParseInt(value, _aidl_return)) return IllegalState("Bad threshold");
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Gamepad::setDigitalTriggerThreshold(int32_t threshold) {
    if (threshold < 0 || threshold > kMaxTriggerThreshold) {
        return IllegalArgument("Threshold out of range");
    }
    std::lock_guard<std::mutex> lock(mutex_);
    return WriteLocked(kNodeThreshold, std::to_string(threshold), kKeyThreshold);
}

ndk::ScopedAStatus Gamepad::getMappableFunctions(std::vector<std::string>* _aidl_return) {
    *_aidl_return = kMappableFunctions;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Gamepad::getMButtonFunction(int32_t button, std::string* _aidl_return) {
    if (button != 0 && button != 1) return IllegalArgument("Unknown M button");
    std::lock_guard<std::mutex> lock(mutex_);
    return ReadLocked(button == 0 ? kNodeM0 : kNodeM1, _aidl_return);
}

ndk::ScopedAStatus Gamepad::setMButtonFunction(int32_t button, const std::string& function) {
    if (button != 0 && button != 1) return IllegalArgument("Unknown M button");
    if (!Contains(kMappableFunctions, function)) {
        return IllegalArgument("Unknown function " + function);
    }
    std::lock_guard<std::mutex> lock(mutex_);
    return WriteLocked(button == 0 ? kNodeM0 : kNodeM1, function, button == 0 ? kKeyM0 : kKeyM1);
}

ndk::ScopedAStatus Gamepad::getIgnoreMask(int32_t* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    std::string value;
    auto status = ReadLocked(kNodeIgnoreMask, &value);
    if (!status.isOk()) return status;
    auto mask = ParseHex(value);
    if (!mask) return IllegalState("Bad ignore mask");
    *_aidl_return = static_cast<int32_t>(*mask);
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Gamepad::setIgnoreMask(int32_t mask) {
    // The driver takes any 32-bit mask, in hex.
    std::lock_guard<std::mutex> lock(mutex_);
    return WriteLocked(kNodeIgnoreMask,
                       ::android::base::StringPrintf("%x", static_cast<uint32_t>(mask)),
                       kKeyIgnoreMask);
}

ndk::ScopedAStatus Gamepad::getFirmwareVersion(std::string* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    return ReadLocked(kNodeFirmware, _aidl_return);
}

ndk::ScopedAStatus Gamepad::getRawAxes(std::vector<int32_t>* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    std::string value;
    auto status = ReadLocked(kNodeRaw, &value);
    if (!status.isOk()) return status;

    // "%04x:%d:%d:%d:%d:%d:%d": keys, lx, ly, rx, ry, left trigger, right trigger.
    auto fields = ::android::base::Split(value, ":");
    if (fields.size() != 7) return IllegalState("Bad raw sample");
    std::vector<int32_t> axes;
    auto keys = ParseHex(fields[0]);
    if (!keys) return IllegalState("Bad raw sample");
    axes.push_back(static_cast<int32_t>(*keys));
    for (size_t i = 1; i < fields.size(); i++) {
        int32_t axis;
        if (!::android::base::ParseInt(fields[i], &axis)) return IllegalState("Bad raw sample");
        axes.push_back(axis);
    }
    *_aidl_return = std::move(axes);
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Gamepad::getCalibration(std::string* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    return ReadLocked(kNodeCalibration, _aidl_return);
}

ndk::ScopedAStatus Gamepad::setCalibration(const std::string& calibration) {
    auto values = ParseCalibration(calibration);
    if (!values || !IsValidCalibration(*values)) return IllegalArgument("Invalid calibration");
    std::lock_guard<std::mutex> lock(mutex_);
    return WriteLocked(kNodeCalibration, JoinCalibration(*values), kKeyCalibration);
}

}  // namespace aidl::vendor::ayn::hardware::handheld
