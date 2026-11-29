package com.rudnam.routine.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * RudRoutine's colours (docs/design; the tokens at the top of
 * web/src/styles.css, which the website still uses): flat grounds, one
 * main-action colour, and orange only for what needs a look. Material 3's
 * roles are filled from these, so M3 components look like the app.
 */
@Immutable
data class RoutineColors(
    val isDark: Boolean,
    /** The ground behind everything. */
    val ground: Color,
    /** Panels and sheets. */
    val surface: Color,
    /** Tracks, chips, pressed rows. */
    val sunken: Color,
    val text: Color,
    val muted: Color,
    val border: Color,
    /** The main action (the plus, Save): near-black on light, near-white on dark. */
    val action: Color,
    val onAction: Color,
    /** Something that needs a look: to check, over budget. Never a category's colour. */
    val attention: Color,
    val attentionSoft: Color,
    val danger: Color,
    val positive: Color,
    /** Bars and columns in charts: one series each, so one colour (the website's --chart). */
    val chart: Color,
    /** How much of an account's colour its card keeps, mixed with black. */
    val cardMix: Float,
    /** A ticked item, a day all done (the website's --done). */
    val done: Color,
    /** A day partly done (--done-soft). */
    val doneSoft: Color,
)

// The website's tokens (web/src/styles.css), "Sky": indigo ink on cool grey; the only bright
// colour is the sky behind the routine you're on (feature/today's Sky). The main action is ink.
val LightRoutineColors = RoutineColors(
    isDark = false,
    ground = Color(0xFFEEF1F5),
    surface = Color(0xFFFFFFFF),
    sunken = Color(0xFFE4E8EE),
    text = Color(0xFF1B1E3A),
    muted = Color(0xFF5F6580),
    border = Color(0xFFD8DCE6),
    action = Color(0xFF1B1E3A),
    onAction = Color(0xFFFFFFFF),
    attention = Color(0xFFAD5130),
    attentionSoft = Color(0xFFF6E6DD),
    danger = Color(0xFFB42318),
    positive = Color(0xFF3A44A8),
    chart = Color(0xFF3A44A8),
    cardMix = 1f,
    done = Color(0xFF3A44A8),
    doneSoft = Color(0xFFB9C0EA),
)

val DarkRoutineColors = RoutineColors(
    isDark = true,
    ground = Color(0xFF14172B),
    surface = Color(0xFF1D2140),
    sunken = Color(0xFF191C36),
    text = Color(0xFFECEEF8),
    muted = Color(0xFF9CA2C2),
    border = Color(0xFF2D3259),
    action = Color(0xFFECEEF8),
    onAction = Color(0xFF14172B),
    attention = Color(0xFFD97757),
    attentionSoft = Color(0xFF3D2C25),
    danger = Color(0xFFF4A8A0),
    positive = Color(0xFFA9B2FF),
    chart = Color(0xFFA9B2FF),
    cardMix = 0.84f,
    done = Color(0xFFA9B2FF),
    doneSoft = Color(0xFF4A5296),
)

private val LocalRoutineColors = staticCompositionLocalOf { LightRoutineColors }

private fun RoutineColors.asColorScheme(): ColorScheme {
    val base = if (isDark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = action,
        onPrimary = onAction,
        primaryContainer = sunken,
        onPrimaryContainer = text,
        secondary = muted,
        onSecondary = surface,
        secondaryContainer = sunken,
        onSecondaryContainer = text,
        tertiary = attention,
        onTertiary = ground,
        tertiaryContainer = attentionSoft,
        onTertiaryContainer = attention,
        background = ground,
        onBackground = text,
        surface = ground,
        onSurface = text,
        surfaceVariant = sunken,
        onSurfaceVariant = muted,
        surfaceTint = Color.Transparent,
        surfaceBright = surface,
        surfaceDim = ground,
        surfaceContainerLowest = surface,
        surfaceContainerLow = surface,
        surfaceContainer = surface,
        surfaceContainerHigh = surface,
        surfaceContainerHighest = sunken,
        inverseSurface = text,
        inverseOnSurface = ground,
        outline = muted,
        outlineVariant = border,
        error = danger,
        onError = surface,
        scrim = Color.Black.copy(alpha = 0.5f),
    )
}

/** The design's radii, as on the website: 22 for panels, 28 for the sky, 12 for fields and tiles. */
private val RoutineShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/**
 * The app's theme. [darkTheme] follows Settings › Appearance; by default,
 * the phone. Dynamic colour is left out on purpose: RudRoutine has its own.
 */
@Composable
fun RoutineTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (darkTheme) DarkRoutineColors else LightRoutineColors
    CompositionLocalProvider(LocalRoutineColors provides colors) {
        MaterialTheme(
            colorScheme = colors.asColorScheme(),
            typography = RoutineTypography,
            shapes = RoutineShapes,
            content = content,
        )
    }
}

/** The app's own colours, for what Material's roles don't name (attention, positive, card mix). */
object RoutineTheme {
    val colors: RoutineColors
        @Composable @ReadOnlyComposable
        get() = LocalRoutineColors.current
}
