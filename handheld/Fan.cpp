/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#include "Fan.h"

#include <android-base/file.h>
#include <android-base/logging.h>
#include <android-base/parseint.h>
#include <android-base/strings.h>
#include <android-base/unique_fd.h>
#include <cutils/uevent.h>

#include <algorithm>
#include <cerrno>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <optional>
#include <thread>

#include "Status.h"
#include "Sysfs.h"

namespace aidl::vendor::ayn::hardware::handheld {

namespace {

constexpr int kMaxPwm = 255;

/*
 * Device-tree defaults, used by FanMode::AUTO. They must match
 * kernel/ayn/qcs8550-devicetrees/moorechip/thermal/kalamap-moorechip-thermal.dtsi:
 * the pwm-fan "cooling-levels", and the 8 "active" fan trips of the cpu-1-9 /
 * cpu-1-10 zones (fan-cpu19-config*, fan-cpu1a-config*) and of the gpuss-0 /
 * gpuss-1 zones (fan-gpuss0-config*, fan-gpuss1-config*). The usb-therm zone
 * (fan-usb-config*) only reaches the lower levels, and keeps its device-tree
 * trips in every mode.
 */
constexpr std::array<int, Fan::kNumLevels> kDefaultDuties = {0, 40, 65, 75, 90, 100, 120, 150, 175};
constexpr std::array<int, Fan::kNumTrips> kCpuDefaultTrips = {55000, 60000, 65000, 70000,
                                                              75000, 80000, 85000, 90000};
constexpr std::array<int, Fan::kNumTrips> kGpuDefaultTrips = {50000, 55000, 60000, 65000,
                                                              70000, 75000, 80000, 85000};

const std::vector<FanCurvePoint> kQuietCurve = {
        {.temperatureCelsius = 60, .dutyPercent = 20},
        {.temperatureCelsius = 67, .dutyPercent = 35},
        {.temperatureCelsius = 75, .dutyPercent = 55},
        {.temperatureCelsius = 82, .dutyPercent = 80},
        {.temperatureCelsius = 88, .dutyPercent = 100},
};
const std::vector<FanCurvePoint> kBalancedCurve = {
        {.temperatureCelsius = 50, .dutyPercent = 25},
        {.temperatureCelsius = 58, .dutyPercent = 40},
        {.temperatureCelsius = 66, .dutyPercent = 60},
        {.temperatureCelsius = 75, .dutyPercent = 85},
        {.temperatureCelsius = 82, .dutyPercent = 100},
};
const std::vector<FanCurvePoint> kPerformanceCurve = {
        {.temperatureCelsius = 40, .dutyPercent = 35},
        {.temperatureCelsius = 50, .dutyPercent = 50},
        {.temperatureCelsius = 58, .dutyPercent = 70},
        {.temperatureCelsius = 66, .dutyPercent = 90},
        {.temperatureCelsius = 72, .dutyPercent = 100},
};

constexpr char kKeyMode[] = "fan.mode";
constexpr char kKeyCustomCurve[] = "fan.custom_curve";
constexpr char kKeyFixedPercent[] = "fan.fixed_percent";
constexpr char kKeyStopBelowCurve[] = "fan.stop_below_curve";
constexpr char kKeyCoolWhileCharging[] = "fan.cool_while_charging";

// A charger is connected when one of these supplies is online.
constexpr const char* kChargerOnline[] = {
        "/sys/class/power_supply/usb/online",
        "/sys/class/power_supply/wireless/online",
};

bool ReadCharging() {
    for (const char* path : kChargerOnline) {
        if (ReadIntNode(path).value_or(0) > 0) return true;
    }
    return false;
}

int PercentToPwm(double percent) {
    return std::clamp(static_cast<int>(std::lround(percent * kMaxPwm / 100.0)), 0, kMaxPwm);
}

int PwmToPercent(int64_t pwm) {
    return std::clamp(static_cast<int>(std::lround(pwm * 100.0 / kMaxPwm)), 0, 100);
}

bool IsValidCurve(const std::vector<FanCurvePoint>& curve) {
    if (curve.size() < static_cast<size_t>(IFan::MIN_CURVE_POINTS) ||
        curve.size() > static_cast<size_t>(IFan::MAX_CURVE_POINTS)) {
        return false;
    }
    for (size_t i = 0; i < curve.size(); i++) {
        const auto& point = curve[i];
        if (point.temperatureCelsius < IFan::MIN_TEMPERATURE_CELSIUS ||
            point.temperatureCelsius > IFan::MAX_TEMPERATURE_CELSIUS) {
            return false;
        }
        if (point.dutyPercent < 0 || point.dutyPercent > 100) return false;
        if (i > 0) {
            if (point.temperatureCelsius <= curve[i - 1].temperatureCelsius) return false;
            if (point.dutyPercent < curve[i - 1].dutyPercent) return false;
        }
    }
    return true;
}

std::string SerializeCurve(const std::vector<FanCurvePoint>& curve) {
    std::vector<std::string> points;
    for (const auto& point : curve) {
        points.push_back(std::to_string(point.temperatureCelsius) + ":" +
                         std::to_string(point.dutyPercent));
    }
    return ::android::base::Join(points, ",");
}

std::optional<std::vector<FanCurvePoint>> ParseCurve(const std::string& text) {
    std::vector<FanCurvePoint> curve;
    for (const auto& point : ::android::base::Split(text, ",")) {
        auto fields = ::android::base::Split(point, ":");
        FanCurvePoint parsed;
        if (fields.size() != 2 ||
            !::android::base::ParseInt(fields[0], &parsed.temperatureCelsius) ||
            !::android::base::ParseInt(fields[1], &parsed.dutyPercent)) {
            return std::nullopt;
        }
        curve.push_back(parsed);
    }
    if (!IsValidCurve(curve)) return std::nullopt;
    return curve;
}

// Linear interpolation of the curve's duty cycle at a temperature, flat outside it.
double DutyAt(const std::vector<FanCurvePoint>& curve, int temperature) {
    if (temperature <= curve.front().temperatureCelsius) return curve.front().dutyPercent;
    if (temperature >= curve.back().temperatureCelsius) return curve.back().dutyPercent;
    for (size_t i = 0; i + 1 < curve.size(); i++) {
        const auto& lo = curve[i];
        const auto& hi = curve[i + 1];
        if (temperature <= hi.temperatureCelsius) {
            return lo.dutyPercent + static_cast<double>(hi.dutyPercent - lo.dutyPercent) *
                                            (temperature - lo.temperatureCelsius) /
                                            (hi.temperatureCelsius - lo.temperatureCelsius);
        }
    }
    return curve.back().dutyPercent;
}

/*
 * Writes new values to a set of nodes that the kernel expects to be
 * non-decreasing (fan level duties, fan trip temperatures), in an order that
 * keeps them non-decreasing after every single write: values that go up are
 * written from the top down, then values that go down from the bottom up.
 * Values that are already right are not written.
 */
bool WriteNonDecreasing(const std::vector<std::string>& paths, const std::vector<int>& values) {
    std::vector<std::optional<int64_t>> current;
    for (const auto& path : paths) current.push_back(ReadIntNode(path));

    bool ok = true;
    for (size_t i = paths.size(); i-- > 0;) {
        if (!current[i] || values[i] > *current[i]) {
            ok &= WriteNodeLogged(paths[i], std::to_string(values[i]));
        }
    }
    for (size_t i = 0; i < paths.size(); i++) {
        if (current[i] && values[i] < *current[i]) {
            ok &= WriteNodeLogged(paths[i], std::to_string(values[i]));
        }
    }
    return ok;
}

}  // namespace

Fan::Fan(std::shared_ptr<Storage> storage) : storage_(std::move(storage)) {
    std::lock_guard<std::mutex> lock(mutex_);
    Discover();
    Restore();
    if (supported_) std::thread([this] { ChargerLoop(); }).detach();
}

void Fan::Discover() {
    /*
     * The pwm-fan hwmon device. Its /sys/class/hwmon link is checked before
     * reading "name" so that the other hwmon devices, which this service has
     * no access to, are never opened.
     */
    for (int i = 0; i < 64; i++) {
        const std::string link = "/sys/class/hwmon/hwmon" + std::to_string(i);
        std::string target;
        if (!::android::base::Readlink(link, &target)) continue;
        if (target.find("pwm-fan") == std::string::npos) continue;
        if (ReadNode(link + "/name").value_or("") != "pwmfan") continue;
        hwmonPath_ = link;
        break;
    }
    if (hwmonPath_.empty()) {
        LOG(WARNING) << "No pwm-fan hwmon device";
        return;
    }

    int levels = 0;
    while (NodeExists(hwmonPath_ + "/pwm1_auto_point" + std::to_string(levels + 1) + "_pwm")) {
        levels++;
    }
    if (levels != kNumLevels) {
        LOG(ERROR) << "Expected " << kNumLevels << " fan levels, found " << levels;
        return;
    }

    const std::string thermal = "/sys/class/thermal/";
    for (const auto& name : ListDir(thermal, "cooling_device")) {
        if (ReadNode(thermal + name + "/type").value_or("") == "pwm-fan") {
            coolingStatePath_ = thermal + name + "/cur_state";
            break;
        }
    }

    // Each binding of a zone to the fan is a cdevN link with a cdevN_trip_point.
    for (const auto& name : ListDir(thermal, "thermal_zone")) {
        const std::string dir = thermal + name;
        std::vector<int> tripIds;
        for (const auto& entry : ListDir(dir, "cdev")) {
            if (entry.find('_') != std::string::npos) continue;
            if (ReadNode(dir + "/" + entry + "/type").value_or("") != "pwm-fan") continue;
            auto trip = ReadIntNode(dir + "/" + entry + "_trip_point");
            if (trip && *trip >= 0) tripIds.push_back(static_cast<int>(*trip));
        }
        if (tripIds.empty()) continue;

        std::sort(tripIds.begin(), tripIds.end());
        const std::string type = ReadNode(dir + "/type").value_or(name);
        ZoneKind kind = ZoneKind::CPU;
        if (::android::base::StartsWith(type, "gpu")) {
            kind = ZoneKind::GPU;
        } else if (type == "usb-therm") {
            kind = ZoneKind::CONNECTOR;
        }
        if (kind != ZoneKind::CONNECTOR && tripIds.size() != kNumTrips) {
            LOG(ERROR) << "Leaving thermal zone " << type << " (" << tripIds.size()
                       << " fan trips) untouched";
            continue;
        }
        zones_.push_back(Zone{.path = dir,
                              .type = type,
                              .tripIds = std::move(tripIds),
                              .kind = kind});
        LOG(INFO) << "Fan zone " << type << " at " << dir;
    }

    supported_ = !zones_.empty();
    if (!supported_) LOG(ERROR) << "No thermal zone drives the fan";
}

void Fan::Restore() {
    int mode = storage_->GetInt(kKeyMode, static_cast<int>(FanMode::AUTO));
    mode_ = static_cast<FanMode>(mode);
    if (!IsValidEnum(mode_)) mode_ = FanMode::AUTO;

    customCurve_ = kBalancedCurve;
    if (auto text = storage_->Get(kKeyCustomCurve)) {
        if (auto curve = ParseCurve(*text)) {
            customCurve_ = std::move(*curve);
        } else {
            LOG(WARNING) << "Ignoring invalid saved fan curve: " << *text;
        }
    }

    fixedPercent_ = std::clamp(storage_->GetInt(kKeyFixedPercent, 50), 0, 100);
    stopBelowCurve_ = storage_->GetBool(kKeyStopBelowCurve, true);
    coolWhileCharging_ = storage_->GetBool(kKeyCoolWhileCharging, true);
    charging_ = ReadCharging();

    if (supported_) ApplyLocked();
}

std::vector<FanCurvePoint> Fan::CurveForLocked(FanMode mode) const {
    switch (mode) {
        case FanMode::AUTO: {
            std::vector<FanCurvePoint> curve;
            for (int k = 0; k < kNumTrips; k++) {
                curve.push_back({.temperatureCelsius = kCpuDefaultTrips[k] / 1000,
                                 .dutyPercent = PwmToPercent(kDefaultDuties[k + 1])});
            }
            return curve;
        }
        case FanMode::QUIET:
            return kQuietCurve;
        case FanMode::BALANCED:
            return kBalancedCurve;
        case FanMode::PERFORMANCE:
            return kPerformanceCurve;
        case FanMode::CUSTOM:
            return customCurve_;
        case FanMode::FIXED:
            return {{.temperatureCelsius = IFan::MIN_TEMPERATURE_CELSIUS,
                     .dutyPercent = fixedPercent_},
                    {.temperatureCelsius = IFan::MAX_TEMPERATURE_CELSIUS,
                     .dutyPercent = fixedPercent_}};
    }
    return {};
}

bool Fan::WriteTrips(const Zone& zone, const std::array<int, kNumTrips>& tripsMilliCelsius) {
    std::vector<std::string> paths;
    for (int id : zone.tripIds) {
        paths.push_back(zone.path + "/trip_point_" + std::to_string(id) + "_temp");
    }
    return WriteNonDecreasing(paths,
                              std::vector<int>(tripsMilliCelsius.begin(), tripsMilliCelsius.end()));
}

bool Fan::WriteDuties(const std::array<int, kNumLevels>& duties) {
    std::vector<std::string> paths;
    for (int level = 0; level < kNumLevels; level++) {
        paths.push_back(hwmonPath_ + "/pwm1_auto_point" + std::to_string(level + 1) + "_pwm");
    }
    return WriteNonDecreasing(paths, std::vector<int>(duties.begin(), duties.end()));
}

double Fan::ModeDutyAtLocked(int celsius) const {
    if (mode_ == FanMode::FIXED) return fixedPercent_;
    const auto curve = CurveForLocked(mode_);
    if (mode_ != FanMode::AUTO && stopBelowCurve_ && celsius < curve.front().temperatureCelsius) {
        return 0;
    }
    return DutyAt(curve, celsius);
}

bool Fan::CoversAutoLocked() const {
    if (mode_ == FanMode::AUTO) return true;
    for (int k = 0; k < kNumTrips; k++) {
        if (PercentToPwm(ModeDutyAtLocked(kCpuDefaultTrips[k] / 1000)) < kDefaultDuties[k + 1]) {
            return false;
        }
    }
    return true;
}

bool Fan::BoostForChargerLocked() const {
    return coolWhileCharging_ && charging_ && !CoversAutoLocked();
}

ndk::ScopedAStatus Fan::ApplyLocked() {
    std::array<int, kNumLevels> duties{};
    // nullopt: each zone gets its device-tree trips.
    std::optional<std::array<int, kNumTrips>> curveTrips;

    switch (mode_) {
        case FanMode::AUTO:
            duties = kDefaultDuties;
            break;
        case FanMode::FIXED:
            duties.fill(PercentToPwm(fixedPercent_));
            // The top level stays at full speed as a safety net.
            duties[kNumLevels - 1] = kMaxPwm;
            break;
        default: {
            // A step approximation of the curve: trips evenly spread from its
            // first to its last point, each level running at the curve's duty
            // cycle at its trip temperature.
            const auto curve = CurveForLocked(mode_);
            const int first = curve.front().temperatureCelsius;
            const int span = curve.back().temperatureCelsius - first;
            std::array<int, kNumTrips> trips{};
            for (int k = 0; k < kNumTrips; k++) {
                const int celsius =
                        first + (2 * k * span + (kNumTrips - 1)) / (2 * (kNumTrips - 1));
                trips[k] = celsius * 1000;
                duties[k + 1] = PercentToPwm(DutyAt(curve, celsius));
            }
            duties[0] = stopBelowCurve_ ? 0 : PercentToPwm(curve.front().dutyPercent);
            curveTrips = trips;
            break;
        }
    }

    const bool boost = BoostForChargerLocked();
    if (boost) {
        /*
         * Charging heats the battery: AUTO's trips, each level at the faster of AUTO and the
         * mode at the level's temperature, so the fan never runs slower than either. Both are
         * non-decreasing, and so is their maximum.
         */
        curveTrips.reset();
        duties[0] = PercentToPwm(ModeDutyAtLocked(kCpuDefaultTrips[0] / 1000 - 1));
        for (int k = 0; k < kNumTrips; k++) {
            duties[k + 1] = std::max(kDefaultDuties[k + 1],
                                     PercentToPwm(ModeDutyAtLocked(kCpuDefaultTrips[k] / 1000)));
        }
        if (mode_ == FanMode::FIXED) duties[kNumLevels - 1] = kMaxPwm;
    }

    bool ok = WriteDuties(duties);
    for (const auto& zone : zones_) {
        switch (zone.kind) {
            case ZoneKind::CPU:
                ok &= WriteTrips(zone, curveTrips.value_or(kCpuDefaultTrips));
                break;
            case ZoneKind::GPU:
                ok &= WriteTrips(zone, curveTrips.value_or(kGpuDefaultTrips));
                break;
            case ZoneKind::CONNECTOR:
                // Same trips in every mode: the device tree's.
                break;
        }
    }
    if (!ok) return IllegalState("Failed to apply the fan settings");
    LOG(INFO) << "Fan mode " << toString(mode_) << " applied"
              << (boost ? ", kept cool for the charger" : "");
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Fan::getMode(FanMode* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    *_aidl_return = mode_;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Fan::setMode(FanMode mode) {
    if (!IsValidEnum(mode)) return IllegalArgument("Unknown fan mode");
    std::lock_guard<std::mutex> lock(mutex_);
    if (!supported_) return Unsupported("No controllable fan");
    mode_ = mode;
    storage_->SetInt(kKeyMode, static_cast<int>(mode));
    return ApplyLocked();
}

ndk::ScopedAStatus Fan::getCurve(FanMode mode, std::vector<FanCurvePoint>* _aidl_return) {
    if (!IsValidEnum(mode)) return IllegalArgument("Unknown fan mode");
    std::lock_guard<std::mutex> lock(mutex_);
    *_aidl_return = CurveForLocked(mode);
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Fan::setCustomCurve(const std::vector<FanCurvePoint>& curve) {
    if (!IsValidCurve(curve)) return IllegalArgument("Invalid fan curve");
    std::lock_guard<std::mutex> lock(mutex_);
    if (!supported_) return Unsupported("No controllable fan");
    customCurve_ = curve;
    storage_->Set(kKeyCustomCurve, SerializeCurve(curve));
    if (mode_ == FanMode::CUSTOM) return ApplyLocked();
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Fan::getFixedDutyPercent(int32_t* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    *_aidl_return = fixedPercent_;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Fan::setFixedDutyPercent(int32_t percent) {
    if (percent < 0 || percent > 100) return IllegalArgument("Duty cycle out of range");
    std::lock_guard<std::mutex> lock(mutex_);
    if (!supported_) return Unsupported("No controllable fan");
    fixedPercent_ = percent;
    storage_->SetInt(kKeyFixedPercent, percent);
    if (mode_ == FanMode::FIXED) return ApplyLocked();
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Fan::isStopBelowCurveEnabled(bool* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    *_aidl_return = stopBelowCurve_;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Fan::setStopBelowCurveEnabled(bool enabled) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!supported_) return Unsupported("No controllable fan");
    stopBelowCurve_ = enabled;
    storage_->SetBool(kKeyStopBelowCurve, enabled);
    switch (mode_) {
        case FanMode::QUIET:
        case FanMode::BALANCED:
        case FanMode::PERFORMANCE:
        case FanMode::CUSTOM:
            return ApplyLocked();
        default:
            return ndk::ScopedAStatus::ok();
    }
}

ndk::ScopedAStatus Fan::getStatus(FanStatus* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!supported_) return Unsupported("No controllable fan");

    FanStatus status;
    // The chip temperature the curves are drawn against; the connector has its own scale.
    int64_t hottest = INT64_MIN;
    for (const auto& zone : zones_) {
        if (zone.kind == ZoneKind::CONNECTOR) continue;
        if (auto temp = ReadIntNode(zone.path + "/temp")) hottest = std::max(hottest, *temp);
    }
    status.temperatureMilliCelsius = hottest == INT64_MIN ? 0 : static_cast<int32_t>(hottest);
    status.dutyPercent = PwmToPercent(ReadIntNode(hwmonPath_ + "/pwm1").value_or(0));
    status.level = coolingStatePath_.empty()
                           ? 0
                           : static_cast<int32_t>(ReadIntNode(coolingStatePath_).value_or(0));
    const std::string tach = hwmonPath_ + "/fan1_input";
    status.rpm = NodeExists(tach) ? static_cast<int32_t>(ReadIntNode(tach).value_or(-1)) : -1;
    *_aidl_return = status;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Fan::isCoolWhileChargingEnabled(bool* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    *_aidl_return = coolWhileCharging_;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Fan::setCoolWhileChargingEnabled(bool enabled) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!supported_) return Unsupported("No controllable fan");
    const bool wasBoosted = BoostForChargerLocked();
    coolWhileCharging_ = enabled;
    storage_->SetBool(kKeyCoolWhileCharging, enabled);
    if (BoostForChargerLocked() != wasBoosted) return ApplyLocked();
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Fan::isCoolingForCharger(bool* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    *_aidl_return = supported_ && BoostForChargerLocked();
    return ndk::ScopedAStatus::ok();
}

void Fan::UpdateChargingLocked() {
    const bool charging = ReadCharging();
    if (charging == charging_) return;
    const bool wasBoosted = BoostForChargerLocked();
    charging_ = charging;
    LOG(INFO) << "Charger " << (charging ? "connected" : "disconnected");
    if (BoostForChargerLocked() != wasBoosted) ApplyLocked();
}

/*
 * The kernel drives the fan, also with the screen off, so a charger must change the fan levels
 * when it comes and goes. power_supply uevents are rare (plugging, status and level changes);
 * each one re-reads whether a charger is online.
 */
void Fan::ChargerLoop() {
    ::android::base::unique_fd fd(uevent_open_socket(64 * 1024, true));
    if (!fd.ok()) {
        PLOG(ERROR) << "Failed to open the uevent socket, the fan won't follow the charger";
        return;
    }
    {
        // A charger that came before the socket was open.
        std::lock_guard<std::mutex> lock(mutex_);
        UpdateChargingLocked();
    }
    char buffer[8192 + 1];
    for (;;) {
        ssize_t length = uevent_kernel_multicast_recv(fd.get(), buffer, sizeof(buffer) - 1);
        bool check = false;
        if (length <= 0) {
            if (length < 0 && errno == ENOBUFS) {
                // Dropped events, which may have held a charger change.
                check = true;
            } else if (length < 0 && errno != EIO && errno != EINTR && errno != EAGAIN) {
                PLOG(ERROR) << "uevent socket failed, the fan won't follow the charger";
                return;
            }
        } else {
            buffer[length] = '\0';
            for (const char* field = buffer; field < buffer + length; field += strlen(field) + 1) {
                if (strcmp(field, "SUBSYSTEM=power_supply") == 0) {
                    check = true;
                    break;
                }
            }
        }
        if (!check) continue;
        std::lock_guard<std::mutex> lock(mutex_);
        UpdateChargingLocked();
    }
}

}  // namespace aidl::vendor::ayn::hardware::handheld
