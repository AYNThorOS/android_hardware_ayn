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
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.RemoteException
import android.util.Log
import android.view.Display
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.android.internal.util.ScreenshotHelper
import com.android.internal.util.ScreenshotRequest
import org.thoros.center.MainActivity
import org.thoros.center.displays.Screen
import org.thoros.center.displays.Screens
import org.thoros.center.ui.ThorTheme

/**
 * The quick panel: a few settings and actions for the app on the other screen, opened by a short
 * press of the AYN button (KeyHandler). It opens on the bottom screen, so the game keeps the top
 * one; with the bottom screen off it is a sheet over the app on the top screen.
 *
 * It closes with Back, B, another AYN press (a new intent), or after an action. When it closes,
 * the display that had focus before gets it back, so the controller returns to the game.
 */
class QuickPanelActivity : ComponentActivity() {
    private val handler = Handler(Looper.getMainLooper())

    /** The display that was focused when the AYN button was pressed. */
    private var returnDisplayId = Display.INVALID_DISPLAY
    private var closing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        returnDisplayId = intent.getIntExtra(EXTRA_RETURN_DISPLAY, Display.INVALID_DISPLAY)
        val here = Screens.screenOf(this, display)
        setContent {
            ThorTheme {
                QuickPanel(
                    sheet = here == Screen.TOP,
                    here = here,
                    findApp = ::findApp,
                    onMove = ::moveApp,
                    onScreenshot = ::screenshot,
                    onOpenThorCenter = ::openThorCenter,
                    onScreenOff = { close() },
                    onClose = { close() },
                )
            }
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
        return super.dispatchKeyEvent(event)
    }

    @Deprecated("Back closes the panel and gives focus back")
    override fun onBackPressed() {
        close()
    }

    /** Finishes and gives the focus back to [focusDisplayId] (the previous one by default). */
    private fun close(focusDisplayId: Int = returnDisplayId) {
        if (closing) return
        closing = true
        finish()
        val here = display?.displayId ?: Display.INVALID_DISPLAY
        if (focusDisplayId != Display.INVALID_DISPLAY && focusDisplayId != here) {
            try {
                ActivityTaskManager.getService().focusTopTask(focusDisplayId)
            } catch (e: RemoteException) {
                Log.w(TAG, "Can't give the focus back", e)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Can't give the focus back", e)
            }
        }
    }

    /** The app the panel acts on: the top app of the other screen, else the one under the sheet. */
    private fun findApp(): PanelApp? {
        val here = Screens.screenOf(this, display)
        val other = if (here == Screen.TOP) Screen.BOTTOM else Screen.TOP
        val otherDisplay = Screens.displayFor(this, other)
        val display = otherDisplay ?: display ?: return null
        val tasks =
            try {
                ActivityTaskManager.getService().getAllRootTaskInfosOnDisplay(display.displayId)
            } catch (e: RemoteException) {
                return null
            } catch (e: RuntimeException) {
                Log.w(TAG, "Can't list the tasks", e)
                return null
            }
        val task =
            tasks.firstOrNull {
                it.visible &&
                    it.activityType == WindowConfiguration.ACTIVITY_TYPE_STANDARD &&
                    it.topActivity != null &&
                    it.topActivity?.packageName != packageName
            } ?: return null
        val component = task.topActivity ?: return null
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
            displayId = display.displayId,
            label = label,
            icon = icon,
            screen = Screens.screenOf(this, display),
            canMove = otherDisplay != null,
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

    private fun openThorCenter() {
        val options = ActivityOptions.makeBasic()
        display?.let { options.setLaunchDisplayId(it.displayId) }
        closing = true
        finish()
        startActivity(
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            options.toBundle(),
        )
    }

    companion object {
        private const val TAG = "ThorQuickPanel"

        /** int: the display that had focus when the panel was opened. Set by KeyHandler. */
        const val EXTRA_RETURN_DISPLAY = "org.thoros.center.extra.RETURN_DISPLAY"

        /** Long enough for the panel's exit animation. */
        private const val SCREENSHOT_DELAY_MS = 350L

        private const val ICON_SIZE_DP = 40
    }
}
