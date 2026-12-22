/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.displays

import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.SystemClock
import android.view.Display
import android.view.KeyEvent
import android.view.WindowInsets
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.lang.ref.WeakReference
import kotlinx.coroutines.delay
import org.thoros.center.R
import org.thoros.center.ui.ThorTheme
import org.thoros.center.ui.ThorType
import org.thoros.center.ui.components.SystemBars

/**
 * Pixel refresh, against OLED image retention: wide bars of full colours and black sweep across
 * the screen at full brightness for [DURATION_MS], so every subpixel works evenly for a while.
 * One instance runs on each screen that is on ([start]); a tap, B or Back on either stops both.
 */
class PixelRefreshActivity : ComponentActivity() {
    private var endsAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        synchronized(running) { running += WeakReference(this) }
        endsAt = SystemClock.uptimeMillis() + DURATION_MS
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Full brightness on this screen while it runs: the window's override, gone with it.
        window.attributes = window.attributes.apply { screenBrightness = 1f }
        setContent {
            ThorTheme { Refresh(endsAt = endsAt, onStop = ::stopAll, onDone = ::finish) }
        }
        SystemBars.hideNavigation(window)
        window.insetsController?.hide(WindowInsets.Type.statusBars())
    }

    override fun onDestroy() {
        synchronized(running) { running.removeAll { it.get() == null || it.get() === this } }
        super.onDestroy()
    }

    override fun onStop() {
        super.onStop()
        // Covered or the screen went off: it isn't refreshing anything any more.
        if (!isChangingConfigurations) finish()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_B,
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_BUTTON_A -> {
                if (event.action == KeyEvent.ACTION_UP) stopAll()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun stopAll() {
        val all = synchronized(running) { running.mapNotNull { it.get() } }
        all.forEach(Activity::finish)
    }

    companion object {
        const val DURATION_MS = 10 * 60_000L
        private const val BAR_SWEEP_MS = 6_000L
        private const val HINT_MS = 6_000L

        private val BARS =
            listOf(
                Color.White,
                Color.Red,
                Color.Green,
                Color.Blue,
                Color.Black,
                Color.Cyan,
                Color.Magenta,
                Color.Yellow,
            )

        private val running = mutableListOf<WeakReference<PixelRefreshActivity>>()

        /** Starts a pixel refresh on every built-in screen that is on. */
        fun start(context: Context) {
            val displays =
                context.getSystemService(DisplayManager::class.java)?.displays.orEmpty().filter {
                    it.type == Display.TYPE_INTERNAL && it.state != Display.STATE_OFF
                }
            displays.forEach { display ->
                val intent =
                    Intent(context, PixelRefreshActivity::class.java)
                        .addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK
                        )
                val options = ActivityOptions.makeBasic().setLaunchDisplayId(display.displayId)
                context.startActivity(intent, options.toBundle())
            }
        }

        @Composable
        private fun Refresh(endsAt: Long, onStop: () -> Unit, onDone: () -> Unit) {
            var now by remember { mutableLongStateOf(SystemClock.uptimeMillis()) }
            var hint by remember { mutableStateOf(true) }
            LaunchedEffect(Unit) {
                while (true) {
                    withFrameMillis { now = SystemClock.uptimeMillis() }
                    if (now >= endsAt) {
                        onDone()
                        break
                    }
                }
            }
            LaunchedEffect(Unit) {
                delay(HINT_MS)
                hint = false
            }
            Box(
                modifier =
                    Modifier.fillMaxSize()
                        .background(Color.Black)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onStop,
                        )
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    // The bars move one bar width per sweep, so each pixel cycles every colour.
                    val barWidth = size.width / 4f
                    val shift = (now % BAR_SWEEP_MS) / BAR_SWEEP_MS.toFloat() * barWidth
                    val first = ((now / BAR_SWEEP_MS) % BARS.size).toInt()
                    var x = -barWidth + shift
                    var i = 0
                    while (x < size.width) {
                        val color = BARS[(first - i + BARS.size * 64) % BARS.size]
                        drawRect(color, Offset(x, 0f), Size(barWidth + 1f, size.height))
                        x += barWidth
                        i++
                    }
                }
                AnimatedVisibility(
                    visible = hint,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.Center),
                ) {
                    val left = ((endsAt - now).coerceAtLeast(0) + 999) / 1000
                    Text(
                        text =
                            stringResource(
                                R.string.pixel_refresh_running,
                                "%d:%02d".format(left / 60, left % 60),
                            ),
                        style = ThorType.Row,
                        color = Color.White,
                        modifier =
                            Modifier.background(Color(0xCC000000), RoundedCornerShape(16.dp))
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }
}
