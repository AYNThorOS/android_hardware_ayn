/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package vendor.ayn.hardware.handheld;

/** One gamepad input driving a virtual finger; see IGamepad.setTouchMapping. */
@VintfStability
parcelable TouchControl {
    /** A finger is down at (x, y) while the input is pressed (triggers: past half travel). */
    const int TYPE_TAP = 0;
    /** Stick: a finger at (x, y) + deflection * radius while the stick is off its centre. */
    const int TYPE_JOYSTICK = 1;
    /**
     * Stick: camera look. A finger goes down at (x, y) and moves by deflection * radius / 16
     * pixels per report; it lifts and goes down again at (x, y) when it is radius pixels away
     * from (x, y), and lifts when the stick returns to its centre.
     */
    const int TYPE_LOOK = 2;
    int type;
    /** The input, as a bit index of IGamepad's ignore mask (0-19). */
    int input;
    /** In touchscreen pixels of the target display at rotation 0. */
    int x;
    int y;
    /** JOYSTICK and LOOK: in pixels, > 0. */
    int radius;
}
