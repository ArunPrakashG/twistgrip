package com.arunprakashg.pitwall.protocol

/**
 * What differs between bikes that share the cluster's GATT service (docs/MODELS.md).
 *
 * The service, characteristics, keep-alive and the 5A 10/11/12/5F decoders are common. A profile
 * carries only what the official app branches on, read from TVS Connect 8.14.2 (`BikeType`).
 */
data class ModelProfile(
    /** Stable id kept in settings. */
    val id: String,
    /** Full name for settings and reports. */
    val name: String,
    /** Short name for headings and the notification. */
    val shortName: String,
    /** The official app's model codes this profile covers. */
    val appCodes: List<String>,
    /** XOR key for bytes 2..18 on the wire. */
    val key: Int,
    val support: Support,
    /**
     * Whether the phone may send anything beyond the keep-alive (music, calls, navigation, Labs).
     * Those frames are only known to be right for the bike they were captured on.
     */
    val clusterFeatures: Boolean,
    /** How the tyre-pressure word is scaled: the RTR 310's is 0.1 psi, the other Apaches' is kPa (official app, `ApacheClusterDataReceiver`). */
    val tpmsKpa: Boolean = false,
    /** Ride-mode byte map: the RTR 310 and RR 310 have a premium map (0-4, with 10 meaning 4), the rest a standard one (0-3, with 9-12 meaning 3). */
    val premiumRideModes: Boolean = true,
    /** Gears in the box; the newer Apaches other than N597 have five. */
    val gears: Int = 6,
    /** Where the 5B 4A keep-alive carries the call state (`BlePacketsProvider.sendApacheMobileData` in the official app). */
    val statusLayout: StatusLayout = StatusLayout.CALL_STATE_AT_15,
    /** The bits of 5A 10 byte 11 that are all set when the voice button is pressed (official app, `ApacheClusterDataReceiver`). */
    val voiceMask: Int = 0x04,
    /**
     * What the tank holds, in litres. The gauge reads in percent of this. 11 is the RTR 310's and RR 310's; 12 is what
     * TVS's other Apaches are sold with, taken for the profiles whose exact model isn't confirmed.
     */
    val tankLitres: Int = 12,
    /** Where 5A 11 carries things, and whether 5A 18 is read. */
    val frames: Frames = Frames.APACHE,
    /** How many bars a full tank is, on a scooter that sends fuel as bars. 0 when the fuel is a percentage. */
    val fuelBars: Int = 0,
    /** 5A 11 byte 6 is the battery in 0.1 V, on the scooters that have it there as well as in 5A 18. */
    val batteryInStatus: Boolean = false,
) {
    /** Sends fuel as bars: no percentage, litres or range can be worked out from it. */
    val sendsBars: Boolean get() = fuelBars > 0
    /** Has a gearbox the rider shifts. */
    val hasGears: Boolean get() = gears > 0

    enum class Frames {
        /** Battery, indicators and engine temperature in 5A 11. */
        APACHE,
        /** The Ronin's: indicators among the tell-tales, battery and engine temperature in 5A 18, throttle in half percents. */
        RONIN,
        /** The scooters': fuel as bars, revs over the checksum's place, battery in 5A 18. */
        SCOOTER,
    }

    /** The keep-alive is 20 bytes on every model, zero-padded and ending in FF; only the call state moves. */
    enum class StatusLayout(val overspeed: Int = 120) {
        /** Byte 15 (the RTR 310 and RR 310). */
        CALL_STATE_AT_15,
        /** Not sent: byte 15 stays 0 (RTR 160 and RTR 180). */
        NO_CALL_STATE,
        /** Byte 18 (the newer Apaches), with byte 15 left at 0. */
        CALL_STATE_AT_18,
        /** Not sent, with the outside temperature in byte 4 (Jupiter and Ntorq). */
        SCOOTER,
        /** The same with the Zest's own overspeed limit. */
        ZEST(overspeed = 70),
    }

    /** [label] reads as a sentence fragment; [chip] is the one word that fits a badge on a narrow screen. */
    enum class Support(val label: String, val chip: String) {
        /** Ridden with the app. */
        VERIFIED("Tested on a real bike", "Tested"),
        /** Follows TVS's own app for the bike; nobody has ridden it with Twistgrip. */
        UNTESTED("Not tested on a real bike yet", "Untested"),
        /** Differs from the verified frame layout; waiting on a capture from the bike. */
        NEEDS_CAPTURE("Needs a capture", "Locked"),
    }

    /** Offered in the model picker. */
    val selectable: Boolean get() = support != Support.NEEDS_CAPTURE
}

object Models {
    val RTR_310 = ModelProfile(
        id = "rtr310", name = "Apache RTR 310", shortName = "RTR 310",
        appCodes = listOf("U400", "U712"), key = 0xEA,
        support = ModelProfile.Support.VERIFIED, clusterFeatures = true, voiceMask = 0x05, tankLitres = 11,
    )

    /** Same vehicle id (23), key and decoders as the RTR 310 in the official app. The name is inferred from the codes. */
    val RR_310 = ModelProfile(
        id = "rr310", name = "Apache RR 310", shortName = "RR 310",
        appCodes = listOf("U399", "U490", "U713"), key = 0xEA,
        support = ModelProfile.Support.UNTESTED, clusterFeatures = false, voiceMask = 0x05, tankLitres = 11,
    )

    /**
     * Key 0xEB. The keep-alive is the RTR 310's 20-byte frame with the call state left out, and the official app
     * also sends a rider-name burst at connect. Everything else is read from TVS's code only.
     */
    val RTR_160_180 = ModelProfile(
        id = "rtr160-180", name = "Apache RTR 160 and RTR 180", shortName = "RTR 160/180",
        appCodes = listOf("U449", "U469"), key = 0xEB,
        support = ModelProfile.Support.UNTESTED, clusterFeatures = false,
        tpmsKpa = true, premiumRideModes = false, statusLayout = ModelProfile.StatusLayout.NO_CALL_STATE,
    )

    /** The newer Apache codes: five gears, kPa tyre pressure, the call state at the end of the keep-alive, and Wi-Fi and map frames on U857 and U858. */
    val APACHE_NEWER = ModelProfile(
        id = "apache-newer", name = "Newer Apache models", shortName = "Apache",
        appCodes = listOf("U796", "U797", "U857", "U858"), key = 0xEA,
        support = ModelProfile.Support.UNTESTED, clusterFeatures = false,
        tpmsKpa = true, premiumRideModes = false, gears = 5, statusLayout = ModelProfile.StatusLayout.CALL_STATE_AT_18,
    )

    /** Code N597 branches like the newer Apaches except for its six gears. The marketing name isn't known. */
    val APACHE_N597 = ModelProfile(
        id = "apache-n597", name = "Apache N597", shortName = "N597",
        appCodes = listOf("N597"), key = 0xEA,
        support = ModelProfile.Support.UNTESTED, clusterFeatures = false,
        tpmsKpa = true, premiumRideModes = false, gears = 6, statusLayout = ModelProfile.StatusLayout.CALL_STATE_AT_18,
    )

    /** Nearly the Apache frames with key 0xEB. It sends no tyre pressure. */
    val RONIN = ModelProfile(
        id = "ronin", name = "Ronin", shortName = "Ronin",
        appCodes = listOf("U368"), key = 0xEB,
        support = ModelProfile.Support.UNTESTED, clusterFeatures = false,
        premiumRideModes = false, gears = 5, statusLayout = ModelProfile.StatusLayout.NO_CALL_STATE,
        tankLitres = 14, frames = ModelProfile.Frames.RONIN,
    )

    private fun scooter(id: String, name: String, shortName: String, codes: List<String>, layout: ModelProfile.StatusLayout, batteryInStatus: Boolean = false) =
        ModelProfile(
            id = id, name = name, shortName = shortName, appCodes = codes, key = 0,   // sent in the clear
            support = ModelProfile.Support.UNTESTED, clusterFeatures = false,
            premiumRideModes = false, gears = 0, statusLayout = layout, tankLitres = 5,
            frames = ModelProfile.Frames.SCOOTER, fuelBars = 6, batteryInStatus = batteryInStatus,
        )

    val JUPITER = scooter("jupiter", "Jupiter", "Jupiter", listOf("U566", "U279", "U745"), ModelProfile.StatusLayout.SCOOTER)
    val ZEST = scooter("zest", "Zest", "Zest", listOf("U714"), ModelProfile.StatusLayout.ZEST)
    /** The Ntorqs with the newer cluster. The first ones use other Bluetooth and aren't covered. */
    val NTORQ = scooter("ntorq", "Newer Ntorq 125", "Ntorq", listOf("N251", "U458", "U377"), ModelProfile.StatusLayout.SCOOTER, batteryInStatus = true)

    val DEFAULT = RTR_310
    val all = listOf(RTR_310, RR_310, RTR_160_180, APACHE_NEWER, APACHE_N597, RONIN, JUPITER, ZEST, NTORQ)

    /** The profile for a saved id; an unknown or missing id means the RTR 310. */
    fun byId(id: String?): ModelProfile = all.firstOrNull { it.id == id } ?: DEFAULT
}
