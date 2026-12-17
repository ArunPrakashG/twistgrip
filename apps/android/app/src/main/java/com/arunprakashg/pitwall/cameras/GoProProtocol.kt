package com.arunprakashg.pitwall.cameras

import java.util.UUID

/**
 * Open GoPro over Bluetooth LE (gopro.github.io/OpenGoPro), for HERO9 and later. Plain Kotlin.
 *
 * Commands go to one characteristic and their replies come back on its partner. Every message starts with a
 * header that gives its length, and a long reply arrives in several packets, each after the first marked as a
 * continuation.
 */
object GoProProtocol {
    /** The service GoPro cameras advertise. */
    val SERVICE: UUID = UUID.fromString("0000fea6-0000-1000-8000-00805f9b34fb")
    private fun gp(n: String): UUID = UUID.fromString("b5f9$n-aa8d-11e3-9046-0002a5d5c51b")
    val COMMAND: UUID = gp("0072")
    val COMMAND_REPLY: UUID = gp("0073")
    val SETTING: UUID = gp("0074")
    val SETTING_REPLY: UUID = gp("0075")
    val QUERY: UUID = gp("0076")
    val QUERY_REPLY: UUID = gp("0077")

    const val CMD_SHUTTER = 0x01
    const val QUERY_STATUS = 0x13

    /** Status ids. */
    const val ST_BUSY = 8
    const val ST_ENCODING = 10
    const val ST_SD_FREE_KB = 54
    const val ST_BATTERY_PCT = 70

    fun shutter(on: Boolean) = byteArrayOf(3, CMD_SHUTTER.toByte(), 1, if (on) 1 else 0)

    /** GoPro's keep-alive: setting 91 to 66, every few seconds, so the camera doesn't sleep while it's ours. */
    val keepAlive = byteArrayOf(3, 91, 1, 66)

    /** Register for updates to some statuses: the reply has their values now, and pushes follow as they change. */
    const val QUERY_REGISTER = 0x53
    /** The id an update pushed after [QUERY_REGISTER] carries. */
    const val PUSH_STATUS = 0x93

    fun statusQuery(vararg ids: Int): ByteArray = query(QUERY_STATUS, ids)

    fun registerStatus(vararg ids: Int): ByteArray = query(QUERY_REGISTER, ids)

    private fun query(id: Int, ids: IntArray): ByteArray =
        byteArrayOf((ids.size + 1).toByte(), id.toByte()) + ids.map { it.toByte() }.toByteArray()

    /** Joins the packets of one reply. */
    class Reader {
        private var buf = ByteArray(0)
        private var left = 0

        /** The whole message once its last packet is in, else null. */
        fun add(packet: ByteArray): ByteArray? {
            if (packet.isEmpty()) return null
            val h = packet[0].toInt() and 0xFF
            var body: ByteArray
            if (h and 0x80 != 0) {
                if (left <= 0) return null           // a continuation of nothing we started
                body = packet.copyOfRange(1, packet.size)
            } else {
                buf = ByteArray(0)
                when ((h and 0x60) shr 5) {
                    0 -> { left = h and 0x1F; body = packet.copyOfRange(1, packet.size) }
                    1 -> {
                        if (packet.size < 2) return null
                        left = ((h and 0x1F) shl 8) or (packet[1].toInt() and 0xFF)
                        body = packet.copyOfRange(2, packet.size)
                    }
                    2 -> {
                        if (packet.size < 3) return null
                        left = ((packet[1].toInt() and 0xFF) shl 8) or (packet[2].toInt() and 0xFF)
                        body = packet.copyOfRange(3, packet.size)
                    }
                    else -> return null
                }
            }
            if (body.size > left) body = body.copyOf(left)
            buf += body
            left -= body.size
            return if (left == 0) buf.also { buf = ByteArray(0) } else null
        }
    }

    /** A reply: what it answers, its result (0 is done), and the rest. */
    class Reply(val id: Int, val result: Int, val rest: ByteArray) {
        val ok: Boolean get() = result == 0
    }

    fun reply(msg: ByteArray): Reply? =
        if (msg.size < 2) null else Reply(msg[0].toInt() and 0xFF, msg[1].toInt() and 0xFF, msg.copyOfRange(2, msg.size))

    /** The id, length, value list in a status reply, values read as big-endian numbers. */
    fun values(rest: ByteArray): Map<Int, Long> {
        val out = mutableMapOf<Int, Long>()
        var i = 0
        while (i + 2 <= rest.size) {
            val id = rest[i].toInt() and 0xFF
            val n = rest[i + 1].toInt() and 0xFF
            if (i + 2 + n > rest.size) break
            var v = 0L
            for (k in 0 until n) v = (v shl 8) or (rest[i + 2 + k].toLong() and 0xFF)
            out[id] = v
            i += 2 + n
        }
        return out
    }
}
