package com.arunprakashg.pitwall.data

import android.content.Context
import com.arunprakashg.pitwall.protocol.Learn
import com.arunprakashg.pitwall.protocol.ModelProfile
import com.arunprakashg.pitwall.protocol.Models
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Process-wide live state. The BLE service writes it, the UI and logger read it. */
object BikeRepository {
    internal val stateFlow = MutableStateFlow(BikeState())
    internal val linkFlow = MutableStateFlow(LinkState.NOT_PAIRED)
    internal val recordingFlow = MutableStateFlow(false)
    internal val modelFlow = MutableStateFlow(Models.DEFAULT)

    val state: StateFlow<BikeState> = stateFlow.asStateFlow()
    val link: StateFlow<LinkState> = linkFlow.asStateFlow()
    /** True while a ride is being written to disk. */
    val recording: StateFlow<Boolean> = recordingFlow.asStateFlow()
    /** The bike model the rider picked; the screens name it, and the link takes its key from it. */
    val model: StateFlow<ModelProfile> = modelFlow.asStateFlow()
}

/**
 * Small SharedPreferences wrapper for user settings. The rider's choices hold for every bike; what was logged,
 * measured or sent for one bike ([PER_BIKE]) is that bike's, and reads as the active one's.
 */
class Settings(context: Context) {
    private val p = context.applicationContext.getSharedPreferences("rtr310", Context.MODE_PRIVATE)

    init {
        // Updated from a version that kept one of each for every bike: they go to the bike in use.
        if (bikeId > 0 && !p.getBoolean(SPLIT_BY_BIKE, false)) handOver(bikeId)
    }

    private fun handOver(to: Long) = synchronized(PER_BIKE) {
        if (p.getBoolean(SPLIT_BY_BIKE, false)) return@synchronized
        PerBike.give(p, to) { it in PER_BIKE || it.startsWith("launch_best_") || it.startsWith("launch_trace_") }
        p.edit().putBoolean(SPLIT_BY_BIKE, true).apply()
    }

    /** The active bike's own [key]. */
    private fun own(key: String) = PerBike.key(key, bikeId)

    /** Bluetooth address of the associated bike, null if not paired. */
    var bikeAddress: String?
        get() = p.getString("bike_address", null)
        set(v) = p.edit().putString("bike_address", v).apply()

    var bikeName: String?
        get() = p.getString("bike_name", null)
        set(v) = p.edit().putString("bike_name", v).apply()

    /** The active bike's row in the bike table ([Bikes]); 0 before there is one. */
    var bikeId: Long
        get() = p.getLong("bike_id", 0)
        set(v) {
            if (v > 0) handOver(v)
            p.edit().putLong("bike_id", v).apply()
        }

    /** Every bike paired on this phone, kept by [Bikes] so presence and the fast scan can watch them all. */
    var pairedAddresses: Set<String>
        get() = p.getStringSet("paired_addresses", null)?.toSet() ?: setOfNotNull(bikeAddress)
        set(v) = p.edit().putStringSet("paired_addresses", v).apply()

    /** Which bike model the app is talking to ([Models]); the RTR 310 until the rider picks another. */
    var modelId: String
        get() = p.getString("model_id", Models.DEFAULT.id) ?: Models.DEFAULT.id
        set(v) {
            p.edit().putString("model_id", v).apply()
            BikeRepository.modelFlow.value = Models.byId(v)
        }

    val model: ModelProfile get() = Models.byId(modelId)

    /**
     * What the rider has checked on the active bike, a [modelId], in "Teach Twistgrip your bike". It was once kept
     * for the model alone, and is read from there until [handOverLearned] has run.
     */
    fun learn(modelId: String = this.modelId): Learn.Results =
        Learn.Results.parse(p.getString(own("learn_$modelId"), null) ?: p.getString("learn_$modelId", null))

    fun setLearn(r: Learn.Results, modelId: String = this.modelId) {
        p.edit().putString(own("learn_$modelId"), r.serialise()).apply()
    }

    /** What was checked for a model alone goes to each of [bikes] of that model, so a bike added later starts afresh. */
    internal fun handOverLearned(bikes: List<com.arunprakashg.pitwall.data.bikes.Bike>) {
        val edit = p.edit()
        for ((model, same) in bikes.groupBy { it.modelId }) {
            val shared = p.getString("learn_$model", null) ?: continue
            same.map { PerBike.key("learn_$model", it.id) }.filterNot { p.contains(it) }.forEach { edit.putString(it, shared) }
            edit.remove("learn_$model")
        }
        edit.apply()
    }

    /** Record rides to CSV/GPX. */
    var rideLogging: Boolean
        get() = p.getBoolean("ride_logging", true)
        set(v) = p.edit().putBoolean("ride_logging", v).apply()

    /** Add GPS to ride logs (needs location permission). */
    var gpsLogging: Boolean
        get() = p.getBoolean("gps_logging", true)
        set(v) = p.edit().putBoolean("gps_logging", v).apply()

    var alertIndicator: Boolean
        get() = p.getBoolean("alert_indicator", true)
        set(v) = p.edit().putBoolean("alert_indicator", v).apply()

    var alertBattery: Boolean
        get() = p.getBoolean("alert_battery", true)
        set(v) = p.edit().putBoolean("alert_battery", v).apply()

    var alertMil: Boolean
        get() = p.getBoolean("alert_mil", true)
        set(v) = p.edit().putBoolean("alert_mil", v).apply()

    var alertFuel: Boolean
        get() = p.getBoolean("alert_fuel", true)
        set(v) = p.edit().putBoolean("alert_fuel", v).apply()

    var alertEngine: Boolean
        get() = p.getBoolean("alert_engine", true)
        set(v) = p.edit().putBoolean("alert_engine", v).apply()

    var alertTyre: Boolean
        get() = p.getBoolean(KEY_ALERT_TYRE, true)
        set(v) = p.edit().putBoolean(KEY_ALERT_TYRE, v).apply()

    /** Pressure under this, in psi, raises the low-tyre alert. */
    var tyreLowPsi: Int
        get() = p.getInt(KEY_TYRE_LOW_PSI, TYRE_LOW_PSI)
        set(v) = p.edit().putInt(KEY_TYRE_LOW_PSI, v).apply()

    /** How the active bike is painted on the Garage, as `BikeLook` writes it; null until the rider changes it. */
    var bikeLook: String?
        get() = p.getString(own(KEY_BIKE_LOOK), null)
        set(v) = p.edit().putString(own(KEY_BIKE_LOOK), v).apply()

    /** How bike [id] is painted, active or not. */
    fun bikeLookOf(id: Long): String? = p.getString(PerBike.key(KEY_BIKE_LOOK, id), null)

    /** Every bike's look, the forgotten ones' too: theirs comes back with them. */
    internal fun everyBikeLook(): List<String> = p.all.filterKeys { it == KEY_BIKE_LOOK || it.startsWith("$KEY_BIKE_LOOK:") }.values.filterIsInstance<String>()

    /** Odometer km when the chain was last lubed; null = never logged. Kept beside [chainLubes], as it is read on every frame. */
    val chainLubeKm: Float?
        get() = p.getFloat(own("chain_lube_km"), -1f).takeIf { it >= 0 }

    /** Every chain lube the rider logged, the latest first. A version before the list kept only the last one's odometer. */
    var chainLubes: List<Lube>
        get() = p.getString(own("chain_lubes"), null)?.let(Lube::parse) ?: listOfNotNull(chainLubeKm?.let { Lube(0, it.toDouble()) })
        set(v) {
            val all = v.sortedByDescending { it.km }
            p.edit().putString(own("chain_lubes"), Lube.write(all)).putFloat(own("chain_lube_km"), all.firstOrNull()?.km?.toFloat() ?: -1f).apply()
        }

    var chainLubeIntervalKm: Int
        get() = p.getInt(own("chain_lube_interval"), 500)
        set(v) = p.edit().putInt(own("chain_lube_interval"), v).apply()

    /** The lube the chain alert last fired for, so it fires once per interval. */
    var chainAlertedFor: Float
        get() = p.getFloat(own("chain_alerted_for"), -1f)
        set(v) = p.edit().putFloat(own("chain_alerted_for"), v).apply()

    /** Odometer km to remind about the chain again, after "Remind me in 50 km"; -1 = not asked. */
    var chainRemindAtKm: Float
        get() = p.getFloat(own("chain_remind_at"), -1f)
        set(v) = p.edit().putFloat(own("chain_remind_at"), v).apply()

    /** Engine hours at the last service; the Health card shows hours since. */
    var serviceEngineMs: Long
        get() = p.getLong(own("service_engine_ms"), 0L)
        set(v) = p.edit().putLong(own("service_engine_ms"), v).apply()

    /** Remind after this many engine hours since the last service; 0 = off. */
    var serviceIntervalHours: Int
        get() = p.getInt(own("service_interval_hours"), 0)
        set(v) = p.edit().putInt(own("service_interval_hours"), v).apply()

    /** The service ([serviceEngineMs]) the hours reminder last fired for. */
    var serviceHoursAlertedFor: Long
        get() = p.getLong(own("service_hours_alerted_for"), -1L)
        set(v) = p.edit().putLong(own("service_hours_alerted_for"), v).apply()

    var alertService: Boolean
        get() = p.getBoolean("alert_service", true)
        set(v) = p.edit().putBoolean("alert_service", v).apply()

    /** The logged service the service-due alert last fired for, so it fires once per interval. */
    var serviceAlertedFor: Float
        get() = p.getFloat(own("service_alerted_for"), -1f)
        set(v) = p.edit().putFloat(own("service_alerted_for"), v).apply()

    /** A break up to this many minutes long (fuel, tea) keeps the ride going instead of starting a new one. 0 is off. */
    var joinStopMin: Int
        get() = p.getInt("join_stop_min", 30)
        set(v) = p.edit().putInt("join_stop_min", v).apply()

    /** The logbook's fuel figures were recounted once the way they are counted now. The key moves on when that changes. */
    var fuelRecounted: Boolean
        get() = p.getBoolean("fuel_recounted_2", false)
        set(v) = p.edit().putBoolean("fuel_recounted_2", v).apply()

    /** The logbook was swept once for rides split by a stop. */
    var stopsMerged: Boolean
        get() = p.getBoolean("stops_merged", false)
        set(v) = p.edit().putBoolean("stops_merged", v).apply()

    /** Show miles and mph instead of km and km/h. Stored values stay metric. */
    var miles: Boolean
        get() = p.getBoolean("miles", false)
        set(v) { p.edit().putBoolean("miles", v).apply(); Units.set(v) }

    /** Show times as 16:29 instead of 4:29 PM. */
    var clock24: Boolean
        get() = p.getBoolean("clock_24h", false)
        set(v) { p.edit().putBoolean("clock_24h", v).apply(); Clock.set(v) }

    /**
     * Watch for the bike with a system-level scan limited to its address, so a locked phone in a pocket links within
     * seconds of the ignition. Costs a little battery while the bike is not connected, so it is off until the rider turns it on. Needs [autoConnect].
     */
    var fastConnect: Boolean
        get() = p.getBoolean("fast_connect", false)
        set(v) = p.edit().putBoolean("fast_connect", v).apply()

    /** Link to the bike whenever it turns on. Off, the app links only when asked. */
    var autoConnect: Boolean
        get() = p.getBoolean("auto_connect", true)
        set(v) = p.edit().putBoolean("auto_connect", v).apply()

    /** When the rider last looked at Alerts; newer alerts count as new. */
    var alertsSeenMs: Long
        get() = p.getLong("alerts_seen_ms", 0L)
        set(v) = p.edit().putLong("alerts_seen_ms", v).apply()

    /** Odometer at the last service, in km; null until the rider logs one. */
    var serviceLastKm: Float?
        get() = p.getFloat(own("service_last_km"), -1f).takeIf { it >= 0f }
        set(v) = p.edit().putFloat(own("service_last_km"), v ?: -1f).apply()

    /** When the last service was logged. */
    var serviceLastMs: Long
        get() = p.getLong(own("service_last_ms"), 0L)
        set(v) = p.edit().putLong(own("service_last_ms"), v).apply()

    /** Kilometres between services. The cluster sends only a due flag, so the distance is counted here. */
    var serviceIntervalKm: Int
        get() = p.getInt(own("service_interval_km"), 5_000)
        set(v) = p.edit().putInt(own("service_interval_km"), v).apply()

    /** Run the bundled demo ride instead of (or before) pairing a bike. */
    var demoBike: Boolean
        get() = p.getBoolean("demo_bike", false)
        set(v) = p.edit().putBoolean("demo_bike", v).apply()

    /** Broadcast ride events to automation apps; see [com.arunprakashg.pitwall.surfaces.Automations]. */
    var automationEvents: Boolean
        get() = p.getBoolean("automation_events", false)
        set(v) = p.edit().putBoolean("automation_events", v).apply()

    /** Calls: an incoming call on the cluster while the phone rings. [labsCaller] adds who it is. */
    var callsOnCluster: Boolean
        get() = p.getBoolean("calls_on_cluster", false)
        set(v) = p.edit().putBoolean("calls_on_cluster", v).apply()

    /** Calls: answer or reject from the handlebar switch. */
    var clusterHandlebar: Boolean
        get() = p.getBoolean("cluster_handlebar", false)
        set(v) = p.edit().putBoolean("cluster_handlebar", v).apply()

    /** Calls: the missed-call count on the cluster. */
    var clusterMissed: Boolean
        get() = p.getBoolean("cluster_missed", false)
        set(v) = p.edit().putBoolean("cluster_missed", v).apply()

    /** The handlebar voice button opens the phone's assistant. */
    var clusterVoice: Boolean
        get() = p.getBoolean("cluster_voice", false)
        set(v) = p.edit().putBoolean("cluster_voice", v).apply()

    /** The last button the bike sent, when, and why it did nothing (empty when it was passed on). See LastButton. */
    var lastButton: String
        get() = p.getString("last_button", "") ?: ""
        set(v) = p.edit().putString("last_button", v).apply()
    var lastButtonMs: Long
        get() = p.getLong("last_button_ms", 0L)
        set(v) = p.edit().putLong("last_button_ms", v).apply()
    var lastButtonProblem: String
        get() = p.getString("last_button_problem", "") ?: ""
        set(v) = p.edit().putString("last_button_problem", v).apply()

    /** Media volume in a Bluetooth helmet follows the bike's speed. */
    var helmetVolume: Boolean
        get() = p.getBoolean("helmet_volume", false)
        set(v) = p.edit().putBoolean("helmet_volume", v).apply()

    /** The headset whose volume follows the speed. Null until the rider picks one, or rides with one. */
    var helmetHeadset: com.arunprakashg.pitwall.audio.Headset?
        get() = p.getString("helmet_name", null)?.let { com.arunprakashg.pitwall.audio.Headset(it, p.getString("helmet_address", null).orEmpty()) }
        set(v) = p.edit().putString("helmet_name", v?.name).putString("helmet_address", v?.address).apply()

    /** Media volume in percent at or below [helmetSpeedLow]. */
    var helmetVolumeMin: Int
        get() = p.getInt("helmet_volume_min", 40)
        set(v) = p.edit().putInt("helmet_volume_min", v).apply()

    /** Media volume in percent at or above [helmetSpeedHigh]. */
    var helmetVolumeMax: Int
        get() = p.getInt("helmet_volume_max", 80)
        set(v) = p.edit().putInt("helmet_volume_max", v).apply()

    var helmetSpeedLow: Int
        get() = p.getInt("helmet_speed_low", 30)
        set(v) = p.edit().putInt("helmet_speed_low", v).apply()

    var helmetSpeedHigh: Int
        get() = p.getInt("helmet_speed_high", 90)
        set(v) = p.edit().putInt("helmet_speed_high", v).apply()

    /**
     * The rider's one name, up to 40 characters: the greeting, groups, and (cut to 17 plain letters at send time)
     * the cluster's WELCOME line. Change it through [com.arunprakashg.pitwall.account.RiderName].
     */
    var riderName: String
        get() = p.getString("rider_name", "") ?: ""
        set(v) = p.edit().putString("rider_name", v).apply()

    /** A name change the group server hasn't had yet. */
    var riderNamePending: Boolean
        get() = p.getBoolean("rider_name_pending", false)
        set(v) = p.edit().putBoolean("rider_name_pending", v).apply()

    /** The one-time merge of the old rider and group names has run. */
    var namesMerged: Boolean
        get() = p.getBoolean("names_merged", false)
        set(v) = p.edit().putBoolean("names_merged", v).apply()

    /** The rider name the bike was last sent; null before the first switch-on. */
    var sentRiderName: String?
        get() = p.getString(own("sent_rider_name"), null)
        set(v) = p.edit().putString(own("sent_rider_name"), v).apply()

    /** The Labs switch older versions had over these three. Only read, so an update sends nothing the rider had held back with it. */
    private val oldLabsOn: Boolean get() = p.getBoolean("labs_on", false)

    /** A line of the rider's own on the cluster at switch-on. */
    var labsMessage: Boolean
        get() = p.getBoolean("message_on_cluster", oldLabsOn && p.getBoolean("labs_message", false))
        set(v) = p.edit().putBoolean("message_on_cluster", v).apply()

    var customMessage: String
        get() = p.getString("custom_message", "Ride safe") ?: "Ride safe"
        set(v) = p.edit().putString("custom_message", v).apply()

    var sentMessage: String?
        get() = p.getString(own("sent_message"), null)
        set(v) = p.edit().putString(own("sent_message"), v).apply()

    /** When the bike last started and stopped talking (wall time, ms; 0 = never). */
    var linkStartMs: Long
        get() = p.getLong(own("link_start_ms"), 0L)
        set(v) = p.edit().putLong(own("link_start_ms"), v).apply()

    var linkEndMs: Long
        get() = p.getLong(own("link_end_ms"), 0L)
        set(v) = p.edit().putLong(own("link_end_ms"), v).apply()

    /** Frames written to the bike on [sentDay] (ISO date). */
    var sentDay: String?
        get() = p.getString("sent_day", null)
        set(v) = p.edit().putString("sent_day", v).apply()

    var sentCount: Int
        get() = p.getInt("sent_count", 0)
        set(v) = p.edit().putInt("sent_count", v).apply()

    /** Google Maps turn distance and direction on the cluster. Needs notification access. */
    var labsNav: Boolean
        get() = p.getBoolean("nav_on_cluster", oldLabsOn && p.getBoolean("labs_nav", false))
        set(v) = p.edit().putBoolean("nav_on_cluster", v).apply()

    /** The next turn of the route file being followed, on the cluster. Needs no notification access. */
    var labsRoute: Boolean
        get() = p.getBoolean("route_on_cluster", false)
        set(v) = p.edit().putBoolean("route_on_cluster", v).apply()

    /** The playing track on the cluster. Needs notification access. */
    var labsMusic: Boolean
        get() = p.getBoolean("music_on_cluster", oldLabsOn && p.getBoolean("labs_music", false))
        set(v) = p.edit().putBoolean("music_on_cluster", v).apply()

    /** The caller's name on the cluster instead of "Call". Needs notification access, and a call switch that shows calls. */
    var labsCaller: Boolean
        get() = p.getBoolean("caller_name_on_cluster", false)
        set(v) = p.edit().putBoolean("caller_name_on_cluster", v).apply()

    /** WhatsApp calls on the cluster, and the handlebar buttons for them. Needs notification access, and no call switch. */
    var labsWhatsApp: Boolean
        get() = p.getBoolean("whatsapp_on_cluster", false)
        set(v) = p.edit().putBoolean("whatsapp_on_cluster", v).apply()

    /** Asks after a hard knock and a sudden stop. See [com.arunprakashg.pitwall.alerts.CrashCheck]. */
    var crashCheck: Boolean
        get() = p.getBoolean("crash_check", false)
        set(v) = p.edit().putBoolean("crash_check", v).apply()

    /** Something on the Experimental page reads notifications. */
    val wantsNotificationAccess: Boolean get() = labsNav || labsMusic || labsCaller || labsWhatsApp

    /** How many of the Experimental page's switches are on. */
    val experimentsOn: Int get() = listOf(crashCheck, labsNav, labsRoute, labsMusic, labsCaller, labsWhatsApp, labsMessage).count { it }

    /** Last month's cards that have been opened, "2026-11/3" for bike 3, so Insights stops offering them. */
    var monthCardsOpened: Set<String>
        get() = p.getStringSet("month_cards_opened", null)?.toSet() ?: emptySet()
        set(v) = p.edit().putStringSet("month_cards_opened", v).apply()

    /** Year cards that have been opened, "2026/3" for bike 3, or "2026 so far/3" before the year was over. */
    var yearCardsOpened: Set<String>
        get() = p.getStringSet("year_cards_opened", null)?.toSet() ?: emptySet()
        set(v) = p.edit().putStringSet("year_cards_opened", v).apply()

    /** Cockpit layout name: Full or Focus. */
    var cockpitLayout: String
        get() = p.getString("cockpit_layout", "Full") ?: "Full"
        set(v) = p.edit().putString("cockpit_layout", v).apply()

    /** Cockpit theme name: Night, Sunlight or Auto. Installs from before Auto kept a Sunlight on/off. */
    var cockpitTheme: String
        get() = p.getString("cockpit_theme", null) ?: if (p.getBoolean("cockpit_sunlight", false)) "Sunlight" else "Night"
        set(v) = p.edit().putString("cockpit_theme", v).remove("cockpit_sunlight").apply()

    /** Economy unit name: KmPerLitre or LitresPer100Km. */
    var economyUnit: String
        get() = p.getString("economy_unit", "KmPerLitre") ?: "KmPerLitre"
        set(v) = p.edit().putString("economy_unit", v).apply()

    /** The price per litre the rider set for their usual fuel; null until they do. A newer priced fill-up of it wins. */
    var fuelPrice: Double?
        get() = fuelPriceSet(usualFuel)?.first
        set(v) { if (v != null) setFuelPrice(usualFuel, v) }

    /** When [fuelPrice] was set. */
    val fuelPriceAtMs: Long get() = fuelPriceSet(usualFuel)?.second ?: 0

    /** A price per litre the rider typed for [fuel], and when. E20's keeps the keys the one price always had. */
    fun fuelPriceSet(fuel: String): Pair<Double, Long>? {
        val (k, at) = fuelPriceKeys(fuel)
        return p.getString(k, null)?.toDoubleOrNull()?.let { it to p.getLong(at, 0) }
    }

    fun setFuelPrice(fuel: String, v: Double) {
        val (k, at) = fuelPriceKeys(fuel)
        p.edit().putString(k, v.toString()).putLong(at, System.currentTimeMillis()).apply()
    }

    private fun fuelPriceKeys(fuel: String) =
        if (fuel == com.arunprakashg.pitwall.data.garage.FillUp.E20) "fuel_price" to "fuel_price_at_ms" else "fuel_price:$fuel" to "fuel_price_at_ms:$fuel"

    /** The bikes whose measured gauge the rider switched off, by id; see [GaugePoint]. */
    var gaugeOff: Set<Long>
        get() = p.getStringSet("gauge_off", null)?.mapNotNullTo(HashSet()) { it.toLongOrNull() } ?: emptySet()
        set(v) = p.edit().putStringSet("gauge_off", v.mapTo(HashSet()) { it.toString() }).apply()

    /** The gauges [GaugePoint] had in use last, by bike id: "3=0.096/4" is 0.096 L for 1%, from 4 fill-ups. */
    var gaugePoints: Map<Long, GaugePoint.Point>
        get() = p.getStringSet("gauge_points", null).orEmpty()
            .mapNotNull { s -> runCatching { s.split('=', '/').let { (id, litres, n) -> id.toLong() to GaugePoint.Point(litres.toDouble(), n.toInt()) } }.getOrNull() }.toMap()
        set(v) = p.edit().putStringSet("gauge_points", v.mapTo(HashSet()) { (id, g) -> "$id=${g.litres}/${g.fillUps}" }).apply()

    /** The fuel the rider usually buys. A fill-up spotted from the gauge is logged as this, and rides are costed at its price. */
    var usualFuel: String
        get() = p.getString("usual_fuel", null) ?: com.arunprakashg.pitwall.data.garage.FillUp.E20
        set(v) = p.edit().putString("usual_fuel", v).apply()

    /** Fuels the rider named, beyond E20, XP95 and XP100, in the order they were added. */
    var customFuels: List<String>
        get() = p.getString("custom_fuels", "").orEmpty().split('\n').filter { it.isNotBlank() }
        set(v) = p.edit().putString("custom_fuels", v.joinToString("\n")).apply()

    /** Seconds an indicator may blink above 15 km/h before Pitwall pings; one of [INDICATOR_S_STEPS]. */
    var indicatorAlertS: Int
        get() = p.getInt(KEY_INDICATOR_S, 25)
        set(v) = p.edit().putInt(KEY_INDICATOR_S, v).apply()

    /** The low-fuel alert fires at or below this, read upright; one of [LOW_FUEL_STEPS]. */
    var lowFuelAlertPct: Int
        get() = p.getInt(KEY_LOW_FUEL_PCT, 10)
        set(v) = p.edit().putInt(KEY_LOW_FUEL_PCT, v).apply()

    /** The same on a scooter, which sends its fuel in bars; one of [LOW_FUEL_BARS_STEPS]. */
    var lowFuelBars: Int
        get() = p.getInt("alert_low_fuel_bars", 1)
        set(v) = p.edit().putInt("alert_low_fuel_bars", v).apply()

    fun int(key: String, default: Int) = p.getInt(key, default)
    fun setInt(key: String, v: Int) = p.edit().putInt(key, v).apply()

    /** The phone chimes and the cockpit flashes at this speed, in km/h; 0 = off. */
    var speedAlertKmh: Int
        get() = p.getInt("speed_alert_kmh", DEFAULT_SPEED_ALERT_KMH)
        set(v) = p.edit().putInt("speed_alert_kmh", v).apply { if (v > 0) putInt("speed_alert_last_kmh", v) }.apply()

    /** The last speed the alert was set to while on, so switching it back on returns to it. */
    val speedAlertLastKmh: Int
        get() = p.getInt("speed_alert_last_kmh", p.getInt("speed_alert_kmh", 0).takeIf { it > 0 } ?: DEFAULT_SPEED_ALERT_KMH)

    /** The cluster's own over-speed limit, as the bike last sent it; null until it has. Only the bike can change it. */
    var clusterSpeedLimit: Int?
        get() = p.getInt(own("cluster_speed_limit"), -1).takeIf { it > 0 }
        set(v) = p.edit().putInt(own("cluster_speed_limit"), v ?: -1).apply()

    /** The first-run screens are done (or were skipped for the demo). */
    var onboarded: Boolean
        get() = p.getBoolean("onboarded", false)
        set(v) = p.edit().putBoolean("onboarded", v).apply()

    /** Accent name from the design system: Volt, Ignition, Ice or Chrome. */
    var accent: String
        get() = p.getString("accent", "Volt") ?: "Volt"
        set(v) = p.edit().putString("accent", v).apply()

    /** Where the shift lights flash; they fill over the 2,660 rpm below it. */
    var shiftRpm: Int
        get() = p.getInt("shift_rpm", DEFAULT_SHIFT_RPM)
        set(v) = p.edit().putInt("shift_rpm", v).apply()

    /** The cruising speed (km/h) on [bike] where [sweetKmh] was found, whichever bike is active; 0 until it was. */
    fun sweetKmh(bike: Long?): Int = p.getInt(PerBike.key("sweet_kmh", bike ?: bikeId), 0)
    fun setSweetKmh(bike: Long?, v: Int) = p.edit().putInt(PerBike.key("sweet_kmh", bike ?: bikeId), v).apply()

    /** The cruising speed (km/h) where the rider's own gauge data says economy peaks; 0 until Insights has found one. */
    var sweetKmh: Int
        get() = sweetKmh(null)
        set(v) = setSweetKmh(null, v)

    /** Keep the phone awake while the cockpit is open. */
    var keepScreenOn: Boolean
        get() = p.getBoolean("keep_screen_on", true)
        set(v) = p.edit().putBoolean("keep_screen_on", v).apply()

    var alertStand: Boolean
        get() = p.getBoolean(KEY_ALERT_STAND, true)
        set(v) = p.edit().putBoolean(KEY_ALERT_STAND, v).apply()

    var alertWalkedAway: Boolean
        get() = p.getBoolean(KEY_ALERT_WALKED_AWAY, true)
        set(v) = p.edit().putBoolean(KEY_ALERT_WALKED_AWAY, v).apply()

    /** "Got your key?" on every stop. Off until the rider asks for it: the bike can't tell when it isn't needed. */
    var alertKeyReminder: Boolean
        get() = p.getBoolean(KEY_ALERT_KEY_REMINDER, false)
        set(v) = p.edit().putBoolean(KEY_ALERT_KEY_REMINDER, v).apply()

    /** A nudge after [breakReminderMin] of riding without a real stop. Off until the rider asks for it. */
    var alertBreak: Boolean
        get() = p.getBoolean(KEY_ALERT_BREAK, false)
        set(v) = p.edit().putBoolean(KEY_ALERT_BREAK, v).apply()

    /** One of [BREAK_MIN_STEPS]. */
    var breakReminderMin: Int
        get() = p.getInt(KEY_BREAK_MIN, 90)
        set(v) = p.edit().putInt(KEY_BREAK_MIN, v).apply()

    /** Alerts read out in the phone's own voice; see [com.arunprakashg.pitwall.alerts.Voice]. */
    var voiceOn: Boolean
        get() = p.getBoolean("voice_on", false)
        set(v) = p.edit().putBoolean("voice_on", v).apply()

    /** Asks a weather service about rain at switch-on; see [com.arunprakashg.pitwall.alerts.RainCheck]. */
    var rainCheck: Boolean
        get() = p.getBoolean("rain_check", false)
        set(v) = p.edit().putBoolean("rain_check", v).apply()

    /** Spoken only while a headset is connected, so nothing is said out loud at a traffic light. */
    var voiceHeadsetOnly: Boolean
        get() = p.getBoolean("voice_headset_only", true)
        set(v) = p.edit().putBoolean("voice_headset_only", v).apply()

    /** The engine-temperature offset the rider confirmed with a cold-start check; null until then. */
    var engineTempOffset: Int?
        get() = p.getInt(own("engine_temp_offset"), -1).takeIf { it > 0 }
        set(v) = p.edit().putInt(own("engine_temp_offset"), v ?: -1).apply()

    /** That check, as "atMs:raw:airC", so Health can say what it was based on; empty until one ran. */
    var engineTempCheck: String
        get() = p.getString(own("engine_temp_check"), "") ?: ""
        set(v) = p.edit().putString(own("engine_temp_check"), v).apply()

    /** The last fuel reading upright and on the side stand, so a jump between them can be compared like with like. -1 = none. */
    /** Multiplier that makes the fuel-burn estimate agree with the gauge; see FuelFlow.fit. */
    var fuelScale: Float
        get() = p.getFloat(own("fuel_scale"), 1f)
        set(v) = p.edit().putFloat(own("fuel_scale"), v).apply()

    /** How many rides the current [fuelScale] was fitted from; 0 = not calibrated. */
    var fuelScaleRides: Int
        get() = p.getInt(own("fuel_scale_rides"), 0)
        set(v) = p.edit().putInt(own("fuel_scale_rides"), v).apply()

    var fuelBaselineUpright: Int
        get() = p.getInt(own("fuel_base_upright"), -1)
        set(v) = p.edit().putInt(own("fuel_base_upright"), v).apply()
    var fuelBaselineStand: Int
        get() = p.getInt(own("fuel_base_stand"), -1)
        set(v) = p.edit().putInt(own("fuel_base_stand"), v).apply()

    /** A switch by its key, for screens that list rules generically; [default] until the rider sets it. */
    fun flag(key: String, default: Boolean = true): Boolean = p.getBoolean(key, default)
    fun setFlag(key: String, v: Boolean) = p.edit().putBoolean(key, v).apply()

    /** Best launch-timer run for a target like "0-60", in ms; 0 = none yet. */
    fun launchBestMs(target: String): Long = p.getLong(own("launch_best_$target"), 0L)
    fun setLaunchBestMs(target: String, ms: Long) = p.edit().putLong(own("launch_best_$target"), ms).apply()
    /** The best run's speed trace as "ms:kmh,…", to draw under the next run. */
    fun launchBestTrace(target: String): String = p.getString(own("launch_trace_$target"), "") ?: ""
    fun setLaunchBestTrace(target: String, trace: String) = p.edit().putString(own("launch_trace_$target"), trace).apply()

    companion object {
        private const val SPLIT_BY_BIKE = "split_by_bike"
        private const val KEY_BIKE_LOOK = "bike_look"
        /** Kept once for each bike, along with the launch timer's bests. */
        private val PER_BIKE = setOf(
            "chain_lube_km", "chain_lubes", "chain_lube_interval", "chain_alerted_for", "chain_remind_at", "service_engine_ms",
            "service_interval_hours", "service_hours_alerted_for", "service_alerted_for", "service_last_km",
            "service_last_ms", "service_interval_km", "cluster_speed_limit", "engine_temp_offset",
            "engine_temp_check", "fuel_scale", "fuel_scale_rides", "fuel_base_upright",
            "fuel_base_stand", "sweet_kmh", "sent_rider_name", "sent_message", KEY_BIKE_LOOK,
            "link_start_ms", "link_end_ms",
        )
        val JOIN_STOP_STEPS = listOf(0, 10, 20, 30, 45, 60, 90)
        const val KEY_ALERT_INDICATOR = "alert_indicator"
        const val KEY_ALERT_BATTERY = "alert_battery"
        const val KEY_ALERT_MIL = "alert_mil"
        const val KEY_ALERT_FUEL = "alert_fuel"
        const val KEY_ALERT_SERVICE = "alert_service"
        const val KEY_ALERT_TYRE = "alert_tyre"
        const val KEY_TYRE_LOW_PSI = "tyre_low_psi"
        const val TYRE_LOW_PSI = 25
        val TYRE_LOW_STEPS = listOf(20, 22, 25, 28, 30, 32)
        const val KEY_ALERT_WALKED_AWAY = "alert_walked_away"
        const val KEY_ALERT_KEY_REMINDER = "alert_key_reminder"
        const val KEY_ALERT_STAND = "alert_stand"
        const val KEY_ALERT_BREAK = "alert_break"
        const val KEY_BREAK_MIN = "alert_break_min"
        val BREAK_MIN_STEPS = listOf(60, 90, 120)
        const val KEY_INDICATOR_S = "alert_indicator_s"
        const val KEY_LOW_FUEL_PCT = "alert_low_fuel_pct"
        val INDICATOR_S_STEPS = listOf(15, 20, 25, 30)
        val LOW_FUEL_STEPS = listOf(10, 15, 20, 25)
        val LOW_FUEL_BARS_STEPS = listOf(1, 2)
        /** The lights fill from 6,440 and flash at 9,100, as before the setting existed. */
        const val DEFAULT_SHIFT_RPM = 9_100
        const val SHIFT_FILL_RPM = 2_660
        /** Speed alert stepper: off, or 60 to 150 km/h in fives. */
        const val DEFAULT_SPEED_ALERT_KMH = 100
        const val SPEED_ALERT_MIN = 60
        const val SPEED_ALERT_MAX = 150
        const val SPEED_ALERT_STEP = 5
    }
}
