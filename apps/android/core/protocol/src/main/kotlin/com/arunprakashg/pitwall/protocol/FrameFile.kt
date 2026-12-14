package com.arunprakashg.pitwall.protocol

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream

/**
 * A ride's raw frames, so it can be replayed exactly as the bike sent it.
 *
 * Layout: magic `PWF1`, the ride's start time (8 bytes, epoch ms), then deflated records of
 * a varint delta in ms from the previous frame followed by the 20 plain frame bytes.
 * A file cut short by a crash still reads up to its last whole record.
 */
object FrameFile {
    private val MAGIC = byteArrayOf('P'.code.toByte(), 'W'.code.toByte(), 'F'.code.toByte(), '1'.code.toByte())

    class Writer(file: File, startMs: Long) : AutoCloseable {
        private val raw = file.outputStream()
        private val out: OutputStream
        private var lastMs = startMs

        init {
            raw.write(MAGIC)
            for (i in 7 downTo 0) raw.write((startMs ushr (i * 8)).toInt() and 0xFF)
            // SYNC_FLUSH so flush() leaves a readable file mid-ride.
            out = BufferedOutputStream(DeflaterOutputStream(raw, Deflater(Deflater.BEST_SPEED), 8192, true), 8192)
        }

        fun write(atMs: Long, frame: ByteArray) {
            var d = (atMs - lastMs).coerceAtLeast(0)
            lastMs = atMs
            while (d >= 0x80) { out.write(((d and 0x7F) or 0x80).toInt()); d = d ushr 7 }
            out.write(d.toInt())
            out.write(frame, 0, Frame.SIZE)
        }

        fun flush() = out.flush()

        override fun close() = out.close()
    }

    /** Start time and frames, with [TimedFrame.atMs] relative to the start. Empty for a missing or foreign file. */
    fun read(file: File): Pair<Long, List<TimedFrame>> {
        if (!file.exists()) return 0L to emptyList()
        file.inputStream().use { raw ->
            val head = ByteArray(12)
            if (raw.read(head) != 12 || !head.copyOf(4).contentEquals(MAGIC)) return 0L to emptyList()
            var start = 0L
            for (i in 4 until 12) start = (start shl 8) or (head[i].toLong() and 0xFF)
            val frames = ArrayList<TimedFrame>()
            val input = DataInputStream(BufferedInputStream(InflaterInputStream(raw)))
            var at = 0L
            try {
                while (true) {
                    var d = 0L
                    var shift = 0
                    while (true) {
                        val b = input.read()
                        if (b < 0) throw EOFException()
                        d = d or ((b and 0x7F).toLong() shl shift)
                        if (b and 0x80 == 0) break
                        shift += 7
                    }
                    val bytes = ByteArray(Frame.SIZE)
                    input.readFully(bytes)
                    at += d
                    frames += TimedFrame(at, bytes)
                }
            } catch (_: EOFException) {
                // end of file, or a record cut short by a crash
            } catch (_: java.util.zip.ZipException) {
            }
            return start to frames
        }
    }
}
