package com.arunprakashg.pitwall.rides

import android.content.Context
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideDao
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.protocol.FrameFile
import java.io.File

/** Joins rides that a stop split in two: the same journey with a break for fuel or tea in the middle. */
object RideJoin {
    private const val TAG = "RideJoin"
    /** The longest stop a ride could have been joined across, and so split at. */
    private const val SPLIT_GAP_MS = 3 * 3_600_000L

    /**
     * Frames of [first] followed by frames of [second], written to [first]'s file. The second file's
     * header start time is absolute, so each frame keeps its own wall-clock time across the gap.
     */
    fun joinFrames(dir: File, first: Ride, second: Ride) {
        val name = first.framesFile ?: run { second.framesFile?.let { File(dir, it).delete() }; return }
        val a = FrameFile.read(File(dir, name))
        val b = second.framesFile?.let { FrameFile.read(File(dir, it)) }
        val tmp = File(dir, "$name.join")
        FrameFile.Writer(tmp, a.first).use { w ->
            a.second.forEach { w.write(a.first + it.atMs, it.bytes) }
            b?.let { (start, frames) -> frames.forEach { w.write(start + it.atMs, it.bytes) } }
        }
        tmp.renameTo(File(dir, name))
        second.framesFile?.let { File(dir, it).delete() }
    }

    /** Folds [second] into [first] and returns the joined ride. */
    suspend fun join(app: Context, first: Ride, second: Ride): Ride {
        val db = PitwallDb.get(app)
        val dao = db.rides()
        val garage = db.garage()
        joinFrames(Recorder.ridesDir(app), first, second)
        dao.moveSamples(second.id, first.id)
        garage.deleteSpotsOfRide(first.id)   // the bike did not stay at the stop
        garage.moveSpots(second.id, first.id)
        garage.moveAlerts(second.id, first.id)
        dao.delete(second.id)
        val merged = RideMath.summarise(
            first.copy(endMs = null, upshifts = first.upshifts + second.upshifts, clutchlessUpshifts = first.clutchlessUpshifts + second.clutchlessUpshifts),
            dao.samples(first.id),
        ).copy(
            // Counted off every frame, so the two rides know them better than their samples do.
            endMs = second.endMs, maxSpeedKmh = maxOf(first.maxSpeedKmh, second.maxSpeedKmh), maxRpm = maxOf(first.maxRpm, second.maxRpm),
            brakeCount = first.brakeCount + second.brakeCount,
        )
        dao.update(merged)
        return merged
    }

    /**
     * Undoes a join: from [atMs], a time inside one of [ride]'s stops, the rest becomes a ride of its
     * own, with its frames, parking spot and alerts. Returns the new ride, or null when [atMs] leaves
     * nothing on one side.
     */
    suspend fun split(app: Context, ride: Ride, atMs: Long): Ride? {
        val db = PitwallDb.get(app)
        val dao = db.rides()
        val garage = db.garage()
        val samples = dao.samples(ride.id)
        val before = samples.filter { it.tMs < atMs }
        val after = samples.filter { it.tMs >= atMs }
        if (before.isEmpty() || after.isEmpty()) return null
        val id = dao.insert(Ride(origin = ride.origin, startMs = after.first().tMs, endMs = ride.endMs ?: after.last().tMs, modelId = ride.modelId, bikeId = ride.bikeId))
        dao.moveSamplesFrom(ride.id, id, atMs)
        garage.moveSpotsFrom(ride.id, id, atMs)
        garage.moveAlertsFrom(ride.id, id, atMs)
        val dir = Recorder.ridesDir(app)
        val secondFrames = ride.framesFile?.let { splitFrames(dir, it, "$id.pwf", atMs) }
        val created = dao.get(id) ?: return null
        val (one, two) = shareCounts(
            ride,
            RideMath.summarise(ride.copy(endMs = null), before), before, ride.framesFile?.let { RideCounts.of(File(dir, it), ride.modelId) },
            RideMath.summarise(created.copy(endMs = null), after), after, secondFrames?.let { RideCounts.of(File(dir, it), ride.modelId) },
        )
        dao.update(two.copy(endMs = ride.endMs ?: after.last().tMs, framesFile = secondFrames))
        dao.update(one.copy(endMs = before.last().tMs))
        BikeLog.i(TAG, "ride ${ride.id} split at $atMs into ${ride.id} and $id")
        return dao.get(id)
    }

    /**
     * The two halves of [ride] with its peaks and counts shared between them, so that together they come to what it had:
     * the half that got nearest to a peak keeps it, and each count goes by what the halves count themselves. That is by
     * their frames, or by their samples, once a second, when the phone doesn't have the frames of both.
     */
    private fun shareCounts(
        ride: Ride, first: Ride, before: List<Sample>, firstCounts: RideCounts?, second: Ride, after: List<Sample>, secondCounts: RideCounts?,
    ): Pair<Ride, Ride> {
        val frames = firstCounts != null && secondCounts != null
        val a = if (frames) firstCounts.on(first) else first
        val b = if (frames) secondCounts.on(second) else second
        fun share(n: Int, x: Int, y: Int): Int {
            // When neither half shows any, the count goes by time.
            val (p, q) = if (x + y > 0) x to y else before.size to after.size
            return Math.round(n * p.toDouble() / (p + q)).toInt()
        }
        val s = if (frames) (a.upshifts to a.clutchlessUpshifts) to (b.upshifts to b.clutchlessUpshifts) else shiftsIn(before) to shiftsIn(after)
        val ups = share(ride.upshifts, s.first.first, s.second.first)
        val qs = share(ride.clutchlessUpshifts, s.first.second, s.second.second).coerceAtMost(ups)
        val brakes = share(ride.brakeCount, a.brakeCount, b.brakeCount)
        val fast = a.maxSpeedKmh >= b.maxSpeedKmh
        val high = a.maxRpm >= b.maxRpm
        fun peak(own: Int, whole: Int, here: Boolean) = if (here) whole else minOf(own, whole)
        return a.copy(
            maxSpeedKmh = peak(a.maxSpeedKmh, ride.maxSpeedKmh, fast), maxRpm = peak(a.maxRpm, ride.maxRpm, high),
            brakeCount = brakes, upshifts = ups, clutchlessUpshifts = qs,
        ) to b.copy(
            maxSpeedKmh = peak(b.maxSpeedKmh, ride.maxSpeedKmh, !fast), maxRpm = peak(b.maxRpm, ride.maxRpm, !high),
            brakeCount = ride.brakeCount - brakes, upshifts = ride.upshifts - ups,
            clutchlessUpshifts = (ride.clutchlessUpshifts - qs).coerceAtMost(ride.upshifts - ups),
        )
    }

    /** Upshifts while moving between one sample and the next, and of those the ones with the throttle open. */
    private fun shiftsIn(samples: List<Sample>): Pair<Int, Int> {
        var ups = 0; var qs = 0
        for (k in 1 until samples.size) {
            val g0 = samples[k - 1].gear ?: continue; val g1 = samples[k].gear ?: continue
            if (g0 in 1..5 && g1 == g0 + 1 && (samples[k].speedKmh ?: 0) > 0) {
                ups++
                if ((samples[k - 1].throttlePct ?: 0) >= RideCounts.QS_THROTTLE_PCT) qs++
            }
        }
        return ups to qs
    }

    /** Moves the frames from [atMs] on out of [name] into [newName]; returns [newName], or null when none were left to move. */
    fun splitFrames(dir: File, name: String, newName: String, atMs: Long): String? {
        val (start, frames) = FrameFile.read(File(dir, name))
        if (frames.isEmpty()) return null
        val (early, late) = frames.partition { start + it.atMs < atMs }
        if (late.isEmpty()) return null
        FrameFile.Writer(File(dir, newName), start + late.first().atMs).use { w -> late.forEach { w.write(start + it.atMs, it.bytes) } }
        val tmp = File(dir, "$name.split")
        FrameFile.Writer(tmp, start).use { w -> early.forEach { w.write(start + it.atMs, it.bytes) } }
        tmp.renameTo(File(dir, name))
        return newName
    }

    /**
     * Once, after the update that brings this: walks the logbook in order and joins rides that a stop
     * split, using the rider's window (30 minutes unless they changed it).
     */
    suspend fun sweep(app: Context, dao: RideDao = PitwallDb.get(app).rides()) {
        val settings = Settings(app)
        val windowMs = settings.joinStopMin * 60_000L
        if (settings.stopsMerged || windowMs <= 0) return
        var head: Ride? = null
        var joined = 0
        for (r in dao.allFinished()) {
            val h = head
            val hEnd = h?.endMs
            val ok = h != null && hEnd != null && h.origin == r.origin && h.bikeId == r.bikeId &&
                RideMath.continues(hEnd, r.startMs, windowMs, dao.lastSample(h.id), dao.firstSample(r.id))
            head = if (ok) { joined++; join(app, h!!, r) } else r
        }
        settings.stopsMerged = true
        BikeLog.i(TAG, "logbook swept: $joined rides joined across stops")
    }

    /**
     * Splitting a ride used to leave the second half with no bike. Gives such a ride the bike of the ride it was
     * cut from: the one just before it, with the odometer carrying straight on. Safe to repeat, and has nothing
     * to do once every ride has a bike.
     */
    suspend fun returnBikes(app: Context, dao: RideDao = PitwallDb.get(app).rides()) {
        val all = dao.allFinished()
        if (all.none { it.bikeId == null && it.origin != RideOrigin.DEMO }) return
        var prev: Ride? = null
        for (r in all) {
            val p = prev
            val pEnd = p?.endMs
            val cut = r.bikeId == null && r.origin != RideOrigin.DEMO && p?.bikeId != null && pEnd != null && p.origin == r.origin && p.modelId == r.modelId &&
                RideMath.stoodStill(pEnd, r.startMs, SPLIT_GAP_MS, dao.lastSample(p.id), dao.firstSample(r.id))
            prev = if (cut) r.copy(bikeId = p!!.bikeId).also { dao.update(it) } else r
        }
    }

    /** Once, after the update that brings this: rides saved before fuel came from moving readings only and a fill-up with the key on was told apart. A ride without samples keeps its figure. */
    suspend fun recountFuel(app: Context, dao: RideDao = PitwallDb.get(app).rides()) {
        val settings = Settings(app)
        if (settings.fuelRecounted) return
        var changed = 0
        for (r in dao.allFinished()) {
            val samples = dao.samples(r.id)
            if (samples.isEmpty()) continue
            val used = RideMath.fuelUsedPct(samples)
            if (used != r.fuelUsedPct) { dao.update(r.copy(fuelUsedPct = used)); changed++ }
        }
        settings.fuelRecounted = true
        BikeLog.i(TAG, "fuel recounted: $changed rides changed")
    }
}
