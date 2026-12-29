/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#pragma once

#include <android-base/unique_fd.h>
#include <linux/input.h>

#include <cstdint>
#include <string>

namespace aidl::vendor::ayn::hardware::handheld {

// The thor-gamepad driver's input devices (kernel/ayn/common-modules/thor-gamepad.c).
// The gamepad's name depends on the layout; its phys doesn't.
inline constexpr char kGamepadPhys[] = "thor-gamepad/input0";
inline constexpr char kMapperName[] = "thor-gamepad-mapper";

// Opens the /dev/input/event* node of the device with this name and this phys
// (either may be empty: any), read-only and non-blocking. Not ok if none matches.
::android::base::unique_fd OpenInputDevice(const std::string& name, const std::string& phys = "");

// Whether the key is down, from the device's key state (EVIOCGKEY).
bool KeyDown(int fd, uint16_t code);

// The axis's current value (EVIOCGABS); 0 on error.
int32_t AbsValue(int fd, uint16_t code);

}  // namespace aidl::vendor::ayn::hardware::handheld
