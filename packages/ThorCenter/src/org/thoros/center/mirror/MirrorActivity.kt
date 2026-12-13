/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.mirror

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.RectF
import android.os.Bundle
import android.app.ActivityTaskManager
import android.util.Log
import android.view.Display
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlinx.coroutines.delay
import org.thoros.center.R
import org.thoros.center.displays.Screen
import org.thoros.center.displays.Screens
import org.thoros.center.profiles.GameProfiles
import org.thoros.center.ui.ThorColors
import org.thoros.center.ui.ThorTheme
import org.thoros.center.ui.ThorType
import org.thoros.center.ui.components.ButtonKind
import org.thoros.center.ui.components.Hint
import org.thoros.center.ui.components.HintBar
import org.thoros.center.ui.components.HintSpec
import org.thoros.center.ui.components.PadButton
import org.thoros.center.ui.components.PillButton
import org.thoros.center.ui.components.SystemBars
import org.thoros.center.ui.components.ToggleChip

/**
 * Region mirror, on the bottom screen: a part of the top screen (a minimap, a text box) shown
 * enlarged. Two modes: the picker, where the region is chosen over a mirror of the whole top
 * screen, and the viewer. The viewer is also opened by a game's profile.
 */
class MirrorActivity : ComponentActivity() {
    private var region by mutableStateOf(DEFAULT_REGION)
    private var picking by mutableStateOf(true)
    private var game: String? = null
    private var saveForGame by mutableStateOf(false)

    /** A went down in the picker (and not in whatever opened it). */
    private var confirmDown = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        current = WeakReference(this)
        readIntent(intent)
        updateFocusable()
        val topDisplayId = Screens.displayFor(this, Screen.TOP)?.displayId ?: 0
        setContent {
            ThorTheme {
                Box(Modifier.fillMaxSize().background(ThorColors.Ground)) {
                    if (picking) {
                        Picker(
                            topDisplayId = topDisplayId,
                            region = region,
                            onRegion = { region = it },
                            game = game,
                            saveForGame = saveForGame,
                            onSaveForGame = { saveForGame = it },
                            onResize = { growBy(if (it == PadButton.L1) -PAD_STEP else PAD_STEP) },
                            onCancel = ::finish,
                            onShow = ::show,
                        )
                    } else {
                        Viewer(
                            topDisplayId = topDisplayId,
                            region = region,
                            onEdit = {
                                picking = true
                                updateFocusable()
                            },
                            onClose = ::finish,
                        )
                    }
                }
            }
        }
        SystemBars.hideNavigation(window)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // The picker's hint bar stands in for the navigation bar.
        if (hasFocus) SystemBars.hideNavigation(window)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readIntent(intent)
        updateFocusable()
    }

    /**
     * The viewer can't take focus, so the game keeps the controller, even when the mirror is
     * tapped (a tap on a window that can't take focus doesn't move it). The picker can.
     */
    private fun updateFocusable() {
        if (picking) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        } else {
            window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        }
    }

    override fun onDestroy() {
        if (current?.get() === this) current = null
        super.onDestroy()
    }

    private fun readIntent(intent: Intent) {
        game = intent.getStringExtra(EXTRA_PACKAGE)
        intent.getFloatArrayExtra(EXTRA_REGION)?.takeIf { it.size == 4 }?.let {
            region = RectF(it[0], it[1], it[2], it[3])
        }
        picking = intent.getBooleanExtra(EXTRA_PICK, false)
        saveForGame =
            game?.let { GameProfiles.get(contentResolver, it)?.mirror != null } ?: false
    }

    private fun show() {
        val pkg = game
        if (pkg != null && saveForGame) {
            val saved = RectF(region)
            GameProfiles.update(contentResolver, pkg) { it.copy(mirror = saved) }
        }
        picking = false
        updateFocusable()
        focusGame()
    }

    override fun onResume() {
        super.onResume()
        if (!picking) focusGame()
    }

    /**
     * Starting the viewer makes the bottom screen the focused one, with no window that can take
     * the keys: the game would lose the controller. Give the focus back to the top screen.
     */
    private fun focusGame() {
        try {
            ActivityTaskManager.getService().focusTopTask(Display.DEFAULT_DISPLAY)
        } catch (e: Exception) {
            Log.w("MirrorActivity", "Can't move the focus", e)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (picking && event.keyCode == KeyEvent.KEYCODE_BUTTON_A) {
            // The D-pad moves the box, so it can't reach the Show button: A shows the region.
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (event.repeatCount == 0) confirmDown = true
            } else if (event.action == KeyEvent.ACTION_UP && confirmDown) {
                confirmDown = false
                if (!event.isCanceled) show()
            }
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN && picking) {
            val step = PAD_STEP
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> return moveBy(-step, 0f)
                KeyEvent.KEYCODE_DPAD_RIGHT -> return moveBy(step, 0f)
                KeyEvent.KEYCODE_DPAD_UP -> return moveBy(0f, -step)
                KeyEvent.KEYCODE_DPAD_DOWN -> return moveBy(0f, step)
                KeyEvent.KEYCODE_BUTTON_L1 -> return growBy(-step)
                KeyEvent.KEYCODE_BUTTON_R1 -> return growBy(step)
            }
        }
        if (event.keyCode == KeyEvent.KEYCODE_BUTTON_B) {
            if (event.action == KeyEvent.ACTION_UP) finish()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun moveBy(dx: Float, dy: Float): Boolean {
        region = clampRegion(RectF(region).apply { offset(dx, dy) }, keepSize = true)
        return true
    }

    private fun growBy(d: Float): Boolean {
        region = clampRegion(RectF(region).apply { inset(-d, -d) }, keepSize = false)
        return true
    }

    companion object {
        private const val EXTRA_PACKAGE = "org.thoros.center.extra.PACKAGE"
        private const val EXTRA_REGION = "org.thoros.center.extra.REGION"
        private const val EXTRA_PICK = "org.thoros.center.extra.PICK"

        private val DEFAULT_REGION = RectF(0.35f, 0.3f, 0.65f, 0.7f)
        private const val MIN_SIZE = 0.05f

        /** How far a D-pad, L1 or R1 press moves or resizes the region. */
        private const val PAD_STEP = 0.02f

        private var current: WeakReference<MirrorActivity>? = null

        /** Whether the mirror is open (in this process). */
        val isOpen: Boolean
            get() = current?.get() != null

        /** Opens the picker on the bottom screen for [pkg]'s game (or any app on top). */
        fun pick(context: Context, pkg: String?, region: RectF? = null) =
            start(context, pkg, region, pick = true)

        /** Shows [region] of the top screen on the bottom one. */
        fun show(context: Context, pkg: String?, region: RectF) =
            start(context, pkg, region, pick = false)

        /** Closes the mirror if it is open. */
        fun close(context: Context) {
            current?.get()?.let { activity -> activity.runOnUiThread { activity.finish() } }
        }

        private fun start(context: Context, pkg: String?, region: RectF?, pick: Boolean) {
            val bottom = Screens.displayFor(context, Screen.BOTTOM) ?: return
            val intent =
                Intent(context, MirrorActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(EXTRA_PICK, pick)
            pkg?.let { intent.putExtra(EXTRA_PACKAGE, it) }
            region?.let {
                intent.putExtra(EXTRA_REGION, floatArrayOf(it.left, it.top, it.right, it.bottom))
            }
            val options = ActivityOptions.makeBasic().setLaunchDisplayId(bottom.displayId)
            context.startActivity(intent, options.toBundle())
        }

        fun clampRegion(r: RectF, keepSize: Boolean): RectF {
            val out = RectF(r)
            if (!keepSize) {
                if (out.width() < MIN_SIZE) out.inset((out.width() - MIN_SIZE) / 2f, 0f)
                if (out.height() < MIN_SIZE) out.inset(0f, (out.height() - MIN_SIZE) / 2f)
                out.intersect(0f, 0f, 1f, 1f)
                return out
            }
            if (out.left < 0f) out.offset(-out.left, 0f)
            if (out.top < 0f) out.offset(0f, -out.top)
            if (out.right > 1f) out.offset(1f - out.right, 0f)
            if (out.bottom > 1f) out.offset(0f, 1f - out.bottom)
            return out
        }
    }
}

@Composable
private fun Picker(
    topDisplayId: Int,
    region: RectF,
    onRegion: (RectF) -> Unit,
    game: String?,
    saveForGame: Boolean,
    onSaveForGame: (Boolean) -> Unit,
    onResize: (PadButton) -> Unit,
    onCancel: () -> Unit,
    onShow: () -> Unit,
) {
    var content by remember { mutableStateOf(RectF()) }
    // pointerInput(Unit) keeps running: it reads the latest values through these.
    val currentRegion by rememberUpdatedState(region)
    val currentContent by rememberUpdatedState(content)
    val currentOnRegion by rememberUpdatedState(onRegion)
    val primary = ThorColors.Teal
    val description = stringResource(R.string.mirror_region_description,
        (region.width() * 100).toInt(), (region.height() * 100).toInt())
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Box(Modifier.fillMaxWidth().weight(1f)) {
            FullDisplayMirror(topDisplayId, null) { content = it }
            Canvas(
                Modifier.fillMaxSize()
                    .semantics { contentDescription = description }
                    .pointerInput(Unit) {
                        var mode = 0 // 0 move, 1..4 corners
                        detectDragGestures(
                            onDragStart = { start ->
                                mode = cornerAt(start, regionToView(currentRegion, currentContent),
                                    48.dp.toPx())
                            },
                        ) { change, drag ->
                            change.consume()
                            val c = currentContent
                            if (c.width() <= 0f) return@detectDragGestures
                            val dx = drag.x / c.width()
                            val dy = drag.y / c.height()
                            val r = RectF(currentRegion)
                            val next =
                                when (mode) {
                                    1 -> MirrorActivity.clampRegion(
                                        r.apply { left += dx; top += dy }, false)
                                    2 -> MirrorActivity.clampRegion(
                                        r.apply { right += dx; top += dy }, false)
                                    3 -> MirrorActivity.clampRegion(
                                        r.apply { left += dx; bottom += dy }, false)
                                    4 -> MirrorActivity.clampRegion(
                                        r.apply { right += dx; bottom += dy }, false)
                                    else -> MirrorActivity.clampRegion(
                                        r.apply { offset(dx, dy) }, true)
                                }
                            currentOnRegion(next)
                        }
                    }
            ) {
                val v = regionToView(region, content)
                val scrim = Color.Black.copy(alpha = 0.6f)
                // Dim everything but the region.
                drawRect(scrim, Offset(0f, 0f), Size(size.width, v.top))
                drawRect(scrim, Offset(0f, v.bottom), Size(size.width, size.height - v.bottom))
                drawRect(scrim, Offset(0f, v.top), Size(v.left, v.height()))
                drawRect(scrim, Offset(v.right, v.top), Size(size.width - v.right, v.height()))
                drawRoundRect(
                    primary,
                    Offset(v.left, v.top),
                    Size(v.width(), v.height()),
                    CornerRadius(4.dp.toPx()),
                    style = Stroke(3.dp.toPx()),
                )
                val handle = 10.dp.toPx()
                listOf(
                        Offset(v.left, v.top),
                        Offset(v.right, v.top),
                        Offset(v.left, v.bottom),
                        Offset(v.right, v.bottom),
                    )
                    .forEach { drawCircle(primary, handle, it) }
            }
        }
        // How to pick by touch, the buttons, then what the controller does (the hint bar).
        Column(
            Modifier.fillMaxWidth()
                .background(ThorColors.Surface)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.mirror_hint),
                style = ThorType.Body,
                color = ThorColors.InkMuted,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (game != null) {
                    ToggleChip(
                        text = stringResource(R.string.mirror_every_time),
                        selected = saveForGame,
                        onClick = { onSaveForGame(!saveForGame) },
                    )
                }
                Spacer(Modifier.weight(1f))
                PillButton(stringResource(R.string.dialog_cancel), onCancel)
                PillButton(stringResource(R.string.mirror_show), onShow, kind = ButtonKind.Primary)
            }
        }
        // The activity takes the keys itself (the D-pad moves the region): these only show them
        // and act on a tap.
        HintBar(
            HintSpec(
                left =
                    listOf(
                        Hint(listOf(PadButton.DPAD), stringResource(R.string.hint_move), onPress = null),
                        Hint(
                            listOf(PadButton.L1, PadButton.R1),
                            stringResource(R.string.hint_resize),
                            onPress = onResize,
                        ),
                    ),
                right =
                    listOf(
                        Hint(listOf(PadButton.B), stringResource(R.string.dialog_cancel)) {
                            onCancel()
                        },
                        Hint(listOf(PadButton.A), stringResource(R.string.mirror_show)) {
                            onShow()
                        },
                    ),
            )
        )
    }
}

private fun regionToView(r: RectF, content: RectF): RectF =
    RectF(
        content.left + r.left * content.width(),
        content.top + r.top * content.height(),
        content.left + r.right * content.width(),
        content.top + r.bottom * content.height(),
    )

/** 1..4 for the corner (top-left, top-right, bottom-left, bottom-right) near [p], else 0. */
private fun cornerAt(p: Offset, v: RectF, slop: Float): Int {
    fun near(x: Float, y: Float) = abs(p.x - x) < slop && abs(p.y - y) < slop
    return when {
        near(v.left, v.top) -> 1
        near(v.right, v.top) -> 2
        near(v.left, v.bottom) -> 3
        near(v.right, v.bottom) -> 4
        else -> 0
    }
}

@Composable
private fun Viewer(topDisplayId: Int, region: RectF, onEdit: () -> Unit, onClose: () -> Unit) {
    // Shown for a moment when the mirror opens, so it is clear how to change or close it.
    var barVisible by remember { mutableStateOf(true) }
    LaunchedEffect(barVisible) {
        if (barVisible) {
            delay(4000)
            barVisible = false
        }
    }
    val description = stringResource(R.string.mirror_viewer_description)
    Box(
        Modifier.fillMaxSize()
            .semantics { contentDescription = description }
            .clickable { barVisible = !barVisible }
    ) {
        FullDisplayMirror(topDisplayId, region)
        AnimatedVisibility(
            visible = barVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier =
                Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(24.dp),
        ) {
            Row(
                Modifier.background(ThorColors.SurfaceRaised, RoundedCornerShape(32.dp))
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PillButton(stringResource(R.string.mirror_edit), onEdit)
                PillButton(stringResource(R.string.mirror_close), onClose, kind = ButtonKind.Primary)
            }
        }
    }
}
