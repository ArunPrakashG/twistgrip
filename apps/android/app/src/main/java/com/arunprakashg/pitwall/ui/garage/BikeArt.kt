package com.arunprakashg.pitwall.ui.garage

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser

/**
 * The Apache in line art (the RTR 310; the RR 310 adds a fairing): a 360 × 214 drawing, side on, facing right, traced from
 * the bike model's side view (see [BikeArtData]). Each part is a dark shape with a thin edge, drawn far side first, and
 * the whole bike's outer edge goes on top. Colours are the Garage board's greys; the drawing only ever sits on the
 * night background.
 */
internal object BikeArt {
    const val W = 360f
    const val H = 214f

    /** The floor line, in drawing units: where both tyres touch. */
    const val FLOOR_Y = 205.5f

    private val LINE = Color(0xFF8E929B)
    private val FLOOR = Color(0xFF23252A)
    private val MID = Color(0xFF656971)
    private val FILL_B = Color(0xFF0E0F12)

    /** Fill, edge and edge width for each tone in [BikeArtData.TONES]: the far side darkest, the tank as bright as the outline. */
    private val TONES = arrayOf(
        Triple(Color(0xFF0B0C0F), Color(0xFF2C2F35), 0.6f),
        Triple(Color(0xFF0E0F12), Color(0xFF43464D), 0.7f),
        Triple(Color(0xFF111317), Color(0xFF565A62), 0.75f),
        Triple(Color(0xFF111317), LINE, 1.3f),
    )

    private class Part(val path: Path, val color: Color, val width: Float = 1.3f, val fill: Color? = null, val dash: FloatArray? = null)

    private fun p(d: String) = PathParser().parsePathString(d).toPath()
    private fun shape(d: String) = p(d).apply { fillType = PathFillType.EvenOdd }   // holes stay open: spokes, frame

    /** The fuel tank's outline, in drawing units. The Garage draws it as glass, with the fuel level inside. */
    val tank: Path by lazy { shape(BikeArtData.TANK) }

    /**
     * The fuel scale, in drawing units: an empty tank sits at [TANK_BOTTOM], a full one at [TANK_TOP]. The bottom is where
     * the shroud wing starts to hide the tank, so even a low tank shows its fuel. [TANK_LEFT] and [TANK_RIGHT] bound it.
     */
    const val TANK_TOP = BikeArtData.TANK_TOP
    const val TANK_BOTTOM = BikeArtData.TANK_BOTTOM
    const val TANK_LEFT = BikeArtData.TANK_LEFT
    const val TANK_RIGHT = BikeArtData.TANK_RIGHT

    private val floor: Part by lazy { Part(p("M8 $FLOOR_Y L352 $FLOOR_Y"), FLOOR) }

    private val parts: List<Part> by lazy {
        BikeArtData.PARTS.mapIndexed { i, d ->
            val (fill, edge, width) = TONES[BikeArtData.TONES[i]]
            Part(if (i == BikeArtData.TANK_INDEX) tank else shape(d), edge, width, fill)
        }
    }

    private val outline: List<Part> by lazy { BikeArtData.OUTLINE.map { Part(p(it), LINE) } }

    /**
     * The full fairing of the RR models, drawn over the naked bike: nose, screen and the side panel down to the belly
     * pan. Illustrative, not traced from the bike.
     */
    private val fairing: List<Part> by lazy {
        val dim = Color(0xFF43464D)
        listOf(
            Part(p("M302 104 C 296 92, 284 80, 270 70 L 254 59 L 242 62 L 237 73 C 233 87, 229 99, 223 110 L 208 128 L 202 150 C 201 161, 204 171, 210 177 L 231 177 C 239 169, 245 157, 251 145 C 257 133, 264 125, 274 120 C 284 115, 296 111, 302 104 Z"), LINE, 1.2f, fill = FILL_B),
            Part(p("M270 70 C 265 58, 258 48, 250 42 L 244 44 L 254 59"), MID, 1.2f, fill = Color(0xFF0B0C0F)),
            Part(p("M298 104 L 279 92 L 273 93 L 292 107 Z"), MID, 1.2f),
            Part(p("M239 75 C 252 86, 270 96, 296 105 M210 160 L 237 160"), dim, 1.2f),
            Part(p("M264 104 C 254 115, 246 127, 240 143 M254 104 C 245 114, 238 126, 233 140"), Color(0xFF565A62), 1.2f),
        )
    }

    /** Where the fuel callout meets the top of the tank, in drawing units. */
    val FUEL = Offset(BikeArtData.FUEL_X, BikeArtData.FUEL_Y)

    /** Draws the bike [width] px wide from [topLeft], with [alpha] for the fade in. */
    fun DrawScope.drawBike(topLeft: Offset, width: Float, alpha: Float, withFairing: Boolean = false) {
        drawBikeAround(topLeft, width, alpha, tank = null)
        if (withFairing) drawFairing(topLeft, width, alpha)
    }

    /**
     * Draws the bike like [drawBike], with [tank] drawn in the tank's place: after the parts behind it and before the
     * ones in front (the shroud wing, the forks, the bars). [tank] runs in drawing units. Its edge is left to [tank].
     */
    fun DrawScope.drawBikeAround(topLeft: Offset, width: Float, alpha: Float, tank: (DrawScope.() -> Unit)?) {
        val s = width / W
        withTransform({ translate(topLeft.x, topLeft.y); scale(s, s, Offset.Zero) }) {
            draw(floor, alpha)
            parts.forEachIndexed { i, part ->
                if (i == BikeArtData.TANK_INDEX && tank != null) tank() else draw(part, alpha)
            }
            outline.forEach { draw(it, alpha) }
        }
    }

    /** The RR's fairing alone, for a caller that draws something between the bike and it. */
    fun DrawScope.drawFairing(topLeft: Offset, width: Float, alpha: Float) {
        val s = width / W
        withTransform({ translate(topLeft.x, topLeft.y); scale(s, s, Offset.Zero) }) { fairing.forEach { draw(it, alpha) } }
    }

    private fun DrawScope.draw(part: Part, alpha: Float) {
        part.fill?.let { drawPath(part.path, it, alpha = alpha) }
        drawPath(
            part.path, part.color, alpha = alpha,
            style = Stroke(part.width, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = part.dash?.let { PathEffect.dashPathEffect(it) }),
        )
    }
}
