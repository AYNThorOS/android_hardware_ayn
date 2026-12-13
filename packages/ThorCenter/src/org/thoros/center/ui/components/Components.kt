/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.thoros.center.R

/** Shapes of the design: 24 dp outside a group, 4 dp between its members. */
object ThorShapes {
    val Outer = 24.dp
    val Inner = 4.dp

    val Card = RoundedCornerShape(Outer)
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

    /** A member of a horizontal group of [count] items. */
    fun horizontal(index: Int, count: Int): Shape =
        when {
            count <= 1 -> Pill
            index == 0 ->
                RoundedCornerShape(
                    topStart = Outer,
                    topEnd = Inner,
                    bottomEnd = Inner,
                    bottomStart = Outer,
                )
            index == count - 1 ->
                RoundedCornerShape(
                    topStart = Inner,
                    topEnd = Outer,
                    bottomEnd = Outer,
                    bottomStart = Inner,
                )
            else -> RoundedCornerShape(Inner)
        }
}

val GroupGap = 2.dp
val SectionGap = 12.dp
val MinRowHeight = 64.dp
val MinTouch = 48.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PaneHeader(title: String, trailing: String? = null) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.Bottom,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        if (trailing != null) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Bottom).padding(bottom = 4.dp),
            )
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(horizontal = 4.dp, vertical = 4.dp).semantics { heading() },
    )
}

/**
 * The header of a page opened from a pane (a game's settings, a list): a back button, an optional
 * [leading] element such as an app icon, and the title. The system Back and the B button do the
 * same as the back button.
 */
@Composable
fun SubPageHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
) {
    val backLabel = stringResource(R.string.navigate_back)
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier =
                Modifier.focusRing(ThorShapes.Pill)
                    .clip(ThorShapes.Pill)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .clickable(role = Role.Button, onClick = onBack)
                    .semantics { contentDescription = backLabel }
                    .size(MinTouch),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_back),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(24.dp),
            )
        }
        if (leading != null) leading()
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
    }
}

/** A rounded card with an optional heading, used for the design's grouped panels. */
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
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (title != null) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
                if (titleTrailing != null) {
                    Text(
                        text = titleTrailing,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        content()
    }
}

/** Vertical group of rows separated by small gaps. */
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
    summaryColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Column(modifier = modifier.alpha(if (enabled) 1f else 0.38f)) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (!summary.isNullOrEmpty()) {
            Text(
                text = summary,
                style = MaterialTheme.typography.bodyMedium,
                color = summaryColor,
            )
        }
    }
}

private val RowPadding = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)

/**
 * A row that opens something: a dialog, another screen, or (with [external]) another app.
 * [summaryHighlighted] draws the summary in the primary colour, to tell a value that was chosen
 * from one left as it is.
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
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .focusRing(shape)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .heightIn(min = MinRowHeight)
                .then(RowPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        RowTexts(
            title,
            summary,
            Modifier.weight(1f),
            enabled,
            summaryColor =
                if (summaryHighlighted) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
        )
        Icon(
            painter =
                painterResource(
                    if (external) R.drawable.ic_open_external else R.drawable.ic_chevron
                ),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
    }
}

/** A row with a switch; the whole row toggles. */
@Composable
fun SwitchRow(
    title: String,
    summary: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    shape: Shape,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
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
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        RowTexts(title, summary, Modifier.weight(1f), enabled)
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/** A row that only shows information. Not focusable. */
@Composable
fun InfoRow(title: String, summary: String?, shape: Shape, modifier: Modifier = Modifier) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .heightIn(min = MinRowHeight)
                .then(RowPadding)
                .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowTexts(title, summary, Modifier.weight(1f), true)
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
            base
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .heightIn(min = MinRowHeight)
                .then(RowPadding)
        } else {
            base
        }
    FlowRow(
        modifier = decorated,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        RowTexts(
            title,
            summary,
            Modifier.align(Alignment.CenterVertically).widthIn(min = 180.dp).weight(1f),
            enabled,
        )
        Box(modifier = Modifier.align(Alignment.CenterVertically)) { controls() }
    }
}

data class Choice<T>(val value: T, val label: String, val contentDescription: String? = null)

/**
 * Connected single-choice buttons (Material 3 Expressive connected button group): the selected one
 * becomes a pill.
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
            val isSelected = option.value == selected
            val shape =
                if (isSelected) ThorShapes.Pill else ThorShapes.horizontal(index, options.size)
            val container =
                if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                }
            val content =
                if (isSelected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            Box(
                modifier =
                    (if (fill) Modifier.weight(1f) else Modifier)
                        .focusRing(shape)
                        .clip(shape)
                        .background(container)
                        .selectable(
                            selected = isSelected,
                            enabled = enabled,
                            role = Role.RadioButton,
                            onClick = { onSelect(option.value) },
                        )
                        .then(
                            if (option.contentDescription != null) {
                                Modifier.semantics {
                                    contentDescription = option.contentDescription
                                }
                            } else {
                                Modifier
                            }
                        )
                        .heightIn(min = MinTouch + 4.dp)
                        .widthIn(min = minItemWidth)
                        .alpha(if (enabled) 1f else 0.38f)
                        .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = option.label,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color = content,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier =
                        if (option.contentDescription != null) {
                            Modifier.clearAndSetSemantics {}
                        } else {
                            Modifier
                        },
                )
            }
        }
    }
}

/** Separate pill-shaped single-choice chips that wrap onto more lines when needed. */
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
            val isSelected = option.value == selected
            val shape = ThorShapes.Pill
            Box(
                modifier =
                    Modifier.focusRing(shape)
                        .clip(shape)
                        .then(
                            if (isSelected) {
                                Modifier.background(MaterialTheme.colorScheme.primary)
                            } else {
                                Modifier.border(1.dp, MaterialTheme.colorScheme.outline, shape)
                            }
                        )
                        .selectable(
                            selected = isSelected,
                            role = Role.RadioButton,
                            onClick = { onSelect(option.value) },
                        )
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = option.label,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color =
                        if (isSelected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                )
            }
        }
    }
}

/** A small tonal pill button with a text label, e.g. the "+°C" steppers. */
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
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics { this.contentDescription = contentDescription }
                .heightIn(min = MinTouch)
                .widthIn(min = 60.dp)
                .alpha(if (enabled) 1f else 0.38f)
                .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

/** A filled pill button for the main action of a card. */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.primary,
    content: Color = MaterialTheme.colorScheme.onPrimary,
    outlined: Boolean = false,
) {
    val shape = ThorShapes.Pill
    Box(
        modifier =
            modifier
                .focusRing(shape)
                .clip(shape)
                .then(
                    if (outlined) {
                        Modifier.border(1.dp, MaterialTheme.colorScheme.outline, shape)
                    } else {
                        Modifier.background(container)
                    }
                )
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = MinTouch + 4.dp)
                .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (outlined) MaterialTheme.colorScheme.primary else content,
        )
    }
}

/**
 * A slider that plays well with a D-pad: left/right change the value one step, up/down move focus
 * away instead of being swallowed by the slider.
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
    val focusManager = LocalFocusManager.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val step =
        if (steps > 0) (valueRange.endInclusive - valueRange.start) / (steps + 1) else keyStep
    Slider(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        valueRange = valueRange,
        steps = steps,
        onValueChangeFinished = onValueChangeFinished,
        modifier =
            modifier
                .fillMaxWidth()
                .focusRing(ThorShapes.Pill)
                .onPreviewKeyEvent { event ->
                    val delta =
                        when (event.key) {
                            Key.DirectionLeft -> if (rtl) step else -step
                            Key.DirectionRight -> if (rtl) -step else step
                            else -> 0f
                        }
                    when {
                        event.key == Key.DirectionUp || event.key == Key.DirectionDown -> {
                            if (event.type == KeyEventType.KeyDown) {
                                focusManager.moveFocus(
                                    if (event.key == Key.DirectionUp) {
                                        FocusDirection.Up
                                    } else {
                                        FocusDirection.Down
                                    }
                                )
                            }
                            true
                        }
                        delta != 0f && enabled -> {
                            if (event.type == KeyEventType.KeyDown) {
                                onValueChange(
                                    (value + delta).coerceIn(
                                        valueRange.start,
                                        valueRange.endInclusive,
                                    )
                                )
                            } else if (event.type == KeyEventType.KeyUp) {
                                onValueChangeFinished?.invoke()
                            }
                            true
                        }
                        else -> false
                    }
                }
                .semantics { contentDescription = label },
    )
}

/** One of the live value tiles (CPU, GPU, fan, battery). */
@Composable
fun StatTile(
    label: String,
    value: String,
    unit: String,
    detail: String,
    shape: Shape,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    Column(
        modifier =
            modifier
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                style =
                    if (compact) {
                        MaterialTheme.typography.headlineSmall
                    } else {
                        MaterialTheme.typography.headlineMedium
                    },
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            if (unit.isNotEmpty()) {
                Spacer(Modifier.size(4.dp))
                Text(
                    text = unit,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
        }
        Text(
            text = detail,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
        )
    }
}

/** Body text below a section, like the design's explanatory footers. */
@Composable
fun FooterText(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = 4.dp),
    )
}

/** Shown in place of a section whose hardware interface the device doesn't have. */
@Composable
fun UnavailableCard(text: String) {
    ThorCard { FooterText(text) }
}

/** An icon in a tinted circle (navigation). */
@Composable
fun TintedIcon(@DrawableRes icon: Int, tint: Color, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.size(size).clip(ThorShapes.Pill).background(tint),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = Color(0xFF0E1514),
            modifier = Modifier.size(size * 0.58f),
        )
    }
}
