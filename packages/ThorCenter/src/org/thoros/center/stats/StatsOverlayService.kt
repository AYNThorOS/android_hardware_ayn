/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.stats

import android.app.ActivityTaskManager
import android.app.TaskStackListener
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.SurfaceControl
import android.view.ViewGroup
import android.view.ViewRootImpl
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.thoros.center.ThorSettings
import org.thoros.center.displays.Screen
import org.thoros.center.displays.Screens
import org.thoros.center.ui.ThorTheme

/**
 * The performance overlay ([ThorSettings.STATS_OVERLAY]): the Compact or Standard HUD in a
 * corner of the top screen, or the dashboard on the bottom screen, which falls back to the
 * Standard HUD on top while the bottom screen is off or blanked, and steps aside while Thor
 * Center (the quick panel, mirror, touch mapping) is open on it.
 *
 * The windows are application overlays (the system UID may add them) that can't be touched or
 * focused, so the game keeps its input and the controller, and trusted, so they don't block the
 * game's touches either. Their surfaces skip screenshots, and so screen recordings, which mirror
 * the screen the same way.
 *
 * Started by KeyHandler in system_server whenever the setting turns on (and at boot); stops
 * itself when it turns off.
 */
class StatsOverlayService : LifecycleService(), SavedStateRegistryOwner {
    private val savedStateController = SavedStateRegistryController.create(this)
    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    private val handler = Handler(Looper.getMainLooper())
    private val displayManager by lazy { getSystemService(DisplayManager::class.java) }

    /** Bumped when displays or the bottom screen's tasks change, to apply again. */
    private val changes = MutableStateFlow(0)

    private var top: Overlay? = null
    private var bottom: Overlay? = null

    /** The top HUD's style, Compact or Standard; read by its composition. */
    private val topStyle = mutableIntStateOf(ThorSettings.STATS_STANDARD)

    private val displayListener =
        object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = changed()

            override fun onDisplayRemoved(displayId: Int) = changed()

            override fun onDisplayChanged(displayId: Int) = changed()
        }

    private val taskStackListener =
        object : TaskStackListener() {
            override fun onTaskStackChanged() {
                handler.post { changed() }
            }
        }

    private class Overlay(
        val windowManager: WindowManager,
        val view: ComposeView,
        val displayId: Int,
        var params: WindowManager.LayoutParams,
    )

    override fun onCreate() {
        // Before ON_CREATE, which LifecycleService dispatches from super.onCreate().
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        super.onCreate()
        displayManager?.registerDisplayListener(displayListener, handler)
        try {
            ActivityTaskManager.getService().registerTaskStackListener(taskStackListener)
        } catch (e: Exception) {
            Log.w(TAG, "Can't watch the tasks", e)
        }
        val cr = contentResolver
        lifecycleScope.launch {
            combine(
                    ThorSettings.intFlow(cr, ThorSettings.STATS_OVERLAY, ThorSettings.STATS_OFF),
                    ThorSettings.intFlow(cr, ThorSettings.STATS_CORNER, ThorSettings.CORNER_TOP_LEFT),
                    ThorSettings.intFlow(cr, ThorSettings.SCREEN_MODE, ThorSettings.SCREEN_MODE_BOTH),
                    ThorSettings.intFlow(cr, ThorSettings.BOTTOM_BLANK, 0),
                    changes,
                ) { style, corner, screenMode, blank, _ -> Config(style, corner, screenMode, blank) }
                .collect { applyConfig(it) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        return START_STICKY
    }

    override fun onDestroy() {
        removeTop()
        removeBottom()
        displayManager?.unregisterDisplayListener(displayListener)
        try {
            ActivityTaskManager.getService().unregisterTaskStackListener(taskStackListener)
        } catch (e: Exception) {
            Log.w(TAG, "Can't stop watching the tasks", e)
        }
        super.onDestroy()
    }

    private fun changed() {
        changes.value++
    }

    private data class Config(val style: Int, val corner: Int, val screenMode: Int, val blank: Int)

    private fun applyConfig(config: Config) {
        if (config.style == ThorSettings.STATS_OFF) {
            removeTop()
            removeBottom()
            stopSelf()
            return
        }
        val bottomDisplay =
            Screens.displayFor(this, Screen.BOTTOM)?.takeIf {
                it.displayId != Display.DEFAULT_DISPLAY &&
                    config.screenMode == ThorSettings.SCREEN_MODE_BOTH &&
                    config.blank == 0 &&
                    it.state != Display.STATE_OFF
            }
        val onBottom = config.style == ThorSettings.STATS_BOTTOM && bottomDisplay != null
        val topHud =
            when (config.style) {
                ThorSettings.STATS_COMPACT -> ThorSettings.STATS_COMPACT
                ThorSettings.STATS_BOTTOM -> if (onBottom) null else ThorSettings.STATS_STANDARD
                else -> ThorSettings.STATS_STANDARD
            }

        if (topHud != null) {
            topStyle.intValue = topHud
            showTop(config.corner)
        } else {
            removeTop()
        }

        if (onBottom && bottomDisplay != null && !thorCenterOn(bottomDisplay.displayId)) {
            showBottom(bottomDisplay)
        } else {
            removeBottom()
        }
    }

    private fun showTop(corner: Int) {
        val params = overlayParams(fullScreen = false, corner = corner)
        top?.let {
            if (it.params.gravity != params.gravity) {
                it.params = params
                it.windowManager.updateViewLayout(it.view, params)
            }
            return
        }
        val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY) ?: return
        top =
            addOverlay(display, params) {
                val history by
                    remember { StatsSampler.history(applicationContext) }.collectAsState(null)
                val sample = history?.latest
                if (topStyle.intValue == ThorSettings.STATS_COMPACT) {
                    CompactHud(sample)
                } else {
                    StandardHud(sample)
                }
            }
    }

    private fun showBottom(display: Display) {
        bottom?.let {
            if (it.displayId == display.displayId) return
            removeBottom()
        }
        bottom =
            addOverlay(display, overlayParams(fullScreen = true, corner = 0)) {
                val history by
                    remember { StatsSampler.history(applicationContext) }.collectAsState(null)
                BottomDashboard(history)
            }
    }

    private fun removeTop() {
        top?.let(::remove)
        top = null
    }

    private fun removeBottom() {
        bottom?.let(::remove)
        bottom = null
    }

    private fun remove(overlay: Overlay) {
        try {
            overlay.windowManager.removeViewImmediate(overlay.view)
        } catch (e: IllegalArgumentException) {
            // Its display went away with it.
        }
    }

    private fun addOverlay(
        display: Display,
        params: WindowManager.LayoutParams,
        content: @Composable () -> Unit,
    ): Overlay? {
        val context: Context =
            createWindowContext(display, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        val wm = context.getSystemService(WindowManager::class.java) ?: return null
        val view =
            ComposeView(context).apply {
                setViewTreeLifecycleOwner(this@StatsOverlayService)
                setViewTreeSavedStateRegistryOwner(this@StatsOverlayService)
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setContent { ThorTheme { content() } }
            }
        try {
            wm.addView(view, params)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Can't show the overlay on display ${display.displayId}", e)
            return null
        }
        view.viewRootImpl?.let(::skipScreenshots)
        return Overlay(wm, view, display.displayId, params)
    }

    /** Keeps the overlay out of screenshots and screen recordings (mirrors). */
    private fun skipScreenshots(root: ViewRootImpl) {
        root.addSurfaceChangedCallback(
            object : ViewRootImpl.SurfaceChangedCallback {
                override fun surfaceCreated(t: SurfaceControl.Transaction) {
                    t.setSkipScreenshot(root.surfaceControl, true)
                }

                override fun surfaceReplaced(t: SurfaceControl.Transaction) {
                    t.setSkipScreenshot(root.surfaceControl, true)
                }

                override fun surfaceDestroyed() {}
            }
        )
    }

    private fun overlayParams(fullScreen: Boolean, corner: Int): WindowManager.LayoutParams {
        val size =
            if (fullScreen) ViewGroup.LayoutParams.MATCH_PARENT
            else ViewGroup.LayoutParams.WRAP_CONTENT
        return WindowManager.LayoutParams(
                size,
                size,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            )
            .apply {
                title = if (fullScreen) "ThorStatsDashboard" else "ThorStatsOverlay"
                gravity = cornerGravity(corner)
                if (!fullScreen) {
                    val margin = (MARGIN_DP * resources.displayMetrics.density).toInt()
                    x = margin
                    y = margin
                }
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                fitInsetsTypes = 0
                // Not counted as obscuring the game, so its touches aren't blocked.
                setTrustedOverlay()
            }
    }

    private fun cornerGravity(corner: Int): Int =
        when (corner) {
            ThorSettings.CORNER_TOP_RIGHT -> Gravity.TOP or Gravity.END
            ThorSettings.CORNER_BOTTOM_LEFT -> Gravity.BOTTOM or Gravity.START
            ThorSettings.CORNER_BOTTOM_RIGHT -> Gravity.BOTTOM or Gravity.END
            else -> Gravity.TOP or Gravity.START
        }

    /** Whether one of Thor Center's own screens is in front on [displayId]. */
    private fun thorCenterOn(displayId: Int): Boolean =
        try {
            ActivityTaskManager.getService()
                .getAllRootTaskInfosOnDisplay(displayId)
                .firstOrNull { it.visible }
                ?.topActivity
                ?.packageName == packageName
        } catch (e: Exception) {
            Log.w(TAG, "Can't list the bottom screen's tasks", e)
            false
        }

    companion object {
        private const val TAG = "ThorStatsOverlay"
        private const val MARGIN_DP = 8

        /** Starts the service if the overlay is on; it stops itself otherwise. */
        fun startIfEnabled(context: Context) {
            if (
                ThorSettings.getInt(
                    context.contentResolver,
                    ThorSettings.STATS_OVERLAY,
                    ThorSettings.STATS_OFF,
                ) != ThorSettings.STATS_OFF
            ) {
                context.startService(Intent(context, StatsOverlayService::class.java))
            }
        }
    }
}
