/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package vendor.ayn.hardware.handheld;

/**
 * The built-in controller (moorechip-joystick). Values use the driver's own
 * tokens. Settings persist across reboots and are restored when the service
 * starts. Fails with EX_ILLEGAL_ARGUMENT for a value the driver doesn't
 * accept, and EX_UNSUPPORTED_OPERATION when the device has no such node.
 */
@VintfStability
interface IGamepad {
    /** "xbox" or "nintendo". */
    String getLayout();
    void setLayout(in String layout);

    /** "both", "analog" or "digital". */
    String getTriggerMode();
    void setTriggerMode(in String mode);

    /** 0-255. */
    int getDigitalTriggerThreshold();
    void setDigitalTriggerThreshold(int threshold);

    /** The tokens the M buttons accept, e.g. "none", "home", "a", "screenshot". */
    String[] getMappableFunctions();
    /** button: 0 for M1, 1 for M2. */
    String getMButtonFunction(int button);
    void setMButtonFunction(int button, in String function);

    /** Bit mask of ignored inputs; 0 = none. */
    int getIgnoreMask();
    void setIgnoreMask(int mask);

    String getFirmwareVersion();

    /**
     * One raw sample of the sticks and triggers, in the driver's "raw" order:
     * button bit mask, left X, left Y, right X, right Y, left trigger, right trigger.
     */
    int[] getRawAxes();

    /**
     * The calibration in the driver's text format: 20 colon-separated integers,
     * min:max:center:deadzone for left X, left Y, right X, right Y, then
     * min:max for the left and right triggers. When the service restores a
     * saved calibration at start, it keeps the trigger part the kernel uses
     * (device tree or driver defaults) and restores the stick part only.
     */
    String getCalibration();
    void setCalibration(in String calibration);
}
