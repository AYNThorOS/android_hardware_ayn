/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#include "Performance.h"

#include <android-base/logging.h>
#include <android-base/parseint.h>
#include <android-base/properties.h>
#include <android-base/strings.h>

#include <algorithm>
#include <chrono>
#include <thread>

#include "Status.h"
#include "Sysfs.h"

namespace aidl::vendor::ayn::hardware::handheld {

namespace {

constexpr char kCpufreqDir[] = "/sys/devices/system/cpu/cpufreq/";
// kernel/ayn/qcs8550-modules/qcom/opensource/graphics-kernel/kgsl_pwrctrl.c
constexpr char kKgslDir[] = "/sys/class/kgsl/kgsl-3d0/";
constexpr char kThermalDir[] = "/sys/class/thermal/";

// BATTERY caps each cluster at 70% and the GPU at 60% of their maximum;
// PERFORMANCE raises the minimum clocks to 50% of their maximum.
constexpr double kBatteryCpuCap = 0.70;
constexpr double kBatteryGpuCap = 0.60;
constexpr double kPerformanceFloor = 0.50;

constexpr auto kAdvancedDelay = std::chrono::seconds(60);
constexpr auto kAdvancedConfirm = std::chrono::seconds(120);
constexpr int kCrashGuardLimit = 2;

constexpr char kKeyProfile[] = "perf.profile";
constexpr char kKeyCpuCapPrefix[] = "perf.cpu_cap.";
constexpr char kKeyGpuCap[] = "perf.gpu_cap";
constexpr char kKeyCrashCounter[] = "perf.crash_counter";

std::vector<int32_t> ToSortedUnique(const std::vector<int64_t>& values, int64_t divisor) {
    std::vector<int32_t> result;
    for (int64_t value : values) {
        if (value / divisor > 0) result.push_back(static_cast<int32_t>(value / divisor));
    }
    std::sort(result.begin(), result.end());
    result.erase(std::unique(result.begin(), result.end()), result.end());
    return result;
}

// The highest of the ascending frequencies at or below the limit (the lowest if none is).
int32_t HighestAtMost(const std::vector<int32_t>& frequencies, double limit) {
    int32_t best = frequencies.front();
    for (int32_t frequency : frequencies) {
        if (frequency <= limit) best = frequency;
    }
    return best;
}

// The lowest of the ascending frequencies at or above the limit (the highest if none is).
int32_t LowestAtLeast(const std::vector<int32_t>& frequencies, double limit) {
    for (int32_t frequency : frequencies) {
        if (frequency >= limit) return frequency;
    }
    return frequencies.back();
}

bool Contains(const std::vector<int32_t>& values, int32_t value) {
    return std::find(values.begin(), values.end(), value) != values.end();
}

int32_t HottestZone(const std::vector<std::string>& paths) {
    int64_t hottest = 0;
    for (const auto& path : paths) {
        if (auto temp = ReadIntNode(path)) hottest = std::max(hottest, *temp);
    }
    return static_cast<int32_t>(hottest);
}

}  // namespace

Performance::Performance(std::shared_ptr<Storage> storage)
    : storage_(std::move(storage)), npu_(std::make_shared<Npu>(storage_)) {
    std::lock_guard<std::mutex> lock(mutex_);
    Discover();
    Restore();
}

void Performance::Discover() {
    for (const auto& name : ListDir(kCpufreqDir, "policy")) {
        auto policy = NameSuffixNumber(name, "policy");
        if (!policy) continue;
        Cluster cluster{.policy = *policy, .path = kCpufreqDir + name};

        auto cpus = ParseIntList(ReadNode(cluster.path + "/related_cpus").value_or(""));
        for (int64_t cpu : cpus) cluster.cpus.push_back(static_cast<int32_t>(cpu));

        cluster.frequencies = ToSortedUnique(
                ParseIntList(
                        ReadNode(cluster.path + "/scaling_available_frequencies").value_or("")),
                1);
        if (cluster.frequencies.empty()) {
            // No frequency table: only the hardware limits are known.
            std::vector<int64_t> limits;
            if (auto min = ReadIntNode(cluster.path + "/cpuinfo_min_freq")) limits.push_back(*min);
            if (auto max = ReadIntNode(cluster.path + "/cpuinfo_max_freq")) limits.push_back(*max);
            cluster.frequencies = ToSortedUnique(limits, 1);
        }
        if (cluster.frequencies.empty()) {
            LOG(ERROR) << "No frequencies for " << cluster.path;
            continue;
        }
        clusters_.push_back(std::move(cluster));
    }
    std::sort(clusters_.begin(), clusters_.end(),
              [](const Cluster& a, const Cluster& b) { return a.policy < b.policy; });

    const std::string kgsl = kKgslDir;
    gpuFrequenciesMhz_ =
            ToSortedUnique(ParseIntList(ReadNode(kgsl + "freq_table_mhz").value_or("")), 1);
    if (gpuFrequenciesMhz_.empty()) {
        gpuFrequenciesMhz_ = ToSortedUnique(
                ParseIntList(ReadNode(kgsl + "gpu_available_frequencies").value_or("")), 1000000);
    }
    gpuHasMaxNode_ = !gpuFrequenciesMhz_.empty() && NodeExists(kgsl + "max_clock_mhz");
    gpuHasMinNode_ = !gpuFrequenciesMhz_.empty() && NodeExists(kgsl + "min_clock_mhz");

    for (const auto& name : ListDir(kThermalDir, "thermal_zone")) {
        const std::string dir = kThermalDir + name;
        const std::string type = ReadNode(dir + "/type").value_or("");
        if (::android::base::StartsWith(type, "cpu-")) cpuTempPaths_.push_back(dir + "/temp");
        if (::android::base::StartsWith(type, "gpuss-")) gpuTempPaths_.push_back(dir + "/temp");
    }

    LOG(INFO) << clusters_.size() << " CPU clusters, " << gpuFrequenciesMhz_.size()
              << " GPU levels";
}

void Performance::Restore() {
    profile_ = static_cast<PerformanceProfile>(
            storage_->GetInt(kKeyProfile, static_cast<int>(PerformanceProfile::BALANCED)));
    if (!IsValidEnum(profile_)) profile_ = PerformanceProfile::BALANCED;

    // Advanced caps, dropping any that no longer match the hardware.
    std::vector<std::pair<std::string, std::optional<std::string>>> stale;
    for (const auto& key : storage_->KeysWithPrefix(kKeyCpuCapPrefix)) {
        auto policy = NameSuffixNumber(key, kKeyCpuCapPrefix);
        int cap = storage_->GetInt(key, 0);
        Cluster* cluster = policy ? FindClusterLocked(*policy) : nullptr;
        if (cluster && Contains(cluster->frequencies, cap)) {
            cpuCapsKhz_[*policy] = cap;
        } else {
            stale.push_back({key, std::nullopt});
        }
    }
    gpuCapMhz_ = storage_->GetInt(kKeyGpuCap, 0);
    if (gpuCapMhz_ != 0 && (!gpuHasMaxNode_ || !Contains(gpuFrequenciesMhz_, gpuCapMhz_))) {
        gpuCapMhz_ = 0;
        stale.push_back({kKeyGpuCap, std::nullopt});
    }
    if (!stale.empty()) storage_->Update(stale);

    // Crash guard: count the starts that happen before the saved caps have
    // held for kAdvancedConfirm; at kCrashGuardLimit, drop them.
    if (HasAdvancedLocked()) {
        const int starts = storage_->GetInt(kKeyCrashCounter, 0) + 1;
        if (starts >= kCrashGuardLimit) {
            LOG(WARNING) << "Advanced clock caps did not survive " << starts
                         << " starts in a row, resetting them";
            std::vector<std::pair<std::string, std::optional<std::string>>> changes;
            for (const auto& [policy, cap] : cpuCapsKhz_) {
                changes.push_back({kKeyCpuCapPrefix + std::to_string(policy), std::nullopt});
            }
            changes.push_back({kKeyGpuCap, std::nullopt});
            changes.push_back({kKeyCrashCounter, std::nullopt});
            storage_->Update(changes);
            cpuCapsKhz_.clear();
            gpuCapMhz_ = 0;
            resetByCrashGuard_ = true;
        } else {
            storage_->SetInt(kKeyCrashCounter, starts);
        }
    }

    // Saved caps wait for the post-boot delay; the profile applies at once.
    advancedActive_ = !HasAdvancedLocked();
    ApplyLocked();
}

void Performance::StartBootTasks() {
    npu_->StartBootTasks();
    std::lock_guard<std::mutex> lock(mutex_);
    if (advancedActive_) return;
    std::thread([self = ref<Performance>()] { self->BootTasks(); }).detach();
}

void Performance::BootTasks() {
    ::android::base::WaitForProperty("sys.boot_completed", "1");
    std::this_thread::sleep_for(kAdvancedDelay);
    {
        std::lock_guard<std::mutex> lock(mutex_);
        if (!advancedActive_) {
            advancedActive_ = true;
            ApplyLocked();
            LOG(INFO) << "Advanced clock caps applied";
        }
    }
    std::this_thread::sleep_for(kAdvancedConfirm);
    storage_->Remove(kKeyCrashCounter);
}

bool Performance::HasAdvancedLocked() const {
    return !cpuCapsKhz_.empty() || gpuCapMhz_ != 0;
}

Performance::Cluster* Performance::FindClusterLocked(int32_t policy) {
    for (auto& cluster : clusters_) {
        if (cluster.policy == policy) return &cluster;
    }
    return nullptr;
}

ndk::ScopedAStatus Performance::ApplyLocked() {
    bool ok = true;

    for (auto& cluster : clusters_) {
        const auto& frequencies = cluster.frequencies;
        const int32_t stockMax = frequencies.back();
        const int32_t stockMin = frequencies.front();

        int32_t max = stockMax;
        if (profile_ == PerformanceProfile::BATTERY) {
            max = HighestAtMost(frequencies, stockMax * kBatteryCpuCap);
        }
        if (advancedActive_) {
            auto it = cpuCapsKhz_.find(cluster.policy);
            if (it != cpuCapsKhz_.end()) max = std::min(max, it->second);
        }
        int32_t min = stockMin;
        if (profile_ == PerformanceProfile::PERFORMANCE) {
            min = LowestAtLeast(frequencies, stockMax * kPerformanceFloor);
        }
        min = std::min(min, max);

        const bool stock = max == stockMax && min == stockMin;
        // Never touched and nothing to change: leave the kernel's values alone.
        if (stock && !cluster.touched) continue;
        ok &= WriteNodeLogged(cluster.path + "/scaling_max_freq", std::to_string(max));
        ok &= WriteNodeLogged(cluster.path + "/scaling_min_freq", std::to_string(min));
        cluster.touched = !stock;
    }

    if (gpuHasMaxNode_) {
        const int32_t stockMax = gpuFrequenciesMhz_.back();
        const int32_t stockMin = gpuFrequenciesMhz_.front();

        int32_t max = stockMax;
        if (profile_ == PerformanceProfile::BATTERY) {
            max = HighestAtMost(gpuFrequenciesMhz_, stockMax * kBatteryGpuCap);
        }
        if (advancedActive_ && gpuCapMhz_ != 0) max = std::min(max, gpuCapMhz_);
        int32_t min = stockMin;
        if (profile_ == PerformanceProfile::PERFORMANCE && gpuHasMinNode_) {
            min = LowestAtLeast(gpuFrequenciesMhz_, stockMax * kPerformanceFloor);
        }
        min = std::min(min, max);

        const bool stock = max == stockMax && min == stockMin;
        if (!stock || gpuTouched_) {
            const std::string kgsl = kKgslDir;
            ok &= WriteNodeLogged(kgsl + "max_clock_mhz", std::to_string(max));
            if (gpuHasMinNode_) {
                ok &= WriteNodeLogged(kgsl + "min_clock_mhz", std::to_string(min));
            }
            gpuTouched_ = !stock;
        }
    }

    if (!ok) return IllegalState("Failed to apply the clock limits");
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Performance::getProfile(PerformanceProfile* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    *_aidl_return = profile_;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Performance::setProfile(PerformanceProfile profile) {
    if (!IsValidEnum(profile)) return IllegalArgument("Unknown profile");
    std::lock_guard<std::mutex> lock(mutex_);
    profile_ = profile;
    storage_->SetInt(kKeyProfile, static_cast<int>(profile));
    return ApplyLocked();
}

ndk::ScopedAStatus Performance::getCpuClusters(std::vector<CpuCluster>* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    std::vector<CpuCluster> result;
    for (const auto& cluster : clusters_) {
        auto it = cpuCapsKhz_.find(cluster.policy);
        result.push_back(
                CpuCluster{.policy = cluster.policy,
                           .cpus = cluster.cpus,
                           .availableFrequenciesKhz = cluster.frequencies,
                           .maxFrequencyCapKhz = it == cpuCapsKhz_.end() ? 0 : it->second});
    }
    *_aidl_return = std::move(result);
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Performance::setCpuMaxFrequencyCap(int32_t policy, int32_t frequencyKhz) {
    std::lock_guard<std::mutex> lock(mutex_);
    Cluster* cluster = FindClusterLocked(policy);
    if (!cluster) return IllegalArgument("Unknown cpufreq policy");
    const std::string key = kKeyCpuCapPrefix + std::to_string(policy);
    if (frequencyKhz == 0) {
        cpuCapsKhz_.erase(policy);
        storage_->Remove(key);
    } else {
        if (!Contains(cluster->frequencies, frequencyKhz)) {
            return IllegalArgument("Not an available frequency of the cluster");
        }
        cpuCapsKhz_[policy] = frequencyKhz;
        storage_->SetInt(key, frequencyKhz);
    }
    advancedActive_ = true;
    return ApplyLocked();
}

ndk::ScopedAStatus Performance::getGpuAvailableFrequenciesMhz(std::vector<int32_t>* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    *_aidl_return = gpuHasMaxNode_ ? gpuFrequenciesMhz_ : std::vector<int32_t>();
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Performance::getGpuMaxFrequencyCapMhz(int32_t* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    *_aidl_return = gpuCapMhz_;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Performance::setGpuMaxFrequencyCap(int32_t frequencyMhz) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!gpuHasMaxNode_) return Unsupported("No GPU clock control");
    if (frequencyMhz == 0) {
        gpuCapMhz_ = 0;
        storage_->Remove(kKeyGpuCap);
    } else {
        if (!Contains(gpuFrequenciesMhz_, frequencyMhz)) {
            return IllegalArgument("Not an available GPU frequency");
        }
        gpuCapMhz_ = frequencyMhz;
        storage_->SetInt(kKeyGpuCap, frequencyMhz);
    }
    advancedActive_ = true;
    return ApplyLocked();
}

ndk::ScopedAStatus Performance::wasAdvancedResetByCrashGuard(bool* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    *_aidl_return = resetByCrashGuard_;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Performance::resetAdvanced() {
    std::lock_guard<std::mutex> lock(mutex_);
    std::vector<std::pair<std::string, std::optional<std::string>>> changes;
    for (const auto& [policy, cap] : cpuCapsKhz_) {
        changes.push_back({kKeyCpuCapPrefix + std::to_string(policy), std::nullopt});
    }
    changes.push_back({kKeyGpuCap, std::nullopt});
    changes.push_back({kKeyCrashCounter, std::nullopt});
    storage_->Update(changes);
    cpuCapsKhz_.clear();
    gpuCapMhz_ = 0;
    advancedActive_ = true;
    return ApplyLocked();
}

ndk::ScopedAStatus Performance::getStatus(SystemStatus* _aidl_return) {
    std::lock_guard<std::mutex> lock(mutex_);
    SystemStatus status;

    for (const auto& cluster : clusters_) {
        status.cpuFrequencyKhz.push_back(
                static_cast<int32_t>(ReadIntNode(cluster.path + "/scaling_cur_freq").value_or(0)));
    }

    // "cpu  user nice system idle iowait irq softirq steal ...": busy share since the last call.
    std::string stat = ReadNode("/proc/stat").value_or("");
    std::string firstLine = stat.substr(0, stat.find('\n'));
    auto fields = ::android::base::Tokenize(firstLine, " ");
    if (fields.size() >= 5 && fields[0] == "cpu") {
        uint64_t total = 0;
        uint64_t idle = 0;
        for (size_t i = 1; i < fields.size() && i <= 8; i++) {
            uint64_t value = 0;
            if (!::android::base::ParseUint(fields[i], &value)) value = 0;
            total += value;
            if (i == 4 || i == 5) idle += value;  // idle, iowait
        }
        const uint64_t totalDelta = total - lastCpuTotal_;
        const uint64_t idleDelta = idle - lastCpuIdle_;
        if (total > lastCpuTotal_ && idle >= lastCpuIdle_ && totalDelta >= idleDelta) {
            status.cpuLoadPercent =
                    static_cast<int32_t>((totalDelta - idleDelta) * 100 / totalDelta);
        }
        lastCpuTotal_ = total;
        lastCpuIdle_ = idle;
    }

    status.cpuTemperatureMilliCelsius = HottestZone(cpuTempPaths_);

    const std::string kgsl = kKgslDir;
    if (auto mhz = ReadIntNode(kgsl + "clock_mhz")) {
        status.gpuFrequencyMhz = static_cast<int32_t>(*mhz);
    } else if (auto hz = ReadIntNode(kgsl + "gpuclk")) {
        status.gpuFrequencyMhz = static_cast<int32_t>(*hz / 1000000);
    }
    // "<n> %"
    auto busy = ParseIntList(ReadNode(kgsl + "gpu_busy_percentage").value_or(""));
    if (!busy.empty())
        status.gpuLoadPercent = static_cast<int32_t>(std::clamp<int64_t>(busy[0], 0, 100));
    auto gpuTemp = ReadIntNode(kgsl + "temp");
    status.gpuTemperatureMilliCelsius =
            gpuTemp && *gpuTemp > 0 ? static_cast<int32_t>(*gpuTemp) : HottestZone(gpuTempPaths_);

    *_aidl_return = std::move(status);
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Performance::isNpuEnabled(bool* _aidl_return) {
    *_aidl_return = npu_->IsEnabled();
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Performance::setNpuEnabled(bool enabled) {
    return npu_->SetEnabled(enabled);
}

ndk::ScopedAStatus Performance::getNpuState(NpuState* _aidl_return) {
    *_aidl_return = npu_->GetState();
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Performance::wasNpuDisabledByCrashGuard(bool* _aidl_return) {
    *_aidl_return = npu_->WasDisabledByCrashGuard();
    return ndk::ScopedAStatus::ok();
}

}  // namespace aidl::vendor::ayn::hardware::handheld
