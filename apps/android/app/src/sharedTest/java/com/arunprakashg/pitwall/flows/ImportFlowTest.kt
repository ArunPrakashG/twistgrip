package com.arunprakashg.pitwall.flows

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.ui.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale

/** Rides recorded by the app before Pitwall (CSV files) show up in the logbook after updating. */
@RunWith(AndroidJUnit4::class)
class ImportFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp(seed = { context ->
        // Two minutes at 36 km/h, 10 m a second: an invented ride in the old CSV format.
        val dir = File(context.filesDir, "rides").apply { mkdirs() }
        val start = 1_772_352_900_000L   // 1 March 2026, 08:15 UTC
        val rows = (0 until 120).joinToString("\n") { i ->
            val odo = 1000.0 + i * 0.01
            String.format(Locale.US, "%d,36,4200,30,3,0,OFF,70,250,85,13,1,%.2f,12.900000,%.6f,900.0,36.0,5.0",
                start + i * 1000L, odo, 77.500000 + i * 0.0001)
        }
        File(dir, "20260301-0815.csv").writeText(
            "t_ms,speed_kmh,rpm,throttle_pct,gear,brake,indicator,fuel_pct,range_km,engine_temp_c," +
                "battery_v,ride_mode,odo_km,lat,lon,alt_m,gps_speed_kmh,gps_acc_m\n$rows\n",
        )
    })
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    @Test fun oldCsvRidesAppearInTheLogbook() {
        rule.tab("Logbook").performClick()
        // Rides sit below the month and the heat map, so scroll the list to them.
        rule.waitUntil(10_000) {
            runCatching { rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("ride-row")) }.isSuccess
        }
        rule.onNodeWithText("IMPORTED").assertExists()
        rule.onNodeWithTag("ride-row").tap()
        rule.onNode(hasContentDescription("1.2 kilometres ridden")).assertExists()
        rule.onNodeWithContentDescription("Export the ride").performClick()
        rule.onNodeWithText("Export GPX").assertExists()
    }
}
