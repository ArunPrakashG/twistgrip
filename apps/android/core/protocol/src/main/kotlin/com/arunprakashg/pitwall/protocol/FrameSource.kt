package com.arunprakashg.pitwall.protocol

import kotlinx.coroutines.delay

/**
 * Anything that produces plain cluster frames: the GATT link, a capture replay,
 * the demo bike. [run] suspends until cancelled (or the source runs out) and
 * hands each frame to [sink] in one reused buffer; copy it if you keep it.
 */
fun interface FrameSource {
    suspend fun run(sink: (ByteArray) -> Unit)
}

/** One frame at an offset from the start of a recording. */
class TimedFrame(val atMs: Long, val bytes: ByteArray)

/**
 * Replays recorded frames with their original timing, scaled by [speed]
 * (2.0 = twice as fast, 0 = as fast as possible).
 */
class ReplaySource(
    private val frames: List<TimedFrame>,
    private val speed: Double = 1.0,
    private val loop: Boolean = false,
) : FrameSource {
    override suspend fun run(sink: (ByteArray) -> Unit) {
        if (frames.isEmpty()) return
        val buf = ByteArray(Frame.SIZE)
        do {
            var last = frames.first().atMs
            for (f in frames) {
                val gap = f.atMs - last
                if (speed > 0 && gap > 0) delay((gap / speed).toLong())
                last = f.atMs
                f.bytes.copyInto(buf)
                sink(buf)
            }
        } while (loop)
    }
}

/** Reads the `dec=` RX lines of the capture logs in research/captures. */
object CaptureReader {
    private val LINE = Regex("""^\s*(\d+(?:\.\d+)?)\s+RX\b.*?dec=((?:[0-9a-fA-F]{2}\s?){20})""")

    fun parse(lines: Sequence<String>): List<TimedFrame> = lines.mapNotNull { line ->
        val m = LINE.find(line) ?: return@mapNotNull null
        val hex = m.groupValues[2].filter { !it.isWhitespace() }
        val bytes = ByteArray(Frame.SIZE) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        TimedFrame((m.groupValues[1].toDouble() * 1000).toLong(), bytes)
    }.toList()
}
