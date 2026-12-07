/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#pragma once

#include <android/binder_auto_utils.h>
#include <android/binder_enums.h>
#include <android/binder_status.h>

#include <string>

namespace aidl::vendor::ayn::hardware::handheld {

inline ndk::ScopedAStatus IllegalArgument(const std::string& message) {
    return ndk::ScopedAStatus::fromExceptionCodeWithMessage(EX_ILLEGAL_ARGUMENT, message.c_str());
}

inline ndk::ScopedAStatus Unsupported(const std::string& message) {
    return ndk::ScopedAStatus::fromExceptionCodeWithMessage(EX_UNSUPPORTED_OPERATION,
                                                            message.c_str());
}

inline ndk::ScopedAStatus IllegalState(const std::string& message) {
    return ndk::ScopedAStatus::fromExceptionCodeWithMessage(EX_ILLEGAL_STATE, message.c_str());
}

// Whether the value is one of the enum's declared values.
template <typename E>
bool IsValidEnum(E value) {
    for (E candidate : ndk::enum_range<E>()) {
        if (candidate == value) return true;
    }
    return false;
}

}  // namespace aidl::vendor::ayn::hardware::handheld
