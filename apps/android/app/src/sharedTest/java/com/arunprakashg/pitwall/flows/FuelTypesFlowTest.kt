package com.arunprakashg.pitwall.flows

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.surfaces.DeepLink
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Which fuel went in at each fill-up, what each fuel costs, and fill-ups logged before there were fuels. */
@RunWith(AndroidJUnit4::class)
class FuelTypesFlowTest {

    private val yesterday = System.currentTimeMillis() - 24 * 3_600_000L

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context ->
        runBlocking {
            // Spotted from the gauge yesterday, 29% to 83%: about 6 L of E20 at ₹ 118.
            PitwallDb.get(ctx).garage().insert(
                FillUp(atMs = yesterday, odoKm = 12_000.0, litres = 6.0, pricePerLitre = 118.0, full = false, auto = true, fromPct = 29, toPct = 83),
            )
        }
    }
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    /** The edit sheet's own fuel chips, apart from any others on screen. */
    private val inSheet = hasAnyAncestor(hasTestTag("fill-sheet"))

    private val garage get() = PitwallDb.get(freshApp.context).garage()
    private fun fills() = runBlocking { garage.fillUps().first() }

    @Test fun aFillUpSaysWhichFuelWentInAndEachFuelKeepsItsPrice() {
        val context = freshApp.context
        val paidOn = SimpleDateFormat("d MMM", Locale.UK).format(Date(yesterday))
        ActivityScenario.launch<com.arunprakashg.pitwall.ui.MainActivity>(DeepLink.intent(context, "Fuel")).use {
            // The fill-up opens as the board shows it: what the gauge saw, the usual fuel, its price and the total.
            rule.onNodeWithTag("fill-up").scrollTap()
            rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("fill-sheet")).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("About 6.0 L went in").assertExists()
            rule.onNodeWithText("The gauge went from 29% to 83%. It reads in steps, so type the pump's litres if you have them. Until then it isn't counted as paid.").assertExists()
            rule.onNode(inSheet and hasText("E20 petrol · usual")).assertExists()
            rule.onNodeWithTag("fill-sheet-paid").assert(hasText("≈\u00A0₹\u00A0708"))

            // It was XP95, never bought before: no price until the rider types the pump's.
            rule.onNode(inSheet and hasTestTag("fuel-XP95")).tap()
            rule.onNodeWithText("per litre, type it").assertExists()
            rule.onNodeWithTag("fill-sheet-price").performTextInput("135")
            rule.onNodeWithTag("fill-sheet-paid").assert(hasText("≈\u00A0₹\u00A0810"))
            rule.onNodeWithTag("fill-sheet-save").scrollTap()
            rule.waitUntil(5_000) { fills().single().fuel == "XP95" }
            val f = fills().single()
            assertEquals(135.0, f.pricePerLitre!!, 0.0)
            assertEquals(6.0, f.litres, 0.0)
            assertTrue(f.auto)   // still the gauge's litres
            rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("fill-sheet")).fetchSemanticsNodes().isEmpty() }
            rule.onNodeWithText("XP95 · Logged from the gauge", useUnmergedTree = true).assertExists()

            // Fuel prices: each fuel, its last price, and the usual one.
            rule.onNodeWithTag("fuel-prices-link").scrollTap()
            rule.onNodeWithTag("fuel-prices").assertExists()
            rule.onNodeWithText("Last paid $paidOn").assertExists()
            rule.onNodeWithText("₹ 135.00").assertExists()
            // E20 is still usual, and its only fill-up became XP95, so it is costed at Bengaluru's price.
            rule.onNodeWithText("Usual · Bengaluru's, set yours").assertExists()
            rule.onNodeWithText("Not used yet").assertExists()   // XP100
            rule.onNodeWithTag("price-XP100").scrollTap()
            rule.onNodeWithTag("price-XP100-field").performTextInput("140")
            assertEquals(140.0, Settings(context).fuelPriceSet("XP100")!!.first, 0.0)
            assertNull(Settings(context).fuelPriceSet("XP95"))

            // A fuel of the rider's own, then XP95 made the usual one.
            rule.onNodeWithTag("add-fuel").scrollTap()
            rule.onNodeWithTag("add-fuel-name").performTextInput("Power 99")
            rule.onNodeWithTag("add-fuel-save").tap()
            rule.onNodeWithTag("price-Power 99").performScrollTo().assertExists()
            assertEquals(listOf("Power 99"), Settings(context).customFuels)
            rule.onNodeWithTag("usual-change").scrollTap()
            rule.onNodeWithTag("fuel-XP95").scrollTap()
            rule.onNodeWithTag("usual-fuel").assert(hasText("XP95"))
            assertEquals("XP95", Settings(context).usualFuel)
            rule.onNodeWithText("Fill up with E20 petrol a few times to compare").performScrollTo().assertExists()
        }

        // Not a fill-up after all.
        ActivityScenario.launch<com.arunprakashg.pitwall.ui.MainActivity>(DeepLink.intent(context, "Fuel")).use {
            rule.onNodeWithTag("fill-up").scrollTap()
            rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("fill-sheet")).fetchSemanticsNodes().isNotEmpty() }
            rule.onNode(inSheet and hasText("XP95 · usual")).assertExists()
            rule.onNodeWithTag("fill-sheet-remove").scrollTap()
            rule.waitUntil(5_000) { fills().isEmpty() }
        }
    }

    @Test fun pickingAFuelBoughtBeforeTakesItsLastPrice() {
        val context = freshApp.context
        runBlocking { garage.insert(FillUp(atMs = yesterday - 5 * 86_400_000L, odoKm = 11_700.0, litres = 9.4, pricePerLitre = 132.5, fuel = "XP95")) }
        ActivityScenario.launch<com.arunprakashg.pitwall.ui.MainActivity>(DeepLink.intent(context, "Fuel")).use {
            rule.onAllNodes(hasTestTag("fill-up")).onFirst().performScrollTo().tap()   // newest first: the gauge's
            rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("fill-sheet")).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("fill-sheet-price").assert(hasText("118.00"))
            rule.onNode(inSheet and hasTestTag("fuel-XP95")).tap()
            rule.onNodeWithTag("fill-sheet-price").assert(hasText("132.50"))
            rule.onNodeWithText("per litre, your last XP95").assertExists()
            rule.onNodeWithTag("fill-sheet-paid").assert(hasText("≈\u00A0₹\u00A0795"))
        }
    }

    @Test fun economyIsComparedOnceTwoFuelsHaveTanksOfTheirOwn() {
        val context = freshApp.context
        runBlocking {
            garage.deleteFillUp(fills().single().id)
            // Brim to brim: three tanks of E20 at 30 km/l, then three of XP95 at 33 km/l.
            var odo = 10_000.0
            listOf("E20", "E20", "E20", "XP95", "XP95", "XP95", "XP95").forEachIndexed { i, fuel ->
                val prev = if (i == 0) null else listOf("E20", "E20", "E20", "XP95", "XP95", "XP95", "XP95")[i - 1]
                val km = when (prev) { null -> 0.0; "E20" -> 300.0; else -> 330.0 }
                odo += km
                garage.insert(FillUp(atMs = yesterday + i * 86_400_000L / 10, odoKm = odo, litres = 10.0, pricePerLitre = 118.0, fuel = fuel))
            }
        }
        ActivityScenario.launch<com.arunprakashg.pitwall.ui.MainActivity>(DeepLink.intent(context, "Fuel")).use {
            rule.onNodeWithTag("fuel-prices-link").scrollTap()
            rule.onNodeWithTag("economy-by-fuel").performScrollTo()
            rule.onNodeWithText("30.0 km/l").assertExists()
            rule.onNodeWithText("33.0 km/l").assertExists()
            rule.onNodeWithText("3 tanks · 900 km").assertExists()
            rule.onNodeWithText("3 tanks · 990 km").assertExists()
        }
    }

    /** A phone with fill-ups saved before fuels existed: they read as E20 and keep their figures, and a fuel change is backed up. */
    @Test fun fillUpsFromBeforeFuelsAreE20() {
        val context = freshApp.context
        val name = "v7-fuel-test.db"
        context.deleteDatabase(name)
        val schema = JSONObject(File("../core/data/schemas/com.arunprakashg.pitwall.data.rides.PitwallDb/7.json").readText()).getJSONObject("database")
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name).apply { parentFile?.mkdirs() }, null).use { db ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val e = entities.getJSONObject(i)
                val table = e.getString("tableName")
                db.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = e.optJSONArray("indices") ?: continue
                for (k in 0 until indices.length()) db.execSQL(indices.getJSONObject(k).getString("createSql").replace("\${TABLE_NAME}", table))
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            // The trigger as version 7 made it, without the fuel.
            db.execSQL(
                "CREATE TRIGGER fill_up_rev AFTER UPDATE ON fill_up WHEN NEW.rev <= OLD.rev AND (NEW.atMs IS NOT OLD.atMs OR NEW.odoKm IS NOT OLD.odoKm OR " +
                    "NEW.litres IS NOT OLD.litres OR NEW.pricePerLitre IS NOT OLD.pricePerLitre OR NEW.full IS NOT OLD.full OR NEW.auto IS NOT OLD.auto) " +
                    "BEGIN UPDATE fill_up SET rev = OLD.rev + 1, syncedRev = OLD.syncedRev WHERE id = NEW.id; END",
            )
            db.execSQL("INSERT INTO fill_up (atMs, odoKm, litres, pricePerLitre, full, auto, uuid, rev, syncedRev) VALUES (1765000000000, 11800.5, 7.25, 104.5, 1, 0, 'u-1', 3, 3)")
            db.version = 7
        }

        val db = PitwallDb.open(context, name)
        try {
            val f = runBlocking { db.garage().fillUps().first() }.single()
            assertEquals(FillUp.E20, f.fuel)
            assertEquals(7.25, f.litres, 0.0)
            assertEquals(104.5, f.pricePerLitre!!, 0.0)
            assertEquals(11800.5, f.odoKm!!, 0.0)
            assertNull(f.fromPct)
            assertEquals(3L, f.rev)
            // Changing only the fuel is a change the backup has to see.
            runBlocking { db.garage().update(f.copy(fuel = "XP95")) }
            val after = runBlocking { db.garage().fillUps().first() }.single()
            assertEquals("XP95", after.fuel)
            assertEquals(4L, after.rev)
            assertEquals(3L, after.syncedRev)
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
}
