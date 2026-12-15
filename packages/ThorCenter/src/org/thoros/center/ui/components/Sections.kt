/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The sections of a scrolling tab, for L2 and R2: where each one starts, and whether the focus is
 * in it. The tab's scroll position lives here too, so it survives a sub-page and a tab change.
 */
@Stable
class SectionState(val scroll: ScrollState = ScrollState(0)) {
    internal class Entry(val requester: FocusRequester) {
        var top = 0f
        var hasFocus = false
    }

    private val entries = LinkedHashMap<String, Entry>()
    private var lastIndex = -1
    private var lastScroll = -1

    internal fun entry(key: String): Entry = entries.getOrPut(key) { Entry(FocusRequester()) }

    internal fun remove(key: String) {
        entries.remove(key)
    }

    /**
     * Moves [delta] sections down (or up when negative): scrolls the section's start to the top
     * and, when [focus], focuses its first control. It stops at the first and the last section.
     */
    suspend fun jump(delta: Int, focus: Boolean) {
        val list = entries.entries.sortedBy { it.value.top }
        if (list.isEmpty()) return
        val focused = list.indexOfFirst { it.value.hasFocus }
        val current =
            when {
                focused >= 0 -> focused
                lastIndex in list.indices && scroll.value == lastScroll -> lastIndex
                else ->
                    list.indexOfLast { it.value.top <= scroll.value + 1f }.coerceAtLeast(0)
            }
        val target = (current + delta).coerceIn(0, list.lastIndex)
        if (target == current && focused >= 0) return
        go(list[target].value, focus)
        lastIndex = target
        lastScroll = scroll.value
    }

    /**
     * Shows the section [key] (a deep link), focusing its first control when [focus].
     *
     * The tab may still be loading: its settings are read off the main thread, which moves the
     * section down and makes the page longer after the first frames. So it keeps the section at the
     * top for [SETTLE_NANOS], and lets go as soon as anything else scrolls the page: a touch, or
     * the focus moving.
     */
    suspend fun goTo(key: String, focus: Boolean) {
        val deadline = System.nanoTime() + SETTLE_NANOS
        var focused = !focus
        var placed = -1
        while (System.nanoTime() < deadline) {
            val entry = entries[key]
            if (entry != null) {
                if (!focused) {
                    entry.requester.requestFocus()
                    focused = true
                    // Let the focused control scroll itself into view first.
                    withFrameNanos {}
                } else if (placed >= 0 && scroll.value != placed) {
                    break // the user scrolled
                }
                val target = entry.top.roundToInt().coerceIn(0, scroll.maxValue)
                if (scroll.value != target) scroll.scrollTo(target)
                placed = scroll.value
            }
            withFrameNanos {}
        }
        val entry = entries[key] ?: return
        lastIndex = entries.values.sortedBy { it.top }.indexOf(entry)
        lastScroll = scroll.value
    }

    private suspend fun go(entry: Entry, focus: Boolean) {
        if (focus) {
            entry.requester.requestFocus()
            // Let the focused control scroll itself into view first, then align the section.
            withFrameNanos {}
        }
        val target = entry.top.roundToInt().coerceIn(0, scroll.maxValue)
        if (abs(scroll.value - target) > 0) scroll.animateScrollTo(target, tween(160))
    }
}

/** How much room the focus keeps from a scrolling list's top and bottom edges. */
val FocusScrollMargin = 40.dp

/**
 * Scrolls a focused control into view with [marginPx] to spare on each side, so the focus ring
 * isn't clipped and part of the next row shows (the default stops with it flush to the edge). A
 * control too tall for the margins gets what room is left.
 */
class MarginBringIntoViewSpec(private val marginPx: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val margin = min(marginPx, ((containerSize - size) / 2f).coerceAtLeast(0f))
        val leading = offset - margin
        val trailing = offset + size + margin
        return when {
            leading >= 0f && trailing <= containerSize -> 0f
            leading < 0f && trailing > containerSize -> 0f
            abs(leading) < abs(trailing - containerSize) -> leading
            else -> trailing - containerSize
        }
    }
}

/** How long a deep link keeps its section in place while the tab loads. */
private const val SETTLE_NANOS = 2_000_000_000L

/**
 * Marks a section of a [PaneScaffold] for L2 and R2. Put it on a direct child of the scaffold's
 * column so its position is measured in the scrolling content.
 */
@Composable
fun Modifier.paneSection(state: SectionState, key: String): Modifier {
    val entry = remember(state, key) { state.entry(key) }
    DisposableEffect(state, key) { onDispose { state.remove(key) } }
    return this.onGloballyPositioned { entry.top = it.positionInParent().y }
        .focusRequester(entry.requester)
        .onFocusChanged { entry.hasFocus = it.hasFocus }
        .focusGroup()
}

/**
 * The scrolling column of a tab or a sub-page: 16 dp sides, sections 16 dp apart. Pass the tab's
 * [scrollState] so the position is kept while a sub-page is open.
 */
@Composable
fun PaneScaffold(
    scrollState: ScrollState = rememberScrollState(),
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(SectionGap),
        content = content,
    )
}

/** How many sub-pages are open: the tab bar gives way to the sub-page's header while any is. */
class SubPageHost {
    var open by mutableIntStateOf(0)
        private set

    internal fun opened() {
        open++
    }

    internal fun closed() {
        open--
    }
}

val LocalSubPageHost = staticCompositionLocalOf<SubPageHost?> { null }

/** True when the controller is in use (the focus ring shows). */
fun InputModeManager.isKeyboard(): Boolean = inputMode == InputMode.Keyboard

/**
 * A page under a tab (design: one level deep): its header with Back in place of the tab bar, its
 * [hints], and a scrolling column. B and Back close it. With the controller in use it opens with
 * focus on its first control.
 */
@Composable
fun SubPage(
    title: String,
    onBack: () -> Unit,
    hints: HintSpec,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    subtitle: String? = null,
    subtitleChanged: Boolean = false,
    scrollState: ScrollState = rememberScrollState(),
    focusKey: Any? = Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    PublishHints(hints)
    val host = LocalSubPageHost.current
    DisposableEffect(host) {
        host?.opened()
        onDispose { host?.closed() }
    }
    BackHandler(onBack = onBack)
    val focus = remember { FocusRequester() }
    val input = LocalInputModeManager.current
    LaunchedEffect(focusKey) {
        withFrameNanos {}
        if (input.isKeyboard()) focus.requestFocus()
    }
    Column(modifier = modifier.fillMaxSize()) {
        SubPageHeader(
            title = title,
            onBack = onBack,
            leading = leading,
            subtitle = subtitle,
            subtitleChanged = subtitleChanged,
        )
        Column(
            modifier =
                Modifier.weight(1f)
                    .fillMaxWidth()
                    .focusRequester(focus)
                    .focusGroup()
                    .verticalScroll(scrollState)
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(SectionGap),
            content = content,
        )
    }
}

/**
 * Remembers which row opened a sub-page or a dialog, to give it the focus back on return
 * (design: "coming back returns focus to the row that opened it").
 */
@Stable
class Opener {
    private val requesters = HashMap<Any, FocusRequester>()
    internal var last: Any? = null

    fun requester(key: Any): FocusRequester = requesters.getOrPut(key) { FocusRequester() }

    /** Call when the row [key] opens something. */
    fun opened(key: Any) {
        last = key
    }
}

@Composable
fun rememberOpener(): Opener = remember { Opener() }

/** Lets [opener] find this row again. Place it before the row's clickable. */
fun Modifier.opener(opener: Opener, key: Any): Modifier = this.focusRequester(opener.requester(key))

/**
 * Put in the content a sub-page replaces: when it comes back, the row that opened the sub-page
 * gets the focus again (with the controller in use).
 */
@Composable
fun RestoreFocus(opener: Opener) {
    val input = LocalInputModeManager.current
    LaunchedEffect(opener) {
        val key = opener.last ?: return@LaunchedEffect
        opener.last = null
        withFrameNanos {}
        if (input.isKeyboard()) opener.requester(key).requestFocus()
    }
}
