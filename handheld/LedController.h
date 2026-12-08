/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#pragma once

#include <aidl/android/hardware/light/HwLight.h>
#include <aidl/android/hardware/light/HwLightState.h>
#include <aidl/vendor/ayn/hardware/handheld/LightConfig.h>
#include <aidl/vendor/ayn/hardware/handheld/LightZone.h>
#include <android-base/unique_fd.h>

#include <array>
#include <chrono>
#include <condition_variable>
#include <cstdint>
#include <memory>
#include <mutex>
#include <optional>
#include <string>
#include <vector>

#include "Storage.h"

namespace aidl::vendor::ayn::hardware::handheld {

/*
 * Drives the stick RGB rings for both ILighting (the user's effects) and
 * ILights (Android's battery and notification lights, shown over the effects).
 * Priority: notification light, then battery light, then the user's effect.
 */
class LedController {
  public:
    explicit LedController(std::shared_ptr<Storage> storage);

    std::vector<LightZone> GetZones();
    bool HasZone(LightZone zone);

    bool IsEnabled();
    void SetEnabled(bool enabled);

    std::optional<LightConfig> GetConfig(LightZone zone);
    // False if the device has no such zone. The config must be valid.
    bool SetConfig(LightZone zone, const LightConfig& config);

    bool IsBatteryIndicatorEnabled();
    void SetBatteryIndicatorEnabled(bool enabled);
    bool IsNotificationIndicatorEnabled();
    void SetNotificationIndicatorEnabled(bool enabled);

    // The effects are dark while the screen is off; the indicators still show.
    // Turning the screen off fades the effects out along with Android's
    // screen-off animation.
    void SetScreenOn(bool screenOn);

    std::vector<::aidl::android::hardware::light::HwLight> GetHwLights();
    // False for an unknown light id.
    bool SetHwLightState(int32_t id, const ::aidl::android::hardware::light::HwLightState& state);

    // Follows power_supply uevents for the BATTERY_LEVEL effect. The thread holds
    // no uevent socket, and sleeps, while no zone shows the battery level.
    void StartUeventThread();
    // Runs the screen-off fades; idle in between.
    void StartFadeThread();

    static constexpr int32_t kBatteryLightId = 0;
    static constexpr int32_t kNotificationLightId = 1;

  private:
    struct Led {
        std::string path;
        int maxBrightness = 255;
        // Positions of red, green and blue in multi_intensity.
        std::array<int, 3> channelIndex = {0, 1, 2};
        // What was last written, to skip redundant writes. Empty / -1: unknown.
        std::string trigger;
        std::string intensity;
        int brightness = -1;
        std::string pattern;
    };

    // An LED being faded out, from the brightness it had.
    struct FadeLed {
        Led* led;
        int from;
    };

    struct Zone {
        LightZone zone;
        std::vector<Led> leds;
        LightConfig config;
    };

    // What one LED should show. Dark when rgb or brightness is 0. A non-empty
    // pattern runs on the kernel's pattern trigger instead of a fixed brightness.
    struct Output {
        uint32_t rgb = 0;
        int brightness = 0;
        std::string pattern;
    };

    void Discover();
    void Restore();
    Zone* FindZoneLocked(LightZone zone);
    bool NeedsBatteryLevelLocked() const;
    void UpdateUeventWatchLocked();
    void RefreshBatteryLevelLocked();
    std::optional<::aidl::android::hardware::light::HwLightState> ActiveIndicatorLocked() const;
    Output EffectOutputLocked(const Zone& zone, size_t index) const;
    void RenderLocked();
    void ApplyLed(Led& led, const Output& output);
    void WriteBrightness(Led& led, int brightness);
    void StartScreenOffFadeLocked();
    void CancelFadeLocked();
    void FadeLoop();
    void SetIntensity(Led& led, uint32_t rgb);
    void UeventLoop(int wakeFd);

    std::shared_ptr<Storage> storage_;
    std::mutex mutex_;
    std::vector<Zone> zones_;
    bool enabled_ = true;
    bool batteryIndicator_ = false;
    bool notificationIndicator_ = false;
    // Not persisted: Android tells the service again after it restarts.
    bool screenOn_ = true;
    ::aidl::android::hardware::light::HwLightState batteryLight_;
    ::aidl::android::hardware::light::HwLightState notificationLight_;
    int batteryCapacity_ = -1;
    // The running screen-off fade: empty when none runs. Starting or cancelling
    // one bumps fadeGeneration_ and wakes fadeCv_.
    std::vector<FadeLed> fadeLeds_;
    std::chrono::steady_clock::time_point fadeStart_;
    uint64_t fadeGeneration_ = 0;
    std::condition_variable fadeCv_;
    // NeedsBatteryLevelLocked() as the uevent thread last heard. It parks on
    // ueventCv_ while false; turning false signals ueventWakeFd_ (an eventfd) to
    // take it out of poll() so that it closes its socket.
    bool ueventWatch_ = false;
    std::condition_variable ueventCv_;
    ::android::base::unique_fd ueventWakeFd_;
};

}  // namespace aidl::vendor::ayn::hardware::handheld
