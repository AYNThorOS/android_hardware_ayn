/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package vendor.ayn.hardware.handheld;

@VintfStability
parcelable SystemStatus {
    /** Per cluster, same order as IPerformance.getCpuClusters(). */
    int[] cpuFrequencyKhz;
    /** Busy time of all CPUs since the previous call, 0-100. */
    int cpuLoadPercent;
    int cpuTemperatureMilliCelsius;
    int gpuFrequencyMhz;
    int gpuLoadPercent;
    int gpuTemperatureMilliCelsius;
}
