/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.components

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import org.thoros.center.R
import org.thoros.center.ui.ThorColors
import org.thoros.center.ui.ThorType

/**
 * A control of the built-in controller, as Android reports it: the glyph shows the letter of the
 * key code (KEYCODE_BUTTON_A is "A"), whatever the face button layout.
 */
enum class PadButton(val label: String, val kind: Kind) {
    A("A", Kind.FACE),
    B("B", Kind.FACE),
    X("X", Kind.FACE),
    Y("Y", Kind.FACE),
    L1("L1", Kind.BUMPER),
    R1("R1", Kind.BUMPER),
    L2("L2", Kind.TRIGGER),
    R2("R2", Kind.TRIGGER),

    /** The D-pad, all four directions (moving a box). */
    DPAD("", Kind.DPAD),

    /** The D-pad's left and right (adjusting a slider). */
    DPAD_SIDES("", Kind.DPAD),

    /** Any button (the touch mapper takes them all). */
    ANY("", Kind.SYSTEM);

    enum class Kind {
        FACE,
        BUMPER,
        TRIGGER,
        DPAD,
        SYSTEM,
    }

    /** Whether [PadInput] takes this key from the window. A and B are left to the system. */
    val routed: Boolean
        get() = this == X || this == Y || kind == Kind.BUMPER || kind == Kind.TRIGGER

    companion object {
        fun fromKeyCode(keyCode: Int): PadButton? =
            when (keyCode) {
                KeyEvent.KEYCODE_BUTTON_A -> A
                KeyEvent.KEYCODE_BUTTON_B -> B
                KeyEvent.KEYCODE_BUTTON_X -> X
                KeyEvent.KEYCODE_BUTTON_Y -> Y
                KeyEvent.KEYCODE_BUTTON_L1 -> L1
                KeyEvent.KEYCODE_BUTTON_R1 -> R1
                KeyEvent.KEYCODE_BUTTON_L2 -> L2
                KeyEvent.KEYCODE_BUTTON_R2 -> R2
                else -> null
            }
    }
}

private val GlyphHeight = 24.dp
private val BumperShape =
    RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomEnd = 4.dp, bottomStart = 4.dp)
private val TriggerShape =
    RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomEnd = 10.dp, bottomStart = 10.dp)

/**
 * A button of the device, drawn for ThorOS in one ink (design `ButtonGlyph`): face buttons as
 * circles with their letter, shoulders as rounded tabs, triggers rounded at the bottom, the D-pad
 * as a cross. Decorative: the hint around it says what it does.
 */
@Composable
fun ButtonGlyph(button: PadButton, modifier: Modifier = Modifier) {
    when (button.kind) {
        PadButton.Kind.DPAD -> DpadGlyph(sidesOnly = button == PadButton.DPAD_SIDES, modifier)
        PadButton.Kind.SYSTEM ->
            Box(
                modifier =
                    modifier
                        .height(GlyphHeight)
                        .border(2.dp, ThorColors.LineStrong, RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.glyph_any_button),
                    style = ThorType.Glyph,
                    color = ThorColors.Ink,
                    maxLines = 1,
                )
            }
        PadButton.Kind.FACE ->
            Box(
                modifier = modifier.size(GlyphHeight).background(ThorColors.Ink, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(button.label, style = ThorType.Glyph, color = ThorColors.Ground)
            }
        PadButton.Kind.BUMPER,
        PadButton.Kind.TRIGGER ->
            Box(
                modifier =
                    modifier
                        .height(GlyphHeight)
                        .widthIn(min = 32.dp)
                        .background(
                            ThorColors.Ink,
                            if (button.kind == PadButton.Kind.BUMPER) BumperShape else TriggerShape,
                        )
                        .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(button.label, style = ThorType.Glyph, color = ThorColors.Ground)
            }
    }
}

/** The four-arm D-pad. [sidesOnly]: left and right in ink, up and down dimmed (Adjust). */
@Composable
private fun DpadGlyph(sidesOnly: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(GlyphHeight)) {
        val u = size.width / 24f
        val radius = CornerRadius(2f * u)
        val vertical = if (sidesOnly) ThorColors.LineStrong else ThorColors.Ink
        // Up and down arms, then the left-right bar over them.
        drawRoundRect(vertical, Offset(8.5f * u, 2f * u), Size(7f * u, 8f * u), radius)
        drawRoundRect(vertical, Offset(8.5f * u, 14f * u), Size(7f * u, 8f * u), radius)
        drawRoundRect(ThorColors.Ink, Offset(2f * u, 8.5f * u), Size(20f * u, 7f * u), radius)
    }
}

/**
 * One hint of the [HintBar]: the [buttons] and what they do here ([label], one verb). [onPress]
 * runs for a press of one of the buttons and for a tap on the hint. [keyHandled]: whether the
 * press comes through [PadInput]; A and B reach the screen through the system (A presses the
 * focused control, B is Back), so their hints only handle taps.
 */
class Hint(
    val buttons: List<PadButton>,
    val label: String,
    val repeat: Boolean = false,
    val keyHandled: Boolean = true,
    val onPress: ((PadButton) -> Unit)?,
)

/** What the buttons do on a screen. [keys]: bindings shown elsewhere (the tab bar's L1 and R1). */
class HintSpec(
    val left: List<Hint> = emptyList(),
    val right: List<Hint> = emptyList(),
    val keys: List<Hint> = emptyList(),
)

internal class FocusHint(val hint: Hint, val hidesSelect: Boolean)

/**
 * Collects the hints of the screens on display: the last screen to publish (the innermost: a
 * sub-page over its pane) is the one shown and the one the controller's keys go to. The focused
 * control can add a hint of its own (a slider's Adjust, a game setting's Reset).
 */
class HintHost {
    private val specs = mutableStateListOf<Pair<Any, HintSpec>>()
    private val focusHints = mutableStateListOf<Pair<Any, FocusHint>>()

    fun publish(owner: Any, spec: HintSpec) {
        val index = specs.indexOfFirst { it.first === owner }
        if (index >= 0) specs[index] = owner to spec else specs.add(owner to spec)
    }

    fun release(owner: Any) {
        specs.removeAll { it.first === owner }
    }

    internal fun claimFocus(owner: Any, hint: FocusHint) {
        val index = focusHints.indexOfFirst { it.first === owner }
        if (index >= 0) focusHints[index] = owner to hint else focusHints.add(owner to hint)
    }

    internal fun releaseFocus(owner: Any) {
        focusHints.removeAll { it.first === owner }
    }

    /** The hints to show now. Reads snapshot state: call from a composable or an event. */
    val current: HintSpec
        get() {
            val base = specs.lastOrNull()?.second ?: HintSpec()
            val focus = focusHints.lastOrNull()?.second ?: return base
            val right =
                if (focus.hidesSelect) {
                    base.right.filterNot { PadButton.A in it.buttons }
                } else {
                    base.right
                }
            return HintSpec(base.left, listOf(focus.hint) + right, base.keys)
        }

    /**
     * Runs the hint bound to [button]: one shown on the screen on display, or else a [HintSpec.keys]
     * binding of a screen around it (the tabs' L1 and R1). False if nothing here uses it.
     */
    fun dispatch(button: PadButton, repeat: Boolean): Boolean {
        val spec = current
        val outer = specs.dropLast(1).asReversed().flatMap { it.second.keys }
        val hint =
            (spec.left + spec.right + spec.keys + outer).firstOrNull {
                it.keyHandled && button in it.buttons
            } ?: return false
        if (repeat && !hint.repeat) return true
        hint.onPress?.invoke(button)
        return true
    }
}

val LocalHintHost = staticCompositionLocalOf<HintHost?> { null }

/**
 * Publishes the hints of this screen while it is composed. Call it first in the screen, before
 * its content, so an inner screen (a sub-page) publishes after it and wins.
 */
@Composable
fun PublishHints(spec: HintSpec) {
    val host = LocalHintHost.current ?: return
    val owner = remember { Any() }
    SideEffect { host.publish(owner, spec) }
    DisposableEffect(host, owner) { onDispose { host.release(owner) } }
}

/**
 * Adds [hint] to the hint bar while this element has focus ([hidesSelect]: in place of A's, for a
 * slider whose A does nothing). Place it before the element's clickable or focusable.
 */
fun Modifier.focusHint(hint: Hint?, hidesSelect: Boolean = false): Modifier = composed {
    val host = LocalHintHost.current
    val owner = remember { Any() }
    var focused by remember { mutableStateOf(false) }
    SideEffect {
        if (host != null) {
            if (focused && hint != null) {
                host.claimFocus(owner, FocusHint(hint, hidesSelect))
            } else {
                host.releaseFocus(owner)
            }
        }
    }
    DisposableEffect(host, owner) { onDispose { host?.releaseFocus(owner) } }
    this.onFocusChanged { focused = it.isFocused }
}

/** Hint for A: tapping it presses the focused control, as A does. */
@Composable
fun selectHint(label: String): Hint {
    val view = LocalView.current
    return Hint(listOf(PadButton.A), label, keyHandled = false) {
        val now = SystemClock.uptimeMillis()
        view.dispatchKeyEvent(
            KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0)
        )
        view.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0))
    }
}

/** Hint for B: tapping it goes back, as B does. */
@Composable
fun backHint(label: String): Hint {
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    return Hint(listOf(PadButton.B), label, keyHandled = false) { dispatcher?.onBackPressed() }
}

/**
 * The bottom band of every ThorOS screen (design `HintBar`, 40 dp), in place of the navigation
 * bar: what the shoulders do on the left, the face buttons on the right with A last. Every hint
 * is a tap target that does what its button does; none takes the D-pad focus.
 */
@Composable
fun HintBar(spec: HintSpec, modifier: Modifier = Modifier) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .height(HintBarHeight)
                .background(ThorColors.Ground)
                .drawBehind {
                    drawRect(ThorColors.Line, size = Size(size.width, 1.dp.toPx()))
                }
                .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        spec.left.forEach { HintItem(it) }
        Spacer(Modifier.weight(1f))
        spec.right.forEach { HintItem(it) }
    }
}

/** The hint bar of the screen on display, as published to [host]. */
@Composable
fun HintBar(host: HintHost, modifier: Modifier = Modifier) {
    HintBar(host.current, modifier)
}

val HintBarHeight = 40.dp

@Composable
private fun HintItem(hint: Hint) {
    val dpad = stringResource(R.string.glyph_dpad)
    val description =
        (hint.buttons.map { if (it.kind == PadButton.Kind.DPAD) dpad else it.label } + hint.label)
            .filter { it.isNotEmpty() }
            .joinToString(" ")
    val onPress = hint.onPress
    Row(
        modifier =
            Modifier.fillMaxHeight()
                .clip(RoundedCornerShape(8.dp))
                .focusProperties { canFocus = false }
                .clickable(enabled = onPress != null, role = Role.Button) {
                    onPress?.invoke(hint.buttons.last())
                }
                .semantics { contentDescription = description }
                .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            modifier = Modifier.clearAndSetSemantics {},
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            hint.buttons.forEach { button ->
                if (hint.buttons.size > 1 && onPress != null) {
                    // Each of a pair (L2 R2) does its own half when tapped.
                    Box(
                        modifier =
                            Modifier.fillMaxHeight()
                                .focusProperties { canFocus = false }
                                .clickable { onPress(button) },
                        contentAlignment = Alignment.Center,
                    ) {
                        ButtonGlyph(button)
                    }
                } else {
                    ButtonGlyph(button)
                }
            }
        }
        Text(
            text = hint.label,
            style = ThorType.Label,
            color = ThorColors.InkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

/**
 * The controller's keys for a ThorOS window: L1, R1, L2, R2, X and Y go to the hints of the screen
 * on display ([HintHost.dispatch]) and are always taken from the window, so a button a screen
 * doesn't use does nothing (no fallback to Back or select). The analog triggers count as L2 and
 * R2 presses when they cross half travel, for the Analog trigger mode, which sends no key.
 */
class PadInput(private val dispatch: (PadButton, Boolean) -> Unit) {
    private val axisHeld = BooleanArray(2)
    private val lastKeyDown = LongArray(2) { Long.MIN_VALUE / 2 }
    private val lastAxisPress = LongArray(2) { Long.MIN_VALUE / 2 }

    /** True if the key was taken. */
    fun onKey(event: KeyEvent): Boolean {
        val button = PadButton.fromKeyCode(event.keyCode) ?: return false
        if (!button.routed) return false
        if (event.action != KeyEvent.ACTION_DOWN) return true
        val side = triggerSide(button)
        if (side >= 0 && event.repeatCount == 0) {
            lastKeyDown[side] = event.eventTime
            // Trigger mode Both sends the key and the axis for one press.
            if (event.eventTime - lastAxisPress[side] < SAME_PRESS_MS) return true
        }
        dispatch(button, event.repeatCount > 0)
        return true
    }

    /** Edge-detects the analog triggers. Never takes the event. */
    fun onMotion(event: MotionEvent) {
        if (!event.isFromSource(InputDevice.SOURCE_JOYSTICK)) return
        if (event.actionMasked != MotionEvent.ACTION_MOVE) return
        for (side in 0..1) {
            val value =
                if (side == 0) {
                    maxOf(
                        event.getAxisValue(MotionEvent.AXIS_LTRIGGER),
                        event.getAxisValue(MotionEvent.AXIS_BRAKE),
                    )
                } else {
                    maxOf(
                        event.getAxisValue(MotionEvent.AXIS_RTRIGGER),
                        event.getAxisValue(MotionEvent.AXIS_GAS),
                    )
                }
            if (!axisHeld[side] && value > PRESS_AT) {
                axisHeld[side] = true
                if (event.eventTime - lastKeyDown[side] >= SAME_PRESS_MS) {
                    lastAxisPress[side] = event.eventTime
                    dispatch(if (side == 0) PadButton.L2 else PadButton.R2, false)
                }
            } else if (axisHeld[side] && value < RELEASE_AT) {
                axisHeld[side] = false
            }
        }
    }

    private fun triggerSide(button: PadButton): Int =
        when (button) {
            PadButton.L2 -> 0
            PadButton.R2 -> 1
            else -> -1
        }

    private companion object {
        const val PRESS_AT = 0.5f
        const val RELEASE_AT = 0.3f

        /** A key and an axis press of one trigger closer than this are one press. */
        const val SAME_PRESS_MS = 300L
    }
}

/**
 * The hint bar takes the place of the navigation bar on ThorOS screens: hide it (a swipe from
 * the edge still shows it for a moment) and keep the status bar.
 */
object SystemBars {
    fun hideNavigation(window: Window) {
        val controller = window.insetsController ?: return
        controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsets.Type.navigationBars())
    }
}

/**
 * Keeps the navigation bar hidden while a dialog is up: a dialog is its own window and would
 * bring the bar back. Call it from inside the dialog's content.
 */
@Composable
fun HideNavigationInDialog() {
    val view = LocalView.current
    LaunchedEffect(view) { (view.parent as? DialogWindowProvider)?.window?.let(SystemBars::hideNavigation) }
}
