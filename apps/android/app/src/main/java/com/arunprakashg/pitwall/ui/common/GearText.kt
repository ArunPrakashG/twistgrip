package com.arunprakashg.pitwall.ui.common

import com.arunprakashg.pitwall.protocol.Telemetry

/** The gear as every screen shows it: N, 1 to 6, or -- before the bike has said. */
internal fun gearText(gear: Int): String = when (gear) {
    Telemetry.UNKNOWN -> "--"
    0 -> "N"
    else -> gear.toString()
}
