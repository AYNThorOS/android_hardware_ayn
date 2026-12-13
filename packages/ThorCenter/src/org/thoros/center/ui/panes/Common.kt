/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.panes

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.thoros.center.R
import org.thoros.center.displays.Screen
import org.thoros.center.displays.Screens
import org.thoros.center.ui.ThorColors
import org.thoros.center.ui.ThorType
import org.thoros.center.ui.components.ButtonKind
import org.thoros.center.ui.components.Choice
import org.thoros.center.ui.components.GroupGap
import org.thoros.center.ui.components.Hint
import org.thoros.center.ui.components.HintSpec
import org.thoros.center.ui.components.MinRowHeight
import org.thoros.center.ui.components.PillButton
import org.thoros.center.ui.components.SubPage
import org.thoros.center.ui.components.ThorDialog
import org.thoros.center.ui.components.ThorShapes
import org.thoros.center.ui.components.backHint
import org.thoros.center.ui.components.focusRing
import org.thoros.center.ui.components.selectHint

/** Joins summary parts with the localized " · " separator. */
fun joinSummary(res: Resources, parts: List<String>): String =
    parts.reduceOrNull { acc, part -> res.getString(R.string.summary_join, acc, part) }.orEmpty()

/** The screen this activity is shown on. Recomputed when the activity moves to another screen. */
@Composable
fun currentScreen(): Screen {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(configuration) {
        val display =
            try {
                context.display
            } catch (e: UnsupportedOperationException) {
                null
            }
        Screens.screenOf(context, display)
    }
}

/** Starts an activity of another app, if it is installed. */
fun startIfAvailable(context: Context, intent: Intent) {
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Log.w("ThorCenter", "No activity for $intent", e)
    }
}

fun isResolvable(context: Context, intent: Intent): Boolean =
    context.packageManager.resolveActivity(intent, PackageManager.MATCH_SYSTEM_ONLY) != null

/**
 * The hints of a sub-page: [left] for the shoulders, [right] before B and A (with A labelled
 * [select]).
 */
@Composable
fun pageHints(
    left: List<Hint> = emptyList(),
    right: List<Hint> = emptyList(),
    select: String = stringResource(R.string.hint_select),
): HintSpec =
    HintSpec(
        left = left,
        right = right + listOf(backHint(stringResource(R.string.hint_back)), selectHint(select)),
    )

/** The selection mark of a single-choice row: a teal check when selected, a ring when not. */
@Composable
private fun SelectMark(selected: Boolean) {
    Box(
        modifier =
            Modifier.size(24.dp)
                .clip(CircleShape)
                .background(if (selected) ThorColors.Teal else ThorColors.SurfaceRaised),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                painter = painterResource(R.drawable.ic_check),
                contentDescription = null,
                tint = ThorColors.OnTeal,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** A row of a single-choice list on a page: the whole row selects, the chosen one is teal. */
@Composable
fun SelectRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    shape: Shape,
    modifier: Modifier = Modifier,
    summary: String? = null,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .focusRing(shape)
                .clip(shape)
                .background(ThorColors.Surface)
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                .heightIn(min = MinRowHeight)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = ThorType.Row,
                color = if (selected) ThorColors.Teal else ThorColors.Ink,
            )
            if (summary != null) {
                Text(text = summary, style = ThorType.Body, color = ThorColors.InkMuted)
            }
        }
        SelectMark(selected)
    }
}

/**
 * A single choice with more options than a dialog holds (design: dialogs take five short ones at
 * most): a sub-page of [SelectRow]s. Picking one goes back.
 */
@Composable
fun <T> ChoicePage(
    title: String,
    options: List<Choice<T>>,
    selected: T?,
    onSelect: (T) -> Unit,
    onBack: () -> Unit,
) {
    SubPage(title = title, onBack = onBack, hints = pageHints()) {
        Column(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(GroupGap),
        ) {
            options.forEachIndexed { index, option ->
                SelectRow(
                    title = option.label,
                    selected = option.value == selected,
                    onClick = {
                        onSelect(option.value)
                        onBack()
                    },
                    shape = ThorShapes.vertical(index, options.size),
                )
            }
        }
    }
}

/** One option of a list in a dialog, D-pad focusable as a whole row. */
@Composable
fun RadioOption(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = ThorShapes.Tile
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .focusRing(shape)
                .clip(shape)
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                .heightIn(min = MinRowHeight)
                .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SelectMark(selected)
        Text(
            text = label,
            style = ThorType.Row,
            color = if (selected) ThorColors.Teal else ThorColors.Ink,
            modifier = Modifier.weight(1f),
        )
    }
}

/** A dialog with a single-choice list (five short options at most); picking one closes it. */
@Composable
fun <T> ChoiceDialog(
    title: String,
    options: List<Choice<T>>,
    selected: T?,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    ThorDialog(
        onDismissRequest = onDismiss,
        title = title,
        buttons = {
            PillButton(text = stringResource(R.string.dialog_cancel), onClick = onDismiss)
        },
    ) {
        Column(modifier = Modifier.selectableGroup()) {
            options.forEach { option ->
                RadioOption(option.label, option.value == selected) {
                    onSelect(option.value)
                    onDismiss()
                }
            }
        }
    }
}

/** The main button of a dialog. */
@Composable
fun DialogConfirm(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    PillButton(text = text, onClick = onClick, kind = ButtonKind.Primary, enabled = enabled)
}

/** The shape of a row in a vertical group, given whether it is the first and the last one. */
fun groupShape(first: Boolean, last: Boolean): Shape =
    when {
        first && last -> ThorShapes.Card
        first -> ThorShapes.vertical(0, 2)
        last -> ThorShapes.vertical(1, 2)
        else -> ThorShapes.vertical(1, 3)
    }

/** A heading inside a dialog. */
@Composable
fun DialogHeading(text: String) {
    Text(
        text = text,
        style = ThorType.Label,
        color = ThorColors.InkMuted,
        modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 6.dp).semantics { heading() },
    )
}
