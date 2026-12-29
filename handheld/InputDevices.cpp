/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#include "InputDevices.h"

#include <fcntl.h>
#include <sys/ioctl.h>
#include <unistd.h>

#include <cstring>

#include "Sysfs.h"

namespace aidl::vendor::ayn::hardware::handheld {

namespace {

using ::android::base::unique_fd;

constexpr char kInputDir[] = "/dev/input/";
constexpr size_t kMaxName = 80;

}  // namespace

unique_fd OpenInputDevice(const std::string& name, const std::string& phys) {
    for (const auto& entry : ListDir(kInputDir, "event")) {
        const std::string path = kInputDir + entry;
        unique_fd fd(TEMP_FAILURE_RETRY(open(path.c_str(), O_RDONLY | O_NONBLOCK | O_CLOEXEC)));
        if (!fd.ok()) continue;
        char text[kMaxName] = {};
        if (!name.empty() &&
            (ioctl(fd.get(), EVIOCGNAME(sizeof(text) - 1), text) < 0 || name != text)) {
            continue;
        }
        if (!phys.empty()) {
            memset(text, 0, sizeof(text));
            if (ioctl(fd.get(), EVIOCGPHYS(sizeof(text) - 1), text) < 0 || phys != text) continue;
        }
        return fd;
    }
    return {};
}

bool KeyDown(int fd, uint16_t code) {
    uint8_t keys[KEY_MAX / 8 + 1] = {};
    if (ioctl(fd, EVIOCGKEY(sizeof(keys)), keys) < 0) return false;
    return (keys[code / 8] & (1u << (code % 8))) != 0;
}

int32_t AbsValue(int fd, uint16_t code) {
    input_absinfo info = {};
    return ioctl(fd, EVIOCGABS(code), &info) == 0 ? info.value : 0;
}

}  // namespace aidl::vendor::ayn::hardware::handheld
