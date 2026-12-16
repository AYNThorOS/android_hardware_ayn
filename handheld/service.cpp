/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#include <android-base/logging.h>
#include <android/binder_manager.h>
#include <android/binder_process.h>

#include <cstdlib>
#include <memory>
#include <string>

#include "Fan.h"
#include "Gamepad.h"
#include "LedController.h"
#include "Lighting.h"
#include "Performance.h"
#include "Storage.h"

using ::aidl::vendor::ayn::hardware::handheld::Fan;
using ::aidl::vendor::ayn::hardware::handheld::Gamepad;
using ::aidl::vendor::ayn::hardware::handheld::LedController;
using ::aidl::vendor::ayn::hardware::handheld::Lighting;
using ::aidl::vendor::ayn::hardware::handheld::Lights;
using ::aidl::vendor::ayn::hardware::handheld::Performance;
using ::aidl::vendor::ayn::hardware::handheld::Storage;

namespace {

constexpr char kSettingsPath[] = "/data/vendor/handheld/settings.conf";
// Hardware calibration, kept across factory resets and clean installs.
constexpr char kCalibrationPath[] = "/mnt/vendor/persist/handheld/gamepad.conf";

void AddService(const ndk::SpAIBinder& binder, const char* descriptor) {
    const std::string instance = std::string(descriptor) + "/default";
    binder_exception_t status = AServiceManager_addService(binder.get(), instance.c_str());
    CHECK_EQ(status, EX_NONE) << "Failed to register " << instance;
}

}  // namespace

int main(int /* argc */, char** argv) {
    ::android::base::InitLogging(argv, ::android::base::LogdLogger(::android::base::SYSTEM));

    // Two binder threads besides the main one: calls are short and serialised per interface,
    // and gyro aiming's sensor events (oneway, up to 200 a second) must not wait long behind a
    // call that blocks, such as one made during an MCU update.
    ABinderProcess_setThreadPoolMaxThreadCount(2);

    // Each constructor restores its saved settings, except the gamepad's (StartRestore).
    auto storage = std::make_shared<Storage>(kSettingsPath);
    auto fan = ndk::SharedRefBase::make<Fan>(storage);
    auto leds = std::make_shared<LedController>(storage);
    auto lighting = ndk::SharedRefBase::make<Lighting>(leds);
    auto lights = ndk::SharedRefBase::make<Lights>(leds);
    auto gamepad = ndk::SharedRefBase::make<Gamepad>(
            storage, std::make_shared<Storage>(kCalibrationPath));
    auto performance = ndk::SharedRefBase::make<Performance>(storage);

    AddService(fan->asBinder(), Fan::descriptor);
    AddService(lighting->asBinder(), Lighting::descriptor);
    AddService(gamepad->asBinder(), Gamepad::descriptor);
    AddService(performance->asBinder(), Performance::descriptor);
    AddService(lights->asBinder(), Lights::descriptor);

    leds->StartUeventThread();
    leds->StartFadeThread();
    gamepad->StartRestore();
    performance->StartBootTasks();

    ABinderProcess_startThreadPool();
    ABinderProcess_joinThreadPool();
    return EXIT_FAILURE;  // should not reach
}
