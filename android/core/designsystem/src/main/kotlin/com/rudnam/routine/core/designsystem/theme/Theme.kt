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

// The website's tokens (web/src/styles.css): warm paper and ink, as in RudWallet, with a calm green for "done".
val LightRoutineColors = RoutineColors(
    isDark = false,
    ground = Color(0xFFF5F3EC),
    surface = Color(0xFFFFFFFF),
    sunken = Color(0xFFEFECE3),
    text = Color(0xFF1F1E1D),
    muted = Color(0xFF6F6C63),
    border = Color(0xFFE4E0D5),
    action = Color(0xFF3F6B4F),
    onAction = Color(0xFFFFFFFF),
    attention = Color(0xFFAD5130),
    attentionSoft = Color(0xFFF6E6DD),
    danger = Color(0xFFB3261E),
    positive = Color(0xFF3F7D55),
    chart = Color(0xFF3F7D55),
    cardMix = 1f,
    done = Color(0xFF3F7D55),
    doneSoft = Color(0xFFB9D6C0),
)

val DarkRoutineColors = RoutineColors(
    isDark = true,
    ground = Color(0xFF1F1E1C),
    surface = Color(0xFF2A2927),
    sunken = Color(0xFF242321),
    text = Color(0xFFF0EEE6),
    muted = Color(0xFFA6A39A),
    border = Color(0xFF3A3936),
    action = Color(0xFF8FC5A0),
    onAction = Color(0xFF15231A),
    attention = Color(0xFFD97757),
    attentionSoft = Color(0xFF3D2C25),
    danger = Color(0xFFF2B8B5),
    positive = Color(0xFF8FC5A0),
    chart = Color(0xFF8FC5A0),
    cardMix = 0.84f,
    done = Color(0xFF8FC5A0),
    doneSoft = Color(0xFF3D5A45),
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

/** The design's radii: 16 for panels and cards, 12 for tiles. */
private val RoutineShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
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
