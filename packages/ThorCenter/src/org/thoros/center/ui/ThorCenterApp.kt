/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.alpha
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.thoros.center.R
import org.thoros.center.ui.components.Hint
import org.thoros.center.ui.components.HintBar
import org.thoros.center.ui.components.HintHost
import org.thoros.center.ui.components.HintSpec
import org.thoros.center.ui.components.LocalHintHost
import org.thoros.center.ui.components.LocalSubPageHost
import org.thoros.center.ui.components.PadButton
import org.thoros.center.ui.components.PublishHints
import org.thoros.center.ui.components.SectionState
import org.thoros.center.ui.components.SubPageHost
import org.thoros.center.ui.components.TabBar
import org.thoros.center.ui.components.Toast
import org.thoros.center.ui.components.backHint
import org.thoros.center.ui.components.isKeyboard
import org.thoros.center.ui.components.selectHint
import org.thoros.center.ui.panes.ControlsTab
import org.thoros.center.ui.panes.GamesTab
import org.thoros.center.ui.panes.HomeTab
import org.thoros.center.ui.panes.PowerTab
import org.thoros.center.ui.panes.ScreensTab

/** The five tabs of Thor Center, in order. */
enum class Tab(val key: String, @StringRes val title: Int) {
    HOME("home", R.string.tab_home),
    GAMES("games", R.string.tab_games),
    POWER("power", R.string.tab_power),
    SCREENS("screens", R.string.tab_screens),
    CONTROLS("controls", R.string.tab_controls);

    companion object {
        fun fromKey(key: String?): Tab? = entries.firstOrNull { it.key == key }
    }
}

/** The sections of the tabs, for L2 / R2 and for deep links. */
object Section {
    const val STATUS = "status"
    const val PROFILE = "profile"
    const val CURRENT = "current"
    const val FAN = "fan"
    const val BATTERY = "battery"
    const val ADVANCED = "advanced"
    const val NPU = "npu"
    const val SCREENS = "screens"
    const val BRIGHTNESS = "brightness"
    const val REFRESH = "refresh"
    const val TWO_SCREENS = "two_screens"
    const val ORIENTATION = "orientation"
    const val BURN_IN = "burn_in"
    const val CONTROLLER = "controller"
    const val BUTTONS = "buttons"
    const val STICKS = "sticks"
    const val LIGHTING = "lighting"
    const val ABOUT = "about"
}

/** Where to go: a tab, and a section of it to show (null: the top). */
data class Destination(val tab: Tab, val section: String? = null)

/**
 * The panes of earlier versions of Thor Center. Their keys stay valid in EXTRA_PANE and as the
 * prefix of Settings search keys; each now leads to the tab and section that hold it.
 */
enum class Pane(val key: String, val destination: Destination) {
    OVERVIEW("overview", Destination(Tab.HOME)),
    GAMES("games", Destination(Tab.GAMES)),
    PERFORMANCE("performance", Destination(Tab.POWER, Section.PROFILE)),
    COOLING("cooling", Destination(Tab.POWER, Section.FAN)),
    DISPLAYS("displays", Destination(Tab.SCREENS)),
    CONTROLS("controls", Destination(Tab.CONTROLS)),
    LIGHTING("lighting", Destination(Tab.CONTROLS, Section.LIGHTING)),
    BATTERY("battery", Destination(Tab.POWER, Section.BATTERY)),
    ADVANCED("advanced", Destination(Tab.POWER, Section.ADVANCED));

    companion object {
        /** The pane for a pane key or a Settings search key such as "cooling_fan_mode". */
        fun fromKey(key: String?): Pane? {
            if (key.isNullOrEmpty()) return null
            return entries.firstOrNull { key == it.key || key.startsWith(it.key + "_") }
        }
    }
}

/** Settings search keys that lead to a more precise section than their pane's. */
private val SearchSections =
    mapOf(
        "displays_screens" to Section.SCREENS,
        "displays_brightness" to Section.BRIGHTNESS,
        "displays_refresh" to Section.REFRESH,
        "displays_controller_focus" to Section.TWO_SCREENS,
        "displays_keyboard" to Section.TWO_SCREENS,
        "displays_keyboard_wakes" to Section.TWO_SCREENS,
        "displays_force_landscape" to Section.ORIENTATION,
        "displays_bottom_nav" to Section.TWO_SCREENS,
        "displays_pixel_shift" to Section.BURN_IN,
        "displays_pixel_refresh" to Section.BURN_IN,
        "displays_lid" to Section.ORIENTATION,
        "advanced_npu" to Section.NPU,
        "controls_layout" to Section.CONTROLLER,
        "controls_trigger_mode" to Section.CONTROLLER,
        "controls_threshold" to Section.CONTROLLER,
        "controls_polling_rate" to Section.CONTROLLER,
        "controls_rumble" to Section.CONTROLLER,
        "controls_ayn_button" to Section.BUTTONS,
        "controls_home_in_games" to Section.BUTTONS,
        "controls_m1" to Section.BUTTONS,
        "controls_m2" to Section.BUTTONS,
        "controls_remap" to Section.BUTTONS,
        "controls_calibrate" to Section.STICKS,
        "controls_ignore" to Section.STICKS,
        "controls_gyro" to Section.STICKS,
        "controls_mouse" to Section.STICKS,
    )

object Destinations {
    /** A pane key, a Settings search key or a tab key; null if it names none of them. */
    fun fromKey(key: String?): Destination? {
        if (key.isNullOrEmpty()) return null
        val pane = Pane.fromKey(key)
        if (pane != null) {
            val section = SearchSections[key] ?: pane.destination.section
            return Destination(pane.destination.tab, section)
        }
        return Tab.fromKey(key)?.let { Destination(it) }
    }
}

/** The current tab and a pending deep link into one of its sections. Owned by the activity. */
class ThorNavigation(initial: Tab = Tab.HOME) {
    var tab by mutableStateOf(initial)

    /** A section to show once its tab is laid out. */
    var pendingSection by mutableStateOf<String?>(null)

    fun open(destination: Destination) {
        tab = destination.tab
        pendingSection = destination.section
    }
}

/**
 * Thor Center: the tab bar (L1 / R1), the content column of the current tab (620 dp at most, so a
 * page looks the same on both screens), and the hint bar in place of the navigation bar.
 */
@Composable
fun ThorCenterApp(navigation: ThorNavigation, hints: HintHost) {
    val subPages = remember { SubPageHost() }
    val sections = remember { Tab.entries.associateWith { SectionState() } }
    val contentFocus = remember { FocusRequester() }
    val input = LocalInputModeManager.current
    val context = LocalContext.current
    var toast by remember { mutableStateOf<String?>(null) }
    val tab = navigation.tab

    LaunchedEffect(Unit) {
        UiMessages.messages.collect {
            toast = context.getString(it)
            delay(ToastMillis)
            toast = null
        }
    }

    // A new tab starts with focus on its first control when the controller is in use.
    LaunchedEffect(tab) {
        withFrameNanos {}
        if (input.isKeyboard() && subPages.open == 0) contentFocus.requestFocus()
    }

    // A deep link to a section: wait for the tab to be laid out, then show it (goTo keeps it in
    // place while the tab finishes loading). Switching tabs meanwhile drops it.
    val pending = navigation.pendingSection
    LaunchedEffect(tab, pending) {
        if (pending == null) return@LaunchedEffect
        try {
            withFrameNanos {}
            withFrameNanos {}
            sections.getValue(tab).goTo(pending, input.isKeyboard())
        } finally {
            navigation.pendingSection = null
        }
    }

    CompositionLocalProvider(LocalHintHost provides hints, LocalSubPageHost provides subPages) {
        // L1 and R1 change the tab from anywhere but a sub-page (which may use them itself).
        val tabLabel = stringResource(R.string.hint_tab)
        PublishHints(
            HintSpec(
                keys =
                    if (subPages.open == 0) {
                        listOf(
                            Hint(listOf(PadButton.L1, PadButton.R1), tabLabel) { button ->
                                val step = if (button == PadButton.L1) -1 else 1
                                val all = Tab.entries
                                navigation.open(
                                    Destination(
                                        all[(all.indexOf(navigation.tab) + step + all.size) % all.size]
                                    )
                                )
                            }
                        )
                    } else {
                        emptyList()
                    }
            )
        )
        Column(
            modifier =
                Modifier.fillMaxSize()
                    .background(ThorColors.Ground)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            if (subPages.open == 0) {
                TabBar(
                    tabs = Tab.entries,
                    selected = tab,
                    label = { stringResource(it.title) },
                    onSelect = { navigation.open(Destination(it)) },
                )
            }
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.TopCenter,
            ) {
                Box(
                    modifier =
                        Modifier.widthIn(max = ContentMaxWidth)
                            .fillMaxWidth()
                            .fillMaxHeight()
                            .focusRequester(contentFocus)
                            .focusGroup()
                ) {
                    val state = sections.getValue(tab)
                    when (tab) {
                        Tab.HOME -> HomeTab(state, onNavigate = navigation::open)
                        Tab.GAMES -> GamesTab(state)
                        Tab.POWER -> PowerTab(state)
                        Tab.SCREENS -> ScreensTab(state)
                        Tab.CONTROLS -> ControlsTab(state)
                    }
                }
                // A plain fade: AnimatedVisibility here would resolve to the Column's version.
                var lastToast by remember { mutableStateOf("") }
                if (toast != null) lastToast = toast.orEmpty()
                val toastAlpha by
                    animateFloatAsState(if (toast != null) 1f else 0f, tween(160), label = "toast")
                if (toastAlpha > 0f) {
                    Toast(
                        message = lastToast,
                        modifier =
                            Modifier.align(Alignment.BottomCenter)
                                .padding(16.dp)
                                .alpha(toastAlpha)
                                .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
            HintBar(hints)
        }
    }
}

/** Width of the content column on the top screen: the bottom screen's width. */
private val ContentMaxWidth = 620.dp

private const val ToastMillis = 2500L

/**
 * Publishes the hints of a tab: L2 / R2 move between its sections when it has several
 * ([sectioned]), B goes back (leaving Thor Center), A selects.
 */
@Composable
fun TabHints(sections: SectionState, sectioned: Boolean = true, extraRight: List<Hint> = emptyList()) {
    val scope = rememberCoroutineScope()
    val input = LocalInputModeManager.current
    val sectionLabel = stringResource(R.string.hint_section)
    val back = backHint(stringResource(R.string.hint_back))
    val select = selectHint(stringResource(R.string.hint_select))
    PublishHints(
        HintSpec(
            left =
                if (sectioned) {
                    listOf(
                        Hint(listOf(PadButton.L2, PadButton.R2), sectionLabel) { button ->
                            scope.launch {
                                sections.jump(
                                    if (button == PadButton.L2) -1 else 1,
                                    input.isKeyboard(),
                                )
                            }
                        }
                    )
                } else {
                    emptyList()
                },
            right = extraRight + listOf(back, select),
        )
    )
}
