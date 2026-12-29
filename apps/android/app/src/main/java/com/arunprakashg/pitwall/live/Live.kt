package com.arunprakashg.pitwall.live

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.arunprakashg.pitwall.protocol.DemoRide
import com.arunprakashg.pitwall.protocol.DemoRoute
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.analytics.FuelFlow
import com.arunprakashg.pitwall.cluster.FrameTap
import com.arunprakashg.pitwall.launch.Launch
import com.arunprakashg.pitwall.rides.Recorder
import com.arunprakashg.pitwall.protocol.Field
import com.arunprakashg.pitwall.protocol.FrameDecoder
import com.arunprakashg.pitwall.protocol.Telemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Where the numbers on screen come from. */
enum class Source { None, Bike, Demo }

/**
 * Compose-observable live values for the cockpit and garage. Each field is its own
 * primitive state, so a screen that reads only `rpm` inside a draw lambda redraws
 * on rpm changes and nothing else recomposes. Written from the link thread.
 */
object Live {
    /** The bike sends about three frames a second; this long without one and a value is no longer live. */
    const val STALE_MS = 3_000L

    var source by mutableStateOf(Source.None)
        private set

    val speed = mutableIntStateOf(0)
    val rpm = mutableIntStateOf(0)
    /** 0 is neutral. */
    val gear = mutableIntStateOf(Telemetry.UNKNOWN)
    val throttle = mutableIntStateOf(0)
    val brake = mutableIntStateOf(0)
    val indicator = mutableIntStateOf(0)
    val rideMode = mutableIntStateOf(Telemetry.UNKNOWN)
    val fuelPct = mutableIntStateOf(Telemetry.UNKNOWN)
    val rangeKm = mutableIntStateOf(Telemetry.UNKNOWN)
    /** Fuel as bars, from a scooter: it sends no percentage and no range. */
    val fuelBars = mutableIntStateOf(Telemetry.UNKNOWN)
    val odoDeciKm = mutableIntStateOf(Telemetry.UNKNOWN)
    val batteryV = mutableIntStateOf(Telemetry.UNKNOWN)
    /** The battery in 0.1 V, from a scooter; the others send whole volts. */
    val batteryDeciV = mutableIntStateOf(Telemetry.UNKNOWN)
    /** What the battery reading says, judged on every frame. */
    var charge by mutableStateOf(Charge.Unknown)
        private set
    private val chargeRule = ChargeRule()
    /** True once the brake has been pressed since the bike connected: the only proof its switch works. */
    var brakeSeen by mutableStateOf(false)
        private set
    /** Milliseconds since boot. Tests set it, to pass half a minute without waiting for it. */
    @Volatile internal var clock: () -> Long = SystemClock::elapsedRealtime
    val engineTempC = mutableIntStateOf(Telemetry.UNKNOWN)
    /** The byte the cluster sent, before the offset; the cold-start check in Health reads it. */
    val engineTempRaw = mutableIntStateOf(Telemetry.UNKNOWN)
    val mil = mutableIntStateOf(Telemetry.UNKNOWN)
    val serviceDueKm = mutableIntStateOf(Telemetry.UNKNOWN)
    val sideStand = mutableIntStateOf(Telemetry.UNKNOWN)
    val sensorFaults = mutableIntStateOf(Telemetry.UNKNOWN)
    val clusterSw = mutableIntStateOf(Telemetry.UNKNOWN)
    /** Cluster backlight level, 1-9. */
    val backlight = mutableIntStateOf(Telemetry.UNKNOWN)
    val avgKmpl = mutableIntStateOf(Telemetry.UNKNOWN)
    val tripKmpl = mutableIntStateOf(Telemetry.UNKNOWN)
    /** Estimated burn in millilitres an hour, and fuel used this session in millilitres (a model, see FuelFlow). */
    val fuelFlowMlH = mutableIntStateOf(Telemetry.UNKNOWN)
    val fuelUsedMl = mutableIntStateOf(0)
    val fuelUsedKmX10 = mutableIntStateOf(0)
    private val flowMeter = FuelFlow.Meter()
    val tpmsFrontPsi = mutableIntStateOf(Telemetry.UNKNOWN)
    val tpmsRearPsi = mutableIntStateOf(Telemetry.UNKNOWN)
    val tpmsFrontTempC = mutableIntStateOf(Telemetry.UNKNOWN)
    val tpmsRearTempC = mutableIntStateOf(Telemetry.UNKNOWN)
    /** 1 once the bike has sent a tyre reading, 0 when its tyre message came with no sensor in it, unknown before either. */
    val tpmsSensors = mutableIntStateOf(Telemetry.UNKNOWN)
    /** Fuel and range last read with the bike upright; the sender reads high on the side stand. */
    val uprightFuelPct = mutableIntStateOf(Telemetry.UNKNOWN)
    val uprightRangeKm = mutableIntStateOf(Telemetry.UNKNOWN)
    /** False while the upright reading came before the bike had said whether its stand is down; nothing keeps it until then. */
    @Volatile var uprightSure = false
        private set
    /** The last reading taken on the side stand, and when, to show how far it drifts from upright. */
    val standFuelPct = mutableIntStateOf(Telemetry.UNKNOWN)
    val standRangeKm = mutableIntStateOf(Telemetry.UNKNOWN)
    val standAtMs = mutableLongStateOf(0L)
    var vin by mutableStateOf<String?>(null)
        private set
    var clusterMac by mutableStateOf<String?>(null)
        private set

    /** Since the bike connected. A ride has figures of its own: [com.arunprakashg.pitwall.rides.ThisRide]. */
    val sessionStartMs = mutableLongStateOf(0L)
    val sessionStartOdoDeciKm = mutableIntStateOf(Telemetry.UNKNOWN)
    val topSpeed = mutableIntStateOf(0)
    /** Frames decoded since launch; the cockpit reads the rate from it. Not state, so it costs no recomposition. */
    @Volatile var frames = 0L
        private set
    /** Elapsed-realtime of the last frame; 0 = nothing yet. */
    val lastFrameMs = mutableLongStateOf(0L)

    /** Wall-clock time of the source's last frame, changed or not; 0 = nothing yet. Read on a tick, so not state. */
    @Volatile var seenMs = 0L
        private set

    /** Seconds since the last frame once it is [STALE_MS] old, while a source is live; null when fresh. */
    fun staleSeconds(now: Long = System.currentTimeMillis()): Int? {
        val seen = seenMs
        if (source == Source.None || seen == 0L || now - seen < STALE_MS) return null
        return ((now - seen) / 1000).toInt()
    }

    /** True while frames keep coming, so [speed] and the rest say what the bike is doing now. */
    fun isFresh(now: Long = System.currentTimeMillis()): Boolean = source != Source.None && seenMs != 0L && now - seenMs < STALE_MS

    @Volatile private var droppedMoving = false

    /** The bike went quiet while it moved. That is a lost link and not a key turned off, so nobody knows what it does now. */
    fun lostWhileMoving(): Boolean = if (source == Source.None) droppedMoving else !isFresh() && speed.intValue > 0

    /** Called by a source for every frame it receives, changed or not. */
    @Synchronized
    fun countFrame(from: Source) {
        if (from != source) return
        frames++
        seenMs = System.currentTimeMillis()
        // On every frame, because with the engine off the readings can stand still for minutes.
        charge = chargeRule.push(batteryV.intValue, rpm.intValue, clock())
    }

    /** Called by a source after decoding a frame that changed something. */
    @Synchronized
    fun publish(t: Telemetry, from: Source) {
        if (from != source) return
        val v = t.values
        val now = SystemClock.elapsedRealtime()
        if (sessionStartMs.longValue == 0L) sessionStartMs.longValue = now
        lastFrameMs.longValue = now
        seenMs = System.currentTimeMillis()
        if (t.changed and LIVE_MASK != 0L) {
            speed.intValue = v[Field.SPEED_KMH].coerceAtLeast(0)
            rpm.intValue = v[Field.RPM].coerceAtLeast(0)
            throttle.intValue = v[Field.THROTTLE_PCT].coerceAtLeast(0)
            fuelPct.intValue = v[Field.FUEL_PCT]
            fuelBars.intValue = v[Field.FUEL_BARS]
            odoDeciKm.intValue = v[Field.ODO_DECI_KM]
            if (sessionStartOdoDeciKm.intValue == Telemetry.UNKNOWN) sessionStartOdoDeciKm.intValue = v[Field.ODO_DECI_KM]
            if (speed.intValue > topSpeed.intValue) topSpeed.intValue = speed.intValue
            // The estimate is worked out for a geared 310; on a scooter it would be a made-up number.
            if (FuelFlow.fits(from)) {
                flowMeter.push(now, rpm.intValue, throttle.intValue, gear.intValue.coerceAtLeast(0), speed.intValue)
                fuelFlowMlH.intValue = ((flowMeter.lph ?: 0.0) * 1000).toInt()
                fuelUsedMl.intValue = (flowMeter.litres * 1000).toInt()
                fuelUsedKmX10.intValue = (flowMeter.km * 10).toInt()
            }
            if (from == Source.Bike) com.arunprakashg.pitwall.data.Trips.onFrame(System.currentTimeMillis(), v[Field.ODO_DECI_KM], speed.intValue, flowMeter.litres)
        }
        if (t.changed and STATUS_MASK != 0L) {
            gear.intValue = v[Field.GEAR]
            brake.intValue = v[Field.BRAKE].coerceAtLeast(0)
            if (brake.intValue != 0) brakeSeen = true
            indicator.intValue = v[Field.INDICATOR].coerceAtLeast(0)
            rideMode.intValue = v[Field.RIDE_MODE]
            batteryV.intValue = v[Field.BATTERY_V]
            batteryDeciV.intValue = v[Field.BATTERY_DECI_V]
            engineTempC.intValue = t.engineTempC
            engineTempRaw.intValue = v[Field.ENGINE_TEMP_RAW]
            mil.intValue = v[Field.MIL]
            serviceDueKm.intValue = v[Field.SERVICE_DUE]
            sideStand.intValue = v[Field.SIDE_STAND_DOWN]
            sensorFaults.intValue = v[Field.SENSOR_FAULTS]
            clusterSw.intValue = v[Field.CLUSTER_SW]
            backlight.intValue = v[Field.BACKLIGHT_PCT].let { if (it <= 0) Telemetry.UNKNOWN else it / 10 }
        }
        charge = chargeRule.push(batteryV.intValue, rpm.intValue, clock())
        if (t.changed and TRIP_MASK != 0L) {
            rangeKm.intValue = v[Field.RANGE_KM]
            tripKmpl.intValue = v[Field.TRIP_KMPL]
        }
        if (t.changed and TPMS_MASK != 0L) {
            tpmsFrontPsi.intValue = if (v[Field.TPMS_FRONT_PAIRED] == 0) Telemetry.UNKNOWN else v[Field.TPMS_FRONT_PSI]
            tpmsRearPsi.intValue = if (v[Field.TPMS_REAR_PAIRED] == 0) Telemetry.UNKNOWN else v[Field.TPMS_REAR_PSI]
            tpmsFrontTempC.intValue = v[Field.TPMS_FRONT_TEMP_C]
            tpmsRearTempC.intValue = v[Field.TPMS_REAR_TEMP_C]
            tpmsSensors.intValue = maxOf(v[Field.TPMS_FRONT_PAIRED], v[Field.TPMS_REAR_PAIRED])
        }
        if (t.changed and LIVE_MASK != 0L) avgKmpl.intValue = v[Field.AVG_KMPL]
        // Only trust fuel and range with the stand up. Before the stand has been reported they show, but nothing keeps them.
        val stand = v[Field.SIDE_STAND_DOWN]
        if (stand != 1) {
            uprightSure = stand != Telemetry.UNKNOWN
            if (v[Field.FUEL_PCT] != Telemetry.UNKNOWN) uprightFuelPct.intValue = v[Field.FUEL_PCT]
            if (v[Field.RANGE_KM] != Telemetry.UNKNOWN) uprightRangeKm.intValue = v[Field.RANGE_KM]
        } else {
            // The bike was on its stand all along: what came before it said so was a stand reading.
            if (!uprightSure) {
                uprightFuelPct.intValue = Telemetry.UNKNOWN
                uprightRangeKm.intValue = Telemetry.UNKNOWN
                uprightSure = true
            }
            if (v[Field.FUEL_PCT] != Telemetry.UNKNOWN) {
                standFuelPct.intValue = v[Field.FUEL_PCT]
                standRangeKm.intValue = v[Field.RANGE_KM]
                standAtMs.longValue = System.currentTimeMillis()
            }
        }
        if (t.vin != vin) vin = t.vin
        if (t.clusterMac != clusterMac) clusterMac = t.clusterMac
        if (from == Source.Bike) {
            LastKnown.offer(
                odoDeciKm.intValue, if (uprightSure) uprightFuelPct.intValue else Telemetry.UNKNOWN,
                if (uprightSure) uprightRangeKm.intValue else Telemetry.UNKNOWN, batteryV.intValue, serviceDueKm.intValue,
                bars = fuelBars.intValue,
            )
            LastKnown.offerTyres(tpmsFrontPsi.intValue, tpmsFrontTempC.intValue, tpmsRearPsi.intValue, tpmsRearTempC.intValue)
        }
    }

    /** The live reading, or the last one the bike gave when it is not connected. */
    fun odoOrLast(): Int = odoDeciKm.intValue.takeIf { it != Telemetry.UNKNOWN } ?: LastKnown.odoDeciKm.intValue
    /**
     * The odometer of the rider's own bike: live from it, else where it last stood. Anything that keeps an odometer
     * (a lube, a service, a fill-up) reads this one, so the demo's invented figure is never stored.
     */
    fun ownOdoDeciKm(): Int = if (source == Source.Bike) odoOrLast() else LastKnown.odoDeciKm.intValue
    fun batteryOrLast(): Int = batteryV.intValue.takeIf { it != Telemetry.UNKNOWN } ?: LastKnown.batteryV.intValue
    fun serviceOrLast(): Int = serviceDueKm.intValue.takeIf { it != Telemetry.UNKNOWN } ?: LastKnown.serviceDue.intValue
    /** Fuel and range as read upright, here and everywhere they are shown or acted on. */
    fun fuelOrLast(): Int = uprightFuelPct.intValue.takeIf { it != Telemetry.UNKNOWN } ?: LastKnown.fuelPct.intValue
    fun rangeOrLast(): Int = uprightRangeKm.intValue.takeIf { it != Telemetry.UNKNOWN } ?: LastKnown.rangeKm.intValue

    /** A scooter's bars. They have no upright reading: it doesn't say whether its stand is down. */
    fun barsOrLast(): Int = fuelBars.intValue.takeIf { it != Telemetry.UNKNOWN } ?: LastKnown.fuelBars.intValue

    /** True when the odometer on show is the remembered one, not the bike's. */
    fun showingLast(): Boolean = odoDeciKm.intValue == Telemetry.UNKNOWN && LastKnown.odoDeciKm.intValue != Telemetry.UNKNOWN

    /** Connected, but on the stand since: the fuel on show is from the last time the bike stood upright. */
    fun fuelFromBeforeStand(): Boolean =
        sideStand.intValue == 1 && uprightFuelPct.intValue == Telemetry.UNKNOWN && LastKnown.fuelPct.intValue != Telemetry.UNKNOWN

    /** The bike's link went down: nothing it said is live any more. */
    fun bikeGone() {
        if (source == Source.Bike) switchTo(Source.None)
    }

    /** Switch sources and clear everything the old one showed. Never halfway through a frame, which arrives on another thread. */
    @Synchronized
    fun switchTo(s: Source) {
        if (source == s) return
        droppedMoving = source == Source.Bike && s == Source.None && speed.intValue > 0
        if (source == Source.Bike) LastKnown.leave(seenMs)
        source = s
        for (st in listOf(speed, rpm, throttle, brake, indicator, topSpeed)) st.intValue = 0
        vin = null
        clusterMac = null
        for (st in listOf(
            gear, mil, rideMode, fuelPct, fuelBars, rangeKm, odoDeciKm, batteryV, batteryDeciV, engineTempC, engineTempRaw, serviceDueKm, sessionStartOdoDeciKm,
            sideStand, sensorFaults, clusterSw, backlight, avgKmpl, tripKmpl, tpmsFrontPsi, tpmsRearPsi, tpmsFrontTempC, tpmsRearTempC, tpmsSensors,
            uprightFuelPct, uprightRangeKm, standFuelPct, standRangeKm,
        )) {
            st.intValue = Telemetry.UNKNOWN
        }
        fuelFlowMlH.intValue = Telemetry.UNKNOWN
        fuelUsedMl.intValue = 0
        fuelUsedKmX10.intValue = 0
        flowMeter.reset()
        com.arunprakashg.pitwall.data.Trips.onSourceChanged()
        sessionStartMs.longValue = 0L
        standAtMs.longValue = 0L
        lastFrameMs.longValue = 0L
        seenMs = 0L
        uprightSure = false
        charge = Charge.Unknown
        chargeRule.reset()
        brakeSeen = false
    }

    /** Distance since the session started, in 0.1 km. */
    val sessionDeciKm: Int
        get() {
            val a = sessionStartOdoDeciKm.intValue
            val b = odoDeciKm.intValue
            return if (a == Telemetry.UNKNOWN || b == Telemetry.UNKNOWN) 0 else (b - a).coerceAtLeast(0)
        }

    private fun mask(vararg f: Int) = f.fold(0L) { m, i -> m or (1L shl i) }
    private val LIVE_MASK = mask(Field.SPEED_KMH, Field.RPM, Field.THROTTLE_PCT, Field.FUEL_PCT, Field.FUEL_BARS, Field.ODO_DECI_KM)
    private val STATUS_MASK = mask(
        Field.GEAR, Field.BRAKE, Field.INDICATOR, Field.RIDE_MODE, Field.BATTERY_V, Field.BATTERY_DECI_V,
        Field.ENGINE_TEMP_RAW, Field.MIL, Field.SERVICE_DUE, Field.SIDE_STAND_DOWN, Field.SENSOR_FAULTS, Field.CLUSTER_SW,
    )
    private val TRIP_MASK = mask(Field.RANGE_KM, Field.TRIP_KMPL)
    private val TPMS_MASK = mask(
        Field.TPMS_FRONT_PSI, Field.TPMS_REAR_PSI, Field.TPMS_FRONT_TEMP_C, Field.TPMS_REAR_TEMP_C,
        Field.TPMS_FRONT_PAIRED, Field.TPMS_REAR_PAIRED,
    )
}

/** Plays [DemoRide] on a loop into [Live]. Invented VIN and MAC, so it is safe to ship. */
object DemoBike {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    val running: Boolean get() = job?.isActive == true

    @Synchronized
    fun start() {
        if (running) return
        Live.switchTo(Source.Demo)
        job = scope.launch {
            val t = Telemetry()
            // Invented GPS along DemoRoute, driven by the demo's own speed.
            var distM = 0.0
            var lastMs = 0L
            var lastFixMs = 0L
            DemoRide.source(loop = true).run { frame ->
                val now = System.currentTimeMillis()
                FrameTap.add(false, frame, Source.Demo)
                Live.countFrame(Source.Demo)
                if (FrameDecoder.decode(frame, t, now) && t.changed != 0L) Live.publish(t, Source.Demo)
                Recorder.onFrame(Source.Demo, frame, t, now)
                Watch.onFrame(Source.Demo, t, now)
                Launch.onFrame(Source.Demo, frame, t, now)
                val speed = t[Field.SPEED_KMH]
                if (lastMs != 0L && speed > 0) distM += speed / 3.6 * (now - lastMs) / 1000.0
                lastMs = now
                if (now - lastFixMs >= 1_000) {
                    lastFixMs = now
                    val (lat, lon) = DemoRoute.at(distM)
                    Recorder.onLocation(now, lat, lon, 920.0, 8f)
                    com.arunprakashg.pitwall.routes.PlannedRide.onLocation(lat, lon, 8f)
                }
            }
        }
    }

    @Synchronized
    fun stop() {
        job?.cancel()
        job = null
        if (Live.source == Source.Demo) Live.switchTo(Source.None)
        Recorder.onSourceEnded(Source.Demo)
    }
}
