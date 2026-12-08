/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package vendor.ayn.hardware.handheld;

import vendor.ayn.hardware.handheld.LightConfig;
import vendor.ayn.hardware.handheld.LightZone;

/**
 * The stick RGB rings. All settings persist across reboots. The same service
 * also implements android.hardware.light ILights, so Android's battery and
 * notification lights show on the rings when the indicators below are on.
 */
@VintfStability
interface ILighting {
    /** The zones this device has. */
    LightZone[] getZones();

    /**
     * Master switch. When off every zone is dark, whatever its config. The
     * battery and notification indicators have their own switches below and
     * still show when this is off.
     */
    boolean isEnabled();
    void setEnabled(boolean enabled);

    LightConfig getConfig(in LightZone zone);
    /** EX_ILLEGAL_ARGUMENT for an unknown zone or out-of-range values. */
    void setConfig(in LightZone zone, in LightConfig config);

    /** Show Android's battery light (charging, low battery) on the rings, over the effect. */
    boolean isBatteryIndicatorEnabled();
    void setBatteryIndicatorEnabled(boolean enabled);

    /** Show Android's notification light on the rings, over the effect. */
    boolean isNotificationIndicatorEnabled();
    void setNotificationIndicatorEnabled(boolean enabled);

    /**
     * Tells the HAL whether the screen is on (the device is interactive). While it is off the
     * effects are dark; the battery and notification indicators still show. Turning it off fades
     * the effects out over about 400 ms, Android's screen-off animation, so call it as the screen
     * starts to go to sleep. Not persisted: the HAL starts with the screen on.
     */
    void setScreenOn(boolean screenOn);
}
