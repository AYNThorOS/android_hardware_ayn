/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package vendor.ayn.hardware.handheld;

@VintfStability
@Backing(type="int")
enum PerformanceProfile {
    /** Lower CPU and GPU maximum clocks. */
    BATTERY,
    /** Stock behaviour. */
    BALANCED,
    /** Higher minimum CPU and GPU clocks. */
    PERFORMANCE,
}
