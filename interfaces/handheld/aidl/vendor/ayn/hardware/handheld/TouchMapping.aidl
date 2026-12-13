/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package vendor.ayn.hardware.handheld;

import vendor.ayn.hardware.handheld.TouchControl;

/** Gamepad inputs played as touches; see IGamepad.setTouchMapping. */
@VintfStability
parcelable TouchMapping {
    /** The target display's size in pixels at rotation 0; 0 stops mapping. */
    int width;
    int height;
    TouchControl[] controls;
}
