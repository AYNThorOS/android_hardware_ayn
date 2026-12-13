/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.panes

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.thoros.center.AynChords
import org.thoros.center.R
import org.thoros.center.ThorSettings
import org.thoros.center.ui.Labels
import org.thoros.center.ui.components.Choice
import org.thoros.center.ui.components.MinTouch
import org.thoros.center.ui.components.ThorShapes
import org.thoros.center.ui.components.focusRing

/** The AYN + button shortcuts, read by KeyHandler. */
object AynShortcuts {
    fun enabled(context: Context) =
        ThorSettings.getInt(context.contentResolver, ThorSettings.AYN_CHORDS_ENABLED, 1) != 0

    /**
     * The label printed on a button of [AynChords.BUTTONS]. The xbox layout swaps the key codes
     * of the face buttons with their neighbours, so `y` is the button printed X there.
     */
    fun buttonLabel(key: String, layout: String?): String {
        val xbox = layout == "xbox"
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

/** A switch for all the shortcuts and the action of each button, which a choice list edits. */
@Composable
fun AynShortcutsDialog(layout: String?, onDismiss: () -> Unit) {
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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ayn_shortcuts_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(
                    Modifier.fillMaxWidth()
                        .focusRing(ThorShapes.Pill)
                        .clip(ThorShapes.Pill)
                        .clickable(role = Role.Switch) {
                            ThorSettings.putInt(
                                cr,
                                ThorSettings.AYN_CHORDS_ENABLED,
                                if (enabled != 0) 0 else 1,
                            )
                        }
                        .heightIn(min = MinTouch)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.ayn_shortcuts_switch),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = enabled != 0, onCheckedChange = null)
                }
                Text(
                    stringResource(R.string.ayn_shortcuts_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                )
                Column(Modifier.alpha(if (enabled != 0) 1f else 0.38f)) {
                    AynChords.BUTTONS.forEachIndexed { i, key ->
                        Row(
                            Modifier.fillMaxWidth()
                                .focusRing(ThorShapes.Pill)
                                .clip(ThorShapes.Pill)
                                .clickable(enabled = enabled != 0, role = Role.Button) {
                                    editing = i
                                }
                                .heightIn(min = MinTouch)
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                stringResource(
                                    R.string.ayn_shortcuts_button,
                                    AynShortcuts.buttonLabel(key, layout),
                                ),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.width(120.dp),
                            )
                            Text(
                                stringResource(Labels.aynAction(actions[i])),
                                style = MaterialTheme.typography.bodyLarge,
                                color =
                                    if (actions[i] == ThorSettings.AYN_ACTION_NONE) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.focusRing(ThorShapes.Pill)) {
                Text(stringResource(R.string.dialog_done))
            }
        },
        dismissButton = {
            TextButton(
                onClick = { ThorSettings.putString(cr, ThorSettings.AYN_CHORDS, null) },
                modifier = Modifier.focusRing(ThorShapes.Pill),
            ) {
                Text(stringResource(R.string.ayn_shortcuts_reset))
            }
        },
    )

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
