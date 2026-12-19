/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#pragma once

#include <aidl/vendor/ayn/hardware/handheld/NpuState.h>
#include <android/binder_auto_utils.h>

#include <cstdint>
#include <memory>
#include <mutex>
#include <optional>
#include <string>

#include "Storage.h"

namespace aidl::vendor::ayn::hardware::handheld {

/*
 * The NPU switch: starts and stops the compute DSP's remoteproc.
 *
 * The QCS8550's NSP is a subset part on the Thor (soc0 subset_parts 0x8000): its HVX or HMX
 * units compute wrong results on some units, so the switch is off by default. The device tree
 * names the node remoteproc_cdsp so the bootloader doesn't disable it; the kernel then creates
 * the remoteproc and leaves it offline (the cdsp loader, which would start it at boot, is
 * disabled). Before each start, recovery is enabled: with it disabled a fatal DSP error
 * crashes the whole device (qcom_q6v5), with it enabled the DSP restarts.
 *
 * Crash guard: a start is recorded before it is made and cleared once the DSP has run for
 * kConfirm; a record left at the next boot means the device went down meanwhile, and the
 * switch is turned off.
 */
class Npu : public std::enable_shared_from_this<Npu> {
  public:
    explicit Npu(std::shared_ptr<Storage> storage);

    // Starts the NPU once boot completes, if it is switched on.
    void StartBootTasks();

    bool IsEnabled();
    ndk::ScopedAStatus SetEnabled(bool enabled);
    NpuState GetState();
    bool WasDisabledByCrashGuard();

  private:
    // /sys/class/remoteproc/remoteprocN of the CDSP, if the kernel created it.
    std::optional<std::string> FindRemoteprocLocked();
    bool StartLocked(const std::string& dir);
    void StopLocked(const std::string& dir);
    void BootTasks();
    void ConfirmLater(uint64_t generation);

    std::shared_ptr<Storage> storage_;
    std::mutex mutex_;
    std::optional<std::string> dir_;
    bool enabled_ = false;
    // The last start failed (cleared by the next start or stop).
    bool failed_ = false;
    bool disabledByCrashGuard_ = false;
    // Counts starts and stops, so a late confirmation of an old start is ignored.
    uint64_t generation_ = 0;
};

}  // namespace aidl::vendor::ayn::hardware::handheld
