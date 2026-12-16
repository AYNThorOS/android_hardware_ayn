/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#pragma once

#include <aidl/vendor/ayn/hardware/handheld/MouseConfig.h>
#include <android-base/unique_fd.h>
#include <android/binder_auto_utils.h>
#include <linux/input.h>

#include <array>
#include <atomic>
#include <chrono>
#include <cstdint>
#include <mutex>
#include <string>
#include <thread>

namespace aidl::vendor::ayn::hardware::handheld {

// IGamepad.setMouseConfig: the controller as a mouse.
//
// Like the touch mapper, it hides the inputs it uses from the gamepad through
// the driver's map_mask node and reads them on the "thor-gamepad-mapper"
// input device. One thread plays them on the uinput mouse "thor-mouse-mapper":
// the right stick moves the pointer, the left stick scrolls, R1 and A are the
// left button, L1 and B the right one. Nothing runs while it is off.
//
// It and the touch mapper share map_mask: the caller pauses the touch mapper
// first (TouchMapper::SetPaused).
class MouseMapper {
  public:
    // maskNode: the driver's map_mask sysfs node.
    explicit MouseMapper(std::string maskNode);
    ~MouseMapper();

    MouseMapper(const MouseMapper&) = delete;
    MouseMapper& operator=(const MouseMapper&) = delete;

    // Starts mouse mode with these speeds, or changes the speeds while it runs.
    // config.enabled is not looked at.
    ndk::ScopedAStatus Start(const MouseConfig& config);
    void Stop();

    // Whether it runs: started, and its thread hasn't failed.
    bool Active();

  private:
    // The mapper device's state, as indices of the ignore mask.
    struct Pad {
        uint32_t buttons = 0;  // bits 6-9: A, B, L1, R1
        int32_t stick[4] = {};  // left X, left Y, right X, right Y
    };

    static constexpr size_t kMaxEvents = 16;

    void SetSpeeds(const MouseConfig& config);
    void StopLocked();
    bool CreateMouseLocked();

    // Reader thread; it owns pad_, the remainders and the event buffer while it runs.
    void Run();
    void HandleEvent(const input_event& event);
    // Reads the whole state of the mapper device (at start and after SYN_DROPPED).
    void Snapshot();
    // Sends the buttons that changed.
    void Buttons();
    // Whether a stick is off its centre, so the pointer or the wheel moves.
    bool Moving() const;
    // Moves the pointer and the wheels by what elapsed since the last tick.
    void Tick(std::chrono::steady_clock::time_point now);
    void ReleaseButtons();
    void Add(uint16_t type, uint16_t code, int32_t value);
    void Flush();

    const std::string maskNode_;
    std::mutex mutex_;  // serialises Start and Stop

    std::thread thread_;
    ::android::base::unique_fd stopFd_;
    ::android::base::unique_fd mapperFd_;
    ::android::base::unique_fd mouseFd_;
    bool maskSet_ = false;
    std::atomic<bool> failed_{false};

    // Pixels per second and wheel steps per second at full deflection.
    std::atomic<float> pointerSpeed_{0};
    std::atomic<float> scrollSpeed_{0};

    Pad pad_;
    bool dropped_ = false;
    // Buttons held when mouse mode started: ignored until released, so the
    // press that turned it on doesn't click.
    uint32_t blocked_ = 0;
    bool sentLeft_ = false;
    bool sentRight_ = false;
    // Movement not sent yet: pointer x and y in pixels, wheels in high
    // resolution units (120 a step).
    float remainder_[4] = {};
    // High resolution units not sent yet as whole REL_WHEEL / REL_HWHEEL steps.
    int32_t detent_[2] = {};
    std::chrono::steady_clock::time_point lastTick_;
    std::chrono::steady_clock::time_point nextTick_;
    std::array<input_event, kMaxEvents> events_;
    size_t eventCount_ = 0;
    bool writeFailed_ = false;
};

}  // namespace aidl::vendor::ayn::hardware::handheld
