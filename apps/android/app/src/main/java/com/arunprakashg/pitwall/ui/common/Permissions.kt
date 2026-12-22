package com.arunprakashg.pitwall.ui.common

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.arunprakashg.pitwall.designsystem.Pitwall

private fun Context.granted(permission: String) =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

/**
 * Something Android lets the app do only once the rider allows it. [permission] is the one that decides;
 * [ask] is what goes in the request.
 */
enum class Access(val permission: String, internal val ask: List<String>, val icon: ImageVector) {
    /** Exact location. Android 12 ignores a request for it that leaves out the approximate one. */
    Location(
        Manifest.permission.ACCESS_FINE_LOCATION,
        listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), Icons.Outlined.LocationOn,
    ),

    /** "Allow all the time". Only works once [Location] is allowed; from Android 11 it opens a settings page. */
    BackgroundLocation(
        Manifest.permission.ACCESS_BACKGROUND_LOCATION, listOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), Icons.Outlined.LocationOn,
    ),

    /** Talking to the bike and the camera. */
    Nearby(
        Manifest.permission.BLUETOOTH_CONNECT,
        listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN), Icons.Outlined.Bluetooth,
    ),

    /** The same "Nearby devices" to the rider; installs from before Faster connect hold only the other half. */
    NearbyScan(Manifest.permission.BLUETOOTH_SCAN, listOf(Manifest.permission.BLUETOOTH_SCAN), Icons.Outlined.Bluetooth),

    /** Android 12 has no permission for these, but they can be switched off there too. */
    Notifications("android.permission.POST_NOTIFICATIONS", listOf("android.permission.POST_NOTIFICATIONS"), Icons.Outlined.NotificationsOff);

    fun allowed(context: Context): Boolean =
        if (this == Notifications) NotificationManagerCompat.from(context).areNotificationsEnabled() && (Build.VERSION.SDK_INT < 33 || context.granted(permission))
        else context.granted(permission)

    internal val canPrompt: Boolean get() = this != Notifications || Build.VERSION.SDK_INT >= 33

    internal fun missing(context: Context): String = when (this) {
        Location -> if (context.granted(Manifest.permission.ACCESS_COARSE_LOCATION)) "Precise location is off" else "Location not allowed"
        BackgroundLocation -> "Background location not allowed"
        Nearby, NearbyScan -> "Nearby devices not allowed"
        Notifications -> "Notifications are off"
    }

    internal fun openSettings(context: Context) {
        val app = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        val page = if (this == Notifications) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName) else app
        runCatching { context.startActivity(page) }.recoverCatching { context.startActivity(app) }
    }
}

/** Whether [access] is allowed, kept current, and [ask] to ask for it. */
@Stable
class AccessState internal constructor(val access: Access, allowed: Boolean, missing: String) {
    var allowed by mutableStateOf(allowed)
        internal set
    /** What isn't allowed, in words for a row's title. */
    var missing by mutableStateOf(missing)
        internal set
    internal var asker: () -> Unit = {}

    /** Shows Android's prompt, or the app's page in Android's settings once Android won't show it any more. */
    fun ask() = asker()
}

/**
 * [access] for a screen that needs it. [onAllowed] runs when it becomes allowed, from the prompt or on the way back
 * from Android's settings, and is told whether this screen had asked, so what the rider was doing can carry on.
 * [onRefused] runs when the rider said no, or came back from those settings without allowing it.
 *
 * After two refusals Android answers a request without showing anything, so a button that only asks would do
 * nothing. Those taps open the settings page instead.
 */
@Composable
fun rememberAccess(access: Access, onRefused: () -> Unit = {}, onAllowed: (asked: Boolean) -> Unit = {}): AccessState {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val state = remember(access) { AccessState(access, access.allowed(context), access.missing(context)) }
    val whenAllowed by rememberUpdatedState(onAllowed)
    val whenRefused by rememberUpdatedState(onRefused)
    // Saved, because the prompt can outlive the screen that asked (the phone is turned, or the app is put away).
    var pending by rememberSaveable { mutableStateOf(false) }
    var asked by rememberSaveable { mutableStateOf(false) }
    var refusedBefore by rememberSaveable { mutableStateOf(false) }
    var askedAt by rememberSaveable { mutableLongStateOf(0L) }
    var waiting by rememberSaveable { mutableStateOf(false) }
    var sent by rememberSaveable { mutableStateOf(false) }   // to Android's settings
    var away by rememberSaveable { mutableStateOf(false) }   // and there now
    fun justAsked() = SystemClock.elapsedRealtime() - askedAt < NO_PROMPT_MS

    // Android gives this as true only after one refusal: false means never refused, or refused for good.
    fun refusedOnce() = activity?.shouldShowRequestPermissionRationale(access.permission) == true

    fun refresh() {
        val now = access.allowed(context)
        val wasAsked = pending
        val fresh = now && (wasAsked || !state.allowed)
        state.allowed = now
        state.missing = access.missing(context)   // allowing only the approximate location changes it
        if (fresh) { pending = false; whenAllowed(wasAsked) }
    }

    fun sendToSettings() { sent = true; access.openSettings(context) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        waiting = false
        refresh()
        // No answers at all means Android dropped the request, not that the rider refused.
        if (!state.allowed && answers.isNotEmpty()) {
            val unseen = !refusedBefore && !refusedOnce() && justAsked()
            if (unseen) sendToSettings() else { pending = false; whenRefused() }
        }
    }
    LifecycleResumeEffect(access) {
        refresh()
        // Android's quick refusal resumes this screen once before its settings open, so only a return from them counts.
        if (away) {
            sent = false
            away = false
            if (!state.allowed) { pending = false; whenRefused() }
        }
        onPauseOrDispose { away = sent }
    }
    state.asker = {
        refresh()
        // A double tap lands here twice before the prompt is up; the second must not open the settings behind it.
        if (!state.allowed && !(waiting && justAsked())) {
            pending = true
            refusedBefore = refusedOnce()
            if (!access.canPrompt || (asked && !refusedBefore)) {
                sendToSettings()
            } else {
                asked = true
                waiting = true
                askedAt = SystemClock.elapsedRealtime()
                launcher.launch(access.ask.toTypedArray())
            }
        }
    }
    return state
}

/** What a pairing screen says when the rider refuses [Access.Nearby]. */
internal const val NEEDS_NEARBY = "Twistgrip needs Nearby devices to connect to your bike"

/** A refusal back sooner than this was Android's own, with no prompt shown: nobody reads and answers one so fast. */
private const val NO_PROMPT_MS = 800L

/** Says what is not allowed and [lost] because of it; a tap asks. Shows nothing once it's allowed. */
@Composable
internal fun AccessRow(state: AccessState, lost: String, tag: String, first: Boolean = false) {
    if (state.allowed) return
    NavRow(
        state.missing, lost, state.access.icon, tag, state::ask,
        first = first, trailing = "ALLOW", chevron = false, trailingColor = Pitwall.colors.warn, status = Status.NeedsYou,
    )
}

/** [AccessRow] in a card of its own, for a screen without a group to put it in. */
@Composable
internal fun AccessCard(state: AccessState, lost: String, tag: String) {
    if (!state.allowed) GroupCard { AccessRow(state, lost, tag, first = true) }
}
