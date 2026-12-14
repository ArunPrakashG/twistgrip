package com.arunprakashg.pitwall.rides

import android.content.Context
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideDao
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import java.io.File

/**
 * Brings rides recorded before Pitwall (one CSV per ride, one row a second) into the database,
 * once. The CSVs move to rides/legacy afterwards rather than being deleted.
 *
 * Columns: t_ms, speed_kmh, rpm, throttle_pct, gear, brake, indicator, fuel_pct, range_km,
 * engine_temp_c, battery_v, ride_mode, odo_km, lat, lon, alt_m, gps_speed_kmh, gps_acc_m
 */
internal object LegacyImport {
    private const val TAG = "LegacyImport"

    suspend fun run(context: Context, dao: RideDao) {
        val dir = Recorder.ridesDir(context)
        val csvs = dir.listFiles { f -> f.isFile && f.name.endsWith(".csv") }?.sortedBy { it.name } ?: return
        if (csvs.isEmpty()) return
        val legacy = File(dir, "legacy").apply { mkdirs() }
        var imported = 0
        for (csv in csvs) {
            try {
                val samples = parse(csv)
                if (samples.isNotEmpty()) {
                    val ride = RideMath.summarise(Ride(origin = RideOrigin.IMPORT, startMs = samples.first().tMs, bikeId = com.arunprakashg.pitwall.data.Bikes.current(context)), samples)
                    if (RideMath.worthKeeping(ride)) { dao.insertWithSamples(ride, samples); imported++ }
                }
            } catch (t: Throwable) {
                BikeLog.w(TAG, "skipping ${csv.name}: $t")
            }
            csv.renameTo(File(legacy, csv.name))
            File(dir, csv.name.removeSuffix(".csv") + ".json").let { if (it.exists()) it.renameTo(File(legacy, it.name)) }
        }
        BikeLog.i(TAG, "imported $imported of ${csvs.size} rides")
    }

    private fun parse(csv: File): List<Sample> = csv.useLines { lines ->
        lines.drop(1).mapNotNull { line ->
            val c = line.split(',')
            if (c.size < 18) return@mapNotNull null
            val t = c[0].toLongOrNull() ?: return@mapNotNull null
            Sample(
                rideId = 0, tMs = t,
                speedKmh = c[1].toIntOrNull(), rpm = c[2].toIntOrNull(), throttlePct = c[3].toIntOrNull(),
                gear = c[4].toIntOrNull(),
                brake = when (c[5]) { "1" -> true; "0" -> false; else -> null },
                fuelPct = c[7].toIntOrNull(), odoKm = c[12].toDoubleOrNull(),
                lat = c[13].toDoubleOrNull(), lon = c[14].toDoubleOrNull(), altM = c[15].toDoubleOrNull(),
            )
        }.distinctBy { it.tMs }.toList()
    }
}
