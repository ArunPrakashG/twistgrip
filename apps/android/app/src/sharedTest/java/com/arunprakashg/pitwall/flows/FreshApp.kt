package com.arunprakashg.pitwall.flows

import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import com.arunprakashg.pitwall.account.Accounts
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.protocol.EngineTemp
import com.arunprakashg.pitwall.designsystem.ReduceMotion
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import android.Manifest
import android.content.Context
import android.os.Build
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.rule.GrantPermissionRule
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.cluster.FrameTap
import com.arunprakashg.pitwall.live.DemoBike
import com.arunprakashg.pitwall.rides.Recorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import org.junit.rules.ExternalResource
import java.io.File

/** Skip the first-run permission prompts. Android 12 has no notification permission, and asking for it there fails. */
fun grantAppPermissions(): GrantPermissionRule = GrantPermissionRule.grant(
    *listOfNotNull(
        Manifest.permission.BLUETOOTH_CONNECT,
        Manifest.permission.POST_NOTIFICATIONS.takeIf { Build.VERSION.SDK_INT >= 33 },
        Manifest.permission.ACCESS_FINE_LOCATION,
    ).toTypedArray(),
)

/**
 * Every flow starts as a fresh install: no paired bike, demo off, no rides. [seed] runs before launch.
 * The first-run screens are passed over unless [onboarded] is false.
 */
class FreshApp(private val onboarded: Boolean = true, private val seed: (Context) -> Unit = {}) : ExternalResource() {
    val context: Context get() = ApplicationProvider.getApplicationContext()

    override fun before() {
        reset()
        // Nothing listens there, so no flow talks to the live server. The group flows set the local one themselves.
        Accounts.base = "http://127.0.0.1:9"
        if (onboarded) Settings(context).onboarded = true
        seed(context)
        BackgroundWork.watch()
    }
    override fun after() { BackgroundWork.forget(); reset() }

    private fun reset() {
        context.getSharedPreferences("account", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("group_account", Context.MODE_PRIVATE).edit().clear().commit()
        DemoBike.stop()
        Recorder.onSourceEnded(Source.Bike)   // a ride still recording would run on into the next flow
        runBlocking { com.arunprakashg.pitwall.groups.GroupRide.finish() }
        FrameTap.clear()
        Watch.forgetLink()
        Watch.reset()   // an alert the last flow raised would stay quiet in this one
        com.arunprakashg.pitwall.alerts.Voice.release(context)
        com.arunprakashg.pitwall.launch.Launch.cancel()
        com.arunprakashg.pitwall.alerts.RainCheck.apply { forget(context); clock = System::currentTimeMillis; service = "http://127.0.0.1:9" }
        EngineTemp.offset = EngineTemp.OFFSET_A; EngineTemp.confirmed = false
        ReduceMotion.forced = null
        com.arunprakashg.pitwall.store.Updates.forget(context)
        Live.switchTo(Source.None)
        Live.clock = android.os.SystemClock::elapsedRealtime
        com.arunprakashg.pitwall.live.LastKnown.clear(context)
        com.arunprakashg.pitwall.data.EngineHours.clear(context)
        com.arunprakashg.pitwall.data.BatteryLog.clear(context)
        com.arunprakashg.pitwall.data.ChainCare.changes.intValue++
        com.arunprakashg.pitwall.data.Trips.close()
        context.getSharedPreferences("trips", Context.MODE_PRIVATE).edit().clear().commit()
        runBlocking(Dispatchers.IO) {
            // Let a ride the last flow left recording finish before clearing it away.
            withTimeoutOrNull(5_000) { Recorder.recording.first { it == null } }
            PitwallDb.get(context).clearAllTables()
        }
        context.getSharedPreferences("rtr310", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("rtr310_ui", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("surfaces", Context.MODE_PRIVATE).edit().clear().commit()
        com.arunprakashg.pitwall.data.Bikes.active.longValue = 0L
        context.getSharedPreferences("ride_scores", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("record_moments", Context.MODE_PRIVATE).edit().clear().commit()
        com.arunprakashg.pitwall.rides.RidePlaces.clear(context)
        com.arunprakashg.pitwall.rides.RegularRoutes.clear(context)
        com.arunprakashg.pitwall.ui.insights.EfficiencyStore.clear(context)
        com.arunprakashg.pitwall.ui.insights.RideSumsStore.clear(context)
        com.arunprakashg.pitwall.documents.Documents.clear(context)
        com.arunprakashg.pitwall.data.GaugePoint.clear()
        com.arunprakashg.pitwall.bike3d.BikeLooks.clear(context)
        com.arunprakashg.pitwall.bike3d.BikeGl.forced = null
        com.arunprakashg.pitwall.alerts.CrashChecks.clear(context)
        com.arunprakashg.pitwall.alerts.CrashCheck.forget()
        com.arunprakashg.pitwall.documents.DocumentReminders.clock = System::currentTimeMillis
        BikeRepository.linkFlow.value = LinkState.NOT_PAIRED
        BikeRepository.modelFlow.value = com.arunprakashg.pitwall.protocol.Models.DEFAULT
        BikeRepository.stateFlow.value = com.arunprakashg.pitwall.data.BikeState()
        File(context.filesDir, "rides").deleteRecursively()
        com.arunprakashg.pitwall.ui.common.forgetLastReads()
        forgetSharedFolders()
    }

    /** Robolectric gives each test its own files folder but keeps FileProvider's note of where the last test's was. */
    private fun forgetSharedFolders() {
        val kept = androidx.core.content.FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.get(null) as MutableMap<*, *>
        synchronized(kept) { kept.clear() }
    }
}

/** A control in the floating bottom bar, by its label or icon description. */
fun ComposeTestRule.tab(label: String): SemanticsNodeInteraction =
    onNode((hasText(label).or(hasContentDescription(label))).and(hasAnyAncestor(hasTestTag("bottom-bar"))), useUnmergedTree = true)

/** Waits for a node that needs a read from the database first: the rides, the bike they belong to, its spots and alerts. */
fun ComposeTestRule.awaitNode(matcher: androidx.compose.ui.test.SemanticsMatcher, unmerged: Boolean = false): SemanticsNodeInteraction {
    waitUntil(10_000) { onAllNodes(matcher, unmerged).fetchSemanticsNodes().isNotEmpty() }
    return onNode(matcher, unmerged)
}

/** Press and keep holding until a hold-to-confirm button fires. */
fun ComposeTestRule.hold(node: SemanticsNodeInteraction) {
    node.performTouchInput { down(center) }
    mainClock.advanceTimeBy(1_500)
    waitForIdle()
}

/** Clicks through the node's own click action, so it doesn't depend on where the node sits on screen. */
fun SemanticsNodeInteraction.tap(): SemanticsNodeInteraction = performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)

/** [tap], after scrolling the node into view. */
fun SemanticsNodeInteraction.scrollTap(): SemanticsNodeInteraction = performScrollTo().tap()

/** A time as a rider sees it by default, 12-hour with AM and PM: twelveHour("EEE d MMM, h:mm a", ms). */
fun twelveHour(pattern: String, ms: Long): String =
    java.text.SimpleDateFormat(pattern, java.util.Locale.UK)
        .apply { dateFormatSymbols = dateFormatSymbols.apply { amPmStrings = arrayOf("AM", "PM") } }
        .format(java.util.Date(ms))

/** [minutes] ago, but never yesterday: just after midnight a spot from 20 minutes ago says so. */
fun earlierToday(minutes: Int): Long {
    val midnight = java.util.Calendar.getInstance().apply {
        set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis
    return (System.currentTimeMillis() - minutes * 60_000L).coerceAtLeast(midnight)
}
