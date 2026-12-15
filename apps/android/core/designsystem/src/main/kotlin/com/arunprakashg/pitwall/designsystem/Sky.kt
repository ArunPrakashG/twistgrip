package com.arunprakashg.pitwall.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color

/** When a ride happened, for the tint behind its route. */
enum class DayPart(val word: String) {
    Dawn("Dawn"), Day("Daylight"), Dusk("Dusk"), Night("Night");

    companion object {
        /** By the clock hour, 0 to 23: dawn 5 to 7, daylight 8 to 16, dusk 17 to 19, night otherwise. */
        fun of(hour: Int) = when (hour) { in 5..7 -> Dawn; in 8..16 -> Day; in 17..19 -> Dusk; else -> Night }
    }
}

/**
 * The ride page header's tint: a top and middle colour that fade into the page background. Low in
 * intensity so the route, drawn in the accent, stays the brightest thing in it. Decoration only;
 * it never carries a meaning the rider needs.
 */
object Sky {
    private val night = mapOf(
        DayPart.Dawn to (Color(0xFF1C2333) to Color(0xFF3A2A2E)),
        DayPart.Day to (Color(0xFF16222B) to Color(0xFF121A20)),
        DayPart.Dusk to (Color(0xFF2A1A2E) to Color(0xFF3B2418)),
        DayPart.Night to (Color(0xFF0B1020) to Color(0xFF090C16)),
    )
    private val sunlight = mapOf(
        DayPart.Dawn to (Color(0xFFE6E3F0) to Color(0xFFF3E6DF)),
        DayPart.Day to (Color(0xFFDCEAF0) to Color(0xFFE9F0F2)),
        DayPart.Dusk to (Color(0xFFEFE0EA) to Color(0xFFF4E3D6)),
        DayPart.Night to (Color(0xFFD9DEEC) to Color(0xFFE3E6EF)),
    )

    /** Top, middle and bottom of the gradient; the bottom is the page background. */
    @Composable @ReadOnlyComposable
    fun of(part: DayPart): List<Color> {
        val c = Pitwall.colors
        val (top, mid) = (if (c.isNight) night else sunlight).getValue(part)
        return listOf(top, mid, c.bg0)
    }
}
