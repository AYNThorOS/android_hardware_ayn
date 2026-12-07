/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#pragma once

#include <cstdint>
#include <optional>
#include <string>
#include <vector>

namespace aidl::vendor::ayn::hardware::handheld {

// Reads a sysfs or procfs node, without trailing whitespace. nullopt on error.
std::optional<std::string> ReadNode(const std::string& path);

// Reads a node holding a single decimal integer.
std::optional<int64_t> ReadIntNode(const std::string& path);

// Writes the value to an existing node with one write() call, as sysfs
// expects. Returns 0 on success, else the errno of the failed call.
int WriteNode(const std::string& path, const std::string& value);

// Like WriteNode, but logs failures.
bool WriteNodeLogged(const std::string& path, const std::string& value);

bool NodeExists(const std::string& path);

// The entries of a directory whose name starts with the prefix, sorted.
std::vector<std::string> ListDir(const std::string& path, const std::string& prefix);

// Parses whitespace-separated decimal integers; stops at the first bad token.
std::vector<int64_t> ParseIntList(const std::string& text);

// The number after the prefix in names like "policy4" or "thermal_zone12".
std::optional<int> NameSuffixNumber(const std::string& name, const std::string& prefix);

}  // namespace aidl::vendor::ayn::hardware::handheld
