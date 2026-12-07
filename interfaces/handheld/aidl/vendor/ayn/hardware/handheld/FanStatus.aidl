/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package vendor.ayn.hardware.handheld;

@VintfStability
parcelable FanStatus {
    /** Hottest of the thermal zones that drive the fan. */
    int temperatureMilliCelsius;
    /** Current duty cycle, 0-100. */
    int dutyPercent;
    /** Current fan level, 0 (off/lowest) to the number of levels - 1. */
    int level;
    /** Fan speed, or -1 when the board has no tachometer. */
    int rpm = -1;
}
