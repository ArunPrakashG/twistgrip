package com.arunprakashg.pitwall.cameras

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/**
 * DJI's Bluetooth remote protocol (the "DJI R SDK" protocol), as DJI documents it for Osmo Action 4, 5 Pro, 6
 * and Osmo 360 in github.com/dji-sdk/Osmo-GPS-Controller-Demo. Written from those documents; plain Kotlin.
 *
 * A frame, little-endian throughout:
 * `AA | ver+length (2) | cmd type | enc | reserved (3) | seq (2) | crc16 of all before | cmd set | cmd id | payload | crc32 of all before`
 */
object DjiProtocol {
    val SERVICE: UUID = UUID.fromString("0000fff0-0000-1000-8000-00805f9b34fb")
    /** Camera to phone; notifications. */
    val NOTIFY: UUID = UUID.fromString("0000fff4-0000-1000-8000-00805f9b34fb")
    /** Phone to camera. */
    val WRITE: UUID = UUID.fromString("0000fff5-0000-1000-8000-00805f9b34fb")

    const val SOF = 0xAA
    private const val HEADER = 12
    private const val OVERHEAD = HEADER + 2 + 4   // header, cmd set and id, crc32

    /** cmd type: a command that needs no reply, one that would like one, one that must have one, and a reply. */
    const val CMD_NO_REPLY = 0x00
    const val CMD_REPLY_WANTED = 0x01
    const val CMD_REPLY_NEEDED = 0x02
    const val REPLY = 0x20

    /** (cmd set, cmd id) pairs used here. */
    const val CONNECT = 0x0019
    const val RECORD = 0x1D03
    const val STATUS_SUBSCRIBE = 0x1D05
    const val STATUS_PUSH = 0x1D02
    const val GPS = 0x0017

    /** The device id DJI's own demo puts in a record command. */
    private const val CAMERA_ID = 0x33FF0000

    /** Camera models, from the device id a camera gives when it accepts a connection. */
    fun modelName(deviceId: Int): String? = when (deviceId and 0xFFFF) {
        0xFF33 -> "Osmo Action 4"
        0xFF44 -> "Osmo Action 5 Pro"
        0xFF55 -> "Osmo Action 6"
        0xFF66 -> "Osmo 360"
        else -> null
    }

    /** CRC-16 as DJI's demo computes it: reflected polynomial 0xA001, starting at 0x3AA3, no final xor. */
    fun crc16(b: ByteArray, from: Int = 0, to: Int = b.size): Int {
        var crc = 0x3AA3
        for (i in from until to) {
            crc = crc xor (b[i].toInt() and 0xFF)
            repeat(8) { crc = if (crc and 1 != 0) (crc ushr 1) xor 0xA001 else crc ushr 1 }
        }
        return crc and 0xFFFF
    }

    /** CRC-32 as DJI's demo computes it: reflected polynomial 0xEDB88320, starting at 0x3AA3, no final xor. */
    fun crc32(b: ByteArray, from: Int = 0, to: Int = b.size): Long {
        var crc = 0x3AA3L
        for (i in from until to) {
            crc = crc xor (b[i].toLong() and 0xFF)
            repeat(8) { crc = if (crc and 1L != 0L) (crc ushr 1) xor 0xEDB88320L else crc ushr 1 }
        }
        return crc and 0xFFFFFFFFL
    }

    fun frame(cmd: Int, type: Int, seq: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        val len = OVERHEAD + payload.size
        val b = ByteBuffer.allocate(len).order(ByteOrder.LITTLE_ENDIAN)
        b.put(SOF.toByte())
        b.putShort((len and 0x3FF).toShort())   // version 0 in the top six bits
        b.put(type.toByte())
        b.put(0)                                // no encryption
        b.put(ByteArray(3))
        b.putShort(seq.toShort())
        b.putShort(crc16(b.array(), 0, 10).toShort())
        b.put((cmd ushr 8).toByte())
        b.put(cmd.toByte())
        b.put(payload)
        b.putInt(crc32(b.array(), 0, len - 4).toInt())
        return b.array()
    }

    class Frame(val type: Int, val seq: Int, val cmd: Int, val payload: ByteArray) {
        val isReply: Boolean get() = type and REPLY != 0
    }

    /** One whole frame, or null when the header, length or either checksum is wrong. */
    fun parse(b: ByteArray): Frame? {
        if (b.size < OVERHEAD || b[0].toInt() and 0xFF != SOF) return null
        val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        val len = bb.getShort(1).toInt() and 0x3FF
        if (len != b.size) return null
        if (bb.getShort(10).toInt() and 0xFFFF != crc16(b, 0, 10)) return null
        if (bb.getInt(len - 4).toLong() and 0xFFFFFFFFL != crc32(b, 0, len - 4)) return null
        val cmd = ((b[12].toInt() and 0xFF) shl 8) or (b[13].toInt() and 0xFF)
        return Frame(b[3].toInt() and 0xFF, bb.getShort(8).toInt() and 0xFFFF, cmd, b.copyOfRange(14, len - 4))
    }

    /**
     * Notifications can split a frame or carry other packets (an Action 5 Pro also sends frames starting 0x55).
     * Bytes go in as they come; whole frames come out.
     */
    class Reader {
        private var buf = ByteArray(0)

        fun add(bytes: ByteArray): List<Frame> {
            buf += bytes
            val out = mutableListOf<Frame>()
            while (true) {
                val start = buf.indexOfFirst { it.toInt() and 0xFF == SOF }
                if (start < 0) { buf = ByteArray(0); break }
                if (start > 0) buf = buf.copyOfRange(start, buf.size)
                if (buf.size < 3) break
                val len = ((buf[1].toInt() and 0xFF) or ((buf[2].toInt() and 0xFF) shl 8)) and 0x3FF
                if (len < OVERHEAD) { buf = buf.copyOfRange(1, buf.size); continue }
                if (buf.size < len) break
                val f = parse(buf.copyOfRange(0, len))
                if (f == null) { buf = buf.copyOfRange(1, buf.size); continue }   // not a frame after all: look further on
                out += f
                buf = buf.copyOfRange(len, buf.size)
            }
            return out
        }
    }

    private fun le(size: Int) = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)

    /**
     * The phone's request to connect. [verifyMode] 1 makes the camera ask the rider to allow it, the first time;
     * 0 lets a camera that remembers this phone connect without asking. [verifyCode] is the code it shows.
     */
    fun connectRequest(phoneId: Int, phoneMac: ByteArray, verifyMode: Int, verifyCode: Int): ByteArray =
        le(33).apply {
            putInt(phoneId)
            put(phoneMac.size.toByte())
            put(phoneMac.copyOf(16))
            putInt(0)                       // firmware version 0: the camera offers this "remote" no updates
            put(0)                          // conidx, reserved
            put(verifyMode.toByte())
            putShort(verifyCode.toShort())
            put(ByteArray(4))
        }.array()

    /** The phone's yes to the camera's own connection request, which carries whether the rider allowed it. */
    fun connectReply(phoneId: Int): ByteArray = le(9).apply { putInt(phoneId); put(0); put(ByteArray(4)) }.array()

    /** What a camera's connection request says: its device id, and whether the rider allowed the phone. */
    class CameraRequest(val deviceId: Int, val verifyMode: Int, val allowed: Boolean)

    fun cameraRequest(payload: ByteArray): CameraRequest? {
        if (payload.size < 29) return null
        val b = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
        return CameraRequest(b.getInt(0), payload[26].toInt() and 0xFF, (b.getShort(27).toInt() and 0xFFFF) == 0)
    }

    /** First byte of most replies: 0 is done. */
    fun ok(payload: ByteArray): Boolean = payload.isNotEmpty() && payload[0].toInt() == 0

    fun record(start: Boolean): ByteArray =
        le(9).apply { putInt(CAMERA_ID); put(if (start) 0 else 1); put(ByteArray(4)) }.array()

    /** Status pushes twice a second, and once more whenever something changes. */
    fun subscribeStatus(): ByteArray = byteArrayOf(3, 20, 0, 0, 0, 0)

    /** The parts of a status push the app shows. */
    data class Status(
        val recording: Boolean,
        val asleep: Boolean,
        val recordS: Int,
        val freeMb: Long,
        val freeRecordS: Long,
        val batteryPct: Int?,
        /** 0 normal, 1 warm, 2 too hot to record, 3 shutting down. */
        val heat: Int,
    )

    fun status(payload: ByteArray): Status? {
        if (payload.size < 31) return null
        val b = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
        val state = payload[1].toInt() and 0xFF
        return Status(
            recording = state == 3,
            asleep = (payload[28].toInt() and 0xFF) == 3,
            recordS = b.getShort(5).toInt() and 0xFFFF,
            freeMb = b.getInt(15).toLong() and 0xFFFFFFFFL,
            freeRecordS = b.getInt(23).toLong() and 0xFFFFFFFFL,
            batteryPct = if (payload.size > 37) (payload[37].toInt() and 0xFF).takeIf { it <= 100 } else null,
            heat = payload[30].toInt() and 0xFF,
        )
    }
}
