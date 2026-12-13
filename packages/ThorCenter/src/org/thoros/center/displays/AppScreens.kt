/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.displays

import android.content.ContentResolver
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.thoros.center.ThorSettings

/**
 * Apps that always open on one screen (ThorSettings.APP_SCREENS, read by the framework's
 * AppScreenLaunchParamsModifier): `package=top|bottom` pairs separated by `;`.
 */
object AppScreens {
    fun load(cr: ContentResolver): Map<String, Screen> =
        parse(ThorSettings.getString(cr, ThorSettings.APP_SCREENS))

    fun flow(cr: ContentResolver): Flow<Map<String, Screen>> =
        ThorSettings.stringFlow(cr, ThorSettings.APP_SCREENS).map(::parse)

    /** Pins [pkg] to [screen], or unpins it with null. */
    fun set(cr: ContentResolver, pkg: String, screen: Screen?) {
        val all = load(cr).toMutableMap()
        if (screen == null) all.remove(pkg) else all[pkg] = screen
        ThorSettings.putString(cr, ThorSettings.APP_SCREENS, format(all).ifEmpty { null })
    }

    fun parse(value: String?): Map<String, Screen> =
        value.orEmpty()
            .split(';')
            .mapNotNull { pair ->
                val (pkg, screen) = pair.split('=', limit = 2).takeIf { it.size == 2 }
                    ?: return@mapNotNull null
                when (screen.trim()) {
                    "top" -> pkg.trim() to Screen.TOP
                    "bottom" -> pkg.trim() to Screen.BOTTOM
                    else -> null
                }
            }
            .filter { it.first.isNotEmpty() }
            .toMap(LinkedHashMap())

    fun format(screens: Map<String, Screen>): String =
        screens.entries.joinToString(";") { (pkg, screen) ->
            pkg + "=" + if (screen == Screen.BOTTOM) "bottom" else "top"
        }
}
