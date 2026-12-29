package com.arunprakashg.pitwall.cluster

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.telecom.TelecomManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.protocol.CallStatus
import com.arunprakashg.pitwall.protocol.ClusterFrames
import com.arunprakashg.pitwall.protocol.Handlebar
import com.arunprakashg.pitwall.protocol.ModelProfile.StatusLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Calls on the cluster, the way the stock app does them: the caller repeats every 500 ms while the phone rings, the
 * keep-alive carries the call state and missed-call count, and the handlebar answers or rejects. The caller is "Call",
 * or a name from [CallerName] if the rider turned that on. A WhatsApp call ([WhatsAppCall]) goes the same way.
 *
 * All state is touched only from [scope], which runs one task at a time.
 */
object Calls {
    private const val TAG = "Calls"
    private const val CALLER_EVERY_MS = 500L
    private const val RING_MAX_MS = 60_000L
    private const val SETTLE_MS = 3_000L

    /** The cluster keeps the first caller it hears in a call [live, RTR 310], so that one waits this long for a name. */
    private const val NAME_WAIT_MS = 1_500L
    /** The phone app can show the number or the network's name just before the saved one, so a name has to stand this long. */
    private const val NAME_STANDS_MS = 500L
    /** The notification can come before the ringing does. Older than this, it was another call's. */
    private const val NAME_FRESH_MS = 3_000L
    /** WhatsApp takes the ringing notification down before the answered call's goes up. Gone for longer, the call is over. */
    private const val APP_GONE_MS = 1_500L

    /** Permissions the feature asks for together. Only READ_PHONE_STATE is required. */
    val PERMISSIONS = arrayOf(
        Manifest.permission.READ_PHONE_STATE,
        Manifest.permission.ANSWER_PHONE_CALLS,  // the handlebar buttons
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private var ringJob: Job? = null
    private var settleJob: Job? = null
    private var ringing = false
    private var offHook = false
    private var answered = false
    private var callerName: String? = null
    private var callerNameAtMs = 0L
    private var ringStartMs = 0L

    // The phone and WhatsApp each have calls of their own. The cluster has room for one, so it gets the two together: see [merged].
    @Volatile private var phoneState = TelephonyManager.EXTRA_STATE_IDLE
    @Volatile private var appState = TelephonyManager.EXTRA_STATE_IDLE
    @Volatile private var appCall: WhatsAppCall? = null
    private var appKey: String? = null
    private var appGone: Job? = null
    private var testing = false
    @Volatile private var lastHandlebar = Handlebar.NONE

    private val _busy = MutableStateFlow(false)

    /** A call rings or is up. The cluster shows the caller where the song goes, so [Labs] keeps quiet meanwhile. */
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /** True when any part of the call feature is switched on, so phone state matters. */
    fun wanted(s: Settings) = s.callsOnCluster || s.clusterHandlebar || s.clusterMissed

    /** A phone state change from the broadcast, the service's own listener, or a test call from Diagnostics. */
    fun onState(context: Context, state: String?) {
        if (state == null) return
        scope.launch { phoneState = state; apply(context.applicationContext, merged()) }
    }

    /** What the cluster hears of both calls: one that rings comes before one that is up. */
    private fun merged() = when {
        phoneState == TelephonyManager.EXTRA_STATE_RINGING || appState == TelephonyManager.EXTRA_STATE_RINGING -> TelephonyManager.EXTRA_STATE_RINGING
        phoneState == TelephonyManager.EXTRA_STATE_OFFHOOK || appState == TelephonyManager.EXTRA_STATE_OFFHOOK -> TelephonyManager.EXTRA_STATE_OFFHOOK
        else -> TelephonyManager.EXTRA_STATE_IDLE
    }

    private fun appRings() = appState == TelephonyManager.EXTRA_STATE_RINGING && phoneState != TelephonyManager.EXTRA_STATE_RINGING

    /** A notification from WhatsApp, by [LabsListener]: a call that rings or is up, or anything else, which only matters if it took a call's place. */
    fun onWhatsApp(context: Context, key: String, n: Notification) {
        val app = context.applicationContext
        val call = if (Settings(app).labsWhatsApp) WhatsAppCall.read(n) else null
        if (call == null) return onWhatsAppGone(app, key)
        scope.launch {
            // A second one while the first is up would leave the cluster showing no call once it stops ringing.
            if (call.ringing && appState == TelephonyManager.EXTRA_STATE_OFFHOOK) return@launch
            appGone?.cancel()
            val state = if (call.ringing) TelephonyManager.EXTRA_STATE_RINGING else TelephonyManager.EXTRA_STATE_OFFHOOK
            val changed = state != appState
            appKey = key
            appCall = call
            appState = state
            if (!changed) return@launch
            BikeLog.i(TAG, "WhatsApp call ${if (call.ringing) "rings" else "is up"}")
            apply(app, merged())
        }
    }

    /** WhatsApp's notification [key] went away; null for all of them, when notification access was lost. */
    fun onWhatsAppGone(context: Context, key: String?) {
        val app = context.applicationContext
        scope.launch {
            if (appKey == null || (key != null && key != appKey)) return@launch
            appGone?.cancel()
            appGone = scope.launch {
                delay(APP_GONE_MS)
                appKey = null
                appCall = null
                appState = TelephonyManager.EXTRA_STATE_IDLE
                BikeLog.i(TAG, "WhatsApp call over")
                apply(app, merged())
            }
        }
    }

    private var callback: TelephonyCallback? = null

    /**
     * Listens for call state directly while the bike service runs, so a ringing phone reaches the cluster even if
     * the system never delivers the phone-state broadcast (a sleeping app on some phones). Both routes feed the same
     * state machine, which ignores a repeat of what it already knows.
     */
    @SuppressLint("MissingPermission")   // checked below
    fun watch(context: Context) {
        val app = context.applicationContext
        if (callback != null) return
        if (!wanted(Settings(app))) { BikeLog.i(TAG, "not listening: no call switch is on"); return }
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            BikeLog.w(TAG, "not listening: READ_PHONE_STATE not granted")
            return
        }
        val tm = app.getSystemService(TelephonyManager::class.java) ?: return
        val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
            override fun onCallStateChanged(state: Int) {
                BikeLog.i(TAG, "call state $state (listener)")
                if (!wanted(Settings(app))) { _busy.value = false; return }   // every call switch off since the service started
                onState(app, when (state) {
                    TelephonyManager.CALL_STATE_RINGING -> TelephonyManager.EXTRA_STATE_RINGING
                    TelephonyManager.CALL_STATE_OFFHOOK -> TelephonyManager.EXTRA_STATE_OFFHOOK
                    else -> TelephonyManager.EXTRA_STATE_IDLE
                })
            }
        }
        runCatching { tm.registerTelephonyCallback(app.mainExecutor, cb); callback = cb; BikeLog.i(TAG, "listening for calls") }
            .onFailure { BikeLog.w(TAG, "call listener failed: $it") }
    }

    fun unwatch(context: Context) {
        val cb = callback ?: return
        callback = null
        runCatching { context.applicationContext.getSystemService(TelephonyManager::class.java)?.unregisterTelephonyCallback(cb) }
    }

    private fun apply(context: Context, state: String) {
        val s = Settings(context)
        // The cluster only learns that the phone is ringing from the caller frame, so answering from the handlebar needs it too.
        val showCaller = testing || s.callsOnCluster || s.clusterHandlebar || appRings()
        val countMissed = testing || s.clusterMissed
        _busy.value = state != TelephonyManager.EXTRA_STATE_IDLE
        when (state) {
            TelephonyManager.EXTRA_STATE_RINGING -> {
                if (!ringing) {
                    ringing = true
                    answered = false
                    ringStartMs = System.currentTimeMillis()
                    if (ringStartMs - callerNameAtMs > NAME_FRESH_MS) callerName = null
                }
                if (showCaller && ringJob?.isActive != true) {
                    ringJob = scope.launch {
                        val caller = when {
                            testing -> "Twistgrip test"
                            appRings() -> appCall?.name ?: "WhatsApp"
                            else -> awaitName(context) ?: "Call"
                        }
                        while (ringing && System.currentTimeMillis() - ringStartMs < RING_MAX_MS) {
                            Cluster.send(ClusterFrames.caller(caller))
                            delay(CALLER_EVERY_MS)
                        }
                    }
                }
            }
            TelephonyManager.EXTRA_STATE_OFFHOOK -> {
                stopRinging()
                if (!offHook) {
                    offHook = true
                    answered = true
                    Cluster.setCall(CallStatus.IN_CALL)
                }
            }
            TelephonyManager.EXTRA_STATE_IDLE -> {
                val missed = ringing && !answered
                val wasOn = ringing || offHook
                stopRinging()
                offHook = false
                answered = false
                if (!wasOn) return
                if (missed) Cluster.setCall(CallStatus.REJECTED, if (countMissed) Cluster.missedCalls + 1 else Cluster.missedCalls)
                // Not ENDED: the RTR 310 ignores it and keeps its call timer running. The newer Apaches carry the call
                // elsewhere and are documented to take ENDED; nobody has tried either value on one.
                else Cluster.setCall(if (Cluster.statusLayout == StatusLayout.CALL_STATE_AT_18) CallStatus.ENDED else CallStatus.REJECTED)
                settleJob?.cancel()
                settleJob = scope.launch {
                    delay(SETTLE_MS)
                    if (!ringing && !offHook) Cluster.setCall(CallStatus.IDLE)
                }
            }
        }
    }

    /** A call notification, from [LabsListener]. The name is held until the call is answered or ends, and never logged. */
    fun onNotification(context: Context, from: String, n: Notification) {
        val app = context.applicationContext
        if (!Settings(app).labsCaller) return
        val heard = CallerName.read(app, from, n) ?: return
        scope.launch {
            // One that doesn't say it is coming in counts only while the phone rings with no other call up: it may be that call's.
            if (!heard.ringing && (!ringing || offHook)) return@launch
            if (heard.name == callerName) return@launch
            callerName = heard.name
            callerNameAtMs = System.currentTimeMillis()
            BikeLog.i(TAG, "caller's name heard ${if (ringing) "${callerNameAtMs - ringStartMs} ms into the ringing" else "before the ringing"}")
        }
    }

    /** The caller's name once it has stood a moment, or null when there is none in time. At once when the rider hasn't asked for names. */
    private suspend fun awaitName(context: Context): String? {
        if (!Settings(context).labsCaller || !Labs.isListenerEnabled(context)) return null
        while (ringing) {
            val now = System.currentTimeMillis()
            if (now - ringStartMs >= NAME_WAIT_MS || (callerName != null && now - callerNameAtMs >= NAME_STANDS_MS)) break
            delay(50)
        }
        return callerName
    }

    /** Diagnostics: ring for [ringMs] as "Twistgrip test", then hang up unanswered (one missed call). */
    fun testCall(context: Context, ringMs: Long = 3_000L) {
        val app = context.applicationContext
        scope.launch {
            testing = true
            apply(app, TelephonyManager.EXTRA_STATE_RINGING)
            delay(ringMs)
            apply(app, TelephonyManager.EXTRA_STATE_IDLE)
            testing = false
        }
    }

    /** The rider has seen the missed calls (the app came to the front). */
    fun clearMissed() {
        scope.launch { if (Cluster.missedCalls != 0) Cluster.setCall(Cluster.callStatus, 0) }
    }

    /** The handlebar button in each 5A 10 frame. Acts once per press. As in the stock app, reject also ends a call in progress. */
    fun onHandlebar(context: Context, code: Int) {
        val last = lastHandlebar
        lastHandlebar = code
        if (code == last) return
        val app = context.applicationContext
        when (code) {
            Handlebar.VOICE_ASSIST -> {
                val on = Settings(app).clusterVoice
                LastButton.heard(app, "Voice", if (on) "" else "Voice button is off.")
                if (on) voice(app)
            }
            in Handlebar.ANSWER..Handlebar.REJECT_WITH_SMS -> {
                val on = Settings(app).clusterHandlebar
                val answering = code == Handlebar.ANSWER
                // The phone's own call first, if it has one: a WhatsApp call takes the press while it rings, or is the only one up.
                val whatsApp = appCall?.takeIf {
                    appRings() || (!answering && appState != TelephonyManager.EXTRA_STATE_IDLE && phoneState == TelephonyManager.EXTRA_STATE_IDLE)
                }
                if (whatsApp != null) {
                    val button = whatsApp.button(answering)
                    LastButton.heard(
                        app, if (answering) "Answer the call" else "Reject the call",
                        when { !on -> "Answer from the handlebar is off."; button == null -> "WhatsApp gave no button for it."; else -> "" },
                    )
                    if (on && button != null) WhatsAppCall.press(app, button)
                    return
                }
                val allowed = ContextCompat.checkSelfPermission(app, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED
                LastButton.heard(
                    app, if (answering) "Answer the call" else "Reject the call",
                    when { !on -> "Answer from the handlebar is off."; !allowed -> "The Phone permission is missing."; else -> "" },
                )
                if (on) scope.launch { press(app, code) }
            }
        }
    }

    /** The voice button: the phone's assistant. Allowed from the background while the bike is a companion device. */
    private fun voice(context: Context) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VOICE_COMMAND).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { BikeLog.w(TAG, "voice button: no assistant ($it)") }
        BikeLog.i(TAG, "handlebar voice")
    }

    @SuppressLint("MissingPermission")   // checked just below
    private fun press(context: Context, code: Int) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) {
            BikeLog.w(TAG, "handlebar ${if (code == Handlebar.ANSWER) "answer" else "reject"} ignored: no ANSWER_PHONE_CALLS")
            return
        }
        val telecom = context.getSystemService(TelecomManager::class.java)
        runCatching {
            if (code == Handlebar.ANSWER) {
                telecom.acceptRingingCall()
            } else {
                @Suppress("DEPRECATION")   // still the only way for a non-dialer app to reject a call
                telecom.endCall()
            }
        }.onFailure { BikeLog.w(TAG, "handlebar action failed: $it") }
        BikeLog.i(TAG, "handlebar ${if (code == Handlebar.ANSWER) "answer" else "reject"}")
    }

    private fun stopRinging() {
        ringing = false
        callerName = null
        ringJob?.cancel()
    }
}

/** Phone state changes, while any call switch on the Cluster screen is on. */
class PhoneStateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        val wanted = Calls.wanted(Settings(context))
        BikeLog.i("Calls", "phone state broadcast ${intent.getStringExtra(TelephonyManager.EXTRA_STATE)} (call alert on: $wanted)")
        if (!wanted) return
        Calls.onState(context, intent.getStringExtra(TelephonyManager.EXTRA_STATE))
    }
}
