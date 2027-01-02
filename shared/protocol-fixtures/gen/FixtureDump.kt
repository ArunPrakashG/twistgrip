package com.arunprakashg.pitwall.protocol

import java.io.File

// Writes shared/protocol-fixtures from the Kotlin core. regenerate.sh copies this into core/protocol, runs it and
// removes it again, so it never ships in the app.
fun main(args: Array<String>) {
    val out = File(args[0])
    fun hex(b: ByteArray) = b.joinToString(" ") { "%02x".format(it.toInt() and 0xFF) }
    File(out, "demo-ride-1min.txt").printWriter().use { w ->
        w.println("# DemoRide.frames(1) from the Kotlin core: offset in ms, then the 20 plain bytes")
        DemoRide.frames(1).forEach { w.println("${it.atMs} ${hex(it.bytes)}") }
    }
    fun dump(name: String, frames: List<TimedFrame>) = File(out, name).printWriter().use { w ->
        w.println("# Telemetry after every 100th frame, decoded by the Kotlin core: frame count, accepted count, 40 field values, VIN, cluster address")
        val t = Telemetry(); var ok = 0
        frames.forEachIndexed { i, f ->
            if (FrameDecoder.decode(f.bytes, t, f.atMs)) ok++
            if ((i + 1) % 100 == 0 || i == frames.size - 1)
                w.println("${i + 1} $ok ${t.values.joinToString(",")} ${t.vin ?: "-"} ${t.clusterMac ?: "-"}")
        }
    }
    dump("demo-ride-1min.decoded.txt", DemoRide.frames(1))
    dump("guided.decoded.txt", CaptureReader.parse(File(args[1]).readLines().asSequence()))
    // The scooters have no gears, and their buttons aren't read yet.
    val apaches = Models.all.filter { it.hasGears }
    File(out, "handlebar.txt").printWriter().use { w ->
        w.println("# 5A 10 byte 11 on each model, from the Kotlin core: model id, raw byte, decoded handlebar value, then the plain bytes")
        val f = ByteArray(Frame.SIZE)
        for (m in apaches) for (raw in listOf(0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x0D, 0x80, 0x85)) {
            FrameBuilder.live(f, 0, 123_456, 60, 100, 0, -1, 30, 1_400, handlebar = raw)
            val t = Telemetry()
            FrameDecoder.decode(f, t, 0, m)
            w.println("${m.id} $raw ${t[Field.HANDLEBAR]} ${hex(f)}")
        }
    }
    File(out, "gear.txt").printWriter().use { w ->
        w.println("# 5A 11 byte 5 on each model, from the Kotlin core: model id, gear sent (0 goes out as 8), decoded gear (0 neutral, -1 no reading), then the plain bytes")
        val f = ByteArray(Frame.SIZE)
        for (m in apaches) for (raw in listOf(0, 1, 5, 6, 7, 9, 15, 255)) {
            FrameBuilder.status(f, gear = raw, engineTempC = 60, batteryV = 14)
            val t = Telemetry()
            FrameDecoder.decode(f, t, 0, m)
            w.println("${m.id} $raw ${t[Field.GEAR]} ${hex(f)}")
        }
    }
    File(out, "ronin.txt").printWriter().use { w ->
        w.println("# Invented Ronin frames, from the Kotlin core: the 40 field values after each one, then its plain bytes")
        fun frame(id: Int, vararg at: Pair<Int, Int>) = ByteArray(Frame.SIZE).also { f ->
            f[0] = 0x5A; f[1] = id.toByte(); f[19] = 0xFF.toByte()
            at.forEach { (i, v) -> f[i] = v.toByte() }
            f[18] = (0xFF - (0 until 18).sumOf { f[it].toInt() and 0xFF }).toByte()
        }
        val t = Telemetry()
        listOf(
            frame(0x10, 2 to 42, 4 to 0x30, 5 to 0x39, 6 to 60, 7 to 35, 9 to 88, 10 to 50, 12 to 0xFF, 13 to 38, 16 to 0x0F, 17 to 0xA0),
            frame(0x11, 2 to 0x10, 3 to 0x42, 4 to 1, 5 to 0x13, 6 to 1, 7 to 9, 10 to 0x20, 13 to 0x02, 17 to 0x83),
            frame(0x11, 5 to 0x05, 13 to 0x04, 17 to 0x50),
            frame(0x11, 5 to 0x06, 13 to 0x07, 17 to 0x5F),
            frame(0x12, 4 to 210, 9 to 125, 10 to 1, 11 to 20, 12 to 41, 15 to 90, 16 to 1),
            frame(0x18, 8 to 128, 11 to 138),
        ).forEach { f ->
            check(FrameDecoder.decode(f, t, 0, Models.RONIN))
            w.println("${t.values.joinToString(",")} ${hex(f)}")
        }
    }
    File(out, "scooter.txt").printWriter().use { w ->
        w.println("# Invented scooter frames, from the Kotlin core: model id, whether the frame counts, the 40 field values after it, then its plain bytes")
        fun frame(id: Int, vararg at: Pair<Int, Int>) = ByteArray(Frame.SIZE).also { f ->
            f[0] = 0x5A; f[1] = id.toByte(); f[19] = 0xFF.toByte()
            at.forEach { (i, v) -> f[i] = v.toByte() }
        }
        for (m in Models.all.filter { it.frames == ModelProfile.Frames.SCOOTER }) {
            val t = Telemetry()
            listOf(
                frame(0x10, 2 to 42, 4 to 0x30, 5 to 0x39, 6 to 0x14, 7 to 28, 9 to 81, 10 to 90, 13 to 92, 17 to 0x14, 18 to 0x50),
                frame(0x10, 2 to 55, 4 to 0x30, 5 to 0x3A, 6 to 6, 8 to 0x71, 9 to 81, 10 to 200, 17 to 0x1E, 18 to 0x00),
                frame(0x10, 2 to 55, 4 to 0x30, 5 to 0x3A, 6 to 9, 9 to 81, 13 to 200),   // no such bar: the last one stays
                frame(0x10, 2 to 190, 4 to 0x30, 5 to 0x3A, 6 to 3),                      // no scooter does 190
                frame(0x10, 2 to 20, 4 to 0x30, 5 to 0x3A, 6 to 3, 17 to 0xF0),           // nor 61,440 rpm
                frame(0x11, 4 to 1, 6 to 138, 7 to 9, 12 to 1),
                frame(0x18, 8 to 128, 11 to 141),
                frame(0x18, 11 to 0),
                frame(0x5F, 4 to 1, 13 to 200),
            ).forEach { f ->
                val ok = FrameDecoder.decode(f, t, 0, m)
                w.println("${m.id} $ok ${t.values.joinToString(",")} ${hex(f)}")
            }
        }
    }
    val ka = ByteArray(Frame.SIZE)
    File(out, "keep-alive.txt").printWriter().use { w ->
        w.println("# 5B 4A keep-alives from the Kotlin core: hour24 minute second day month year call missed layout, then the plain bytes")
        for ((h, layout) in listOf(0 to ModelProfile.StatusLayout.CALL_STATE_AT_15, 9 to ModelProfile.StatusLayout.CALL_STATE_AT_15,
                12 to ModelProfile.StatusLayout.NO_CALL_STATE, 23 to ModelProfile.StatusLayout.CALL_STATE_AT_18,
                7 to ModelProfile.StatusLayout.SCOOTER, 18 to ModelProfile.StatusLayout.ZEST)) {
            Frame.writePhoneStatus(ka, h, 7, 42, 15, 12, 2026, CallStatus.IN_CALL, 3, layout)
            w.println("$h 7 42 15 12 2026 1 3 $layout ${hex(ka)}")
        }
    }
    // The turns both apps can read in a route file, by the name Swift gives them. A roundabout has no side, so it is UNKNOWN.
    val turns = listOf(
        "left" to Maneuver.LEFT, "right" to Maneuver.RIGHT, "sharpLeft" to Maneuver.SHARP_LEFT, "sharpRight" to Maneuver.SHARP_RIGHT,
        "slightLeft" to Maneuver.SLIGHT_LEFT, "slightRight" to Maneuver.SLIGHT_RIGHT, "keepLeft" to Maneuver.KEEP_LEFT, "keepRight" to Maneuver.KEEP_RIGHT,
        "uTurnLeft" to Maneuver.UTURN_LEFT, "uTurnRight" to Maneuver.UTURN_RIGHT, "roundabout" to Maneuver.UNKNOWN, "end" to Maneuver.DESTINATION,
    )
    File(out, "turns.txt").printWriter().use { w ->
        w.println("# 5A 4E turns from the Kotlin core: turn, metres to it, metres to the end, then the plain bytes")
        for ((name, m) in turns) for ((to, left) in listOf(70_000 to 20_000_000, 1_400 to 86_200, 240 to 6_200, 40 to 900, 30 to 60, 10 to 15)) {
            // As the app's Guidance.Step builds it.
            val arriving = left <= Nav.ARRIVING_M
            val f = ClusterFrames.nav(
                to, 0, left, if (arriving) Nav.ARRIVED else m.code,
                if (arriving) Nav.PREFIX_NONE else Nav.prefix(to, m.side), navigating = left > Nav.ARRIVED_M,
            )
            w.println("$name $to $left ${hex(f)}")
        }
        w.println("off 0 0 ${hex(ClusterFrames.navOff())}")
    }
}
