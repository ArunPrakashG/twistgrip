package com.arunprakashg.pitwall.alerts

import com.arunprakashg.pitwall.surfaces.Automations
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import com.arunprakashg.pitwall.R
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.FuelPrice
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.garage.AlertEvent
import com.arunprakashg.pitwall.data.garage.AlertKind
import com.arunprakashg.pitwall.data.garage.AlertSource
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.live.Charge
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Field
import com.arunprakashg.pitwall.protocol.Indicator
import com.arunprakashg.pitwall.protocol.SensorFaults
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.rides.Recorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.arunprakashg.pitwall.surfaces.WearBridge
import kotlin.math.abs

/**
 * Pitwall's own rules, plus the cluster's warnings, run on every decoded frame from either
 * source. Each fires once per occurrence and lands in the alert history; only the real bike
 * posts a notification, so the demo never buzzes the phone.
 */
object Watch {
    private const val TAG = "Watch"
    const val CHANNEL = "alerts"
    const val NOT_CHARGING_MS = 30_000L
    /** Starting the engine pulls the battery well under 11 V for a second or two; only a dip that lasts is a weak battery. */
    const val WEAK_BATTERY_MS = 15_000L
    /** Above this the alternator should be charging: under [CHARGED_V] here is a battery not charging. */
    const val CHARGING_RPM = 2_000
    const val CHARGED_V = 13
    /** At or under this with the engine off is a weak battery. */
    const val WEAK_V = 11
    /** Fuel moves about in the tank, so a scooter's bars have to stay low this long. */
    const val LOW_BARS_MS = 10_000L
    const val LOW_BARS_DETAIL = "Fill up soon."
    private const val MANUAL_WINDOW_MS = 30 * 60_000L

    /** Set from the ride notification; alerts are still logged, just not announced. Cleared when the ride ends. */
    @Volatile var muted = false

    const val SERVICE_WARN_KM = 1_500
    /** An indicator blinking at more than this isn't one waiting at a junction. */
    const val INDICATOR_KMH = 15
    /** Faster than walking the bike: the stand should be up by now. */
    const val STAND_KMH = 5
    /** Frames this recent mean the cluster is streaming. A link that drops this soon after one dropped with the key on. */
    const val STREAMING_MS = 3_000L
    /** A link going out of range can take this long after its last frame to be declared dead. */
    const val DROP_MS = 25_000L
    /** How long after key-off "Got your key?" waits for the rider to walk off. The bike's Bluetooth stays up for about 2 min. */
    const val KEY_WATCH_MS = 3 * 60_000L

    /** A rule's setting the rider steps through by tapping its chip: one of [steps], shown with [unit]. */
    class Threshold(val key: String, val steps: List<Int>, val default: Int, val unit: String)

    /** One rule the alerts screen lists, with its switch when the rider can turn it off, and its threshold. */
    class Rule(val kind: String, val name: String, val desc: String, val source: String, val key: String?, val threshold: Threshold? = null, val onByDefault: Boolean = true)

    fun bars(n: Int) = if (n == 1) "1 bar" else "$n bars"
    fun lowBarsSaid(n: Int) = if (n == 0) "Fuel has no bars left." else "Fuel has ${bars(n)} left."
    fun lowBarsTitle(n: Int) = if (n == 0) "Fuel: no bars left" else "Fuel: ${bars(n)} left"

    /** Built each time it is read, so the figures in it follow the rider's units. */
    val rules get() = listOf(
        Rule(AlertKind.WALKED_AWAY, "Walked away, ignition on", "The bike's signal fades or drops with the key on", AlertSource.PITWALL, Settings.KEY_ALERT_WALKED_AWAY),
        Rule(AlertKind.KEY_REMINDER, "Key reminder", "Each time you switch off and walk away. The bike can't sense the key", AlertSource.PITWALL, Settings.KEY_ALERT_KEY_REMINDER, onByDefault = false),
        Rule(AlertKind.BREAK_REMINDER, "Break reminder", "Riding this long without a stop of 10 min", AlertSource.PITWALL, Settings.KEY_ALERT_BREAK,
            Threshold(Settings.KEY_BREAK_MIN, Settings.BREAK_MIN_STEPS, 90, " min"), onByDefault = false),
        Rule(AlertKind.INDICATOR, "Indicator left on", "Blinking above ${Units.speedText(INDICATOR_KMH, " ")}", AlertSource.PITWALL, Settings.KEY_ALERT_INDICATOR,
            Threshold(Settings.KEY_INDICATOR_S, Settings.INDICATOR_S_STEPS, 25, " s")),
        Rule(AlertKind.FUEL_LOW, "Low fuel", "Tank below this level, read upright", AlertSource.PITWALL, Settings.KEY_ALERT_FUEL,
            Threshold(Settings.KEY_LOW_FUEL_PCT, Settings.LOW_FUEL_STEPS, 10, "%")),
        Rule(AlertKind.TYRE_LOW, "Low tyre pressure", "On a bike with tyre sensors, while you ride", AlertSource.PITWALL, Settings.KEY_ALERT_TYRE,
            Threshold(Settings.KEY_TYRE_LOW_PSI, Settings.TYRE_LOW_STEPS, Settings.TYRE_LOW_PSI, " psi")),
        Rule(AlertKind.STAND, "Side stand down", "Still down once the bike is moving", AlertSource.PITWALL, Settings.KEY_ALERT_STAND),
        Rule(AlertKind.BATTERY_LOW, "Weak battery", "Not charging, or 11 V or less for 15 s, engine off", AlertSource.PITWALL, Settings.KEY_ALERT_BATTERY),
        Rule(AlertKind.SERVICE, "Service due", "${Units.distText(SERVICE_WARN_KM, " ")} before it's due, and when the chain needs lube", AlertSource.PITWALL, Settings.KEY_ALERT_SERVICE),
        Rule(AlertKind.OVERSPEED, "Over speed", "Logged when you pass the cluster's own limit", AlertSource.CLUSTER, null),
        Rule(AlertKind.MIL, "Engine light", "When it stays on with the engine running", AlertSource.CLUSTER, Settings.KEY_ALERT_MIL),
        Rule(AlertKind.SENSOR, "Sensor faults", "The cluster flags a sensor", AlertSource.CLUSTER, null),
    )

    /**
     * What alerts of one [kind] are called when they share a row: the rule's name. Titles carry readings
     * ("Fuel at 9%") and the tyre's side, so they can't name a group.
     */
    fun groupName(kind: String, title: String): String =
        rules.firstOrNull { it.kind == kind }?.name ?: title.substringBefore(':')

    @Volatile private var app: Context? = null
    private var hotSince = 0L
    private var hotFired = false
    private var tyreSince = 0L
    private var tyreFired = false
    private const val ENGINE_HOT_C = 105
    private const val ENGINE_HOT_MS = 20_000L
    private const val TYRE_LOW_MS = 8_000L
    /** Over the cluster's limit for this long is worth a line in the history. */
    private const val OVER_MS = 5_000L
    /** It ends this far under the limit, so riding right at it is one stretch and not many. */
    private const val OVER_CLEAR_KMH = 3
    /** Frames missing for this long end it at the last one: nobody knows the speed in between. */
    private const val OVER_GAP_MS = 10_000L
    /** Above cranking, below any idle: the RTR 310 idles near 1,400 rpm. */
    internal const val ENGINE_RUNNING_RPM = 500
    /** How long the engine runs before a lit MIL counts. The bulb check ends within a few seconds of starting. */
    internal const val MIL_GRACE_MS = 10_000L
    @Volatile private var settings: Settings? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Frame-thread state. Each source owns the frames while it is live, so one set is enough.
    private var source: Source? = null
    private var indicatorSince = 0L
    private var indicatorFired = false
    private var notChargingSince = 0L
    private var notChargingFired = false
    private var lowBatteryFired = false
    private var lowBatterySince = 0L
    private var milFired = false
    /** When the engine started running, or 0. The MIL lights at key-on as a bulb check and stays lit until the engine runs. */
    private var runningSince = 0L
    private var fuelFired = false
    private var barsLowSince = 0L
    private var faultsFired = false
    private var standFired = false
    private var overSince = 0L
    private var overLast = 0L
    private var overSeen = 0L
    private var overLimit = 0
    private var overPeak = 0

    // The real bike's last frame and its signal since it was parked, for telling a walk-away from
    // key-off. Kept across [reset]: the link coming back is what answers a walk-away.
    private var bikeFrameMs = 0L
    private var bikeSpeed = 0
    private var bikeRpm = 0
    private val signal = BikeSignal()
    /** Kept across [reset] too: a link that drops for a minute is not a break. */
    private val breaks = BreakReminder()
    private var loggedLevel = 0
    private var keyOffAtMs = 0L
    private var keyReminded = false
    private var walkedAtMs = 0L
    private var walkedLinkDown = false
    /** The walk-away alert's row once saved, so coming back can add how long it took. */
    @Volatile internal var walkedAlertId = 0L
        private set

    fun start(context: Context) {
        val a = context.applicationContext
        app = a
        settings = Settings(a)
        Units.load(a)   // the service can start without the app's screen, and the alerts name speeds
        a.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Bike alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 300, 150, 300)
            },
        )
    }

    @Synchronized
    fun reset() {
        source = null
        indicatorSince = 0; indicatorFired = false
        notChargingSince = 0; notChargingFired = false
        lowBatteryFired = false; lowBatterySince = 0; milFired = false; runningSince = 0; fuelFired = false; barsLowSince = 0; faultsFired = false; standFired = false
        overSince = 0; overPeak = 0
        hotSince = 0; hotFired = false; tyreSince = 0; tyreFired = false
        SpeedAlert.reset()
        FuelJump.reset()
    }

    @Synchronized
    fun onFrame(from: Source, t: Telemetry, now: Long) {
        val s = settings ?: return
        if (from != source) { reset(); source = from; if (from == Source.Bike) app?.let(Voice::warm) }
        val v = t.values
        val speed = v[Field.SPEED_KMH].coerceAtLeast(0)
        val rpm = v[Field.RPM].coerceAtLeast(0)

        if (from == Source.Bike) {
            bikeFrameMs = now; bikeSpeed = speed; bikeRpm = rpm
            // Back for certain once the bike moves. Otherwise the signal says so, or, without one, the link coming back.
            if (walkedAtMs != 0L && (speed > 0 || walkedLinkDown && !signal.known)) back(now)
            if (speed > 0) signal.reset()   // the next stop starts from its own level
            com.arunprakashg.pitwall.data.EngineHours.onFrame(now, rpm)
            com.arunprakashg.pitwall.data.BatteryLog.onFrame(now, v[Field.BATTERY_V], rpm, speed)
            breaks.onFrame(speed, now, s.alertBreak, s.breakReminderMin)?.let(::remindBreak)
            FuelJump.onFrame(s, v[Field.FUEL_PCT], v[Field.SIDE_STAND_DOWN], speed, now)?.let { logFillUp(s, it, v[Field.ODO_DECI_KM]) }
        }

        val ind = v[Field.INDICATOR]
        if (s.alertIndicator && (ind == Indicator.LEFT || ind == Indicator.RIGHT) && speed > INDICATOR_KMH) {
            if (indicatorSince == 0L) indicatorSince = now
            val after = s.indicatorAlertS
            if (!indicatorFired && now - indicatorSince >= after * 1000L) {
                indicatorFired = true
                val side = if (ind == Indicator.LEFT) "Left" else "Right"
                fire(from, now, AlertKind.INDICATOR, AlertSource.PITWALL, "$side indicator on for $after s", "Still blinking at ${Units.speedText(speed, " ")}, so Twistgrip pinged you.", say = "Your indicator is still on.")
            }
        } else if (ind == Indicator.OFF) {
            indicatorSince = 0; indicatorFired = false
        }

        // Side stand: down while moving, once until it goes up again.
        val stand = v[Field.SIDE_STAND_DOWN]
        if (s.alertStand && stand == 1 && speed >= STAND_KMH && !standFired) {
            standFired = true
            fire(from, now, AlertKind.STAND, AlertSource.PITWALL, "Side stand down", "Still down at ${Units.speedText(speed, " ")}", say = "The side stand is down.")
        } else if (stand == 0) standFired = false

        val volts = v[Field.BATTERY_V]
        val charge = Charge.of(volts, rpm)
        if (s.alertBattery && charge != Charge.Unknown) {
            if (charge == Charge.NotCharging) {
                if (notChargingSince == 0L) notChargingSince = now
                if (!notChargingFired && now - notChargingSince >= NOT_CHARGING_MS) {
                    notChargingFired = true
                    fire(from, now, AlertKind.NOT_CHARGING, AlertSource.PITWALL, "Battery not charging", "$volts V with the engine running", say = "The battery is not charging.")
                }
            } else notChargingSince = 0
            // The self-start dips the voltage with the engine not yet turning, so wait out the dip.
            if (charge == Charge.Low) {
                if (lowBatterySince == 0L) lowBatterySince = now
                if (!lowBatteryFired && now - lowBatterySince >= WEAK_BATTERY_MS) {
                    lowBatteryFired = true
                    fire(from, now, AlertKind.BATTERY_LOW, AlertSource.PITWALL, "Battery low", "$volts V with the engine off", say = "The battery is low.")
                }
            } else lowBatterySince = 0
        }

        // Engine hot: sustained, because a brief spike in traffic is normal. Re-arms once it cools.
        val temp = t.engineTempC
        if (s.alertEngine && temp != Telemetry.UNKNOWN) {
            if (temp >= ENGINE_HOT_C) {
                if (hotSince == 0L) hotSince = now
                if (!hotFired && now - hotSince >= ENGINE_HOT_MS) {
                    hotFired = true
                    fire(from, now, AlertKind.ENGINE_HOT, AlertSource.PITWALL, "Engine hot: $temp °C", if (speed < 15) "Crawling or stopped. Find some airflow, or switch off for a few minutes." else "Ease off for a while and let it cool.", say = "The engine is hot.")
                }
            } else {
                hotSince = 0
                if (temp <= ENGINE_HOT_C - 10) hotFired = false
            }
        }

        // Low tyre pressure, only for a paired sensor, held for a few seconds so a bump does not trip it.
        if (s.alertTyre && speed > 10) {
            val f = if (v[Field.TPMS_FRONT_PAIRED] == 0) Telemetry.UNKNOWN else v[Field.TPMS_FRONT_PSI]
            val r = if (v[Field.TPMS_REAR_PAIRED] == 0) Telemetry.UNKNOWN else v[Field.TPMS_REAR_PSI]
            val low = listOf("Front" to f, "Rear" to r).firstOrNull { it.second != Telemetry.UNKNOWN && it.second in 1 until s.tyreLowPsi }
            if (low != null) {
                if (tyreSince == 0L) tyreSince = now
                if (!tyreFired && now - tyreSince >= TYRE_LOW_MS) {
                    tyreFired = true
                    fire(from, now, AlertKind.TYRE_LOW, AlertSource.PITWALL, "${low.first} tyre low: ${low.second} psi", "Below your ${s.tyreLowPsi} psi alert level. Check it at the next stop.", say = "The ${low.first.lowercase()} tyre is low.")
                }
            } else {
                tyreSince = 0; tyreFired = false
            }
        }

        // Chain and service are counted on the bike's own odometer and hours, so the demo never uses up their one alert.
        val own = from == Source.Bike

        // Chain lube: once per logged lube, when its distance is up, and again where the rider asked to be reminded.
        val lubed = s.chainLubeKm
        if (own && s.alertService && lubed != null && v[Field.ODO_DECI_KM] != Telemetry.UNKNOWN) {
            val km = v[Field.ODO_DECI_KM] / 10f
            val again = s.chainAlertedFor == lubed
            val at = if (again) s.chainRemindAtKm.takeIf { it > 0 } else lubed + s.chainLubeIntervalKm
            if (at != null && km >= at) {
                s.chainAlertedFor = lubed
                s.chainRemindAtKm = -1f
                val on = s.chainLubes.firstOrNull()?.atMs?.takeIf { it > 0 }?.let { ms -> " on ${Clock.format("d MMM", ms)}" } ?: ""
                fire(from, now, AlertKind.CHAIN_LUBE, AlertSource.PITWALL, "Chain lube due", "${Units.distText((km - lubed).toInt(), " ")} since the last one$on.")
            }
        }

        // Only a light that stays on with the engine running counts: at key-on it's on as a bulb check.
        runningSince = if (rpm >= ENGINE_RUNNING_RPM) (if (runningSince == 0L) now else runningSince) else 0L
        val running = runningSince != 0L && now - runningSince >= MIL_GRACE_MS
        if (s.alertMil && v[Field.MIL] == 1 && running && !milFired) {
            milFired = true
            fire(from, now, AlertKind.MIL, AlertSource.CLUSTER, "Engine warning light", "The cluster turned on the MIL", say = "The engine light is on.")
        }

        // Fuel reads high on the side stand, so only trust it upright and moving.
        val fuel = v[Field.FUEL_PCT]
        if (s.alertFuel && fuel != Telemetry.UNKNOWN && speed > 0 && v[Field.SIDE_STAND_DOWN] == 0 && fuel <= s.lowFuelAlertPct && !fuelFired) {
            fuelFired = true
            val range = v[Field.RANGE_KM]
            fire(from, now, AlertKind.FUEL_LOW, AlertSource.PITWALL, "Fuel at $fuel%", if (range > 0) "About ${Units.distText(range, " ")} of range left" else "Range unknown", say = "Fuel is at $fuel percent.")
        }

        // A scooter's bars. It never says whether its stand is down, so they count while it rides.
        val bars = v[Field.FUEL_BARS]
        if (s.alertFuel && bars != Telemetry.UNKNOWN && bars <= s.lowFuelBars) {
            if (speed > 0 && barsLowSince == 0L) barsLowSince = now
            if (speed > 0 && !fuelFired && now - barsLowSince >= LOW_BARS_MS) {
                fuelFired = true
                fire(from, now, AlertKind.FUEL_LOW, AlertSource.PITWALL, lowBarsTitle(bars), LOW_BARS_DETAIL, say = lowBarsSaid(bars))
            }
        } else if (bars != Telemetry.UNKNOWN) barsLowSince = 0

        // Service: once per logged service, when the next one is close.
        val odo = v[Field.ODO_DECI_KM]
        val last = s.serviceLastKm
        if (own && s.alertService && odo != Telemetry.UNKNOWN && last != null && s.serviceAlertedFor != last) {
            val left = (last + s.serviceIntervalKm - odo / 10f).toInt()
            if (left <= SERVICE_WARN_KM) {
                s.serviceAlertedFor = last
                fire(from, now, AlertKind.SERVICE, AlertSource.PITWALL,
                    if (left > 0) "Service due in ${Units.distText(left, " ")}" else "Service due",
                    "At ${Units.distText(odo / 10, " ")} on the odometer")
            }
        }

        // Service by engine hours, for riding the odometer undersells (traffic, idling). Off until the rider sets hours.
        if (own && s.alertService && s.serviceIntervalHours > 0 && s.serviceHoursAlertedFor != s.serviceEngineMs) {
            val h = (com.arunprakashg.pitwall.data.EngineHours.totalMs.longValue - s.serviceEngineMs) / 3_600_000.0
            if (h >= s.serviceIntervalHours) {
                s.serviceHoursAlertedFor = s.serviceEngineMs
                fire(from, now, AlertKind.SERVICE, AlertSource.PITWALL, "Service due by engine hours", "%.0f engine hours since the last service".format(h))
            }
        }

        val faults = v[Field.SENSOR_FAULTS]
        if (faults > 0 && !faultsFired) {
            faultsFired = true
            fire(from, now, AlertKind.SENSOR, AlertSource.CLUSTER, "Sensor fault", "The cluster reports a fault: ${SensorFaults.words(faults)}", say = "The bike reports a sensor fault.")
        } else if (faults == 0) faultsFired = false

        // Pitwall's own speed alert. It chimes only for the real bike, like the notifications.
        SpeedAlert.onFrame(speed, s.speedAlertKmh, chime = from == Source.Bike && !muted) {
            if (from == Source.Bike && !muted) app?.let { Voice.alert(it, Voice.SPEED, "Over ${Units.speed(s.speedAlertKmh)}.") }
        }

        // Keep the cluster's own limit for Settings, which shows it beside the speed alert.
        val clusterLimit = v[Field.OVERSPEED_LIMIT]
        if (from == Source.Bike && clusterLimit > 0 && s.clusterSpeedLimit != clusterLimit) s.clusterSpeedLimit = clusterLimit

        // Over speed: logged once it is over, with how long and how fast. The cluster sends its limit and whether its
        // alert is switched on, both stored settings (docs/RTR310-BLE-PROTOCOL.md), so the speed decides, not the flag.
        if (overSince != 0L && now - overSeen > OVER_GAP_MS) endOver(from, now)
        overSeen = now
        val limitOn = v[Field.OVERSPEED_ON] == 1 && clusterLimit > 0
        if (limitOn && speed > clusterLimit) {
            if (overSince == 0L) { overSince = now; overLimit = clusterLimit }
            overLast = now
            if (speed > overPeak) overPeak = speed
        } else if (overSince != 0L && (!limitOn || speed <= clusterLimit - OVER_CLEAR_KMH)) endOver(from, now)
    }

    private fun endOver(from: Source, now: Long) {
        val ms = overLast - overSince
        if (ms >= OVER_MS) {
            fire(from, now, AlertKind.OVERSPEED, AlertSource.CLUSTER, "Over ${Units.speedText(overLimit, " ")} for ${duration(ms / 1000)}",
                "Peak ${Units.speedText(overPeak, " ")}. The limit is the one set on the cluster.", quiet = true)
        }
        overSince = 0; overPeak = 0
    }

    /** The ignition went off: the cluster said so, or it went quiet while the link kept answering. */
    @Synchronized
    fun onKeyOff(now: Long) {
        if (keyOffAtMs != 0L) return
        if (walkedAtMs != 0L) back(now)   // someone is at the key
        keyOffAtMs = now
        keyReminded = false
    }

    /** The ignition is on again, or the engine is running. */
    @Synchronized
    fun onKeyOn() { keyOffAtMs = 0L; keyReminded = false }

    /** Whether "Got your key?" is still waiting for the rider to walk off, so the link is worth keeping. */
    @Synchronized
    fun keyReminderPending(now: Long): Boolean =
        settings?.alertKeyReminder == true && keyOffAtMs != 0L && !keyReminded && bikeSpeed == 0 && now - keyOffAtMs <= KEY_WATCH_MS

    /**
     * Whether a signal reading would tell us something: the bike is stopped and a rule is waiting for the rider
     * to walk off, or to come back.
     */
    @Synchronized
    fun wantsSignal(now: Long): Boolean {
        val s = settings ?: return false
        if (keyOffAtMs != 0L) return keyReminderPending(now)
        return s.alertWalkedAway && bikeFrameMs != 0L && now - bikeFrameMs <= STREAMING_MS && bikeSpeed == 0
    }

    /** One reading of the link's signal, in dBm. */
    @Synchronized
    fun onSignal(rssi: Int, now: Long) {
        if (!wantsSignal(now)) return
        signal.add(rssi, now)
        if (signal.known && abs(signal.level - loggedLevel) >= 5) {
            loggedLevel = signal.level
            BikeLog.i(TAG, "parked signal ${signal.level} dBm, ${signal.near} beside the bike")
        }
        when {
            walkedAtMs != 0L -> if (signal.isNear) back(now)
            !signal.isFar(now) -> Unit
            keyOffAtMs != 0L -> remindKey()
            bikeRpm > 0 -> Unit   // warming up while the rider opens the gate; if the link drops, that still counts
            else -> walkedOff(now, "The bike's signal is fading and the ignition is still on. Check the key.")
        }
    }

    /**
     * The real bike is out of reach: the link timed out, or it stopped both sending and answering. At key-off
     * the link stays up instead. The signal says whether distance did it; a link that dies at full strength lost
     * its power. Without readings, only a drop straight after a frame counts.
     */
    @Synchronized
    fun onLinkLost(now: Long) {
        val s = settings ?: return
        if (walkedAtMs != 0L) { walkedLinkDown = true; return }
        if (bikeFrameMs == 0L || bikeSpeed > 0) return
        if (keyOffAtMs != 0L) {
            if (keyReminderPending(now) && signal.fading) remindKey()
            return
        }
        val quietMs = now - bikeFrameMs
        val away = if (signal.known) signal.fading && quietMs <= DROP_MS else quietMs <= STREAMING_MS
        if (!s.alertWalkedAway || !away) return
        walkedOff(now, "The link dropped with the cluster still on. Check the key.")
        walkedLinkDown = true
    }

    private fun walkedOff(now: Long, detail: String) {
        walkedAtMs = now
        walkedLinkDown = false
        walkedAlertId = 0L
        fire(Source.Bike, now, AlertKind.WALKED_AWAY, AlertSource.PITWALL, "Walked away, ignition on", detail) { walkedAlertId = it }
    }

    /** Not logged with the alerts: it comes on every stop and says nothing about the bike. */
    private fun remindKey() {
        keyReminded = true
        nudge(AlertKind.KEY_REMINDER, "Got your key?", "You're walking away from the bike. It can't tell whether the key is still in.")
    }

    /** Not logged either: it is about the rider, not the bike. */
    private fun remindBreak(minutes: Int) =
        nudge(AlertKind.BREAK_REMINDER, "Time for a break?", "$minutes min of riding since your last stop.")

    /** A reminder that stays out of the alert history. */
    private fun nudge(kind: String, title: String, detail: String) {
        val a = app ?: return
        BikeLog.i(TAG, "$kind: $title")
        Automations.alert(a, false, kind, title, detail)
        if (muted) return
        notify(a, kind.hashCode(), title, detail)
        WearBridge.alert(a, kind)
    }

    /** Forget the bike's last frame and any walk-away; flows start from a fresh app. */
    @Synchronized
    internal fun forgetLink() {
        bikeFrameMs = 0L; bikeSpeed = 0; bikeRpm = 0
        signal.reset(); loggedLevel = 0
        breaks.reset()
        keyOffAtMs = 0L; keyReminded = false
        walkedAtMs = 0L; walkedLinkDown = false; walkedAlertId = 0L
    }

    /** The rider is back after a walk-away, and the alert says how long it took. */
    private fun back(now: Long) {
        val mins = (now - walkedAtMs) / 60_000
        walkedAtMs = 0L
        walkedLinkDown = false
        val id = walkedAlertId
        val a = app ?: return
        if (id == 0L) return
        scope.launch {
            runCatching { PitwallDb.get(a).garage().setAlertDetail(id, if (mins < 1) "You were back within a minute" else "You were back in $mins min") }
        }
    }

    /**
     * A fill-up spotted from the gauge goes straight into the Fuel log, marked as detected so the
     * rider can correct the litres or remove it. A fill-up logged by hand in the last half hour
     * means they got there first; it takes the gauge's readings, which with their litres say what 1% holds.
     */
    private fun logFillUp(s: Settings, j: FuelJump.Jump, odoDeciKm: Int) {
        val a = app ?: return
        scope.launch {
            runCatching {
                val garage = PitwallDb.get(a).garage()
                val bike = com.arunprakashg.pitwall.data.Bikes.current(a)
                garage.fillUps().first().firstOrNull { !it.auto && j.atMs - it.atMs in 0..MANUAL_WINDOW_MS }?.let { typed ->
                    if (typed.toPct == null && typed.bikeId == bike) garage.update(typed.copy(fromPct = j.fromPct, toPct = j.toPct))
                    return@runCatching
                }
                // The rider's usual fuel at its price; they can pick another on the fill-up. No price of theirs yet, no price here.
                val usual = s.usualFuel
                val price = FuelPrice.current(s, garage.lastPriced(usual).first())
                garage.insert(FillUp(
                    atMs = j.atMs, odoKm = odoDeciKm.takeIf { it != Telemetry.UNKNOWN }?.let { it / 10.0 },
                    litres = j.litres, pricePerLitre = price.perLitre.takeIf { price.source != FuelPrice.Source.Default }, full = j.full, auto = true,
                    fuel = usual, fromPct = j.fromPct, toPct = j.toPct, bikeId = bike,
                ))
                BikeLog.i(TAG, "fill-up logged: ${j.fromPct}% to ${j.toPct}%, ${j.litres} L")
            }.onFailure { BikeLog.w(TAG, "fill-up not logged: $it") }
        }
    }

    private fun duration(secs: Long) = if (secs < 60) "$secs s" else "${secs / 60} min ${secs % 60} s"

    /** Keep an alert in the history and tell automations. Unless it is [quiet], also notify, buzz the watch and [say] it. */
    private fun fire(from: Source, now: Long, kind: String, src: String, title: String, detail: String, quiet: Boolean = false, say: String? = null, onSaved: ((Long) -> Unit)? = null) {
        val a = app ?: return
        val origin = if (from == Source.Demo) RideOrigin.DEMO else RideOrigin.BIKE
        val rideId = Recorder.currentRideId
        val bike = if (from == Source.Demo) null else com.arunprakashg.pitwall.data.Bikes.current(a)
        BikeLog.i(TAG, "$kind ($origin): $title")
        scope.launch {
            runCatching { PitwallDb.get(a).garage().insert(AlertEvent(atMs = now, kind = kind, source = src, origin = origin, title = title, detail = detail, rideId = rideId, bikeId = bike)) }
                .onSuccess { onSaved?.invoke(it) }
        }
        Automations.alert(a, from == Source.Demo, kind, title, detail)
        if (muted || quiet) return
        if (from == Source.Bike) {
            notify(a, kind.hashCode(), title, detail)
            if (say != null) Voice.alert(a, kind, say)
        }
        WearBridge.alert(a, kind)
    }

    /** Something about another rider in a group ride. Not an alert about this bike, so it isn't logged with them. */
    internal fun groupAlert(a: Context, text: String) {
        if (!muted) notify(a, text.hashCode(), "Group ride", text)
    }

    /** A rider told the group something. The cockpit shows it by itself, so there it's only the buzz. */
    internal fun groupSignal(a: Context, text: String, inCockpit: Boolean) {
        if (muted) return
        if (!inCockpit) return notify(a, text.hashCode(), "Group ride", text)
        runCatching { a.getSystemService(VibratorManager::class.java).defaultVibrator.vibrate(VibrationEffect.createOneShot(400, VibrationEffect.DEFAULT_AMPLITUDE)) }
    }

    /** Takes down the notification of an alert that is dealt with. */
    internal fun clearNotice(a: Context, kind: String) {
        runCatching { a.getSystemService(NotificationManager::class.java).cancel(noticeId(kind.hashCode())) }
    }

    private fun noticeId(id: Int) = 100 + (id and 0xFFFF)

    private fun notify(a: Context, id: Int, title: String, text: String) {
        val n = NotificationCompat.Builder(a, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_pitwall)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .apply { if (id == AlertKind.CHAIN_LUBE.hashCode()) ChainActions.addTo(this, a) }
            .build()
        runCatching { a.getSystemService(NotificationManager::class.java).notify(noticeId(id), n) }
    }
}
