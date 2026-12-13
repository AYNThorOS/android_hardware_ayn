/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.panes

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.thoros.center.R
import org.thoros.center.ui.components.MinTouch
import org.thoros.center.ui.components.ThorShapes
import org.thoros.center.ui.components.focusRing

/** A launchable app, for the Games and App screens lists. */
data class AppEntry(
    val packageName: String,
    val label: String,
    val icon: ImageBitmap?,
    /** A game (CATEGORY_GAME) or a known emulator or frontend. */
    val isGame: Boolean,
)

object Apps {
    /** Package prefixes of emulators and frontends, which don't declare CATEGORY_GAME. */
    private val GAME_PREFIXES =
        listOf(
            "com.retroarch",
            "org.ppsspp",
            "me.magnum.melonds",
            "org.dolphinemu",
            "info.cemu",
            "org.azahar_emu",
            "io.github.lime3ds",
            "org.citra",
            "com.github.stenzek.duckstation",
            "xyz.aethersx2",
            "xyz.nethersx2",
            "com.explusalpha",
            "dev.eden",
            "org.yuzu",
            "com.antutu.ABenchMark",
            "com.iisulauncher",
            "com.magneticchen.daijishou",
            "org.es_de.frontend",
            "com.winlator",
            "com.termux.x11",
        )

    fun isGame(info: ApplicationInfo): Boolean =
        info.category == ApplicationInfo.CATEGORY_GAME ||
            GAME_PREFIXES.any { info.packageName.startsWith(it) }

    /** The launchable apps, games first, then by name. Slow: call off the main thread. */
    fun load(context: Context, iconSizePx: Int): List<AppEntry> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
            .distinctBy { it.activityInfo.packageName }
            .filter { it.activityInfo.packageName != context.packageName }
            .map { ri ->
                val app = ri.activityInfo.applicationInfo
                AppEntry(
                    packageName = app.packageName,
                    label = ri.loadLabel(pm).toString(),
                    icon =
                        runCatching {
                                bitmapOf(ri.loadIcon(pm), iconSizePx).asImageBitmap()
                            }
                            .getOrNull(),
                    isGame = isGame(app),
                )
            }
            .sortedWith(compareBy<AppEntry>({ !it.isGame }, { it.label.lowercase() }))
    }

    /** The label and icon of one installed package, or null if it isn't installed. */
    fun entry(context: Context, pkg: String, iconSizePx: Int): AppEntry? {
        val pm = context.packageManager
        return try {
            val app = pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
            AppEntry(
                packageName = pkg,
                label = app.loadLabel(pm).toString(),
                icon =
                    runCatching {
                            bitmapOf(app.loadIcon(pm), iconSizePx).asImageBitmap()
                        }
                        .getOrNull(),
                isGame = isGame(app),
            )
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
    }
}

private fun bitmapOf(drawable: Drawable, size: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(size.coerceAtLeast(1), size.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    drawable.setBounds(0, 0, bitmap.width, bitmap.height)
    drawable.draw(Canvas(bitmap))
    return bitmap
}

/** The launchable apps, loaded off the main thread; null while loading. */
@Composable
fun rememberApps(): List<AppEntry>? {
    val context = LocalContext.current
    val iconPx = (40 * context.resources.displayMetrics.density).toInt()
    val apps by
        produceState<List<AppEntry>?>(null) {
            value = withContext(Dispatchers.IO) { Apps.load(context, iconPx) }
        }
    return apps
}

/** An app's icon (40 dp) and name. */
@Composable
fun AppIcon(icon: ImageBitmap?, modifier: Modifier = Modifier) {
    if (icon != null) {
        Image(icon, contentDescription = null, modifier = modifier.size(40.dp))
    } else {
        Box(modifier.size(40.dp).clip(CircleShape))
    }
}

/** Picks a launchable app, games first, with a search field. */
@Composable
fun AppPickerDialog(
    title: String,
    exclude: Set<String>,
    onPick: (AppEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    val apps = rememberApps()
    var query by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.apps_search)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (apps == null) {
                    Text(
                        stringResource(R.string.apps_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    val shown =
                        apps.filter {
                            it.packageName !in exclude &&
                                (query.isBlank() || it.label.contains(query.trim(), true))
                        }
                    if (shown.isEmpty()) {
                        Text(
                            stringResource(R.string.apps_none),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                        )
                    }
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(shown, key = { it.packageName }) { app ->
                            Row(
                                modifier =
                                    Modifier.fillMaxWidth()
                                        .focusRing(ThorShapes.Pill)
                                        .clip(ThorShapes.Pill)
                                        .clickable(role = Role.Button) {
                                            onPick(app)
                                            onDismiss()
                                        }
                                        .heightIn(min = MinTouch)
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                AppIcon(app.icon)
                                Text(
                                    app.label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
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
