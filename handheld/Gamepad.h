/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#pragma once

#include <aidl/vendor/ayn/hardware/handheld/BnGamepad.h>

#include <memory>
#include <mutex>
#include <optional>
#include <string>
#include <vector>

#include "Storage.h"
#include "TouchMapper.h"

namespace aidl::vendor::ayn::hardware::handheld {

// Thin wrappers over the thor-gamepad sysfs nodes. The driver validates every
// value and keeps it across MCU power cycles; this class persists what is set
// and restores it once at start.
//
// The stick and trigger calibration describes the hardware, not a preference:
// it is kept apart on the persist partition, so it outlives a factory reset or
// a clean install, together with the uid of the MCU it was measured on.
class Gamepad : public BnGamepad {
  public:
    Gamepad(std::shared_ptr<Storage> storage, std::shared_ptr<Storage> calibration);

    // Restores the saved settings on a worker thread: the driver may still be
    // probing, and its writes block while it updates the MCU.
    void StartRestore();

    ndk::ScopedAStatus getLayout(std::string* _aidl_return) override;
    ndk::ScopedAStatus setLayout(const std::string& layout) override;
    ndk::ScopedAStatus getTriggerMode(std::string* _aidl_return) override;
    ndk::ScopedAStatus setTriggerMode(const std::string& mode) override;
    ndk::ScopedAStatus getTriggerThresholds(std::vector<int32_t>* _aidl_return) override;
    ndk::ScopedAStatus setTriggerThresholds(int32_t press, int32_t release) override;
    ndk::ScopedAStatus getIgnoreMask(int32_t* _aidl_return) override;
    ndk::ScopedAStatus setIgnoreMask(int32_t mask) override;
    ndk::ScopedAStatus getFirmwareVersion(std::string* _aidl_return) override;
    ndk::ScopedAStatus getRawAxes(std::vector<int32_t>* _aidl_return) override;
    ndk::ScopedAStatus getRawRange(std::vector<int32_t>* _aidl_return) override;
    ndk::ScopedAStatus resetRawRange() override;
    ndk::ScopedAStatus getCalibration(std::vector<int32_t>* _aidl_return) override;
    ndk::ScopedAStatus setCalibration(const std::vector<int32_t>& values) override;
    ndk::ScopedAStatus isCalibrated(bool* _aidl_return) override;
    ndk::ScopedAStatus getParameterNames(std::vector<std::string>* _aidl_return) override;
    ndk::ScopedAStatus getParameter(const std::string& name, int32_t* _aidl_return) override;
    ndk::ScopedAStatus setParameter(const std::string& name, int32_t value) override;
    ndk::ScopedAStatus getFirmwareInfo(std::string* _aidl_return) override;
    ndk::ScopedAStatus getStats(std::string* _aidl_return) override;
    ndk::ScopedAStatus setTouchMapping(const TouchMapping& mapping) override;

  private:
    void Restore();
    // Applies the saved calibration if it belongs to this MCU; called by Restore().
    void RestoreCalibrationLocked(const std::optional<std::string>& uid);
    ndk::ScopedAStatus ReadLocked(const std::string& node, std::string* value);
    ndk::ScopedAStatus ReadIntsLocked(const std::string& node, size_t count,
                                      std::vector<int32_t>* values);
    // Writes the node and, when key is not empty, saves the value under it.
    ndk::ScopedAStatus WriteLocked(const std::string& node, const std::string& value,
                                   const std::string& key);
    bool IsParameterLocked(const std::string& name);

    std::shared_ptr<Storage> storage_;
    std::shared_ptr<Storage> calibration_;
    // Not under mutex_: it has its own lock, and the restore may hold mutex_ for long.
    TouchMapper touch_;
    std::mutex mutex_;
    // Set by Restore(): whether a calibration measured on this MCU is applied.
    bool restored_ = false;
    bool calibrated_ = false;
};

}  // namespace aidl::vendor::ayn::hardware::handheld
