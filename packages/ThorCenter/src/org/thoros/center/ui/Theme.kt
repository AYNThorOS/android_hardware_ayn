/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.thoros.center.ui.components.FocusScrollMargin
import org.thoros.center.ui.components.FocusStyle
import org.thoros.center.ui.components.LocalFocusStyle
import org.thoros.center.ui.components.MarginBringIntoViewSpec

/**
 * The ThorOS palette (design system tokens, OLED theme). Both screens are AMOLED, so the ground is
 * true black and the surfaces build up from it in three steps.
 */
object ThorColors {
    val Ground = Color(0xFF000000)
    val Surface = Color(0xFF101615)
    val SurfaceRaised = Color(0xFF1E2625)
    val SurfaceFocus = Color(0xFF2C3736)
    val Line = Color(0xFF2C3433)
    val LineStrong = Color(0xFF7C8786)
    val Ink = Color(0xFFEEF4F3)
    val InkMuted = Color(0xFFAEBAB9)
    val InkDisabled = Color(0xFF6B7574)

    /** On, selected or changed. Nothing else. */
    val Teal = Color(0xFF82D3D7)
    val OnTeal = Color(0xFF003739)
    val TealDim = Color(0xFF2A6468)

    /** The focus ring only. */
    val Focus = Color(0xFFE8FEFF)
    val Warn = Color(0xFFF6BE6B)
    val Danger = Color(0xFFFFB4AB)
    val Scrim = Color(0x8C000000)
}

/** The type scale of the design system. Sizes in sp; the system font family. */
object ThorType {
    private val family = FontFamily.Default
    private const val TABULAR = "tnum"

    val Stat =
        TextStyle(
            fontFamily = family,
            fontSize = 32.sp,
            lineHeight = 36.sp,
            fontWeight = FontWeight.SemiBold,
            fontFeatureSettings = TABULAR,
        )
    val Title =
        TextStyle(
            fontFamily = family,
            fontSize = 24.sp,
            lineHeight = 28.sp,
            fontWeight = FontWeight.SemiBold,
        )
    val Heading =
        TextStyle(
            fontFamily = family,
            fontSize = 18.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.SemiBold,
        )
    val Row =
        TextStyle(
            fontFamily = family,
            fontSize = 17.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.Medium,
        )
    val Body =
        TextStyle(
            fontFamily = family,
            fontSize = 15.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.Normal,
        )

    /** A value that updates (temperatures, percentages): tabular figures. */
    val BodyNumber = Body.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = TABULAR)

    /** Buttons and segments. */
    val Button =
        TextStyle(
            fontFamily = family,
            fontSize = 16.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold,
        )

    /** The smallest text: section labels, tile labels, units, hints. */
    val Label =
        TextStyle(
            fontFamily = family,
            fontSize = 13.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.26.sp,
        )

    /** Letters inside button glyphs only. */
    val Glyph =
        TextStyle(
            fontFamily = family,
            fontSize = 12.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.24.sp,
        )
}

/** The design's fixed palette, mapped onto Material roles so stock components inherit it. */
private val ThorColorScheme =
    darkColorScheme(
        primary = ThorColors.Teal,
        onPrimary = ThorColors.OnTeal,
        primaryContainer = ThorColors.TealDim,
        onPrimaryContainer = ThorColors.Ink,
        inversePrimary = ThorColors.OnTeal,
        secondary = ThorColors.Teal,
        onSecondary = ThorColors.OnTeal,
        secondaryContainer = ThorColors.Teal,
        onSecondaryContainer = ThorColors.OnTeal,
        tertiary = ThorColors.Warn,
        onTertiary = ThorColors.Ground,
        tertiaryContainer = ThorColors.TealDim,
        onTertiaryContainer = ThorColors.Ink,
        background = ThorColors.Ground,
        onBackground = ThorColors.Ink,
        surface = ThorColors.Ground,
        onSurface = ThorColors.Ink,
        surfaceVariant = ThorColors.SurfaceRaised,
        onSurfaceVariant = ThorColors.InkMuted,
        surfaceTint = ThorColors.Ground,
        inverseSurface = ThorColors.Ink,
        inverseOnSurface = ThorColors.Ground,
        error = ThorColors.Danger,
        onError = ThorColors.Ground,
        errorContainer = ThorColors.Surface,
        onErrorContainer = ThorColors.Danger,
        outline = ThorColors.LineStrong,
        outlineVariant = ThorColors.Line,
        scrim = ThorColors.Ground,
        surfaceBright = ThorColors.SurfaceFocus,
        surfaceContainer = ThorColors.Surface,
        surfaceContainerHigh = ThorColors.SurfaceRaised,
        surfaceContainerHighest = ThorColors.Surface,
        surfaceContainerLow = ThorColors.Surface,
        surfaceContainerLowest = ThorColors.Ground,
        surfaceDim = ThorColors.Ground,
    )

/** Material roles at the design's sizes, for the stock components (dialogs, text fields). */
private val ThorTypography =
    Typography(
        displayLarge = ThorType.Stat,
        displayMedium = ThorType.Stat,
        displaySmall = ThorType.Stat,
        headlineLarge = ThorType.Title,
        headlineMedium = ThorType.Title,
        // Dialog titles.
        headlineSmall = ThorType.Heading,
        titleLarge = ThorType.Heading,
        titleMedium = ThorType.Row,
        titleSmall = ThorType.Label,
        bodyLarge = ThorType.Row.copy(fontWeight = FontWeight.Normal),
        bodyMedium = ThorType.Body,
        bodySmall = ThorType.Label.copy(fontWeight = FontWeight.Normal, letterSpacing = 0.sp),
        labelLarge = ThorType.Button,
        labelMedium = ThorType.Label,
        labelSmall = ThorType.Glyph,
    )

/** 16 dp outside a group, 4 dp between its members, 12 dp for tiles. */
private val ThorMaterialShapes =
    Shapes(
        extraSmall = RoundedCornerShape(4.dp),
        small = RoundedCornerShape(8.dp),
        medium = RoundedCornerShape(12.dp),
        large = RoundedCornerShape(16.dp),
        extraLarge = RoundedCornerShape(16.dp),
    )

/**
 * The ThorOS theme: true black, the fixed palette, flat short motion. No dynamic colour and no
 * light theme, so Thor Center, the quick panel, the mirror and the touch mapper look the same
 * whatever the wallpaper.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)
@Composable
fun ThorTheme(content: @Composable () -> Unit) {
    val marginPx = with(LocalDensity.current) { FocusScrollMargin.toPx() }
    val bringIntoView = remember(marginPx) { MarginBringIntoViewSpec(marginPx) }
    CompositionLocalProvider(
        LocalFocusStyle provides FocusStyle.Thor,
        LocalBringIntoViewSpec provides bringIntoView,
    ) {
        MaterialTheme(
            colorScheme = ThorColorScheme,
            motionScheme = MotionScheme.standard(),
            shapes = ThorMaterialShapes,
            typography = ThorTypography,
            content = content,
        )
    }
}

/**
 * The setup wizard step lives inside Lineage SetupWizard, which follows the system theme: it
 * keeps the system's dynamic colours there, and a plain ring in the text colour for focus.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ThorSetupTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colorScheme =
        if (isSystemInDarkTheme()) {
            dynamicDarkColorScheme(context)
        } else {
            dynamicLightColorScheme(context)
        }
    CompositionLocalProvider(LocalFocusStyle provides FocusStyle.System) {
        MaterialTheme(
            colorScheme = colorScheme,
            motionScheme = MotionScheme.standard(),
            content = content,
        )
    }
}
