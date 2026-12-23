package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.bikes.Bike
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.live.LastKnown
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.surfaces.DeepLink
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Economy from one full tank to the next, for a rider with two bikes who sometimes logs a fill-up with the bike off. */
@RunWith(AndroidJUnit4::class)
class TankEconomyFlowTest {
    private val day = 86_400_000L
    private val t0 = System.currentTimeMillis() - 20 * day
    private var mine = 0L
    private var other = 0L

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context ->
        runBlocking {
            val bikes = PitwallDb.get(ctx).bikes()
            mine = bikes.insert(Bike(name = "Mine", modelId = Models.RTR_310.id, addedMs = t0))
            other = bikes.insert(Bike(name = "Other", modelId = Models.RTR_310.id, addedMs = t0 + 1))
            Settings(ctx).bikeId = mine
        }
    }
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    private val garage get() = PitwallDb.get(freshApp.context).garage()
    private fun fill(bike: Long, onDay: Int, odo: Double?, litres: Double, fuel: String = FillUp.E20) = runBlocking {
        garage.insert(FillUp(atMs = t0 + onDay * day, odoKm = odo, litres = litres, pricePerLitre = 118.0, fuel = fuel, bikeId = bike))
    }

    private fun onFuel(check: () -> Unit) = ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, "Fuel")).use { check() }

    @Test fun aFullTankWithNoOdometerStillCountsItsLitres() {
        fill(mine, 0, 1_000.0, 9.0)
        fill(mine, 5, null, 8.0)
        fill(mine, 10, 1_600.0, 9.0)
        onFuel {
            // 600 km on 17 L. Leaving the 8 L out would claim 66.7.
            rule.onNodeWithText("600 km on 2 fill-ups", useUnmergedTree = true).performScrollTo().assertExists()
            rule.onNodeWithText("₹\u00A01,062 · 35.3 km/l", useUnmergedTree = true).assertExists()
        }
    }

    @Test fun theOtherBikesTanksStayOutOfEconomyByFuel() {
        // Three tanks of each fuel in mine, at 30 and 33 km/l, with the other bike filled up in between.
        val fuels = listOf("E20", "E20", "E20", "XP95", "XP95", "XP95", "XP95")
        var odo = 10_000.0
        fuels.forEachIndexed { i, fuel ->
            if (i > 0) odo += if (fuels[i - 1] == "E20") 300.0 else 330.0
            fill(mine, 2 * i, odo, 10.0, fuel)
            fill(other, 2 * i + 1, 2_000.0 + i * 250, 10.0, fuel)
        }
        onFuel {
            rule.onNodeWithTag("fuel-prices-link").scrollTap()
            rule.onNodeWithTag("economy-by-fuel").performScrollTo()
            // The page is up before the fill-ups are read.
            rule.waitUntil(5_000) { rule.onAllNodes(hasText("30.0 km/l")).fetchSemanticsNodes().isNotEmpty() }
            for (line in listOf("30.0 km/l", "3 tanks · 900 km", "33.0 km/l", "3 tanks · 990 km"))
                rule.onNode(hasText(line) and hasAnyAncestor(hasTestTag("economy-by-fuel"))).assertExists()
        }
    }

    @Test fun aFillUpLoggedWithTheBikeOffTakesTheLastOdometer() {
        LastKnown.follow(freshApp.context)
        LastKnown.offer(odo = 123_450, fuel = 20, range = 60, battery = 12, service = 0, now = System.currentTimeMillis() - 2 * 3_600_000L)
        onFuel {
            rule.onNodeWithTag("fill-log").scrollTap()
            rule.onNodeWithTag("fill-odo").assert(hasText("this goes in at 12,345 km, read 2 h ago.", substring = true))
            rule.onNodeWithTag("fill-amount").performScrollTo().performTextInput("1050")
            rule.onNodeWithTag("fill-save").scrollTap()
            rule.waitUntil(5_000) { runBlocking { garage.fillUps().first() }.isNotEmpty() }
        }
        assertEquals(12_345.0, runBlocking { garage.fillUps().first() }.single().odoKm!!, 0.0)
    }
}
