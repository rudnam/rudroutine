package com.rudnam.routine.feature.today

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.LocalTime

/**
 * The sky at a routine's start time: the colours of its panel on Today, as on the website
 * (.sky in web/src/styles.css) and the home screen widgets. [top] to [bottom] is the gradient,
 * light and dark; [label] tints the small "From 6:00"; [sunTop] is how high the sun sits.
 */
internal enum class Sky(
    val light: List<Color>,
    val dark: List<Color>,
    val label: Color,
    val labelDark: Color,
    val sun: Color,
    val sunTop: Dp,
    /** The warm light that spreads over the sky when the routine is done. */
    val glow: Color,
) {
    DAWN(
        listOf(Color(0xFFF5BFA8), Color(0xFFF9D9C3), Color(0xFFFCEBDD)), listOf(Color(0xFF6B4148), Color(0xFF4A3340)),
        Color(0xFF7A4E45), Color(0xFFE6B8AD), Color(0xFFFFE7B0), 54.dp, Color(0xFFFFD9A0),
    ),
    DAY(
        listOf(Color(0xFFA9D2EE), Color(0xFFCFE6F6), Color(0xFFE8F3FB)), listOf(Color(0xFF2B5580), Color(0xFF1D3554)),
        Color(0xFF34566E), Color(0xFFA7CBE6), Color(0xFFFFF6D6), 16.dp, Color(0xFFFFF3C4),
    ),
    DUSK(
        listOf(Color(0xFFBBA6E0), Color(0xFFE2B9D3), Color(0xFFF4D3CF)), listOf(Color(0xFF4A3768), Color(0xFF3A2D55)),
        Color(0xFF5D4672), Color(0xFFD0B8E8), Color(0xFFFFD1B0), 66.dp, Color(0xFFFFC9A8),
    ),
    NIGHT(
        listOf(Color(0xFF252A5C), Color(0xFF343B7A), Color(0xFF414889)), listOf(Color(0xFF12153A), Color(0xFF1E2352)),
        Color(0xFFAEB5E8), Color(0xFFAEB5E8), Color(0xFFF1EED8), 22.dp, Color(0x80AAB4FF),
    ),
    ;

    /** Night skies are dark in either theme, and every sky is in the dark theme. */
    fun inkIsLight(dark: Boolean) = dark || this == NIGHT

    companion object {
        fun at(time: LocalTime): Sky = when (time.hour) {
            in 4..9 -> DAWN
            in 10..15 -> DAY
            in 16..19 -> DUSK
            else -> NIGHT
        }
    }
}
