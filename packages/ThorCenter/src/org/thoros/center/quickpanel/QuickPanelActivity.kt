/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.quickpanel

import android.app.ActivityOptions
import android.app.ActivityTaskManager
import android.app.WindowConfiguration
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.RemoteException
import android.util.Log
import android.view.Display
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.android.internal.util.ScreenshotHelper
import com.android.internal.util.ScreenshotRequest
import org.thoros.center.MainActivity
import org.thoros.center.TaskSwap
import org.thoros.center.ThorSettings
import org.thoros.center.mapper.MapperActivity
import org.thoros.center.mirror.MirrorActivity
import org.thoros.center.profiles.GameProfile
import org.thoros.center.profiles.GameProfiles
import org.thoros.center.ui.Pane
import org.thoros.center.displays.AppScreens
import org.thoros.center.displays.Screen
import org.thoros.center.displays.Screens
import org.thoros.center.ui.ThorTheme
import org.thoros.center.ui.components.HintHost
import org.thoros.center.ui.components.PadInput
import org.thoros.center.ui.components.SystemBars

/**
 * The quick panel: a few settings and actions for the app on the other screen, opened by a short
 * press of the AYN button (KeyHandler). It opens on the bottom screen, so the game keeps the top
 * one; with the bottom screen off it is a sheet over the app on the top screen.
 *
 * It closes with Back, B, another AYN press (a new intent), or after an action. L2 and R2 change
 * the brightness, X takes a screenshot and Y opens Thor Center, as its hint bar says. When it closes,
 * the display that had focus before gets it back, so the controller returns to the game.
 */
class QuickPanelActivity : ComponentActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private val hints = HintHost()
    private val pad = PadInput { button, repeat -> hints.dispatch(button, repeat) }

    /** The display that was focused when the AYN button was pressed. */
    private var returnDisplayId = Display.INVALID_DISPLAY
    private var closing = false

    /**
     * Turning the other screen on (Screens) starts its home, which takes the focus: the panel
     * takes it back, so B and the controller still reach it.
     */
    private val displayListener =
        object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {
                handler.removeCallbacks(refocus)
                handler.postDelayed(refocus, REFOCUS_DELAY_MS)
            }

            override fun onDisplayRemoved(displayId: Int) {}

            override fun onDisplayChanged(displayId: Int) {}
        }

    private val refocus = Runnable {
        if (!closing) display?.displayId?.let(::focusTopTask)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        returnDisplayId = intent.getIntExtra(EXTRA_RETURN_DISPLAY, Display.INVALID_DISPLAY)
        // With predictive back, onBackPressed isn't called: the system would just finish the
        // panel and leave the focus here.
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() = close()
            },
        )
        getSystemService(DisplayManager::class.java)?.registerDisplayListener(displayListener, handler)
        val here = Screens.screenOf(this, display)
        setContent {
            ThorTheme {
                QuickPanel(
                    sheet = here == Screen.TOP,
                    here = here,
                    findApp = ::findApp,
                    actions =
                        PanelActions(
                            onMove = ::moveApp,
                            onSwap = ::swap,
                            onScreenshot = ::screenshot,
                            onOpenThorCenter = { openThorCenter() },
                            onGameProfile = ::openGameProfile,
                            onBlankBottom = ::blankBottom,
                            onMirror = ::mirror,
                            onMapping = ::mapping,
                            onScreenOff = { close() },
                        ),
                    hints = hints,
                    onClose = { close() },
                )
            }
        }
        SystemBars.hideNavigation(window)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // The hint bar stands in for the navigation bar.
        if (hasFocus) SystemBars.hideNavigation(window)
        // A Presentation shown over the open panel takes the focus without stopping it.
        else if (!closing) {
            handler.removeCallbacks(hiddenCheck)
            handler.postDelayed(hiddenCheck, HIDDEN_CHECK_MS)
        }
    }

    override fun onDestroy() {
        getSystemService(DisplayManager::class.java)?.unregisterDisplayListener(displayListener)
        handler.removeCallbacks(refocus)
        handler.removeCallbacks(hiddenCheck)
        handler.removeCallbacks(stoppedCheck)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(hiddenCheck)
        handler.postDelayed(hiddenCheck, HIDDEN_CHECK_MS)
    }

    override fun onPause() {
        handler.removeCallbacks(hiddenCheck)
        super.onPause()
    }

    /**
     * An app's Presentation covers every activity on its screen, yet they stay resumed: the panel
     * would keep that screen's focus and the controller from the game without being seen. Close.
     */
    private val hiddenCheck = Runnable {
        if (closing || isFinishing) return@Runnable
        val displayId = display?.displayId ?: return@Runnable
        val tasks =
            try {
                ActivityTaskManager.getService().getAllRootTaskInfosOnDisplay(displayId)
            } catch (e: RemoteException) {
                return@Runnable
            } catch (e: RuntimeException) {
                return@Runnable
            }
        val own = tasks.firstOrNull { it.taskId == taskId } ?: return@Runnable
        if (!own.visible && isPresenting(displayId)) moveToOtherScreen(displayId)
    }

    /** The other built-in screen than [displayId]. */
    private fun otherScreenOf(displayId: Int): Int {
        val here = Screens.screenOf(this, getSystemService(DisplayManager::class.java)?.getDisplay(displayId))
        val other = if (here == Screen.TOP) Screen.BOTTOM else Screen.TOP
        return Screens.displayFor(this, other)?.displayId ?: Display.INVALID_DISPLAY
    }

    /** Whether nothing on [displayId] can be seen: an app's Presentation covers it. */
    private fun isPresenting(displayId: Int): Boolean {
        val tasks =
            try {
                ActivityTaskManager.getService().getAllRootTaskInfosOnDisplay(displayId)
            } catch (e: RemoteException) {
                return false
            } catch (e: RuntimeException) {
                return false
            }
        return tasks.isNotEmpty() && tasks.none { it.visible }
    }

    override fun onStop() {
        super.onStop()
        // Stopped without being closed: hidden (an app's Presentation covers its screen, another
        // app opened over it, or the screen went off). Don't keep that screen's focus, and the
        // controller, from the game.
        if (!closing && !isChangingConfigurations) {
            handler.removeCallbacks(stoppedCheck)
            handler.postDelayed(stoppedCheck, STOPPED_CHECK_MS)
        }
    }

    override fun onStart() {
        super.onStart()
        handler.removeCallbacks(stoppedCheck)
    }

    /** Once the task's visibility has settled after onStop. */
    private val stoppedCheck = Runnable {
        if (closing || isFinishing) return@Runnable
        val displayId = display?.displayId ?: Display.INVALID_DISPLAY
        if (displayId != Display.INVALID_DISPLAY && isPresenting(displayId)) {
            moveToOtherScreen(displayId)
        } else {
            close(Display.INVALID_DISPLAY)
        }
    }

    /**
     * A Presentation covers the panel's screen: show the panel on the other one, where the
     * presenting app's activity is. Closing it then gives that app the focus back.
     */
    private fun moveToOtherScreen(displayId: Int) {
        val otherId = otherScreenOf(displayId)
        if (otherId == Display.INVALID_DISPLAY) {
            close(Display.INVALID_DISPLAY)
            return
        }
        Log.i(TAG, "Covered on display $displayId, moving to $otherId")
        if (returnDisplayId == displayId) returnDisplayId = otherId
        try {
            ActivityTaskManager.getService().moveRootTaskToDisplay(taskId, otherId)
        } catch (e: RemoteException) {
            close(otherId)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Can't move the panel", e)
            close(otherId)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Another AYN press while the panel is open.
        close()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BUTTON_B) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) close()
            return true
        }
        // L2 / R2 brightness, X screenshot, Y Thor Center (the hint bar's).
        return pad.onKey(event) || super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        pad.onMotion(event)
        return super.dispatchGenericMotionEvent(event)
    }

    /**
     * Finishes and gives the focus back to [focusDisplayId] (the previous one by default), also
     * when that is the panel's own display: the other screen may have taken it meanwhile.
     */
    private fun close(focusDisplayId: Int = returnDisplayId) {
        if (closing) return
        closing = true
        handler.removeCallbacks(refocus)
        // finish() is synchronous in the system: the panel is no longer the top task after it.
        finish()
        if (focusDisplayId == Display.INVALID_DISPLAY) return
        // A screen a Presentation covers only shows that: its app's activity, which takes the
        // controller, is on the other one.
        focusTopTask(
            if (isPresenting(focusDisplayId)) otherScreenOf(focusDisplayId).takeIf {
                it != Display.INVALID_DISPLAY
            } ?: focusDisplayId
            else focusDisplayId
        )
    }

    private fun focusTopTask(displayId: Int) {
        try {
            ActivityTaskManager.getService().focusTopTask(displayId)
        } catch (e: RemoteException) {
            Log.w(TAG, "Can't move the focus", e)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Can't move the focus", e)
        }
    }

    /** The visible app task on top of [displayId], other than Thor Center's. */
    private fun topAppTask(displayId: Int): ActivityTaskManager.RootTaskInfo? {
        val tasks =
            try {
                ActivityTaskManager.getService().getAllRootTaskInfosOnDisplay(displayId)
            } catch (e: RemoteException) {
                return null
            } catch (e: RuntimeException) {
                Log.w(TAG, "Can't list the tasks", e)
                return null
            }
        return tasks.firstOrNull {
            it.visible &&
                it.activityType == WindowConfiguration.ACTIVITY_TYPE_STANDARD &&
                it.topActivity != null &&
                it.topActivity?.packageName != packageName
        }
    }

    /** The app the panel acts on: the top app of the other screen, else the one under the sheet. */
    private fun findApp(): PanelApp? {
        val here = Screens.screenOf(this, display)
        val other = if (here == Screen.TOP) Screen.BOTTOM else Screen.TOP
        // A blanked screen (thoros_bottom_blank) is off: its app isn't the one in front.
        val otherDisplay = Screens.displayFor(this, other)?.takeIf { it.state != Display.STATE_OFF }
        // The other screen's app, else the one under the sheet: also when the other screen shows
        // an app's Presentation, which leaves no visible task there.
        val task =
            listOfNotNull(otherDisplay, display).firstNotNullOfOrNull { topAppTask(it.displayId) }
                ?: return null
        val component = task.topActivity ?: return null
        val appDisplay =
            getSystemService(DisplayManager::class.java)?.getDisplay(task.displayId) ?: return null
        val pm = packageManager
        val (label, icon) =
            try {
                val info = pm.getActivityInfo(component, 0)
                info.loadLabel(pm).toString() to info.loadIcon(pm)?.let(::toBitmap)
            } catch (e: Exception) {
                component.packageName to null
            }
        return PanelApp(
            taskId = task.taskId,
            packageName = component.packageName,
            displayId = appDisplay.displayId,
            label = label,
            icon = icon,
            screen = Screens.screenOf(this, appDisplay),
            // Moving brings the app to the panel's screen: not when it is already there.
            canMove = otherDisplay != null && appDisplay.displayId != display?.displayId,
        )
    }

    private fun toBitmap(drawable: Drawable): Bitmap {
        val size = (ICON_SIZE_DP * resources.displayMetrics.density).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(Canvas(bitmap))
        return bitmap
    }

    /** Moves [app] to this screen, then closes: the app lands where the panel was. */
    private fun moveApp(app: PanelApp) {
        val here = display?.displayId ?: return
        try {
            ActivityTaskManager.getService().moveRootTaskToDisplay(app.taskId, here)
        } catch (e: RemoteException) {
            Log.w(TAG, "Can't move the task", e)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Can't move the task", e)
        }
        close(here)
    }

    /** Closes, then takes a screenshot of the app's screen once the panel is gone. */
    private fun screenshot(app: PanelApp?) {
        val displayId =
            app?.displayId
                ?: Screens.displayFor(this, Screen.TOP)?.displayId
                ?: Display.DEFAULT_DISPLAY
        close()
        val context = applicationContext
        handler.postDelayed(
            {
                val request =
                    ScreenshotRequest.Builder(
                            WindowManager.TAKE_SCREENSHOT_FULLSCREEN,
                            WindowManager.ScreenshotSource.SCREENSHOT_OTHER,
                        )
                        .setDisplayId(displayId)
                        .build()
                ScreenshotHelper(context).takeScreenshot(request, handler, null)
            },
            SCREENSHOT_DELAY_MS,
        )
    }

    private fun openThorCenter(game: String? = null) {
        val options = ActivityOptions.makeBasic()
        // Thor Center opens on the panel's screen, unless it is pinned to a screen that is on.
        // The pin has to be named here: a launch from the panel otherwise lands (and moves an open
        // Thor Center) on the panel's screen.
        val pinned = AppScreens.load(contentResolver)[packageName]?.let { Screens.displayFor(this, it) }
        (pinned ?: display)?.let { options.setLaunchDisplayId(it.displayId) }
        closing = true
        finish()
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        game?.let {
            intent.putExtra(MainActivity.EXTRA_PANE, Pane.GAMES.key)
            intent.putExtra(MainActivity.EXTRA_GAME, it)
        }
        startActivity(intent, options.toBundle())
    }

    /** Opens Thor Center on [app]'s game profile, making one if it has none. */
    private fun openGameProfile(app: PanelApp) {
        if (GameProfiles.get(contentResolver, app.packageName) == null) {
            GameProfiles.put(contentResolver, app.packageName, GameProfile())
        }
        openThorCenter(app.packageName)
    }

    /** Swaps the apps of the two screens, then closes: the game keeps the controller. */
    private fun swap() {
        closing = true
        handler.removeCallbacks(refocus)
        finish()
        TaskSwap.swap(applicationContext)
    }

    /** Blanks the bottom screen (or lights it again), then closes. */
    private fun blankBottom(blank: Boolean) {
        ThorSettings.putInt(contentResolver, ThorSettings.BOTTOM_BLANK, if (blank) 1 else 0)
        close()
    }

    /** Closes the mirror if it is open, else opens the region picker for [app]'s game. */
    private fun mirror(app: PanelApp?) {
        if (MirrorActivity.isOpen) {
            MirrorActivity.close(this)
            close()
            return
        }
        val pkg = app?.packageName
        val saved = pkg?.let { GameProfiles.get(contentResolver, it)?.mirror }
        closing = true
        handler.removeCallbacks(refocus)
        finish()
        MirrorActivity.pick(applicationContext, pkg, saved)
    }

    /** Opens the touch mapper editor for [app]'s game. */
    private fun mapping(app: PanelApp) {
        closing = true
        handler.removeCallbacks(refocus)
        finish()
        MapperActivity.open(applicationContext, app.packageName)
    }

    companion object {
        private const val TAG = "ThorQuickPanel"

        /** After the open transition, when the task's visibility is settled. */
        private const val HIDDEN_CHECK_MS = 700L

        /** After onStop, when a Presentation that stopped the panel shows. */
        private const val STOPPED_CHECK_MS = 300L

        /** int: the display that had focus when the panel was opened. Set by KeyHandler. */
        const val EXTRA_RETURN_DISPLAY = "org.thoros.center.extra.RETURN_DISPLAY"

        /** Long enough for the panel's exit animation. */
        private const val SCREENSHOT_DELAY_MS = 350L

        private const val ICON_SIZE_DP = 40

        /** Long enough for the other screen's home to start. */
        private const val REFOCUS_DELAY_MS = 800L
    }
}
