/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#pragma once

#include <aidl/vendor/ayn/hardware/handheld/TouchMapping.h>
#include <android-base/unique_fd.h>
#include <android/binder_auto_utils.h>
#include <linux/input.h>

#include <array>
#include <chrono>
#include <cstdint>
#include <mutex>
#include <optional>
#include <string>
#include <thread>
#include <vector>

namespace aidl::vendor::ayn::hardware::handheld {

// IGamepad.setTouchMapping: plays gamepad inputs as touches.
//
// The thor-gamepad driver hides the inputs in its map_mask node from the
// gamepad and reports them on its "thor-gamepad-mapper" input device, which
// Android ignores (excluded-input-devices.xml). One thread reads that device
// and drives the uinput touchscreen "thor-touch-mapper", which its idc binds to
// the top display. Nothing runs while no mapping is set.
class TouchMapper {
  public:
    // maskNode: the driver's map_mask sysfs node.
    explicit TouchMapper(std::string maskNode);
    ~TouchMapper();

    TouchMapper(const TouchMapper&) = delete;
    TouchMapper& operator=(const TouchMapper&) = delete;

    ndk::ScopedAStatus Set(const TouchMapping& mapping);

    // Mouse mode takes map_mask and the mapper device: while paused, the
    // mapping is kept but not played, and a new one is only stored. It
    // starts again when unpaused.
    void SetPaused(bool paused);

    // Gives the gamepad back the inputs a previous instance of the service
    // left hidden, unless a mapping was set since. Called once the driver is up.
    void ResetMask();

  private:
    struct Finger {
        bool down = false;
        float x = 0;  // where it is meant to be (LOOK: unclamped)
        float y = 0;
        int32_t sentX = -1;  // last reported position
        int32_t sentY = -1;
    };

    // The mapper device's state, as indices of the ignore mask.
    struct Pad {
        uint32_t buttons = 0;  // bits 4-15
        int32_t hatX = 0;
        int32_t hatY = 0;
        int32_t lt = 0;
        int32_t rt = 0;
        int32_t stick[4] = {};  // left X, left Y, right X, right Y
    };

    static constexpr size_t kMaxEvents = 48;

    // Plays a validated mapping; mask holds its inputs.
    ndk::ScopedAStatus StartLocked(const TouchMapping& mapping, uint32_t mask);
    void StopLocked();
    void StopThreadLocked();
    bool CreateTouchscreenLocked(int32_t width, int32_t height);
    void DestroyTouchscreenLocked();

    // Reader thread; it owns pad_, fingers_ and the uinput fd while it runs.
    void Run();
    void HandleEvent(const input_event& event);
    // Reads the whole state of the mapper device (at start and after SYN_DROPPED).
    void Snapshot();
    // Updates the fingers to the pad state and reports them; tick moves the
    // LOOK fingers one step.
    void Frame(bool tick);
    // One pass over the controls; returns whether another frame must follow.
    bool Pass(bool tick);
    bool Pressed(int32_t input) const;
    bool StickActive(int32_t input, float* dx, float* dy) const;
    bool LookDown() const;
    void Down(size_t slot, float x, float y);
    void Move(size_t slot, float x, float y);
    void Up(size_t slot);
    void LiftAll();
    void SelectSlot(size_t slot);
    void Add(uint16_t type, uint16_t code, int32_t value);
    void Flush();

    const std::string maskNode_;
    std::mutex mutex_;  // serialises Set and ResetMask

    std::thread thread_;
    ::android::base::unique_fd stopFd_;
    ::android::base::unique_fd mapperFd_;
    ::android::base::unique_fd touchFd_;
    int32_t width_ = 0;
    int32_t height_ = 0;
    bool maskSet_ = false;
    bool everSet_ = false;
    bool paused_ = false;
    // The mapping last set, kept while paused.
    std::optional<TouchMapping> mapping_;

    std::vector<TouchControl> controls_;
    Pad pad_;
    bool dropped_ = false;
    std::array<Finger, 10> fingers_;
    int32_t slot_ = -1;
    bool touching_ = false;
    int32_t nextTrackingId_ = 0;
    std::chrono::steady_clock::time_point nextTick_;
    std::array<input_event, kMaxEvents> events_;
    size_t eventCount_ = 0;
    bool writeFailed_ = false;
};

}  // namespace aidl::vendor::ayn::hardware::handheld
