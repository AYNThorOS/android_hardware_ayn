/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.quickpanel

import android.graphics.Bitmap
import android.text.format.DateFormat
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.util.Date
import kotlinx.coroutines.Dispatchers
import lineageos.health.HealthInterface
import kotlinx.coroutines.withContext
import org.thoros.center.R
import org.thoros.center.ThorSettings
import org.thoros.center.battery.BatteryStats
import org.thoros.center.displays.AppScreens
import org.thoros.center.displays.ControllerFocus
import org.thoros.center.displays.Screen
import org.thoros.center.mirror.MirrorActivity
import org.thoros.center.profiles.GameProfiles
import org.thoros.center.stats.NowStrip
import org.thoros.center.stats.StatsOverlayService
import org.thoros.center.stats.StatsSampler
import org.thoros.center.ui.Labels
import org.thoros.center.ui.ThorColors
import org.thoros.center.ui.ThorType
import org.thoros.center.ui.components.Choice
import org.thoros.center.ui.components.FocusRingReach
import org.thoros.center.ui.components.Hint
import org.thoros.center.ui.components.HintBar
import org.thoros.center.ui.components.HintHost
import org.thoros.center.ui.components.HintSpec
import org.thoros.center.ui.components.LocalHintHost
import org.thoros.center.ui.components.PadButton
import org.thoros.center.ui.components.PillButton
import org.thoros.center.ui.components.PublishHints
import org.thoros.center.ui.components.SegmentedChoice
import org.thoros.center.ui.components.ThorShapes
import org.thoros.center.ui.components.ThorSlider
import org.thoros.center.ui.components.ToggleChip
import org.thoros.center.ui.components.backHint
import org.thoros.center.ui.components.focusRing
import org.thoros.center.ui.components.ringRoom
import org.thoros.center.ui.components.selectHint
import org.thoros.center.ui.panes.joinSummary
import org.thoros.center.vm.ControlsViewModel
import org.thoros.center.vm.CoolingViewModel
import org.thoros.center.vm.DisplaysViewModel
import org.thoros.center.vm.LightingViewModel
import org.thoros.center.vm.PerformanceViewModel
import vendor.ayn.hardware.handheld.FanMode
import vendor.ayn.hardware.handheld.PerformanceProfile

/** The app the panel acts on. */
class PanelApp(
    val taskId: Int,
    val packageName: String,
    val displayId: Int,
    val label: String,
    val icon: Bitmap?,
    /** The screen it is on. */
    val screen: Screen,
    /** Whether there is another screen to move it to. */
    val canMove: Boolean,
)

/** The panel's actions, all done by QuickPanelActivity. */
class PanelActions(
    val onMove: (PanelApp) -> Unit,
    val onSwap: () -> Unit,
    val onScreenshot: (PanelApp?) -> Unit,
    val onOpenThorCenter: () -> Unit,
    val onGameProfile: (PanelApp) -> Unit,
    val onBlankBottom: (Boolean) -> Unit,
    val onMirror: (PanelApp?) -> Unit,
    val onMapping: (PanelApp) -> Unit,
    val onScreenOff: () -> Unit,
)

private class TileSpec(
    val label: String,
    val value: String,
    val on: Boolean,
    @DrawableRes val icon: Int,
    val enabled: Boolean = true,
    /** A bottom screen tool: left out of the top screen sheet while the bottom screen is off. */
    val needsBottom: Boolean = false,
    val onClick: () -> Unit,
)

/** The Stats tile's value: the overlay's style. */
private fun statsStyleLabel(style: Int): Int =
    when (style) {
        ThorSettings.STATS_COMPACT -> R.string.stats_overlay_compact
        ThorSettings.STATS_STANDARD -> R.string.stats_overlay_standard
        ThorSettings.STATS_BOTTOM -> R.string.stats_overlay_bottom
        else -> R.string.qp_off
    }

private val LAYOUT_CYCLE =
    listOf(
        ControlsViewModel.LAYOUT_XBOX,
        ControlsViewModel.LAYOUT_NINTENDO,
        ControlsViewModel.LAYOUT_SWITCH,
    )

/** The Controller type tile's value: the same names as in Controls. */
private fun layoutLabel(layout: String): Int =
    when (layout) {
        ControlsViewModel.LAYOUT_NINTENDO -> R.string.layout_nintendo
        ControlsViewModel.LAYOUT_SWITCH -> R.string.layout_switch
        else -> R.string.layout_xbox
    }

private val FAN_CYCLE = listOf(FanMode.AUTO, FanMode.QUIET, FanMode.BALANCED, FanMode.PERFORMANCE)

/**
 * The quick panel. [sheet]: drawn as a 620 dp sheet over a scrim (on the top screen, with the
 * bottom one off) instead of filling the screen.
 */
/** Width of the quick panel sheet on the top screen (design: docked right). */
private val SheetWidth = 400.dp

/** How much L2 and R2 change the brightness per press. */
private const val BRIGHTNESS_STEP = 5f

/**
 * The quick panel. On the bottom screen it fills the screen; with [sheet] (on the top screen,
 * with the bottom one off) it is a 400 dp sheet docked right over a scrim, so the game shows
 * beside it. The hint bar takes the place of the navigation bar in both.
 */
@Composable
fun QuickPanel(
    sheet: Boolean,
    here: Screen,
    findApp: () -> PanelApp?,
    actions: PanelActions,
    hints: HintHost,
    onClose: () -> Unit,
) {
    CompositionLocalProvider(LocalHintHost provides hints) {
        if (sheet) {
            Box(
                modifier =
                    Modifier.fillMaxSize()
                        .background(ThorColors.Scrim)
                        // A tap outside the sheet closes it. Not a clickable: the scrim must not
                        // take the D-pad focus.
                        .pointerInput(onClose) { detectTapGestures { onClose() } }
            ) {
                Column(
                    modifier =
                        Modifier.align(Alignment.CenterEnd)
                            .width(SheetWidth)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp))
                            .background(ThorColors.Ground)
                            // Taps on the sheet don't reach the scrim.
                            .pointerInput(Unit) { detectTapGestures {} }
                            .windowInsetsPadding(WindowInsets.safeDrawing)
                ) {
                    PanelContent(
                        sheet = true,
                        here = here,
                        findApp = findApp,
                        actions = actions,
                        modifier = Modifier.weight(1f),
                    )
                    HintBar(hints)
                }
            }
        } else {
            Column(
                modifier =
                    Modifier.fillMaxSize()
                        .background(ThorColors.Ground)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
            ) {
                PanelContent(
                    sheet = false,
                    here = here,
                    findApp = findApp,
                    actions = actions,
                    modifier = Modifier.weight(1f),
                )
                HintBar(hints)
            }
        }
    }
}

@Composable
private fun PanelContent(
    sheet: Boolean,
    here: Screen,
    findApp: () -> PanelApp?,
    actions: PanelActions,
    modifier: Modifier = Modifier,
) {
    val displays: DisplaysViewModel = viewModel()
    val performance: PerformanceViewModel = viewModel()
    val cooling: CoolingViewModel = viewModel()
    val lighting: LightingViewModel = viewModel()
    val controls: ControlsViewModel = viewModel()

    val state by displays.state.collectAsStateWithLifecycle()
    val screenMode by displays.screenMode.collectAsStateWithLifecycle()
    val generation by displays.displayGeneration.collectAsStateWithLifecycle()
    val keyboardOnBottom by displays.keyboardOnBottom.collectAsStateWithLifecycle()
    val forceLandscape by displays.forceLandscape.collectAsStateWithLifecycle()
    val perf by performance.state.collectAsStateWithLifecycle()
    val fan by cooling.state.collectAsStateWithLifecycle()
    val lights by lighting.state.collectAsStateWithLifecycle()
    val pad by controls.state.collectAsStateWithLifecycle()
    val fanLive by cooling.live.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val cr = context.contentResolver
    val bottomBlank by
        remember { ThorSettings.intFlow(cr, ThorSettings.BOTTOM_BLANK, 0) }
            .collectAsStateWithLifecycle(0)
    val appScreens by
        remember { AppScreens.flow(cr) }.collectAsStateWithLifecycle(emptyMap())
    val profiles by
        remember { GameProfiles.flow(cr) }.collectAsStateWithLifecycle(emptyMap())
    val statsOverlay by
        remember { ThorSettings.intFlow(cr, ThorSettings.STATS_OVERLAY, ThorSettings.STATS_OFF) }
            .collectAsStateWithLifecycle(ThorSettings.STATS_OFF)
    val bypass by
        remember { ThorSettings.intFlow(cr, ThorSettings.BYPASS_GAMING, 0) }
            .collectAsStateWithLifecycle(0)
    val bypassActive by
        remember { ThorSettings.intFlow(cr, ThorSettings.BYPASS_ACTIVE, 0) }
            .collectAsStateWithLifecycle(0)
    val bypassSupported by
        produceState(false) {
            value = withContext(Dispatchers.IO) { HealthInterface.isChargingControlSupported(context) }
        }
    val mouseMode by
        remember { ThorSettings.intFlow(cr, ThorSettings.MOUSE_MODE, 0) }
            .collectAsStateWithLifecycle(0)
    val gyroMode by
        remember { ThorSettings.intFlow(cr, ThorSettings.GYRO_MODE, ThorSettings.GYRO_OFF) }
            .collectAsStateWithLifecycle(ThorSettings.GYRO_OFF)
    val keyboardWakes by
        remember { ThorSettings.intFlow(cr, ThorSettings.KEYBOARD_WAKES_BOTTOM, 1) }
            .collectAsStateWithLifecycle(1)
    // Updates each second while the panel is in front.
    val statsHistory by
        remember { StatsSampler.history(context) }.collectAsStateWithLifecycle(null)

    var app by remember { mutableStateOf<PanelApp?>(null) }
    LaunchedEffect(generation) {
        displays.refresh()
        controls.refresh()
        app = withContext(Dispatchers.IO) { findApp() }
    }
    // A profile also sets its fan curve.
    LaunchedEffect(perf.applied) { if (perf.applied > 0) cooling.refresh() }
    // The panel's own screen is being switched off.
    LaunchedEffect(screenMode) {
        val off =
            when (screenMode) {
                ThorSettings.SCREEN_MODE_TOP_ONLY -> Screen.BOTTOM
                ThorSettings.SCREEN_MODE_BOTTOM_ONLY -> Screen.TOP
                else -> null
            }
        if (off == here && state.dual) actions.onScreenOff()
    }

    val topOn = state.topDisplayId != null && screenMode != ThorSettings.SCREEN_MODE_BOTTOM_ONLY
    val bottomOn =
        state.dual &&
            state.bottomDisplayId != null &&
            screenMode != ThorSettings.SCREEN_MODE_TOP_ONLY
    val blanked = bottomBlank != 0
    val bottomOff = screenMode == ThorSettings.SCREEN_MODE_TOP_ONLY
    val topApp = app?.takeIf { it.screen == Screen.TOP }
    // Why the bottom screen tools (mirror, touch mapping) can't be used now: shown as their value.
    val toolsBlocked: Int? =
        when {
            bottomOff -> R.string.qp_keyboard_off
            blanked -> R.string.qp_reason_blanked
            topApp == null && here == Screen.BOTTOM -> R.string.qp_reason_no_app
            else -> null
        }

    // In the order they matter in a game: performance and heat, then the bottom screen and its
    // tools, then the settings that are usually set once. A tile is lit when the thing it names
    // is on, or, for the ones that cycle, when it isn't on its automatic choice.
    val tiles = buildList {
        val profile = perf.profile
        if (perf.available == true && profile != null) {
            add(
                TileSpec(
                    label = stringResource(R.string.qp_profile),
                    value = stringResource(Labels.profile(profile)),
                    on = profile != PerformanceProfile.BALANCED,
                    icon = R.drawable.ic_nav_performance,
                ) {
                    val index = Labels.PROFILES.indexOf(profile)
                    performance.setProfile(Labels.PROFILES[(index + 1) % Labels.PROFILES.size])
                }
            )
        }
        if (fan.available == true) {
            add(
                TileSpec(
                    label = stringResource(R.string.qp_fan),
                    value = stringResource(Labels.fanMode(fan.mode)),
                    on = fan.mode != FanMode.AUTO,
                    icon = R.drawable.ic_nav_cooling,
                ) {
                    // Custom and fixed speed go back to Auto.
                    val index = FAN_CYCLE.indexOf(fan.mode)
                    cooling.setMode(
                        if (index < 0) FanMode.AUTO else FAN_CYCLE[(index + 1) % FAN_CYCLE.size]
                    )
                }
            )
        }
        add(
            TileSpec(
                label = stringResource(R.string.qp_stats),
                value = stringResource(statsStyleLabel(statsOverlay)),
                on = statsOverlay != ThorSettings.STATS_OFF,
                icon = R.drawable.ic_cpu,
            ) {
                // Off, or back on in the style picked last.
                ThorSettings.putInt(
                    cr,
                    ThorSettings.STATS_OVERLAY,
                    if (statsOverlay != ThorSettings.STATS_OFF) {
                        ThorSettings.STATS_OFF
                    } else {
                        ThorSettings.getInt(
                            cr,
                            ThorSettings.STATS_OVERLAY_STYLE,
                            ThorSettings.STATS_STANDARD,
                        )
                    },
                )
                StatsOverlayService.startIfEnabled(context)
            }
        )
        if (bypassSupported) {
            add(
                TileSpec(
                    label = stringResource(R.string.qp_bypass),
                    value =
                        stringResource(
                            when {
                                bypassActive != 0 -> R.string.qp_bypass_active
                                bypass != 0 -> R.string.qp_bypass_armed
                                else -> R.string.qp_off
                            }
                        ),
                    on = bypass != 0,
                    icon = R.drawable.ic_nav_battery,
                ) {
                    ThorSettings.putInt(cr, ThorSettings.BYPASS_GAMING, if (bypass != 0) 0 else 1)
                }
            )
        }
        if (state.dual) {
            add(
                TileSpec(
                    label = stringResource(R.string.qp_bottom_screen),
                    value =
                        stringResource(
                            when {
                                bottomOff -> R.string.qp_off
                                blanked -> R.string.qp_blanked
                                else -> R.string.qp_on
                            }
                        ),
                    on = !bottomOff && !blanked,
                    icon = R.drawable.ic_qp_blank,
                    enabled = !bottomOff,
                ) {
                    actions.onBlankBottom(!blanked)
                }
            )
            val mirrorOpen = MirrorActivity.isOpen
            // An open mirror can always be closed.
            val mirrorEnabled = mirrorOpen || (bottomOn && !blanked && topApp != null)
            add(
                TileSpec(
                    label = stringResource(R.string.qp_mirror),
                    value =
                        stringResource(
                            when {
                                mirrorOpen -> R.string.qp_on
                                !mirrorEnabled && toolsBlocked != null -> toolsBlocked
                                else -> R.string.qp_off
                            }
                        ),
                    on = mirrorOpen,
                    icon = R.drawable.ic_qp_mirror,
                    enabled = mirrorEnabled,
                    needsBottom = true,
                ) {
                    actions.onMirror(topApp)
                }
            )
            val mapped = app?.let { profiles[it.packageName]?.mapping?.isNotEmpty() } == true
            val mappingEnabled = bottomOn && !blanked && topApp != null
            add(
                TileSpec(
                    label = stringResource(R.string.qp_touch_mapping),
                    value =
                        stringResource(
                            when {
                                !mappingEnabled && toolsBlocked != null -> toolsBlocked
                                mapped -> R.string.qp_on
                                else -> R.string.qp_off
                            }
                        ),
                    on = mapped && mappingEnabled,
                    icon = R.drawable.ic_qp_touch,
                    enabled = mappingEnabled,
                    needsBottom = true,
                ) {
                    topApp?.let(actions.onMapping)
                }
            )
            val controller =
                when (state.controllerFocus) {
                    ControllerFocus.TOP -> R.string.qp_top_screen
                    ControllerFocus.BOTTOM -> R.string.qp_bottom_screen
                    else -> R.string.controller_follows_focus
                }
            add(
                TileSpec(
                    label = stringResource(R.string.qp_controller),
                    value = stringResource(controller),
                    on = state.controllerFocus != ControllerFocus.FREE,
                    icon = R.drawable.ic_nav_controls,
                    needsBottom = true,
                ) {
                    displays.setControllerFocus(
                        when (state.controllerFocus) {
                            ControllerFocus.FREE -> ControllerFocus.TOP
                            ControllerFocus.TOP -> ControllerFocus.BOTTOM
                            else -> ControllerFocus.FREE
                        }
                    )
                }
            )
        }
        add(
            TileSpec(
                label = stringResource(R.string.qp_mouse),
                value = stringResource(if (mouseMode != 0) R.string.qp_on else R.string.qp_off),
                on = mouseMode != 0,
                icon = R.drawable.ic_qp_touch,
            ) {
                ThorSettings.putInt(cr, ThorSettings.MOUSE_MODE, if (mouseMode != 0) 0 else 1)
            }
        )
        add(
            TileSpec(
                label = stringResource(R.string.qp_gyro),
                value =
                    stringResource(
                        when (gyroMode) {
                            ThorSettings.GYRO_HOLD -> R.string.qp_gyro_hold
                            ThorSettings.GYRO_ALWAYS -> R.string.qp_gyro_always
                            else -> R.string.qp_off
                        }
                    ),
                on = gyroMode != ThorSettings.GYRO_OFF,
                icon = R.drawable.ic_nav_controls,
            ) {
                // Off, or back on in the mode used last (while holding by default).
                if (gyroMode != ThorSettings.GYRO_OFF) {
                    ThorSettings.putInt(cr, ThorSettings.GYRO_LAST_MODE, gyroMode)
                    ThorSettings.putInt(cr, ThorSettings.GYRO_MODE, ThorSettings.GYRO_OFF)
                } else {
                    val last =
                        ThorSettings.getInt(cr, ThorSettings.GYRO_LAST_MODE, ThorSettings.GYRO_HOLD)
                    ThorSettings.putInt(
                        cr,
                        ThorSettings.GYRO_MODE,
                        if (last == ThorSettings.GYRO_ALWAYS) last else ThorSettings.GYRO_HOLD,
                    )
                }
            }
        )
        if (state.dual) {
            // With "Turn the bottom screen on for typing", the keyboard still goes there when the
            // bottom screen is off or blanked: it comes on for it.
            val wakes = keyboardWakes != 0
            val keyboardUsable = bottomOn || wakes
            add(
                TileSpec(
                    label = stringResource(R.string.qp_keyboard),
                    value =
                        stringResource(
                            when {
                                !keyboardUsable -> R.string.qp_keyboard_off
                                keyboardOnBottom && wakes && (!bottomOn || blanked) ->
                                    R.string.qp_keyboard_wakes
                                keyboardOnBottom -> R.string.qp_keyboard_bottom
                                else -> R.string.qp_keyboard_app
                            }
                        ),
                    on = keyboardOnBottom && keyboardUsable,
                    icon = R.drawable.ic_qp_keyboard,
                    enabled = keyboardUsable,
                    needsBottom = !wakes,
                ) {
                    displays.setKeyboardOnBottom(!keyboardOnBottom)
                }
            )
        }
        add(
            TileSpec(
                label = stringResource(R.string.qp_landscape),
                value =
                    stringResource(
                        if (forceLandscape) R.string.qp_landscape_forced
                        else R.string.qp_landscape_app
                    ),
                on = forceLandscape,
                icon = R.drawable.ic_qp_landscape,
            ) {
                displays.setForceLandscape(!forceLandscape)
            }
        )
        if (lights.available == true) {
            add(
                TileSpec(
                    label = stringResource(R.string.qp_lights),
                    value = stringResource(if (lights.enabled) R.string.qp_on else R.string.qp_off),
                    on = lights.enabled,
                    icon = R.drawable.ic_nav_lighting,
                ) {
                    lighting.setEnabled(!lights.enabled)
                }
            )
        }
        pad.layout?.let { layout ->
            add(
                TileSpec(
                    label = stringResource(R.string.qp_controller_type),
                    value = stringResource(layoutLabel(layout)),
                    on = layout == ControlsViewModel.LAYOUT_SWITCH,
                    icon = R.drawable.ic_nav_controls,
                ) {
                    val index = LAYOUT_CYCLE.indexOf(layout)
                    controls.setLayout(LAYOUT_CYCLE[(index + 1) % LAYOUT_CYCLE.size])
                }
            )
        }
    }

    val firstTile = remember { FocusRequester() }
    // The screen whose app the panel acts on: the other one, or this one when that is off.
    val other = if (here == Screen.BOTTOM) Screen.TOP else Screen.BOTTOM
    val otherOn = if (other == Screen.TOP) topOn else bottomOn && !blanked
    val appScreen = if (otherOn) other else here
    val canSwap = state.dual && bottomOn && !blanked
    val current = app
    val inGames = current != null && profiles.containsKey(current.packageName)

    // The top screen sheet: the bottom screen tools can't be used with that screen off, so they
    // are left out and a note says so. The game's settings take a tile there.
    val hideBottomTools = sheet && (bottomOff || blanked) && state.dual
    val shownTiles = buildList {
        addAll(if (hideBottomTools) tiles.filterNot { it.needsBottom } else tiles)
        if (sheet && current != null) {
            add(
                TileSpec(
                    label = current.label,
                    value =
                        stringResource(
                            if (inGames) R.string.qp_game_profile else R.string.qp_game_profile_add
                        ),
                    on = false,
                    icon = R.drawable.ic_nav_games,
                ) {
                    actions.onGameProfile(current)
                }
            )
        }
    }
    val hasTiles = shownTiles.isNotEmpty()

    // Buttons can't take focus in touch mode: the first D-pad press leaves it and focuses the
    // first button, so the panel moves the focus to the first tile at that moment. A request
    // before the window has focus is dropped, so that is waited for too.
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val inputMode = LocalInputModeManager.current.inputMode
    var focusedOnce by remember { mutableStateOf(false) }
    LaunchedEffect(hasTiles, windowFocused, inputMode) {
        if (hasTiles && windowFocused && inputMode == InputMode.Keyboard && !focusedOnce) {
            focusedOnce = true
            runCatching { firstTile.requestFocus() }
        }
    }

    // L2 and R2 change the brightness: of both screens when linked, else of the screen the app
    // the panel acts on is on (the game's).
    val brightnessScreen: Screen? =
        when {
            topOn && bottomOn && state.linked -> Screen.TOP
            appScreen == Screen.TOP && topOn -> Screen.TOP
            appScreen == Screen.BOTTOM && bottomOn -> Screen.BOTTOM
            topOn -> Screen.TOP
            bottomOn -> Screen.BOTTOM
            else -> null
        }
    val brightnessHint =
        brightnessScreen?.let { target ->
            Hint(
                listOf(PadButton.L2, PadButton.R2),
                stringResource(R.string.hint_brightness),
                repeat = true,
            ) { button ->
                val now = if (target == Screen.TOP) state.topBrightness else state.bottomBrightness
                val step = if (button == PadButton.L2) -BRIGHTNESS_STEP else BRIGHTNESS_STEP
                displays.setBrightness(target, (now + step).coerceIn(0f, 100f))
            }
        }
    val screenshot =
        Hint(listOf(PadButton.X), stringResource(R.string.qp_screenshot)) {
            actions.onScreenshot(app)
        }
    val thorCenter =
        Hint(listOf(PadButton.Y), stringResource(R.string.qp_thor_center)) {
            actions.onOpenThorCenter()
        }
    val close = backHint(stringResource(R.string.hint_close))
    val select = selectHint(stringResource(R.string.hint_select))
    PublishHints(
        HintSpec(
            // The sheet is too narrow for the Brightness hint; L2 and R2 still work there.
            left = if (!sheet) listOfNotNull(brightnessHint) else emptyList(),
            right = listOf(screenshot, thorCenter, close, select),
            keys = if (sheet) listOfNotNull(brightnessHint) else emptyList(),
        )
    )

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                // Laid out to fit the bottom screen; scrolls only if a font scale needs it.
                .verticalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, top = if (sheet) 12.dp else 4.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val subtitle =
            if (sheet) {
                // The game hides the status bar: the sheet says the time, battery and heat.
                val battery by
                    produceState<Int?>(null) {
                        value = withContext(Dispatchers.IO) { BatteryStats(context).read().level }
                    }
                val parts = buildList {
                    add(DateFormat.getTimeFormat(context).format(Date()))
                    battery?.let { add(stringResource(R.string.percent, it)) }
                    fanLive?.let { add(stringResource(R.string.temperature_c, it.temperatureMilliC / 1000)) }
                }
                joinSummary(context.resources, parts)
            } else {
                app?.let {
                    stringResource(
                        if (it.screen == Screen.BOTTOM) R.string.qp_on_bottom_screen
                        else R.string.qp_on_top_screen
                    )
                }
            }
        AppHeader(
            app = app,
            emptyText =
                stringResource(
                    if (appScreen == Screen.BOTTOM) R.string.qp_nothing_open_bottom
                    else R.string.qp_nothing_open
                ),
            subtitle = subtitle,
            temperature = if (sheet) null else fanLive?.let { it.temperatureMilliC / 1000 },
            fanDuty = if (sheet) null else fanLive?.duty,
        )

        NowStrip(statsHistory?.latest)

        // What can be done with that app, in one row (scrolls sideways if a translation is long).
        val canMove = current != null && current.canMove
        val canPin = current != null && state.dual
        val gameChip = current != null && !sheet
        if (canMove || canSwap || canPin || gameChip) {
            Row(
                modifier =
                    Modifier.fillMaxWidth()
                        .ringRoom()
                        .horizontalScroll(rememberScrollState())
                        .padding(FocusRingReach),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (current != null && current.canMove) {
                    PillButton(
                        text =
                            stringResource(
                                if (here == Screen.BOTTOM) R.string.qp_move_bottom
                                else R.string.qp_move_top
                            ),
                        contentDescription =
                            stringResource(
                                if (here == Screen.BOTTOM) R.string.qp_move_to_bottom
                                else R.string.qp_move_to_top
                            ),
                        icon = R.drawable.ic_qp_move,
                        // The arrow points to the screen the app moves to: this one.
                        iconRotation = if (here == Screen.BOTTOM) 0f else 180f,
                        small = true,
                        onClick = { actions.onMove(current) },
                    )
                }
                if (canSwap) {
                    PillButton(
                        text = stringResource(R.string.qp_swap),
                        contentDescription = stringResource(R.string.qp_swap_description),
                        icon = R.drawable.ic_qp_swap,
                        small = true,
                        onClick = actions.onSwap,
                    )
                }
                if (current != null && state.dual) {
                    val pinned = appScreens[current.packageName] == current.screen
                    ToggleChip(
                        text =
                            stringResource(
                                if (current.screen == Screen.BOTTOM) R.string.qp_always_bottom
                                else R.string.qp_always_top
                            ),
                        icon = R.drawable.ic_qp_pin,
                        selected = pinned,
                        onClick = {
                            AppScreens.set(
                                cr,
                                current.packageName,
                                if (pinned) null else current.screen,
                            )
                        },
                    )
                }
                if (current != null && !sheet) {
                    // Opens the app's page in Games, adding the app there first if needed.
                    PillButton(
                        text =
                            stringResource(
                                if (inGames) R.string.qp_game_profile
                                else R.string.qp_game_profile_add
                            ),
                        contentDescription =
                            stringResource(
                                if (inGames) R.string.qp_game_profile_description
                                else R.string.qp_game_profile_add_description
                            ),
                        icon = R.drawable.ic_nav_games,
                        small = true,
                        onClick = { actions.onGameProfile(current) },
                    )
                }
            }
        }

        if (state.dual) {
            SegmentedChoice(
                options =
                    listOf(
                        Choice(
                            ThorSettings.SCREEN_MODE_BOTH,
                            stringResource(R.string.qp_screens_both),
                        ),
                        Choice(
                            ThorSettings.SCREEN_MODE_TOP_ONLY,
                            stringResource(R.string.screens_top_only),
                        ),
                        Choice(
                            ThorSettings.SCREEN_MODE_BOTTOM_ONLY,
                            stringResource(R.string.screens_bottom_only),
                        ),
                    ),
                selected = screenMode,
                onSelect = displays::setScreenMode,
                fill = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        val linked = topOn && bottomOn && state.linked
        if (linked || topOn != bottomOn) {
            // Linked screens follow each other: one slider is enough.
            val screen = if (topOn) Screen.TOP else Screen.BOTTOM
            BrightnessSlider(
                label = stringResource(R.string.qp_brightness),
                value = if (screen == Screen.TOP) state.topBrightness else state.bottomBrightness,
                onValueChange = { displays.setBrightness(screen, it) },
                modifier = Modifier.fillMaxWidth(),
            )
        } else if (topOn && bottomOn) {
            val top = stringResource(R.string.qp_top)
            val bottom = stringResource(R.string.qp_bottom)
            if (sheet) {
                BrightnessSlider(top, state.topBrightness, { displays.setBrightness(Screen.TOP, it) })
                BrightnessSlider(
                    bottom,
                    state.bottomBrightness,
                    { displays.setBrightness(Screen.BOTTOM, it) },
                )
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BrightnessSlider(
                        top,
                        state.topBrightness,
                        { displays.setBrightness(Screen.TOP, it) },
                        Modifier.weight(1f),
                    )
                    BrightnessSlider(
                        bottom,
                        state.bottomBrightness,
                        { displays.setBrightness(Screen.BOTTOM, it) },
                        Modifier.weight(1f),
                    )
                }
            }
        }

        val columns = if (sheet) 2 else 3
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            shownTiles.chunked(columns).forEachIndexed { row, chunk ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    chunk.forEachIndexed { column, tile ->
                        Tile(
                            tile,
                            Modifier.weight(1f)
                                .then(
                                    if (row == 0 && column == 0) {
                                        Modifier.focusRequester(firstTile)
                                    } else {
                                        Modifier
                                    }
                                ),
                        )
                    }
                    repeat(columns - chunk.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }

        if (hideBottomTools) {
            Text(
                text = stringResource(R.string.qp_needs_bottom),
                style = ThorType.Body,
                color = ThorColors.InkMuted,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun BrightnessSlider(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    ThorSlider(
        label = label,
        value = value,
        onValueChange = onValueChange,
        valueText = stringResource(R.string.percent, value.toInt()),
        valueRange = 0f..100f,
        keyStep = BRIGHTNESS_STEP,
        compact = true,
        modifier = modifier,
    )
}

/**
 * The app the panel acts on: its icon, its name and [subtitle], and on the bottom screen the
 * [temperature] and the fan's [fanDuty] at the end.
 */
@Composable
private fun AppHeader(
    app: PanelApp?,
    emptyText: String,
    subtitle: String?,
    temperature: Int?,
    fanDuty: Int?,
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (app != null) AppBadge(app)
        Column(modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text(
                text = app?.label ?: emptyText,
                style = ThorType.Row,
                fontWeight = FontWeight.SemiBold,
                color = ThorColors.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = ThorType.Label,
                    color = ThorColors.InkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (temperature != null) {
            HeaderStat(R.drawable.ic_temperature, stringResource(R.string.temperature_c, temperature))
        }
        if (fanDuty != null) {
            HeaderStat(R.drawable.ic_nav_cooling, stringResource(R.string.percent, fanDuty))
        }
    }
}

@Composable
private fun HeaderStat(@DrawableRes icon: Int, text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = ThorColors.InkMuted,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = text,
            style = ThorType.BodyNumber.copy(fontSize = 14.sp),
            color = ThorColors.Ink,
            maxLines = 1,
        )
    }
}

/** The app's icon, or its initials on teal when it has none. */
@Composable
private fun AppBadge(app: PanelApp) {
    val icon: Bitmap? = app.icon
    if (icon != null) {
        val image = remember(icon) { icon.asImageBitmap() }
        Image(
            bitmap = image,
            contentDescription = null,
            modifier = Modifier.size(40.dp).clip(ThorShapes.Small),
        )
    } else {
        Box(
            modifier = Modifier.size(40.dp).clip(ThorShapes.Small).background(ThorColors.TealDim),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = initials(app.label),
                style = ThorType.BodyNumber,
                fontWeight = FontWeight.Bold,
                color = ThorColors.Ink,
            )
        }
    }
}

private fun initials(label: String): String =
    label.split(' ').filter { it.isNotEmpty() }.take(2).joinToString("") { it.take(1) }.uppercase()

/** A quick tile (design `QuickTile`): 60 dp, its name over its value, teal when on. */
@Composable
private fun Tile(tile: TileSpec, modifier: Modifier = Modifier) {
    val container =
        when {
            !tile.enabled -> ThorColors.Surface
            tile.on -> ThorColors.Teal
            else -> ThorColors.SurfaceRaised
        }
    val label =
        when {
            !tile.enabled -> ThorColors.InkDisabled
            tile.on -> ThorColors.OnTeal
            else -> ThorColors.InkMuted
        }
    // A tile that can't be used keeps its value readable: that says why.
    val value =
        when {
            !tile.enabled -> ThorColors.InkMuted
            tile.on -> ThorColors.OnTeal
            else -> ThorColors.Ink
        }
    Row(
        modifier =
            modifier
                .focusRing(ThorShapes.Tile)
                .clip(ThorShapes.Tile)
                .background(container)
                .clickable(enabled = tile.enabled, role = Role.Button, onClick = tile.onClick)
                .semantics { stateDescription = tile.value }
                .height(60.dp)
                .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            painter = painterResource(tile.icon),
            contentDescription = null,
            tint = if (tile.enabled) value else ThorColors.InkDisabled,
            modifier = Modifier.size(22.dp).alpha(if (tile.enabled) 1f else 0.8f),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = tile.label,
                style = ThorType.Label,
                color = label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // Already announced as the tile's state.
            Text(
                text = tile.value,
                style =
                    if (tile.enabled) {
                        ThorType.Button
                    } else {
                        ThorType.Body.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    },
                color = value,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
    }
}
