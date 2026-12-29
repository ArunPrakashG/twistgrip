package com.arunprakashg.pitwall.store

import android.app.Activity
import android.content.Context
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.rides.Recorder
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallState
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A newer version in Google Play. Play does the asking and the downloading; Twistgrip only offers it, and
 * restarts into it when the rider says so. Nothing here ever stops the app from being used.
 */
object Updates {
    enum class State {
        /** Not from Google Play, or Play couldn't say. */
        Unknown,
        Latest,
        Ready,
        Getting,
        Downloaded,
    }

    private const val TAG = "Updates"
    private const val PREFS = "store"
    private const val HIDDEN = "update_hidden"
    private const val AGAIN_MS = 6 * 3_600_000L

    private val _state = MutableStateFlow(State.Unknown)
    val state: StateFlow<State> = _state.asStateFlow()
    private val _hidden = MutableStateFlow(false)
    /** The rider put this version off, so the Garage doesn't offer it. Settings still does. */
    val hidden: StateFlow<Boolean> = _hidden.asStateFlow()

    /** Tests stand in for Google Play here. */
    @Volatile var open: (Context) -> AppUpdateManager = { AppUpdateManagerFactory.create(it) }
    private var manager: AppUpdateManager? = null
    private var info: AppUpdateInfo? = null
    private var askedMs = 0L

    private val listener = InstallStateUpdatedListener { s: InstallState ->
        when (s.installStatus()) {
            InstallStatus.PENDING, InstallStatus.DOWNLOADING -> _state.value = State.Getting
            InstallStatus.DOWNLOADED -> _state.value = State.Downloaded
            // Stopped or gone wrong: Play is asked afresh, and the offer comes back.
            InstallStatus.CANCELED, InstallStatus.FAILED -> ask()
            else -> {}
        }
    }

    /** Asks Google Play, a few times a day at most. */
    fun check(context: Context) {
        val a = context.applicationContext
        if (!Play.installedThis(a)) return
        val now = System.currentTimeMillis()
        if (_state.value != State.Unknown && now - askedMs in 0 until AGAIN_MS) return
        askedMs = now
        val m = manager ?: runCatching { open(a) }.getOrNull()?.also { manager = it; it.registerListener(listener) } ?: return
        hiddenVersion = a.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(HIDDEN, 0)
        ask(m)
    }

    private var hiddenVersion = 0

    private fun ask(m: AppUpdateManager? = manager) {
        m ?: return
        m.appUpdateInfo
            .addOnSuccessListener { found ->
                info = found
                _hidden.value = found.availableVersionCode() == hiddenVersion
                _state.value = when {
                    found.installStatus() == InstallStatus.DOWNLOADED -> State.Downloaded
                    found.installStatus() == InstallStatus.PENDING || found.installStatus() == InstallStatus.DOWNLOADING -> State.Getting
                    found.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS -> State.Getting
                    found.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE -> State.Ready
                    found.updateAvailability() == UpdateAvailability.UPDATE_NOT_AVAILABLE -> State.Latest
                    else -> State.Unknown
                }
            }
            .addOnFailureListener { BikeLog.i(TAG, "Google Play couldn't say: ${it.message}"); _state.value = State.Unknown }
    }

    /** Google Play asks the rider once more, then downloads while the app stays in use. */
    fun get(activity: Activity) {
        val m = manager ?: return
        val found = info ?: return
        // Play won't do it inside the app, for example when the phone is short of space. Its own page says why.
        if (!found.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)) return Play.openPage(activity)
        runCatching { m.startUpdateFlow(found, activity, AppUpdateOptions.defaultOptions(AppUpdateType.FLEXIBLE)) }
            .onFailure { BikeLog.w(TAG, "update didn't start: $it"); Play.openPage(activity) }
            // An offer can be used once, so a rider who said no needs a fresh one for the next tap.
            .getOrNull()?.addOnCompleteListener { ask() }
    }

    /** Installs what has downloaded. The app closes and opens again, so never while a ride records. */
    fun restart() {
        if (_state.value != State.Downloaded || Recorder.recording.value != null) return
        manager?.completeUpdate()?.addOnFailureListener { BikeLog.w(TAG, "update didn't install: $it"); ask() }
    }

    /** Not now. The version after this one is offered again. */
    fun hide(context: Context) {
        val version = info?.availableVersionCode() ?: return
        hiddenVersion = version
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(HIDDEN, version).apply()
        _hidden.value = true
    }

    internal fun forget(context: Context) {
        manager?.unregisterListener(listener)
        manager = null; info = null; askedMs = 0; hiddenVersion = 0
        _state.value = State.Unknown; _hidden.value = false
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()
    }
}
