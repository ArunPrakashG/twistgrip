package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.surfaces.DeepLink
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** No fill-ups yet: rides cost Bengaluru's price until the rider sets theirs, and a later fill-up takes over. */
@RunWith(AndroidJUnit4::class)
class FuelPriceFlowTest {

    private var ride = 0L

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context -> runBlocking { seed(ctx) } }
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    private suspend fun seed(ctx: Context) {
        // 5% of the 11 L tank: 0.55 L.
        ride = PitwallDb.get(ctx).rides().insertWithSamples(
            Ride(origin = RideOrigin.DEMO, startMs = System.currentTimeMillis() - 3_600_000, endMs = System.currentTimeMillis() - 1_800_000,
                durationS = 1_800, distanceKm = 20.0, avgSpeedKmh = 40, fuelUsedPct = 5),
            emptyList(),
        )
    }

    private fun rideSays(burned: String, priced: String) =
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, DeepLink.ride(ride))).use {
            rule.onNodeWithTag("ride-fuel").performScrollTo()
            rule.onNodeWithText(burned).assertExists()
            rule.onNodeWithText(priced).assertExists()
        }

    @Test fun theRiderSetsWhatPetrolCosts() {
        val context = freshApp.context
        val today = SimpleDateFormat("d MMM", Locale.UK).format(Date())

        // 0.55 L at ₹ 111.68 is ₹ 61.
        rideSays("≈ 0.55 L burned · ≈\u00A0₹\u00A061", "At ₹\u00A0111.68 a litre, Bengaluru's on 19 Oct; set yours in Settings")

        // Settings says what rides are costed at, and that it is Bengaluru's; the price itself is set on Fuel prices.
        ActivityScenario.launch<MainActivity>(DeepLink.intent(context, "Settings")).use {
            val row = rule.onNodeWithTag("open-fuel-prices").performScrollTo()
            row.assert(hasText("₹\u00A0111.68")).assert(hasText("Bengaluru's, 19\u00A0Oct. Set yours"))
            row.tap()
            rule.onNodeWithTag("fuel-prices").assertExists()
            val usual = "price-${FillUp.E20}"
            rule.onNodeWithTag(usual).scrollTap()
            rule.onNodeWithTag("$usual-field").performTextReplacement("100")
            assertEquals(100.0, Settings(context).fuelPrice!!, 0.0)
            // Nonsense is not a price.
            rule.onNodeWithTag("$usual-field").performTextReplacement("5")
            assertEquals(100.0, Settings(context).fuelPrice!!, 0.0)
            rule.onNodeWithContentDescription("Back").performClick()
            // Back on Settings, the row shows the rider's own price, with no note.
            rule.onNodeWithTag("open-fuel-prices").performScrollTo().assert(hasText("₹\u00A0100.00"))
            rule.onNodeWithText("Set yours", substring = true).assertDoesNotExist()
        }

        rideSays("≈ 0.55 L burned · ≈\u00A0₹\u00A055", "At ₹\u00A0100.00 a litre, your price from $today")

        // The fill-up form starts from it.
        ActivityScenario.launch<MainActivity>(DeepLink.intent(context, "Fuel")).use {
            rule.onNodeWithTag("fill-log").scrollTap()
            rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("log-fill-sheet")).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("fill-price").performScrollTo().assert(hasText("100.00"))
        }

        // A fill-up logged after it is the newer price.
        runBlocking { PitwallDb.get(context).garage().insert(FillUp(atMs = System.currentTimeMillis() + 1_000, odoKm = 12_000.0, litres = 8.0, pricePerLitre = 120.0)) }
        rideSays("≈ 0.55 L burned · ≈\u00A0₹\u00A066", "At ₹\u00A0120.00 a litre, your fill-up on $today")

        // One tank of a premium fuel doesn't reprice the rides: they burn the usual fuel.
        runBlocking { PitwallDb.get(context).garage().insert(FillUp(atMs = System.currentTimeMillis() + 2_000, odoKm = 12_200.0, litres = 9.0, pricePerLitre = 135.0, fuel = "XP100")) }
        rideSays("≈ 0.55 L burned · ≈\u00A0₹\u00A066", "At ₹\u00A0120.00 a litre, your fill-up on $today")

        // Once XP100 is the usual fuel, its price is the one.
        Settings(context).usualFuel = "XP100"
        rideSays("≈ 0.55 L burned · ≈\u00A0₹\u00A074", "At ₹\u00A0135.00 a litre, your fill-up on $today")
    }
}
