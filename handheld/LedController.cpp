/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#include "LedController.h"

#include <android-base/logging.h>
#include <android-base/parseint.h>
#include <android-base/stringprintf.h>
#include <android-base/strings.h>
#include <cutils/uevent.h>
#include <unistd.h>

#include <algorithm>
#include <cerrno>
#include <cmath>
#include <chrono>
#include <cstring>
#include <thread>

#include "Status.h"
#include "Sysfs.h"

namespace aidl::vendor::ayn::hardware::handheld {

using ::aidl::android::hardware::light::FlashMode;
using ::aidl::android::hardware::light::HwLight;
using ::aidl::android::hardware::light::HwLightState;
using ::aidl::android::hardware::light::LightType;
using ::android::base::StringPrintf;

namespace {

constexpr char kLedsDir[] = "/sys/class/leds/";
constexpr int kLedsPerZone = 4;
constexpr char kBatteryCapacity[] = "/sys/class/power_supply/battery/capacity";

// BREATHING: ramp up for 1.5 s, down for 1.5 s.
constexpr int kBreathingRampMs = 1500;

// Android's screen-off animation (DisplayPowerController's colour fade) lasts
// 400 ms. Steps of about one 60 Hz frame look smooth.
constexpr auto kScreenOffFade = std::chrono::milliseconds(400);
constexpr auto kFadeStep = std::chrono::milliseconds(16);

constexpr uint32_t kGreen = 0x00FF00;
constexpr uint32_t kRed = 0xFF0000;
constexpr int kLowBatteryPercent = 15;

constexpr char kKeyEnabled[] = "light.enabled";
constexpr char kKeyBatteryIndicator[] = "light.battery_indicator";
constexpr char kKeyNotificationIndicator[] = "light.notification_indicator";

std::string ZoneKey(LightZone zone) {
    return "light.zone." + std::to_string(static_cast<int>(zone));
}

const char* ZoneLedPrefix(LightZone zone) {
    switch (zone) {
        case LightZone::LEFT_STICK:
            return "left:stick:";
        case LightZone::RIGHT_STICK:
            return "right:stick:";
    }
    return "";
}

bool IsValidConfig(const LightConfig& config) {
    return IsValidEnum(config.effect) && config.color >= 0 && config.color <= 0xFFFFFF &&
           config.brightnessPercent >= 0 && config.brightnessPercent <= 100;
}

std::string SerializeConfig(const LightConfig& config) {
    return StringPrintf("%d,%d,%d", static_cast<int>(config.effect), config.color,
                        config.brightnessPercent);
}

std::optional<LightConfig> ParseConfig(const std::string& text) {
    auto fields = ::android::base::Split(text, ",");
    int effect;
    LightConfig config;
    if (fields.size() != 3 || !::android::base::ParseInt(fields[0], &effect) ||
        !::android::base::ParseInt(fields[1], &config.color) ||
        !::android::base::ParseInt(fields[2], &config.brightnessPercent)) {
        return std::nullopt;
    }
    config.effect = static_cast<LightEffect>(effect);
    if (!IsValidConfig(config)) return std::nullopt;
    return config;
}

// Fully saturated colour of the hue, 0-359 degrees.
uint32_t HueToRgb(int hue) {
    const int sector = (hue / 60) % 6;
    const uint32_t rising = static_cast<uint32_t>((hue % 60) * 255 / 60);
    const uint32_t falling = 255 - rising;
    uint32_t r = 0, g = 0, b = 0;
    switch (sector) {
        case 0:
            r = 255;
            g = rising;
            break;
        case 1:
            r = falling;
            g = 255;
            break;
        case 2:
            g = 255;
            b = rising;
            break;
        case 3:
            g = falling;
            b = 255;
            break;
        case 4:
            r = rising;
            b = 255;
            break;
        default:
            r = 255;
            b = falling;
            break;
    }
    return (r << 16) | (g << 8) | b;
}

/*
 * The pattern trigger creates its "pattern" node when it is activated, owned
 * by root. ueventd hands it over to this service (ueventd.ayn.rc) when it
 * handles the KOBJ_CHANGE uevent that the trigger change sends, so allow it a
 * short moment to do so.
 */
bool WriteWhenAccessible(const std::string& path, const std::string& value) {
    constexpr int kAttempts = 50;
    for (int attempt = 0; attempt < kAttempts; attempt++) {
        int err = WriteNode(path, value);
        if (err == 0) return true;
        if (err != EACCES && err != ENOENT) {
            LOG(ERROR) << "Failed to write '" << value << "' to " << path << ": " << strerror(err);
            return false;
        }
        std::this_thread::sleep_for(std::chrono::milliseconds(10));
    }
    LOG(ERROR) << "Timed out waiting for access to " << path;
    return false;
}

}  // namespace

LedController::LedController(std::shared_ptr<Storage> storage) : storage_(std::move(storage)) {
    std::lock_guard<std::mutex> lock(mutex_);
    Discover();
    Restore();
}

void LedController::Discover() {
    for (LightZone zone : ndk::enum_range<LightZone>()) {
        Zone state{.zone = zone, .leds = {}, .config = {}};
        for (int i = 0; i < kLedsPerZone; i++) {
            Led led;
            led.path = kLedsDir + std::string(ZoneLedPrefix(zone)) + std::to_string(i);
            if (!NodeExists(led.path + "/multi_intensity")) continue;
            led.maxBrightness = static_cast<int>(std::clamp<int64_t>(
                    ReadIntNode(led.path + "/max_brightness").value_or(255), 1, 0xFFFF));
            if (auto index = ReadNode(led.path + "/multi_index")) {
                auto channels = ::android::base::Tokenize(*index, " ");
                for (size_t c = 0; c < channels.size() && c < 3; c++) {
                    if (channels[c] == "red") led.channelIndex[0] = static_cast<int>(c);
                    if (channels[c] == "green") led.channelIndex[1] = static_cast<int>(c);
                    if (channels[c] == "blue") led.channelIndex[2] = static_cast<int>(c);
                }
            }
            state.leds.push_back(std::move(led));
        }
        if (state.leds.empty()) continue;
        LOG(INFO) << "Light zone " << toString(zone) << ": " << state.leds.size() << " LEDs";
        zones_.push_back(std::move(state));
    }
}

void LedController::Restore() {
    enabled_ = storage_->GetBool(kKeyEnabled, true);
    batteryIndicator_ = storage_->GetBool(kKeyBatteryIndicator, false);
    notificationIndicator_ = storage_->GetBool(kKeyNotificationIndicator, false);
    for (auto& zone : zones_) {
        if (auto text = storage_->Get(ZoneKey(zone.zone))) {
            if (auto config = ParseConfig(*text)) {
                zone.config = *config;
            } else {
                LOG(WARNING) << "Ignoring invalid saved light config: " << *text;
            }
        }
    }
    if (!zones_.empty()) RenderLocked();
}

LedController::Zone* LedController::FindZoneLocked(LightZone zone) {
    for (auto& state : zones_) {
        if (state.zone == zone) return &state;
    }
    return nullptr;
}

std::vector<LightZone> LedController::GetZones() {
    std::lock_guard<std::mutex> lock(mutex_);
    std::vector<LightZone> zones;
    for (const auto& state : zones_) zones.push_back(state.zone);
    return zones;
}

bool LedController::HasZone(LightZone zone) {
    std::lock_guard<std::mutex> lock(mutex_);
    return FindZoneLocked(zone) != nullptr;
}

bool LedController::IsEnabled() {
    std::lock_guard<std::mutex> lock(mutex_);
    return enabled_;
}

void LedController::SetEnabled(bool enabled) {
    std::lock_guard<std::mutex> lock(mutex_);
    enabled_ = enabled;
    storage_->SetBool(kKeyEnabled, enabled);
    RenderLocked();
}

std::optional<LightConfig> LedController::GetConfig(LightZone zone) {
    std::lock_guard<std::mutex> lock(mutex_);
    Zone* state = FindZoneLocked(zone);
    if (!state) return std::nullopt;
    return state->config;
}

bool LedController::SetConfig(LightZone zone, const LightConfig& config) {
    if (!IsValidConfig(config)) return false;
    std::lock_guard<std::mutex> lock(mutex_);
    Zone* state = FindZoneLocked(zone);
    if (!state) return false;
    state->config = config;
    storage_->Set(ZoneKey(zone), SerializeConfig(config));
    RenderLocked();
    return true;
}

bool LedController::IsBatteryIndicatorEnabled() {
    std::lock_guard<std::mutex> lock(mutex_);
    return batteryIndicator_;
}

void LedController::SetBatteryIndicatorEnabled(bool enabled) {
    std::lock_guard<std::mutex> lock(mutex_);
    batteryIndicator_ = enabled;
    storage_->SetBool(kKeyBatteryIndicator, enabled);
    RenderLocked();
}

bool LedController::IsNotificationIndicatorEnabled() {
    std::lock_guard<std::mutex> lock(mutex_);
    return notificationIndicator_;
}

void LedController::SetNotificationIndicatorEnabled(bool enabled) {
    std::lock_guard<std::mutex> lock(mutex_);
    notificationIndicator_ = enabled;
    storage_->SetBool(kKeyNotificationIndicator, enabled);
    RenderLocked();
}

void LedController::SetScreenOn(bool screenOn) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (screenOn_ == screenOn) return;
    screenOn_ = screenOn;
    if (screenOn) {
        RenderLocked();
    } else {
        StartScreenOffFadeLocked();
    }
}

/*
 * Fades out the effects that the screen turning off makes dark, so that they go
 * out with the screens. An indicator shows the same with the screen off, so
 * nothing fades while one is active.
 */
void LedController::StartScreenOffFadeLocked() {
    if (ActiveIndicatorLocked()) {
        RenderLocked();
        return;
    }

    std::vector<FadeLed> leds;
    for (auto& zone : zones_) {
        for (auto& led : zone.leds) {
            int from = led.brightness;
            if (led.trigger == "pattern") {
                // A pattern moves the brightness: fade from where it is now, without the
                // trigger. Removing it turns the LED off until the first fade step.
                from = static_cast<int>(
                        std::clamp<int64_t>(ReadIntNode(led.path + "/brightness").value_or(0), 0,
                                            led.maxBrightness));
                if (!WriteNodeLogged(led.path + "/trigger", "none")) {
                    led.trigger.clear();
                    continue;
                }
                led.trigger = "none";
                led.pattern.clear();
                led.brightness = 0;
            }
            if (led.trigger == "none" && from > 0) leds.push_back({.led = &led, .from = from});
        }
    }
    if (leds.empty()) {
        RenderLocked();
        return;
    }

    fadeLeds_ = std::move(leds);
    fadeStart_ = std::chrono::steady_clock::now();
    fadeGeneration_++;
    fadeCv_.notify_all();
}

void LedController::CancelFadeLocked() {
    if (fadeLeds_.empty()) return;
    fadeLeds_.clear();
    fadeGeneration_++;
    fadeCv_.notify_all();
}

void LedController::StartFadeThread() {
    std::thread([this] { FadeLoop(); }).detach();
}

void LedController::FadeLoop() {
    std::unique_lock<std::mutex> lock(mutex_);
    for (;;) {
        fadeCv_.wait(lock, [this] { return !fadeLeds_.empty(); });
        const uint64_t generation = fadeGeneration_;
        for (;;) {
            const auto elapsed = std::chrono::steady_clock::now() - fadeStart_;
            if (elapsed >= kScreenOffFade) {
                // Leaves the LEDs as the screen-off state has them, and ends the fade.
                RenderLocked();
                break;
            }
            // Squared, so that the light seems to dim at an even pace.
            const double left = 1.0 - std::chrono::duration<double>(elapsed) / kScreenOffFade;
            for (const auto& fade : fadeLeds_) {
                WriteBrightness(*fade.led, static_cast<int>(std::lround(fade.from * left * left)));
            }
            // Anything that renders the LEDs meanwhile (the screen coming back on, a
            // notification light) cancels the fade.
            if (fadeCv_.wait_for(lock, kFadeStep,
                                 [&] { return fadeGeneration_ != generation; })) {
                break;
            }
        }
    }
}

std::vector<HwLight> LedController::GetHwLights() {
    std::lock_guard<std::mutex> lock(mutex_);
    if (zones_.empty()) return {};
    return {
            HwLight{.id = kBatteryLightId, .ordinal = 0, .type = LightType::BATTERY},
            HwLight{.id = kNotificationLightId, .ordinal = 0, .type = LightType::NOTIFICATIONS},
    };
}

bool LedController::SetHwLightState(int32_t id, const HwLightState& state) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (zones_.empty()) return false;
    switch (id) {
        case kBatteryLightId:
            batteryLight_ = state;
            break;
        case kNotificationLightId:
            notificationLight_ = state;
            break;
        default:
            return false;
    }
    RenderLocked();
    return true;
}

bool LedController::NeedsBatteryLevelLocked() const {
    if (!enabled_ || !screenOn_) return false;
    for (const auto& zone : zones_) {
        if (zone.config.effect == LightEffect::BATTERY_LEVEL) return true;
    }
    return false;
}

std::optional<HwLightState> LedController::ActiveIndicatorLocked() const {
    if (notificationIndicator_ && (notificationLight_.color & 0xFFFFFF) != 0) {
        return notificationLight_;
    }
    if (batteryIndicator_ && (batteryLight_.color & 0xFFFFFF) != 0) return batteryLight_;
    return std::nullopt;
}

LedController::Output LedController::EffectOutputLocked(const Zone& zone, size_t index) const {
    const LightConfig& config = zone.config;
    const Led& led = zone.leds[index];
    Output output;
    if (!enabled_ || !screenOn_ || config.effect == LightEffect::OFF) return output;

    output.brightness = (config.brightnessPercent * led.maxBrightness + 50) / 100;
    output.rgb = static_cast<uint32_t>(config.color) & 0xFFFFFF;
    switch (config.effect) {
        case LightEffect::STATIC:
            break;
        case LightEffect::BREATHING:
            output.pattern = StringPrintf("0 %d %d %d", kBreathingRampMs, output.brightness,
                                          kBreathingRampMs);
            break;
        case LightEffect::SPECTRUM:
            output.rgb = HueToRgb(static_cast<int>(index * 360 / zone.leds.size()));
            break;
        case LightEffect::BATTERY_LEVEL: {
            if (batteryCapacity_ < 0) return Output{};
            const int count = static_cast<int>(zone.leds.size());
            int lit = (batteryCapacity_ * count + 99) / 100;
            if (static_cast<int>(index) >= lit) return Output{};
            output.rgb = batteryCapacity_ <= kLowBatteryPercent ? kRed : kGreen;
            break;
        }
        default:
            return Output{};
    }
    return output;
}

void LedController::RenderLocked() {
    CancelFadeLocked();

    if (NeedsBatteryLevelLocked()) {
        batteryCapacity_ = static_cast<int>(
                std::clamp<int64_t>(ReadIntNode(kBatteryCapacity).value_or(-1), -1, 100));
    }

    const auto indicator = ActiveIndicatorLocked();
    for (auto& zone : zones_) {
        for (size_t i = 0; i < zone.leds.size(); i++) {
            Led& led = zone.leds[i];
            Output output;
            if (indicator) {
                output.rgb = static_cast<uint32_t>(indicator->color) & 0xFFFFFF;
                output.brightness = led.maxBrightness;
                if (indicator->flashMode != FlashMode::NONE && indicator->flashOnMs > 0 &&
                    indicator->flashOffMs > 0) {
                    // On for flashOnMs, off for flashOffMs, without ramps.
                    output.pattern = StringPrintf("%d %d %d 0 0 %d 0 0", led.maxBrightness,
                                                  indicator->flashOnMs, led.maxBrightness,
                                                  indicator->flashOffMs);
                }
            } else {
                output = EffectOutputLocked(zone, i);
            }
            ApplyLed(led, output);
        }
    }
}

void LedController::SetIntensity(Led& led, uint32_t rgb) {
    const uint32_t max = static_cast<uint32_t>(led.maxBrightness);
    const uint32_t color[3] = {(rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF};
    uint32_t values[3] = {0, 0, 0};
    for (int c = 0; c < 3; c++) values[led.channelIndex[c]] = color[c] * max / 255;
    const std::string intensity = StringPrintf("%u %u %u", values[0], values[1], values[2]);
    if (led.intensity == intensity) return;
    led.intensity = WriteNodeLogged(led.path + "/multi_intensity", intensity) ? intensity : "";
}

void LedController::ApplyLed(Led& led, const Output& output) {
    const bool dark = output.rgb == 0 || output.brightness <= 0;

    if (dark || output.pattern.empty()) {
        if (led.trigger != "none") {
            led.trigger = WriteNodeLogged(led.path + "/trigger", "none") ? "none" : "";
            led.pattern.clear();
            // Removing a trigger turns the LED off.
            led.brightness = -1;
        }
        if (!dark) SetIntensity(led, output.rgb);
        WriteBrightness(led, dark ? 0 : std::min(output.brightness, led.maxBrightness));
        return;
    }

    // The pattern scales the brightness; multi_intensity sets the colour.
    SetIntensity(led, output.rgb);
    if (led.trigger != "pattern") {
        if (!WriteNodeLogged(led.path + "/trigger", "pattern")) {
            led.trigger.clear();
            return;
        }
        led.trigger = "pattern";
        led.pattern.clear();
        led.brightness = -1;
    }
    if (led.pattern != output.pattern) {
        led.pattern =
                WriteWhenAccessible(led.path + "/pattern", output.pattern) ? output.pattern : "";
    }
}

void LedController::WriteBrightness(Led& led, int brightness) {
    if (led.brightness == brightness) return;
    led.brightness =
            WriteNodeLogged(led.path + "/brightness", std::to_string(brightness)) ? brightness : -1;
}

void LedController::StartUeventThread() {
    std::thread([this] { UeventLoop(); }).detach();
}

void LedController::UeventLoop() {
    // Blocks in recv(); only power_supply "battery" events wake the service up for real work.
    int fd = uevent_open_socket(64 * 1024, true);
    if (fd < 0) {
        PLOG(ERROR) << "Failed to open the uevent socket";
        return;
    }

    char buffer[8192 + 1];
    while (true) {
        ssize_t length = uevent_kernel_multicast_recv(fd, buffer, sizeof(buffer) - 1);
        if (length <= 0) {
            // EIO: a message not from the kernel. ENOBUFS: events were dropped.
            if (length < 0 && errno != EIO && errno != ENOBUFS && errno != EINTR &&
                errno != EAGAIN) {
                PLOG(ERROR) << "uevent socket failed, stopping battery level updates";
                close(fd);
                return;
            }
            continue;
        }
        buffer[length] = '\0';

        bool powerSupply = false;
        bool battery = false;
        for (const char* field = buffer; field < buffer + length; field += strlen(field) + 1) {
            if (strcmp(field, "SUBSYSTEM=power_supply") == 0) powerSupply = true;
            if (strcmp(field, "POWER_SUPPLY_NAME=battery") == 0) battery = true;
        }
        if (!powerSupply || !battery) continue;

        std::lock_guard<std::mutex> lock(mutex_);
        if (!NeedsBatteryLevelLocked()) continue;
        const int capacity = static_cast<int>(
                std::clamp<int64_t>(ReadIntNode(kBatteryCapacity).value_or(-1), -1, 100));
        if (capacity == batteryCapacity_) continue;
        RenderLocked();
    }
}

}  // namespace aidl::vendor::ayn::hardware::handheld
