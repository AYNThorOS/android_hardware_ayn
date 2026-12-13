/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package vendor.ayn.hardware.handheld;

import vendor.ayn.hardware.handheld.TouchMapping;

/**
 * The built-in controller: the thor-gamepad kernel driver and the ThorOS MCU
 * firmware (github.com/AYNThorOS/thor-gamepad-mcu); see handheld/GAMEPAD.md.
 * Settings persist across reboots and are restored when the service starts.
 *
 * Fails with EX_ILLEGAL_ARGUMENT for a value the driver rejects,
 * EX_UNSUPPORTED_OPERATION when there is no gamepad driver, and
 * EX_ILLEGAL_STATE when the MCU must be running and isn't (getRawAxes,
 * getRawRange, resetRawRange).
 */
@VintfStability
interface IGamepad {
    /** "xbox" or "nintendo". */
    String getLayout();
    void setLayout(in String layout);

    /** "both", "analog" or "digital". */
    String getTriggerMode();
    void setTriggerMode(in String mode);

    /**
     * The digital trigger thresholds in output units, {press, release}:
     * 1 <= press <= 32767 and 0 <= release < press. Both triggers.
     */
    int[] getTriggerThresholds();
    void setTriggerThresholds(int press, int release);

    /**
     * Bit mask of disabled inputs; 0 = none. Bits 0-15: up, down, left, right,
     * X, Y, A, B, L1, R1, select, start, L3, R3, home, back; bit 16 left
     * trigger, 17 right trigger, 18 left stick, 19 right stick.
     */
    int getIgnoreMask();
    void setIgnoreMask(int mask);

    /** e.g. "90.001.00 2026-12-08 00:00:00"; "unverified" or "unknown" when not ours. */
    String getFirmwareVersion();

    /**
     * One uncalibrated sample: button bit mask (as in getIgnoreMask), left X,
     * left Y, right X, right Y (-32767..32767), left trigger, right trigger
     * (0..65535). These are the units of the calibration.
     */
    int[] getRawAxes();

    /**
     * The extremes the MCU saw at full sensor rate since resetRawRange():
     * min, max for left X, left Y, right X, right Y, left trigger, right trigger.
     */
    int[] getRawRange();
    void resetRawRange();

    /**
     * 18 values in raw units. Per stick (left, then right): centre X, centre
     * Y, min X, max X, min Y, max Y, deadzone (0..16384 of the full radius,
     * 1638 = 5 %). Then per trigger (left, then right): rest, fully pressed.
     * Each stick axis needs centre - min >= 1024 and max - centre >= 1024, and
     * each trigger |rest - pressed| >= 256. Applied at once and saved.
     */
    int[] getCalibration();
    void setCalibration(in int[] values);

    /** Whether a calibration was saved; until then the driver's defaults apply. */
    boolean isCalibrated();

    /** Firmware tuning parameters, e.g. "report_interval_us". Values persist. */
    String[] getParameterNames();
    int getParameter(in String name);
    void setParameter(in String name, int value);

    /** Diagnostics text: firmware and MCU details, and link and MCU counters. */
    String getFirmwareInfo();
    String getStats();

    /**
     * Plays gamepad inputs as touches on the touchscreen "thor-touch-mapper", replacing the
     * current mapping. A width of 0 or no controls stops mapping. The inputs used by the
     * controls are hidden from the gamepad while mapping; the gamepad stays connected. Not
     * persisted: a restart of the service stops mapping.
     *
     * Fails with EX_ILLEGAL_ARGUMENT for a bad input index or type (JOYSTICK and LOOK need a
     * stick, input 18 or 19, and a radius > 0), an input used twice, or more than 10 controls;
     * EX_UNSUPPORTED_OPERATION without the driver; EX_ILLEGAL_STATE if mapping can't start.
     */
    void setTouchMapping(in TouchMapping mapping);
}
