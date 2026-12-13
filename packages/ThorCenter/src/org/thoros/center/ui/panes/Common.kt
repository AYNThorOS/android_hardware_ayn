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
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.thoros.center.R
import org.thoros.center.displays.Screen
import org.thoros.center.displays.Screens
import org.thoros.center.ui.components.Choice
import org.thoros.center.ui.components.MinTouch
import org.thoros.center.ui.components.SectionGap
import org.thoros.center.ui.components.ThorShapes
import org.thoros.center.ui.components.focusRing

/**
 * The scrolling column every pane uses. A pane that swaps itself for a page (a list, an editor)
 * passes its own [scrollState], remembered outside the swap, so that coming back from the page
 * lands where the user left.
 */
@Composable
fun PaneScaffold(
    scrollState: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier =
            Modifier.fillMaxSize()
                .verticalScroll(scrollState)
                .padding(start = 8.dp, end = 24.dp, top = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(SectionGap),
        content = content,
    )
}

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

/** One radio list option, D-pad focusable as a whole row. */
@Composable
fun RadioOption(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = ThorShapes.Pill
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .focusRing(shape)
                .clip(shape)
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                .heightIn(min = MinTouch)
                .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

/** A dialog with a single-choice list; picking an option closes it. */
@Composable
fun <T> ChoiceDialog(
    title: String,
    options: List<Choice<T>>,
    selected: T?,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(modifier = Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                options.forEach { option ->
                    RadioOption(option.label, option.value == selected) {
                        onSelect(option.value)
                        onDismiss()
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.focusRing(ThorShapes.Pill)) {
                Text(stringResource(R.string.dialog_cancel))
            }
        },
    )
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
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp).semantics { heading() },
    )
}
