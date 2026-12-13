/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.roundToInt
import org.thoros.center.R
import org.thoros.center.ui.ThorColors
import org.thoros.center.ui.ThorType

/** Radii of the design: 16 dp outside a group, 4 dp between its members, 12 dp for tiles. */
object ThorShapes {
    val Outer = 16.dp
    val Inner = 4.dp

    val Card = RoundedCornerShape(Outer)
    val Tile = RoundedCornerShape(12.dp)
    val Small = RoundedCornerShape(8.dp)
    val Pill = RoundedCornerShape(percent = 50)

    /** A member of a vertical group of [count] rows. */
    fun vertical(index: Int, count: Int): Shape =
        when {
            count <= 1 -> Card
            index == 0 ->
                RoundedCornerShape(
                    topStart = Outer,
                    topEnd = Outer,
                    bottomEnd = Inner,
                    bottomStart = Inner,
                )
            index == count - 1 ->
                RoundedCornerShape(
                    topStart = Inner,
                    topEnd = Inner,
                    bottomEnd = Outer,
                    bottomStart = Outer,
                )
            else -> RoundedCornerShape(Inner)
        }

    /** A member of a horizontal group of [count] items: pill ends, small inner corners. */
    fun horizontal(index: Int, count: Int): Shape =
        when {
            count <= 1 -> Pill
            index == 0 -> RoundedCornerShape(24.dp, Inner, Inner, 24.dp)
            index == count - 1 -> RoundedCornerShape(Inner, 24.dp, 24.dp, Inner)
            else -> RoundedCornerShape(Inner)
        }
}

/** Gap between the members of a group. */
val GroupGap = 2.dp

/** Gap between the sections of a page. */
val SectionGap = 16.dp
val MinRowHeight = 56.dp
val MinTouch = 48.dp

/** The motion of the design: short tweens, nothing springs or loops. */
private const val QuickMs = 120

/** The small label above a group (design `label`): 13 sp, muted. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = ThorType.Label,
        color = ThorColors.InkMuted,
        modifier =
            modifier.padding(start = 4.dp, end = 4.dp, bottom = 6.dp).semantics { heading() },
    )
}

/** A labelled group: the [label] and its rows, 6 dp apart. */
@Composable
fun LabeledGroup(
    label: String?,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (label != null) SectionLabel(label)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(GroupGap),
            content = content,
        )
    }
}

/**
 * The header of a sub-page, in place of the tab bar: Back, an optional [leading] element such as
 * an app icon, the title, and an optional [subtitle] ("2 changed", in teal with a dot when
 * [subtitleChanged]). Back is a tap target; B does the same, so it never takes the D-pad focus.
 */
@Composable
fun SubPageHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    subtitle: String? = null,
    subtitleChanged: Boolean = false,
) {
    val backLabel = stringResource(R.string.navigate_back)
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier =
                Modifier.size(MinTouch)
                    .clip(CircleShape)
                    .focusProperties { canFocus = false }
                    .clickable(role = Role.Button, onClick = onBack)
                    .semantics { contentDescription = backLabel },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier.size(40.dp).background(ThorColors.SurfaceRaised, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_back),
                    contentDescription = null,
                    tint = ThorColors.Ink,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
        if (leading != null) leading()
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = ThorType.Title,
                color = ThorColors.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            if (subtitle != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (subtitleChanged) ChangedDot()
                    Text(
                        text = subtitle,
                        style = ThorType.Label,
                        color = if (subtitleChanged) ThorColors.Teal else ThorColors.InkMuted,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** The 8 dp teal dot of a changed value. */
@Composable
fun ChangedDot(modifier: Modifier = Modifier) {
    Box(modifier = modifier.size(8.dp).background(ThorColors.Teal, CircleShape))
}

/** A rounded panel on the ground: charts, previews, explanations with controls. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThorCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    titleTrailing: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(ThorShapes.Card)
                .background(ThorColors.Surface)
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (title != null) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = title,
                    style = ThorType.Row.copy(fontWeight = ThorType.Heading.fontWeight),
                    color = ThorColors.Ink,
                    modifier = Modifier.semantics { heading() },
                )
                if (titleTrailing != null) {
                    Text(text = titleTrailing, style = ThorType.Body, color = ThorColors.InkMuted)
                }
            }
        }
        content()
    }
}

/** Vertical group of rows, 2 dp apart. */
@Composable
fun RowGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(GroupGap),
        content = content,
    )
}

@Composable
private fun RowTexts(
    title: String,
    summary: String?,
    modifier: Modifier,
    enabled: Boolean,
    summaryColor: Color = ThorColors.InkMuted,
) {
    Column(modifier = modifier) {
        Text(
            text = title,
            style = ThorType.Row,
            color = if (enabled) ThorColors.Ink else ThorColors.InkDisabled,
        )
        if (!summary.isNullOrEmpty()) {
            Text(
                text = summary,
                style = ThorType.Body,
                color = if (enabled) summaryColor else ThorColors.InkDisabled,
            )
        }
    }
}

/** The value on the right of a row; teal with a dot when it was [changed] from the default. */
@Composable
private fun RowValue(value: String, changed: Boolean, enabled: Boolean) {
    Row(
        modifier = Modifier.widthIn(max = 260.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (changed && enabled) ChangedDot()
        Text(
            text = value,
            style = if (changed) ThorType.BodyNumber else ThorType.Body,
            color =
                when {
                    !enabled -> ThorColors.InkDisabled
                    changed -> ThorColors.Teal
                    else -> ThorColors.InkMuted
                },
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val RowPadding = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)

/**
 * A row that opens something (design `LinkRow`): a dialog, a sub-page, or (with [external]) another
 * app. The current [value] sits on the right; [changed] marks one that differs from the default.
 * [summaryHighlighted] draws the summary in teal. [focusHint] adds a hint while it has focus.
 */
@Composable
fun LinkRow(
    title: String,
    summary: String?,
    shape: Shape,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    external: Boolean = false,
    enabled: Boolean = true,
    summaryHighlighted: Boolean = false,
    value: String? = null,
    changed: Boolean = false,
    chevron: Boolean = true,
    focusHint: Hint? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .focusRing(shape)
                .focusHint(focusHint)
                .clip(shape)
                .background(ThorColors.Surface)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .heightIn(min = MinRowHeight)
                .then(RowPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (leading != null) leading()
        RowTexts(
            title,
            summary,
            Modifier.weight(1f),
            enabled,
            summaryColor = if (summaryHighlighted) ThorColors.Teal else ThorColors.InkMuted,
        )
        if (value != null) RowValue(value, changed, enabled)
        if (chevron || external) {
            Icon(
                painter =
                    painterResource(
                        if (external) R.drawable.ic_open_external else R.drawable.ic_chevron
                    ),
                contentDescription = null,
                tint = if (enabled) ThorColors.InkMuted else ThorColors.InkDisabled,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** The design's switch: the word (On, Off) and a 52 × 32 track. Decorative inside a row. */
@Composable
fun ThorSwitch(checked: Boolean, enabled: Boolean = true, modifier: Modifier = Modifier) {
    val track by
        animateColorAsState(
            if (checked && enabled) ThorColors.Teal else Color.Transparent,
            tween(QuickMs),
            label = "track",
        )
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(if (checked) R.string.state_on else R.string.state_off),
            style = ThorType.Body.copy(fontWeight = ThorType.Button.fontWeight),
            color =
                when {
                    !enabled -> ThorColors.InkDisabled
                    checked -> ThorColors.Teal
                    else -> ThorColors.InkMuted
                },
            modifier = Modifier.widthIn(min = 24.dp),
        )
        Box(
            modifier =
                Modifier.size(width = 52.dp, height = 32.dp)
                    .background(track, ThorShapes.Pill)
                    .then(
                        if (checked && enabled) {
                            Modifier
                        } else {
                            Modifier.border(
                                2.dp,
                                if (enabled) ThorColors.LineStrong else ThorColors.InkDisabled,
                                ThorShapes.Pill,
                            )
                        }
                    )
        ) {
            val knob = if (checked) 24.dp else 16.dp
            Box(
                modifier =
                    Modifier.align(Alignment.CenterStart)
                        .offset(x = if (checked) 24.dp else 8.dp)
                        .size(knob)
                        .background(
                            when {
                                checked && enabled -> ThorColors.OnTeal
                                checked -> ThorColors.InkDisabled
                                enabled -> ThorColors.LineStrong
                                else -> ThorColors.InkDisabled
                            },
                            CircleShape,
                        )
            )
        }
    }
}

/** A row with a switch (design `ToggleRow`); the whole row toggles. */
@Composable
fun SwitchRow(
    title: String,
    summary: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    shape: Shape,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = ThorColors.Surface,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .focusRing(shape)
                .clip(shape)
                .background(containerColor)
                .toggleable(
                    value = checked,
                    enabled = enabled,
                    role = Role.Switch,
                    onValueChange = onCheckedChange,
                )
                .heightIn(min = MinRowHeight)
                .then(RowPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RowTexts(title, summary, Modifier.weight(1f), enabled)
        ThorSwitch(checked = checked, enabled = enabled, modifier = Modifier.clearAndSetSemantics {})
    }
}

/** A row that only shows information, with an optional [value] on the right. Not focusable. */
@Composable
fun InfoRow(
    title: String,
    summary: String?,
    shape: Shape,
    modifier: Modifier = Modifier,
    value: String? = null,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(ThorColors.Surface)
                .heightIn(min = MinRowHeight)
                .then(RowPadding)
                .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RowTexts(title, summary, Modifier.weight(1f), true)
        if (value != null) RowValue(value, changed = false, enabled = true)
    }
}

/**
 * A row with a title on the start side and arbitrary controls that wrap below on narrow screens.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ControlRow(
    title: String,
    summary: String?,
    modifier: Modifier = Modifier,
    shape: Shape? = null,
    enabled: Boolean = true,
    controls: @Composable () -> Unit,
) {
    val base = modifier.fillMaxWidth()
    val decorated =
        if (shape != null) {
            base.clip(shape).background(ThorColors.Surface).heightIn(min = MinRowHeight).then(RowPadding)
        } else {
            base
        }
    FlowRow(
        modifier = decorated,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        RowTexts(
            title,
            summary,
            Modifier.align(Alignment.CenterVertically).widthIn(min = 160.dp).weight(1f),
            enabled,
        )
        Box(modifier = Modifier.align(Alignment.CenterVertically)) { controls() }
    }
}

data class Choice<T>(val value: T, val label: String, val contentDescription: String? = null)

/**
 * Connected single-choice buttons (design `SegmentedChoice`): 48 dp, pill ends, the selected one
 * teal with a check. Left and right on the D-pad move along it.
 */
@Composable
fun <T> SegmentedChoice(
    options: List<Choice<T>>,
    selected: T?,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    fill: Boolean = false,
    enabled: Boolean = true,
    minItemWidth: Dp = 56.dp,
) {
    Row(
        modifier = modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(GroupGap),
    ) {
        options.forEachIndexed { index, option ->
            ChoiceItem(
                option = option,
                selected = option.value == selected,
                enabled = enabled,
                shape = ThorShapes.horizontal(index, options.size),
                onSelect = onSelect,
                modifier = (if (fill) Modifier.weight(1f) else Modifier).widthIn(min = minItemWidth),
            )
        }
    }
}

@Composable
private fun <T> ChoiceItem(
    option: Choice<T>,
    selected: Boolean,
    enabled: Boolean,
    shape: Shape,
    onSelect: (T) -> Unit,
    modifier: Modifier,
) {
    val container by
        animateColorAsState(
            when {
                selected && enabled -> ThorColors.Teal
                selected -> ThorColors.SurfaceFocus
                enabled -> ThorColors.SurfaceRaised
                else -> ThorColors.Surface
            },
            tween(QuickMs),
            label = "segment",
        )
    val content =
        when {
            selected && enabled -> ThorColors.OnTeal
            enabled -> ThorColors.Ink
            else -> ThorColors.InkDisabled
        }
    Row(
        modifier =
            modifier
                .focusRing(shape)
                .clip(shape)
                .background(container)
                .selectable(
                    selected = selected,
                    enabled = enabled,
                    role = Role.RadioButton,
                    onClick = { onSelect(option.value) },
                )
                .then(
                    if (option.contentDescription != null) {
                        Modifier.semantics { contentDescription = option.contentDescription }
                    } else {
                        Modifier
                    }
                )
                .height(MinTouch)
                .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        if (selected) {
            Icon(
                painter = painterResource(R.drawable.ic_check),
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            text = option.label,
            style = ThorType.Button,
            color = content,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier =
                if (option.contentDescription != null) {
                    Modifier.clearAndSetSemantics {}
                } else {
                    Modifier
                },
        )
    }
}

/** Separate single-choice pills that wrap onto more lines when needed. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ChipChoice(
    options: List<Choice<T>>,
    selected: T?,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { option ->
            ChoiceItem(
                option = option,
                selected = option.value == selected,
                enabled = true,
                shape = ThorShapes.Pill,
                onSelect = onSelect,
                modifier = Modifier.widthIn(min = 56.dp),
            )
        }
    }
}

/**
 * A chip that is on or off, such as the quick panel's "Always on top" (design: small button,
 * 40 dp, teal when on). [icon] gives way to a check mark while it is on.
 */
@Composable
fun ToggleChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
) {
    val container = if (selected) ThorColors.Teal else ThorColors.SurfaceRaised
    val content = if (selected) ThorColors.OnTeal else ThorColors.Ink
    Row(
        modifier =
            modifier
                .focusRing(ThorShapes.Pill)
                .clip(ThorShapes.Pill)
                .background(container)
                .toggleable(value = selected, role = Role.Switch, onValueChange = { onClick() })
                .height(40.dp)
                .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val shown = if (selected) R.drawable.ic_check else icon
        if (shown != null) {
            Icon(
                painter = painterResource(shown),
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            text = text,
            style = ThorType.Button.copy(fontSize = 14.sp),
            color = content,
            maxLines = 1,
        )
    }
}

/** A small button with a text label, e.g. the "+5 °C" steppers. */
@Composable
fun StepButton(
    text: String,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val shape = ThorShapes.Pill
    Box(
        modifier =
            modifier
                .focusRing(shape)
                .clip(shape)
                .background(if (enabled) ThorColors.SurfaceRaised else ThorColors.Surface)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics { this.contentDescription = contentDescription }
                .heightIn(min = MinTouch)
                .widthIn(min = 60.dp)
                .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = ThorType.Button,
            color = if (enabled) ThorColors.Ink else ThorColors.InkDisabled,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

enum class ButtonKind {
    /** Teal: the one main action of a screen or dialog. */
    Primary,
    /** Raised grey: everything else. */
    Default,
    /** Outlined in the danger colour: removes or resets something. */
    Danger,
}

/** A pill button (design `Button`): 48 dp, or 40 dp when [small]. */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.Default,
    enabled: Boolean = true,
    small: Boolean = false,
    @DrawableRes icon: Int? = null,
    iconRotation: Float = 0f,
    contentDescription: String? = null,
) {
    val shape = ThorShapes.Pill
    val container =
        when {
            !enabled -> ThorColors.Surface
            kind == ButtonKind.Primary -> ThorColors.Teal
            kind == ButtonKind.Danger -> Color.Transparent
            else -> ThorColors.SurfaceRaised
        }
    val content =
        when {
            !enabled -> ThorColors.InkDisabled
            kind == ButtonKind.Primary -> ThorColors.OnTeal
            kind == ButtonKind.Danger -> ThorColors.Danger
            else -> ThorColors.Ink
        }
    Row(
        modifier =
            modifier
                .focusRing(shape)
                .clip(shape)
                .background(container)
                .then(
                    if (kind == ButtonKind.Danger && enabled) {
                        Modifier.border(2.dp, ThorColors.Danger, shape)
                    } else {
                        Modifier
                    }
                )
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .then(
                    if (contentDescription != null) {
                        Modifier.semantics { this.contentDescription = contentDescription }
                    } else {
                        Modifier
                    }
                )
                .height(if (small) 40.dp else MinTouch)
                .padding(horizontal = if (small) 14.dp else 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(20.dp).rotate(iconRotation),
            )
        }
        Text(
            text = text,
            style = if (small) ThorType.Button.copy(fontSize = 14.sp) else ThorType.Button,
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = if (contentDescription != null) Modifier.clearAndSetSemantics {} else Modifier,
        )
    }
}

/** A 40 dp round button with only an icon. */
@Composable
fun RoundIconButton(
    @DrawableRes icon: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .focusRing(CircleShape)
                .size(40.dp)
                .clip(CircleShape)
                .background(ThorColors.SurfaceRaised)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = ThorColors.Ink,
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * A slider (design `Slider`): label, track and value in one row. It takes the focus as a whole;
 * left and right on the D-pad change it one step, up and down move on. Drag or tap the track.
 * [compact]: the 48 dp variant used side by side in the quick panel.
 */
@Composable
fun ThorSlider(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueText: String = value.roundToInt().toString(),
    valueRange: ClosedFloatingPointRange<Float> = 0f..100f,
    steps: Int = 0,
    keyStep: Float = (valueRange.endInclusive - valueRange.start) / 20f,
    onValueChangeFinished: (() -> Unit)? = null,
    enabled: Boolean = true,
    compact: Boolean = false,
    showLabel: Boolean = true,
    shape: Shape = if (compact) ThorShapes.Tile else ThorShapes.Card,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .sliderInput(
                    label = label,
                    value = value,
                    valueText = valueText,
                    onValueChange = onValueChange,
                    valueRange = valueRange,
                    steps = steps,
                    keyStep = keyStep,
                    onValueChangeFinished = onValueChangeFinished,
                    enabled = enabled,
                    shape = shape,
                    onFocus = { focused = it },
                )
                .clip(shape)
                .background(ThorColors.Surface)
                .heightIn(min = if (compact) MinTouch else MinRowHeight)
                .padding(horizontal = if (compact) 12.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 12.dp),
    ) {
        if (showLabel) {
            Text(
                text = label,
                style = if (compact) ThorType.Label else ThorType.Row,
                color =
                    when {
                        !enabled -> ThorColors.InkDisabled
                        compact -> ThorColors.InkMuted
                        else -> ThorColors.Ink
                    },
                maxLines = 1,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
        SliderTrack(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            onValueChangeFinished = onValueChangeFinished,
            enabled = enabled,
            focused = focused,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = valueText,
            style =
                if (compact) {
                    ThorType.BodyNumber.copy(fontSize = 14.sp)
                } else {
                    ThorType.BodyNumber
                },
            color = if (enabled) ThorColors.Ink else ThorColors.InkDisabled,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.widthIn(min = if (compact) 36.dp else 40.dp).clearAndSetSemantics {},
        )
    }
}

/**
 * A bare slider track for a dialog or a card that labels it elsewhere: focusable as a whole, the
 * D-pad's left and right change it. [label] is read out by TalkBack.
 */
@Composable
fun DpadSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..100f,
    steps: Int = 0,
    keyStep: Float = (valueRange.endInclusive - valueRange.start) / 20f,
    onValueChangeFinished: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .sliderInput(
                    label = label,
                    value = value,
                    valueText = null,
                    onValueChange = onValueChange,
                    valueRange = valueRange,
                    steps = steps,
                    keyStep = keyStep,
                    onValueChangeFinished = onValueChangeFinished,
                    enabled = enabled,
                    shape = ThorShapes.Pill,
                    onFocus = { focused = it },
                )
                .heightIn(min = MinTouch)
                .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        SliderTrack(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            onValueChangeFinished = onValueChangeFinished,
            enabled = enabled,
            focused = focused,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Focus, D-pad keys, the Adjust hint and the accessibility of a slider. */
private fun Modifier.sliderInput(
    label: String,
    value: Float,
    valueText: String?,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    keyStep: Float,
    onValueChangeFinished: (() -> Unit)?,
    enabled: Boolean,
    shape: Shape,
    onFocus: (Boolean) -> Unit,
): Modifier = composed {
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val adjust =
            Hint(
                listOf(PadButton.DPAD_SIDES),
                stringResource(R.string.hint_adjust),
                keyHandled = false,
                onPress = null,
            )
        val step =
            if (steps > 0) (valueRange.endInclusive - valueRange.start) / (steps + 1) else keyStep
        this.focusRing(shape)
            .focusHint(if (enabled) adjust else null, hidesSelect = true)
            .onFocusChanged { onFocus(it.isFocused) }
            .onPreviewKeyEvent { event ->
                val delta =
                    when (event.key) {
                        Key.DirectionLeft -> if (rtl) step else -step
                        Key.DirectionRight -> if (rtl) -step else step
                        else -> 0f
                    }
                when {
                    delta == 0f || !enabled -> false
                    event.type == KeyEventType.KeyDown -> {
                        onValueChange(
                            (value + delta).coerceIn(valueRange.start, valueRange.endInclusive)
                        )
                        true
                    }
                    event.type == KeyEventType.KeyUp -> {
                        onValueChangeFinished?.invoke()
                        true
                    }
                    else -> true
                }
            }
            .semantics(mergeDescendants = true) {
                contentDescription = label
                if (valueText != null) stateDescription = valueText
                progressBarRangeInfo = ProgressBarRangeInfo(value, valueRange, steps)
                if (enabled) {
                    setProgress { target ->
                        onValueChange(target.coerceIn(valueRange.start, valueRange.endInclusive))
                        onValueChangeFinished?.invoke()
                        true
                    }
                }
            }
            .focusable(enabled)
    }

/** Half the thumb and its border: how far in from the ends of the track the thumb centre stays. */
private val ThumbEdge = 7.dp

/**
 * The track, fill and thumb of a slider (8 dp line track, teal fill, 8 × 28 ink thumb with a 3 dp
 * border in the surface colour). Taps and drags set the value.
 */
@Composable
private fun SliderTrack(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChangeFinished: (() -> Unit)?,
    enabled: Boolean,
    focused: Boolean,
    modifier: Modifier,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val currentChange by rememberUpdatedState(onValueChange)
    val currentFinished by rememberUpdatedState(onValueChangeFinished)
    val span = (valueRange.endInclusive - valueRange.start).takeIf { it > 0f } ?: 1f
    /** The value under [x] on a track [width] px wide whose thumb centre stays [edge] px in. */
    fun valueAt(x: Float, width: Float, edge: Float): Float {
        var fraction = ((x - edge) / (width - edge * 2).coerceAtLeast(1f)).coerceIn(0f, 1f)
        if (rtl) fraction = 1f - fraction
        var v = valueRange.start + fraction * span
        if (steps > 0) {
            val stepSize = span / (steps + 1)
            v = valueRange.start + ((v - valueRange.start) / stepSize).roundToInt() * stepSize
        }
        return v.coerceIn(valueRange.start, valueRange.endInclusive)
    }
    Canvas(
        modifier =
            modifier
                .height(MinTouch)
                .pointerInput(enabled, valueRange, steps, rtl) {
                    if (!enabled) return@pointerInput
                    val edge = ThumbEdge.toPx()
                    detectTapGestures { offset ->
                        currentChange(valueAt(offset.x, size.width.toFloat(), edge))
                        currentFinished?.invoke()
                    }
                }
                .pointerInput(enabled, valueRange, steps, rtl) {
                    if (!enabled) return@pointerInput
                    val edge = ThumbEdge.toPx()
                    detectHorizontalDragGestures(
                        onDragEnd = { currentFinished?.invoke() },
                        onDragCancel = { currentFinished?.invoke() },
                    ) { change, _ ->
                        change.consume()
                        currentChange(valueAt(change.position.x, size.width.toFloat(), edge))
                    }
                }
    ) {
        val trackHeight = 8.dp.toPx()
        val thumbW = 8.dp.toPx()
        val thumbH = 28.dp.toPx()
        val border = 3.dp.toPx()
        val usable = size.width - thumbW - border * 2
        var fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
        if (rtl) fraction = 1f - fraction
        val thumbX = border + usable * fraction + thumbW / 2f
        val cy = size.height / 2f
        val radius = CornerRadius(trackHeight / 2f)
        drawRoundRect(
            color = ThorColors.Line,
            topLeft = Offset(0f, cy - trackHeight / 2f),
            size = Size(size.width, trackHeight),
            cornerRadius = radius,
        )
        val fillStart = if (rtl) thumbX else 0f
        val fillEnd = if (rtl) size.width else thumbX
        drawRoundRect(
            color = if (enabled) ThorColors.Teal else ThorColors.InkDisabled,
            topLeft = Offset(fillStart, cy - trackHeight / 2f),
            size = Size((fillEnd - fillStart).coerceAtLeast(0f), trackHeight),
            cornerRadius = radius,
        )
        drawRoundRect(
            color = if (focused) ThorColors.SurfaceFocus else ThorColors.Surface,
            topLeft = Offset(thumbX - thumbW / 2f - border, cy - thumbH / 2f - border),
            size = Size(thumbW + border * 2, thumbH + border * 2),
            cornerRadius = CornerRadius(thumbW / 2f + border),
        )
        drawRoundRect(
            color = if (enabled) ThorColors.Ink else ThorColors.InkDisabled,
            topLeft = Offset(thumbX - thumbW / 2f, cy - thumbH / 2f),
            size = Size(thumbW, thumbH),
            cornerRadius = CornerRadius(thumbW / 2f),
        )
    }
}

/** How a status reading compares with its normal range. */
enum class StatusTone {
    Normal,
    Warn,
    Danger,
}

/**
 * One live reading (design `StatusTile`): a label with an icon, a 32 sp tabular number with its
 * unit, and a sub-line that turns warn or danger coloured, with an icon, when it matters.
 */
@Composable
fun StatusTile(
    label: String,
    value: String,
    unit: String,
    detail: String,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    tone: StatusTone = StatusTone.Normal,
) {
    val toneColor =
        when (tone) {
            StatusTone.Normal -> ThorColors.InkMuted
            StatusTone.Warn -> ThorColors.Warn
            StatusTone.Danger -> ThorColors.Danger
        }
    Column(
        modifier =
            modifier
                .clip(ThorShapes.Tile)
                .background(ThorColors.Surface)
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .semantics(mergeDescendants = true) {},
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (icon != null) {
                Icon(
                    painter = painterResource(icon),
                    contentDescription = null,
                    tint = ThorColors.InkMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(text = label, style = ThorType.Label, color = ThorColors.InkMuted, maxLines = 1)
        }
        Row(modifier = Modifier.padding(top = 2.dp), verticalAlignment = Alignment.Bottom) {
            Text(text = value, style = ThorType.Stat, color = ThorColors.Ink, maxLines = 1)
            if (unit.isNotEmpty()) {
                Text(
                    text = unit,
                    style = ThorType.Body.copy(fontWeight = ThorType.Row.fontWeight),
                    color = ThorColors.InkMuted,
                    maxLines = 1,
                    modifier = Modifier.padding(start = 3.dp, bottom = 4.dp),
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (tone != StatusTone.Normal) {
                Icon(
                    painter = painterResource(R.drawable.ic_warning),
                    contentDescription = null,
                    tint = toneColor,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = detail,
                style = ThorType.Label,
                color = toneColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Explanatory text under a group (design `note`): 15 sp, muted. */
@Composable
fun FooterText(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = ThorType.Body,
        color = ThorColors.InkMuted,
        modifier = modifier.padding(horizontal = 4.dp),
    )
}

/** Shown in place of a section whose hardware interface the device doesn't have. */
@Composable
fun UnavailableCard(text: String) {
    ThorCard { FooterText(text, Modifier.padding(horizontal = 0.dp)) }
}

/**
 * The tabs of Thor Center (design `TabBar`, 48 dp): L1 and R1 glyphs at the ends, the tabs as
 * pills between them, the current one teal. Tap targets only: L1 and R1 change the tab, so the
 * D-pad stays in the content.
 */
@Composable
fun <T> TabBar(
    tabs: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val index = tabs.indexOf(selected).coerceAtLeast(0)
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .height(48.dp)
                .background(ThorColors.Ground)
                .padding(horizontal = 12.dp)
                .selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        TabGlyph(PadButton.L1) { onSelect(tabs[(index - 1 + tabs.size) % tabs.size]) }
        tabs.forEach { tab ->
            val isSelected = tab == selected
            val container by
                animateColorAsState(
                    if (isSelected) ThorColors.Teal else Color.Transparent,
                    tween(QuickMs),
                    label = "tab",
                )
            Box(
                modifier =
                    Modifier.weight(1f)
                        .height(MinTouch)
                        .focusProperties { canFocus = false }
                        .selectable(
                            selected = isSelected,
                            role = Role.Tab,
                            onClick = { onSelect(tab) },
                        ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier =
                        Modifier.fillMaxWidth().height(36.dp).background(container, ThorShapes.Pill),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label(tab),
                        style = ThorType.Button.copy(fontSize = ThorType.Body.fontSize),
                        color = if (isSelected) ThorColors.OnTeal else ThorColors.InkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                }
            }
        }
        TabGlyph(PadButton.R1) { onSelect(tabs[(index + 1) % tabs.size]) }
    }
}

@Composable
private fun TabGlyph(button: PadButton, onClick: () -> Unit) {
    Box(
        modifier =
            Modifier.height(MinTouch)
                .focusProperties { canFocus = false }
                .clickable(onClick = onClick)
                .clearAndSetSemantics {}
                .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        ButtonGlyph(button)
    }
}

/** A confirmation (design `Toast`): a 44 dp pill on the ground, outlined, 16 sp. */
@Composable
fun Toast(message: String, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null) {
    Row(
        modifier =
            modifier
                .heightIn(min = 44.dp)
                .background(ThorColors.Ground, ThorShapes.Pill)
                .border(2.dp, ThorColors.LineStrong, ThorShapes.Pill)
                .padding(start = if (icon != null) 12.dp else 16.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (icon != null) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = ThorColors.Teal,
                modifier = Modifier.size(20.dp),
            )
        }
        Text(text = message, style = ThorType.Button, color = ThorColors.Ink)
    }
}

/** Keys that mean nothing inside a dialog: taken so they don't fall back to select or Back. */
private val DialogIgnoredKeys =
    setOf(Key.ButtonX, Key.ButtonY, Key.ButtonL1, Key.ButtonR1, Key.ButtonL2, Key.ButtonR2)

/**
 * A dialog of the design: 480 dp wide (the screen width less 32 dp when narrower), 16 dp corners,
 * a heading, content (scrolling unless not [scrollable], for a lazy list) and a row of pill
 * [buttons] at the end. B closes it.
 */
@Composable
fun ThorDialog(
    onDismissRequest: () -> Unit,
    title: String?,
    buttons: @Composable RowScope.() -> Unit,
    modifier: Modifier = Modifier,
    scrollable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        HideNavigationInDialog()
        val screenWidth = LocalConfiguration.current.screenWidthDp
        val width = minOf(480, screenWidth - 32).coerceAtLeast(240).dp
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(
                modifier =
                    modifier
                        .width(width)
                        .clip(ThorShapes.Card)
                        .background(ThorColors.Surface)
                        .border(1.dp, ThorColors.Line, ThorShapes.Card)
                        .onPreviewKeyEvent { it.key in DialogIgnoredKeys }
                        .padding(top = 20.dp, bottom = 16.dp)
            ) {
                if (title != null) {
                    Text(
                        text = title,
                        style = ThorType.Heading,
                        color = ThorColors.Ink,
                        modifier =
                            Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp).semantics {
                                heading()
                            },
                    )
                }
                Column(
                    modifier =
                        Modifier.weight(1f, fill = false)
                            .fillMaxWidth()
                            .then(
                                if (scrollable) {
                                    Modifier.verticalScroll(rememberScrollState())
                                } else {
                                    Modifier
                                }
                            )
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(GroupGap),
                    content = content,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                    content = buttons,
                )
            }
        }
    }
}

/** Body text inside a dialog. */
@Composable
fun DialogText(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = ThorType.Body,
        color = ThorColors.InkMuted,
        modifier = modifier.padding(horizontal = 4.dp, vertical = 4.dp),
    )
}

/** A flexible gap in a row of dialog buttons, to push some to the start. */
@Composable
fun RowScope.ButtonSpacer() {
    Spacer(Modifier.weight(1f))
}
