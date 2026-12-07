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

// Thin, validated wrappers over the moorechip-joystick sysfs nodes.
class Gamepad : public BnGamepad {
  public:
    explicit Gamepad(std::shared_ptr<Storage> storage);

    ndk::ScopedAStatus getLayout(std::string* _aidl_return) override;
    ndk::ScopedAStatus setLayout(const std::string& layout) override;
    ndk::ScopedAStatus getTriggerMode(std::string* _aidl_return) override;
    ndk::ScopedAStatus setTriggerMode(const std::string& mode) override;
    ndk::ScopedAStatus getDigitalTriggerThreshold(int32_t* _aidl_return) override;
    ndk::ScopedAStatus setDigitalTriggerThreshold(int32_t threshold) override;
    ndk::ScopedAStatus getMappableFunctions(std::vector<std::string>* _aidl_return) override;
    ndk::ScopedAStatus getMButtonFunction(int32_t button, std::string* _aidl_return) override;
    ndk::ScopedAStatus setMButtonFunction(int32_t button, const std::string& function) override;
    ndk::ScopedAStatus getIgnoreMask(int32_t* _aidl_return) override;
    ndk::ScopedAStatus setIgnoreMask(int32_t mask) override;
    ndk::ScopedAStatus getFirmwareVersion(std::string* _aidl_return) override;
    ndk::ScopedAStatus getRawAxes(std::vector<int32_t>* _aidl_return) override;
    ndk::ScopedAStatus getCalibration(std::string* _aidl_return) override;
    ndk::ScopedAStatus setCalibration(const std::string& calibration) override;

  private:
    void Restore();
    ndk::ScopedAStatus ReadLocked(const std::string& node, std::string* value);
    ndk::ScopedAStatus WriteLocked(const std::string& node, const std::string& value,
                                   const std::string& key);

    std::shared_ptr<Storage> storage_;
    std::mutex mutex_;
};

}  // namespace aidl::vendor::ayn::hardware::handheld
