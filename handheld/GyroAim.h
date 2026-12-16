/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#pragma once

#include <aidl/android/frameworks/sensorservice/IEventQueue.h>
#include <aidl/android/frameworks/sensorservice/ISensorManager.h>
#include <aidl/android/hardware/sensors/Event.h>
#include <aidl/vendor/ayn/hardware/handheld/GyroConfig.h>
#include <android-base/unique_fd.h>
#include <android/binder_auto_utils.h>

#include <array>
#include <cstdint>
#include <memory>
#include <mutex>
#include <string>
#include <thread>

namespace aidl::vendor::ayn::hardware::handheld {

// IGamepad.setGyroConfig: gyro aiming.
//
// The gyroscope is on the sensor hub, so it is read through the framework's
// sensor service (android.frameworks.sensorservice), which calls back with
// each event on a binder thread. Its rotation becomes a stick deflection that
// the thor-gamepad driver adds to the gamepad's stick (/dev/thor-gamepad-offset);
// no other input device appears to games.
//
// One thread decides when the gyro is active: while the MCU runs (the
// driver's state node) and, in MODE_HOLD, while the button is held (read from
// the gamepad's evdev node, masked to that one input). The sensors only run
// while it is active. Nothing runs while the mode is off or it is suspended
// (mouse mode).
//
// Yaw is taken about gravity ("player space"), so it doesn't matter how the
// device is tilted, nor whether the sensor sits in the top or bottom half;
// pitch is about the device's X axis (left to right along the screens).
class GyroAim {
  public:
    // gamepadDir: the driver's sysfs directory, with a trailing '/'.
    explicit GyroAim(std::string gamepadDir);
    ~GyroAim();

    GyroAim(const GyroAim&) = delete;
    GyroAim& operator=(const GyroAim&) = delete;

    // Null if the config is valid, else what is wrong with it.
    static const char* Check(const GyroConfig& config);

    // Applies a valid config. Fails with EX_UNSUPPORTED_OPERATION when there is
    // no offset device or no gyroscope, EX_ILLEGAL_STATE if it can't start;
    // the mode is then off.
    ndk::ScopedAStatus Set(const GyroConfig& config);

    // While suspended, the gyro is off whatever the mode.
    void SetSuspended(bool suspended);

  private:
    class Callback;

    // What the sensor callback needs, copied from the config.
    struct Params {
        int32_t stick = 19;
        float scaleX = 0;  // stick units per rad/s
        float scaleY = 0;
        bool invertY = false;
        float deadzone = 0;  // rad/s
    };

    void SetParams(const GyroConfig& config);
    ndk::ScopedAStatus StartLocked();
    void StopLocked();
    // Connects to the sensor service and finds the sensors; false if there is
    // no gyroscope. Called with the thread stopped, or on the thread.
    bool ConnectSensorsLocked();
    bool EnableSensors();
    void DisableSensors();

    // Control thread.
    void Run(GyroConfig config);
    void SetActive(bool active);

    // Sensor events, on binder threads.
    void OnEvent(const ::aidl::android::hardware::sensors::Event& event);
    // Under dataMutex_.
    void WriteOffsetLocked(const std::array<int16_t, 4>& offset);

    const std::string gamepadDir_;

    std::mutex mutex_;  // serialises Set and SetSuspended
    GyroConfig config_;
    bool suspended_ = false;
    std::thread thread_;
    ::android::base::unique_fd stopFd_;

    // Sensor service objects; used by the thread while it runs, else under mutex_.
    std::shared_ptr<::aidl::android::frameworks::sensorservice::ISensorManager> manager_;
    std::shared_ptr<::aidl::android::frameworks::sensorservice::IEventQueue> queue_;
    std::shared_ptr<Callback> callback_;
    int32_t gyroHandle_ = -1;
    int32_t gyroPeriodUs_ = 0;
    int32_t accelHandle_ = -1;  // -1: no accelerometer
    int32_t accelPeriodUs_ = 0;
    bool sensorsOn_ = false;

    // Under dataMutex_: shared with the sensor callback.
    std::mutex dataMutex_;
    Params params_;
    bool active_ = false;
    // Yaw about gravity; without an accelerometer, about the device's Z axis.
    bool useGravity_ = false;
    bool haveGravity_ = false;
    float gravity_[3] = {};
    ::android::base::unique_fd offsetFd_;
    std::array<int16_t, 4> sent_ = {};
    bool sentValid_ = false;
    bool writeFailed_ = false;
};

}  // namespace aidl::vendor::ayn::hardware::handheld
