/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#pragma once

#include <aidl/android/hardware/light/BnLights.h>
#include <aidl/vendor/ayn/hardware/handheld/BnLighting.h>

#include <memory>
#include <vector>

#include "LedController.h"

namespace aidl::vendor::ayn::hardware::handheld {

class Lighting : public BnLighting {
  public:
    explicit Lighting(std::shared_ptr<LedController> controller);

    ndk::ScopedAStatus getZones(std::vector<LightZone>* _aidl_return) override;
    ndk::ScopedAStatus isEnabled(bool* _aidl_return) override;
    ndk::ScopedAStatus setEnabled(bool enabled) override;
    ndk::ScopedAStatus getConfig(LightZone zone, LightConfig* _aidl_return) override;
    ndk::ScopedAStatus setConfig(LightZone zone, const LightConfig& config) override;
    ndk::ScopedAStatus isBatteryIndicatorEnabled(bool* _aidl_return) override;
    ndk::ScopedAStatus setBatteryIndicatorEnabled(bool enabled) override;
    ndk::ScopedAStatus isNotificationIndicatorEnabled(bool* _aidl_return) override;
    ndk::ScopedAStatus setNotificationIndicatorEnabled(bool enabled) override;
    ndk::ScopedAStatus setScreenOn(bool screenOn) override;

  private:
    std::shared_ptr<LedController> controller_;
};

// android.hardware.light: Android's battery and notification lights, on the stick rings.
class Lights : public ::aidl::android::hardware::light::BnLights {
  public:
    explicit Lights(std::shared_ptr<LedController> controller);

    ndk::ScopedAStatus setLightState(
            int32_t id, const ::aidl::android::hardware::light::HwLightState& state) override;
    ndk::ScopedAStatus getLights(
            std::vector<::aidl::android::hardware::light::HwLight>* _aidl_return) override;
    ndk::ScopedAStatus setLightEffects(
            const std::vector<::aidl::android::hardware::light::HwLightEffect>& effects) override;

  private:
    std::shared_ptr<LedController> controller_;
};

}  // namespace aidl::vendor::ayn::hardware::handheld
