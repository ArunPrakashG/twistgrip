package com.arunprakashg.pitwall.ui

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import android.view.animation.PathInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings as SettingsIcon
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.cluster.Calls
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.live.DemoBike
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.rides.Recorder
import com.arunprakashg.pitwall.surfaces.DeepLink
import com.arunprakashg.pitwall.surfaces.Surfaces
import com.arunprakashg.pitwall.ui.cockpit.CockpitLayout
import com.arunprakashg.pitwall.ui.cockpit.CockpitTheme
import com.arunprakashg.pitwall.ui.firstrun.FirstRun

class MainActivity : ComponentActivity() {
    private lateinit var settings: Settings
    private var bikeAddress by mutableStateOf<String?>(null)
    private var bikeName by mutableStateOf<String?>(null)
    private var onboarded by mutableStateOf(true)
    private var demoOn by mutableStateOf(false)
    private var cockpitLayout by mutableStateOf(CockpitLayout.Full)
    private var cockpitTheme by mutableStateOf(CockpitTheme.Night)
    private var deepLink by mutableStateOf<Route?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        fadeOutSplash()
        com.arunprakashg.pitwall.data.Units.load(this)
        com.arunprakashg.pitwall.data.Clock.load(this)
        com.arunprakashg.pitwall.rides.RidePlaces.load(this)
        com.arunprakashg.pitwall.rides.RegularRoutes.load(this)
        com.arunprakashg.pitwall.ble.Pairing.refreshObserving(this)   // the system can lose the presence watch
        BikeRepository.modelFlow.value = Settings(this).model
        com.arunprakashg.pitwall.data.Bikes.follow(this)
        com.arunprakashg.pitwall.data.Trips.init(this)
        com.arunprakashg.pitwall.routes.PlannedRide.load(this)
        com.arunprakashg.pitwall.documents.DocumentReminders.check(this)   // a force stop drops the alarm
        // Fresh process while already paired: the service is not running yet, so we are waiting, not unpaired.
        if (BikeRepository.link.value == LinkState.NOT_PAIRED && Settings(this).bikeAddress != null) {
            BikeRepository.linkFlow.value = LinkState.WAITING_FOR_BIKE
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        settings = Settings(this)
        com.arunprakashg.pitwall.account.RiderName.mergeOnce(this)   // before the first screen reads the name
        Appearance.load(this)
        // Installs from before the first-run screens: already paired, or already asked for permissions.
        if (!settings.onboarded && (settings.bikeAddress != null || getSharedPreferences(UI_PREFS, MODE_PRIVATE).getBoolean(KEY_PERMS_ASKED, false))) {
            settings.onboarded = true
        }
        onboarded = settings.onboarded
        refreshBike()
        demoOn = settings.demoBike
        cockpitLayout = runCatching { CockpitLayout.valueOf(settings.cockpitLayout) }.getOrDefault(CockpitLayout.Full)
        cockpitTheme = runCatching { CockpitTheme.valueOf(settings.cockpitTheme) }.getOrDefault(CockpitTheme.Night)

        Recorder.start(this)
        Watch.start(this)
        com.arunprakashg.pitwall.alerts.CrashCheck.start(this)
        Surfaces.start(this)
        // Only on the way in: turning the phone makes a new activity with the same intent, and the page is already restored.
        if (savedInstanceState == null) deepLink = routeFrom(intent)
        if (settings.demoBike) DemoBike.start()
        // A ride that sets a record while the app is on screen opens its moment; otherwise the notification tells it.
        lifecycleScope.launch {
            repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                com.arunprakashg.pitwall.ui.records.RecordMoments.open.collect { deepLink = Route.NewRecord(it) }
            }
        }

        setContent {
            Rtr310Theme {
                if (!onboarded) {
                    FirstRun(
                        theme = cockpitTheme,
                        onTheme = { pickCockpitTheme(it) },
                        onFinished = { demo ->
                            settings.onboarded = true
                            if (demo) { settings.demoBike = true; demoOn = true; DemoBike.start() }
                            refreshBike()
                            onboarded = true
                        },
                    )
                } else {
                val link by BikeRepository.link.collectAsStateWithLifecycle()
                AppShell(
                    state = ShellState(
                        paired = bikeAddress != null,
                        link = link,
                        bikeName = bikeName,
                        bikeAddress = bikeAddress,
                        demoOn = demoOn,
                        cockpitLayout = cockpitLayout,
                        cockpitTheme = cockpitTheme,
                    ),
                    actions = ShellActions(
                        onDemoToggle = { on ->
                            settings.demoBike = on
                            demoOn = on
                            if (on) DemoBike.start() else DemoBike.stop()
                        },
                        onBikeChanged = { refreshBike() },
                        onCockpitLayout = { l -> settings.cockpitLayout = l.name; cockpitLayout = l },
                        onCockpitTheme = ::pickCockpitTheme,
                    ),
                    deepLink = deepLink,
                    onDeepLinkOpened = { deepLink = null },
                )
                }
            }
        }
    }

    /** The system splash hands over with the gauge swelling as it fades; straight away under Remove animations. */
    private fun fadeOutSplash() {
        splashScreen.setOnExitAnimationListener { view ->
            val still = android.provider.Settings.Global.getFloat(contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
            if (still) { view.remove(); return@setOnExitAnimationListener }
            view.iconView?.animate()?.scaleX(1.18f)?.scaleY(1.18f)?.setDuration(SPLASH_EXIT_MS)?.setInterpolator(PathInterpolator(0.3f, 0f, 0.8f, 0.15f))?.start()
            view.animate().alpha(0f).setStartDelay(60).setDuration(SPLASH_EXIT_MS).withEndAction { view.remove() }.start()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        routeFrom(intent)?.let { deepLink = it }
    }

    /** A screen named by a notification, widget or tile; null for a plain launch. */
    private fun routeFrom(intent: Intent?): Route? =
        intent?.getStringExtra(DeepLink.EXTRA_ROUTE)?.let { runCatching { Route.restore(it) }.getOrNull() } ?: joinFrom(intent) ?: gpxFrom(intent)

    /** A group's share link: twistgrip://join/TOKEN, or https://…/join/#TOKEN. */
    private fun joinFrom(intent: Intent?): Route? {
        val data = intent?.data ?: return null
        val token = when (data.scheme) {
            "twistgrip" -> data.lastPathSegment
            "https" -> data.fragment
            else -> null
        }
        return token?.takeIf { it.isNotBlank() }?.let { Route.Join(it) }
    }

    /** A route file opened or shared from a chat or the file manager. */
    private fun gpxFrom(intent: Intent?): Route? {
        val uri = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> androidx.core.content.IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, android.net.Uri::class.java)
            else -> null
        }
        return uri?.takeIf { it.scheme == "content" }?.let { Route.OpenGpx(it.toString()) }
    }

    override fun onStart() {
        super.onStart()
        com.arunprakashg.pitwall.cameras.ActionCamera.appVisible(this, true)
    }

    override fun onStop() {
        com.arunprakashg.pitwall.cameras.ActionCamera.appVisible(this, false)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            runCatching { com.arunprakashg.pitwall.account.Accounts.migrate(this@MainActivity) }
            com.arunprakashg.pitwall.account.RiderName.mergeOnce(this@MainActivity)
            com.arunprakashg.pitwall.account.GroupSync.kick(this@MainActivity)
        }
        com.arunprakashg.pitwall.groups.GroupRide.resume(this)
        refreshBike()
        Calls.clearMissed()   // the rider has seen them now
        com.arunprakashg.pitwall.store.Updates.check(this)
    }

    private fun pickCockpitTheme(t: CockpitTheme) {
        settings.cockpitTheme = t.name
        cockpitTheme = t
    }

    private fun refreshBike() {
        bikeAddress = settings.bikeAddress
        bikeName = settings.bikeName
    }

    private companion object {
        const val UI_PREFS = "rtr310_ui"
        const val KEY_PERMS_ASKED = "perms_asked"
        const val SPLASH_EXIT_MS = 280L
    }
}
