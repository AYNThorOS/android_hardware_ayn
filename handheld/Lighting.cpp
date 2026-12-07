/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#include "Lighting.h"

#include "Status.h"

namespace aidl::vendor::ayn::hardware::handheld {

using ::aidl::android::hardware::light::HwLight;
using ::aidl::android::hardware::light::HwLightEffect;
using ::aidl::android::hardware::light::HwLightState;

Lighting::Lighting(std::shared_ptr<LedController> controller)
    : controller_(std::move(controller)) {}

ndk::ScopedAStatus Lighting::getZones(std::vector<LightZone>* _aidl_return) {
    *_aidl_return = controller_->GetZones();
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Lighting::isEnabled(bool* _aidl_return) {
    *_aidl_return = controller_->IsEnabled();
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Lighting::setEnabled(bool enabled) {
    controller_->SetEnabled(enabled);
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Lighting::getConfig(LightZone zone, LightConfig* _aidl_return) {
    if (!IsValidEnum(zone)) return IllegalArgument("Unknown light zone");
    auto config = controller_->GetConfig(zone);
    if (!config) return IllegalArgument("The device has no such light zone");
    *_aidl_return = *config;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Lighting::setConfig(LightZone zone, const LightConfig& config) {
    if (!IsValidEnum(zone)) return IllegalArgument("Unknown light zone");
    if (!IsValidEnum(config.effect)) return IllegalArgument("Unknown light effect");
    if (config.color < 0 || config.color > 0xFFFFFF) return IllegalArgument("Invalid color");
    if (config.brightnessPercent < 0 || config.brightnessPercent > 100) {
        return IllegalArgument("Brightness out of range");
    }
    if (!controller_->SetConfig(zone, config)) {
        return IllegalArgument("The device has no such light zone");
    }
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Lighting::isBatteryIndicatorEnabled(bool* _aidl_return) {
    *_aidl_return = controller_->IsBatteryIndicatorEnabled();
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Lighting::setBatteryIndicatorEnabled(bool enabled) {
    controller_->SetBatteryIndicatorEnabled(enabled);
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Lighting::isNotificationIndicatorEnabled(bool* _aidl_return) {
    *_aidl_return = controller_->IsNotificationIndicatorEnabled();
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Lighting::setNotificationIndicatorEnabled(bool enabled) {
    controller_->SetNotificationIndicatorEnabled(enabled);
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Lighting::setScreenOn(bool screenOn) {
    controller_->SetScreenOn(screenOn);
    return ndk::ScopedAStatus::ok();
}

Lights::Lights(std::shared_ptr<LedController> controller) : controller_(std::move(controller)) {}

ndk::ScopedAStatus Lights::setLightState(int32_t id, const HwLightState& state) {
    if (!controller_->SetHwLightState(id, state)) return Unsupported("Unknown light");
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Lights::getLights(std::vector<HwLight>* _aidl_return) {
    *_aidl_return = controller_->GetHwLights();
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Lights::setLightEffects(const std::vector<HwLightEffect>& /* effects */) {
    // The rings only animate brightness (pattern trigger); no frame-based effects.
    return Unsupported("Light effects are not supported");
}

}  // namespace aidl::vendor::ayn::hardware::handheld
