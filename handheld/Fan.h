/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#pragma once

#include <aidl/vendor/ayn/hardware/handheld/BnFan.h>

#include <array>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

#include "Storage.h"

namespace aidl::vendor::ayn::hardware::handheld {

class Fan : public BnFan {
  public:
    explicit Fan(std::shared_ptr<Storage> storage);

    ndk::ScopedAStatus getMode(FanMode* _aidl_return) override;
    ndk::ScopedAStatus setMode(FanMode mode) override;
    ndk::ScopedAStatus getCurve(FanMode mode, std::vector<FanCurvePoint>* _aidl_return) override;
    ndk::ScopedAStatus setCustomCurve(const std::vector<FanCurvePoint>& curve) override;
    ndk::ScopedAStatus getFixedDutyPercent(int32_t* _aidl_return) override;
    ndk::ScopedAStatus setFixedDutyPercent(int32_t percent) override;
    ndk::ScopedAStatus isStopBelowCurveEnabled(bool* _aidl_return) override;
    ndk::ScopedAStatus setStopBelowCurveEnabled(bool enabled) override;
    ndk::ScopedAStatus getStatus(FanStatus* _aidl_return) override;
    ndk::ScopedAStatus isCoolWhileChargingEnabled(bool* _aidl_return) override;
    ndk::ScopedAStatus setCoolWhileChargingEnabled(bool enabled) override;
    ndk::ScopedAStatus isCoolingForCharger(bool* _aidl_return) override;

    // Fan levels 0-8, as in the device tree's cooling-levels.
    static constexpr int kNumLevels = 9;
    // One fan trip per level above 0.
    static constexpr int kNumTrips = kNumLevels - 1;

  private:
    enum class ZoneKind { CPU, GPU, CONNECTOR };

    struct Zone {
        std::string path;          // /sys/class/thermal/thermal_zoneN
        std::string type;          // e.g. "cpu-1-9"
        std::vector<int> tripIds;  // fan trips, ascending: tripIds[k] selects level k + 1
        ZoneKind kind;
    };

    void Discover();
    void Restore();
    std::vector<FanCurvePoint> CurveForLocked(FanMode mode) const;
    ndk::ScopedAStatus ApplyLocked();
    bool WriteTrips(const Zone& zone, const std::array<int, kNumTrips>& tripsMilliCelsius);
    bool WriteDuties(const std::array<int, kNumLevels>& duties);
    // The duty cycle (percent) the mode runs at a temperature, 0 where it stops the fan.
    double ModeDutyAtLocked(int celsius) const;
    // Whether the mode runs the fan at least as fast as AUTO at each of AUTO's fan levels.
    bool CoversAutoLocked() const;
    bool BoostForChargerLocked() const;
    // Watches power_supply uevents and re-applies the fan settings when a charger comes or goes.
    void ChargerLoop();
    void UpdateChargingLocked();

    std::shared_ptr<Storage> storage_;
    std::mutex mutex_;

    // Hardware, discovered once at start.
    bool supported_ = false;
    std::string hwmonPath_;
    std::string coolingStatePath_;
    std::vector<Zone> zones_;

    // Settings.
    FanMode mode_ = FanMode::AUTO;
    std::vector<FanCurvePoint> customCurve_;
    int fixedPercent_ = 50;
    bool stopBelowCurve_ = true;
    bool coolWhileCharging_ = true;

    // State: a charger is connected.
    bool charging_ = false;
};

}  // namespace aidl::vendor::ayn::hardware::handheld
