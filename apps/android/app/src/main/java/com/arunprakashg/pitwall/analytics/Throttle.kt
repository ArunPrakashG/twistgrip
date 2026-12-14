package com.arunprakashg.pitwall.analytics

/**
 * The highest throttle reading that still means shut. The RTR 310's sensor never reads 0: it sits at
 * 5 to 7 % with the grip fully closed (see docs/RTR310-BLE-PROTOCOL.md, 5A 10 byte 10).
 */
internal const val THROTTLE_CLOSED_PCT = 8
