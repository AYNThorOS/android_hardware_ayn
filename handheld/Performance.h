/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#pragma once

#include <aidl/vendor/ayn/hardware/handheld/BnPerformance.h>

#include <cstdint>
#include <map>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

#include "Npu.h"
#include "Storage.h"

namespace aidl::vendor::ayn::hardware::handheld {

class Performance : public BnPerformance {
  public:
    explicit Performance(std::shared_ptr<Storage> storage);

    // Applies saved Advanced caps 60 s after boot completes, then clears the
    // crash guard counter once they have held for 120 s. Starts the NPU once
    // boot completes, if it is switched on.
    void StartBootTasks();

    ndk::ScopedAStatus getProfile(PerformanceProfile* _aidl_return) override;
    ndk::ScopedAStatus setProfile(PerformanceProfile profile) override;
    ndk::ScopedAStatus getCpuClusters(std::vector<CpuCluster>* _aidl_return) override;
    ndk::ScopedAStatus setCpuMaxFrequencyCap(int32_t policy, int32_t frequencyKhz) override;
    ndk::ScopedAStatus getGpuAvailableFrequenciesMhz(std::vector<int32_t>* _aidl_return) override;
    ndk::ScopedAStatus getGpuMaxFrequencyCapMhz(int32_t* _aidl_return) override;
    ndk::ScopedAStatus setGpuMaxFrequencyCap(int32_t frequencyMhz) override;
    ndk::ScopedAStatus wasAdvancedResetByCrashGuard(bool* _aidl_return) override;
    ndk::ScopedAStatus resetAdvanced() override;
    ndk::ScopedAStatus getStatus(SystemStatus* _aidl_return) override;
    ndk::ScopedAStatus isNpuEnabled(bool* _aidl_return) override;
    ndk::ScopedAStatus setNpuEnabled(bool enabled) override;
    ndk::ScopedAStatus getNpuState(NpuState* _aidl_return) override;
    ndk::ScopedAStatus wasNpuDisabledByCrashGuard(bool* _aidl_return) override;

  private:
    struct Cluster {
        int32_t policy;
        std::string path;  // /sys/devices/system/cpu/cpufreq/policyN
        std::vector<int32_t> cpus;
        std::vector<int32_t> frequencies;  // kHz, ascending
        bool touched = false;              // non-stock limits were written
    };

    void Discover();
    void Restore();
    bool HasAdvancedLocked() const;
    Cluster* FindClusterLocked(int32_t policy);
    ndk::ScopedAStatus ApplyLocked();
    void BootTasks();

    std::shared_ptr<Storage> storage_;
    // Has its own lock.
    std::shared_ptr<Npu> npu_;
    std::mutex mutex_;

    // Hardware.
    std::vector<Cluster> clusters_;
    std::vector<int32_t> gpuFrequenciesMhz_;  // ascending
    bool gpuHasMaxNode_ = false;
    bool gpuHasMinNode_ = false;
    bool gpuTouched_ = false;
    std::vector<std::string> cpuTempPaths_;
    std::vector<std::string> gpuTempPaths_;

    // Settings.
    PerformanceProfile profile_ = PerformanceProfile::BALANCED;
    std::map<int32_t, int32_t> cpuCapsKhz_;  // policy -> Advanced cap
    int32_t gpuCapMhz_ = 0;
    // False while saved Advanced caps wait for the post-boot delay.
    bool advancedActive_ = true;
    bool resetByCrashGuard_ = false;

    // CPU load: /proc/stat totals at the previous getStatus().
    uint64_t lastCpuTotal_ = 0;
    uint64_t lastCpuIdle_ = 0;
};

}  // namespace aidl::vendor::ayn::hardware::handheld
