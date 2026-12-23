package com.arunprakashg.pitwall.wear

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationText
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import com.arunprakashg.pitwall.protocol.Indicator
import com.arunprakashg.pitwall.protocol.WearLink

/*
 * What the Twistgrip watch face shows, as complications: the face is Watch Face Format, so it
 * has no code of its own and reads the bike through these. Other faces can use them too.
 */

private fun text(s: String): ComplicationText = PlainComplicationText.Builder(s).build()

private fun openApp(context: Context): PendingIntent =
    PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

/** Revs on the arc, the gear as text and the speed as title. No data while parked, so faces hide it. */
class RideComplication : SuspendingComplicationDataSourceService() {
    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData =
        WearState.ride.value?.let { ride(this, it) } ?: NoDataComplicationData()

    override fun getPreviewData(type: ComplicationType): ComplicationData =
        ride(this, WearLink.Ride(speedKmh = 62, gear = 3, fuelPct = 35, rangeKm = 118, deciKm = 124, startMs = 0, demo = true, rpm = 6_200))

    companion object {
        const val MAX_RPM = 12_000f

        fun ride(context: Context, r: WearLink.Ride): ComplicationData {
            val gear = if (r.gear == 0) "N" else r.gear.toString()
            return RangedValueComplicationData.Builder(
                value = r.rpm.toFloat().coerceIn(0f, MAX_RPM), min = 0f, max = MAX_RPM,
                contentDescription = text("${r.speedKmh} km/h, ${if (r.gear == 0) "neutral" else "gear $gear"}, ${r.rpm} rpm"),
            )
                .setText(text(gear))
                // In km/h whatever the rider's units: the watch face prints "km/h" under it, and it is a separate
                // app that can be older than this one.
                .setTitle(text(r.speedKmh.toString()))
                .setTapAction(openApp(context))
                .build()
        }
    }
}

/**
 * Riding or parked, and the indicators, as one number a face can test without string compares:
 * 0 parked; otherwise 1 + 2 if the left indicator is on + 4 if the right one is (hazards are 7).
 */
class SignalsComplication : SuspendingComplicationDataSourceService() {
    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData =
        signals(WearState.ride.value)

    override fun getPreviewData(type: ComplicationType): ComplicationData = signals(null)

    companion object {
        fun value(r: WearLink.Ride?): Int = when {
            r == null -> 0
            else -> 1 +
                (if (r.indicator == Indicator.LEFT || r.indicator == Indicator.HAZARD) 2 else 0) +
                (if (r.indicator == Indicator.RIGHT || r.indicator == Indicator.HAZARD) 4 else 0)
        }

        fun signals(r: WearLink.Ride?): ComplicationData {
            val what = when {
                r == null -> "Parked"
                r.indicator == Indicator.HAZARD -> "Hazards on"
                r.indicator == Indicator.LEFT -> "Left indicator on"
                r.indicator == Indicator.RIGHT -> "Right indicator on"
                else -> "Riding"
            }
            return RangedValueComplicationData.Builder(value(r).toFloat(), 0f, 7f, text(what))
                .setText(text(what))
                .build()
        }
    }
}

/** Fuel on the arc, with the percentage as text and the range as title. */
class FuelComplication : SuspendingComplicationDataSourceService() {
    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData {
        val ride = WearState.ride.value
        val parked = WearState.parkedNow(this)
        val pct = ride?.fuelPct ?: parked?.fuelPct ?: return NoDataComplicationData()
        return fuel(this, pct, ride?.rangeKm ?: parked?.rangeKm, ride?.shown ?: parked.shown)
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData = fuel(this, 36, 122, Shown(miles = false))

    private fun fuel(context: Context, pct: Int, rangeKm: Int?, shown: Shown): ComplicationData =
        RangedValueComplicationData.Builder(
            pct.toFloat(), 0f, 100f,
            text("Fuel $pct%" + (rangeKm?.let { ", ${shown.whole(it)} ${shown.distUnit} range" } ?: "")),
        )
            .setText(text("$pct%"))
            .setTitle(text("${rangeKm?.let { shown.whole(it) } ?: "--"} ${shown.distUnit}"))
            .setMonochromaticImage(MonochromaticImage.Builder(Icon.createWithResource(context, R.drawable.ic_fuel)).build())
            .setTapAction(openApp(context))
            .build()
}

/** Asks the system to reread the complications whose numbers moved. */
internal object FaceUpdates {
    private var lastRide: Pair<Int, Int>? = null      // rpm and speed rounded, gear folded in below
    private var lastSignals = -1
    private var lastFuel: Triple<Int?, Int?, Boolean>? = null

    fun ride(context: Context, r: WearLink.Ride?) {
        val key = r?.let { (it.rpm / 100) * 100 + it.gear to it.speedKmh }
        if (key != lastRide) { lastRide = key; request(context, RideComplication::class.java) }
        val s = SignalsComplication.value(r)
        if (s != lastSignals) { lastSignals = s; request(context, SignalsComplication::class.java) }
        if (r != null) fuel(context, r.fuelPct, r.rangeKm, r.miles)
    }

    fun fuel(context: Context, pct: Int?, rangeKm: Int?, miles: Boolean) {
        val now = Triple(pct, rangeKm, miles)
        if (now == lastFuel) return
        lastFuel = now
        request(context, FuelComplication::class.java)
    }

    private fun request(context: Context, source: Class<*>) {
        runCatching { ComplicationDataSourceUpdateRequester.create(context, ComponentName(context, source)).requestUpdateAll() }
    }
}
