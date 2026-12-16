/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#include "TouchMapper.h"

#include <android-base/logging.h>
#include <android-base/stringprintf.h>
#include <fcntl.h>
#include <linux/uinput.h>
#include <poll.h>
#include <sys/eventfd.h>
#include <sys/ioctl.h>
#include <unistd.h>

#include <algorithm>
#include <cerrno>
#include <cmath>
#include <cstring>
#include <utility>

#include "InputDevices.h"
#include "Status.h"
#include "Sysfs.h"

namespace aidl::vendor::ayn::hardware::handheld {

namespace {

using ::android::base::unique_fd;
using namespace std::chrono_literals;

// hardware/ayn/configs/idc/thor-touch-mapper.idc binds it to the top display.
constexpr char kTouchName[] = "thor-touch-mapper";
constexpr char kUinputPath[] = "/dev/uinput";

constexpr size_t kMaxControls = 10;
constexpr int32_t kInputCount = 20;

// Bit indices of IGamepad's ignore mask.
constexpr int32_t kUp = 0;
constexpr int32_t kDown = 1;
constexpr int32_t kLeft = 2;
constexpr int32_t kRight = 3;
constexpr int32_t kLeftTrigger = 16;
constexpr int32_t kRightTrigger = 17;
constexpr int32_t kLeftStick = 18;
constexpr int32_t kRightStick = 19;

// The mapper device's key codes, which don't follow the gamepad layout.
constexpr std::pair<uint16_t, int32_t> kKeyBits[] = {
        {BTN_WEST, 4},     {BTN_NORTH, 5},  {BTN_EAST, 6},    {BTN_SOUTH, 7},
        {BTN_TL, 8},       {BTN_TR, 9},     {BTN_SELECT, 10}, {BTN_START, 11},
        {BTN_THUMBL, 12},  {BTN_THUMBR, 13}, {KEY_HOME, 14},  {KEY_BACK, 15},
};

// The driver's ranges: sticks -32767..32767, triggers 0..32767.
constexpr float kStickMax = 32767.0f;
constexpr int32_t kTriggerHalf = 16384;
// Fraction of full deflection under which a stick is at its centre.
constexpr float kStickDeadzone = 0.1f;

// LOOK fingers move by deflection * radius / kLookSteps per step, one step
// per kLookPeriod while the stick is off its centre. The gamepad reports only
// on change, so a fixed rate keeps a held stick turning.
constexpr float kLookSteps = 16.0f;
constexpr auto kLookPeriod = 16ms;

int32_t KeyBit(uint16_t code) {
    for (const auto& [key, bit] : kKeyBits) {
        if (key == code) return bit;
    }
    return -1;
}

bool Ioctl(int fd, unsigned request, int value) {
    return ioctl(fd, request, value) == 0;
}

void Drain(int fd) {
    input_event buffer[64];
    while (TEMP_FAILURE_RETRY(read(fd, buffer, sizeof(buffer))) > 0) {
    }
}

}  // namespace

TouchMapper::TouchMapper(std::string maskNode) : maskNode_(std::move(maskNode)) {}

TouchMapper::~TouchMapper() {
    std::lock_guard<std::mutex> lock(mutex_);
    StopLocked();
}

ndk::ScopedAStatus TouchMapper::Set(const TouchMapping& mapping) {
    std::lock_guard<std::mutex> lock(mutex_);
    everSet_ = true;

    if (mapping.width == 0 || mapping.controls.empty()) {
        mapping_.reset();
        StopLocked();
        return ndk::ScopedAStatus::ok();
    }
    if (mapping.width < 0 || mapping.height <= 0) {
        return IllegalArgument(::android::base::StringPrintf("Bad display size %dx%d",
                                                             mapping.width, mapping.height));
    }
    if (mapping.controls.size() > kMaxControls) return IllegalArgument("More than 10 controls");
    uint32_t mask = 0;
    for (const auto& control : mapping.controls) {
        if (control.input < 0 || control.input >= kInputCount) {
            return IllegalArgument("Bad input " + std::to_string(control.input));
        }
        const uint32_t bit = 1u << control.input;
        if (mask & bit) return IllegalArgument("Input used twice: " + std::to_string(control.input));
        mask |= bit;
        switch (control.type) {
            case TouchControl::TYPE_TAP:
                break;
            case TouchControl::TYPE_JOYSTICK:
            case TouchControl::TYPE_LOOK:
                if (control.input != kLeftStick && control.input != kRightStick) {
                    return IllegalArgument("Not a stick: " + std::to_string(control.input));
                }
                if (control.radius <= 0) return IllegalArgument("A stick control needs a radius");
                break;
            default:
                return IllegalArgument("Bad control type " + std::to_string(control.type));
        }
    }
    if (!NodeExists(maskNode_)) return Unsupported("No gamepad driver");

    if (paused_) {
        // Mouse mode has the inputs: the mapping starts when it ends.
        mapping_ = mapping;
        LOG(INFO) << "Touch mapping set; it starts when mouse mode ends";
        return ndk::ScopedAStatus::ok();
    }
    auto status = StartLocked(mapping, mask);
    if (status.isOk()) {
        mapping_ = mapping;
    } else {
        mapping_.reset();
    }
    return status;
}

void TouchMapper::SetPaused(bool paused) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (paused == paused_) return;
    paused_ = paused;
    if (paused) {
        if (mapping_) LOG(INFO) << "Touch mapping paused";
        StopLocked();
        return;
    }
    if (!mapping_) return;
    uint32_t mask = 0;
    for (const auto& control : mapping_->controls) mask |= 1u << control.input;
    auto status = StartLocked(*mapping_, mask);
    if (!status.isOk()) {
        LOG(ERROR) << "Touch mapping did not resume: " << status.getDescription();
        mapping_.reset();
    }
}

ndk::ScopedAStatus TouchMapper::StartLocked(const TouchMapping& mapping, uint32_t mask) {
    StopThreadLocked();
    LiftAll();

    if (!mapperFd_.ok()) {
        mapperFd_ = OpenInputDevice(kMapperName);
        if (!mapperFd_.ok()) {
            StopLocked();
            return IllegalState("No thor-gamepad-mapper input device");
        }
    }
    if (!touchFd_.ok() || width_ != mapping.width || height_ != mapping.height) {
        DestroyTouchscreenLocked();
        if (!CreateTouchscreenLocked(mapping.width, mapping.height)) {
            StopLocked();
            return IllegalState("Failed to create the touchscreen");
        }
    }
    // The driver reports the newly hidden inputs released on the gamepad and
    // the state of all of them on the mapper device.
    if (int err = WriteNode(maskNode_, ::android::base::StringPrintf("0x%x", mask)); err != 0) {
        LOG(ERROR) << "Failed to write " << maskNode_ << ": " << strerror(err);
        StopLocked();
        return IllegalState("Failed to write map_mask");
    }
    maskSet_ = true;

    stopFd_.reset(eventfd(0, EFD_CLOEXEC | EFD_NONBLOCK));
    if (!stopFd_.ok()) {
        PLOG(ERROR) << "eventfd";
        StopLocked();
        return IllegalState("Failed to start the touch mapper");
    }

    controls_ = mapping.controls;
    Drain(mapperFd_.get());
    Snapshot();
    Frame(false);  // inputs held already
    thread_ = std::thread([this] { Run(); });
    LOG(INFO) << "Touch mapping " << mapping.width << "x" << mapping.height << ", "
              << controls_.size() << " controls, mask "
              << ::android::base::StringPrintf("0x%x", mask);
    return ndk::ScopedAStatus::ok();
}

void TouchMapper::ResetMask() {
    std::lock_guard<std::mutex> lock(mutex_);
    if (everSet_ || paused_ || !NodeExists(maskNode_)) return;
    WriteNodeLogged(maskNode_, "0");
}

void TouchMapper::StopLocked() {
    const bool wasMapping = maskSet_ || thread_.joinable();
    StopThreadLocked();
    LiftAll();
    if (maskSet_) {
        WriteNodeLogged(maskNode_, "0");
        maskSet_ = false;
    }
    mapperFd_.reset();
    DestroyTouchscreenLocked();
    controls_.clear();
    if (wasMapping) LOG(INFO) << "Touch mapping stopped";
}

void TouchMapper::StopThreadLocked() {
    if (thread_.joinable()) {
        const uint64_t one = 1;
        if (TEMP_FAILURE_RETRY(write(stopFd_.get(), &one, sizeof(one))) < 0) {
            PLOG(FATAL) << "Failed to stop the touch mapper thread";
        }
        thread_.join();
    }
    stopFd_.reset();
}

bool TouchMapper::CreateTouchscreenLocked(int32_t width, int32_t height) {
    unique_fd fd(TEMP_FAILURE_RETRY(open(kUinputPath, O_WRONLY | O_NONBLOCK | O_CLOEXEC)));
    if (!fd.ok()) {
        PLOG(ERROR) << "Failed to open " << kUinputPath;
        return false;
    }
    auto abs = [&](uint16_t code, int32_t maximum) {
        uinput_abs_setup setup = {};
        setup.code = code;
        setup.absinfo.minimum = 0;
        setup.absinfo.maximum = maximum;
        return Ioctl(fd.get(), UI_SET_ABSBIT, code) && ioctl(fd.get(), UI_ABS_SETUP, &setup) == 0;
    };
    uinput_setup device = {};
    device.id.bustype = BUS_VIRTUAL;
    strlcpy(device.name, kTouchName, sizeof(device.name));

    const bool ok = Ioctl(fd.get(), UI_SET_EVBIT, EV_SYN) && Ioctl(fd.get(), UI_SET_EVBIT, EV_KEY) &&
                    Ioctl(fd.get(), UI_SET_EVBIT, EV_ABS) &&
                    Ioctl(fd.get(), UI_SET_KEYBIT, BTN_TOUCH) &&
                    Ioctl(fd.get(), UI_SET_PROPBIT, INPUT_PROP_DIRECT) &&
                    abs(ABS_MT_SLOT, kMaxControls - 1) && abs(ABS_MT_TRACKING_ID, 0xffff) &&
                    abs(ABS_MT_POSITION_X, width - 1) && abs(ABS_MT_POSITION_Y, height - 1) &&
                    ioctl(fd.get(), UI_DEV_SETUP, &device) == 0 &&
                    ioctl(fd.get(), UI_DEV_CREATE) == 0;
    if (!ok) {
        PLOG(ERROR) << "Failed to create the uinput touchscreen";
        return false;
    }
    touchFd_ = std::move(fd);
    width_ = width;
    height_ = height;
    fingers_ = {};
    slot_ = -1;
    touching_ = false;
    writeFailed_ = false;
    return true;
}

void TouchMapper::DestroyTouchscreenLocked() {
    if (!touchFd_.ok()) return;
    ioctl(touchFd_.get(), UI_DEV_DESTROY);
    touchFd_.reset();
    width_ = 0;
    height_ = 0;
    fingers_ = {};
    touching_ = false;
}

void TouchMapper::Run() {
    std::array<input_event, 64> buffer;
    pollfd fds[] = {
            {.fd = mapperFd_.get(), .events = POLLIN},
            {.fd = stopFd_.get(), .events = POLLIN},
    };
    bool failed = false;
    while (true) {
        int timeout = -1;
        if (LookDown()) {
            auto left = std::chrono::ceil<std::chrono::milliseconds>(
                    nextTick_ - std::chrono::steady_clock::now());
            timeout = static_cast<int>(std::max<int64_t>(0, left.count()));
        }
        if (poll(fds, 2, timeout) < 0) {
            if (errno == EINTR) continue;
            PLOG(ERROR) << "Touch mapper poll";
            failed = true;
            break;
        }
        if (fds[1].revents != 0) break;
        if (fds[0].revents & (POLLERR | POLLHUP | POLLNVAL)) {
            LOG(ERROR) << "The thor-gamepad-mapper device went away";
            failed = true;
            break;
        }
        if (fds[0].revents & POLLIN) {
            ssize_t n = read(mapperFd_.get(), buffer.data(), sizeof(buffer));
            if (n < 0 && errno != EAGAIN && errno != EINTR) {
                PLOG(ERROR) << "Failed to read thor-gamepad-mapper";
                failed = true;
                break;
            }
            for (ssize_t i = 0; i < n / static_cast<ssize_t>(sizeof(input_event)); i++) {
                HandleEvent(buffer[i]);
            }
        }
        if (LookDown()) {
            const auto now = std::chrono::steady_clock::now();
            if (now >= nextTick_) {
                nextTick_ += kLookPeriod;
                if (nextTick_ <= now) nextTick_ = now + kLookPeriod;
                Frame(true);
            }
        }
    }
    if (failed) {
        // Give the gamepad its inputs back; Set or a stop cleans up the rest.
        LiftAll();
        mapperFd_.reset();
        if (maskSet_) {
            WriteNodeLogged(maskNode_, "0");
            maskSet_ = false;
        }
    }
}

void TouchMapper::HandleEvent(const input_event& event) {
    if (event.type == EV_SYN) {
        if (event.code == SYN_DROPPED) {
            // Ignore the rest of the report and read the state at its end.
            dropped_ = true;
        } else if (event.code == SYN_REPORT) {
            if (dropped_) Snapshot();
            Frame(false);
        }
        return;
    }
    if (dropped_) return;
    if (event.type == EV_KEY) {
        const int32_t bit = KeyBit(event.code);
        if (bit < 0) return;
        if (event.value) {
            pad_.buttons |= 1u << bit;
        } else {
            pad_.buttons &= ~(1u << bit);
        }
    } else if (event.type == EV_ABS) {
        switch (event.code) {
            case ABS_HAT0X: pad_.hatX = event.value; break;
            case ABS_HAT0Y: pad_.hatY = event.value; break;
            case ABS_Z: pad_.lt = event.value; break;
            case ABS_RZ: pad_.rt = event.value; break;
            case ABS_X: pad_.stick[0] = event.value; break;
            case ABS_Y: pad_.stick[1] = event.value; break;
            case ABS_RX: pad_.stick[2] = event.value; break;
            case ABS_RY: pad_.stick[3] = event.value; break;
        }
    }
}

void TouchMapper::Snapshot() {
    const int fd = mapperFd_.get();
    dropped_ = false;
    pad_ = {};
    uint8_t keys[KEY_MAX / 8 + 1] = {};
    if (ioctl(fd, EVIOCGKEY(sizeof(keys)), keys) >= 0) {
        for (const auto& [code, bit] : kKeyBits) {
            if (keys[code / 8] & (1u << (code % 8))) pad_.buttons |= 1u << bit;
        }
    }
    auto value = [fd](uint16_t code) {
        input_absinfo info = {};
        return ioctl(fd, EVIOCGABS(code), &info) == 0 ? info.value : 0;
    };
    pad_.hatX = value(ABS_HAT0X);
    pad_.hatY = value(ABS_HAT0Y);
    pad_.lt = value(ABS_Z);
    pad_.rt = value(ABS_RZ);
    pad_.stick[0] = value(ABS_X);
    pad_.stick[1] = value(ABS_Y);
    pad_.stick[2] = value(ABS_RX);
    pad_.stick[3] = value(ABS_RY);
}

void TouchMapper::Frame(bool tick) {
    const bool lookWasDown = LookDown();
    // A second pass completes what takes two reports: a stick finger goes
    // down at the centre before it moves out, and a LOOK finger lifts before
    // it goes down again at the centre.
    for (int pass = 0; pass < 2; pass++) {
        const bool again = Pass(tick && pass == 0);
        Flush();
        if (!again) break;
    }
    if (!lookWasDown && LookDown()) nextTick_ = std::chrono::steady_clock::now() + kLookPeriod;
}

bool TouchMapper::Pass(bool tick) {
    bool again = false;
    for (size_t i = 0; i < controls_.size(); i++) {
        const TouchControl& control = controls_[i];
        const Finger& finger = fingers_[i];
        const float cx = static_cast<float>(control.x);
        const float cy = static_cast<float>(control.y);
        const float radius = static_cast<float>(control.radius);
        float dx = 0, dy = 0;
        switch (control.type) {
            case TouchControl::TYPE_TAP:
                if (Pressed(control.input) && !finger.down) {
                    Down(i, cx, cy);
                } else if (!Pressed(control.input) && finger.down) {
                    Up(i);
                }
                break;
            case TouchControl::TYPE_JOYSTICK:
                if (!StickActive(control.input, &dx, &dy)) {
                    if (finger.down) Up(i);
                } else if (!finger.down) {
                    Down(i, cx, cy);
                    again = true;
                } else {
                    Move(i, cx + dx * radius, cy + dy * radius);
                }
                break;
            case TouchControl::TYPE_LOOK:
                if (!StickActive(control.input, &dx, &dy)) {
                    if (finger.down) Up(i);
                } else if (!finger.down) {
                    Down(i, cx, cy);
                } else if (tick) {
                    const float x = finger.x + dx * radius / kLookSteps;
                    const float y = finger.y + dy * radius / kLookSteps;
                    if (std::hypot(x - cx, y - cy) >= radius) {
                        Up(i);
                        again = true;
                    } else {
                        Move(i, x, y);
                    }
                }
                break;
        }
    }
    return again;
}

bool TouchMapper::Pressed(int32_t input) const {
    switch (input) {
        case kUp: return pad_.hatY < 0;
        case kDown: return pad_.hatY > 0;
        case kLeft: return pad_.hatX < 0;
        case kRight: return pad_.hatX > 0;
        case kLeftTrigger: return pad_.lt > kTriggerHalf;
        case kRightTrigger: return pad_.rt > kTriggerHalf;
        case kLeftStick:
        case kRightStick: return StickActive(input, nullptr, nullptr);
        default: return (pad_.buttons & (1u << input)) != 0;
    }
}

bool TouchMapper::StickActive(int32_t input, float* dx, float* dy) const {
    const int32_t* axes = &pad_.stick[input == kLeftStick ? 0 : 2];
    float x = static_cast<float>(axes[0]) / kStickMax;
    float y = static_cast<float>(axes[1]) / kStickMax;
    const float length = std::hypot(x, y);
    if (length > 1.0f) {
        x /= length;
        y /= length;
    }
    if (dx) *dx = x;
    if (dy) *dy = y;
    return length > kStickDeadzone;
}

bool TouchMapper::LookDown() const {
    for (size_t i = 0; i < controls_.size(); i++) {
        if (controls_[i].type == TouchControl::TYPE_LOOK && fingers_[i].down) return true;
    }
    return false;
}

void TouchMapper::Down(size_t slot, float x, float y) {
    Finger& finger = fingers_[slot];
    SelectSlot(slot);
    Add(EV_ABS, ABS_MT_TRACKING_ID, nextTrackingId_);
    nextTrackingId_ = (nextTrackingId_ + 1) & 0xffff;
    finger.down = true;
    finger.x = x;
    finger.y = y;
    finger.sentX = std::clamp<int32_t>(std::lround(x), 0, width_ - 1);
    finger.sentY = std::clamp<int32_t>(std::lround(y), 0, height_ - 1);
    Add(EV_ABS, ABS_MT_POSITION_X, finger.sentX);
    Add(EV_ABS, ABS_MT_POSITION_Y, finger.sentY);
}

void TouchMapper::Move(size_t slot, float x, float y) {
    Finger& finger = fingers_[slot];
    finger.x = x;
    finger.y = y;
    const int32_t sx = std::clamp<int32_t>(std::lround(x), 0, width_ - 1);
    const int32_t sy = std::clamp<int32_t>(std::lround(y), 0, height_ - 1);
    if (sx != finger.sentX) {
        SelectSlot(slot);
        Add(EV_ABS, ABS_MT_POSITION_X, sx);
        finger.sentX = sx;
    }
    if (sy != finger.sentY) {
        SelectSlot(slot);
        Add(EV_ABS, ABS_MT_POSITION_Y, sy);
        finger.sentY = sy;
    }
}

void TouchMapper::Up(size_t slot) {
    SelectSlot(slot);
    Add(EV_ABS, ABS_MT_TRACKING_ID, -1);
    fingers_[slot].down = false;
}

void TouchMapper::LiftAll() {
    for (size_t i = 0; i < fingers_.size(); i++) {
        if (fingers_[i].down) Up(i);
    }
    Flush();
}

void TouchMapper::SelectSlot(size_t slot) {
    if (slot_ == static_cast<int32_t>(slot)) return;
    Add(EV_ABS, ABS_MT_SLOT, static_cast<int32_t>(slot));
    slot_ = static_cast<int32_t>(slot);
}

void TouchMapper::Add(uint16_t type, uint16_t code, int32_t value) {
    // At most 4 events per finger, BTN_TOUCH and SYN_REPORT in one report.
    if (eventCount_ == events_.size()) {
        LOG(ERROR) << "Touch mapper event buffer full";
        return;
    }
    input_event& event = events_[eventCount_++];
    event = {};
    event.type = type;
    event.code = code;
    event.value = value;
}

void TouchMapper::Flush() {
    if (eventCount_ == 0) return;
    const bool touching = std::any_of(fingers_.begin(), fingers_.end(),
                                      [](const Finger& finger) { return finger.down; });
    if (touching != touching_) {
        Add(EV_KEY, BTN_TOUCH, touching ? 1 : 0);
        touching_ = touching;
    }
    Add(EV_SYN, SYN_REPORT, 0);
    if (touchFd_.ok()) {
        const size_t size = eventCount_ * sizeof(input_event);
        ssize_t written = TEMP_FAILURE_RETRY(write(touchFd_.get(), events_.data(), size));
        if (written != static_cast<ssize_t>(size) && !writeFailed_) {
            PLOG(ERROR) << "Failed to write touches";
            writeFailed_ = true;
        }
    }
    eventCount_ = 0;
}

}  // namespace aidl::vendor::ayn::hardware::handheld
