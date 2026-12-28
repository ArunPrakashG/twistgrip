package com.arunprakashg.pitwall.flows

import android.app.Activity
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.documents.BikeDocument
import com.arunprakashg.pitwall.documents.DocKind
import com.arunprakashg.pitwall.documents.DocumentReminders
import com.arunprakashg.pitwall.documents.Documents
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Papers under a bike's profile (#142): the rider adds one with a photo and the day it runs out, is reminded on the
 * chosen day and on the last day and never again, and renews or deletes it. Made-up bikes and papers.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h3000dp")   // tall, so the whole page is on screen
@GraphicsMode(GraphicsMode.Mode.NATIVE)   // the photos are really read
class DocumentsFlowTest {
    private var bikeId = 0L

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp(seed = { ctx ->
        at(2026, 12, 10, 9, 0)
        ctx.getSystemService(NotificationManager::class.java).cancelAll()
        runBlocking { bikeId = Bikes.add(ctx, "02:00:00:31:00:01", "RTR310_0001", Bikes.defaultName(Models.RTR_310.id), Models.RTR_310.id).id }
    })
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val app get() = freshApp.context.applicationContext as Application
    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int) {
        val ms = LocalDateTime.of(y, m, d, h, min).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        DocumentReminders.clock = { ms }
    }
    private fun count(tag: String) = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().size
    private fun docs() = runBlocking { Documents.load(app) }
    private fun put(d: BikeDocument) = runBlocking { Documents.save(app, d) }
    /** What Android runs when the alarm goes off. */
    private fun alarmGoesOff() = runBlocking { DocumentReminders.run(app) }
    private fun notices() = app.getSystemService(NotificationManager::class.java).activeNotifications
        .filter { it.notification.channelId == "documents" }.map { it.notification }
    private fun title() = notices().single().extras.getCharSequence("android.title").toString()
    private fun text() = notices().single().extras.getCharSequence("android.text")?.toString()
    private fun clearNotices() = app.getSystemService(NotificationManager::class.java).cancelAll()

    private fun openYourBike() {
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-your-bike").scrollTap()
        rule.waitUntil(5_000) { count("documents") == 1 }
    }

    private fun photo(color: Int): Uri {
        val f = File.createTempFile("paper", ".jpg", app.cacheDir)
        val b = Bitmap.createBitmap(600, 800, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        return Uri.fromFile(f)
    }

    /** Answers the file picker that is up with [uri]. */
    private fun pick(uri: Uri) {
        val shadow = shadowOf(rule.activity)
        var asked: Intent? = null
        rule.waitUntil(5_000) { asked = asked ?: shadow.nextStartedActivityForResult?.intent; asked != null }
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, asked!!.action)
        rule.runOnUiThread { shadow.receiveResult(asked, Activity.RESULT_OK, Intent().setData(uri)) }
    }

    private fun setDate(typed: String) {
        rule.onNodeWithTag("document-until").scrollTap()
        rule.onNodeWithContentDescription("Switch to text input mode").performClick()
        rule.onNode(hasSetTextAction()).performTextReplacement(typed)
        rule.onNodeWithTag("document-date-set").performClick()
    }

    @Test fun addsInsuranceAndIsRemindedOnTheDayAndOnTheLastDay() {
        openYourBike()
        rule.onNodeWithTag("document-add").scrollTap()
        rule.waitUntil(5_000) { count("document-save") == 1 }

        // Insurance is no use without its date; with one, a copy is optional.
        rule.onNodeWithTag("document-save").assertIsNotEnabled()
        setDate("01142027")
        rule.onNodeWithText("14 Jan 2027").assertExists()
        rule.onNodeWithText("30 days before").assertExists()
        rule.onNodeWithTag("document-pick").scrollTap()
        pick(photo(Color.LTGRAY))
        rule.waitUntil(5_000) { count("document-copy") == 1 }
        rule.onNodeWithTag("document-save").assertIsEnabled().scrollTap()

        // Back on Your bike, not yet near its end.
        rule.waitUntil(5_000) { count("document-row-Insurance") == 1 }
        rule.onNodeWithTag("document-row-Insurance").assertTextContains("Valid until 14 Jan 2027")
        val saved = docs().single()
        assertEquals(bikeId, saved.bikeId)
        assertEquals("Insurance.jpg", saved.file)
        assertTrue(Documents.copy(app, saved)!!.length() > 0)
        assertFalse("the draft is gone", File(app.cacheDir, "document-draft").exists())

        // Quiet until ten on the chosen day.
        alarmGoesOff(); assertEquals(0, notices().size)
        at(2026, 12, 15, 9, 59); alarmGoesOff(); assertEquals(0, notices().size)
        at(2026, 12, 15, 10, 4); alarmGoesOff()
        assertEquals("Insurance runs out in 30 days", title())
        assertEquals("Your RTR 310. Valid until 14 Jan 2027.", text())
        assertEquals(listOf("Open", "Remind me in a week"), notices().single().actions.map { it.title.toString() })

        // Once: the same day again says nothing more.
        clearNotices(); alarmGoesOff(); assertEquals(0, notices().size)

        // "Remind me in a week" brings one more.
        runBlocking { DocumentReminders.again(app, saved.id) }
        at(2026, 12, 22, 10, 1); alarmGoesOff()
        assertEquals("Insurance runs out in 23 days", title())

        // The last day, then nothing.
        clearNotices()
        at(2027, 1, 14, 10, 0); alarmGoesOff()
        assertEquals("Insurance runs out today", title())
        assertEquals("Your RTR 310.", text())
        assertEquals(listOf("Open"), notices().single().actions.map { it.title.toString() })
        clearNotices()
        at(2027, 2, 1, 10, 0); alarmGoesOff(); assertEquals(0, notices().size)
    }

    @Test fun ranOutComesFirstAndIsRenewedThenDeleted() {
        val rc = put(BikeDocument(kind = DocKind.Rc, bikeId = bikeId))
        put(BikeDocument(kind = DocKind.Insurance, bikeId = bikeId, until = LocalDate.of(2027, 1, 14)))
        val puc = put(BikeDocument(kind = DocKind.Puc, bikeId = bikeId, until = LocalDate.of(2026, 12, 18)))
        put(BikeDocument(kind = DocKind.Licence, bikeId = null, until = LocalDate.of(2034, 8, 3)))
        at(2026, 12, 22, 9, 0)
        openYourBike()

        fun top(kind: String) = rule.onNodeWithTag("document-row-$kind").fetchSemanticsNode().positionInRoot.y
        assertTrue(top("Puc") < top("Insurance") && top("Insurance") < top("Rc") && top("Rc") < top("Licence"))
        rule.onNodeWithTag("document-row-Puc").assertTextContains("Ran out on 18 Dec").assertTextContains("RAN OUT")
        rule.onNodeWithTag("document-row-Insurance").assertTextContains("23 DAYS")
        rule.onNodeWithTag("document-row-Rc").assertTextContains("No end date set")
        rule.onNodeWithTag("document-row-Licence").assertTextContains("Valid until 3 Aug 2034 · for all your bikes")

        // Renewed: a new copy and a new date.
        rule.onNodeWithTag("document-row-Puc").scrollTap()
        rule.waitUntil(5_000) { count("document") == 1 }
        rule.onNodeWithText("No more reminders for this date").assertExists()
        rule.onNodeWithTag("document-replace").scrollTap()
        rule.waitUntil(5_000) { count("document-pick") == 1 }
        rule.onNodeWithTag("document-pick").scrollTap()
        pick(photo(Color.WHITE))
        rule.waitUntil(5_000) { count("document-picture") == 1 }
        val first = docs().first { it.id == puc.id }
        assertEquals("PUC.jpg", first.file)
        setDate("06182027")
        rule.waitUntil(5_000) { docs().first { it.id == puc.id }.until == LocalDate.of(2027, 6, 18) }
        rule.onNode(hasTestTag("document-remind")).assertExists()
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Next on 19 May 2027")).fetchSemanticsNodes().size == 1 }

        // Stepping "Remind me" goes 30, 15, 7, off.
        rule.onNodeWithTag("document-remind").scrollTap()
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Next on 3 Jun 2027")).fetchSemanticsNodes().size == 1 }

        // Deleted, copy and all.
        val file = Documents.copy(app, docs().first { it.id == puc.id })!!
        rule.hold(rule.onNodeWithTag("document-delete"))
        rule.waitUntil(5_000) { count("documents") == 1 && count("document") == 0 }
        assertEquals(0, count("document-row-Puc"))
        assertFalse(file.exists())
        assertNotEquals(0, docs().count { it.id == rc.id })
    }

    @Test fun aForgottenBikesPapersStayQuietAndTheLicenceIsUnderEveryBike() {
        put(BikeDocument(kind = DocKind.Puc, bikeId = bikeId, until = LocalDate.of(2026, 12, 20), remindDays = 7))
        put(BikeDocument(kind = DocKind.Licence, bikeId = null, until = LocalDate.of(2026, 12, 25), remindDays = 7))
        runBlocking {
            Bikes.add(app, "02:00:00:31:00:02", "RR310_0002", "Track bike", Models.RR_310.id)
            val db = PitwallDb.get(app).bikes()
            db.update(db.get(bikeId)!!.copy(paired = false))   // forgotten
        }
        openYourBike()
        rule.waitUntil(5_000) { count("document-row-Licence") == 1 }
        assertEquals(0, count("document-row-Puc"))

        at(2026, 12, 20, 10, 0); alarmGoesOff()
        assertEquals("Driving licence runs out in 5 days", title())
        assertEquals("Valid until 25 Dec 2026.", text())
    }

    @Test fun somethingElseNeedsNoDateAndAFileThatIsNoPaperIsRefused() {
        openYourBike()
        rule.onNodeWithTag("document-add").scrollTap()
        rule.waitUntil(5_000) { count("document-save") == 1 }
        rule.onNodeWithTag("document-kind-Other").scrollTap()
        rule.onNodeWithTag("document-name").performTextInput("Warranty / card")
        assertEquals("a reminder needs a date first", 0, count("document-remind"))
        rule.onNodeWithTag("document-save").assertIsNotEnabled()

        rule.onNodeWithTag("document-pick").scrollTap()
        pick(Uri.fromFile(File.createTempFile("notes", ".txt", app.cacheDir).apply { writeText("not a picture") }))
        rule.waitUntil(5_000) { count("document-problem") == 1 }
        rule.onNodeWithText("That isn't a photo or a PDF").assertExists()

        rule.onNodeWithTag("document-pick").scrollTap()
        pick(photo(Color.GRAY))
        rule.waitUntil(5_000) { count("document-copy") == 1 }
        assertEquals(0, count("document-problem"))
        rule.onNodeWithTag("document-save").scrollTap()
        rule.waitUntil(5_000) { count("document-row-Other") == 1 }
        val saved = docs().single()
        assertEquals("Warranty / card", saved.title)
        assertEquals("Warranty   card.jpg", saved.file)
        assertNull(saved.until)
    }
}
