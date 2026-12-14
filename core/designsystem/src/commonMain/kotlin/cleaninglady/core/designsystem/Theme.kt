package cleaninglady.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import cleaninglady.core.designsystem.component.LocalMagnifier
import cleaninglady.core.designsystem.component.MagnifierState

private val LocalClTypography = staticCompositionLocalOf<ClTypography> {
    error("CleaningLadyTheme is not applied")
}

private fun ClPalette.colorScheme(): ColorScheme {
    val base = if (isDark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = accentFill,
        onPrimary = onAccent,
        primaryContainer = accentTint,
        onPrimaryContainer = accentDark,
        background = background,
        onBackground = text,
        surface = surface,
        onSurface = text,
        surfaceVariant = surfaceSubtle,
        onSurfaceVariant = textSecondary,
        surfaceContainer = surface,
        surfaceContainerLow = surface,
        surfaceContainerHigh = surface,
        surfaceContainerHighest = surface,
        outline = borderStrong,
        outlineVariant = border,
        error = danger,
        scrim = scrim,
    )
}

private val LightScheme = LightPalette.colorScheme()
private val DarkScheme = DarkPalette.colorScheme()
private val TerminalScheme = TerminalPalette.colorScheme()

/** The app's looks: the design's light and dark modes, and its terminal pages. */
enum class ClAppearance(val palette: ClPalette) {
    LIGHT(LightPalette),
    DARK(DarkPalette),
    TERMINAL(TerminalPalette),
    ;

    val isDark: Boolean get() = palette.isDark

    /** The top bar's appearance button: light, dark, terminal, then light again. */
    fun next(): ClAppearance = entries[(ordinal + 1) % entries.size]
}

/**
 * [appearance]: the palette, corners and type (dark is the app's default); previews default to the
 * operating system's light or dark. [magnifier]: the quick look's lens, one for everything inside.
 */
@Composable
fun CleaningLadyTheme(
    appearance: ClAppearance = if (isSystemInDarkTheme()) ClAppearance.DARK else ClAppearance.LIGHT,
    magnifier: MagnifierState = remember { MagnifierState() },
    content: @Composable () -> Unit,
) {
    val palette = appearance.palette
    val typography = clTypography(palette.text, terminal = palette.isTerminal)
    val scheme = when (appearance) {
        ClAppearance.LIGHT -> LightScheme
        ClAppearance.DARK -> DarkScheme
        ClAppearance.TERMINAL -> TerminalScheme
    }
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalClPalette provides palette,
            LocalMagnifier provides magnifier,
            LocalClTypography provides typography,
            LocalTextStyle provides typography.body.copy(color = palette.text),
            LocalTextSelectionColors provides TextSelectionColors(palette.accent, palette.accentTint),
            content = content,
        )
    }
}

object CleaningLadyTheme {
    val typography: ClTypography
        @Composable @ReadOnlyComposable get() = LocalClTypography.current
}
