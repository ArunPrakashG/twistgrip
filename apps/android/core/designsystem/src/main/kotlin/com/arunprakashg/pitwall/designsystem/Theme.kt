package com.arunprakashg.pitwall.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf

private val LocalColors = staticCompositionLocalOf { nightColors() }
private val LocalType = staticCompositionLocalOf { DefaultType }

/** Accessors for the current theme, e.g. `Pitwall.colors.accent`. */
object Pitwall {
    val colors: PitwallColors @Composable @ReadOnlyComposable get() = LocalColors.current
    val type: PitwallType @Composable @ReadOnlyComposable get() = LocalType.current
}

/**
 * Night Circuit theme. Night is the default; Sunlight is the high-contrast
 * daytime variant. Material3 is mapped underneath so stock components
 * (dialogs, text fields) pick up sensible colours.
 */
@Composable
fun PitwallTheme(
    night: Boolean = isSystemInDarkTheme(),
    accent: Accent = Accent.Volt,
    content: @Composable () -> Unit,
) {
    val c = if (night) nightColors(accent) else sunlightColors(accent)
    val scheme = if (night) {
        darkColorScheme(
            primary = c.accentFill, onPrimary = c.onAccent, background = c.bg0, onBackground = c.text1,
            surface = c.bg1, onSurface = c.text1, surfaceVariant = c.bg2, onSurfaceVariant = c.text2,
            surfaceContainer = c.bg2, surfaceContainerHigh = c.bg3, outline = c.bg4, error = c.danger,
        )
    } else {
        lightColorScheme(
            primary = c.accent, onPrimary = Palette.Paper1, background = c.bg0, onBackground = c.text1,
            surface = c.bg1, onSurface = c.text1, surfaceVariant = c.bg2, onSurfaceVariant = c.text2,
            surfaceContainer = c.bg2, surfaceContainerHigh = c.bg3, outline = c.bg4, error = c.danger,
        )
    }
    CompositionLocalProvider(LocalColors provides c, LocalType provides DefaultType) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
