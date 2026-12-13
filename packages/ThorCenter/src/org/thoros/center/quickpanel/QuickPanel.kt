/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.quickpanel

import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.thoros.center.R
import org.thoros.center.ThorSettings
import org.thoros.center.displays.AppScreens
import org.thoros.center.displays.ControllerFocus
import org.thoros.center.displays.Screen
import org.thoros.center.mirror.MirrorActivity
import org.thoros.center.profiles.GameProfiles
import org.thoros.center.ui.Labels
import org.thoros.center.ui.components.Choice
import org.thoros.center.ui.components.DpadSlider
import org.thoros.center.ui.components.MinTouch
import org.thoros.center.ui.components.SegmentedChoice
import org.thoros.center.ui.components.ThorShapes
import org.thoros.center.ui.components.focusRing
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
    val onClick: () -> Unit,
)

private val FAN_CYCLE = listOf(FanMode.AUTO, FanMode.QUIET, FanMode.BALANCED, FanMode.PERFORMANCE)

/**
 * The quick panel. [sheet]: drawn as a 620 dp sheet over a scrim (on the top screen, with the
 * bottom one off) instead of filling the screen.
 */
@Composable
fun QuickPanel(
    sheet: Boolean,
    here: Screen,
    findApp: () -> PanelApp?,
    actions: PanelActions,
    onClose: () -> Unit,
) {
    if (sheet) {
        Box(
            modifier =
                Modifier.fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.5f))
                    // A tap outside the sheet closes it. Not a clickable: the scrim must not
                    // take the D-pad focus.
                    .pointerInput(onClose) { detectTapGestures { onClose() } },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier =
                    Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(12.dp)
                        .widthIn(max = 620.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(28.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        // Taps on the sheet don't reach the scrim.
                        .pointerInput(Unit) { detectTapGestures {} }
            ) {
                PanelContent(here, findApp, actions)
            }
        }
    } else {
        Box(
            modifier =
                Modifier.fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            PanelContent(here, findApp, actions)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PanelContent(here: Screen, findApp: () -> PanelApp?, actions: PanelActions) {
    val displays: DisplaysViewModel = viewModel()
    val performance: PerformanceViewModel = viewModel()
    val cooling: CoolingViewModel = viewModel()
    val lighting: LightingViewModel = viewModel()

    val state by displays.state.collectAsStateWithLifecycle()
    val screenMode by displays.screenMode.collectAsStateWithLifecycle()
    val generation by displays.displayGeneration.collectAsStateWithLifecycle()
    val keyboardOnBottom by displays.keyboardOnBottom.collectAsStateWithLifecycle()
    val forceLandscape by displays.forceLandscape.collectAsStateWithLifecycle()
    val perf by performance.state.collectAsStateWithLifecycle()
    val fan by cooling.state.collectAsStateWithLifecycle()
    val lights by lighting.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val cr = context.contentResolver
    val bottomBlank by
        remember { ThorSettings.intFlow(cr, ThorSettings.BOTTOM_BLANK, 0) }
            .collectAsStateWithLifecycle(0)
    val appScreens by
        remember { AppScreens.flow(cr) }.collectAsStateWithLifecycle(emptyMap())
    val profiles by
        remember { GameProfiles.flow(cr) }.collectAsStateWithLifecycle(emptyMap())

    var app by remember { mutableStateOf<PanelApp?>(null) }
    LaunchedEffect(generation) {
        displays.refresh()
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
            add(
                TileSpec(
                    label = stringResource(R.string.qp_keyboard),
                    value =
                        stringResource(
                            when {
                                !bottomOn -> R.string.qp_keyboard_off
                                keyboardOnBottom -> R.string.qp_keyboard_bottom
                                else -> R.string.qp_keyboard_app
                            }
                        ),
                    on = keyboardOnBottom && bottomOn,
                    icon = R.drawable.ic_qp_keyboard,
                    enabled = bottomOn,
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
    }

    val firstTile = remember { FocusRequester() }
    val hasTiles = tiles.isNotEmpty()
    // Buttons can't take focus in touch mode: the first D-pad press leaves it and focuses the
    // first button (Screenshot), so the panel moves the focus to the first tile at that moment. A
    // request before the window has focus is dropped, so that is waited for too.
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val inputMode = LocalInputModeManager.current.inputMode
    var focusedOnce by remember { mutableStateOf(false) }
    LaunchedEffect(hasTiles, windowFocused, inputMode) {
        if (hasTiles && windowFocused && inputMode == InputMode.Keyboard && !focusedOnce) {
            focusedOnce = true
            runCatching { firstTile.requestFocus() }
        }
    }

    // The screen whose app the panel acts on: the other one, or this one when that is off.
    val other = if (here == Screen.BOTTOM) Screen.TOP else Screen.BOTTOM
    val otherOn = if (other == Screen.TOP) topOn else bottomOn && !blanked
    val appScreen = if (otherOn) other else here
    val canSwap = state.dual && bottomOn && !blanked

    Column(
        modifier =
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AppHeader(
            app = app,
            emptyText =
                stringResource(
                    if (appScreen == Screen.BOTTOM) R.string.qp_nothing_open_bottom
                    else R.string.qp_nothing_open
                ),
            onScreenshot = { actions.onScreenshot(app) },
            onOpenThorCenter = actions.onOpenThorCenter,
        )

        // What can be done with that app. Wraps onto a second line when it doesn't fit.
        val current = app
        if (current != null || canSwap) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (current != null && current.canMove) {
                    ActionButton(
                        text = stringResource(R.string.qp_move),
                        description =
                            stringResource(
                                if (here == Screen.BOTTOM) R.string.qp_move_to_bottom
                                else R.string.qp_move_to_top
                            ),
                        icon = R.drawable.ic_qp_move,
                        // The arrow points to the screen the app moves to: this one.
                        iconRotation = if (here == Screen.BOTTOM) 0f else 180f,
                        container = MaterialTheme.colorScheme.surfaceContainerHigh,
                        onClick = { actions.onMove(current) },
                    )
                }
                if (canSwap) {
                    ActionButton(
                        text = stringResource(R.string.qp_swap),
                        description = stringResource(R.string.qp_swap_description),
                        icon = R.drawable.ic_qp_swap,
                        container = MaterialTheme.colorScheme.surfaceContainerHigh,
                        onClick = actions.onSwap,
                    )
                }
                if (current != null) {
                    if (state.dual) {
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
                    // Opens the app's page in Games, adding the app there first if needed.
                    val inGames = profiles.containsKey(current.packageName)
                    ActionButton(
                        text =
                            stringResource(
                                if (inGames) R.string.qp_game_profile
                                else R.string.qp_game_profile_add
                            ),
                        description =
                            stringResource(
                                if (inGames) R.string.qp_game_profile_description
                                else R.string.qp_game_profile_add_description
                            ),
                        icon = R.drawable.ic_nav_games,
                        container = MaterialTheme.colorScheme.surfaceContainerHigh,
                        onClick = { actions.onGameProfile(current) },
                    )
                }
            }
        }

        if (state.dual) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RowLabel(stringResource(R.string.qp_screens))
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
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (topOn && bottomOn && state.linked) {
            // Linked screens follow each other: one slider is enough.
            BrightnessRow(
                label = stringResource(R.string.qp_brightness),
                value = state.topBrightness,
                onValueChange = { displays.setBrightness(Screen.TOP, it) },
            )
        } else {
            if (topOn) {
                BrightnessRow(
                    label = stringResource(R.string.qp_top_screen),
                    value = state.topBrightness,
                    onValueChange = { displays.setBrightness(Screen.TOP, it) },
                )
            }
            if (bottomOn) {
                BrightnessRow(
                    label = stringResource(R.string.qp_bottom_screen),
                    value = state.bottomBrightness,
                    onValueChange = { displays.setBrightness(Screen.BOTTOM, it) },
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            tiles.chunked(TILES_PER_ROW).forEachIndexed { row, chunk ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                    repeat(TILES_PER_ROW - chunk.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }

        Text(
            text = stringResource(R.string.qp_close_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private const val TILES_PER_ROW = 3

/** A chip that is on or off, such as "Always on top screen". */
@Composable
private fun ToggleChip(text: String, @DrawableRes icon: Int, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val container = if (selected) scheme.primary else scheme.surfaceContainerHigh
    val content = if (selected) scheme.onPrimary else scheme.onSurface
    Row(
        modifier =
            Modifier.focusRing(ThorShapes.Pill)
                .clip(ThorShapes.Pill)
                .background(container)
                .toggleable(value = selected, role = Role.Switch, onValueChange = { onClick() })
                .heightIn(min = MinTouch)
                .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            painter = painterResource(if (selected) R.drawable.ic_check else icon),
            contentDescription = null,
            tint = content,
            modifier = Modifier.size(18.dp),
        )
        Text(text = text, style = MaterialTheme.typography.labelLarge, color = content, maxLines = 1)
    }
}

@Composable
private fun RowLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.width(96.dp),
    )
}

@Composable
private fun BrightnessRow(label: String, value: Float, onValueChange: (Float) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RowLabel(label)
        Box(modifier = Modifier.weight(1f)) {
            DpadSlider(value = value, onValueChange = onValueChange, label = label)
        }
        Text(
            text = stringResource(R.string.qp_percent, value.toInt()),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier.width(40.dp),
        )
    }
}

/** The app the panel acts on, with the two actions that don't depend on it. */
@Composable
private fun AppHeader(
    app: PanelApp?,
    emptyText: String,
    onScreenshot: () -> Unit,
    onOpenThorCenter: () -> Unit,
) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .clip(ThorShapes.Pill)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .heightIn(min = 56.dp)
                .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val icon = app?.icon
        if (icon != null) {
            val image = remember(icon) { icon.asImageBitmap() }
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)),
            )
        }
        Column(
            modifier =
                Modifier.weight(1f)
                    .padding(start = if (icon != null) 0.dp else 10.dp)
                    .semantics(mergeDescendants = true) {}
        ) {
            Text(
                text = app?.label ?: emptyText,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (app != null) {
                Text(
                    text =
                        stringResource(
                            if (app.screen == Screen.BOTTOM) R.string.qp_on_bottom_screen
                            else R.string.qp_on_top_screen
                        ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        ActionButton(
            text = stringResource(R.string.qp_screenshot),
            description = stringResource(R.string.qp_screenshot_description),
            icon = R.drawable.ic_qp_screenshot,
            onClick = onScreenshot,
        )
        ActionButton(
            text = stringResource(R.string.qp_thor_center),
            description = stringResource(R.string.qp_thor_center_description),
            icon = R.drawable.ic_thor_center,
            onClick = onOpenThorCenter,
        )
    }
}

/** A pill button with an icon. [description] is what a screen reader says instead of [text]. */
@Composable
private fun ActionButton(
    text: String,
    description: String,
    @DrawableRes icon: Int,
    onClick: () -> Unit,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    iconRotation: Float = 0f,
) {
    Row(
        modifier =
            Modifier.focusRing(ThorShapes.Pill)
                .clip(ThorShapes.Pill)
                .background(container)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = description }
                .heightIn(min = MinTouch)
                .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(18.dp).rotate(iconRotation),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

@Composable
private fun Tile(tile: TileSpec, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val container = if (tile.on) scheme.primary else scheme.surfaceContainerHigh
    val content = if (tile.on) scheme.onPrimary else scheme.onSurface
    val secondary = if (tile.on) scheme.onPrimary.copy(alpha = 0.8f) else scheme.onSurfaceVariant
    val iconBox = if (tile.on) Color.White.copy(alpha = 0.3f) else scheme.surfaceContainerHighest
    // A tile that can't be used is dimmed, except its value: that says why (a disabled tile is
    // never lit, so the value keeps its contrast).
    val dim = if (tile.enabled) 1f else 0.38f
    Row(
        modifier =
            modifier
                .focusRing(ThorShapes.Pill)
                .clip(ThorShapes.Pill)
                .background(container.copy(alpha = dim))
                .clickable(enabled = tile.enabled, role = Role.Button, onClick = tile.onClick)
                .semantics { stateDescription = tile.value }
                .heightIn(min = 56.dp)
                .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier =
                Modifier.size(40.dp).alpha(dim).clip(ThorShapes.Pill).background(iconBox),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(tile.icon),
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(22.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = tile.label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.alpha(dim),
            )
            // Already announced as the tile's state.
            Text(
                text = tile.value,
                style = MaterialTheme.typography.bodySmall,
                color = secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
    }
}
