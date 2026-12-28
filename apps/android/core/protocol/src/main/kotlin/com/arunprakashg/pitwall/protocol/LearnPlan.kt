package com.arunprakashg.pitwall.protocol

import com.arunprakashg.pitwall.protocol.Frame.u8

/**
 * "Teach Twistgrip your bike": the checks a rider walks through on a model nobody has mapped, one
 * press at a time, the way the RTR 310 was mapped. It only listens; nothing here sends a frame.
 */
object Learn {
    enum class Group(val label: String) {
        CONTROLS("Controls"),
        COMPARE("Compare with the cluster"),
        SILENT("Might not signal"),
    }

    enum class Outcome {
        /** The expected byte moved and came back. */
        SEEN,
        /** The rider says it matches the cluster. */
        SAME,
        /** The rider says the cluster shows something else. */
        DIFFERENT,
        /** Nothing arrived, and the rider confirmed nothing happens on the bike. */
        NONE,
    }

    /** What the rider compares against the cluster. */
    enum class Compare { ODOMETER, FUEL, TEMPERATURE }

    /**
     * One check. A control step watches [mask] of byte [byte] in the bike frame [frameId] for [want]
     * (flags), or for any change when [cycles] (a button that steps through values).
     */
    class Step(
        val id: String,
        val group: Group,
        val title: String,
        val sub: String,
        val frameId: Int = 0,
        val byte: Int = 0,
        val mask: Int = 0,
        val want: Int = 0,
        val cycles: Boolean = false,
        val compare: Compare? = null,
        /** The first action's pill, e.g. "Squeeze". */
        val action: String = "Press",
        /** The second pill, e.g. "Release". */
        val back: String = "Release",
        /** The short name used in the checklist and the report, e.g. "Front brake lever". */
        val label: String = title,
    ) {
        /** "B3 · 0x02" for the checklist; empty for steps that read nothing. */
        val where: String
            get() = when {
                compare != null -> "YOU CONFIRM"
                group == Group.SILENT -> "NOTHING OK"
                cycles -> "B$byte · LOW"
                frameId == Frame.ID_LIVE -> "5A 10 · B$byte"
                else -> "B$byte · 0x%02X".format(want)
            }

        /** "5A 11 · BYTE 3" for the ring. */
        val ringLabel: String
            get() = "5A %02X · BYTE $byte".format(frameId)

        val watchesFrame: Boolean get() = group == Group.CONTROLS

        /** The same check, watching the place where [model] is known to carry it. */
        fun on(model: ModelProfile): Step {
            if (model.frames != ModelProfile.Frames.RONIN) return this
            fun at(byte: Int, mask: Int, want: Int, cycles: Boolean = false) =
                Step(id, group, title, sub, frameId, byte, mask, want, cycles, compare, action, back, label)
            return when (id) {
                "indicator-left" -> at(13, 0x06, 0x02)
                "indicator-right" -> at(13, 0x06, 0x04)
                "hazard" -> at(13, 0x06, 0x06)
                // Which way round it reads isn't known, so any change counts.
                "kill-switch" -> at(6, 0xFF, 0, cycles = true)
                else -> this
            }
        }
    }

    /** The checks, in the order the rider is asked. */
    val steps: List<Step> = listOf(
        Step("brake-front", Group.CONTROLS, "Squeeze the front brake lever", "Hold it in until it registers, then let go.",
            Frame.ID_STATUS, 3, 0x02, 0x02, action = "Squeeze", label = "Front brake lever"),
        Step("brake-rear", Group.CONTROLS, "Press the rear brake pedal", "Push it down until it registers, then let go.",
            Frame.ID_STATUS, 3, 0x02, 0x02, action = "Press", label = "Rear brake pedal"),
        Step("side-stand", Group.CONTROLS, "Put the side stand down", "Down until it registers, then fold it back up.",
            Frame.ID_STATUS, 3, 0x40, 0x40, action = "Stand down", back = "Stand up", label = "Side stand"),
        Step("kill-switch", Group.CONTROLS, "Flip the kill switch off", "Off until it registers, then back to run.",
            Frame.ID_STATUS, 3, 0x80, 0x80, action = "Switch off", back = "Back to run", label = "Kill switch"),
        Step("indicator-left", Group.CONTROLS, "Switch the left indicator on", "Push the switch left, then back to centre.",
            Frame.ID_STATUS, 12, 0x03, 0x02, action = "Push left", back = "Centre", label = "Left indicator"),
        Step("indicator-right", Group.CONTROLS, "Switch the right indicator on", "Push the switch right, then back to centre.",
            Frame.ID_STATUS, 12, 0x03, 0x01, action = "Push right", back = "Centre", label = "Right indicator"),
        Step("hazard", Group.CONTROLS, "Switch the hazards on", "Press the hazard button, then press it again to turn them off.",
            Frame.ID_STATUS, 12, 0x03, 0x03, action = "Hazards on", back = "Hazards off", label = "Hazard"),
        Step("ride-mode", Group.CONTROLS, "Change the ride mode", "Press the mode button once. It steps to the next mode.",
            Frame.ID_STATUS, 17, 0x0F, 0, cycles = true, action = "Press mode", label = "Ride mode button"),
        Step("voice", Group.CONTROLS, "Press the voice button", "The one on the left handlebar. Press and let go.",
            Frame.ID_LIVE, 11, 0x05, 0x05, label = "Voice button"),
        Step("odometer", Group.COMPARE, "Odometer", "Is this the same as the cluster's odometer?", compare = Compare.ODOMETER),
        Step("fuel", Group.COMPARE, "Fuel level", "Is this the same fuel level as the cluster?", compare = Compare.FUEL),
        Step("temperature", Group.COMPARE, "Engine temperature", "Is this the same as the cluster's temperature?", compare = Compare.TEMPERATURE),
        Step("silent", Group.SILENT, "Clutch, high beam, pass, horn", "Use each one. On the RTR 310 none of them sends anything.", action = "Use them"),
    )

    fun step(id: String): Step? = steps.firstOrNull { it.id == id }

    /** How long a control step listens before offering "Nothing happens on my bike". */
    const val NO_SIGNAL_MS = 8_000L

    /** Rough time left, for the checklist. */
    fun minutesLeft(done: Int): Int = (((steps.size - done) * 20 + 59) / 60).coerceAtLeast(0)

    /** Watches the frames for one control step. */
    class Detector(val step: Step) {
        enum class Phase { LISTENING, SEEN, DONE }

        var phase = Phase.LISTENING
            private set

        /** The watched byte, last seen; -1 before any frame. */
        var value = -1
            private set

        /** The byte before the press, and when [phase] is SEEN or later, the byte that matched. */
        var before = -1
            private set
        var seenValue = -1
            private set
        var backValue = -1
            private set

        /** The last frame that carried the watched byte, for the live strip. */
        var frame: ByteArray? = null
            private set

        /** False while the control is already active at the start, until it's let go once. */
        private var armed = true

        /** Frames that arrived before the step began; they set the baseline and never count as a press. */
        fun seed(f: ByteArray) {
            val v = read(f) ?: return
            value = v
            before = v
            armed = !active(v)
        }

        fun feed(f: ByteArray) {
            val v = read(f) ?: return
            value = v
            if (step.cycles) {
                if (phase == Phase.LISTENING) {
                    if (before < 0) before = v
                    else if ((v and step.mask) != (before and step.mask)) { seenValue = v; backValue = v; phase = Phase.DONE }
                }
                return
            }
            val on = active(v)
            when (phase) {
                Phase.LISTENING -> when {
                    !armed -> if (!on) { armed = true; before = v }
                    on -> { seenValue = v; phase = Phase.SEEN }
                    else -> before = v
                }
                Phase.SEEN -> if (!on) { backValue = v; phase = Phase.DONE }
                Phase.DONE -> Unit
            }
        }

        private fun active(v: Int) = (v and step.mask) == step.want

        private fun read(f: ByteArray): Int? {
            if (!step.watchesFrame || f.size != Frame.SIZE) return null
            if (u8(f, 0) != Frame.START_BIKE || u8(f, 1) != step.frameId) return null
            frame = f.copyOf()
            return u8(f, step.byte)
        }
    }

    /** Outcomes keyed by step id, as kept per model. */
    class Results(private val map: Map<String, Outcome> = emptyMap()) {
        operator fun get(id: String): Outcome? = map[id]
        val done: Int get() = steps.count { map.containsKey(it.id) }
        val total: Int get() = steps.size
        val complete: Boolean get() = done == total
        val seen: Int get() = steps.count { map[it.id] == Outcome.SEEN || map[it.id] == Outcome.SAME }
        val none: Int get() = steps.count { map[it.id] == Outcome.NONE }
        val different: Int get() = steps.count { map[it.id] == Outcome.DIFFERENT }

        /** The first step with no answer yet, or null when all are answered. */
        val next: Step? get() = steps.firstOrNull { !map.containsKey(it.id) }

        fun with(id: String, o: Outcome) = Results(map + (id to o))
        fun without(id: String) = Results(map - id)

        /** "id:SEEN;id:NONE", in step order. Unknown ids are dropped on parse. */
        fun serialise(): String = steps.mapNotNull { s -> map[s.id]?.let { "${s.id}:${it.name}" } }.joinToString(";")

        /** Plain text for sharing: frames and answers only, no name, VIN or location. */
        fun report(model: ModelProfile): String = buildString {
            appendLine("${model.name} checked with Twistgrip. Read only.")
            appendLine("Key 0x%02X, app codes ${model.appCodes.joinToString(", ")}.".format(model.key))
            appendLine()
            steps.forEach { s ->
                val o = map[s.id]
                val what = when (o) {
                    Outcome.SEEN -> "seen"
                    Outcome.SAME -> "same as the cluster"
                    Outcome.DIFFERENT -> "different from the cluster"
                    Outcome.NONE -> "nothing seen"
                    null -> "not checked"
                }
                val at = if (s.compare == null && s.group == Group.CONTROLS) " (5A %02X byte ${s.byte})".format(s.frameId) else ""
                appendLine("${s.label}: $what$at")
            }
            appendLine()
            appendLine("$seen seen, $none no signal, $different different, ${total - done} not checked.")
        }

        companion object {
            fun parse(text: String?): Results {
                if (text.isNullOrBlank()) return Results()
                val m = LinkedHashMap<String, Outcome>()
                text.split(';').forEach { part ->
                    val (id, name) = part.split(':', limit = 2).let { if (it.size == 2) it[0] to it[1] else return@forEach }
                    val o = Outcome.entries.firstOrNull { it.name == name } ?: return@forEach
                    if (step(id) != null) m[id] = o
                }
                return Results(m)
            }
        }
    }
}
