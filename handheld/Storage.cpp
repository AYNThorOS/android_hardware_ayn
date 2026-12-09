/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#include "Storage.h"

#include <android-base/file.h>
#include <android-base/logging.h>
#include <android-base/parseint.h>
#include <android-base/strings.h>
#include <android-base/unique_fd.h>
#include <fcntl.h>
#include <unistd.h>

#include <cerrno>
#include <cstdio>

namespace aidl::vendor::ayn::hardware::handheld {

Storage::Storage(std::string path) : path_(std::move(path)) {
    Load();
}

void Storage::Load() {
    std::string content;
    if (!::android::base::ReadFileToString(path_, &content)) {
        if (errno != ENOENT) PLOG(ERROR) << "Failed to read " << path_;
        return;
    }
    std::lock_guard<std::mutex> lock(mutex_);
    for (const auto& line : ::android::base::Split(content, "\n")) {
        if (line.empty() || line[0] == '#') continue;
        size_t pos = line.find('=');
        if (pos == std::string::npos || pos == 0) {
            LOG(WARNING) << "Ignoring malformed settings line: " << line;
            continue;
        }
        values_[line.substr(0, pos)] = line.substr(pos + 1);
    }
}

bool Storage::SaveLocked() const {
    std::string content;
    for (const auto& [key, value] : values_) {
        content += key + "=" + value + "\n";
    }

    const std::string tmpPath = path_ + ".tmp";
    {
        ::android::base::unique_fd fd(TEMP_FAILURE_RETRY(open(
                tmpPath.c_str(), O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC | O_NOFOLLOW, 0600)));
        if (fd < 0) {
            PLOG(ERROR) << "Failed to create " << tmpPath;
            return false;
        }
        if (!::android::base::WriteStringToFd(content, fd) || fsync(fd.get()) != 0) {
            PLOG(ERROR) << "Failed to write " << tmpPath;
            unlink(tmpPath.c_str());
            return false;
        }
    }
    if (rename(tmpPath.c_str(), path_.c_str()) != 0) {
        PLOG(ERROR) << "Failed to rename " << tmpPath << " to " << path_;
        unlink(tmpPath.c_str());
        return false;
    }

    // Make the rename itself durable.
    ::android::base::unique_fd dirFd(TEMP_FAILURE_RETRY(
            open(::android::base::Dirname(path_).c_str(), O_RDONLY | O_DIRECTORY | O_CLOEXEC)));
    if (dirFd >= 0) fsync(dirFd.get());
    return true;
}

std::optional<std::string> Storage::Get(const std::string& key) const {
    std::lock_guard<std::mutex> lock(mutex_);
    auto it = values_.find(key);
    if (it == values_.end()) return std::nullopt;
    return it->second;
}

int Storage::GetInt(const std::string& key, int defaultValue) const {
    auto value = Get(key);
    int result;
    if (!value || !::android::base::ParseInt(*value, &result)) return defaultValue;
    return result;
}

bool Storage::GetBool(const std::string& key, bool defaultValue) const {
    auto value = Get(key);
    if (!value) return defaultValue;
    if (*value == "1") return true;
    if (*value == "0") return false;
    return defaultValue;
}

std::vector<std::string> Storage::KeysWithPrefix(const std::string& prefix) const {
    std::lock_guard<std::mutex> lock(mutex_);
    std::vector<std::string> keys;
    for (const auto& [key, value] : values_) {
        if (::android::base::StartsWith(key, prefix)) keys.push_back(key);
    }
    return keys;
}

bool Storage::Update(
        const std::vector<std::pair<std::string, std::optional<std::string>>>& changes) {
    std::lock_guard<std::mutex> lock(mutex_);
    bool changed = false;
    for (const auto& [key, value] : changes) {
        auto it = values_.find(key);
        if (value) {
            if (it != values_.end() && it->second == *value) continue;
            values_[key] = *value;
            changed = true;
        } else if (it != values_.end()) {
            values_.erase(it);
            changed = true;
        }
    }
    return !changed || SaveLocked();
}

void Storage::Set(const std::string& key, const std::string& value) {
    Update({{key, value}});
}

void Storage::SetInt(const std::string& key, int value) {
    Set(key, std::to_string(value));
}

void Storage::SetBool(const std::string& key, bool value) {
    Set(key, value ? "1" : "0");
}

void Storage::Remove(const std::string& key) {
    Update({{key, std::nullopt}});
}

}  // namespace aidl::vendor::ayn::hardware::handheld
