/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package vendor.ayn.hardware.handheld;

@VintfStability
@Backing(type="int")
enum FanMode {
    /** The device tree's default curve (AYN's stock behaviour). */
    AUTO,
    QUIET,
    BALANCED,
    PERFORMANCE,
    /** The curve set with IFan.setCustomCurve(). */
    CUSTOM,
    /** A fixed duty cycle from IFan.setFixedDutyPercent(). The top fan level stays at 100% as a safety net. */
    FIXED,
}
