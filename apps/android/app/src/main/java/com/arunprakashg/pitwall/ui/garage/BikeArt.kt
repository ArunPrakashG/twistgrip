package com.arunprakashg.pitwall.ui.garage

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser

/**
 * The Apache in line art (the RTR 310; the RR 310 adds a fairing), from the Garage board: a 360 × 214 drawing, side on, facing right.
 * Colours are the board's own greys; the drawing only ever sits on the night background.
 */
internal object BikeArt {
    const val W = 360f
    const val H = 214f

    private val LINE = Color(0xFF8E929B)
    private val DIM = Color(0xFF4A4E56)
    private val MID = Color(0xFF656971)
    private val DEEP = Color(0xFF3A3D44)
    private val FLOOR = Color(0xFF23252A)
    private val SHADE = Color(0xFF33353B)
    private val FILL_A = Color(0xFF0C0D10)
    private val FILL_B = Color(0xFF0E0F12)
    private val FILL_C = Color(0xFF111317)

    private class Part(val path: Path, val color: Color, val width: Float = 1.3f, val fill: Color? = null, val dash: FloatArray? = null)

    private fun p(d: String) = PathParser().parsePathString(d).toPath()
    private fun circle(cx: Float, cy: Float, r: Float) = Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(cx, cy), r)) }

    /** The fuel tank's outline, in drawing units. The Garage draws it as glass, with the fuel level inside. */
    val tank: Path by lazy { p("M186 68 C 198 54, 226 48, 246 58 L 256 70 L 262 102 L 250 108 L 236 100 C 222 96, 204 92, 190 86 Z") }

    /** The tank's top and bottom, in drawing units: an empty tank fills from [TANK_BOTTOM], a full one to [TANK_TOP]. */
    const val TANK_TOP = 50f
    const val TANK_BOTTOM = 108f

    /** The floor line the wheels stand on. */
    const val FLOOR_Y = 205.5f

    private val parts: List<Part> by lazy {
        listOf(
            Part(p("M8 205.5 L352 205.5"), FLOOR),
            // Wheels: tyre, rim, disc, hub.
            Part(circle(78f, 160f, 45f), LINE),
            Part(circle(78f, 160f, 38.5f), DIM),
            Part(circle(78f, 160f, 18f), MID, dash = floatArrayOf(1.6f, 2.4f)),
            Part(circle(78f, 160f, 5f), LINE),
            Part(circle(284f, 160f, 45f), LINE),
            Part(circle(284f, 160f, 38.5f), DIM),
            Part(circle(284f, 160f, 26f), MID, dash = floatArrayOf(1.6f, 2.4f)),
            Part(circle(284f, 160f, 21f), DEEP),
            Part(circle(284f, 160f, 5f), LINE),
            Part(p("M260.8 153.8 A 24 24 0 0 1 267 143"), LINE, width = 4.5f),
            Part(p("M71.8 176.9 A 18 18 0 0 1 64.2 171.6"), LINE, width = 4f),
            // Swingarm and chain.
            Part(p("M80 145 L176 128 M80 175 L178 140"), DIM, dash = floatArrayOf(2f, 2.2f)),
            Part(p("M162 128 L80 153 M167 140 L82 167 M80 153 C 73 155, 74 166, 82 167"), LINE),
            Part(circle(164f, 134f, 4.5f), LINE),
            // Exhaust, belly pan, engine.
            Part(p("M238 116 C 248 126, 249 146, 240 158 L 230 166"), LINE),
            Part(p("M232 162 L186 167 L183 178 L229 174 Z"), LINE, fill = FILL_A),
            Part(p("M186 167 L183 178"), MID),
            Part(p("M170 112 L200 100 L226 98 L238 112 L232 126 C 240 134, 238 150, 226 156 L 188 158 C 172 158, 164 146, 166 130 Z"), LINE, fill = FILL_A),
            Part(p("M206 106 L232 108 M204 112 L234 115 M204 118 L232 121"), MID),
            Part(circle(194f, 138f, 11f), LINE),
            Part(circle(194f, 138f, 4.5f), MID),
            Part(circle(221f, 142f, 6f), MID),
            Part(circle(176f, 133f, 4f), MID),
            // Frame, seat and tail.
            Part(p("M190 86 L166 128"), LINE),
            Part(p("M186 68 C 172 71, 154 72, 140 70 L 133 64 C 124 61, 112 58, 96 53 L 103 62 C 116 68, 128 74, 146 80 L 188 84"), LINE, fill = FILL_B),
            Part(p("M146 80 L188 84 L182 98 L154 96 Z"), LINE, fill = FILL_A),
            Part(p("M112 66 L100 86"), LINE),
            Part(p("M90 84 L104 86 L102 97 L88 95 Z"), LINE),
            // Tank and shroud.
            Part(tank, LINE, fill = FILL_C),
            Part(p("M246 60 C 242 74, 240 88, 240 100"), MID),
            Part(p("M200 64 C 214 56, 230 55, 242 62"), DIM),
            // Forks, mudguard, bars, mirror, headlamp.
            Part(p("M255.9 80.4 L274.1 124.8 M248.1 83.6 L266.3 128 M272.6 125.4 L286.4 159 M267.8 127.4 L281.6 161"), LINE),
            Part(p("M244.5 85 L258.5 79.2"), LINE),
            Part(p("M254.8 118.2 A 51 51 0 0 1 320.1 123.9"), LINE),
            Part(p("M250 78 L232 68 L225 67 M234 69 L230 49"), LINE),
            Part(p("M220 47 L238 44 L239 48 L221 51 Z"), LINE),
            Part(p("M242 68 L252 62 L257 69 L247 75 Z"), LINE),
            Part(p("M256 70 L276 76 L280 92 L270 102 L258 96 Z"), LINE, fill = FILL_B),
            Part(p("M95 54 L101 60"), SHADE, width = 2f),
            Part(p("M260 79 L275 83"), SHADE, width = 1.6f),
        )
    }

    /** The full fairing of the RR models, drawn over the naked bike's tank and headlamp. Illustrative, not traced from the bike. */
    private val fairing: List<Part> by lazy {
        listOf(
            Part(p("M236 64 C 246 50, 270 52, 284 70 L 294 100 L 276 116 L 256 106 L 244 90 Z"), LINE, fill = FILL_B),
            Part(p("M240 62 L 256 40 L 268 52"), LINE),
            Part(p("M262 78 L 282 84 L 286 98 L 270 104 Z"), MID),
            Part(p("M250 108 C 238 116, 226 124, 214 130"), MID),
        )
    }

    /** Where the fuel callout meets the top of the tank, in drawing units. */
    val FUEL = Offset(226f, 52f)

    /** Draws the bike [width] px wide from [topLeft], with [alpha] for the fade in. Without [withTank], the caller draws the tank. */
    fun DrawScope.drawBike(topLeft: Offset, width: Float, alpha: Float, withFairing: Boolean = false, withTank: Boolean = true) {
        draw(if (withTank) parts else parts.filter { it.path !== tank }, topLeft, width, alpha)
        if (withFairing) drawFairing(topLeft, width, alpha)
    }

    /** The RR's fairing alone, for a caller that draws something between the bike and it. */
    fun DrawScope.drawFairing(topLeft: Offset, width: Float, alpha: Float) = draw(fairing, topLeft, width, alpha)

    private fun DrawScope.draw(list: List<Part>, topLeft: Offset, width: Float, alpha: Float) {
        val s = width / W
        withTransform({ translate(topLeft.x, topLeft.y); scale(s, s, Offset.Zero) }) {
            for (part in list) {
                part.fill?.let { drawPath(part.path, it, alpha = alpha) }
                drawPath(
                    part.path, part.color, alpha = alpha,
                    style = Stroke(part.width, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = part.dash?.let { PathEffect.dashPathEffect(it) }),
                )
            }
        }
    }
}
