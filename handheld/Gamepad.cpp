/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#include "Gamepad.h"

#include <android-base/logging.h>
#include <android-base/parseint.h>
#include <android-base/stringprintf.h>
#include <android-base/strings.h>

#include <algorithm>
#include <cerrno>
#include <chrono>
#include <cstdint>
#include <cstring>
#include <thread>

#include "Status.h"
#include "Sysfs.h"

namespace aidl::vendor::ayn::hardware::handheld {

namespace {

using namespace std::chrono_literals;

// kernel/ayn/common-modules/thor-gamepad.c; the ABI is in GAMEPAD.md.
constexpr char kGamepadDir[] = "/sys/class/thor-gamepad/gamepad/";
constexpr char kParameterDir[] = "config/";

constexpr char kNodeLayout[] = "layout";
constexpr char kNodeTriggerMode[] = "trigger_mode";
constexpr char kNodeThreshold[] = "trigger_threshold";
constexpr char kNodeDisableMask[] = "disable_mask";
constexpr char kNodeFirmwareVersion[] = "firmware_version";
constexpr char kNodeFirmwareInfo[] = "firmware_info";
constexpr char kNodeStats[] = "stats";
constexpr char kNodeRaw[] = "raw";
constexpr char kNodeRawRange[] = "raw_range";
constexpr char kNodeCalibration[] = "calibration";
constexpr char kNodeMapMask[] = "map_mask";

constexpr char kKeyLayout[] = "gamepad.layout";
constexpr char kKeyTriggerMode[] = "gamepad.triggers";
constexpr char kKeyIgnoreMask[] = "gamepad.ignore_mask";
constexpr char kKeyThreshold[] = "gamepad.v2.trigger_threshold";
constexpr char kKeyCalibration[] = "gamepad.v2.calibration";
constexpr char kKeyParameterPrefix[] = "gamepad.v2.param.";

// The calibration store (/mnt/vendor/persist/handheld/gamepad.conf).
constexpr char kCalKeyValues[] = "calibration";
constexpr char kCalKeyUid[] = "uid";

// Settings of the stock moorechip-joystick driver, whose values don't apply to
// the thor-gamepad driver. Dropped at the first start.
const std::vector<std::string> kObsoleteKeys = {
        "gamepad.digital_trigger_threshold",
        "gamepad.m0_function",
        "gamepad.m1_function",
        "gamepad.calibration",
};

const std::vector<std::string> kLayouts = {"xbox", "nintendo", "switch"};
const std::vector<std::string> kTriggerModes = {"both", "analog", "digital"};

constexpr size_t kCalibrationValues = 18;
constexpr size_t kRawRangeValues = 12;

// The driver probes once both panels are registered; at boot that can be after
// the service starts.
constexpr auto kProbeWait = 30s;
constexpr auto kProbePoll = 100ms;

// The MCU's uid is known once the driver has talked to it: at boot, after a
// firmware update of a few seconds at most.
constexpr auto kUidWait = 15s;
constexpr auto kUidPoll = 200ms;

bool Contains(const std::vector<std::string>& list, const std::string& value) {
    return std::find(list.begin(), list.end(), value) != list.end();
}

std::string JoinInts(const std::vector<int32_t>& values) {
    std::vector<std::string> fields;
    for (int32_t value : values) fields.push_back(std::to_string(value));
    return ::android::base::Join(fields, " ");
}

std::string NodePath(const std::string& node) {
    return kGamepadDir + node;
}

// The "uid: <hex>" line of firmware_info, present once the MCU has answered.
std::optional<std::string> ReadUid() {
    auto info = ReadNode(NodePath(kNodeFirmwareInfo));
    if (!info) return std::nullopt;
    for (const auto& line : ::android::base::Split(*info, "\n")) {
        if (::android::base::StartsWith(line, "uid: ")) {
            std::string uid = ::android::base::Trim(line.substr(strlen("uid: ")));
            if (!uid.empty()) return uid;
        }
    }
    return std::nullopt;
}

ndk::ScopedAStatus WriteError(int err, const std::string& node, const std::string& value) {
    if (err == EINVAL || err == ERANGE) {
        return IllegalArgument("Rejected by the driver: " + node + " = " + value);
    }
    LOG(ERROR) << "Failed to write '" << value << "' to " << NodePath(node) << ": "
               << strerror(err);
    return IllegalState("Failed to write gamepad node " + node);
}

}  // namespace

Gamepad::Gamepad(std::shared_ptr<Storage> storage, std::shared_ptr<Storage> calibration)
    : storage_(std::move(storage)),
      calibration_(std::move(calibration)),
      touch_(NodePath(kNodeMapMask)),
      mouse_(NodePath(kNodeMapMask)),
      gyro_(kGamepadDir) {}

void Gamepad::StartRestore() {
    std::thread([self = ref<Gamepad>()] { self->Restore(); }).detach();
}

void Gamepad::Restore() {
    const auto deadline = std::chrono::steady_clock::now() + kProbeWait;
    while (!NodeExists(kGamepadDir)) {
        if (std::chrono::steady_clock::now() >= deadline) {
            LOG(WARNING) << "No thor-gamepad driver; nothing restored";
            std::lock_guard<std::mutex> lock(modeMutex_);
            driver_ = Driver::kAbsent;
            return;
        }
        std::this_thread::sleep_for(kProbePoll);
    }

    {
        std::lock_guard<std::mutex> lock(modeMutex_);
        // Touch mapping isn't persisted: give back the inputs a previous instance hid.
        touch_.ResetMask();
        driver_ = Driver::kUp;
        StartModesLocked();
    }

    std::optional<std::string> uid;
    const auto uidDeadline = std::chrono::steady_clock::now() + kUidWait;
    while (!(uid = ReadUid())) {
        if (std::chrono::steady_clock::now() >= uidDeadline) {
            LOG(WARNING) << "The gamepad MCU did not answer; its uid is unknown";
            break;
        }
        std::this_thread::sleep_for(kUidPoll);
    }

    // Held throughout, so that no call from the app interleaves with the restore.
    std::lock_guard<std::mutex> lock(mutex_);

    std::vector<std::pair<std::string, std::optional<std::string>>> obsolete;
    for (const auto& key : kObsoleteKeys) {
        if (storage_->Get(key)) obsolete.emplace_back(key, std::nullopt);
    }
    if (!obsolete.empty()) storage_->Update(obsolete);

    // The stock driver's mask was saved as bare hex; the driver reads "0x" hex.
    if (auto mask = storage_->Get(kKeyIgnoreMask);
        mask && !::android::base::StartsWith(*mask, "0x")) {
        uint32_t value;
        if (::android::base::ParseUint("0x" + *mask, &value)) {
            storage_->Set(kKeyIgnoreMask, ::android::base::StringPrintf("0x%x", value));
        } else {
            storage_->Remove(kKeyIgnoreMask);
        }
    }

    // The order of GAMEPAD.md: inputs and tuning first, then the
    // thresholds and the calibration, which the firmware checks together.
    std::vector<std::pair<std::string, std::string>> writes;
    auto add = [&](const std::string& node, const std::string& key) {
        if (storage_->Get(key)) writes.emplace_back(node, key);
    };
    add(kNodeLayout, kKeyLayout);
    add(kNodeTriggerMode, kKeyTriggerMode);
    add(kNodeDisableMask, kKeyIgnoreMask);
    for (const auto& key : storage_->KeysWithPrefix(kKeyParameterPrefix)) {
        const std::string name = key.substr(strlen(kKeyParameterPrefix));
        if (IsParameterLocked(name)) {
            writes.emplace_back(kParameterDir + name, key);
        } else {
            LOG(WARNING) << "Dropping unknown gamepad parameter " << name;
            storage_->Remove(key);
        }
    }
    add(kNodeThreshold, kKeyThreshold);

    for (const auto& [node, key] : writes) {
        const std::string value = *storage_->Get(key);
        int err = WriteNode(NodePath(node), value);
        if (err == 0) continue;
        LOG(ERROR) << "Failed to restore '" << value << "' to " << NodePath(node) << ": "
                   << strerror(err);
        // A value the driver rejects would fail at every start: forget it.
        if (err == EINVAL || err == ERANGE) storage_->Remove(key);
    }
    RestoreCalibrationLocked(uid);
    restored_ = true;
    LOG(INFO) << "Gamepad settings restored";
}

void Gamepad::RestoreCalibrationLocked(const std::optional<std::string>& uid) {
    // Builds before the persist store kept the calibration with the settings.
    if (auto legacy = storage_->Get(kKeyCalibration)) {
        bool moved = true;
        if (!calibration_->Get(kCalKeyValues)) {
            std::vector<std::pair<std::string, std::optional<std::string>>> changes = {
                    {kCalKeyValues, *legacy}};
            if (uid) changes.emplace_back(kCalKeyUid, *uid);
            moved = calibration_->Update(changes);
        }
        // Kept until it is saved on persist, to retry at the next start.
        if (moved) storage_->Remove(kKeyCalibration);
    }

    auto values = calibration_->Get(kCalKeyValues);
    if (!values) {
        LOG(INFO) << "The gamepad is not calibrated";
        return;
    }
    auto savedUid = calibration_->Get(kCalKeyUid);
    if (savedUid && uid && *savedUid != *uid) {
        // The controller board was replaced: its sticks need a new calibration.
        LOG(WARNING) << "The saved calibration is for MCU " << *savedUid << ", not " << *uid;
        return;
    }
    // The saved values are kept even if the driver rejects them: they are
    // measurements of this hardware, which a newer build may accept again.
    if (int err = WriteNode(NodePath(kNodeCalibration), *values); err != 0) {
        LOG(ERROR) << "Failed to restore the calibration: " << strerror(err);
        return;
    }
    if (!savedUid && uid) calibration_->Set(kCalKeyUid, *uid);
    calibrated_ = true;
}

ndk::ScopedAStatus Gamepad::ReadLocked(const std::string& node, std::string* value) {
    const std::string path = NodePath(node);
    if (!NodeExists(path)) return Unsupported("No gamepad node " + node);
    auto content = ReadNode(path);
    // Reads that need the MCU (raw, raw_range) fail while it is off or updating.
    if (!content) return IllegalState("Failed to read gamepad node " + node);
    *value = *content;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Gamepad::ReadIntsLocked(const std::string& node, size_t count,
                                           std::vector<int32_t>* values) {
    std::string text;
    auto status = ReadLocked(node, &text);
    if (!status.isOk()) return status;
    auto parsed = ParseIntList(text);
    if (parsed.size() != count) return IllegalState("Bad gamepad node " + node);
    values->assign(parsed.begin(), parsed.end());
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Gamepad::WriteLocked(const std::string& node, const std::string& value,
                                        const std::string& key) {
    const std::string path = NodePath(node);
    if (!NodeExists(path)) return Unsupported("No gamepad node " + node);
    int err = WriteNode(path, value);
    if (err != 0) return WriteError(err, node, value);
    if (!key.empty()) storage_->Set(key, value);
    return ndk::ScopedAStatus::ok();
}

bool Gamepad::IsParameterLocked(const std::string& name) {
    return Contains(ListDir(NodePath(kParameterDir), ""), name);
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
    return ReadLocked(kNodeTriggerMode, _aidl_return);
}

ndk::ScopedAStatus Gamepad::setTriggerMode(const std::string& mode) {
    if (!Contains(kTriggerModes, mode)) return IllegalArgument("Unknown trigger mode " + mode);
    std::lock_guard<std::mutex> lock(mutex_);
    return WriteLocked(kNodeTriggerMode, mode, kKeyTriggerMode);
}

ndk::ScopedAStatus Gamepad::getTriggerThresholds(std::vector<int32_t>* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    return ReadIntsLocked(kNodeThreshold, 2, _aidl_return);
}

ndk::ScopedAStatus Gamepad::setTriggerThresholds(int32_t press, int32_t release) {
    std::lock_guard<std::mutex> lock(mutex_);
    return WriteLocked(kNodeThreshold, JoinInts({press, release}), kKeyThreshold);
}

ndk::ScopedAStatus Gamepad::getIgnoreMask(int32_t* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    std::string value;
    auto status = ReadLocked(kNodeDisableMask, &value);
    if (!status.isOk()) return status;
    uint32_t mask;
    if (!::android::base::ParseUint(value, &mask)) return IllegalState("Bad disable mask");
    *_aidl_return = static_cast<int32_t>(mask);
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Gamepad::setIgnoreMask(int32_t mask) {
    std::lock_guard<std::mutex> lock(mutex_);
    return WriteLocked(kNodeDisableMask,
                       ::android::base::StringPrintf("0x%x", static_cast<uint32_t>(mask)),
                       kKeyIgnoreMask);
}

ndk::ScopedAStatus Gamepad::getFirmwareVersion(std::string* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    return ReadLocked(kNodeFirmwareVersion, _aidl_return);
}

ndk::ScopedAStatus Gamepad::getRawAxes(std::vector<int32_t>* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    std::string value;
    auto status = ReadLocked(kNodeRaw, &value);
    if (!status.isOk()) return status;

    // "lx ly rx ry lt rt 0xBBBB"
    auto fields = ::android::base::Tokenize(value, " \n");
    if (fields.size() != 7) return IllegalState("Bad raw sample");
    uint32_t buttons;
    if (!::android::base::ParseUint(fields[6], &buttons)) return IllegalState("Bad raw sample");
    std::vector<int32_t> axes = {static_cast<int32_t>(buttons)};
    for (size_t i = 0; i < 6; i++) {
        int32_t axis;
        if (!::android::base::ParseInt(fields[i], &axis)) return IllegalState("Bad raw sample");
        axes.push_back(axis);
    }
    *_aidl_return = std::move(axes);
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Gamepad::getRawRange(std::vector<int32_t>* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    return ReadIntsLocked(kNodeRawRange, kRawRangeValues, _aidl_return);
}

ndk::ScopedAStatus Gamepad::resetRawRange() {
    std::lock_guard<std::mutex> lock(mutex_);
    const std::string path = NodePath(kNodeRawRange);
    if (!NodeExists(path)) return Unsupported("No gamepad node raw_range");
    // Fails while the MCU is off or updating.
    int err = WriteNode(path, "0");
    if (err != 0) return IllegalState(std::string("Failed to reset the raw range: ") +
                                      strerror(err));
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Gamepad::getCalibration(std::vector<int32_t>* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    return ReadIntsLocked(kNodeCalibration, kCalibrationValues, _aidl_return);
}

ndk::ScopedAStatus Gamepad::setCalibration(const std::vector<int32_t>& values) {
    if (values.size() != kCalibrationValues) {
        return IllegalArgument("The calibration needs 18 values");
    }
    std::lock_guard<std::mutex> lock(mutex_);
    auto status = WriteLocked(kNodeCalibration, JoinInts(values), "");
    if (!status.isOk()) return status;
    // The MCU is running while it is calibrated, so its uid is known. Without
    // one, a stale uid is removed rather than kept with the new values.
    if (!calibration_->Update({{kCalKeyValues, JoinInts(values)}, {kCalKeyUid, ReadUid()}})) {
        return IllegalState("Failed to save the calibration");
    }
    calibrated_ = true;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Gamepad::isCalibrated(bool* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    // Until the restore has checked the record against the MCU, answer from
    // the record alone, so the setup wizard doesn't offer a needless calibration.
    *_aidl_return = restored_ ? calibrated_ : calibration_->Get(kCalKeyValues).has_value();
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Gamepad::getParameterNames(std::vector<std::string>* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!NodeExists(NodePath(kParameterDir))) return Unsupported("No gamepad parameters");
    *_aidl_return = ListDir(NodePath(kParameterDir), "");
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Gamepad::getParameter(const std::string& name, int32_t* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!IsParameterLocked(name)) return IllegalArgument("Unknown parameter " + name);
    std::string value;
    auto status = ReadLocked(kParameterDir + name, &value);
    if (!status.isOk()) return status;
    if (!::android::base::ParseInt(value, _aidl_return)) return IllegalState("Bad parameter");
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Gamepad::setParameter(const std::string& name, int32_t value) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!IsParameterLocked(name)) return IllegalArgument("Unknown parameter " + name);
    return WriteLocked(kParameterDir + name, std::to_string(value), kKeyParameterPrefix + name);
}

ndk::ScopedAStatus Gamepad::getFirmwareInfo(std::string* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    return ReadLocked(kNodeFirmwareInfo, _aidl_return);
}

ndk::ScopedAStatus Gamepad::getStats(std::string* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    return ReadLocked(kNodeStats, _aidl_return);
}

ndk::ScopedAStatus Gamepad::setTouchMapping(const TouchMapping& mapping) {
    return touch_.Set(mapping);
}

void Gamepad::StartModesLocked() {
    if (mouseConfig_.enabled) {
        if (auto status = ApplyMouseLocked(mouseConfig_); !status.isOk()) {
            LOG(ERROR) << "Mouse mode did not start: " << status.getDescription();
            mouseConfig_.enabled = false;
        }
    }
    if (gyroConfig_.mode != GyroConfig::MODE_OFF) {
        if (auto status = gyro_.Set(gyroConfig_); !status.isOk()) {
            LOG(ERROR) << "Gyro aiming did not start: " << status.getDescription();
            gyroConfig_.mode = GyroConfig::MODE_OFF;
        }
    }
}

ndk::ScopedAStatus Gamepad::ApplyMouseLocked(const MouseConfig& config) {
    if (!config.enabled) {
        mouse_.Stop();
        touch_.SetPaused(false);
        gyro_.SetSuspended(false);
        return ndk::ScopedAStatus::ok();
    }
    // Mouse mode wins over a touch mapping: it gets the inputs back afterwards.
    touch_.SetPaused(true);
    gyro_.SetSuspended(true);
    auto status = mouse_.Start(config);
    if (!status.isOk()) {
        touch_.SetPaused(false);
        gyro_.SetSuspended(false);
    }
    return status;
}

ndk::ScopedAStatus Gamepad::setGyroConfig(const GyroConfig& config) {
    if (const char* error = GyroAim::Check(config)) return IllegalArgument(error);
    std::lock_guard<std::mutex> lock(modeMutex_);
    switch (driver_) {
        case Driver::kAbsent:
            return Unsupported("No gamepad driver");
        case Driver::kWaiting:
            gyroConfig_ = config;
            return ndk::ScopedAStatus::ok();
        case Driver::kUp:
            break;
    }
    gyroConfig_ = config;
    auto status = gyro_.Set(config);
    if (!status.isOk()) gyroConfig_.mode = GyroConfig::MODE_OFF;
    return status;
}

ndk::ScopedAStatus Gamepad::getGyroConfig(GyroConfig* _aidl_return) {
    std::lock_guard<std::mutex> lock(modeMutex_);
    *_aidl_return = gyroConfig_;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Gamepad::setMouseConfig(const MouseConfig& config) {
    auto bad = [](int32_t speed) { return speed < 1 || speed > 10; };
    if (bad(config.pointerSpeed) || bad(config.scrollSpeed)) {
        return IllegalArgument("Mouse speeds are 1..10");
    }
    std::lock_guard<std::mutex> lock(modeMutex_);
    switch (driver_) {
        case Driver::kAbsent:
            return Unsupported("No gamepad driver");
        case Driver::kWaiting:
            mouseConfig_ = config;
            return ndk::ScopedAStatus::ok();
        case Driver::kUp:
            break;
    }
    mouseConfig_ = config;
    auto status = ApplyMouseLocked(config);
    if (!status.isOk()) mouseConfig_.enabled = false;
    return status;
}

ndk::ScopedAStatus Gamepad::getMouseConfig(MouseConfig* _aidl_return) {
    std::lock_guard<std::mutex> lock(modeMutex_);
    *_aidl_return = mouseConfig_;
    // Off if its thread failed (the mapper device went away).
    if (driver_ == Driver::kUp) _aidl_return->enabled = mouse_.Active();
    return ndk::ScopedAStatus::ok();
}

}  // namespace aidl::vendor::ayn::hardware::handheld
