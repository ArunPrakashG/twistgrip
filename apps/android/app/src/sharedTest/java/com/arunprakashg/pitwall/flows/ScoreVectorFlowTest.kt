package com.arunprakashg.pitwall.flows

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.analytics.EfficiencyScore
import com.arunprakashg.pitwall.analytics.RiderMetrics
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.data.sync.RideBlob
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs
import kotlin.random.Random

/**
 * Keeps the app's riding figures and the server's port of them equal: both read this ride and must
 * reach the numbers in `services/api/spec/vectors/score-1.json`. Set WRITE_SCORE_VECTOR to rewrite the
 * two files after changing the sums here, then make the Rust side agree.
 */
@RunWith(AndroidJUnit4::class)
class ScoreVectorFlowTest {
    @Test fun the_shared_test_ride_still_gives_the_agreed_figures() {
        if (System.getenv("WRITE_SCORE_VECTOR") != null) {
            File(BLOB).writeBytes(RideBlob.encode(ride()))
            File(FIGURES).writeText(figures(RiderMetrics.of(ride(), 30.0)).toString(2) + "\n")
        }
        val m = RiderMetrics.of(RideBlob.decode(1, File(BLOB).readBytes()), 30.0)
        val want = JSONObject(File(FIGURES).readText())
        val got = figures(m)
        for (k in want.keys()) assertEquals(k, want.get(k).toString(), got.get(k).toString())
    }

    /** The RTR 310's throttle sensor reads 5 to 7 % with the grip shut, never 0. The same ride as the real sensor reports it scores the same. */
    @Test fun the_sensor_idle_reading_counts_as_a_shut_throttle() {
        val zero = RiderMetrics.of(ride(), 30.0)
        val real = RiderMetrics.of(ride().map { if (it.throttlePct == 0) it.copy(throttlePct = 6) else it }, 30.0)
        assertTrue((zero.anticipation ?: 0) > 0)
        assertEquals(zero.anticipation, real.anticipation)
        assertEquals(zero.eco, real.eco)
    }

    /** Holding one speed and then another is steady riding; drifting up and down isn't. The server's test has the same figures. */
    @Test fun a_new_cruising_speed_is_still_a_steady_cruise() {
        fun steady(kmh: (Int) -> Int) = RiderMetrics.of(List(600) { Sample(1, 1_700_000_000_000 + it * 1000L, kmh(it), 5_000, 25, 6, false, 80, null, null, null, null, 13, null) }).steady
        assertEquals(100, steady { 60 })
        assertEquals(96, steady { if (it < 300) 60 else 70 })
        assertEquals(90, steady { if (it < 300) 60 else 90 })
        // Between 60 and 80 and back, once a minute and once in two.
        assertEquals(43, steady { 60 + 20 * abs(it % 60 - 30) / 30 })
        assertEquals(57, steady { 60 + 20 * abs(it % 120 - 60) / 60 })
    }

    /** Stops in town, firm but ordinary, cost nothing; only 0.5 g and more counts as hard. The server's test has the same figures. */
    @Test fun only_hard_stops_count_against_the_efficiency_score() {
        // A minute at 50 km/h, then a stop that loses [step] km/h a second, ten times over.
        fun hard(step: Int): Int {
            val list = List(10) {
                List(60) { Sample(1, 0L, 50, 5_000, 25, 4, false, 80, null, null, null, null, 13, null) } +
                    (1..5).map { s -> Sample(1, 0L, maxOf(0, 50 - s * step), 2_000, 0, 2, true, 80, null, null, null, null, 13, null) }
            }.flatten().mapIndexed { i, s -> s.copy(tMs = 1_700_000_000_000 + i * 1000L) }
            return EfficiencyScore.parts(list, EfficiencyScore.limits("rtr310")).hardBrakes
        }
        assertEquals(0, hard(12))    // 0.34 g
        assertEquals(0, hard(16))    // 0.45 g
        assertEquals(10, hard(18))   // 0.51 g
    }

    /** The efficiency score, worked out on the phone, reaches the server's figures for the same ride. */
    @Test fun the_phone_efficiency_score_matches_the_server() {
        val list = RideBlob.decode(1, File(BLOB).readBytes())
        val want = JSONObject(File(EFFICIENCY).readText())
        val ride = EfficiencyScore.parts(list, EfficiencyScore.limits("rtr310"))
        assertEquals(want.getInt("moving_s"), ride.movingS)
        assertEquals(want.getInt("hard_brakes"), ride.hardBrakes)
        val parts = want.getJSONObject("parts")
        for ((k, _) in EfficiencyScore.WEIGHTS) assertEquals(k, parts.get(k).toString(), (ride.parts[k] ?: JSONObject.NULL).toString())
        // Kept and read back as the Insights card does.
        val kept = EfficiencyScore.RideParts.decode(ride.encode())!!
        val overall = EfficiencyScore.overall(List(5) { kept }, 5 * ride.hardBrakes, 350.0)
        assertEquals(want.getInt("five_rides_350_km"), overall?.score)
    }

    private fun figures(m: RiderMetrics) = JSONObject()
        .put("moving_s", m.movingS).put("hard_brakes", m.hardBrakes).put("smooth", m.smooth ?: JSONObject.NULL)
        .put("throttle", m.throttle ?: JSONObject.NULL).put("anticipation", m.anticipation ?: JSONObject.NULL)
        .put("steady", m.steady ?: JSONObject.NULL).put("gear_fit", m.gearFit ?: JSONObject.NULL).put("eco", m.eco ?: JSONObject.NULL)
        .put("stop_smooth", m.stopSmooth ?: JSONObject.NULL).put("grip", m.grip ?: JSONObject.NULL)

    /** Half an hour of made-up mixed riding: town, shifts, a highway stretch, ordinary stops and two hard ones. */
    private fun ride(): List<Sample> {
        val r = Random(310)
        val out = ArrayList<Sample>()
        var t = 1_700_000_000_000; var kmh = 0; var gear = 0
        fun add(throttle: Int, brake: Boolean, rpm: Int? = null) {
            val g = gear
            val revs = rpm ?: if (kmh <= 5) 1_500 else (kmh * (170 - g * 18)).coerceIn(1_500, 10_000)
            out += Sample(1, t, kmh, revs, throttle, g, brake, 80, null, null, null, null, 13, null)
            t += 1000
        }
        fun gearFor(v: Int) = when { v < 6 -> 0; v < 22 -> 1; v < 38 -> 2; v < 55 -> 3; v < 75 -> 4; v < 95 -> 5; else -> 6 }
        fun pull(to: Int, step: Int) { while (kmh < to) { kmh = minOf(to, kmh + step + r.nextInt(2)); gear = gearFor(kmh); add(35 + r.nextInt(30), false) } }
        fun hold(v: Int, secs: Int) { repeat(secs) { kmh = v + r.nextInt(-2, 3); gear = gearFor(kmh); add(18 + r.nextInt(14), false) } }
        fun engine(to: Int) { while (kmh > to) { kmh = maxOf(to, kmh - 3 - r.nextInt(2)); add(0, false, 3_000 + r.nextInt(800)) } }
        fun brake(step: Int) { repeat(2) { add(0, false) }; while (kmh > 0) { kmh = maxOf(0, kmh - step - r.nextInt(3)); if (kmh < 6) gear = 0; add(0, true) }; repeat(4 + r.nextInt(8)) { add(0, false) } }
        repeat(14) { pull(45 + r.nextInt(20), 5); hold(kmh, 25 + r.nextInt(30)); engine(44); brake(6) }
        pull(90, 5); hold(92, 300); engine(60); hold(60, 60); brake(22)
        pull(70, 6); hold(70, 90); brake(26)
        return out
    }

    private companion object {
        const val BLOB = "../../../services/api/spec/vectors/score-1.tgs"
        const val FIGURES = "../../../services/api/spec/vectors/score-1.json"
        const val EFFICIENCY = "../../../services/api/spec/vectors/score-1.efficiency.json"
    }
}
