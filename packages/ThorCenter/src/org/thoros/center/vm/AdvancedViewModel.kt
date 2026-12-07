/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.vm

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.thoros.center.R
import org.thoros.center.hal.Handheld
import org.thoros.center.ui.UiMessages

data class ClusterState(
    val policy: Int,
    val cpuCount: Int,
    /** Ascending. */
    val frequenciesKhz: List<Int>,
    /** Index into [frequenciesKhz]; the last one means no cap. */
    val index: Int,
) {
    val isUncapped: Boolean
        get() = index >= frequenciesKhz.size - 1
}

data class GpuState(val frequenciesMhz: List<Int>, val index: Int) {
    val isUncapped: Boolean
        get() = index >= frequenciesMhz.size - 1
}

class AdvancedViewModel(application: Application) : AndroidViewModel(application) {
    data class State(
        val accepted: Boolean = false,
        val available: Boolean? = null,
        val clusters: List<ClusterState> = emptyList(),
        val gpu: GpuState? = null,
        val resetByCrashGuard: Boolean = false,
    )

    private val prefs = application.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(State(accepted = prefs.getBoolean(KEY_ACCEPTED, false)))
    val state: StateFlow<State> = _state.asStateFlow()

    private val clusterJobs = mutableMapOf<Int, Job>()
    private var gpuJob: Job? = null

    init {
        refresh()
    }

    fun accept() {
        prefs.edit().putBoolean(KEY_ACCEPTED, true).apply()
        _state.update { it.copy(accepted = true) }
    }

    fun refresh() {
        viewModelScope.launch {
            if (!Handheld.performance.isDeclared()) {
                _state.update { it.copy(available = false) }
                return@launch
            }
            Handheld.performance
                .call { hal ->
                    val clusters =
                        hal.getCpuClusters()
                            .orEmpty()
                            .filter { it.availableFrequenciesKhz?.isNotEmpty() == true }
                            .map { c ->
                                val freqs = c.availableFrequenciesKhz.toList()
                                val cap = c.maxFrequencyCapKhz
                                ClusterState(
                                    policy = c.policy,
                                    cpuCount = c.cpus?.size ?: 0,
                                    frequenciesKhz = freqs,
                                    index = indexOfCap(freqs, cap),
                                )
                            }
                    val gpuFreqs = hal.getGpuAvailableFrequenciesMhz()?.toList().orEmpty()
                    val gpu =
                        if (gpuFreqs.isEmpty()) {
                            null
                        } else {
                            GpuState(gpuFreqs, indexOfCap(gpuFreqs, hal.getGpuMaxFrequencyCapMhz()))
                        }
                    Triple(clusters, gpu, hal.wasAdvancedResetByCrashGuard())
                }
                .onSuccess { (clusters, gpu, reset) ->
                    _state.update {
                        it.copy(
                            available = true,
                            clusters = clusters,
                            gpu = gpu,
                            resetByCrashGuard = reset,
                        )
                    }
                }
                .onFailure { _state.update { it.copy(available = it.available ?: false) } }
        }
    }

    fun stepCluster(policy: Int, delta: Int) {
        val cluster = _state.value.clusters.firstOrNull { it.policy == policy } ?: return
        val index = (cluster.index + delta).coerceIn(0, cluster.frequenciesKhz.size - 1)
        if (index == cluster.index) return
        val updated = cluster.copy(index = index)
        _state.update { s ->
            s.copy(clusters = s.clusters.map { if (it.policy == policy) updated else it })
        }
        val khz = if (updated.isUncapped) 0 else updated.frequenciesKhz[index]
        clusterJobs[policy]?.cancel()
        clusterJobs[policy] =
            viewModelScope.launch {
                delay(WRITE_DEBOUNCE_MS)
                Handheld.performance
                    .call { it.setCpuMaxFrequencyCap(policy, khz) }
                    .onFailure {
                        UiMessages.post(R.string.error_apply)
                        refresh()
                    }
            }
    }

    fun stepGpu(delta: Int) {
        val gpu = _state.value.gpu ?: return
        val index = (gpu.index + delta).coerceIn(0, gpu.frequenciesMhz.size - 1)
        if (index == gpu.index) return
        val updated = gpu.copy(index = index)
        _state.update { it.copy(gpu = updated) }
        val mhz = if (updated.isUncapped) 0 else updated.frequenciesMhz[index]
        gpuJob?.cancel()
        gpuJob =
            viewModelScope.launch {
                delay(WRITE_DEBOUNCE_MS)
                Handheld.performance
                    .call { it.setGpuMaxFrequencyCap(mhz) }
                    .onFailure {
                        UiMessages.post(R.string.error_apply)
                        refresh()
                    }
            }
    }

    fun resetToDefaults() {
        clusterJobs.values.forEach { it.cancel() }
        gpuJob?.cancel()
        viewModelScope.launch {
            Handheld.performance
                .call { it.resetAdvanced() }
                .onSuccess { UiMessages.post(R.string.advanced_reset_done) }
                .onFailure { UiMessages.post(R.string.error_apply) }
            refresh()
        }
    }

    private fun indexOfCap(frequencies: List<Int>, cap: Int): Int {
        if (cap <= 0) return frequencies.size - 1
        val exact = frequencies.indexOf(cap)
        if (exact >= 0) return exact
        // Highest available frequency below the cap.
        return frequencies.indexOfLast { it <= cap }.coerceAtLeast(0)
    }

    companion object {
        private const val PREFS = "thor_center"
        private const val KEY_ACCEPTED = "advanced_accepted"
        private const val WRITE_DEBOUNCE_MS = 300L
    }
}
