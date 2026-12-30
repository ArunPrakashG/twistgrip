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
    const val ID_MUSIC_ALBUM = 0x61
    const val ID_RIDER_NAME = 0x52
    const val ID_CUSTOM_TEXT = 0x4C

    /** Longest text the cluster takes in one frame. */
    const val TEXT_MAX = 17

    /** Longest title or artist: byte 18 of a music frame is its checksum, not text. */
    const val MUSIC_TEXT_MAX = 16

    /** 5B 43: the caller's name or number, shown while the phone rings. TVS repeats it every 500 ms. */
    fun caller(text: String): ByteArray = textFrame(ID_CALLER, text.removePrefix("+91").trim())

    /** 5B 62: the track title. Music frames carry a checksum, unlike the rider name and the caller. */
    fun musicTitle(text: String): ByteArray = musicText(ID_MUSIC_TITLE, text)

    /** 5B 63: the artist. */
    fun musicArtist(text: String): ByteArray = musicText(ID_MUSIC_ARTIST, text)

    /** 5B 61: the album. The RTR 310 draws this one under the title, and not the artist's [live]. TVS's app puts the playlist in it. */
    fun musicAlbum(text: String): ByteArray = musicText(ID_MUSIC_ALBUM, text)

    /** Accents go and the letter stays, so "Beyoncé" doesn't lose its last one. */
    private fun musicText(id: Int, text: String): ByteArray =
        textFrame(id, java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD), MUSIC_TEXT_MAX).also(::addChecksum)

    /** 5B 52: the name under WELCOME at switch-on. TVS sends it five times, 400 ms apart, after linking. */
    fun riderName(text: String): ByteArray = textFrame(ID_RIDER_NAME, text.uppercase())

    /** 5B 4C: a line of the rider's own (Labs). In TVS's code, never tried on an RTR 310. */
    fun customMessage(text: String): ByteArray = textFrame(ID_CUSTOM_TEXT, text.uppercase())

    /** 5B 60: play state with position, volume (0-100) and length. */
    fun musicState(state: Int, positionS: Int, lengthS: Int, volume: Int): ByteArray = ByteArray(Frame.SIZE).also {
        it[0] = Frame.START_CLUSTER.toByte()
        it[1] = ID_MUSIC_STATE.toByte()
        it[3] = state.toByte()
        it[4] = 1
        it[5] = (positionS / 60).coerceIn(0, 255).toByte()
        it[6] = (positionS % 60).toByte()
        it[7] = volume.coerceIn(0, 100).toByte()
        it[12] = (lengthS / 60).coerceIn(0, 255).toByte()
        it[13] = (lengthS % 60).toByte()
        it[19] = 0xFF.toByte()
        addChecksum(it)
    }

    /**
     * 5A 4E turn-by-turn. Distances in metres, time in seconds. [pictogram] is a cluster arrow code
     * ([Maneuver.code], or [Nav.ARRIVED] for the flag); [prefix] is one of [Nav]. [navigating] is byte
     * 11: TVS's app holds it at FF for as long as it guides and 0 otherwise, and repeats the frame
     * every [Nav.REPEAT_MS]. The checksum makes bytes 0..18 sum to 0xFF, the rule every inbound frame
     * follows and the one TVS's builder uses. All [code]: no RTR 310 has been seen showing it yet.
     */
    fun nav(
        distanceToTurnM: Int, remainingS: Int, remainingM: Int, pictogram: Int,
        prefix: Int, navigating: Boolean = true, alert: Boolean = false,
    ): ByteArray = ByteArray(Frame.SIZE).also {
        it[0] = Frame.START_BIKE.toByte()
        it[1] = ID_NAV.toByte()
        put16(it, 2, distanceToTurnM)
        put16(it, 4, remainingS / 60)
        val m = remainingM.coerceIn(0, 0xFFFFFF)
        it[6] = (m shr 16).toByte(); it[7] = (m shr 8).toByte(); it[8] = m.toByte()
        it[9] = pictogram.toByte()
        it[10] = 1                                  // one line of text follows (none is sent)
        it[11] = if (navigating) 0xFF.toByte() else 0
        it[13] = if (alert) 1 else 0
        it[14] = prefix.toByte()
        it[19] = 0xFF.toByte()
        addChecksum(it)
    }

    /** 5A 4E with nothing to show: guidance ended, or has no turn to give. */
    fun navOff(): ByteArray = nav(0, 0, 0, Maneuver.UNKNOWN.code, Nav.PREFIX_NONE, navigating = false)

    /** Text the cluster font can draw: A-Z, a-z, 0-9 and space. Anything else is dropped. */
    fun clusterText(text: String): String =
        text.filter { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == ' ' }
            .replace(Regex(" +"), " ").trim().take(TEXT_MAX)

    /** Makes bytes 0..18 sum to 0xFF, as [Frame.checksumOk] wants of the bike's own frames. */
    private fun addChecksum(f: ByteArray) {
        var sum = 0
        for (i in 0 until Frame.SIZE - 2) sum += f[i].toInt() and 0xFF
        f[Frame.SIZE - 2] = (0xFF - (sum and 0xFF)).toByte()
    }

    private fun textFrame(id: Int, text: String, max: Int = TEXT_MAX): ByteArray = ByteArray(Frame.SIZE).also {
        it[0] = Frame.START_CLUSTER.toByte()
        it[1] = id.toByte()
        val bytes = clusterText(text).take(max).toByteArray(Charsets.US_ASCII)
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
        fun text(max: Int = TEXT_MAX) = String(f, 2, max, Charsets.US_ASCII).trimEnd('\u0000')
        return when {
            start == Frame.START_CLUSTER && id == Frame.ID_PHONE_STATUS ->
                "Status · call ${CallStatus.name(f[15].toInt() and 0xFF)} · missed ${f[10]}"
            start == Frame.START_CLUSTER && id == ID_CALLER -> "Caller · ${text()}"
            start == Frame.START_CLUSTER && id == ID_MUSIC_TITLE -> "Title · ${text(MUSIC_TEXT_MAX)}"
            start == Frame.START_CLUSTER && id == ID_MUSIC_ARTIST -> "Artist · ${text(MUSIC_TEXT_MAX)}"
            start == Frame.START_CLUSTER && id == ID_MUSIC_ALBUM -> "Album · ${text(MUSIC_TEXT_MAX)}"
            start == Frame.START_CLUSTER && id == ID_RIDER_NAME -> "Rider name · ${text()}"
            start == Frame.START_CLUSTER && id == ID_CUSTOM_TEXT -> "Message · ${text()}"
            start == Frame.START_CLUSTER && id == ID_MUSIC_STATE -> "Music · ${when (f[3].toInt() and 0xFF) { 0 -> "playing"; 1 -> "paused"; else -> "stopped" }}"
            start == Frame.START_BIKE && id == ID_NAV -> {
                val code = f[9].toInt() and 0xFF
                if (f[11].toInt() == 0 && code != Nav.ARRIVED) "Nav · off" else "Nav · ${Frame.u16(f, 2)} m · arrow $code"
            }
            else -> "%02X %02X".format(start, id)
        }
    }
}

/** 5B 4A byte 15. */
object CallStatus {
    const val IDLE = 0
    const val IN_CALL = 1
    /** Also ends an answered call: it stops the RTR 310's call timer [live]. */
    const val REJECTED = 2
    /** The RTR 310 ignores this one [live]. */
    const val ENDED = 0xFF

    fun name(v: Int) = when (v) { IN_CALL -> "in call"; REJECTED -> "rejected"; ENDED -> "ended"; else -> "idle" }
}

/**
 * 5A 10 byte 11: the button the rider pressed on the handlebar, for calls and the voice assistant.
 * Read from the official app (`TelephonyUtils`, `ApacheClusterDataReceiver`); not yet seen in a capture.
 */
object Handlebar {
    const val NONE = 0
    const val ANSWER = 1
    const val REJECT = 2
    const val REJECT_WITH_SMS = 3
    const val VOICE_ASSIST = 4

    /** The press in a raw byte 11. 0x80, the location tag and key-off event, is not a press. */
    fun of(raw: Int, model: ModelProfile): Int = when {
        raw in ANSWER..VOICE_ASSIST -> raw
        raw and model.voiceMask == model.voiceMask -> VOICE_ASSIST
        else -> NONE
    }
}

/**
 * 5A 6B byte 2: a music button on the bike. Read from the official app (`BluetoothUtil.processMusicControls`); not yet
 * seen in a capture.
 *
 * This frame is not scrambled like the others. The official app undoes the XOR on every frame and then a second time on
 * this one, which leaves the byte as the bike sent it. Its N597 path undoes it only once, so [plain] takes either form:
 * the two sets of values never overlap.
 */
object MusicButton {
    const val PLAY = 0
    const val PAUSE = 1
    const val PLAY_PAUSE = 2
    const val NEXT = 3
    const val PREVIOUS = 4
    const val VOLUME_UP = 5
    const val VOLUME_DOWN = 6

    /** True when [wire], as it arrived, is a music button frame. The official app doesn't check its length or checksum. */
    fun isFrame(wire: ByteArray): Boolean =
        wire.size > 2 && Frame.u8(wire, 0) == Frame.START_BIKE && Frame.u8(wire, 1) == Frame.ID_MUSIC_BUTTON

    /** Writes [wire] into [out] as a plain, full-length frame. */
    fun plain(wire: ByteArray, key: Int, out: ByteArray) {
        out.fill(0)
        wire.copyInto(out, 0, 0, minOf(wire.size, out.size))
        if (Frame.u8(out, 2) !in PLAY..VOLUME_DOWN) Frame.xorInPlace(out, key)
    }

    /** What a value of byte 2 means, or null when it is none of the buttons. */
    fun name(button: Int): String? = when (button) {
        PLAY -> "play"
        PAUSE -> "pause"
        PLAY_PAUSE -> "play or pause"
        NEXT -> "next"
        PREVIOUS -> "previous"
        VOLUME_UP -> "volume up"
        VOLUME_DOWN -> "volume down"
        else -> null
    }
}

/** 5A 4E byte 14, the arrival pictogram, and how TVS's app uses them. All [code]. */
object Nav {
    const val PREFIX_NONE = 0
    const val PREFIX_TURN = 1
    const val PREFIX_LEFT = 3
    const val PREFIX_RIGHT = 4
    const val PREFIX_STRAIGHT = 5
    const val PREFIX_NO_GPS = 6
    const val ARRIVED = 0x22

    /** How often TVS's app sends the current step again. It never sends a stop, so the cluster must time out. */
    const val REPEAT_MS = 400L

    /** The flag comes up this close to the destination, and guidance is over this close to it. */
    const val ARRIVING_M = 75
    const val ARRIVED_M = 20

    /** Far off, the cluster is told "straight on"; at the turn itself, which side it is on. */
    fun prefix(distanceM: Int, side: Side): Int = when {
        distanceM >= 1000 -> PREFIX_STRAIGHT
        distanceM >= 65 -> PREFIX_TURN
        side == Side.LEFT -> PREFIX_LEFT
        side == Side.RIGHT -> PREFIX_RIGHT
        else -> PREFIX_NONE
    }
}

enum class Side { LEFT, RIGHT, NONE }

/**
 * A turn, with the arrow code TVS's app sends for it in 5A 4E byte 9 (ApacheUtils.mapPictoIdForApache,
 * [code]). Traffic goes round a roundabout clockwise where it keeps left, as in India.
 */
enum class Maneuver(val code: Int, val side: Side, val label: String) {
    LEFT(0, Side.LEFT, "Turn left"),
    RIGHT(16, Side.RIGHT, "Turn right"),
    SHARP_LEFT(1, Side.LEFT, "Sharp left"),
    SHARP_RIGHT(17, Side.RIGHT, "Sharp right"),
    SLIGHT_LEFT(2, Side.LEFT, "Slight left"),
    SLIGHT_RIGHT(18, Side.RIGHT, "Slight right"),
    KEEP_LEFT(7, Side.LEFT, "Keep left"),
    KEEP_RIGHT(23, Side.RIGHT, "Keep right"),
    UTURN_LEFT(9, Side.LEFT, "U-turn"),
    UTURN_RIGHT(25, Side.RIGHT, "U-turn"),
    STRAIGHT(87, Side.NONE, "Straight on"),
    MERGE(103, Side.NONE, "Merge"),
    DESTINATION(87, Side.NONE, "Destination"),
    UNKNOWN(100, Side.NONE, "Next turn"),
    CLOCKWISE_STRAIGHT(72, Side.NONE, "Roundabout, straight on"),
    CLOCKWISE_LEFT(40, Side.LEFT, "Roundabout, left"),
    CLOCKWISE_RIGHT(50, Side.RIGHT, "Roundabout, right"),
    CLOCKWISE_SLIGHT_LEFT(41, Side.LEFT, "Roundabout, slight left"),
    CLOCKWISE_SLIGHT_RIGHT(49, Side.RIGHT, "Roundabout, slight right"),
    CLOCKWISE_SHARP_LEFT(39, Side.LEFT, "Roundabout, sharp left"),
    CLOCKWISE_SHARP_RIGHT(51, Side.RIGHT, "Roundabout, sharp right"),
    CLOCKWISE_UTURN(96, Side.NONE, "Roundabout, U-turn"),
    COUNTERCLOCKWISE_STRAIGHT(86, Side.NONE, "Roundabout, straight on"),
    COUNTERCLOCKWISE_LEFT(57, Side.LEFT, "Roundabout, left"),
    COUNTERCLOCKWISE_RIGHT(53, Side.RIGHT, "Roundabout, right"),
    COUNTERCLOCKWISE_SLIGHT_LEFT(56, Side.LEFT, "Roundabout, slight left"),
    COUNTERCLOCKWISE_SLIGHT_RIGHT(54, Side.RIGHT, "Roundabout, slight right"),
    COUNTERCLOCKWISE_SHARP_LEFT(64, Side.LEFT, "Roundabout, sharp left"),
    COUNTERCLOCKWISE_SHARP_RIGHT(52, Side.RIGHT, "Roundabout, sharp right"),
    COUNTERCLOCKWISE_UTURN(97, Side.NONE, "Roundabout, U-turn"),
}
