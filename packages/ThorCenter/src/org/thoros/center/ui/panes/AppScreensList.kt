/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.panes

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.thoros.center.R
import org.thoros.center.displays.AppScreens
import org.thoros.center.displays.Screen
import org.thoros.center.ui.components.ButtonKind
import org.thoros.center.ui.components.ButtonSpacer
import org.thoros.center.ui.components.FooterText
import org.thoros.center.ui.components.LinkRow
import org.thoros.center.ui.components.PillButton
import org.thoros.center.ui.components.RowGroup
import org.thoros.center.ui.components.SubPage
import org.thoros.center.ui.components.ThorCard
import org.thoros.center.ui.components.ThorDialog

/** Apps that always open on one screen: a sub-page of the Screens tab. */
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

    SubPage(
        title = stringResource(R.string.app_screens_title),
        onBack = onBack,
        hints = pageHints(),
    ) {
        PillButton(
            text = stringResource(R.string.app_screens_add),
            onClick = { picking = true },
            kind = ButtonKind.Primary,
        )
        if (screens.isEmpty()) {
            ThorCard { FooterText(stringResource(R.string.app_screens_empty)) }
        } else {
            RowGroup {
                val keys = screens.keys.toList()
                keys.forEachIndexed { i, pkg ->
                    val entry = entries[pkg]
                    LinkRow(
                        title = entry?.label ?: pkg,
                        summary = null,
                        value = stringResource(screenLabel(screens.getValue(pkg))),
                        shape = groupShape(i == 0, i == keys.lastIndex),
                        onClick = { editing = pkg },
                        leading = { AppIcon(entry?.icon) },
                    )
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
        ThorDialog(
            onDismissRequest = { editing = null },
            title = entries[pkg]?.label ?: pkg,
            buttons = {
                PillButton(
                    text = stringResource(R.string.app_screens_remove),
                    onClick = { choose(null) },
                    kind = ButtonKind.Danger,
                )
                ButtonSpacer()
                PillButton(text = stringResource(R.string.dialog_done), onClick = { editing = null })
            },
        ) {
            DialogHeading(stringResource(R.string.app_screens_always_open))
            Column(modifier = Modifier.selectableGroup()) {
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
        }
    }
}

private fun screenLabel(screen: Screen): Int =
    if (screen == Screen.BOTTOM) R.string.qp_bottom_screen else R.string.qp_top_screen
