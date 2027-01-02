package com.arunprakashg.pitwall.bike3d

import androidx.compose.runtime.mutableIntStateOf
import com.arunprakashg.pitwall.data.Settings
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A paint on offer. The names and shades are the app's own, not a maker's. */
class Paint(val name: String, val rgb: Int)

val INK = 0x17191C
private const val PEARL = 0xECEAE3
private const val STEEL = 0x5A6069
private const val MIST = 0xA3ABB2
private const val CHILLI = 0xC5161D
private const val TURMERIC = 0xE6B012

val PAINTS = listOf(
    Paint("Volt", 0xD0FA40), Paint("Chilli", CHILLI), Paint("Laterite", 0xB24A26), Paint("Saffron", 0xEF8518),
    Paint("Turmeric", TURMERIC), Paint("Banana leaf", 0x2F7F4F), Paint("Backwater", 0x0F6F6C), Paint("Lagoon", 0x1D62C9),
    Paint("Monsoon", 0x42708F), Paint("Indigo", 0x2B2E88), Paint("Jamun", 0x5C2A6C), Paint("Lotus", 0xD8648E),
    Paint("Pearl", PEARL), Paint("Ghat mist", MIST), Paint("Steel", STEEL), Paint("Ink", INK),
)

/**
 * A part the rider can paint. [zone] is its number in the shader and [materials] the model's names for it;
 * [yaw] and [pitch] are where the camera goes to show it. [painted] parts take the finish and the stripes.
 */
enum class BikePart(val label: String, val zone: Int, val materials: List<String>, val yaw: Float, val pitch: Float) {
    Tank("Tank", 1, listOf("body_tank_red"), .35f, .20f),
    TankFront("Tank front", 2, listOf("body_tank"), .75f, .30f),
    Headlamp("Headlamp", 3, listOf("cheek"), 1.05f, .12f),
    Mudguard("Mudguard", 4, listOf("fender"), .85f, .08f),
    Frame("Frame", 5, listOf("frame", "subframe"), .12f, .05f),
    Wheels("Wheels", 6, listOf("rim"), .35f, .05f),
    Forks("Forks", 7, listOf("gold"), .95f, .08f),
    Accents("Accents", 8, listOf("accent", "spring", "red"), .40f, .05f);

    val painted get() = zone <= 4

    companion object { fun ofZone(zone: Int) = entries.firstOrNull { it.zone == zone } }
}

enum class Finish(val label: String, val rough: Float) { Gloss("Gloss", .16f), Satin("Satin", .40f), Matt("Matt", .68f) }

enum class Stripe(val label: String) { None("None"), Centre("Centre"), Twin("Twin"), Offset("Offset") }

enum class Decal(val label: String) {
    None("None"), Number("Number"), Name("Name"), Slashes("Slashes"), Peaks("Peaks"), Contours("Contours"), Route("Route")
}

enum class PictureSpot(val label: String) { Sticker("Sticker on tank"), Whole("Whole tank"), Tail("On tail") }

/**
 * The rider's own picture on the bike. [file] is the copy shown and [raw] the one before its background was cut
 * out. [x] and [y] are the middle of it on the part's flat side, as shares of its width and height, seen from the right.
 */
data class Picture(
    val file: String,
    val raw: String = file,
    val spot: PictureSpot = PictureSpot.Sticker,
    val x: Float = .40f,
    val y: Float = .52f,
    val size: Float = .62f,
    val turn: Float = 0f,
) {
    val cut get() = file != raw
    val sizes get() = if (spot == PictureSpot.Whole) 1f..3f else .2f..1.6f

    /** Moved to another part of the bike, in the middle of it. */
    fun at(spot: PictureSpot) = when (spot) {
        PictureSpot.Whole -> copy(spot = spot, x = .5f, y = .5f, size = 1f)
        PictureSpot.Tail -> copy(spot = spot, x = .24f, y = .22f, size = .42f)
        PictureSpot.Sticker -> copy(spot = spot, x = .40f, y = .48f, size = .62f)
    }
}

/** How one bike is painted. Colours are 0xRRGGBB. */
data class BikeLook(
    /** The ready-made look this is, null once the rider has changed anything. */
    val name: String?,
    val paint: Map<BikePart, Int>,
    val finish: Finish = Finish.Gloss,
    val stripe: Stripe = Stripe.None,
    val stripeRgb: Int = PEARL,
    val decal: Decal = Decal.None,
    val decalRgb: Int = PEARL,
    val number: String = "27",
    val words: String = "",
    /** The tank drawn as glass on the Garage, with the fuel in it, in place of its paint and decals. */
    val glass: Boolean = true,
    val picture: Picture? = null,
) {
    fun of(part: BikePart) = paint.getValue(part)

    /** Everything the decal texture is drawn from, so that it is only drawn again when one of them changes. */
    internal val markings: Any get() = listOf(decal, decalRgb, number, words, picture)
    internal val marked get() = picture != null || decal != Decal.None

    fun json(): String = JSONObject().apply {
        put("v", 1)
        name?.let { put("name", it) }
        put("paint", JSONObject().apply { paint.forEach { (p, rgb) -> put(p.name, hex(rgb)) } })
        put("finish", finish.name)
        put("stripe", stripe.name).put("stripeRgb", hex(stripeRgb))
        put("decal", decal.name).put("decalRgb", hex(decalRgb))
        put("number", number).put("words", words).put("glass", glass)
        picture?.let { p ->
            put(
                "picture",
                JSONObject().put("file", p.file).put("raw", p.raw).put("spot", p.spot.name)
                    .put("x", p.x.toDouble()).put("y", p.y.toDouble()).put("size", p.size.toDouble()).put("turn", p.turn.toDouble()),
            )
        }
    }.toString()

    companion object {
        const val MAX_WORDS = 12
        const val MAX_NUMBER = 3

        private fun look(
            name: String, tank: Int, front: Int, lamp: Int, guard: Int, frame: Int, wheels: Int, forks: Int, accents: Int,
        ) = BikeLook(
            name,
            mapOf(
                BikePart.Tank to tank, BikePart.TankFront to front, BikePart.Headlamp to lamp, BikePart.Mudguard to guard,
                BikePart.Frame to frame, BikePart.Wheels to wheels, BikePart.Forks to forks, BikePart.Accents to accents,
            ),
        )

        /** The looks to start from. The first is what a bike has until the rider picks another. */
        val READY = listOf(
            look("Night Circuit", STEEL, INK, STEEL, STEEL, MIST, INK, MIST, 0xD0FA40).copy(finish = Finish.Satin),
            look("Chilli", CHILLI, INK, CHILLI, CHILLI, PEARL, INK, TURMERIC, CHILLI).copy(glass = false, decal = Decal.Slashes, decalRgb = INK),
            look("Laterite", 0xB24A26, PEARL, 0xB24A26, PEARL, INK, STEEL, INK, 0xB24A26).copy(glass = false, finish = Finish.Satin, decal = Decal.Peaks),
            look("Monsoon", 0x42708F, 0x42708F, 0x42708F, 0x42708F, STEEL, INK, MIST, 0xEF8518).copy(glass = false, finish = Finish.Matt, decal = Decal.Contours, decalRgb = MIST),
            look("Backwater", 0x0F6F6C, 0x0F6F6C, 0x0F6F6C, 0x0F6F6C, PEARL, TURMERIC, TURMERIC, TURMERIC).copy(glass = false, stripe = Stripe.Twin),
            look("Race day", PEARL, 0x1D62C9, 0x1D62C9, PEARL, INK, 0x1D62C9, INK, CHILLI).copy(glass = false, decal = Decal.Number, decalRgb = INK, stripe = Stripe.Offset, stripeRgb = CHILLI),
        )
        val DEFAULT = READY.first()

        /** What [json] wrote, or null when it can't be read. Anything missing or unknown in it takes the default's place. */
        fun parse(text: String?): BikeLook? = text?.let { t ->
            runCatching {
                val j = JSONObject(t)
                val paint = j.optJSONObject("paint")
                BikeLook(
                    name = j.optString("name").ifEmpty { null },
                    paint = BikePart.entries.associateWith { p -> rgb(paint?.optString(p.name)) ?: DEFAULT.of(p) },
                    finish = pick(j, "finish", DEFAULT.finish),
                    stripe = pick(j, "stripe", Stripe.None),
                    stripeRgb = rgb(j.optString("stripeRgb")) ?: PEARL,
                    decal = pick(j, "decal", Decal.None),
                    decalRgb = rgb(j.optString("decalRgb")) ?: PEARL,
                    number = j.optString("number", "27").filter(Char::isDigit).take(MAX_NUMBER),
                    words = j.optString("words").take(MAX_WORDS),
                    glass = j.optBoolean("glass", true),
                    picture = j.optJSONObject("picture")?.let { p ->
                        val file = p.getString("file")
                        Picture(
                            file, p.optString("raw", file), pick(p, "spot", PictureSpot.Sticker),
                            p.optDouble("x", .4).toFloat(), p.optDouble("y", .5).toFloat(), p.optDouble("size", .6).toFloat(), p.optDouble("turn", .0).toFloat(),
                        )
                    },
                )
            }.getOrNull()
        }

        private inline fun <reified E : Enum<E>> pick(j: JSONObject, key: String, usual: E): E =
            enumValues<E>().firstOrNull { it.name == j.optString(key) } ?: usual

        private fun hex(rgb: Int) = "#%06X".format(rgb and 0xFFFFFF)
        private fun rgb(hex: String?): Int? = hex?.takeIf { it.length == 7 && it[0] == '#' }?.drop(1)?.toIntOrNull(16)
    }
}

/** The colour sliders' shade: a hue at one strength, from nearly black to nearly white. */
fun shade(hue: Float, light: Float): Int {
    val a = .62f * min(light, 1 - light)
    fun f(n: Int): Int {
        val k = (n + hue / 30f) % 12f
        return (255 * (light - a * max(-1f, minOf(k - 3, 9 - k, 1f)))).roundToInt().coerceIn(0, 255)
    }
    return (f(0) shl 16) or (f(8) shl 8) or f(4)
}

/** The hue (0 to 360) and lightness (0 to 1) nearest to [rgb], to put the sliders where a colour is. */
fun hueAndLight(rgb: Int): Pair<Float, Float> {
    val r = (rgb shr 16 and 255) / 255f
    val g = (rgb shr 8 and 255) / 255f
    val b = (rgb and 255) / 255f
    val hi = maxOf(r, g, b)
    val lo = minOf(r, g, b)
    val d = hi - lo
    val hue = when {
        d < .001f -> 200f
        hi == r -> 60 * ((g - b) / d)
        hi == g -> 60 * ((b - r) / d + 2)
        else -> 60 * ((r - g) / d + 4)
    }
    return ((hue + 360) % 360) to (hi + lo) / 2
}

/**
 * Each bike's look, kept with its other settings, and the rider's pictures, which stay in the app's own storage on
 * this phone: Android's backup takes only what `res/xml/data_extraction_rules.xml` lists, and they aren't in it.
 */
object BikeLooks {
    private const val DIR = "looks"
    /** Goes up on every save, for screens to read the look again. */
    val changes = mutableIntStateOf(0)

    /** The active bike's look. A picture that is no longer there (a phone restored from a backup) is left out. */
    fun active(context: Context): BikeLook = of(context, Settings(context).bikeId)

    /** The look of bike [id], for what is shared about one that isn't active. */
    fun of(context: Context, id: Long): BikeLook {
        val look = BikeLook.parse(Settings(context).bikeLookOf(id)) ?: return BikeLook.DEFAULT
        val p = look.picture ?: return look
        return when {
            file(context, p.file).exists() -> if (file(context, p.raw).exists()) look else look.copy(picture = p.copy(raw = p.file))
            else -> look.copy(picture = null)
        }
    }

    fun save(context: Context, look: BikeLook) {
        Settings(context).bikeLook = look.json()
        changes.intValue++
        sweep(context)
    }

    fun dir(context: Context) = File(context.filesDir, DIR)
    fun file(context: Context, name: String) = File(dir(context), File(name).name)

    private val sweeper = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Deletes the pictures no bike's look uses: replaced, removed, or picked and never saved. */
    fun sweep(context: Context) = sweeper.launch {
        val used = Settings(context).everyBikeLook().mapNotNull { BikeLook.parse(it)?.picture }.flatMapTo(HashSet()) { listOf(it.file, it.raw) }
        dir(context).listFiles()?.filter { it.name !in used }?.forEach { it.delete() }
    }

    /** For the flow tests: as a fresh install. */
    fun clear(context: Context) { dir(context).deleteRecursively(); changes.intValue++ }
}

/** Whether two colours are the same to look at, as the sliders round theirs. */
internal fun near(a: Int, b: Int) = (0..16 step 8).all { abs((a shr it and 255) - (b shr it and 255)) <= 2 }
