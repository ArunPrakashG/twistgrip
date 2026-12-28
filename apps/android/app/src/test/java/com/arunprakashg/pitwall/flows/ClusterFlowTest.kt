package com.arunprakashg.pitwall.flows

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.Icon
import android.os.Build
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.arunprakashg.pitwall.cluster.Calls
import com.arunprakashg.pitwall.cluster.Cluster
import com.arunprakashg.pitwall.cluster.ClusterSetup
import com.arunprakashg.pitwall.cluster.FrameTap
import com.arunprakashg.pitwall.cluster.Guidance
import com.arunprakashg.pitwall.cluster.LabsListener
import com.arunprakashg.pitwall.cluster.PhoneStateReceiver
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.CallStatus
import com.arunprakashg.pitwall.protocol.ClusterFrames
import com.arunprakashg.pitwall.protocol.Maneuver
import com.arunprakashg.pitwall.ui.MainActivity
import com.arunprakashg.pitwall.protocol.ModelProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The cluster link without a bike. Every frame the app would send is logged with "toBike" false,
 * so these flows check exactly what the cluster would have been told.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ClusterFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val phone: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.READ_PHONE_STATE,
        Manifest.permission.ANSWER_PHONE_CALLS,
    )
    @get:Rule(order = 2) val freshApp = FreshApp()
    @get:Rule(order = 3) val rule = createAndroidComposeRule<MainActivity>()

    private val context: Context get() = freshApp.context

    private fun sent() = Cluster.sent.value.map { it.text }
    private fun waitForSent(text: String, timeoutMs: Long = 15_000) =
        rule.waitUntil(timeoutMs) { sent().any { it.startsWith(text) } }

    @Before fun quietCluster() {
        Cluster.setCall(CallStatus.IDLE, 0)
        Guidance.stop()
        Cluster.clearLog()
    }

    private fun openDiagnostics() {
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-diagnostics").scrollTap()
        rule.onNodeWithTag("diagnostics").assertExists()
    }

    @Test fun diagnosticsTestButtonsDescribeEveryFrame() {
        openDiagnostics()
        rule.onNodeWithText("No bike linked: test frames are only logged").assertExists()
        // The live fuel burn's calibration to the gauge is reported here, not on Fuel.
        rule.onNodeWithTag("fuel-calibration").performScrollTo().assert(hasText("Live fuel burn is a model", substring = true))

        // Each tap holds the next arrow for a few seconds, so the rider can check them on the bike.
        rule.onNodeWithTag("diag-arrow").scrollTap()
        rule.onNodeWithTag("diag-arrow").performClick()
        waitForSent("Nav · 150 m · arrow 16")
        assertTrue(sent().toString(), "Nav · 150 m · arrow 0" in sent())
        rule.onNodeWithText("Sent: turn right (16)", substring = true).assertExists()

        rule.onNodeWithTag("diag-track").scrollTap()
        waitForSent("Music · playing")
        assertTrue(sent().toString(), "Title · Twistgrip test" in sent() && "Artist · RTR 310" in sent())

        // A test call rings for 3 s, with the caller repeated, then counts as missed and settles to idle.
        rule.onNodeWithTag("diag-test-call").scrollTap()
        waitForSent("Caller · Twistgrip test")
        waitForSent("Status · call rejected · missed 1")
        assertTrue(sent().count { it == "Caller · Twistgrip test" } >= 3)
        waitForSent("Status · call idle · missed 1")

        assertFalse("nothing reached a bike", Cluster.sent.value.any { it.toBike })
        rule.onNodeWithTag("diag-sent").assertExists()
        rule.onNodeWithTag("diag-clear-sent").scrollTap()
        rule.waitUntil(5_000) { Cluster.sent.value.isEmpty() }
    }

    private fun openCluster() {
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-integrations").scrollTap()
        rule.onNodeWithTag("open-cluster").scrollTap()
        rule.onNodeWithTag("cluster").assertExists()
    }

    private fun phone(state: String) = PhoneStateReceiver().onReceive(
        context,
        Intent(TelephonyManager.ACTION_PHONE_STATE_CHANGED).putExtra(TelephonyManager.EXTRA_STATE, state),
    )

    @Test fun callsOnTheClusterFollowAnAnsweredCall() {
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-calls-music").scrollTap()
        // The phone permissions are already granted, so the switch turns on without a dialog.
        rule.onNodeWithTag("calls-toggle").scrollTap()
        rule.waitUntil(5_000) { Settings(context).callsOnCluster }

        // The number is never read, so the cluster says "Call" rather than who is calling.
        phone(TelephonyManager.EXTRA_STATE_RINGING)
        waitForSent("Caller · Call")
        phone(TelephonyManager.EXTRA_STATE_OFFHOOK)
        waitForSent("Status · call in call · missed 0")
        phone(TelephonyManager.EXTRA_STATE_IDLE)
        // The state that stops the cluster's call timer; it ignores "ended".
        waitForSent("Status · call rejected · missed 0")
        waitForSent("Status · call idle · missed 0")
        assertTrue(sent().toString(), sent().none { it.startsWith("Status · call ended") })

        // The newer Apaches carry the call elsewhere in the frame, and keep "ended".
        val layout = Cluster.statusLayout
        Cluster.statusLayout = ModelProfile.StatusLayout.CALL_STATE_AT_18
        try {
            phone(TelephonyManager.EXTRA_STATE_RINGING)
            phone(TelephonyManager.EXTRA_STATE_OFFHOOK)
            rule.waitUntil(5_000) { Cluster.callStatus == CallStatus.IN_CALL }
            phone(TelephonyManager.EXTRA_STATE_IDLE)
            rule.waitUntil(5_000) { Cluster.callStatus == CallStatus.ENDED }
            rule.waitUntil(10_000) { Cluster.callStatus == CallStatus.IDLE }
        } finally {
            Cluster.statusLayout = layout
        }

        // Missed calls off: an unanswered call is still rejected on the cluster but not counted.
        Cluster.clearLog()
        phone(TelephonyManager.EXTRA_STATE_RINGING)
        waitForSent("Caller · Call")
        phone(TelephonyManager.EXTRA_STATE_IDLE)
        waitForSent("Status · call rejected · missed 0")
        waitForSent("Status · call idle · missed 0")

        // Missed calls on: the count goes up.
        rule.onNodeWithTag("missed-toggle").scrollTap()
        rule.waitUntil(5_000) { Settings(context).clusterMissed }
        phone(TelephonyManager.EXTRA_STATE_RINGING)
        waitForSent("Caller · Call")
        phone(TelephonyManager.EXTRA_STATE_IDLE)
        waitForSent("Status · call rejected · missed 1")
        waitForSent("Status · call idle · missed 1")

        // Both off again: broadcasts are ignored.
        rule.onNodeWithTag("calls-toggle").scrollTap()
        rule.onNodeWithTag("missed-toggle").scrollTap()
        rule.waitUntil(5_000) { !Settings(context).callsOnCluster && !Settings(context).clusterMissed }
        Cluster.clearLog()
        phone(TelephonyManager.EXTRA_STATE_RINGING)
        Thread.sleep(1_500)
        assertTrue(sent().toString(), sent().none { it.startsWith("Caller") })
        phone(TelephonyManager.EXTRA_STATE_IDLE)
    }

    @Test fun aMissingPermissionStaysVisibleInsteadOfSwitchingOff() {
        Settings(context).callsOnCluster = true
        org.robolectric.Shadows.shadowOf(context.applicationContext as android.app.Application)
            .denyPermissions(Manifest.permission.READ_PHONE_STATE)
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-calls-music").scrollTap()
        rule.onNodeWithTag("calls-permission").performScrollTo().assertExists()
        assertTrue("the rider's switch is kept", Settings(context).callsOnCluster)
    }

    private fun openExperimental() {
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-experimental").scrollTap()
        rule.onNodeWithTag("experimental").assertExists()
    }

    private fun back() {
        rule.onNodeWithContentDescription("Back").tap()   // the page is a row longer, so it can be scrolled out of reach
        rule.waitForIdle()
    }

    private fun top(tag: String) = rule.onNodeWithTag(tag).fetchSemanticsNode().positionInRoot.y

    /** What Android's own settings page does when the rider allows or takes back notification access. */
    private fun allowNotificationAccess(on: Boolean) {
        val me = ComponentName(context, LabsListener::class.java).flattenToString()
        android.provider.Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", if (on) me else "")
    }

    @Test fun experimentalSaysWhatIsMissingUntilItCanWork() {
        assumeTrue("only the system can change notification access on a device", Build.FINGERPRINT == "robolectric")
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-experimental").performScrollTo().assert(!hasText("ON", substring = true))
        openExperimental()
        rule.onNodeWithTag("cluster-now").assert(hasText("Nothing")).assert(hasText("Everything below is off."))
        assertTrue("with nothing on, the permission waits at the bottom", top("media-permission") > top("labs-nav"))

        // One switch is enough. Access is off, so the disclosure comes first and the fix moves up the page.
        rule.onNodeWithTag("labs-music").scrollTap()
        rule.waitUntil(5_000) { Settings(context).labsMusic }
        rule.onNodeWithText("Not now").performClick()
        rule.onNodeWithTag("media-permission").performScrollTo().assert(hasText("ALLOW"))
        assertTrue("the fix is above the switches", top("media-permission") < top("labs-nav"))
        rule.onNodeWithTag("cluster-now").assert(hasText("Allow notification access", substring = true))
        back()
        rule.onNodeWithTag("open-experimental").performScrollTo().assert(hasText("ALLOW"))

        try {
            allowNotificationAccess(true)
            openExperimental()
            rule.onNodeWithTag("media-permission").performScrollTo().assert(hasText("ON"))
            rule.onNodeWithTag("cluster-now").assert(hasText("Play a song."))
            rule.onNodeWithTag("labs-nav").scrollTap()
            rule.waitUntil(5_000) { Settings(context).labsNav }

            // A turn shows as it is sent; with no bike linked it isn't called live.
            maps("250 m", "Turn right onto MG Road")
            rule.waitUntil(5_000) { Guidance.step.value != null }
            rule.waitForIdle()
            rule.onNodeWithTag("cluster-now").assert(hasText("250 m")).assert(hasText("Turn right")).assert(hasText("NO BIKE"))
            rule.runOnUiThread { BikeRepository.linkFlow.value = LinkState.STREAMING }
            rule.waitForIdle()
            rule.onNodeWithTag("cluster-now").assert(hasText("LIVE"))

            // Switching it off ends the guidance there and then.
            rule.onNodeWithTag("labs-nav").scrollTap()
            waitForSent("Nav · off")
            rule.onNodeWithTag("cluster-now").assert(hasText("Nothing"))
            back()
            rule.onNodeWithTag("open-experimental").performScrollTo().assert(hasText("1 ON"))
        } finally {
            allowNotificationAccess(false)
        }
    }

    /** What a phone app keeps up while the phone rings, or during a call. */
    private fun callNotification(name: String, from: String = DIALER, ringing: Boolean = true) {
        val tap = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val who = Person.Builder().setName(name).build()
        val style = if (ringing) Notification.CallStyle.forIncomingCall(who, tap, tap) else Notification.CallStyle.forOngoingCall(who, tap)
        Calls.onNotification(context, from, Notification.Builder(context, "test").setCategory(Notification.CATEGORY_CALL).setStyle(style).build())
    }

    private fun callers() = sent().filter { it.startsWith("Caller") }.distinct()

    private fun hangUp() {
        phone(TelephonyManager.EXTRA_STATE_IDLE)
        waitForSent("Status · call idle")
        Cluster.clearLog()
    }

    private fun installPhoneApps() {
        org.robolectric.Shadows.shadowOf(context.getSystemService(TelecomManager::class.java)).setDefaultDialer(DIALER)
        for ((name, system) in listOf(CALL_SCREEN to true, CHAT_APP to false)) {
            org.robolectric.Shadows.shadowOf(context.packageManager).installPackage(PackageInfo().apply {
                packageName = name
                applicationInfo = ApplicationInfo().apply { packageName = name; flags = if (system) ApplicationInfo.FLAG_SYSTEM else 0 }
            })
        }
    }

    @Test fun theCallersNameIsSentOnceTheRiderAsksForIt() {
        assumeTrue("only the system can change notification access on a device", Build.FINGERPRINT == "robolectric")
        installPhoneApps()
        try {
            // Found from Calls and music. Without access the disclosure comes first, and says calls are read.
            rule.tab("Settings").performClick()
            rule.onNodeWithTag("open-calls-music").scrollTap()
            rule.onNodeWithTag("calls-name-experimental").scrollTap()
            rule.onNodeWithTag("labs-caller").scrollTap()
            rule.waitUntil(5_000) { Settings(context).labsCaller }
            rule.onNodeWithText("call notifications", substring = true).assertExists()
            rule.onNodeWithText("Not now").performClick()
            rule.onNodeWithTag("cluster-now").assert(hasText("can’t see who’s calling", substring = true))
            rule.onNodeWithTag("labs-caller").performScrollTo().assert(hasText("Turn on Call alert", substring = true))
            back()
            rule.onNodeWithTag("calls-toggle").scrollTap()
            rule.waitUntil(5_000) { Settings(context).callsOnCluster }

            // Still no access: "Call", without waiting for a name that can't come.
            phone(TelephonyManager.EXTRA_STATE_RINGING)
            waitForSent("Caller · Call", timeoutMs = 1_000)
            hangUp()

            allowNotificationAccess(true)
            // The network's name comes just before the saved one. The cluster keeps what it hears first, so only the saved one goes.
            phone(TelephonyManager.EXTRA_STATE_RINGING)
            callNotification("ASHA RAO")
            callNotification("*Asha")
            waitForSent("Caller")
            Thread.sleep(700)
            assertEquals(listOf("Caller · Asha"), callers())
            hangUp()

            // The notification can beat the ringing.
            callNotification("+91 90000 00000")
            phone(TelephonyManager.EXTRA_STATE_RINGING)
            waitForSent("Caller")
            assertEquals(listOf("Caller · 90000 00000"), callers())
            hangUp()

            // The last call's name isn't left for the next, which has none.
            phone(TelephonyManager.EXTRA_STATE_RINGING)
            waitForSent("Caller")
            assertEquals(listOf("Caller · Call"), callers())
            hangUp()
        } finally {
            allowNotificationAccess(false)
        }
    }

    @Test fun onlyThePhonesOwnRingingCallNamesTheCaller() {
        assumeTrue("only the system can change notification access on a device", Build.FINGERPRINT == "robolectric")
        installPhoneApps()
        Settings(context).run { callsOnCluster = true; labsCaller = true }
        fun ring(post: () -> Unit): List<String> {
            phone(TelephonyManager.EXTRA_STATE_RINGING)
            Thread.sleep(100)   // some of these count only once the phone rings
            post()
            waitForSent("Caller")
            return callers()
        }
        try {
            allowNotificationAccess(true)
            // Samsung's way: a call screen that is part of the system, and a ringing call marked as ongoing.
            assertEquals(listOf("Caller · Asha"), ring { callNotification("Asha", CALL_SCREEN, ringing = false) })
            hangUp()
            // Another app's call is not the one ringing here.
            assertEquals(listOf("Caller · Call"), ring { callNotification("Ravi", CHAT_APP) })
            hangUp()
            // Nothing the cluster can draw but a stray digit.
            assertEquals(listOf("Caller · Call"), ring { callNotification("\u0D05\u0D2E\u0D4D\u0D2E 2") })
            // A second call while the first is up: the first one's notification doesn't name it.
            phone(TelephonyManager.EXTRA_STATE_OFFHOOK)
            waitForSent("Status · call in call")
            Cluster.clearLog()
            assertEquals(listOf("Caller · Call"), ring { callNotification("Asha", ringing = false) })
            hangUp()
            // Switched off, nothing is read.
            Settings(context).labsCaller = false
            assertEquals(listOf("Caller · Call"), ring { callNotification("Asha") })
            hangUp()
        } finally {
            allowNotificationAccess(false)
        }
    }

    /** The caller is read another way before Android 13. */
    @Test @Config(sdk = [31]) fun theCallersNameIsReadOnAndroid12() {
        assumeTrue("only the system can change notification access on a device", Build.FINGERPRINT == "robolectric")
        assumeTrue(Build.VERSION.SDK_INT < 33)
        installPhoneApps()
        Settings(context).run { callsOnCluster = true; labsCaller = true }
        try {
            allowNotificationAccess(true)
            phone(TelephonyManager.EXTRA_STATE_RINGING)
            callNotification("Asha")
            waitForSent("Caller")
            assertEquals(listOf("Caller · Asha"), callers())
            hangUp()
        } finally {
            allowNotificationAccess(false)
        }
    }

    @Test fun theExportedLogLeavesTheCallerOut() {
        assumeTrue("reads the share sheet's intent", Build.FINGERPRINT == "robolectric")
        FrameTap.clear()
        FrameTap.add(true, ClusterFrames.caller("Asha"), Source.Bike)
        openDiagnostics()
        rule.onNodeWithTag("diag-export").scrollTap()
        val app = org.robolectric.Shadows.shadowOf(context.applicationContext as android.app.Application)
        val text = app.nextStartedActivity.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!.getStringExtra(Intent.EXTRA_TEXT)!!
        assertTrue(text, "OUT 5B 43 (caller left out)" in text)
        assertFalse(text, "41 73 68 61" in text)
        FrameTap.clear()
    }

    @Test fun callsAndMusicPointsToExperimentalAndArrowsAreTriedFromThere() {
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-calls-music").scrollTap()
        for (gone in listOf("labs-nav", "labs-music", "media-permission", "cluster-now")) rule.onNodeWithTag(gone).assertDoesNotExist()
        rule.onNodeWithTag("calls-music-experimental").scrollTap()
        rule.onNodeWithTag("experimental").assertExists()
        rule.onNodeWithTag("experimental-diagnostics").scrollTap()
        rule.onNodeWithTag("diagnostics").assertExists()
    }

    /** Older versions held these behind a Labs switch. What it held back must stay off after the update. */
    @Test fun anUpdateKeepsWhatTheLabsSwitchHeldBack() {
        fun old(labs: Boolean) = context.getSharedPreferences("rtr310", Context.MODE_PRIVATE).edit()
            .putBoolean("labs_on", labs).putBoolean("labs_message", true).putBoolean("labs_nav", true).commit()
        old(labs = false)
        assertEquals(0, Settings(context).experimentsOn)
        old(labs = true)
        assertTrue(Settings(context).let { it.labsMessage && it.labsNav && !it.labsMusic })
    }

    @Test fun riderNameAndMessageWaitForSwitchOn() {
        openCluster()
        rule.onNodeWithText("Up to date").assertExists()

        // A name typed here waits for the next switch-on; the preview shows it in capitals.
        rule.onNodeWithTag("rider-name").performScrollTo().performTextInput("Arun 310!")
        rule.waitUntil(5_000) { Settings(context).riderName == "Arun 310!" }   // the cluster still gets ARUN 310, below
        rule.onNodeWithText("1 change waiting").assertExists()
        rule.onNodeWithText("ARUN 310").assertExists()
        rule.onNodeWithText("8 / 17").assertExists()

        // The bike switches on (the link calls this on the first frame): the name goes five times.
        ClusterSetup.onSwitchOn(context)
        rule.waitUntil(10_000) { sent().count { it == "Rider name · ARUN 310" } == 5 }
        // With no bike linked nothing was delivered, so the change is still waiting.
        assertFalse(Cluster.sent.value.any { it.toBike })
        rule.onNodeWithText("1 change waiting").assertExists()

        // A message of the rider's own is switched on under Experimental, and waits here the same way.
        back()   // to Integrations
        back()   // to Settings
        openExperimental()
        rule.onNodeWithTag("custom-message").assertDoesNotExist()
        rule.onNodeWithTag("labs-message").scrollTap()
        rule.waitUntil(5_000) { Settings(context).labsMessage }
        rule.onNodeWithTag("custom-message").performScrollTo().assertExists()
        rule.onNodeWithTag("cluster-now").assert(hasText("Your message goes when the bike switches on."))
        back()
        openCluster()
        rule.onNodeWithText("2 changes waiting").assertExists()
        rule.onNodeWithText("RIDE SAFE").assertExists()

        // Preview a call draws the incoming-call overlay for a few seconds, and sends nothing.
        Cluster.clearLog()
        rule.onNodeWithTag("preview-call").performScrollTo()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("preview-call").performClick()
        rule.waitForIdle()   // the clock is paused: let the tap land before moving time on
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithTag("call-overlay").assertExists()
        rule.onNodeWithText("ANSWER ON YOUR PHONE").assertExists()
        // The overlay fades once the 4.5 s bar runs out; on slow machines that can land a frame late.
        rule.mainClock.autoAdvance = true
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("call-overlay").fetchSemanticsNodes().isEmpty() }
        assertTrue(sent().toString(), sent().isEmpty())

        rule.onNodeWithTag("open-inspector").scrollTap()
        rule.onNodeWithTag("diagnostics").assertExists()
    }

    @Test fun inspectorDecodesTheDemoStream() {
        rule.onNodeWithTag("demo-toggle").scrollTap()
        openDiagnostics()
        rule.onNodeWithText("Demo bike: replaying the demo ride").assertExists()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("5A 10").fetchSemanticsNodes().size >= 2 }
        // Following 5A 10 by default.
        rule.onNodeWithTag("diag-kind").assertTextEquals("Live")
        rule.onNodeWithText("Engine speed").assertExists()

        rule.onNodeWithTag("chip-5A 11").scrollTap()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Status").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("diag-kind").assertTextEquals("Status")
        rule.onNodeWithText("Backlight / mode").assertExists()

        // As sent: payload bytes XORed with EA.
        rule.onNodeWithTag("diag-as-sent").scrollTap()
        rule.onNodeWithText("2–18 XORED WITH EA · REST AS IS").assertExists()

        // Pausing freezes what is shown while frames keep arriving.
        rule.onNodeWithTag("diag-pause").scrollTap()
        val shown = rule.onNodeWithTag("diag-bytes").fetchSemanticsNode().config[SemanticsProperties.ContentDescription].first()
        val before = FrameTap.version
        rule.waitUntil(5_000) { FrameTap.version > before + 10 }
        rule.waitForIdle()
        assertTrue(rule.onNodeWithTag("diag-bytes").fetchSemanticsNode().config[SemanticsProperties.ContentDescription].first() == shown)
    }

    /** A right turn as a map app might draw it: rounded lines, a solid head, room around it. [mirrored] turns left. */
    private fun turnArrow(mirrored: Boolean = false): Icon {
        val bitmap = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        if (mirrored) canvas.scale(-1f, 1f, 72f, 72f)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 13f
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        canvas.drawPath(Path().apply { moveTo(40f, 116f); lineTo(40f, 72f); quadTo(40f, 58f, 54f, 58f); lineTo(88f, 58f) }, line)
        line.style = Paint.Style.FILL
        canvas.drawPath(Path().apply { moveTo(84f, 34f); lineTo(110f, 58f); lineTo(84f, 82f); close() }, line)
        return Icon.createWithBitmap(bitmap)
    }

    /** What Google Maps keeps up while it navigates. */
    private fun maps(title: String, text: String, sub: String = "", arrow: Icon? = null, key: String = "guidance") =
        Guidance.onPosted(context, key, Notification.Builder(context, "test").setContentTitle(title).setContentText(text).setSubText(sub).setLargeIcon(arrow).build())

    // Real drawing: Robolectric's default graphics leave paths blank, and the arrow is read from its pixels.
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun theArrowOnTheClusterIsTheOneMapsDraws() {
        // Maps names the street and draws the turn; the words alone don't say which way.
        maps("250 m", "MG Road towards Kochi", "12 min · 5.3 km · 10:42 ETA", turnArrow())
        waitForSent("Nav · 250 m · arrow 16")
        assertEquals(Guidance.Step(250, Maneuver.RIGHT, 12 * 60, 5_300), Guidance.step.value)
        maps("240 m", "MG Road towards Kochi", "12 min · 5.3 km · 10:42 ETA", turnArrow(mirrored = true))
        waitForSent("Nav · 240 m · arrow 0")

        // Another Maps notification comes and goes without ending the guidance.
        maps("Sharing your location", "Until you turn this off", key = "sharing")
        Guidance.onRemoved("sharing")
        maps("230 m", "MG Road", arrow = turnArrow())
        waitForSent("Nav · 230 m · arrow 16")
        assertTrue(sent().toString(), "Nav · off" !in sent())

        // Rerouting takes the old turn away until there is a new one, and so does the end of the ride.
        maps("Rerouting…", "")
        waitForSent("Nav · off")
        maps("1.2 km", "NH 66", arrow = turnArrow())
        waitForSent("Nav · 1200 m · arrow 16")
        Cluster.clearLog()
        Guidance.onRemoved("guidance")
        waitForSent("Nav · off")
        assertNull(Guidance.step.value)
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun mapsWordsAreUsedWhenThePictureCannotBeRead() {
        maps("200 m", "Turn left onto Station Road")
        waitForSent("Nav · 200 m · arrow 0")
        // A street name is not an instruction: the turn stays unknown rather than wrong.
        maps("190 m", "Wright Road")
        waitForSent("Nav · 190 m · arrow 100")
        // Words and picture that disagree claim neither side.
        maps("180 m", "Turn left onto Station Road", arrow = turnArrow())
        waitForSent("Nav · 180 m · arrow 100")

        // Miles, feet and the spaces Maps puts before them.
        maps("1,000\u00A0ft", "Turn right onto High Street", "1\u00A0hr 5\u00A0min · 4.6\u00A0mi · 11:55 ETA")
        waitForSent("Nav · 305 m · arrow 16")
        assertEquals(Guidance.Step(305, Maneuver.RIGHT, 65 * 60, 7_403), Guidance.step.value)

        // The flag comes up near the destination, not when Maps first mentions it.
        maps("400 m", "Your destination is on the left")
        waitForSent("Nav · 400 m · arrow 87")
        maps("60 m", "Your destination is on the left")
        waitForSent("Nav · 60 m · arrow 34")
        maps("Arrive at destination", "MG Road")
        waitForSent("Nav · 0 m · arrow 34")
        Guidance.onRemoved("guidance")
        waitForSent("Nav · off")
    }

    @Test fun aTurnIsRepeatedToTheBikeUntilMapsStops() {
        fun turns() = generateSequence { Cluster.poll() }.filter { it[1] == ClusterFrames.ID_NAV.toByte() }.toList()
        rule.runOnUiThread { Live.switchTo(Source.Bike) }
        try {
            turns()
            maps("250 m", "Turn right onto MG Road")
            // The cluster is told again and again, each time as part of a running guidance (byte 11).
            val heard = mutableListOf<ByteArray>()
            rule.waitUntil(10_000) { heard += turns(); heard.size >= 4 }
            assertTrue(heard.all { it[3].toInt() and 0xFF == 250 && it[9].toInt() == 16 && it[11] == 0xFF.toByte() })
            assertEquals("repeats stay out of the log", 1, sent().count { it.startsWith("Nav") })

            // A link too slow to keep up is left one turn to send, not a backlog of old ones.
            Thread.sleep(1_500)
            assertEquals(1, turns().size)

            Guidance.onRemoved("guidance")
            waitForSent("Nav · off")
            assertEquals(0, turns().last()[11].toInt())
            Thread.sleep(1_000)
            assertTrue("nothing follows the end", turns().isEmpty())
        } finally {
            Guidance.stop()
            rule.runOnUiThread { Live.switchTo(Source.None) }
            Cluster.clearQueue()
        }
    }

    private companion object {
        const val DIALER = "com.example.phone"
        const val CALL_SCREEN = "com.example.callscreen"
        const val CHAT_APP = "com.example.chat"
    }
}
