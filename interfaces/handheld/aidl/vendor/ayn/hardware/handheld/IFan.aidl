/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package vendor.ayn.hardware.handheld;

import vendor.ayn.hardware.handheld.FanCurvePoint;
import vendor.ayn.hardware.handheld.FanMode;
import vendor.ayn.hardware.handheld.FanStatus;

/**
 * The fan is driven by the kernel thermal framework. Setting a mode writes the
 * trip temperatures of the fan thermal zones and the duty cycle of each fan
 * level, so the fan keeps following the curve with no userspace involvement.
 * All settings persist across reboots.
 */
@VintfStability
interface IFan {
    const int MIN_CURVE_POINTS = 2;
    const int MAX_CURVE_POINTS = 8;
    const int MIN_TEMPERATURE_CELSIUS = 30;
    const int MAX_TEMPERATURE_CELSIUS = 95;

    FanMode getMode();
    void setMode(in FanMode mode);

    /**
     * The curve that a mode applies, as the points the user sees. The fan
     * follows it as a step approximation (one step per fan level). For FIXED,
     * two points at the fixed duty cycle.
     */
    FanCurvePoint[] getCurve(in FanMode mode);

    /**
     * Sets the CUSTOM curve: MIN_CURVE_POINTS to MAX_CURVE_POINTS points,
     * temperatures strictly increasing within MIN_TEMPERATURE_CELSIUS to
     * MAX_TEMPERATURE_CELSIUS, duty cycles non-decreasing within 0-100.
     * Fails with EX_ILLEGAL_ARGUMENT otherwise. Applied at once if the mode
     * is CUSTOM.
     */
    void setCustomCurve(in FanCurvePoint[] curve);

    int getFixedDutyPercent();
    /** 0-100, EX_ILLEGAL_ARGUMENT otherwise. */
    void setFixedDutyPercent(int percent);

    /** Whether the fan stops below the first curve point (else it runs at the first point's duty). */
    boolean isStopBelowCurveEnabled();
    void setStopBelowCurveEnabled(boolean enabled);

    FanStatus getStatus();

    /**
     * Keep cool while charging (V3, on by default): while a charger is connected, the fan runs
     * at least as fast as the AUTO curve at every fan level, also with the screen off, when the
     * mode alone would run it slower (e.g. QUIET). The mode and its curve are not changed.
     * Persisted.
     */
    boolean isCoolWhileChargingEnabled();
    void setCoolWhileChargingEnabled(boolean enabled);

    /** Whether the fan runs faster than its mode right now because of the above (V3). */
    boolean isCoolingForCharger();
}
