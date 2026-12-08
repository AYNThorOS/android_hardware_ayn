/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#pragma once

#include <aidl/vendor/ayn/hardware/handheld/BnGamepad.h>

#include <memory>
#include <mutex>
#include <string>
#include <vector>

#include "Storage.h"

namespace aidl::vendor::ayn::hardware::handheld {

// Thin wrappers over the thor-gamepad sysfs nodes. The driver validates every
// value and keeps it across MCU power cycles; this class persists what is set
// and restores it once at start.
class Gamepad : public BnGamepad {
  public:
    explicit Gamepad(std::shared_ptr<Storage> storage);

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

  private:
    void Restore();
    ndk::ScopedAStatus ReadLocked(const std::string& node, std::string* value);
    ndk::ScopedAStatus ReadIntsLocked(const std::string& node, size_t count,
                                      std::vector<int32_t>* values);
    // Writes the node and, when key is not empty, saves the value under it.
    ndk::ScopedAStatus WriteLocked(const std::string& node, const std::string& value,
                                   const std::string& key);
    bool IsParameterLocked(const std::string& name);

    std::shared_ptr<Storage> storage_;
    std::mutex mutex_;
};

}  // namespace aidl::vendor::ayn::hardware::handheld
