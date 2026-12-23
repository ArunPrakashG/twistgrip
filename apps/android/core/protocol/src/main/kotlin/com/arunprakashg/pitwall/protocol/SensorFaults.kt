package com.arunprakashg.pitwall.protocol

/** 5A 11 byte 2: one bit per faulty sensor. Only bit 5 is known, the side-stand sensor; the rest show as a code. */
object SensorFaults {
    const val SIDE_STAND = 0x20

    fun sideStand(byte: Int): Boolean = byte > 0 && byte and SIDE_STAND != 0

    /** The bits without a name, as a code; 0 when there are none. */
    fun code(byte: Int): Int = if (byte > 0) byte and SIDE_STAND.inv() else 0

    /** "side-stand sensor", "code 4", or "side-stand sensor, code 4". */
    fun words(byte: Int): String =
        listOfNotNull("side-stand sensor".takeIf { sideStand(byte) }, "code ${code(byte)}".takeIf { code(byte) != 0 }).joinToString(", ")
}
