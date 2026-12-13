/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.mirror

import android.graphics.Point
import android.graphics.Rect
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.util.Log
import android.view.SurfaceControl
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManagerGlobal
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.min
import kotlin.math.roundToInt

private const val TAG = "DisplayMirror"

/**
 * A live mirror of display [displayId], drawn by the compositor (no copies, no screen capture):
 * the display's layers are mirrored with IWindowManager.mirrorDisplay and placed under a
 * SurfaceView. [region] (0..1 of the display) is the part shown, scaled to fit the view and
 * centred; null shows the whole display. Secure content shows black.
 *
 * [onContentRect] gets where the region is drawn, in the view's pixels, so overlays can line up.
 */
@Composable
fun DisplayMirror(
    displayId: Int,
    region: RectF?,
    modifier: Modifier = Modifier,
    onContentRect: (RectF) -> Unit = {},
) {
    val context = LocalContext.current
    val mirror = remember { MirrorState() }
    val currentRegion by rememberUpdatedState(region)
    val currentOnContentRect by rememberUpdatedState(onContentRect)
    var viewSize by remember { mutableStateOf(0 to 0) }

    fun layout() {
        val sc = mirror.mirror ?: return
        val (vw, vh) = viewSize
        if (vw <= 0 || vh <= 0) return
        val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(displayId)
            ?: return
        val size = Point()
        @Suppress("DEPRECATION") display.getRealSize(size)
        val r = currentRegion ?: RectF(0f, 0f, 1f, 1f)
        val crop =
            Rect(
                (r.left * size.x).roundToInt(),
                (r.top * size.y).roundToInt(),
                (r.right * size.x).roundToInt(),
                (r.bottom * size.y).roundToInt(),
            )
        if (crop.width() <= 0 || crop.height() <= 0) return
        val scale = min(vw.toFloat() / crop.width(), vh.toFloat() / crop.height())
        val left = (vw - crop.width() * scale) / 2f
        val top = (vh - crop.height() * scale) / 2f
        SurfaceControl.Transaction().use { t ->
            t.setCrop(sc, crop)
                .setMatrix(sc, scale, 0f, 0f, scale)
                .setPosition(sc, left - crop.left * scale, top - crop.top * scale)
                .apply()
        }
        currentOnContentRect(
            RectF(left, top, left + crop.width() * scale, top + crop.height() * scale)
        )
    }

    LaunchedEffect(region, viewSize, displayId) { layout() }
    DisposableEffect(Unit) { onDispose { mirror.release() } }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            SurfaceView(ctx).apply {
                holder.addCallback(
                    object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            mirror.start(displayId, surfaceControl)
                            layout()
                        }

                        override fun surfaceChanged(
                            holder: SurfaceHolder,
                            format: Int,
                            width: Int,
                            height: Int,
                        ) {
                            viewSize = width to height
                            layout()
                        }

                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            mirror.release()
                        }
                    }
                )
            }
        },
    )
}

/** Fills the parent; the usual way to use [DisplayMirror]. */
@Composable
fun FullDisplayMirror(displayId: Int, region: RectF?, onContentRect: (RectF) -> Unit = {}) =
    DisplayMirror(displayId, region, Modifier.fillMaxSize(), onContentRect)

private class MirrorState {
    var mirror: SurfaceControl? = null
        private set

    fun start(displayId: Int, parent: SurfaceControl) {
        release()
        val out = SurfaceControl()
        val ok =
            try {
                WindowManagerGlobal.getWindowManagerService()?.mirrorDisplay(displayId, out) == true
            } catch (e: Exception) {
                Log.e(TAG, "Can't mirror display $displayId", e)
                false
            }
        if (!ok || !out.isValid) {
            Log.w(TAG, "No mirror of display $displayId")
            return
        }
        SurfaceControl.Transaction().use { t -> t.reparent(out, parent).show(out).apply() }
        mirror = out
    }

    fun release() {
        val sc = mirror ?: return
        mirror = null
        SurfaceControl.Transaction().use { t -> t.remove(sc).apply() }
    }
}
