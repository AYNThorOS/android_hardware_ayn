/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package vendor.ayn.hardware.handheld;

/** Mouse mode: the controller drives a mouse; see IGamepad.setMouseConfig. */
@VintfStability
parcelable MouseConfig {
    boolean enabled;
    /** 1..10: the pointer's top speed. */
    int pointerSpeed = 5;
    /** 1..10: the scroll rate. */
    int scrollSpeed = 5;
}
