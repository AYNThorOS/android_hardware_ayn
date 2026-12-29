/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.mapper

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.thoros.center.R
import org.thoros.center.displays.Screen
import org.thoros.center.displays.Screens
import org.thoros.center.hal.Handheld
import org.thoros.center.mirror.FullDisplayMirror
import org.thoros.center.profiles.GameProfileApplier
import org.thoros.center.profiles.GameProfileReceiver
import org.thoros.center.profiles.GameProfiles
import org.thoros.center.profiles.GamepadInputs
import org.thoros.center.profiles.MappedControl
import org.thoros.center.ui.ThorColors
import org.thoros.center.ui.ThorTheme
import org.thoros.center.ui.ThorType
import org.thoros.center.ui.components.ButtonKind
import org.thoros.center.ui.components.Choice
import org.thoros.center.ui.components.Hint
import org.thoros.center.ui.components.HintBar
import org.thoros.center.ui.components.HintSpec
import org.thoros.center.ui.components.PadButton
import org.thoros.center.ui.components.PillButton
import org.thoros.center.ui.components.SegmentedChoice
import org.thoros.center.ui.components.SystemBars
import org.thoros.center.ui.components.ThorSlider
import vendor.ayn.hardware.handheld.TouchControl

/**
 * The touch mapper editor, on the bottom screen over a live mirror of the game on the top one.
 * Pressing a pad button or moving a stick adds a control for it (or selects it); controls are
 * dragged into place. While the editor is open the game's mapping is off, so the pad reaches the
 * editor; *Try it* turns the edited mapping on until *Stop*.
 */
class MapperActivity : ComponentActivity() {
    private lateinit var game: String
    private val controls = mutableStateListOf<MappedControl>()
    private var selected by mutableIntStateOf(-1)
    private var trying by mutableStateOf(false)
    private var xboxLayout = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        game = intent.getStringExtra(EXTRA_PACKAGE) ?: return finish()
        controls.addAll(GameProfiles.get(contentResolver, game)?.mapping.orEmpty())
        lifecycleScope.launch {
            GameProfileApplier.stopMapping()
            // The switch layout sends the xbox layout's codes.
            xboxLayout =
                Handheld.gamepad.call { it.getLayout() }.getOrNull() in setOf("xbox", "switch")
        }
        val topDisplayId = Screens.displayFor(this, Screen.TOP)?.displayId ?: 0
        setContent {
            ThorTheme {
                Editor(
                    topDisplayId = topDisplayId,
                    controls = controls,
                    selected = selected,
                    trying = trying,
                    onSelect = { selected = it },
                    onMove = { index, x, y ->
                        controls[index] =
                            controls[index].copy(x = x.coerceIn(0f, 1f), y = y.coerceIn(0f, 1f))
                    },
                    onType = { index, type -> controls[index] = controls[index].copy(type = type) },
                    onRadius = { index, r -> controls[index] = controls[index].copy(radius = r) },
                    onDelete = { index ->
                        controls.removeAt(index)
                        selected = -1
                    },
                    onCancel = ::finish,
                    onTry = ::toggleTry,
                    onSave = ::save,
                )
            }
        }
        SystemBars.hideNavigation(window)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // The editor's hint bar stands in for the navigation bar.
        if (hasFocus) SystemBars.hideNavigation(window)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (!::game.isInitialized || isChangingConfigurations) return
        // Back to the saved mapping, if this game is the one in front.
        if (GameProfileApplier.activeGame(this) == game) {
            GameProfileReceiver.reapply(this, game)
        } else if (trying) {
            // lifecycleScope is gone with the activity.
            CoroutineScope(Dispatchers.Default).launch { GameProfileApplier.stopMapping() }
        }
    }

    private fun toggleTry() {
        trying = !trying
        val list = controls.toList()
        lifecycleScope.launch {
            if (trying) {
                GameProfileApplier.applyMapping(this@MapperActivity, list)
            } else {
                GameProfileApplier.stopMapping()
            }
        }
    }

    private fun save() {
        val list = controls.toList()
        GameProfiles.update(contentResolver, game) { it.copy(mapping = list) }
        finish()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (trying || !isGamepad(event.source)) return super.dispatchKeyEvent(event)
        val input = inputFor(event.keyCode) ?: return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            // With a control selected, the D-pad moves it.
            val sel = controls.getOrNull(selected)
            val step = 0.01f
            val moved =
                sel != null &&
                    when (event.keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> nudge(-step, 0f)
                        KeyEvent.KEYCODE_DPAD_RIGHT -> nudge(step, 0f)
                        KeyEvent.KEYCODE_DPAD_UP -> nudge(0f, -step)
                        KeyEvent.KEYCODE_DPAD_DOWN -> nudge(0f, step)
                        else -> false
                    }
            if (!moved) addOrSelect(input, TouchControl.TYPE_TAP)
        }
        return true
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (!trying && event.isFromSource(InputDevice.SOURCE_JOYSTICK) &&
            event.action == MotionEvent.ACTION_MOVE) {
            val left = hypot(event.getAxisValue(MotionEvent.AXIS_X),
                event.getAxisValue(MotionEvent.AXIS_Y))
            val right = hypot(event.getAxisValue(MotionEvent.AXIS_Z),
                event.getAxisValue(MotionEvent.AXIS_RZ))
            // Otherwise not consumed: the D-pad is a hat axis, turned into D-pad keys only when
            // the event isn't handled.
            when {
                left > STICK_THRESHOLD -> {
                    addOrSelect(GamepadInputs.LEFT_STICK, TouchControl.TYPE_JOYSTICK)
                    return true
                }
                right > STICK_THRESHOLD -> {
                    addOrSelect(GamepadInputs.RIGHT_STICK, TouchControl.TYPE_LOOK)
                    return true
                }
            }
        }
        return super.dispatchGenericMotionEvent(event)
    }

    private fun nudge(dx: Float, dy: Float): Boolean {
        val c = controls.getOrNull(selected) ?: return false
        controls[selected] =
            c.copy(x = (c.x + dx).coerceIn(0f, 1f), y = (c.y + dy).coerceIn(0f, 1f))
        return true
    }

    private fun addOrSelect(input: Int, type: Int) {
        val existing = controls.indexOfFirst { it.input == input }
        if (existing >= 0) {
            selected = existing
            return
        }
        if (controls.size >= MappedControl.MAX_CONTROLS) return
        controls += MappedControl(type = type, input = input, x = 0.5f, y = 0.5f)
        selected = controls.lastIndex
    }

    /** The gamepad input (ignore-mask bit) of a key, by the label printed on the button. */
    private fun inputFor(keyCode: Int): Int? =
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> GamepadInputs.UP
            KeyEvent.KEYCODE_DPAD_DOWN -> GamepadInputs.DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> GamepadInputs.LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> GamepadInputs.RIGHT
            // The xbox layout swaps the codes of the face buttons by position.
            KeyEvent.KEYCODE_BUTTON_X -> if (xboxLayout) GamepadInputs.Y else GamepadInputs.X
            KeyEvent.KEYCODE_BUTTON_Y -> if (xboxLayout) GamepadInputs.X else GamepadInputs.Y
            KeyEvent.KEYCODE_BUTTON_A -> if (xboxLayout) GamepadInputs.B else GamepadInputs.A
            KeyEvent.KEYCODE_BUTTON_B -> if (xboxLayout) GamepadInputs.A else GamepadInputs.B
            KeyEvent.KEYCODE_BUTTON_L1 -> GamepadInputs.L1
            KeyEvent.KEYCODE_BUTTON_R1 -> GamepadInputs.R1
            KeyEvent.KEYCODE_BUTTON_L2 -> GamepadInputs.L2
            KeyEvent.KEYCODE_BUTTON_R2 -> GamepadInputs.R2
            KeyEvent.KEYCODE_BUTTON_SELECT -> GamepadInputs.SELECT
            KeyEvent.KEYCODE_BUTTON_START -> GamepadInputs.START
            KeyEvent.KEYCODE_BUTTON_THUMBL -> GamepadInputs.L3
            KeyEvent.KEYCODE_BUTTON_THUMBR -> GamepadInputs.R3
            else -> null
        }

    private fun isGamepad(source: Int) =
        source and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
            source and InputDevice.SOURCE_DPAD == InputDevice.SOURCE_DPAD ||
            source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK

    companion object {
        private const val EXTRA_PACKAGE = "org.thoros.center.extra.PACKAGE"
        private const val STICK_THRESHOLD = 0.6f

        /** Opens the editor for [pkg]'s mapping on the bottom screen (else this screen). */
        fun open(context: Context, pkg: String) {
            val intent =
                Intent(context, MapperActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(EXTRA_PACKAGE, pkg)
            val options = ActivityOptions.makeBasic()
            Screens.displayFor(context, Screen.BOTTOM)?.let {
                options.setLaunchDisplayId(it.displayId)
            }
            context.startActivity(intent, options.toBundle())
        }
    }
}

@Composable
private fun Editor(
    topDisplayId: Int,
    controls: List<MappedControl>,
    selected: Int,
    trying: Boolean,
    onSelect: (Int) -> Unit,
    onMove: (Int, Float, Float) -> Unit,
    onType: (Int, Int) -> Unit,
    onRadius: (Int, Float) -> Unit,
    onDelete: (Int) -> Unit,
    onCancel: () -> Unit,
    onTry: () -> Unit,
    onSave: () -> Unit,
) {
    var content by remember { mutableStateOf(RectF()) }
    val currentContent by rememberUpdatedState(content)
    val currentControls by rememberUpdatedState(controls)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentOnMove by rememberUpdatedState(onMove)
    val primary = ThorColors.Teal
    val container = ThorColors.TealDim
    val onSurface = ThorColors.Ink
    val minHit = with(LocalDensity.current) { 36.dp.toPx() }
    val joystickLabel = stringResource(R.string.mapper_type_joystick)
    val lookLabel = stringResource(R.string.mapper_type_look)
    val sizeLabel = stringResource(R.string.mapper_size)
    val canvasDescription =
        LocalContext.current.resources.getQuantityString(
            R.plurals.mapper_canvas_description,
            controls.size,
            controls.size,
        )

    fun hit(p: Offset): Int {
        val c = currentContent
        val minSide = min(c.width(), c.height())
        return currentControls.indexOfLast { ctl ->
            val cx = c.left + ctl.x * c.width()
            val cy = c.top + ctl.y * c.height()
            val r =
                maxOf(minHit, if (GamepadInputs.isStick(ctl.input)) ctl.radius * minSide else 0f)
            hypot(p.x - cx, p.y - cy) <= r
        }
    }

    Column(
        Modifier.fillMaxSize()
            .background(ThorColors.Ground)
            .safeDrawingPadding()
    ) {
        Box(Modifier.fillMaxWidth().weight(1f)) {
            FullDisplayMirror(topDisplayId, null) { content = it }
            Canvas(
                Modifier.fillMaxSize()
                    .semantics { contentDescription = canvasDescription }
                    .pointerInput(Unit) { detectTapGestures { currentOnSelect(hit(it)) } }
                    .pointerInput(Unit) {
                        var dragging = -1
                        detectDragGestures(
                            onDragStart = {
                                dragging = hit(it)
                                if (dragging >= 0) currentOnSelect(dragging)
                            },
                            onDragEnd = { dragging = -1 },
                        ) { change, drag ->
                            val c = currentContent
                            val ctl = currentControls.getOrNull(dragging) ?: return@detectDragGestures
                            if (c.width() <= 0f) return@detectDragGestures
                            change.consume()
                            currentOnMove(
                                dragging,
                                ctl.x + drag.x / c.width(),
                                ctl.y + drag.y / c.height(),
                            )
                        }
                    }
            ) {
                val c = content
                if (c.width() <= 0f) return@Canvas
                val minSide = min(c.width(), c.height())
                val button = 24.dp.toPx()
                val paint =
                    Paint().apply {
                        isAntiAlias = true
                        textAlign = Paint.Align.CENTER
                        textSize = 14.dp.toPx()
                        color = onSurface.toArgb()
                        isFakeBoldText = true
                    }
                val captionPaint =
                    Paint().apply {
                        isAntiAlias = true
                        textAlign = Paint.Align.CENTER
                        textSize = 11.dp.toPx()
                        color = onSurface.toArgb()
                    }
                controls.forEachIndexed { i, ctl ->
                    val center = Offset(c.left + ctl.x * c.width(), c.top + ctl.y * c.height())
                    val isSelected = i == selected
                    val radius =
                        if (GamepadInputs.isStick(ctl.input)) ctl.radius * minSide else button
                    // Dark enough for the label to read over a bright game.
                    drawCircle(
                        (if (isSelected) container else Color.Black).copy(alpha = 0.65f),
                        radius,
                        center,
                    )
                    drawCircle(
                        primary,
                        radius,
                        center,
                        style =
                            Stroke(
                                width = 2.dp.toPx(),
                                pathEffect =
                                    if (ctl.type == TouchControl.TYPE_LOOK) {
                                        PathEffect.dashPathEffect(floatArrayOf(12f, 8f))
                                    } else null,
                            ),
                    )
                    val isStick = GamepadInputs.isStick(ctl.input)
                    // A stick also says what it does: the ring alone doesn't tell them apart.
                    val baseline =
                        if (isStick) center.y - 1.dp.toPx() else center.y + paint.textSize / 3f
                    drawContext.canvas.nativeCanvas.drawText(
                        GamepadInputs.label(ctl.input),
                        center.x,
                        baseline,
                        paint,
                    )
                    if (isStick) {
                        drawContext.canvas.nativeCanvas.drawText(
                            if (ctl.type == TouchControl.TYPE_LOOK) lookLabel else joystickLabel,
                            center.x,
                            baseline + captionPaint.textSize * 1.3f,
                            captionPaint,
                        )
                    }
                }
            }
        }
        // Always there, whatever is selected, so the view of the game never changes size.
        val sel = controls.getOrNull(selected)
        val full = controls.size >= MappedControl.MAX_CONTROLS
        Row(
            Modifier.fillMaxWidth()
                .background(if (trying) container else ThorColors.Surface)
                .heightIn(min = 64.dp)
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (trying) {
                Text(
                    stringResource(R.string.mapper_trying),
                    style = ThorType.Body,
                    color = ThorColors.Ink,
                    modifier = Modifier.weight(1f),
                )
            } else if (sel == null) {
                Text(
                    if (full) {
                        stringResource(R.string.mapper_full, MappedControl.MAX_CONTROLS)
                    } else {
                        stringResource(R.string.mapper_hint)
                    },
                    style = ThorType.Body,
                    color = ThorColors.InkMuted,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Text(
                    inputName(sel.input),
                    style = ThorType.Row,
                    color = ThorColors.Ink,
                )
                if (GamepadInputs.isStick(sel.input)) {
                    SegmentedChoice(
                        options =
                            listOf(
                                Choice(TouchControl.TYPE_JOYSTICK, joystickLabel),
                                Choice(TouchControl.TYPE_LOOK, lookLabel),
                            ),
                        selected = sel.type,
                        onSelect = { onType(selected, it) },
                    )
                    ThorSlider(
                        label = sizeLabel,
                        value = sel.radius,
                        onValueChange = { onRadius(selected, it) },
                        valueText = (sel.radius * 100).roundToInt().toString(),
                        valueRange = 0.04f..0.3f,
                        compact = true,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Text(
                        stringResource(R.string.mapper_tap_hint),
                        style = ThorType.Body,
                        color = ThorColors.InkMuted,
                        modifier = Modifier.weight(1f),
                    )
                }
                PillButton(
                    stringResource(R.string.mapper_delete),
                    { onDelete(selected) },
                    kind = ButtonKind.Danger,
                )
            }
        }
        Row(
            Modifier.fillMaxWidth()
                .background(ThorColors.Surface)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.mapper_count, controls.size, MappedControl.MAX_CONTROLS),
                style = ThorType.Body,
                color = ThorColors.InkMuted,
                modifier = Modifier.weight(1f),
            )
            PillButton(stringResource(R.string.dialog_cancel), onCancel)
            // Teal while the trial runs: Stop is then the way back to editing.
            PillButton(
                stringResource(if (trying) R.string.mapper_stop else R.string.mapper_try),
                onTry,
                kind = if (trying) ButtonKind.Primary else ButtonKind.Default,
            )
            PillButton(stringResource(R.string.save), onSave, kind = ButtonKind.Primary)
        }
        // The editor takes every controller button as an input to map (see dispatchKeyEvent):
        // the bar only says so. Empty while trying, when the buttons go to the game.
        HintBar(
            HintSpec(
                left =
                    if (!trying && sel != null) {
                        listOf(
                            Hint(listOf(PadButton.DPAD), stringResource(R.string.hint_move), onPress = null)
                        )
                    } else {
                        emptyList()
                    },
                right =
                    if (!trying && !full) {
                        listOf(
                            Hint(listOf(PadButton.ANY), stringResource(R.string.hint_add), onPress = null)
                        )
                    } else {
                        emptyList()
                    },
            )
        )
    }
}

/** The name of an input in the editor's row: the sticks in full, the buttons as printed. */
@Composable
private fun inputName(input: Int): String =
    when (input) {
        GamepadInputs.LEFT_STICK -> stringResource(R.string.lights_left_stick)
        GamepadInputs.RIGHT_STICK -> stringResource(R.string.lights_right_stick)
        else -> GamepadInputs.label(input)
    }
