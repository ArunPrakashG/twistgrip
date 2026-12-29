package com.arunprakashg.pitwall.ui.garage

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser

/**
 * The bike (the RTR 310; the RR 310 adds a fairing): a 360 × 214 drawing, side on, facing right, built up from flat
 * panels, far side first (see [BikeArtData]). Colours are the Garage board's greys and the rider's accent; the drawing
 * only ever sits on the night background.
 */
internal object BikeArt {
    const val W = 360f
    const val H = 214f

    /** The floor line, in drawing units: where both tyres touch. */
    const val FLOOR_Y = BikeArtData.FLOOR

    /** The wheels, in drawing units: their hubs, and the back tyre's outer edge. The front one ends as far from the other side. */
    const val REAR_X = 75.5f
    const val FRONT_X = 286.5f
    const val REAR_LEFT = 29.7f

    private val FLOOR = Color(0xFF23252A)

    /** Fill and edge for each tone in [BikeArtData.TONES]; the accent ones, null here, take the rider's colour. */
    private val TONES = arrayOf(
        Color(0xFF0A0A0C) to Color(0xFF3A3B41),
        Color(0xFF17181B) to Color(0xFF6A6D76),
        Color(0xFF26272C) to Color(0xFF85888F),
        Color(0xFF3B3D44) to Color(0xFF9A9DA6),
        Color(0xFF73767F) to Color(0xFFC9CCD3),
        Color(0xFFD4D6DB) to Color.White,
        Color(0xFF1B1C20) to Color(0xFF7E818A),
        null to Color(0xFF8B8E98),
        null to null,
        null to null,
        Color(0xFF565A62) to Color(0xFF9A9DA6),   // the tail light stays grey: red means a warning
        Color(0xFFF2F4FF) to Color.White,
    )
    private const val ACCENT_LINE = 8
    private const val ACCENT_PART = 9

    private val EDGE = Stroke(0.4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    private val STRIPE = Stroke(1.3f, cap = StrokeCap.Round, join = StrokeJoin.Round)

    // Holes stay open: spokes, frame.
    private fun shape(d: String) = PathParser().parsePathString(d).toPath().apply { fillType = PathFillType.EvenOdd }

    private val parts: List<Path> by lazy { BikeArtData.PARTS.map(::shape) }

    /** The full fairing of the RR models, drawn over the naked bike. An impression of it, not drawn from the bike. */
    private val fairing: List<Path> by lazy { BikeArtData.FAIRING.map(::shape) }

    /** The fuel tank's outline, in drawing units. The Garage draws it as glass, with the fuel level inside. */
    val tank: Path get() = parts[BikeArtData.TANK_INDEX]

    /**
     * The fuel scale, in drawing units: an empty tank sits at [TANK_BOTTOM], a full one at [TANK_TOP]. The bottom is where
     * the covers start to hide the tank, so even a low tank shows its fuel. [TANK_LEFT] and [TANK_RIGHT] bound it.
     */
    const val TANK_TOP = BikeArtData.TANK_TOP
    const val TANK_BOTTOM = BikeArtData.TANK_BOTTOM
    const val TANK_LEFT = BikeArtData.TANK_LEFT
    const val TANK_RIGHT = BikeArtData.TANK_RIGHT

    /** Where the fuel callout leaves the top of the tank, in drawing units. */
    val FUEL = Offset(BikeArtData.FUEL_X, BikeArtData.FUEL_Y)

    /** Draws the bike [width] px wide from [topLeft], its details in [accent]. To fade it, fade the layer it is drawn on: its parts overlap. */
    fun DrawScope.drawBike(topLeft: Offset, width: Float, accent: Color, withFairing: Boolean = false) {
        drawBikeAround(topLeft, width, accent, tank = null)
        if (withFairing) drawFairing(topLeft, width, accent)
    }

    /**
     * Draws the bike like [drawBike], with [tank] drawn in the tank's place: after the parts behind it and before the
     * ones in front (its covers). [tank] runs in drawing units. Its edge is left to [tank].
     */
    fun DrawScope.drawBikeAround(topLeft: Offset, width: Float, accent: Color, tank: (DrawScope.() -> Unit)?) {
        val s = width / W
        withTransform({ translate(topLeft.x, topLeft.y); scale(s, s, Offset.Zero) }) {
            drawLine(FLOOR, Offset(8f, FLOOR_Y), Offset(W - 8f, FLOOR_Y), 1.3f, StrokeCap.Round)
            parts.forEachIndexed { i, part ->
                if (i == BikeArtData.TANK_INDEX && tank != null) tank() else draw(part, BikeArtData.TONES[i], accent)
            }
        }
    }

    private val scooter: List<Pair<Int, Path>> by lazy { ScooterArtData.PARTS.map { (tone, d) -> tone to shape(d) } }

    /** Draws a scooter in the bike's place, for the models that are one. */
    fun DrawScope.drawScooter(topLeft: Offset, width: Float, accent: Color) {
        val s = width / W
        withTransform({ translate(topLeft.x, topLeft.y); scale(s, s, Offset.Zero) }) {
            drawLine(FLOOR, Offset(8f, FLOOR_Y), Offset(W - 8f, FLOOR_Y), 1.3f, StrokeCap.Round)
            scooter.forEach { (tone, part) -> draw(part, tone, accent) }
        }
    }

    /** The RR's fairing alone, for a caller that draws something between the bike and it. */
    fun DrawScope.drawFairing(topLeft: Offset, width: Float, accent: Color) {
        val s = width / W
        withTransform({ translate(topLeft.x, topLeft.y); scale(s, s, Offset.Zero) }) {
            fairing.forEachIndexed { i, part -> draw(part, BikeArtData.FAIRING_TONES[i], accent) }
        }
    }

    private fun DrawScope.draw(part: Path, tone: Int, accent: Color) {
        val (fill, edge) = TONES[tone]
        val inFill = if (tone == ACCENT_PART) accent else fill
        if (inFill != null) drawPath(part, inFill)
        drawPath(part, edge ?: accent, style = if (tone == ACCENT_LINE) STRIPE else EDGE)
    }
}
