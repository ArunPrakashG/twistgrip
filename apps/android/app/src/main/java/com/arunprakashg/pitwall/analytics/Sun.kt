package com.arunprakashg.pitwall.analytics

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Whether the sun is up at a place and time, worked out on the phone from the US Naval Observatory's short formula
 * for the sun's position. It is good to about a minute this century. Hills and tall buildings on the horizon are not in it.
 */
object Sun {
    /** 1 January 2000, noon UTC, which the formula counts days from. */
    private const val J2000_MS = 946_728_000_000L
    /** Sunset is when the top edge of the sun goes: half its width, and what the air bends the light. */
    private const val HORIZON_DEG = -0.833

    fun isUp(atMs: Long, lat: Double, lon: Double): Boolean {
        val d = (atMs - J2000_MS) / 86_400_000.0
        val g = Math.toRadians(357.529 + 0.98560028 * d)
        val l = Math.toRadians(280.459 + 0.98564736 * d + 1.915 * sin(g) + 0.020 * sin(2 * g))
        val e = Math.toRadians(23.439 - 0.00000036 * d)
        val rightAscension = atan2(cos(e) * sin(l), cos(l))
        val declination = asin(sin(e) * sin(l))
        val hourAngle = Math.toRadians((18.697374558 + 24.06570982441908 * d) * 15 + lon) - rightAscension
        val phi = Math.toRadians(lat)
        val height = asin(sin(phi) * sin(declination) + cos(phi) * cos(declination) * cos(hourAngle))
        return Math.toDegrees(height) > HORIZON_DEG
    }
}
