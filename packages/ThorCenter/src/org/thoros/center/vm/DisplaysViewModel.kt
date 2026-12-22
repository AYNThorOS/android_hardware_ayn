/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.vm

import android.app.Application
import android.content.res.Resources
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.android.internal.R as InternalR
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.thoros.center.R
import org.thoros.center.ThorSettings
import org.thoros.center.displays.BottomRefreshRate
import org.thoros.center.displays.Brightness
import org.thoros.center.displays.ControllerFocus
import org.thoros.center.displays.Screen
import org.thoros.center.displays.Screens
import org.thoros.center.ui.UiMessages

enum class RefreshMode {
    STANDARD,
    MAX,
    ADAPTIVE,
}

class DisplaysViewModel(application: Application) : AndroidViewModel(application) {
    data class State(
        val loaded: Boolean = false,
        val dual: Boolean = false,
        val linked: Boolean = true,
        val topDisplayId: Int? = null,
        val bottomDisplayId: Int? = null,
        val topBrightness: Float = 50f,
        val bottomBrightness: Float = 50f,
        /** Highest refresh rate of the top screen, rounded. */
        val maxRefresh: Int = STANDARD_REFRESH,
        val refresh: RefreshMode = RefreshMode.ADAPTIVE,
        /** Rates the bottom screen offers at its current resolution; empty while it is off. */
        val bottomRates: List<Int> = emptyList(),
        /** The bottom screen's preferred rate, or its current rate when none was chosen. */
        val bottomRefresh: Int? = null,
        val controllerFocus: String = ControllerFocus.FREE,
    )

    private val app = application
    private val cr = application.contentResolver
    private val brightness = Brightness(application)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** thoros_screen_mode, observed only while the pane is visible. */
    val screenMode: StateFlow<Int> =
        ThorSettings.intFlow(cr, ThorSettings.SCREEN_MODE, ThorSettings.SCREEN_MODE_BOTH)
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(0),
                ThorSettings.SCREEN_MODE_BOTH,
            )

    /** thoros_ime_on_secondary_display, observed only while the pane is visible. */
    val keyboardOnBottom: StateFlow<Boolean> =
        settingFlow(ThorSettings.KEYBOARD_ON_BOTTOM, ThorSettings.KEYBOARD_ON_BOTTOM_DEFAULT)

    /** thoros_force_landscape, observed only while the pane is visible. */
    val forceLandscape: StateFlow<Boolean> = settingFlow(ThorSettings.FORCE_LANDSCAPE)

    private fun settingFlow(key: String, def: Int = 0): StateFlow<Boolean> =
        ThorSettings.intFlow(cr, key, def)
            .map { it != 0 }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(0), def != 0)

    /** Increments when a display is added or removed, observed only while visible. */
    val displayGeneration: StateFlow<Int> =
        callbackFlow {
                val displayManager = app.getSystemService(DisplayManager::class.java)
                var generation = 0
                val listener =
                    object : DisplayManager.DisplayListener {
                        override fun onDisplayAdded(displayId: Int) {
                            trySend(++generation)
                        }

                        override fun onDisplayRemoved(displayId: Int) {
                            trySend(++generation)
                        }

                        // Fires on every refresh rate switch; nothing to do here.
                        override fun onDisplayChanged(displayId: Int) {}
                    }
                displayManager?.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
                awaitClose { displayManager?.unregisterDisplayListener(listener) }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(0), 0)

    private var brightnessJob: Job? = null

    fun refresh() {
        viewModelScope.launch {
            _state.value =
                withContext(Dispatchers.IO) {
                    val top = Screens.displayFor(app, Screen.TOP)
                    val bottom = Screens.displayFor(app, Screen.BOTTOM)
                    val maxRefresh =
                        top?.supportedModes?.maxOfOrNull { it.refreshRate }?.roundToInt()
                            ?: STANDARD_REFRESH
                    State(
                        loaded = true,
                        dual = Screens.isDualScreenDevice(app),
                        linked = ThorSettings.getInt(cr, ThorSettings.BRIGHTNESS_LINK, 1) != 0,
                        topDisplayId = top?.displayId,
                        bottomDisplayId = bottom?.displayId,
                        topBrightness = top?.let { brightness.get(it.displayId) } ?: 50f,
                        bottomBrightness = bottom?.let { brightness.get(it.displayId) } ?: 50f,
                        maxRefresh = maxRefresh,
                        refresh = readRefreshMode(maxRefresh),
                        bottomRates =
                            bottom?.let { BottomRefreshRate.supportedRates(it) }.orEmpty(),
                        bottomRefresh = bottom?.let { BottomRefreshRate.get(it) },
                        controllerFocus = ControllerFocus.get(app),
                    )
                }
        }
    }

    fun setScreenMode(mode: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            if (!ThorSettings.putInt(cr, ThorSettings.SCREEN_MODE, mode)) {
                UiMessages.post(R.string.error_apply)
            }
        }
    }

    fun setLinked(linked: Boolean) {
        _state.update { it.copy(linked = linked) }
        viewModelScope.launch(Dispatchers.IO) {
            ThorSettings.putInt(cr, ThorSettings.BRIGHTNESS_LINK, if (linked) 1 else 0)
        }
    }

    /** Sets the brightness of [screen]; when linked, the other screen follows (same nits). */
    fun setBrightness(screen: Screen, percent: Float) {
        val s = _state.value
        val id = (if (screen == Screen.TOP) s.topDisplayId else s.bottomDisplayId) ?: return
        val otherId = if (screen == Screen.TOP) s.bottomDisplayId else s.topDisplayId
        _state.update {
            if (screen == Screen.TOP) it.copy(topBrightness = percent)
            else it.copy(bottomBrightness = percent)
        }
        brightnessJob?.cancel()
        brightnessJob =
            viewModelScope.launch {
                val other =
                    withContext(Dispatchers.IO) {
                        if (s.linked && otherId != null) {
                            brightness.setLinked(id, otherId, percent)
                        } else {
                            brightness.set(id, percent)
                            null
                        }
                    }
                if (other != null) {
                    _state.update {
                        if (screen == Screen.TOP) it.copy(bottomBrightness = other)
                        else it.copy(topBrightness = other)
                    }
                }
            }
    }

    fun setRefreshMode(mode: RefreshMode) {
        _state.update { it.copy(refresh = mode) }
        viewModelScope.launch(Dispatchers.IO) {
            // Same keys as Settings > Display (smooth display / minimum refresh rate). They apply
            // to every display: Standard caps the bottom screen at 60 Hz and Max holds it at its
            // highest rate; only Adaptive leaves it at its own preferred rate.
            val (peak, min) =
                when (mode) {
                    RefreshMode.STANDARD -> STANDARD_REFRESH.toFloat() to 0f
                    RefreshMode.MAX -> Float.POSITIVE_INFINITY to Float.POSITIVE_INFINITY
                    RefreshMode.ADAPTIVE -> Float.POSITIVE_INFINITY to 0f
                }
            Settings.System.putFloat(cr, Settings.System.PEAK_REFRESH_RATE, peak)
            Settings.System.putFloat(cr, Settings.System.MIN_REFRESH_RATE, min)
        }
    }

    /** Sets the bottom screen's preferred refresh rate; DisplayManager persists it. */
    fun setBottomRefresh(hz: Int) {
        val previous = _state.value.bottomRefresh
        _state.update { it.copy(bottomRefresh = hz) }
        viewModelScope.launch(Dispatchers.IO) {
            val bottom = Screens.displayFor(app, Screen.BOTTOM)
            if (bottom == null || !BottomRefreshRate.set(bottom, hz)) {
                _state.update { it.copy(bottomRefresh = previous) }
                UiMessages.post(R.string.error_apply)
            }
        }
    }

    fun setKeyboardOnBottom(enabled: Boolean) = putSetting(ThorSettings.KEYBOARD_ON_BOTTOM, enabled)

    fun setForceLandscape(enabled: Boolean) = putSetting(ThorSettings.FORCE_LANDSCAPE, enabled)

    private fun putSetting(key: String, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            if (!ThorSettings.putInt(cr, key, if (enabled) 1 else 0)) {
                UiMessages.post(R.string.error_apply)
            }
        }
    }

    fun setControllerFocus(value: String) {
        _state.update { it.copy(controllerFocus = value) }
        viewModelScope.launch(Dispatchers.IO) { ControllerFocus.set(app, value) }
    }

    private fun readRefreshMode(maxRefresh: Int): RefreshMode {
        val defaultPeak =
            Resources.getSystem()
                .getInteger(InternalR.integer.config_defaultPeakRefreshRate)
                .toFloat()
                .takeIf { it > 0f } ?: Float.POSITIVE_INFINITY
        val peak = Settings.System.getFloat(cr, Settings.System.PEAK_REFRESH_RATE, defaultPeak)
        val min = Settings.System.getFloat(cr, Settings.System.MIN_REFRESH_RATE, 0f)
        return when {
            peak < STANDARD_REFRESH + 0.5f -> RefreshMode.STANDARD
            min >= maxRefresh - 0.5f -> RefreshMode.MAX
            else -> RefreshMode.ADAPTIVE
        }
    }

    companion object {
        const val STANDARD_REFRESH = 60
    }
}
