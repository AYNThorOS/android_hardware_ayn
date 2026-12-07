/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package vendor.ayn.hardware.handheld;

@VintfStability
parcelable CpuCluster {
    /** cpufreq policy number (its first CPU). */
    int policy;
    int[] cpus;
    /** Ascending. */
    int[] availableFrequenciesKhz;
    /** The Advanced cap, or 0 for none. */
    int maxFrequencyCapKhz;
}
