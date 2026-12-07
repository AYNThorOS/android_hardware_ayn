/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package vendor.ayn.hardware.handheld;

@VintfStability
@Backing(type="int")
enum LightEffect {
    OFF,
    STATIC,
    /** Brightness ramps up and down, run by the kernel LED pattern trigger. */
    BREATHING,
    /** Each LED of the ring shows a different hue. Static: the hardware can only animate brightness. */
    SPECTRUM,
    /** The ring shows the battery level: lit LEDs = charge, in green, or red when low. */
    BATTERY_LEVEL,
}
