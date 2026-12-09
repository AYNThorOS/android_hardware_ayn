/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#pragma once

#include <map>
#include <mutex>
#include <optional>
#include <string>
#include <vector>

namespace aidl::vendor::ayn::hardware::handheld {

/*
 * Persistent settings: a "key=value" text file, one entry per line, rewritten
 * atomically (temporary file, fsync, rename) on every change. Keys and values
 * must not contain '=' (keys) or line breaks.
 */
class Storage {
  public:
    explicit Storage(std::string path);

    std::optional<std::string> Get(const std::string& key) const;
    int GetInt(const std::string& key, int defaultValue) const;
    bool GetBool(const std::string& key, bool defaultValue) const;
    std::vector<std::string> KeysWithPrefix(const std::string& prefix) const;

    // Each entry sets a key, or removes it when the value is nullopt. One file write.
    // Returns false if the file could not be written (the values are still set).
    bool Update(const std::vector<std::pair<std::string, std::optional<std::string>>>& changes);

    void Set(const std::string& key, const std::string& value);
    void SetInt(const std::string& key, int value);
    void SetBool(const std::string& key, bool value);
    void Remove(const std::string& key);

  private:
    void Load();
    bool SaveLocked() const;

    const std::string path_;
    mutable std::mutex mutex_;
    std::map<std::string, std::string> values_;
};

}  // namespace aidl::vendor::ayn::hardware::handheld
