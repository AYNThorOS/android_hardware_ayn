/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#include "MouseMapper.h"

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
#include <iterator>
#include <utility>

#include "InputDevices.h"
#include "Status.h"
#include "Sysfs.h"

namespace aidl::vendor::ayn::hardware::handheld {

namespace {

using ::android::base::unique_fd;
using namespace std::chrono_literals;

// A mouse to Android: REL_X/Y and BTN_LEFT. No idc: it follows the display
// the framework gives mice (the focused one).
constexpr char kMouseName[] = "thor-mouse-mapper";
constexpr char kUinputPath[] = "/dev/uinput";

// Bit indices of IGamepad's ignore mask.
constexpr int32_t kA = 6;
constexpr int32_t kB = 7;
constexpr int32_t kL1 = 8;
constexpr int32_t kR1 = 9;
constexpr int32_t kLeftStick = 18;
constexpr int32_t kRightStick = 19;

// The inputs mouse mode takes from the gamepad.
constexpr uint32_t kMask = (1u << kA) | (1u << kB) | (1u << kL1) | (1u << kR1) |
                           (1u << kLeftStick) | (1u << kRightStick);
constexpr uint32_t kLeftButtons = (1u << kA) | (1u << kR1);
constexpr uint32_t kRightButtons = (1u << kB) | (1u << kL1);

// The mapper device's key codes, which don't follow the gamepad layout.
constexpr std::pair<uint16_t, int32_t> kKeyBits[] = {
        {BTN_EAST, kA},
        {BTN_SOUTH, kB},
        {BTN_TL, kL1},
        {BTN_TR, kR1},
};

// The driver's stick range is -32767..32767, already deadzoned on the MCU;
// this one only keeps a resting stick from creeping.
constexpr float kStickMax = 32767.0f;
constexpr float kDeadzone = 0.06f;

// Pointer: pixels per second at full deflection for speed 1, times kPointerStep
// per step up to 10 (350 to 3700). The curve's linear share keeps small moves
// precise; the cubic one gives the speed.
constexpr float kPointerBase = 350.0f;
constexpr float kPointerStep = 1.3f;
constexpr float kPointerLinear = 0.2f;

// Scroll: wheel steps per second at full deflection for speed 1, times
// kScrollStep per step (4 to 30). The minor axis is dropped when it is under
// kScrollSnap of the major one, so scrolling down doesn't drift sideways.
constexpr float kScrollBase = 4.0f;
constexpr float kScrollStep = 1.25f;
constexpr float kScrollSnap = 0.5f;
// High resolution wheel units in a step (linux/input-event-codes.h).
constexpr int32_t kHiResPerStep = 120;

// The pointer moves once per kPeriod while a stick is off its centre: the
// gamepad reports only on change, so a held stick needs a clock.
constexpr auto kPeriod = 8ms;
// A tick never covers more than this, e.g. after a stall.
constexpr float kMaxTickSeconds = 0.05f;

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

// A deflection of 0..1 past the deadzone, rescaled to 0..1.
float Past(float magnitude) {
    if (magnitude <= kDeadzone) return 0.0f;
    return std::min(1.0f, (magnitude - kDeadzone) / (1.0f - kDeadzone));
}

}  // namespace

MouseMapper::MouseMapper(std::string maskNode) : maskNode_(std::move(maskNode)) {}

MouseMapper::~MouseMapper() {
    std::lock_guard<std::mutex> lock(mutex_);
    StopLocked();
}

ndk::ScopedAStatus MouseMapper::Start(const MouseConfig& config) {
    std::lock_guard<std::mutex> lock(mutex_);
    SetSpeeds(config);
    if (thread_.joinable() && !failed_) return ndk::ScopedAStatus::ok();

    StopLocked();  // after a failure of the thread
    if (!NodeExists(maskNode_)) return Unsupported("No gamepad driver");

    mapperFd_ = OpenInputDevice(kMapperName);
    if (!mapperFd_.ok()) {
        StopLocked();
        return IllegalState("No thor-gamepad-mapper input device");
    }
    if (!CreateMouseLocked()) {
        StopLocked();
        return IllegalState("Failed to create the mouse");
    }
    // The driver reports the inputs released on the gamepad and their state
    // on the mapper device.
    if (int err = WriteNode(maskNode_, ::android::base::StringPrintf("0x%x", kMask)); err != 0) {
        LOG(ERROR) << "Failed to write " << maskNode_ << ": " << strerror(err);
        StopLocked();
        return IllegalState("Failed to write map_mask");
    }
    maskSet_ = true;

    stopFd_.reset(eventfd(0, EFD_CLOEXEC | EFD_NONBLOCK));
    if (!stopFd_.ok()) {
        PLOG(ERROR) << "eventfd";
        StopLocked();
        return IllegalState("Failed to start mouse mode");
    }

    failed_ = false;
    Drain(mapperFd_.get());
    Snapshot();
    blocked_ = pad_.buttons;
    sentLeft_ = false;
    sentRight_ = false;
    std::fill(std::begin(remainder_), std::end(remainder_), 0.0f);
    std::fill(std::begin(detent_), std::end(detent_), 0);
    thread_ = std::thread([this] { Run(); });
    LOG(INFO) << "Mouse mode on";
    return ndk::ScopedAStatus::ok();
}

void MouseMapper::Stop() {
    std::lock_guard<std::mutex> lock(mutex_);
    StopLocked();
}

bool MouseMapper::Active() {
    std::lock_guard<std::mutex> lock(mutex_);
    return thread_.joinable() && !failed_;
}

void MouseMapper::SetSpeeds(const MouseConfig& config) {
    pointerSpeed_ =
            kPointerBase * std::pow(kPointerStep, static_cast<float>(config.pointerSpeed - 1));
    scrollSpeed_ =
            kScrollBase * std::pow(kScrollStep, static_cast<float>(config.scrollSpeed - 1));
}

void MouseMapper::StopLocked() {
    const bool wasOn = thread_.joinable();
    if (thread_.joinable()) {
        const uint64_t one = 1;
        if (TEMP_FAILURE_RETRY(write(stopFd_.get(), &one, sizeof(one))) < 0) {
            PLOG(FATAL) << "Failed to stop the mouse mode thread";
        }
        thread_.join();
    }
    stopFd_.reset();
    ReleaseButtons();
    if (maskSet_) {
        WriteNodeLogged(maskNode_, "0");
        maskSet_ = false;
    }
    mapperFd_.reset();
    if (mouseFd_.ok()) {
        ioctl(mouseFd_.get(), UI_DEV_DESTROY);
        mouseFd_.reset();
    }
    pad_ = {};
    if (wasOn) LOG(INFO) << "Mouse mode off";
}

bool MouseMapper::CreateMouseLocked() {
    unique_fd fd(TEMP_FAILURE_RETRY(open(kUinputPath, O_WRONLY | O_NONBLOCK | O_CLOEXEC)));
    if (!fd.ok()) {
        PLOG(ERROR) << "Failed to open " << kUinputPath;
        return false;
    }
    uinput_setup device = {};
    device.id.bustype = BUS_VIRTUAL;
    strlcpy(device.name, kMouseName, sizeof(device.name));

    const int f = fd.get();
    const bool ok = Ioctl(f, UI_SET_EVBIT, EV_SYN) && Ioctl(f, UI_SET_EVBIT, EV_KEY) &&
                    Ioctl(f, UI_SET_EVBIT, EV_REL) && Ioctl(f, UI_SET_KEYBIT, BTN_LEFT) &&
                    Ioctl(f, UI_SET_KEYBIT, BTN_RIGHT) && Ioctl(f, UI_SET_RELBIT, REL_X) &&
                    Ioctl(f, UI_SET_RELBIT, REL_Y) && Ioctl(f, UI_SET_RELBIT, REL_WHEEL) &&
                    Ioctl(f, UI_SET_RELBIT, REL_HWHEEL) &&
                    Ioctl(f, UI_SET_RELBIT, REL_WHEEL_HI_RES) &&
                    Ioctl(f, UI_SET_RELBIT, REL_HWHEEL_HI_RES) &&
                    ioctl(f, UI_DEV_SETUP, &device) == 0 && ioctl(f, UI_DEV_CREATE) == 0;
    if (!ok) {
        PLOG(ERROR) << "Failed to create the uinput mouse";
        return false;
    }
    mouseFd_ = std::move(fd);
    writeFailed_ = false;
    return true;
}

void MouseMapper::Run() {
    std::array<input_event, 64> buffer;
    pollfd fds[] = {
            {.fd = mapperFd_.get(), .events = POLLIN},
            {.fd = stopFd_.get(), .events = POLLIN},
    };
    bool failed = false;
    bool moving = Moving();
    if (moving) {
        lastTick_ = std::chrono::steady_clock::now();
        nextTick_ = lastTick_ + kPeriod;
    }
    while (true) {
        int timeout = -1;
        if (moving) {
            auto left = std::chrono::ceil<std::chrono::milliseconds>(
                    nextTick_ - std::chrono::steady_clock::now());
            timeout = static_cast<int>(std::max<int64_t>(0, left.count()));
        }
        if (poll(fds, 2, timeout) < 0) {
            if (errno == EINTR) continue;
            PLOG(ERROR) << "Mouse mode poll";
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

        const auto now = std::chrono::steady_clock::now();
        const bool wasMoving = moving;
        moving = Moving();
        if (moving && !wasMoving) {
            // Starts after one period, as if the stick had moved at the last tick.
            lastTick_ = now;
            nextTick_ = now + kPeriod;
        } else if (moving && now >= nextTick_) {
            Tick(now);
            nextTick_ += kPeriod;
            if (nextTick_ <= now) nextTick_ = now + kPeriod;
        } else if (!moving && wasMoving) {
            std::fill(std::begin(remainder_), std::end(remainder_), 0.0f);
            std::fill(std::begin(detent_), std::end(detent_), 0);
        }
    }
    if (failed) {
        // Give the gamepad its inputs back; Stop or a new Start cleans up the rest.
        ReleaseButtons();
        if (maskSet_) {
            WriteNodeLogged(maskNode_, "0");
            maskSet_ = false;
        }
        failed_ = true;
    }
}

void MouseMapper::HandleEvent(const input_event& event) {
    if (event.type == EV_SYN) {
        if (event.code == SYN_DROPPED) {
            // Ignore the rest of the report and read the state at its end.
            dropped_ = true;
        } else if (event.code == SYN_REPORT) {
            if (dropped_) Snapshot();
            Buttons();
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
            case ABS_X: pad_.stick[0] = event.value; break;
            case ABS_Y: pad_.stick[1] = event.value; break;
            case ABS_RX: pad_.stick[2] = event.value; break;
            case ABS_RY: pad_.stick[3] = event.value; break;
        }
    }
}

void MouseMapper::Snapshot() {
    const int fd = mapperFd_.get();
    dropped_ = false;
    pad_ = {};
    for (const auto& [code, bit] : kKeyBits) {
        if (KeyDown(fd, code)) pad_.buttons |= 1u << bit;
    }
    pad_.stick[0] = AbsValue(fd, ABS_X);
    pad_.stick[1] = AbsValue(fd, ABS_Y);
    pad_.stick[2] = AbsValue(fd, ABS_RX);
    pad_.stick[3] = AbsValue(fd, ABS_RY);
}

void MouseMapper::Buttons() {
    blocked_ &= pad_.buttons;
    const uint32_t buttons = pad_.buttons & ~blocked_;
    const bool left = (buttons & kLeftButtons) != 0;
    const bool right = (buttons & kRightButtons) != 0;
    if (left != sentLeft_) {
        Add(EV_KEY, BTN_LEFT, left ? 1 : 0);
        sentLeft_ = left;
    }
    if (right != sentRight_) {
        Add(EV_KEY, BTN_RIGHT, right ? 1 : 0);
        sentRight_ = right;
    }
    Flush();
}

bool MouseMapper::Moving() const {
    for (int i = 0; i < 2; i++) {
        const float x = static_cast<float>(pad_.stick[2 * i]) / kStickMax;
        const float y = static_cast<float>(pad_.stick[2 * i + 1]) / kStickMax;
        if (std::hypot(x, y) > kDeadzone) return true;
    }
    return false;
}

void MouseMapper::Tick(std::chrono::steady_clock::time_point now) {
    const float dt =
            std::min(kMaxTickSeconds, std::chrono::duration<float>(now - lastTick_).count());
    lastTick_ = now;

    // Pointer: the right stick, with acceleration.
    float x = static_cast<float>(pad_.stick[2]) / kStickMax;
    float y = static_cast<float>(pad_.stick[3]) / kStickMax;
    float magnitude = std::hypot(x, y);
    float r = Past(magnitude);
    if (r > 0) {
        const float curve = kPointerLinear * r + (1.0f - kPointerLinear) * r * r * r;
        const float speed = pointerSpeed_ * curve * dt / magnitude;
        remainder_[0] += x * speed;
        remainder_[1] += y * speed;
    } else {
        remainder_[0] = 0;
        remainder_[1] = 0;
    }

    // Scroll: the left stick, each axis on its own. Up scrolls up (a positive wheel).
    x = static_cast<float>(pad_.stick[0]) / kStickMax;
    y = static_cast<float>(pad_.stick[1]) / kStickMax;
    if (std::fabs(x) < std::fabs(y) * kScrollSnap) x = 0;
    if (std::fabs(y) < std::fabs(x) * kScrollSnap) y = 0;
    const float steps = scrollSpeed_ * kHiResPerStep * dt;
    const float wheel = Past(std::fabs(y));
    const float hwheel = Past(std::fabs(x));
    remainder_[2] = wheel > 0 ? remainder_[2] - std::copysign(wheel * wheel * steps, y) : 0;
    remainder_[3] = hwheel > 0 ? remainder_[3] + std::copysign(hwheel * hwheel * steps, x) : 0;

    auto take = [](float* remainder) {
        const auto whole = static_cast<int32_t>(*remainder);  // towards zero
        *remainder -= static_cast<float>(whole);
        return whole;
    };
    if (int32_t dx = take(&remainder_[0])) Add(EV_REL, REL_X, dx);
    if (int32_t dy = take(&remainder_[1])) Add(EV_REL, REL_Y, dy);
    static constexpr uint16_t kHiRes[] = {REL_WHEEL_HI_RES, REL_HWHEEL_HI_RES};
    static constexpr uint16_t kSteps[] = {REL_WHEEL, REL_HWHEEL};
    for (int i = 0; i < 2; i++) {
        const int32_t units = take(&remainder_[2 + i]);
        if (units == 0) continue;
        Add(EV_REL, kHiRes[i], units);
        // Readers without high resolution support get whole steps.
        detent_[i] += units;
        const int32_t whole = detent_[i] / kHiResPerStep;
        if (whole != 0) {
            Add(EV_REL, kSteps[i], whole);
            detent_[i] -= whole * kHiResPerStep;
        }
    }
    Flush();
}

void MouseMapper::ReleaseButtons() {
    if (sentLeft_) Add(EV_KEY, BTN_LEFT, 0);
    if (sentRight_) Add(EV_KEY, BTN_RIGHT, 0);
    sentLeft_ = false;
    sentRight_ = false;
    Flush();
}

void MouseMapper::Add(uint16_t type, uint16_t code, int32_t value) {
    // At most 6 axes, 2 buttons and SYN_REPORT in one report.
    if (eventCount_ == events_.size()) {
        LOG(ERROR) << "Mouse event buffer full";
        return;
    }
    input_event& event = events_[eventCount_++];
    event = {};
    event.type = type;
    event.code = code;
    event.value = value;
}

void MouseMapper::Flush() {
    if (eventCount_ == 0) return;
    Add(EV_SYN, SYN_REPORT, 0);
    if (mouseFd_.ok()) {
        const size_t size = eventCount_ * sizeof(input_event);
        ssize_t written = TEMP_FAILURE_RETRY(write(mouseFd_.get(), events_.data(), size));
        if (written != static_cast<ssize_t>(size) && !writeFailed_) {
            PLOG(ERROR) << "Failed to write mouse events";
            writeFailed_ = true;
        }
    }
    eventCount_ = 0;
}

}  // namespace aidl::vendor::ayn::hardware::handheld
