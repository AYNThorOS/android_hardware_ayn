/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package vendor.ayn.hardware.handheld;

@VintfStability
@Backing(type="int")
enum NpuState {
    /** This device has no compute DSP that can be started. */
    UNAVAILABLE,
    OFF,
    ON,
    /** Switched on, but its processor did not start or stopped by itself. */
    FAILED,
}
