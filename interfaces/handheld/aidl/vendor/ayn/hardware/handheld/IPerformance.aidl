/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package vendor.ayn.hardware.handheld;

import vendor.ayn.hardware.handheld.CpuCluster;
import vendor.ayn.hardware.handheld.NpuState;
import vendor.ayn.hardware.handheld.PerformanceProfile;
import vendor.ayn.hardware.handheld.SystemStatus;

/**
 * Profiles and the Advanced clock caps. The caps only lower maximum clocks
 * within what cpufreq and KGSL report; nothing is overclocked or undervolted.
 * Advanced settings are applied 60 s after boot completes, and are reset
 * if the device restarts twice in a row before they have been applied for
 * two minutes (crash guard).
 *
 * The NPU (the Hexagon compute DSP) is off by default: it is a subset part
 * on this chip and computes wrong results on some units. Switched on, it is
 * started now and again at every boot once boot completes. It is switched
 * off if the device restarts before it has run for 30 s (crash guard).
 */
@VintfStability
interface IPerformance {
    PerformanceProfile getProfile();
    void setProfile(in PerformanceProfile profile);

    CpuCluster[] getCpuClusters();
    /** 0 removes the cap; otherwise one of the cluster's available frequencies. */
    void setCpuMaxFrequencyCap(int policy, int frequencyKhz);

    /** Ascending. */
    int[] getGpuAvailableFrequenciesMhz();
    /** 0 for none. */
    int getGpuMaxFrequencyCapMhz();
    void setGpuMaxFrequencyCap(int frequencyMhz);

    /** True if the crash guard reset the Advanced settings at this boot. */
    boolean wasAdvancedResetByCrashGuard();
    /** Removes every Advanced cap. */
    void resetAdvanced();

    SystemStatus getStatus();

    /** The saved NPU switch. */
    boolean isNpuEnabled();
    /**
     * Saves the switch and starts or stops the NPU. EX_UNSUPPORTED_OPERATION
     * if the state is UNAVAILABLE; EX_ILLEGAL_STATE if it did not start (the
     * switch is then saved off).
     */
    void setNpuEnabled(boolean enabled);
    NpuState getNpuState();
    /** True if the crash guard switched the NPU off at this boot. */
    boolean wasNpuDisabledByCrashGuard();
}
