/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package vendor.ayn.hardware.handheld;

@VintfStability
parcelable FanCurvePoint {
    int temperatureCelsius;
    int dutyPercent;
}
