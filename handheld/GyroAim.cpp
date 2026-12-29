/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#include "GyroAim.h"

#include <aidl/android/frameworks/sensorservice/BnEventQueueCallback.h>
#include <aidl/android/hardware/sensors/SensorInfo.h>
#include <aidl/android/hardware/sensors/SensorType.h>
#include <android-base/logging.h>
#include <android-base/strings.h>
#include <android/binder_ibinder_platform.h>
#include <android/binder_manager.h>
#include <android/binder_status.h>
#include <fcntl.h>
#include <linux/input.h>
#include <poll.h>
#include <sched.h>
#include <sys/eventfd.h>
#include <sys/ioctl.h>
#include <unistd.h>

#include <algorithm>
#include <cerrno>
#include <cmath>
#include <cstring>
#include <string>
#include <utility>

#include "InputDevices.h"
#include "Status.h"

namespace aidl::vendor::ayn::hardware::handheld {

namespace {

using ::aidl::android::frameworks::sensorservice::BnEventQueueCallback;
using ::aidl::android::frameworks::sensorservice::ISensorManager;
using ::aidl::android::hardware::sensors::Event;
using ::aidl::android::hardware::sensors::SensorInfo;
using ::aidl::android::hardware::sensors::SensorType;
using ::android::base::unique_fd;

// kernel/ayn/common-modules/thor-gamepad.c; the ABI is in GAMEPAD.md.
constexpr char kOffsetDevice[] = "/dev/thor-gamepad-offset";
constexpr char kNodeState[] = "state";

// 200 Hz is the framework's cap without HIGH_SAMPLING_RATE_SENSORS, and
// plenty for a stick the gamepad reports at up to 500 Hz.
constexpr int32_t kGyroPeriodUs = 5000;
// The accelerometer only gives gravity.
constexpr int32_t kAccelPeriodUs = 20000;

// Ignore mask bits of the sticks.
constexpr int32_t kLeftStick = 18;
constexpr int32_t kRightStick = 19;

// How often to look for the gamepad while it is away: a new layout may replace
// it, and its new node takes ueventd a moment.
constexpr int kPadRetryMs = 200;

constexpr float kStickMax = 32767.0f;
// The rotation that moves the stick fully at sensitivity 1; sensitivity s
// divides it: 2 rad/s (115 degrees a second) at the default 5, 1 rad/s at 10.
constexpr float kFullScaleRate = 10.0f;
constexpr int32_t kMinSensitivity = 1;
constexpr int32_t kMaxSensitivity = 10;
// Rotation ignored, in rad/s, per GyroConfig::DEADZONE_*. Hand tremor is
// about 0.01 to 0.03 rad/s. It is subtracted, so the output starts from 0.
constexpr float kDeadzones[] = {0.03f, 0.06f, 0.12f};
// Player space yaw (from GyroWiki): the yaw about gravity may exceed the
// device's own yaw rate by this much, which keeps it right while tilted.
constexpr float kYawRelax = 1.41f;
// Gravity follows the accelerometer with this weight per sample (50 Hz:
// about 0.2 s), so that shaking barely moves it.
constexpr float kGravityAlpha = 0.1f;
// Below this (m/s^2) the accelerometer says nothing about up (free fall).
constexpr float kMinGravity = 1.0f;

// Triggers count as held past half travel, and until under three eighths.
constexpr int32_t kTriggerPress = 16384;
constexpr int32_t kTriggerRelease = 12288;

// The buttons that can hold the gyro on, by ignore mask bit, and their
// events on the gamepad (the same codes in every layout, but see OnPad).
struct HoldInput {
    int32_t bit;
    uint16_t type;
    uint16_t code;
};

constexpr HoldInput kHoldInputs[] = {
        {8, EV_KEY, BTN_TL},       {9, EV_KEY, BTN_TR},  {12, EV_KEY, BTN_THUMBL},
        {13, EV_KEY, BTN_THUMBR},  {16, EV_ABS, ABS_Z},  {17, EV_ABS, ABS_RZ},
};

const HoldInput* FindHoldInput(int32_t bit) {
    for (const auto& input : kHoldInputs) {
        if (input.bit == bit) return &input;
    }
    return nullptr;
}

// With the switch layout the gamepad has no trigger axes, only their buttons.
HoldInput OnPad(int fd, const HoldInput& hold) {
    if (hold.type != EV_ABS) return hold;
    uint8_t axes[ABS_MAX / 8 + 1] = {};
    if (ioctl(fd, EVIOCGBIT(EV_ABS, sizeof(axes)), axes) < 0) return hold;
    if (axes[hold.code / 8] & (1u << (hold.code % 8))) return hold;
    const uint16_t button = hold.code == ABS_Z ? BTN_TL2 : BTN_TR2;
    return {hold.bit, EV_KEY, button};
}

// Only the hold input wakes the reader: the gamepad reports up to 500 times a
// second, and evdev drops reports left empty by the mask.
void MaskPad(int fd, const HoldInput& hold) {
    uint8_t keys[KEY_MAX / 8 + 1] = {};
    uint8_t axes[ABS_MAX / 8 + 1] = {};
    uint8_t* bits = hold.type == EV_KEY ? keys : axes;
    bits[hold.code / 8] |= static_cast<uint8_t>(1u << (hold.code % 8));
    input_mask mask = {};
    mask.type = EV_KEY;
    mask.codes_size = sizeof(keys);
    mask.codes_ptr = reinterpret_cast<uintptr_t>(keys);
    if (ioctl(fd, EVIOCSMASK, &mask) < 0) PLOG(WARNING) << "Failed to mask the gamepad's keys";
    mask.type = EV_ABS;
    mask.codes_size = sizeof(axes);
    mask.codes_ptr = reinterpret_cast<uintptr_t>(axes);
    if (ioctl(fd, EVIOCSMASK, &mask) < 0) PLOG(WARNING) << "Failed to mask the gamepad's axes";
}

bool TriggerHeld(int32_t value, bool wasHeld) {
    return value > (wasHeld ? kTriggerRelease : kTriggerPress);
}

// The hold input's state, read from the device.
bool ReadHeld(int fd, const HoldInput& hold, bool wasHeld) {
    if (hold.type == EV_KEY) return KeyDown(fd, hold.code);
    return TriggerHeld(AbsValue(fd, hold.code), wasHeld);
}

// Reads the driver's state node, which also arms poll() for its next change.
// Without the node there is nothing to wait for: the MCU counts as running.
bool ReadRunning(int fd) {
    if (fd < 0) return true;
    char text[32] = {};
    ssize_t n = TEMP_FAILURE_RETRY(pread(fd, text, sizeof(text) - 1, 0));
    if (n <= 0) return false;
    return ::android::base::Trim(std::string(text, n)) == "running";
}

// A rate past the dead zone, which is subtracted.
float PastDeadzone(float rate, float deadzone) {
    const float past = std::fabs(rate) - deadzone;
    return past > 0 ? std::copysign(past, rate) : 0.0f;
}

int16_t StickValue(float value) {
    return static_cast<int16_t>(std::lround(std::clamp(value, -kStickMax, kStickMax)));
}

}  // namespace

// Receives the sensor events. The service holds it as long as its queue, so it
// outlives a GyroAim only by Detach().
class GyroAim::Callback : public BnEventQueueCallback {
  public:
    explicit Callback(GyroAim* owner) : owner_(owner) {}

    ndk::ScopedAStatus onEvent(const Event& event) override {
        std::lock_guard<std::mutex> lock(mutex_);
        if (owner_ != nullptr) owner_->OnEvent(event);
        return ndk::ScopedAStatus::ok();
    }

    void Detach() {
        std::lock_guard<std::mutex> lock(mutex_);
        owner_ = nullptr;
    }

  private:
    std::mutex mutex_;
    GyroAim* owner_;
};

GyroAim::GyroAim(std::string gamepadDir) : gamepadDir_(std::move(gamepadDir)) {}

GyroAim::~GyroAim() {
    std::lock_guard<std::mutex> lock(mutex_);
    StopLocked();
    if (callback_) callback_->Detach();
}

const char* GyroAim::Check(const GyroConfig& config) {
    if (config.mode < GyroConfig::MODE_OFF || config.mode > GyroConfig::MODE_ALWAYS) {
        return "Bad gyro mode";
    }
    if (FindHoldInput(config.button) == nullptr) return "Bad gyro button";
    if (config.stick != kLeftStick && config.stick != kRightStick) return "Bad gyro stick";
    auto bad = [](int32_t sensitivity) {
        return sensitivity < kMinSensitivity || sensitivity > kMaxSensitivity;
    };
    if (bad(config.sensitivityX) || bad(config.sensitivityY)) return "Bad gyro sensitivity";
    if (config.deadzone < GyroConfig::DEADZONE_SMALL ||
        config.deadzone > GyroConfig::DEADZONE_LARGE) {
        return "Bad gyro dead zone";
    }
    return nullptr;
}

ndk::ScopedAStatus GyroAim::Set(const GyroConfig& config) {
    std::lock_guard<std::mutex> lock(mutex_);
    // The sensitivities, the stick and the dead zone apply at once; the mode
    // and the button need the thread started again.
    const bool restart = config.mode != config_.mode || config.button != config_.button;
    config_ = config;
    SetParams(config);
    if (!restart && thread_.joinable()) return ndk::ScopedAStatus::ok();

    StopLocked();
    if (config_.mode == GyroConfig::MODE_OFF || suspended_) return ndk::ScopedAStatus::ok();
    auto status = StartLocked();
    if (!status.isOk()) config_.mode = GyroConfig::MODE_OFF;
    return status;
}

void GyroAim::SetSuspended(bool suspended) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (suspended == suspended_) return;
    suspended_ = suspended;
    StopLocked();
    if (suspended || config_.mode == GyroConfig::MODE_OFF) return;
    auto status = StartLocked();
    if (!status.isOk()) {
        LOG(ERROR) << "Gyro aiming did not resume: " << status.getDescription();
        config_.mode = GyroConfig::MODE_OFF;
    }
}

void GyroAim::SetParams(const GyroConfig& config) {
    std::lock_guard<std::mutex> lock(dataMutex_);
    params_.stick = config.stick;
    params_.scaleX = kStickMax * static_cast<float>(config.sensitivityX) / kFullScaleRate;
    params_.scaleY = kStickMax * static_cast<float>(config.sensitivityY) / kFullScaleRate;
    params_.invertY = config.invertY;
    params_.deadzone = kDeadzones[std::clamp(config.deadzone, 0, 2)];
}

ndk::ScopedAStatus GyroAim::StartLocked() {
    if (!ConnectSensorsLocked()) return Unsupported("No gyroscope");

    unique_fd fd(TEMP_FAILURE_RETRY(open(kOffsetDevice, O_WRONLY | O_CLOEXEC)));
    if (!fd.ok()) {
        const int err = errno;
        LOG(ERROR) << "Failed to open " << kOffsetDevice << ": " << strerror(err);
        if (err == ENOENT || err == ENODEV) return Unsupported("No stick offset device");
        return IllegalState("Failed to open the stick offset device");
    }
    stopFd_.reset(eventfd(0, EFD_CLOEXEC | EFD_NONBLOCK));
    if (!stopFd_.ok()) {
        PLOG(ERROR) << "eventfd";
        return IllegalState("Failed to start gyro aiming");
    }
    {
        std::lock_guard<std::mutex> lock(dataMutex_);
        offsetFd_ = std::move(fd);
        active_ = false;
        sentValid_ = false;
        writeFailed_ = false;
    }
    thread_ = std::thread([this, config = config_] { Run(config); });
    LOG(INFO) << "Gyro aiming on: mode " << config_.mode << ", button " << config_.button
              << ", stick " << config_.stick;
    return ndk::ScopedAStatus::ok();
}

void GyroAim::StopLocked() {
    if (!thread_.joinable()) return;
    const uint64_t one = 1;
    if (TEMP_FAILURE_RETRY(write(stopFd_.get(), &one, sizeof(one))) < 0) {
        PLOG(FATAL) << "Failed to stop the gyro aiming thread";
    }
    thread_.join();
    stopFd_.reset();
    {
        // Closing the device also puts the driver's offsets back to 0.
        std::lock_guard<std::mutex> lock(dataMutex_);
        active_ = false;
        offsetFd_.reset();
    }
    LOG(INFO) << "Gyro aiming off";
}

bool GyroAim::ConnectSensorsLocked() {
    if (queue_) return true;
    if (!manager_) {
        const std::string name = std::string(ISensorManager::descriptor) + "/default";
        manager_ = ISensorManager::fromBinder(
                ndk::SpAIBinder(AServiceManager_waitForService(name.c_str())));
        if (!manager_) {
            LOG(ERROR) << "No " << name;
            return false;
        }
    }
    SensorInfo gyro;
    if (!manager_->getDefaultSensor(SensorType::GYROSCOPE, &gyro).isOk()) {
        LOG(ERROR) << "No gyroscope";
        manager_.reset();
        return false;
    }
    gyroHandle_ = gyro.sensorHandle;
    gyroPeriodUs_ = std::max(kGyroPeriodUs, gyro.minDelayUs);
    SensorInfo accel;
    if (manager_->getDefaultSensor(SensorType::ACCELEROMETER, &accel).isOk()) {
        accelHandle_ = accel.sensorHandle;
        accelPeriodUs_ = std::max(kAccelPeriodUs, accel.minDelayUs);
    } else {
        LOG(WARNING) << "No accelerometer: gyro yaw is about the device's Z axis";
        accelHandle_ = -1;
    }
    if (!callback_) {
        callback_ = ndk::SharedRefBase::make<Callback>(this);
        // As libsensorndkbridge does: the binder thread that gets the events
        // runs at this priority, so aiming doesn't lag behind other work.
        AIBinder_setMinSchedulerPolicy(callback_->asBinder().get(), SCHED_FIFO, 98);
    }
    auto status = manager_->createEventQueue(callback_, &queue_);
    if (!status.isOk() || !queue_) {
        LOG(ERROR) << "Failed to create a sensor event queue: " << status.getDescription();
        queue_.reset();
        manager_.reset();
        return false;
    }
    return true;
}

bool GyroAim::EnableSensors() {
    // A second try after the sensor service (system_server) restarted.
    for (int attempt = 0; attempt < 2; attempt++) {
        if (!ConnectSensorsLocked()) return false;
        auto status = queue_->enableSensor(gyroHandle_, gyroPeriodUs_, 0);
        if (status.isOk()) {
            bool gravity = false;
            if (accelHandle_ >= 0) {
                status = queue_->enableSensor(accelHandle_, accelPeriodUs_, 0);
                gravity = status.isOk();
                if (!gravity) {
                    LOG(WARNING) << "Failed to enable the accelerometer: "
                                 << status.getDescription();
                }
            }
            sensorsOn_ = true;
            std::lock_guard<std::mutex> lock(dataMutex_);
            active_ = true;
            haveGravity_ = false;
            useGravity_ = gravity;
            return true;
        }
        LOG(ERROR) << "Failed to enable the gyroscope: " << status.getDescription();
        if (status.getStatus() != STATUS_DEAD_OBJECT) return false;
        queue_.reset();
        manager_.reset();
    }
    return false;
}

void GyroAim::DisableSensors() {
    if (!sensorsOn_) return;
    sensorsOn_ = false;
    if (!queue_) return;
    auto status = queue_->disableSensor(gyroHandle_);
    if (status.getStatus() == STATUS_DEAD_OBJECT) {
        queue_.reset();
        manager_.reset();
        return;
    }
    if (accelHandle_ >= 0) queue_->disableSensor(accelHandle_);
}

void GyroAim::Run(GyroConfig config) {
    const HoldInput* hold =
            config.mode == GyroConfig::MODE_HOLD ? FindHoldInput(config.button) : nullptr;
    unique_fd stateFd(
            TEMP_FAILURE_RETRY(open((gamepadDir_ + kNodeState).c_str(), O_RDONLY | O_CLOEXEC)));
    if (!stateFd.ok()) PLOG(WARNING) << "Failed to open the gamepad state";
    unique_fd padFd;
    HoldInput input = {};
    bool running = ReadRunning(stateFd.get());
    bool held = false;
    bool dropped = false;

    auto openPad = [&] {
        padFd = OpenInputDevice("", kGamepadPhys);
        if (!padFd.ok()) {
            held = false;
            return;
        }
        input = OnPad(padFd.get(), *hold);
        MaskPad(padFd.get(), input);
        held = ReadHeld(padFd.get(), input, false);
        dropped = false;
    };
    if (hold != nullptr && running) openPad();
    SetActive(running && (hold == nullptr || held));

    std::array<input_event, 32> buffer;
    while (true) {
        pollfd fds[] = {
                {.fd = stopFd_.get(), .events = POLLIN},
                // sysfs_notify() wakes it with POLLERR | POLLPRI.
                {.fd = stateFd.get(), .events = POLLPRI},
                // Ignored while it is -1.
                {.fd = padFd.get(), .events = POLLIN},
        };
        const bool padMissing = hold != nullptr && running && !padFd.ok();
        if (poll(fds, 3, padMissing ? kPadRetryMs : -1) < 0) {
            if (errno == EINTR) continue;
            PLOG(ERROR) << "Gyro aiming poll";
            break;
        }
        if (fds[0].revents != 0) break;
        if (fds[1].revents != 0) running = ReadRunning(stateFd.get());
        if (fds[2].revents & (POLLERR | POLLHUP | POLLNVAL)) {
            padFd.reset();
            held = false;
        } else if (fds[2].revents & POLLIN) {
            ssize_t n = read(padFd.get(), buffer.data(), sizeof(buffer));
            for (ssize_t i = 0; i < n / static_cast<ssize_t>(sizeof(input_event)); i++) {
                const input_event& event = buffer[i];
                if (event.type == EV_SYN) {
                    if (event.code == SYN_DROPPED) {
                        dropped = true;
                    } else if (event.code == SYN_REPORT && dropped) {
                        held = ReadHeld(padFd.get(), input, held);
                        dropped = false;
                    }
                } else if (!dropped && event.type == input.type && event.code == input.code) {
                    held = input.type == EV_KEY ? event.value != 0
                                                : TriggerHeld(event.value, held);
                }
            }
        }
        // The gamepad comes back when the MCU starts again or the layout has changed.
        if (hold != nullptr && running && !padFd.ok()) openPad();
        SetActive(running && (hold == nullptr || held));
    }
    SetActive(false);
}

void GyroAim::SetActive(bool active) {
    if (active == sensorsOn_) return;
    if (active) {
        // On failure it is tried again at the next change of the inputs.
        EnableSensors();
        return;
    }
    {
        std::lock_guard<std::mutex> lock(dataMutex_);
        active_ = false;
        WriteOffsetLocked({});
    }
    DisableSensors();
}

void GyroAim::OnEvent(const Event& event) {
    if (event.payload.getTag() != Event::EventPayload::vec3) return;
    const auto& v = event.payload.get<Event::EventPayload::vec3>();
    std::lock_guard<std::mutex> lock(dataMutex_);
    if (!active_) return;

    if (event.sensorType == SensorType::ACCELEROMETER) {
        const float sample[3] = {v.x, v.y, v.z};
        for (int i = 0; i < 3; i++) {
            gravity_[i] = haveGravity_ ? gravity_[i] + (sample[i] - gravity_[i]) * kGravityAlpha
                                       : sample[i];
        }
        haveGravity_ = true;
        return;
    }
    if (event.sensorType != SensorType::GYROSCOPE) return;

    // Android's axes: X to the right, Y up along the screen, Z out of it. At
    // rest the accelerometer reads +g upwards. Rates are counter-clockwise.
    float yaw;
    if (useGravity_) {
        if (!haveGravity_) return;
        const float norm = std::sqrt(gravity_[0] * gravity_[0] + gravity_[1] * gravity_[1] +
                                     gravity_[2] * gravity_[2]);
        if (norm < kMinGravity) return;
        const float world = (v.y * gravity_[1] + v.z * gravity_[2]) / norm;
        const float local = std::hypot(v.y, v.z);
        yaw = std::copysign(std::min(std::fabs(world) * kYawRelax, local), world);
    } else {
        yaw = v.z;
    }
    const Params& p = params_;
    // Turning left (a positive yaw) moves the stick left; tilting the top
    // towards the player (a positive pitch) aims up, which is negative Y.
    const float x = -PastDeadzone(yaw, p.deadzone) * p.scaleX;
    float y = -PastDeadzone(v.x, p.deadzone) * p.scaleY;
    if (p.invertY) y = -y;

    std::array<int16_t, 4> offset = {};
    const size_t axis = p.stick == kLeftStick ? 0 : 2;
    offset[axis] = StickValue(x);
    offset[axis + 1] = StickValue(y);
    WriteOffsetLocked(offset);
}

void GyroAim::WriteOffsetLocked(const std::array<int16_t, 4>& offset) {
    if (!offsetFd_.ok() || (sentValid_ && offset == sent_)) return;
    // Four little-endian s16: left X, left Y, right X, right Y.
    uint8_t data[8];
    for (size_t i = 0; i < offset.size(); i++) {
        const auto value = static_cast<uint16_t>(offset[i]);
        data[2 * i] = static_cast<uint8_t>(value & 0xff);
        data[2 * i + 1] = static_cast<uint8_t>(value >> 8);
    }
    if (TEMP_FAILURE_RETRY(write(offsetFd_.get(), data, sizeof(data))) ==
        static_cast<ssize_t>(sizeof(data))) {
        sent_ = offset;
        sentValid_ = true;
        writeFailed_ = false;
        return;
    }
    // EAGAIN: the MCU is off. Sent again with the next sample.
    sentValid_ = false;
    if (errno != EAGAIN && !writeFailed_) {
        PLOG(ERROR) << "Failed to write " << kOffsetDevice;
        writeFailed_ = true;
    }
}

}  // namespace aidl::vendor::ayn::hardware::handheld
