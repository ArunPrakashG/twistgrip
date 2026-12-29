package com.arunprakashg.pitwall.data

import android.content.Context
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import com.arunprakashg.pitwall.analytics.FuelFlow
import com.arunprakashg.pitwall.data.bikes.Bike
import com.arunprakashg.pitwall.data.garage.AlertEvent
import com.arunprakashg.pitwall.data.garage.ParkingSpot
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.health.EngineTempCheck
import com.arunprakashg.pitwall.live.LastKnown
import com.arunprakashg.pitwall.protocol.Models
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The rider's bikes. One of them is active: the one connected, else the last one connected. Its address, name and
 * model sit in [Settings] as they did when there was only ever one bike, so the link, the cockpit and everything
 * else that reads [Settings.bikeAddress] or [Settings.modelId] follows the active bike without knowing about the rest.
 */
object Bikes {
    private val lock = Mutex()

    private fun dao(context: Context) = PitwallDb.get(context).bikes()

    /** A new bike's name until the rider gives it one. */
    fun defaultName(modelId: String) = "My ${Models.byId(modelId).shortName}"

    suspend fun active(context: Context): Bike? = Settings(context).bikeId.takeIf { it > 0 }?.let { dao(context).get(it) }

    /**
     * On every start, safe to repeat. A rider who paired before bikes were kept gets their bike made from the
     * pairing, and with a single bike, every ride, fill-up, alert and parking spot that has none yet is given it.
     */
    suspend fun ensure(context: Context) = lock.withLock {
        val app = context.applicationContext
        val s = Settings(app)
        val db = PitwallDb.get(app)
        val dao = db.bikes()
        var all = dao.list()
        if (all.isEmpty()) {
            val rides = db.rides().allFinished().filter { it.origin != RideOrigin.DEMO }
            val address = s.bikeAddress
            if (address == null && rides.isEmpty() && db.garage().fillUps().first().isEmpty()) return@withLock
            val since = rides.minOfOrNull { it.startMs } ?: System.currentTimeMillis()
            dao.insert(Bike(name = defaultName(s.modelId), modelId = s.modelId, address = address, paired = address != null, pairedAs = s.bikeName, addedMs = since))
            all = dao.list()
        }
        claimIfOnly(app)
        dao.alertsFollowRides()
        dao.spotsFollowRides()
        s.handOverLearned(all)
        if (all.none { it.id == s.bikeId }) {
            val pick = all.firstOrNull { it.paired && it.address.equals(s.bikeAddress, ignoreCase = true) }
                ?: all.lastOrNull { it.paired } ?: all.last()
            s.bikeId = pick.id
        }
        follow(app)
        syncAddresses(app)
    }

    /** The active bike's row, 0 before there is one, for screens that show what is kept for it. */
    val active = mutableLongStateOf(0L)

    /** The bike the app moved to by itself, at [atMs], until the Garage has said so. */
    data class Switched(val name: String, val atMs: Long)
    val switched = mutableStateOf<Switched?>(null)

    /**
     * Everything the app holds in memory about one bike, read for the active one: its last readings, engine hours,
     * battery days, temperature offset and fuel tuning. At start-up, and each time another bike becomes active.
     */
    fun follow(context: Context) {
        LastKnown.follow(context)
        EngineHours.follow(context)
        BatteryLog.follow(context)
        EngineTempCheck.load(context)
        val s = Settings(context)
        FuelFlow.scale = s.fuelScale.toDouble()
        active.longValue = s.bikeId
    }

    /** Makes [bike] the one the app links to and shows. */
    fun activate(context: Context, bike: Bike) {
        val s = Settings(context)
        // The chain reminder's buttons are about the bike that raised it.
        if (s.bikeId != bike.id) com.arunprakashg.pitwall.alerts.Watch.clearNotice(context, com.arunprakashg.pitwall.data.garage.AlertKind.CHAIN_LUBE)
        s.bikeId = bike.id
        s.bikeAddress = bike.address.takeIf { bike.paired }
        s.bikeName = bike.pairedAs
        if (s.modelId != bike.modelId) s.modelId = bike.modelId
        follow(context)
    }

    /**
     * Pairing from first run, where the model was picked before pairing: the bike already added with this
     * address if there is one, else a new bike of the picked model.
     */
    suspend fun adopt(context: Context, address: String, pairedAs: String?): Bike = lock.withLock {
        val s = Settings(context)
        val dao = dao(context)
        val bike = dao.byAddress(address)?.copy(paired = true, pairedAs = pairedAs)?.also { dao.update(it) }
            ?: Bike(name = defaultName(s.modelId), modelId = s.modelId, address = address, paired = true, pairedAs = pairedAs, addedMs = System.currentTimeMillis())
                .let { it.copy(id = dao.insert(it)) }
        claimIfOnly(context)
        s.handOverLearned(listOf(bike))
        activate(context, bike)
        syncAddresses(context)
        bike
    }

    /** Add a bike: the one with this address, paired again with the model and name picked now, or a new one. */
    suspend fun add(context: Context, address: String, pairedAs: String?, name: String, modelId: String): Bike = lock.withLock {
        val s = Settings(context)
        val dao = dao(context)
        val bike = dao.byAddress(address)?.copy(paired = true, pairedAs = pairedAs, name = name, modelId = modelId)?.also { dao.update(it) }
            ?: Bike(name = name, modelId = modelId, address = address, paired = true, pairedAs = pairedAs, addedMs = System.currentTimeMillis())
                .let { it.copy(id = dao.insert(it)) }
        claimIfOnly(context)
        s.handOverLearned(listOf(bike))
        activate(context, bike)
        syncAddresses(context)
        bike
    }

    /**
     * The bike at [address] was heard. If it is a paired bike other than the active one and nothing is linked,
     * it becomes the active one. Returns true when the app should link to it.
     */
    suspend fun heard(context: Context, address: String): Boolean = lock.withLock {
        val s = Settings(context)
        if (address.equals(s.bikeAddress, ignoreCase = true)) return@withLock true
        if (BikeRepository.link.value == LinkState.STREAMING) return@withLock false   // riding another bike
        val bike = dao(context).byAddress(address)?.takeIf { it.paired } ?: return@withLock false
        activate(context, bike)
        switched.value = Switched(bike.name, System.currentTimeMillis())
        true
    }

    /** Switch to [bike] by hand, from the Garage or Your bike. Not while another bike is linked. */
    suspend fun choose(context: Context, bike: Bike): Boolean = lock.withLock {
        if (BikeRepository.link.value == LinkState.STREAMING) return@withLock false
        activate(context, bike)
        switched.value = null
        true
    }

    suspend fun rename(context: Context, bike: Bike, name: String) {
        dao(context).update(bike.copy(name = name.trim().ifEmpty { defaultName(bike.modelId) }))
    }

    /**
     * After [bike] stops being paired: keep its row and rides, and make another paired bike active if there is one.
     * Returns the bike now active, or null when none is paired.
     */
    suspend fun forgotten(context: Context, bike: Bike): Bike? = lock.withLock {
        val dao = dao(context)
        dao.update(bike.copy(paired = false))
        val s = Settings(context)
        if (s.bikeId != bike.id) return@withLock dao.get(s.bikeId)
        val next = dao.list().lastOrNull { it.paired && it.id != bike.id }
        if (next != null) activate(context, next) else {
            s.bikeAddress = null
            s.bikeName = null
        }
        syncAddresses(context)
        next
    }

    /**
     * Which rides and fill-ups the screens show: only paired bikes'. A forgotten bike's rides and fill-ups stay in
     * the database but show nowhere, until the same bike is paired again. Every screen follows the active bike.
     */
    fun scope(context: Context): Flow<BikeScope> {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences("rtr310", Context.MODE_PRIVATE)
        val activeId = callbackFlow {
            trySend(Settings(app).bikeId)
            val l = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == "bike_id" || key == null) trySend(Settings(app).bikeId) }
            prefs.registerOnSharedPreferenceChangeListener(l)
            awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(l) }
        }.distinctUntilChanged()
        return combine(dao(app).all(), activeId) { bikes, id ->
            // Forgotten: paired once, then unpaired. A row with no address stands for rides from before any
            // pairing (imported, say) and stays visible.
            val forgotten = bikes.filter { !it.paired && it.address != null }.mapTo(HashSet()) { it.id }
            BikeScope(id.takeIf { i -> bikes.any { it.id == i } && i !in forgotten }, forgotten)
        }.distinctUntilChanged()
    }

    /** The bike to put on a ride, a fill-up, an alert or a parking spot being written now. */
    fun current(context: Context): Long? = Settings(context).bikeId.takeIf { it > 0 }

    private suspend fun syncAddresses(context: Context) {
        Settings(context).pairedAddresses = dao(context).list().filter { it.paired }.mapNotNull { it.address?.uppercase() }.toSet()
    }

    /** With one bike, the rides from before it was added (imported ones, say) are its rides. */
    private suspend fun claimIfOnly(context: Context) {
        val dao = dao(context)
        val all = dao.list()
        if (all.size == 1) {
            dao.claimRides(all[0].id)
            dao.claimFillUps(all[0].id)
            dao.claimAlerts(all[0].id)
            dao.claimSpots(all[0].id)
            PitwallDb.get(context).expenses().claim(all[0].id)
            PitwallDb.get(context).longTrips().claim(all[0].id)
        }
    }
}

/** See [Bikes.scope]. Rides and fill-ups with no bike (the demo's) count everywhere. */
data class BikeScope(val active: Long?, val forgotten: Set<Long>) {
    /** The active bike's ride or fill-up. With no bike active, only the demo's. */
    fun own(bikeId: Long?) = bikeId == null || bikeId == active

    /** A ride for sums and averages. The demo's count only while there is no bike, to show what the screens do. */
    fun counts(r: Ride) = own(r.bikeId) && (r.origin != RideOrigin.DEMO || active == null)

    fun keeps(a: AlertEvent, rideBikes: Map<Long, Long?>) = keeps(a.origin, a.bikeId, a.rideId, rideBikes)

    /** The demo's only while there is no bike: it must never stand in for where the rider's own is. */
    fun keeps(p: ParkingSpot, rideBikes: Map<Long, Long?>) =
        (p.origin != RideOrigin.DEMO || active == null) && keeps(p.origin, p.bikeId, p.rideId, rideBikes)

    /**
     * An alert or a parking spot of the active bike. One from before they carried their bike goes by the ride it
     * came from; with no ride either, it shows unless the bike is forgotten and none is active.
     */
    private fun keeps(origin: String, bikeId: Long?, rideId: Long?, rideBikes: Map<Long, Long?>) = when {
        origin == RideOrigin.DEMO -> true
        bikeId != null -> own(bikeId)
        rideId != null && rideId in rideBikes -> own(rideBikes[rideId])
        else -> active != null || forgotten.isEmpty()
    }
}
