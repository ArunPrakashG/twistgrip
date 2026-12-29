package com.arunprakashg.pitwall.protocol

import com.arunprakashg.pitwall.protocol.Frame.u16
import com.arunprakashg.pitwall.protocol.Frame.u24
import com.arunprakashg.pitwall.protocol.Frame.u8

/**
 * Byte-by-byte meaning of a plain frame, for the frame inspector. Mirrors [FrameDecoder] and
 * [Frame.writePhoneStatus]; where the meaning is a guess the label says so.
 */
object FrameFields {
    /** Bytes [from]..[to] (inclusive) read as [value]. */
    data class Field(val label: String, val from: Int, val to: Int, val value: String)

    /** What kind of frame this is, e.g. "Live" for 5A 10. */
    fun kind(f: ByteArray): String {
        val start = u8(f, 0)
        val id = u8(f, 1)
        return when {
            start == Frame.START_BIKE && id == Frame.ID_LIVE -> "Live"
            start == Frame.START_BIKE && id == Frame.ID_STATUS -> "Status"
            start == Frame.START_BIKE && id == Frame.ID_TRIP -> "Trip"
            start == Frame.START_BIKE && id == Frame.ID_TPMS -> "Tyres"
            start == Frame.START_BIKE && id == Frame.ID_VIN -> "VIN"
            start == Frame.START_BIKE && id == Frame.ID_MUSIC_BUTTON -> "Music button"
            start == Frame.START_BIKE && id == ClusterFrames.ID_NAV -> "Turn-by-turn"
            start == Frame.START_CLUSTER && id == Frame.ID_CLUSTER_MAC -> "Cluster address"
            start == Frame.START_CLUSTER && id == Frame.ID_PHONE_STATUS -> "Keep-alive"
            start == Frame.START_CLUSTER && id in TEXT_IDS -> TEXT_IDS.getValue(id)
            start == Frame.START_CLUSTER && id == ClusterFrames.ID_MUSIC_STATE -> "Music state"
            else -> "Unknown"
        }
    }

    /** "5A 10" style id. */
    fun id(f: ByteArray): String = "%02X %02X".format(u8(f, 0), u8(f, 1))

    fun decode(f: ByteArray): List<Field> {
        if (f.size != Frame.SIZE) return emptyList()
        val start = u8(f, 0)
        val id = u8(f, 1)
        return when {
            start == Frame.START_BIKE && id == Frame.ID_LIVE -> listOf(
                Field("Speed", 2, 2, "${u8(f, 2)} km/h"),
                Field("Odometer", 3, 5, "%.1f km".format(u24(f, 3) / 10.0)),
                Field("Fuel", 6, 6, "${u8(f, 6)} %"),
                Field("Top speed", 9, 9, "${u8(f, 9)} km/h"),
                Field("Throttle", 10, 10, "${u8(f, 10)} %"),
                Field("Handlebar", 11, 11, handlebar(u8(f, 11))),
                Field("0-60", 12, 12, u8(f, 12).let { if (it == 0xFF) "none" else "%.1f s".format(it / 10.0) }),
                Field("Avg economy", 13, 13, "${u8(f, 13)} km/l"),
                Field("Engine speed", 16, 17, "${u16(f, 16)} rpm"),
            )
            start == Frame.START_BIKE && id == Frame.ID_STATUS -> {
                val raw = u8(f, 13)
                val lights = u8(f, 17)
                listOf(
                    Field("Sensor faults", 2, 2, hex(u8(f, 2))),
                    Field("Switch state", 3, 3, switches(u8(f, 3))),
                    Field("Gear", 5, 5, u8(f, 5).let { if (it == 0 || it == 8) "N" else "$it" }),
                    Field("Battery", 6, 6, "${u8(f, 6)} V"),
                    Field("Cluster version", 7, 7, "${u8(f, 7)}"),
                    Field("Indicators", 12, 12, when (u8(f, 12)) { 1 -> "right"; 2 -> "left"; 3 -> "hazard"; else -> "off" }),
                    Field("Engine temp", 13, 13, "${raw - 25} °C (or ${raw - 40})"),
                    Field("Byte 14", 14, 14, "${hex(u8(f, 14))} · unknown"),
                    Field("Backlight / mode", 17, 17, "level ${lights shr 4} · mode ${lights and 0x0F}"),
                )
            }
            start == Frame.START_BIKE && id == Frame.ID_TRIP -> listOf(
                Field("Lean", 2, 2, hex(u8(f, 2))),
                Field("Range", 3, 4, u16(f, 3).let { if (it == 0xFFFF) "unknown" else "$it km" }),
                Field("Trip", 8, 9, "%.1f km".format(u16(f, 8) / 10.0)),
                Field("Trip time", 10, 11, "%d:%02d".format(u8(f, 10), u8(f, 11))),
                Field("Trip economy", 12, 12, "${u8(f, 12)} km/l"),
                Field("Fuel counter", 13, 14, "${u16(f, 13)} · unit unknown"),
                Field("Speed warning", 15, 16, "${u8(f, 15)} km/h · ${if (u8(f, 16) and 1 != 0) "on" else "off"}"),
            )
            start == Frame.START_BIKE && id == Frame.ID_MUSIC_BUTTON -> listOf(
                Field("Button", 2, 2, MusicButton.name(u8(f, 2)) ?: hex(u8(f, 2))),
            )
            start == Frame.START_CLUSTER && id == Frame.ID_PHONE_STATUS -> listOf(
                Field("Signal, battery", 2, 2, "${u8(f, 2) shr 4} · ${u8(f, 2) and 0x0F}"),
                Field("Speed limit", 3, 3, "${u8(f, 3)} (ignored)"),
                Field("Clock", 6, 9, "%d:%02d:%02d %s".format(u8(f, 6), u8(f, 7), u8(f, 8), if (u8(f, 9) == 0) "AM" else "PM")),
                Field("Missed", 10, 10, "${u8(f, 10)}"),
                Field("Network type", 11, 11, "code ${u8(f, 11)}"),
                Field("Date", 12, 14, "%02d/%02d/%02d".format(u8(f, 12), u8(f, 13), u8(f, 14))),
                Field("Call", 15, 15, CallStatus.name(u8(f, 15))),
                Field("Voice assistant", 16, 16, if (u8(f, 16) != 0) "active" else "idle"),
            )
            start == Frame.START_CLUSTER && id in TEXT_IDS -> {
                val max = if (id == ClusterFrames.ID_MUSIC_TITLE || id == ClusterFrames.ID_MUSIC_ARTIST || id == ClusterFrames.ID_MUSIC_ALBUM) ClusterFrames.MUSIC_TEXT_MAX else ClusterFrames.TEXT_MAX
                listOf(Field(TEXT_IDS.getValue(id), 2, 1 + max, "\"" + String(f, 2, max, Charsets.US_ASCII).trimEnd('\u0000') + "\""))
            }
            start == Frame.START_CLUSTER && id == ClusterFrames.ID_MUSIC_STATE -> listOf(
                Field("State", 3, 3, when (u8(f, 3)) { 0 -> "playing"; 1 -> "paused"; else -> "stopped" }),
                Field("Position", 5, 6, "%d:%02d".format(u8(f, 5), u8(f, 6))),
                Field("Volume", 7, 7, "${u8(f, 7)} %"),
                Field("Length", 12, 13, "%d:%02d".format(u8(f, 12), u8(f, 13))),
            )
            start == Frame.START_BIKE && id == ClusterFrames.ID_NAV -> listOf(
                Field("To the turn", 2, 3, "${u16(f, 2)} m"),
                Field("Time left", 4, 5, "${u16(f, 4)} min"),
                Field("Distance left", 6, 8, "${u24(f, 6)} m"),
                Field("Arrow", 9, 9, "code ${u8(f, 9)}"),
                Field("Prefix", 14, 14, "${u8(f, 14)}"),
            )
            else -> emptyList()
        }
    }

    /** One-line summary for the stream list. */
    fun summary(f: ByteArray): String {
        if (f.size != Frame.SIZE) return "short frame"
        val start = u8(f, 0)
        val id = u8(f, 1)
        return when {
            start == Frame.START_BIKE && id == Frame.ID_LIVE -> "${u8(f, 2)} km/h · ${u16(f, 16)} rpm · fuel ${u8(f, 6)} %"
            start == Frame.START_BIKE && id == Frame.ID_STATUS -> "gear ${u8(f, 5).let { if (it == 0 || it == 8) "N" else "$it" }} · ${u8(f, 6)} V · temp ${u8(f, 13) - 25} °C"
            start == Frame.START_BIKE && id == Frame.ID_TRIP -> "range ${u16(f, 3)} km · trip %.1f km".format(u16(f, 8) / 10.0)
            start == Frame.START_BIKE && id == Frame.ID_TPMS -> "tyre pressure"
            start == Frame.START_BIKE && id == Frame.ID_VIN -> "VIN"
            start == Frame.START_BIKE && id == Frame.ID_MUSIC_BUTTON -> "music button · ${MusicButton.name(u8(f, 2)) ?: hex(u8(f, 2))}"
            start == Frame.START_CLUSTER && id == Frame.ID_CLUSTER_MAC -> "cluster address"
            start == Frame.START_CLUSTER && id == Frame.ID_PHONE_STATUS -> "keep-alive · call ${CallStatus.name(u8(f, 15))} · missed ${u8(f, 10)}"
            else -> ClusterFrames.describe(f)
        }
    }

    /** Labels of fields whose value differs between [prev] and [cur] (same id). */
    fun changed(prev: ByteArray, cur: ByteArray): List<String> {
        val a = decode(prev).associateBy { it.label }
        return decode(cur).filter { a[it.label]?.value != it.value }.map { it.label }
    }

    private val TEXT_IDS = mapOf(
        ClusterFrames.ID_CALLER to "Caller",
        ClusterFrames.ID_MUSIC_TITLE to "Title",
        ClusterFrames.ID_MUSIC_ARTIST to "Artist",
        ClusterFrames.ID_MUSIC_ALBUM to "Album",
        ClusterFrames.ID_RIDER_NAME to "Rider name",
        ClusterFrames.ID_CUSTOM_TEXT to "Message",
    )

    private fun hex(v: Int) = "0x%02X".format(v)

    /** The raw byte is shown too: the voice bits differ between bikes, and this screen is where they get checked. */
    private fun handlebar(v: Int): String = when (v) {
        Handlebar.NONE -> "none"
        Handlebar.ANSWER -> "answer"
        Handlebar.REJECT -> "reject"
        Handlebar.REJECT_WITH_SMS -> "reject + SMS"
        Handlebar.VOICE_ASSIST -> "voice"
        0x80 -> "key off or location tag"
        else -> hex(v)
    }

    private fun switches(v: Int): String = buildList {
        if (v and 0x02 != 0) add("brake")
        if (v and 0x40 != 0) add("stand down")
        if (v and 0x80 != 0) add("kill off")
    }.ifEmpty { listOf("clear") }.joinToString(" · ")
}
