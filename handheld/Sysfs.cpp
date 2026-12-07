/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#include "Sysfs.h"

#include <android-base/file.h>
#include <android-base/logging.h>
#include <android-base/parseint.h>
#include <android-base/strings.h>
#include <android-base/unique_fd.h>
#include <dirent.h>
#include <fcntl.h>
#include <unistd.h>

#include <algorithm>
#include <cerrno>
#include <cstring>
#include <memory>

namespace aidl::vendor::ayn::hardware::handheld {

std::optional<std::string> ReadNode(const std::string& path) {
    std::string content;
    if (!::android::base::ReadFileToString(path, &content, /* follow_symlinks= */ true)) {
        return std::nullopt;
    }
    return ::android::base::Trim(content);
}

std::optional<int64_t> ReadIntNode(const std::string& path) {
    auto content = ReadNode(path);
    if (!content) return std::nullopt;
    int64_t value;
    if (!::android::base::ParseInt(*content, &value)) return std::nullopt;
    return value;
}

int WriteNode(const std::string& path, const std::string& value) {
    ::android::base::unique_fd fd(TEMP_FAILURE_RETRY(open(path.c_str(), O_WRONLY | O_CLOEXEC)));
    if (fd < 0) return errno;
    ssize_t written = TEMP_FAILURE_RETRY(write(fd.get(), value.data(), value.size()));
    if (written < 0) return errno;
    if (static_cast<size_t>(written) != value.size()) return EIO;
    return 0;
}

bool WriteNodeLogged(const std::string& path, const std::string& value) {
    int err = WriteNode(path, value);
    if (err != 0) {
        LOG(ERROR) << "Failed to write '" << value << "' to " << path << ": " << strerror(err);
        return false;
    }
    return true;
}

bool NodeExists(const std::string& path) {
    return access(path.c_str(), F_OK) == 0;
}

std::vector<std::string> ListDir(const std::string& path, const std::string& prefix) {
    std::vector<std::string> names;
    std::unique_ptr<DIR, decltype(&closedir)> dir(opendir(path.c_str()), closedir);
    if (!dir) return names;
    while (struct dirent* entry = readdir(dir.get())) {
        std::string name = entry->d_name;
        if (name == "." || name == "..") continue;
        if (::android::base::StartsWith(name, prefix)) names.push_back(std::move(name));
    }
    std::sort(names.begin(), names.end());
    return names;
}

std::vector<int64_t> ParseIntList(const std::string& text) {
    std::vector<int64_t> values;
    for (const auto& token : ::android::base::Tokenize(text, " \t\n")) {
        int64_t value;
        if (!::android::base::ParseInt(token, &value)) break;
        values.push_back(value);
    }
    return values;
}

std::optional<int> NameSuffixNumber(const std::string& name, const std::string& prefix) {
    if (!::android::base::StartsWith(name, prefix)) return std::nullopt;
    int value;
    if (!::android::base::ParseInt(name.substr(prefix.size()), &value, 0)) return std::nullopt;
    return value;
}

}  // namespace aidl::vendor::ayn::hardware::handheld
