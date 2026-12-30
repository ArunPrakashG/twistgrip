package com.arunprakashg.pitwall.ui.insights

import android.content.Context
import com.arunprakashg.pitwall.analytics.EfficiencyScore
import com.arunprakashg.pitwall.analytics.HardBrake
import com.arunprakashg.pitwall.analytics.RiderMetrics
import com.arunprakashg.pitwall.analytics.Stop
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.rides.Recorder
import com.arunprakashg.pitwall.rides.RideCounts
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/**
 * What one ride adds to a month of Insights, worked out from its samples ([InsightMath.sums]). A ride has
 * thousands of samples and rarely changes once it is over, so this is kept and the month is added up from it.
 */
internal class RideSums(
    /** From when to when the bike was ridden, one pair per stretch between stops. */
    val ridden: List<Pair<Long, Long>>,
    /** Seconds of each stop the ride was joined across. */
    val breakS: List<Long>,
    val upshifts: List<Upshift>,
    /** km/h lost with the brake on, on the engine, and to anything else. */
    val brakeLoss: Long,
    val engineLoss: Long,
    val otherLoss: Long,
    /** Time in each of the rev bands. */
    val bandMs: LongArray,
    /** By gear, how many readings gave each km/h per 1,000 rpm, in hundredths. */
    val ratios: Map<Int, Map<Int, Int>>,
    /** Times from closing the throttle to pressing the brake: how many, and their sum. */
    val rollOffs: Int,
    val rollOffMs: Long,
    val hardStops: List<HardBrake>,
    val standstills: List<Stop>,
    /** Moving readings, and those at 90 km/h or more. */
    val moving: Int,
    val fast: Int,
    /** Distance, points off the gauge and stretches by 10 km/h band. */
    val econ: Map<Int, Econ>,
    /** The rider scores of each stretch between stops. */
    val rider: List<Scored>,
    /** What the ride adds to [InsightFigures]. */
    val figures: FigureSums,
) {
    class Upshift(val gear: Int, val speedKmh: Int, val rpm: Int)
    class Econ(val km: Double, val points: Int, val stretches: Int)

    /** One stretch's scores, with its eco share against each of [com.arunprakashg.pitwall.analytics.Eco.SWEETS], since the best speed moves as the rider's own economy fills in. */
    class Scored(val metrics: RiderMetrics, val eco: List<Int?>)

    fun write(out: DataOutputStream) = with(out) {
        fun <T> each(xs: Collection<T>, one: (T) -> Unit) { writeInt(xs.size); xs.forEach(one) }
        fun score(v: Int?) = writeInt(v ?: NONE)
        each(ridden) { (a, b) -> writeLong(a); writeLong(b) }
        each(breakS) { writeLong(it) }
        each(upshifts) { writeInt(it.gear); writeInt(it.speedKmh); writeInt(it.rpm) }
        writeLong(brakeLoss); writeLong(engineLoss); writeLong(otherLoss)
        each(bandMs.asList()) { writeLong(it) }
        each(ratios.entries) { (gear, counts) -> writeInt(gear); each(counts.entries) { (r, n) -> writeInt(r); writeInt(n) } }
        writeInt(rollOffs); writeLong(rollOffMs)
        each(hardStops) { writeLong(it.atMs); writeInt(it.fromKmh); writeInt(it.toKmh); writeDouble(it.peakG); writeInt(it.seconds); writeBoolean(it.braked); writeInt(it.distanceM) }
        each(standstills) { writeLong(it.atMs); writeInt(it.fromKmh); writeDouble(it.seconds); writeDouble(it.distanceM); writeDouble(it.avgG); writeDouble(it.peakG); writeDouble(it.jerkG ?: Double.NaN) }
        writeInt(moving); writeInt(fast)
        each(econ.entries) { (band, e) -> writeInt(band); writeDouble(e.km); writeInt(e.points); writeInt(e.stretches) }
        each(rider) { s ->
            val m = s.metrics
            writeInt(m.movingS)
            for (v in listOf(m.smooth, m.throttle, m.anticipation, m.steady, m.gearFit, m.eco, m.stopSmooth, m.grip)) score(v)
            writeInt(m.hardBrakes); writeDouble(m.km)
            each(s.eco) { score(it) }
        }
        figures.write(this)
    }

    companion object {
        private const val NONE = Int.MIN_VALUE

        fun read(from: DataInputStream): RideSums = with(from) {
            fun <T> each(one: () -> T): List<T> = List(readInt()) { one() }
            fun score() = readInt().takeIf { it != NONE }
            RideSums(
                ridden = each { readLong() to readLong() },
                breakS = each { readLong() },
                upshifts = each { Upshift(readInt(), readInt(), readInt()) },
                brakeLoss = readLong(), engineLoss = readLong(), otherLoss = readLong(),
                bandMs = each { readLong() }.toLongArray(),
                ratios = each { readInt() to each { readInt() to readInt() }.toMap() }.toMap(),
                rollOffs = readInt(), rollOffMs = readLong(),
                hardStops = each { HardBrake(readLong(), readInt(), readInt(), readDouble(), readInt(), readBoolean(), readInt()) },
                standstills = each { Stop(readLong(), readInt(), readDouble(), readDouble(), readDouble(), readDouble(), readDouble().takeIf { !it.isNaN() }) },
                moving = readInt(), fast = readInt(),
                econ = each { readInt() to Econ(readDouble(), readInt(), readInt()) }.toMap(),
                rider = each {
                    Scored(RiderMetrics(readInt(), score(), score(), score(), score(), score(), score(), score(), score(), readInt(), readDouble()), each { score() })
                },
                figures = FigureSums.read(from),
            )
        }
    }
}

/**
 * Each ride's [RideSums], one small file a ride, so opening Insights reads samples only for rides it hasn't
 * seen. They stay on this phone and out of its backup: anything missing is worked out again.
 */
internal object RideSumsStore {
    /** Bump when [InsightMath.sums] or what it calls ([FigureSums] too) changes, so kept sums are worked out again. The rider's scores have [EfficiencyScore.FORMULA] and [RiderMetrics.VERSION]. */
    private const val VERSION = 4
    private const val PART = ".part"

    private fun dir(context: Context) = File(context.noBackupFilesDir, "insights")

    /** Changes when the ride does: joined, split, moved to another model, or its samples arrive. */
    private fun stamp(r: Ride) = "$VERSION:${EfficiencyScore.FORMULA}:${RiderMetrics.VERSION}:${r.startMs}:${r.endMs}:${r.samplesRev}:${r.distanceKm}:${r.modelId}"

    /** The sums of [rides], by ride. A ride without samples has none. */
    suspend fun of(context: Context, rides: List<Ride>): Map<Long, RideSums> {
        val dao = PitwallDb.get(context).rides()
        val dir = dir(context).apply { mkdirs() }
        val out = LinkedHashMap<Long, RideSums>()
        for (r in rides) {
            val file = File(dir, "${r.id}")
            val kept = read(file, stamp(r))
            out[r.id] = kept ?: InsightMath.sums(
                r, dao.samples(r.id).ifEmpty { null } ?: continue,
                r.framesFile?.let { RideCounts.of(File(Recorder.ridesDir(context), it), r.modelId) }?.shifts,
            ).also { write(file, stamp(r), it) }
        }
        return out
    }

    /** Forgets every ride but [ids]. */
    fun keepOnly(context: Context, ids: Set<Long>) {
        dir(context).listFiles()?.forEach { if (it.name.removeSuffix(PART).toLongOrNull() !in ids) it.delete() }
    }

    fun clear(context: Context) { dir(context).deleteRecursively(); RoadStore.clear(context) }

    /** A ride was deleted: what was worked out from it goes too, with the roads it was on. */
    fun rideDeleted(context: Context, id: Long) { File(dir(context), "$id").delete(); RoadStore.clear(context) }

    private fun read(file: File, stamp: String): RideSums? = runCatching {
        if (!file.exists()) return null
        DataInputStream(file.inputStream().buffered()).use { if (it.readUTF() == stamp) RideSums.read(it) else null }
    }.getOrNull()

    /** Written beside and moved into place, so a phone that stops halfway leaves no half file. */
    private fun write(file: File, stamp: String, sums: RideSums) {
        runCatching {
            val part = File(file.path + PART)
            DataOutputStream(part.outputStream().buffered()).use { it.writeUTF(stamp); sums.write(it) }
            part.renameTo(file)
        }
    }
}
