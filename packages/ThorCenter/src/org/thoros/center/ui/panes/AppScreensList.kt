/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.panes

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.thoros.center.R
import org.thoros.center.displays.AppScreens
import org.thoros.center.displays.Screen
import org.thoros.center.ui.components.FooterText
import org.thoros.center.ui.components.MinRowHeight
import org.thoros.center.ui.components.PillButton
import org.thoros.center.ui.components.RowGroup
import org.thoros.center.ui.components.SubPageHeader
import org.thoros.center.ui.components.ThorCard
import org.thoros.center.ui.components.ThorShapes
import org.thoros.center.ui.components.focusRing

/** Apps that always open on one screen, a page of the Displays pane. */
@Composable
fun AppScreensList(screens: Map<String, Screen>, onBack: () -> Unit) {
    val context = LocalContext.current
    val cr = context.contentResolver
    val iconPx = (40 * context.resources.displayMetrics.density).toInt()
    var picking by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    val entries by
        produceState<Map<String, AppEntry?>>(emptyMap(), screens.keys) {
            value =
                withContext(Dispatchers.IO) {
                    screens.keys.associateWith { Apps.entry(context, it, iconPx) }
                }
        }

    PaneScaffold {
        SubPageHeader(title = stringResource(R.string.app_screens_title), onBack = onBack)
        PillButton(stringResource(R.string.app_screens_add), { picking = true })
        if (screens.isEmpty()) {
            ThorCard { FooterText(stringResource(R.string.app_screens_empty)) }
        } else {
            RowGroup {
                val keys = screens.keys.toList()
                keys.forEachIndexed { i, pkg ->
                    val entry = entries[pkg]
                    val shape = groupShape(i == 0, i == keys.lastIndex)
                    Row(
                        modifier =
                            Modifier.fillMaxWidth()
                                .focusRing(shape)
                                .clip(shape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                .clickable(role = Role.Button) { editing = pkg }
                                .heightIn(min = MinRowHeight)
                                .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        AppIcon(entry?.icon)
                        Column(Modifier.weight(1f)) {
                            Text(
                                entry?.label ?: pkg,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                stringResource(screenLabel(screens.getValue(pkg))),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            painter = painterResource(R.drawable.ic_chevron),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        }
        FooterText(stringResource(R.string.app_screens_footer))
    }

    if (picking) {
        AppPickerDialog(
            title = stringResource(R.string.app_screens_add),
            exclude = screens.keys,
            onPick = { app ->
                AppScreens.set(cr, app.packageName, Screen.TOP)
                editing = app.packageName
            },
            onDismiss = { picking = false },
        )
    }

    editing?.let { pkg ->
        // The screen is a choice; removing the app from the list is an action, so it is a
        // button and not one more option.
        fun choose(screen: Screen?) {
            AppScreens.set(cr, pkg, screen)
            editing = null
        }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(entries[pkg]?.label ?: pkg) },
            text = {
                Column(modifier = Modifier.selectableGroup()) {
                    Text(
                        text = stringResource(R.string.app_screens_always_open),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 8.dp, bottom = 4.dp),
                    )
                    RadioOption(
                        label = stringResource(R.string.qp_top_screen),
                        selected = screens[pkg] == Screen.TOP,
                        onClick = { choose(Screen.TOP) },
                    )
                    RadioOption(
                        label = stringResource(R.string.qp_bottom_screen),
                        selected = screens[pkg] == Screen.BOTTOM,
                        onClick = { choose(Screen.BOTTOM) },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { editing = null },
                    modifier = Modifier.focusRing(ThorShapes.Pill),
                ) {
                    Text(stringResource(R.string.dialog_done))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { choose(null) },
                    modifier = Modifier.focusRing(ThorShapes.Pill),
                ) {
                    Text(stringResource(R.string.app_screens_remove))
                }
            },
        )
    }
}

private fun screenLabel(screen: Screen): Int =
    if (screen == Screen.BOTTOM) R.string.qp_bottom_screen else R.string.qp_top_screen
