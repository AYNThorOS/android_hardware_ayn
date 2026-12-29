/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.panes

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.thoros.center.AynChords
import org.thoros.center.R
import org.thoros.center.ThorSettings
import org.thoros.center.ui.Labels
import org.thoros.center.ui.components.Choice
import org.thoros.center.ui.components.GroupGap
import org.thoros.center.ui.components.LinkRow
import org.thoros.center.ui.components.PillButton
import org.thoros.center.ui.components.SubPage
import org.thoros.center.ui.components.SwitchRow
import org.thoros.center.ui.components.ThorShapes

/** The AYN + button shortcuts, read by KeyHandler. */
object AynShortcuts {
    fun enabled(context: Context) =
        ThorSettings.getInt(context.contentResolver, ThorSettings.AYN_CHORDS_ENABLED, 1) != 0

    /**
     * The label printed on a button of [AynChords.BUTTONS]. The xbox and switch layouts swap the
     * key codes of the face buttons with their neighbours, so `y` is the button printed X there.
     */
    fun buttonLabel(key: String, layout: String?): String {
        val xbox = layout == "xbox" || layout == "switch"
        return when (key) {
            "y" -> if (xbox) "X" else "Y"
            "x" -> if (xbox) "Y" else "X"
            "a" -> if (xbox) "B" else "A"
            "b" -> if (xbox) "A" else "B"
            "start" -> "Start"
            "select" -> "Select"
            else -> key.uppercase()
        }
    }
}

/** Width from which the shortcuts are listed in two columns (the top screen). */
private val TwoColumnsMinWidth = 560.dp

/**
 * The shortcuts page of the Controls tab: a switch for all of them, then one row per button
 * with its action, which a choice list edits. Two columns where there is room, so L1 sits next
 * to R1 as on the device.
 */
@Composable
fun AynShortcutsPage(layout: String?, onBack: () -> Unit) {
    val context = LocalContext.current
    val cr = context.contentResolver
    val enabled by
        remember { ThorSettings.intFlow(cr, ThorSettings.AYN_CHORDS_ENABLED, 1) }
            .collectAsStateWithLifecycle(1)
    val value by
        remember { ThorSettings.stringFlow(cr, ThorSettings.AYN_CHORDS) }
            .collectAsStateWithLifecycle(ThorSettings.getString(cr, ThorSettings.AYN_CHORDS))
    val actions = AynChords.parse(value)
    var editing by remember { mutableIntStateOf(-1) }
    val on = enabled != 0
    val count = AynChords.BUTTONS.size

    SubPage(
        title = stringResource(R.string.ayn_shortcuts_title),
        onBack = onBack,
        hints = pageHints(),
    ) {
        SwitchRow(
            title = stringResource(R.string.ayn_shortcuts_switch),
            summary = stringResource(R.string.ayn_shortcuts_hint),
            checked = on,
            onCheckedChange = {
                ThorSettings.putInt(cr, ThorSettings.AYN_CHORDS_ENABLED, if (it) 1 else 0)
            },
            shape = ThorShapes.Card,
        )
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val columns = if (maxWidth >= TwoColumnsMinWidth) 2 else 1
            val rows = (count + columns - 1) / columns
            Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
                for (row in 0 until rows) {
                    // Both cells of a row are as tall as the taller one.
                    Row(
                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(GroupGap),
                    ) {
                        for (column in 0 until columns) {
                            val index = row * columns + column
                            if (index < count) {
                                LinkRow(
                                    title =
                                        stringResource(
                                            R.string.ayn_shortcuts_button,
                                            AynShortcuts.buttonLabel(
                                                AynChords.BUTTONS[index],
                                                layout,
                                            ),
                                        ),
                                    summary = stringResource(Labels.aynAction(actions[index])),
                                    shape = gridShape(row, column, rows, columns),
                                    onClick = { editing = index },
                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                    enabled = on,
                                    summaryHighlighted =
                                        actions[index] != ThorSettings.AYN_ACTION_NONE,
                                )
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
        PillButton(
            text = stringResource(R.string.ayn_shortcuts_reset),
            onClick = { ThorSettings.putString(cr, ThorSettings.AYN_CHORDS, null) },
        )
    }

    if (editing >= 0) {
        val index = editing
        ChoiceDialog(
            title =
                stringResource(
                    R.string.ayn_shortcuts_button,
                    AynShortcuts.buttonLabel(AynChords.BUTTONS[index], layout),
                ),
            options =
                ThorSettings.AYN_CHORD_ACTIONS.map { Choice(it, stringResource(Labels.aynAction(it))) },
            selected = actions[index],
            onSelect = { action ->
                val next = actions.clone()
                next[index] = action
                ThorSettings.putString(cr, ThorSettings.AYN_CHORDS, AynChords.format(next))
            },
            onDismiss = { editing = -1 },
        )
    }
}

/** The shape of a cell of a connected grid: round on the grid's outer corners only. */
private fun gridShape(row: Int, column: Int, rows: Int, columns: Int): Shape {
    val top = row == 0
    val bottom = row == rows - 1
    val start = column == 0
    val end = column == columns - 1
    fun corner(outer: Boolean) = if (outer) ThorShapes.Outer else ThorShapes.Inner
    return RoundedCornerShape(
        topStart = corner(top && start),
        topEnd = corner(top && end),
        bottomEnd = corner(bottom && end),
        bottomStart = corner(bottom && start),
    )
}
