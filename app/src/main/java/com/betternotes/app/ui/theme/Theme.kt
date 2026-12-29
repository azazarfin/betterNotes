package com.betternotes.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.betternotes.app.domain.model.ThemePreference

val LocalEditorialPalette = staticCompositionLocalOf { LightEditorialPalette }

object EditorialTheme {
    val colors: EditorialPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalEditorialPalette.current
}

@Composable
fun BetterNotesTheme(
    themePreference: ThemePreference = ThemePreference.SYSTEM,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themePreference) {
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
    }

    val palette = if (darkTheme) DarkEditorialPalette else LightEditorialPalette

    val materialScheme = if (darkTheme) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            primaryContainer = palette.accentSoft,
            onPrimaryContainer = palette.inkPrimary,
            secondary = palette.inkSecondary,
            onSecondary = palette.paperBackground,
            background = palette.paperBackground,
            onBackground = palette.inkPrimary,
            surface = palette.paperSurface,
            onSurface = palette.inkPrimary,
            surfaceVariant = palette.paperSurfaceVariant,
            onSurfaceVariant = palette.inkSecondary,
            outline = palette.hairlineBorder,
            outlineVariant = palette.hairlineBorder,
            error = palette.destructive,
            onError = palette.paperBackground
        )
    } else {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            primaryContainer = palette.accentSoft,
            onPrimaryContainer = palette.inkPrimary,
            secondary = palette.inkSecondary,
            onSecondary = palette.paperSurface,
            background = palette.paperBackground,
            onBackground = palette.inkPrimary,
            surface = palette.paperSurface,
            onSurface = palette.inkPrimary,
            surfaceVariant = palette.paperSurfaceVariant,
            onSurfaceVariant = palette.inkSecondary,
            outline = palette.hairlineBorder,
            outlineVariant = palette.hairlineBorder,
            error = palette.destructive,
            onError = palette.paperSurface
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(LocalEditorialPalette provides palette) {
        MaterialTheme(
            colorScheme = materialScheme,
            typography = EditorialTypography,
            content = content
        )
    }
}
