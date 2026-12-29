package com.arunprakashg.pitwall.flows

import android.app.Activity
import android.content.Intent
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.store.Play
import com.arunprakashg.pitwall.store.Reviews
import com.arunprakashg.pitwall.store.Updates
import com.arunprakashg.pitwall.ui.MainActivity
import com.google.android.gms.tasks.Task
import com.google.android.play.core.appupdate.testing.FakeAppUpdateManager
import com.google.android.play.core.review.ReviewInfo
import com.google.android.play.core.review.ReviewManager
import com.google.android.play.core.review.testing.FakeReviewManager
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A newer version is offered in the Garage and never pressed on anyone, and Google Play is asked for a rating rarely. */
@RunWith(AndroidJUnit4::class)
class StorePromptsFlowTest {
    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val context get() = freshApp.context
    private val play by lazy { FakeAppUpdateManager(context) }
    private var asked = 0
    private val realInstaller = Play.installer
    private val realInstalledAt = Play.installedAt
    private val realUpdates = Updates.open
    private val realReviews = Reviews.open
    private val realTrouble = Reviews.troubleAt

    @Before fun fromGooglePlay() {
        Play.installer = { "com.android.vending" }
        Updates.open = { play }
        val fake = FakeReviewManager(context)
        Reviews.open = {
            object : ReviewManager by fake {
                override fun launchReviewFlow(activity: Activity, info: ReviewInfo): Task<Void> { asked++; return fake.launchReviewFlow(activity, info) }
            }
        }
        Reviews.troubleAt = { null }
        Play.installedAt = { NOW - 30 * Reviews.DAY_MS }
        Reviews.clock = { NOW }
    }

    @After fun putBack() {
        Play.installer = realInstaller; Play.installedAt = realInstalledAt
        Updates.open = realUpdates
        Reviews.open = realReviews; Reviews.troubleAt = realTrouble; Reviews.clock = System::currentTimeMillis
    }

    private fun look() { rule.runOnUiThread { Updates.check(context) }; settle() }
    private fun settle() { shadowOf(android.os.Looper.getMainLooper()).idle(); rule.waitForIdle() }

    @Test fun aNewVersionIsOfferedDownloadedAndRestartedInto() {
        play.setUpdateAvailable(99)
        look()
        rule.onNodeWithText("Update ready to get").assertExists()

        rule.onNodeWithTag("update-go").scrollTap(); settle()
        assertTrue("Google Play asks once more", play.isConfirmationDialogVisible)
        play.userAcceptsUpdate(); play.downloadStarts(); settle()
        rule.onNodeWithTag("update-strip").assertDoesNotExist()   // Play shows the progress, and the app stays in use

        play.downloadCompletes(); settle()
        rule.onNodeWithText("Update downloaded").assertExists()
        rule.onNodeWithTag("update-hide").assertDoesNotExist()
        assertFalse(play.isInstallSplashScreenVisible)
        rule.onNodeWithTag("update-go").scrollTap(); settle()
        assertTrue(play.isInstallSplashScreenVisible)
    }

    @Test fun puttingItOffHidesItUntilTheVersionAfter() {
        play.setUpdateAvailable(99)
        look()
        rule.onNodeWithTag("update-hide").scrollTap(); settle()
        rule.onNodeWithTag("update-strip").assertDoesNotExist()

        // Settings still has it, for a rider who changes their mind.
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("about-version").performScrollTo().assertTextContains("Update ready to get")

        // The app closed and opened again: still hidden, until there is a newer one.
        nextStart()
        rule.tab("Garage").performClick()
        rule.onNodeWithTag("update-strip").assertDoesNotExist()
        play.setUpdateAvailable(100)
        nextStart()
        rule.onNodeWithTag("update-strip").assertExists()
    }

    /** What a new process does: nothing is known, but what was put off is still written down. */
    private fun nextStart() {
        val prefs = context.getSharedPreferences("store", android.content.Context.MODE_PRIVATE)
        val hidden = prefs.getInt("update_hidden", 0)
        Updates.forget(context)
        prefs.edit().putInt("update_hidden", hidden).commit()
        look()
    }

    @Test fun sayingNoToGooglePlayLeavesTheOfferThere() {
        play.setUpdateAvailable(99)
        look()
        rule.onNodeWithTag("update-go").scrollTap(); settle()
        play.userRejectsUpdate(); settle()
        rule.onNodeWithTag("update-strip").assertExists()
        rule.onNodeWithTag("update-go").scrollTap(); settle()
        assertTrue(play.isConfirmationDialogVisible)
    }

    @Test fun aBuildFromElsewhereSaysNothing() {
        Play.installer = { null }
        play.setUpdateAvailable(99)
        look()
        rule.onNodeWithTag("update-strip").assertDoesNotExist()
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("about-version").performScrollTo()
        rule.onNodeWithText("You have the latest").assertDoesNotExist()
        rides(9)
        assertFalse(runBlocking { Reviews.due(context) })
    }

    @Test fun settingsHasTheVersionTheStorePageAndAWayToWrite() {
        play.setUpdateNotAvailable()
        look()
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("about-version").performScrollTo().assertTextContains("You have the latest")
        rule.onNodeWithTag("about-rate").scrollTap()
        assertEquals("market://details?id=com.arunprakashg.twistgrip", opened().dataString)
        rule.onNodeWithTag("about-feedback").scrollTap()
        opened().let {
            assertEquals(Intent.ACTION_SENDTO, it.action)
            assertTrue(it.dataString, it.dataString!!.startsWith("mailto:support@arunprakashg.com?subject=Twistgrip"))
        }
    }

    private fun opened() = shadowOf(rule.activity).nextStartedActivity

    @Test fun aRatingIsAskedForOnceAfterTheFifthRide() {
        rides(4)
        rideJustSaved()
        assertFalse("four rides are too few", runBlocking { Reviews.due(context) })
        rides(1)
        rule.activityRule.scenario.recreate()
        rule.waitUntil(10_000) { settle(); asked == 1 }

        // The next ride the same day asks nothing, nor does one on the same version months later.
        rideJustSaved()
        assertFalse(runBlocking { Reviews.due(context) })
        Reviews.clock = { NOW + 200 * Reviews.DAY_MS }
        rideJustSaved()
        assertFalse(runBlocking { Reviews.due(context) })
    }

    @Test fun noRatingIsAskedForAtABadMoment() {
        rides(9)
        assertFalse("no ride has just been saved", runBlocking { Reviews.due(context) })
        rideJustSaved()
        assertTrue(runBlocking { Reviews.due(context) })

        fun notWhen(why: String, set: () -> Unit, back: () -> Unit) { set(); assertFalse(why, runBlocking { Reviews.due(context) }); back() }
        notWhen("the bike is on", { BikeRepository.linkFlow.value = LinkState.STREAMING }, { BikeRepository.linkFlow.value = LinkState.WAITING_FOR_BIKE })
        notWhen("the demo is on", { Settings(context).demoBike = true }, { Settings(context).demoBike = false })
        notWhen("the app crashed today", { Reviews.troubleAt = { NOW - 1_000 } }, { Reviews.troubleAt = { null } })
        notWhen("used for a day only", { Play.installedAt = { NOW - Reviews.DAY_MS } }, { Play.installedAt = { NOW - 30 * Reviews.DAY_MS } })
        notWhen("the ride was yesterday", { Reviews.clock = { NOW + Reviews.DAY_MS } }, { Reviews.clock = { NOW } })
        assertTrue(runBlocking { Reviews.due(context) })
    }

    private fun rideJustSaved() = Reviews.rideSaved(context)

    private fun rides(n: Int) = runBlocking {
        repeat(n) {
            val at = NOW - (it + 1) * 3_600_000L
            PitwallDb.get(context).rides().insert(Ride(startMs = at, endMs = at + 1_200_000, distanceKm = 12.0, durationS = 1_200, origin = RideOrigin.BIKE))
        }
    }

    @Test @Config(qualifiers = "w360dp-h4000dp-xhdpi") @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun theStripAndTheSectionFitANarrowPhoneWithVeryLargeText() {
        play.setUpdateAvailable(99)
        look()
        RuntimeEnvironment.setFontScale(1.5f)
        rule.activityRule.scenario.recreate()
        rule.awaitNode(hasTestTag("update-strip"))
        rule.assertTextFits("update-strip", atLeast = 2)
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("about-feedback").performScrollTo()
        rule.assertTextFits("settings", atLeast = 20)
    }

    private companion object { val NOW = System.currentTimeMillis() }
}
