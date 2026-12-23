package com.arunprakashg.pitwall.protocol

/**
 * What the phone tells the watch over the Wear OS Data Layer. Payloads are `key=value` lines,
 * so both ends stay small and an older watch app ignores keys it doesn't know.
 */
object WearLink {
    /** Message, once a second while a ride records. */
    const val PATH_RIDE = "/pitwall/ride"
    /** Message: the ride ended. */
    const val PATH_RIDE_END = "/pitwall/ride-end"
    /** Message: an alert kind, for the watch to tap on the rider's wrist. */
    const val PATH_ALERT = "/pitwall/alert"
    /** Data item, kept current: fuel, range and where the bike was left. */
    const val PATH_PARKED = "/pitwall/parked"

    data class Ride(
        val speedKmh: Int,
        /** 0 is neutral, null when the bike hasn't said. An older watch app shows a missing gear as neutral. */
        val gear: Int?,
        val fuelPct: Int?,
        val rangeKm: Int?,
        val deciKm: Int,
        val startMs: Long,
        val demo: Boolean,
        val rpm: Int = 0,
        /** [Indicator] */
        val indicator: Int = Indicator.OFF,
        /** Estimated fuel burn in mL an hour and fuel used this session in mL; -1 when not known. */
        val flowMlH: Int = -1,
        val usedMl: Int = -1,
        /** The rider reads miles and mph. The figures here stay in km and km/h, and an older watch app shows those. */
        val miles: Boolean = false,
    )

    data class Parked(
        val fuelPct: Int?,
        val rangeKm: Int?,
        val lat: Double?,
        val lon: Double?,
        val savedAtMs: Long?,
        val demo: Boolean,
        /** Whole rupees the last finished ride burned, when it can be worked out. */
        val lastRideRs: Int? = null,
        /** As in [Ride.miles]. */
        val miles: Boolean = false,
    )

    fun encode(r: Ride): ByteArray = lines(
        "speed" to r.speedKmh, "gear" to r.gear, "fuel" to r.fuelPct, "range" to r.rangeKm,
        "dkm" to r.deciKm, "start" to r.startMs, "demo" to r.demo, "rpm" to r.rpm, "ind" to r.indicator,
        "flow" to r.flowMlH, "used" to r.usedMl, "miles" to r.miles,
    )

    fun decodeRide(b: ByteArray): Ride? {
        val m = parse(b)
        return Ride(
            speedKmh = m["speed"]?.toIntOrNull() ?: return null,
            gear = m["gear"]?.toIntOrNull(),
            fuelPct = m["fuel"]?.toIntOrNull(),
            rangeKm = m["range"]?.toIntOrNull(),
            deciKm = m["dkm"]?.toIntOrNull() ?: 0,
            startMs = m["start"]?.toLongOrNull() ?: 0L,
            demo = m["demo"] == "true",
            rpm = m["rpm"]?.toIntOrNull() ?: 0,
            indicator = m["ind"]?.toIntOrNull() ?: Indicator.OFF,
            flowMlH = m["flow"]?.toIntOrNull() ?: -1,
            usedMl = m["used"]?.toIntOrNull() ?: -1,
            miles = m["miles"] == "true",
        )
    }

    fun encode(p: Parked): ByteArray = lines(
        "fuel" to p.fuelPct, "range" to p.rangeKm, "lat" to p.lat, "lon" to p.lon, "at" to p.savedAtMs, "demo" to p.demo, "cost" to p.lastRideRs,
        "miles" to p.miles,
    )

    fun decodeParked(b: ByteArray): Parked {
        val m = parse(b)
        return Parked(
            fuelPct = m["fuel"]?.toIntOrNull(),
            rangeKm = m["range"]?.toIntOrNull(),
            lat = m["lat"]?.toDoubleOrNull(),
            lon = m["lon"]?.toDoubleOrNull(),
            savedAtMs = m["at"]?.toLongOrNull(),
            demo = m["demo"] == "true",
            lastRideRs = m["cost"]?.toIntOrNull(),
            miles = m["miles"] == "true",
        )
    }

    // Null values are left out, so they read back as null.
    private fun lines(vararg kv: Pair<String, Any?>): ByteArray =
        kv.filter { it.second != null }.joinToString("\n") { "${it.first}=${it.second}" }.toByteArray()

    private fun parse(b: ByteArray): Map<String, String> =
        String(b).lineSequence().mapNotNull { l -> l.indexOf('=').takeIf { it > 0 }?.let { l.substring(0, it) to l.substring(it + 1) } }.toMap()
}
