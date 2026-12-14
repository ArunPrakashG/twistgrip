package com.arunprakashg.pitwall.data.sync

import com.arunprakashg.pitwall.data.rides.Sample
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import kotlin.math.roundToLong

/** A ride's samples as one compact blob. The format is `services/api/spec/ride-blob.md`; iOS writes the same. */
object RideBlob {
    private val MAGIC = "TGS1".toByteArray()

    fun encode(samples: List<Sample>): ByteArray {
        val b = ByteArrayOutputStream(samples.size * 8)
        b.varint(samples.size.toLong())
        fun column(pick: (Sample) -> Long?) {
            var last = 0L
            for (s in samples) {
                val v = pick(s)
                if (v == null) b.varint(0) else {
                    val d = v - last
                    last = v
                    b.varint(((d shl 1) xor (d shr 63)) + 1)
                }
            }
        }
        column { it.tMs }
        column { it.speedKmh?.toLong() }
        column { it.rpm?.toLong() }
        column { it.throttlePct?.toLong() }
        column { it.gear?.toLong() }
        column { s -> s.brake?.let { if (it) 1L else 0L } }
        column { it.fuelPct?.toLong() }
        column { s -> s.odoKm?.let { (it * 1e3).roundToLong() } }
        column { s -> s.lat?.let { (it * 1e7).roundToLong() } }
        column { s -> s.lon?.let { (it * 1e7).roundToLong() } }
        column { s -> s.altM?.let { (it * 10).roundToLong() } }
        column { it.batteryV?.toLong() }
        column { it.engineTempRaw?.toLong() }

        val out = ByteArrayOutputStream(b.size() / 3 + 16)
        out.write(MAGIC)
        val deflater = Deflater(Deflater.BEST_COMPRESSION, true)
        DeflaterOutputStream(out, deflater).use { it.write(b.toByteArray()) }
        deflater.end()
        return out.toByteArray()
    }

    fun decode(rideId: Long, blob: ByteArray): List<Sample> {
        require(blob.size > MAGIC.size && blob.copyOf(MAGIC.size).contentEquals(MAGIC)) { "not a ride blob" }
        val inflater = Inflater(true)
        val body = try {
            InflaterInputStream(blob.inputStream(MAGIC.size, blob.size - MAGIC.size), inflater).use { it.readBytes() }
        } finally { inflater.end() }
        var at = 0
        fun varint(): Long {
            var out = 0L; var shift = 0
            while (true) {
                val x = body[at++].toInt()
                out = out or ((x and 0x7f).toLong() shl shift)
                if (x and 0x80 == 0) return out
                shift += 7
            }
        }
        val n = varint().toInt()
        fun column(): LongArray {
            // Long.MIN_VALUE stands for null here; no real value comes near it.
            val xs = LongArray(n)
            var last = 0L
            for (i in 0 until n) {
                val v = varint()
                if (v == 0L) xs[i] = Long.MIN_VALUE else {
                    val z = v - 1
                    last += (z ushr 1) xor -(z and 1)
                    xs[i] = last
                }
            }
            return xs
        }
        val t = column(); val speed = column(); val rpm = column(); val throttle = column(); val gear = column(); val brake = column()
        val fuel = column(); val odo = column(); val lat = column(); val lon = column(); val alt = column(); val battery = column(); val temp = column()
        fun LongArray.int(i: Int) = this[i].takeIf { it != Long.MIN_VALUE }?.toInt()
        fun LongArray.real(i: Int, scale: Double) = this[i].takeIf { it != Long.MIN_VALUE }?.let { it / scale }
        return List(n) { i ->
            Sample(
                rideId, t[i], speed.int(i), rpm.int(i), throttle.int(i), gear.int(i), brake.int(i)?.let { it != 0 }, fuel.int(i),
                odo.real(i, 1e3), lat.real(i, 1e7), lon.real(i, 1e7), alt.real(i, 10.0), battery.int(i), temp.int(i),
            )
        }
    }

    private fun ByteArrayOutputStream.varint(value: Long) {
        var v = value
        while (v and 0x7fL.inv() != 0L) { write(((v and 0x7f) or 0x80).toInt()); v = v ushr 7 }
        write(v.toInt())
    }
}
