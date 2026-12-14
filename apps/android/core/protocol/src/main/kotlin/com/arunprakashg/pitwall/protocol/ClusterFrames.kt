package com.arunprakashg.pitwall.protocol

/**
 * Frames the phone sends to the cluster beyond the keep-alive (docs/RTR310-BLE-PROTOCOL.md §5).
 * Every builder returns a fresh plain frame; the link XORs a copy on the way out.
 *
 * Only the low-risk frames live here. 5A F1 (vehicle settings, whose missed-call byte doubles as a
 * reset id), 5B 73 (calibration) and 9A F1 (lock) are deliberately absent.
 */
object ClusterFrames {
    const val ID_CALLER = 0x43
    const val ID_NAV = 0x4E
    const val ID_MUSIC_STATE = 0x60
    const val ID_MUSIC_TITLE = 0x62
    const val ID_MUSIC_ARTIST = 0x63
    const val ID_RIDER_NAME = 0x52
    const val ID_CUSTOM_TEXT = 0x4C

    /** Longest text the cluster takes in one frame. */
    const val TEXT_MAX = 17

    /** 5B 43: the caller's name or number, shown while the phone rings. TVS repeats it every 500 ms. */
    fun caller(text: String): ByteArray = textFrame(ID_CALLER, text.removePrefix("+91").trim())

    /** 5B 62: the track title. */
    fun musicTitle(text: String): ByteArray = textFrame(ID_MUSIC_TITLE, text)

    /** 5B 63: the artist. */
    fun musicArtist(text: String): ByteArray = textFrame(ID_MUSIC_ARTIST, text)

    /** 5B 52: the name under WELCOME at switch-on. TVS sends it five times, 400 ms apart, after linking. */
    fun riderName(text: String): ByteArray = textFrame(ID_RIDER_NAME, text.uppercase())

    /** 5B 4C: a line of the rider's own (Labs). In TVS's code, never tried on an RTR 310. */
    fun customMessage(text: String): ByteArray = textFrame(ID_CUSTOM_TEXT, text.uppercase())

    /** 5B 60: play state with position, volume (0-15) and length. */
    fun musicState(state: Int, positionS: Int, lengthS: Int, volume: Int): ByteArray = ByteArray(Frame.SIZE).also {
        it[0] = Frame.START_CLUSTER.toByte()
        it[1] = ID_MUSIC_STATE.toByte()
        it[3] = state.toByte()
        it[4] = 1
        it[5] = (positionS / 60).coerceIn(0, 255).toByte()
        it[6] = (positionS % 60).toByte()
        it[7] = volume.coerceIn(0, 255).toByte()
        it[12] = (lengthS / 60).coerceIn(0, 255).toByte()
        it[13] = (lengthS % 60).toByte()
        it[19] = 0xFF.toByte()
    }

    /**
     * 5A 4E turn-by-turn. Distances in metres, time in seconds. [pictogram] is a cluster arrow code
     * ([Nav.ARRIVED] for the flag); [prefix] is one of [Nav]. The checksum makes bytes 0..18 sum to
     * 0xFF, the rule every inbound frame follows. TVS's own builder is ambiguous here, so this is
     * unverified until the cluster shows an arrow.
     */
    fun nav(
        distanceToTurnM: Int, remainingS: Int, remainingM: Int, pictogram: Int,
        prefix: Int, rerouting: Boolean = false, alert: Boolean = false,
    ): ByteArray = ByteArray(Frame.SIZE).also {
        it[0] = Frame.START_BIKE.toByte()
        it[1] = ID_NAV.toByte()
        put16(it, 2, distanceToTurnM)
        put16(it, 4, remainingS / 60)
        val m = remainingM.coerceIn(0, 0xFFFFFF)
        it[6] = (m shr 16).toByte(); it[7] = (m shr 8).toByte(); it[8] = m.toByte()
        it[9] = pictogram.toByte()
        it[10] = 1                                  // one line of text follows (none is sent)
        it[11] = if (rerouting) 0xFF.toByte() else 0
        it[13] = if (alert) 1 else 0
        it[14] = prefix.toByte()
        var sum = 0
        for (i in 0 until Frame.SIZE - 2) sum += it[i].toInt() and 0xFF
        it[18] = (0xFF - (sum and 0xFF)).toByte()
        it[19] = 0xFF.toByte()
    }

    /** Text the cluster font can draw: A-Z, a-z, 0-9 and space. Anything else is dropped. */
    fun clusterText(text: String): String =
        text.filter { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == ' ' }
            .replace(Regex(" +"), " ").trim().take(TEXT_MAX)

    private fun textFrame(id: Int, text: String): ByteArray = ByteArray(Frame.SIZE).also {
        it[0] = Frame.START_CLUSTER.toByte()
        it[1] = id.toByte()
        val bytes = clusterText(text).toByteArray(Charsets.US_ASCII)
        bytes.copyInto(it, 2)
        it[19] = 0xFF.toByte()
    }

    private fun put16(f: ByteArray, i: Int, v: Int) {
        val c = if (v > 0xFFFF) 0xFFFF else v.coerceAtLeast(0)
        f[i] = (c shr 8).toByte(); f[i + 1] = c.toByte()
    }

    /** Human-readable one-liner for a plain outbound frame, for Diagnostics. */
    fun describe(f: ByteArray): String {
        val start = f[0].toInt() and 0xFF
        val id = f[1].toInt() and 0xFF
        fun text() = String(f, 2, TEXT_MAX, Charsets.US_ASCII).trimEnd('\u0000')
        return when {
            start == Frame.START_CLUSTER && id == Frame.ID_PHONE_STATUS ->
                "Status · call ${CallStatus.name(f[15].toInt() and 0xFF)} · missed ${f[10]}"
            start == Frame.START_CLUSTER && id == ID_CALLER -> "Caller · ${text()}"
            start == Frame.START_CLUSTER && id == ID_MUSIC_TITLE -> "Title · ${text()}"
            start == Frame.START_CLUSTER && id == ID_MUSIC_ARTIST -> "Artist · ${text()}"
            start == Frame.START_CLUSTER && id == ID_RIDER_NAME -> "Rider name · ${text()}"
            start == Frame.START_CLUSTER && id == ID_CUSTOM_TEXT -> "Message · ${text()}"
            start == Frame.START_CLUSTER && id == ID_MUSIC_STATE -> "Music · ${when (f[3].toInt() and 0xFF) { 0 -> "playing"; 1 -> "paused"; else -> "stopped" }}"
            start == Frame.START_BIKE && id == ID_NAV ->
                "Nav · ${Frame.u16(f, 2)} m · arrow ${f[9].toInt() and 0xFF}"
            else -> "%02X %02X".format(start, id)
        }
    }
}

/** 5B 4A byte 15. */
object CallStatus {
    const val IDLE = 0
    const val IN_CALL = 1
    const val REJECTED = 2
    const val ENDED = 0xFF

    fun name(v: Int) = when (v) { IN_CALL -> "in call"; REJECTED -> "rejected"; ENDED -> "ended"; else -> "idle" }
}

/** 5A 11 byte 11: what the rider pressed on the handlebar while the phone rang. */
object Handlebar {
    const val NONE = 0
    const val ANSWER = 1
    const val REJECT = 2
    const val REJECT_WITH_SMS = 3
    const val VOICE_ASSIST = 4
}

/** 5A 4E byte 14 and the arrival pictogram. */
object Nav {
    const val PREFIX_NONE = 0
    const val PREFIX_TURN = 1
    const val PREFIX_LEFT = 3
    const val PREFIX_RIGHT = 4
    const val PREFIX_STRAIGHT = 5
    const val PREFIX_NO_GPS = 6
    const val ARRIVED = 0x22
}
