/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package vendor.ayn.hardware.handheld;

import vendor.ayn.hardware.handheld.LightEffect;

@VintfStability
parcelable LightConfig {
    LightEffect effect = LightEffect.STATIC;
    /** 0xRRGGBB. Ignored by SPECTRUM and BATTERY_LEVEL. */
    int color = 0x00A5B4;
    /** 0-100. */
    int brightnessPercent = 60;
}
