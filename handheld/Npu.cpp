/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#include "Npu.h"

#include <android-base/logging.h>
#include <android-base/properties.h>

#include <chrono>
#include <cstring>
#include <thread>

#include "Status.h"
#include "Sysfs.h"

namespace aidl::vendor::ayn::hardware::handheld {

namespace {

constexpr char kRemoteprocDir[] = "/sys/class/remoteproc/";
// The remoteproc's name is its platform device's: kernel/ayn/qcs8550-devicetrees qcom/kalama.dtsi.
constexpr char kCdspName[] = "32300000.remoteproc_cdsp";

// Starts cdsprpcd (device/ayn/qcs8550-common init/init.target.rc).
constexpr char kRunningProperty[] = "vendor.handheld.npu";

constexpr char kKeyEnabled[] = "npu.enabled";
constexpr char kKeyStarting[] = "npu.starting";

constexpr auto kStartTimeout = std::chrono::seconds(10);
constexpr auto kStopTimeout = std::chrono::seconds(5);
constexpr auto kPoll = std::chrono::milliseconds(100);
constexpr auto kConfirm = std::chrono::seconds(30);

std::string ReadState(const std::string& dir) {
    return ReadNode(dir + "/state").value_or("");
}

bool WaitForState(const std::string& dir, const std::string& want,
                  std::chrono::milliseconds timeout) {
    const auto deadline = std::chrono::steady_clock::now() + timeout;
    while (true) {
        if (ReadState(dir) == want) return true;
        if (std::chrono::steady_clock::now() >= deadline) return false;
        std::this_thread::sleep_for(kPoll);
    }
}

}  // namespace

Npu::Npu(std::shared_ptr<Storage> storage) : storage_(std::move(storage)) {
    std::lock_guard<std::mutex> lock(mutex_);
    enabled_ = storage_->GetBool(kKeyEnabled, false);
    if (storage_->Get(kKeyStarting)) {
        if (enabled_) {
            LOG(WARNING) << "The device restarted within " << kConfirm.count()
                         << " s of starting the NPU: switching it off";
            disabledByCrashGuard_ = true;
        }
        enabled_ = false;
        storage_->Update({{kKeyEnabled, std::nullopt}, {kKeyStarting, std::nullopt}});
    }
}

void Npu::StartBootTasks() {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!enabled_) return;
    std::thread([self = shared_from_this()] { self->BootTasks(); }).detach();
}

void Npu::BootTasks() {
    ::android::base::WaitForProperty("sys.boot_completed", "1");
    std::lock_guard<std::mutex> lock(mutex_);
    if (!enabled_) return;
    auto dir = FindRemoteprocLocked();
    if (!dir) {
        LOG(ERROR) << "The NPU is switched on, but there is no " << kCdspName;
        return;
    }
    if (!StartLocked(*dir)) {
        enabled_ = false;
        storage_->Remove(kKeyEnabled);
    }
}

std::optional<std::string> Npu::FindRemoteprocLocked() {
    if (dir_) return dir_;
    for (const std::string& name : ListDir(kRemoteprocDir, "remoteproc")) {
        const std::string dir = kRemoteprocDir + name;
        if (ReadNode(dir + "/name") == kCdspName) {
            dir_ = dir;
            break;
        }
    }
    return dir_;
}

bool Npu::StartLocked(const std::string& dir) {
    ++generation_;
    failed_ = false;
    if (ReadState(dir) == "running") {
        ::android::base::SetProperty(kRunningProperty, "1");
        return true;
    }
    // Recorded first: if the start takes the device down, the next boot switches it off.
    if (!storage_->Update({{kKeyStarting, "1"}})) {
        LOG(ERROR) << "Could not save the NPU crash guard: not starting it";
        failed_ = true;
        return false;
    }
    if (!WriteNodeLogged(dir + "/recovery", "enabled")) {
        storage_->Remove(kKeyStarting);
        failed_ = true;
        return false;
    }
    const int error = WriteNode(dir + "/state", "start");
    if (error != 0 || !WaitForState(dir, "running", kStartTimeout)) {
        LOG(ERROR) << "The NPU did not start"
                   << (error != 0 ? std::string(": ") + strerror(error) : std::string())
                   << " (state " << ReadState(dir) << ")";
        storage_->Remove(kKeyStarting);
        failed_ = true;
        return false;
    }
    LOG(INFO) << "NPU started";
    ::android::base::SetProperty(kRunningProperty, "1");
    ConfirmLater(generation_);
    return true;
}

void Npu::StopLocked(const std::string& dir) {
    ++generation_;
    failed_ = false;
    ::android::base::SetProperty(kRunningProperty, "0");
    if (ReadState(dir) != "offline") {
        const int error = WriteNode(dir + "/state", "stop");
        if (error != 0 || !WaitForState(dir, "offline", kStopTimeout)) {
            LOG(ERROR) << "The NPU did not stop (state " << ReadState(dir) << ")";
        } else {
            LOG(INFO) << "NPU stopped";
        }
    }
    storage_->Remove(kKeyStarting);
}

void Npu::ConfirmLater(uint64_t generation) {
    std::thread([self = shared_from_this(), generation] {
        std::this_thread::sleep_for(kConfirm);
        std::lock_guard<std::mutex> lock(self->mutex_);
        if (self->generation_ != generation || !self->dir_) return;
        if (ReadState(*self->dir_) == "running") self->storage_->Remove(kKeyStarting);
    }).detach();
}

bool Npu::IsEnabled() {
    std::lock_guard<std::mutex> lock(mutex_);
    return enabled_;
}

ndk::ScopedAStatus Npu::SetEnabled(bool enabled) {
    std::lock_guard<std::mutex> lock(mutex_);
    auto dir = FindRemoteprocLocked();
    if (!dir) return Unsupported("this device has no compute DSP");
    if (enabled) {
        if (!StartLocked(*dir)) {
            enabled_ = false;
            storage_->Remove(kKeyEnabled);
            return IllegalState("the NPU did not start");
        }
        enabled_ = true;
        disabledByCrashGuard_ = false;
        storage_->SetBool(kKeyEnabled, true);
    } else {
        StopLocked(*dir);
        enabled_ = false;
        storage_->Remove(kKeyEnabled);
    }
    return ndk::ScopedAStatus::ok();
}

NpuState Npu::GetState() {
    std::lock_guard<std::mutex> lock(mutex_);
    auto dir = FindRemoteprocLocked();
    if (!dir) return NpuState::UNAVAILABLE;
    const std::string state = ReadState(*dir);
    if (state == "running") return NpuState::ON;
    // (Recovery is on, so a crashed DSP restarts; "crashed" is seen only in between.)
    if (state == "crashed" || failed_) return NpuState::FAILED;
    return NpuState::OFF;
}

bool Npu::WasDisabledByCrashGuard() {
    std::lock_guard<std::mutex> lock(mutex_);
    return disabledByCrashGuard_;
}

}  // namespace aidl::vendor::ayn::hardware::handheld
