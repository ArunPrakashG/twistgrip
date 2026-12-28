package com.arunprakashg.pitwall.cluster

import android.Manifest
import android.annotation.SuppressLint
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
import kotlinx.coroutines.launch

/**
 * Calls on the cluster, the way the stock app does them: "Call" repeats every 500 ms
 * while the phone rings (the number is not read, so it never says who), the keep-alive carries the call state and missed-call count, and the
 * handlebar answers or rejects.
 *
 * All state is touched only from [scope], which runs one task at a time.
 */
object Calls {
    private const val TAG = "Calls"
    private const val CALLER_EVERY_MS = 500L
    private const val RING_MAX_MS = 60_000L
    private const val SETTLE_MS = 3_000L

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
    private var callerText = ""
    private var ringStartMs = 0L
    private var testing = false
    @Volatile private var lastHandlebar = Handlebar.NONE

    /** True when any part of the call feature is switched on, so phone state matters. */
    fun wanted(s: Settings) = s.callsOnCluster || s.clusterHandlebar || s.clusterMissed

    /** A phone state change from the broadcast, the service's own listener, or a test call from Diagnostics. */
    fun onState(context: Context, state: String?) {
        scope.launch { apply(context.applicationContext, state) }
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
                if (!wanted(Settings(app))) return   // every call switch off since the service started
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

    private fun apply(context: Context, state: String?) {
        val s = Settings(context)
        // The cluster only learns that the phone is ringing from the caller frame, so answering from the handlebar needs it too.
        val showCaller = testing || s.callsOnCluster || s.clusterHandlebar
        val countMissed = testing || s.clusterMissed
        when (state) {
            TelephonyManager.EXTRA_STATE_RINGING -> {
                if (!ringing) {
                    ringing = true
                    answered = false
                    ringStartMs = System.currentTimeMillis()
                    callerText = ""
                }
                callerText = if (testing) "Twistgrip test" else "Call"
                if (showCaller && ringJob?.isActive != true) {
                    ringJob = scope.launch {
                        while (ringing && System.currentTimeMillis() - ringStartMs < RING_MAX_MS) {
                            Cluster.send(ClusterFrames.caller(callerText))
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
            Handlebar.VOICE_ASSIST -> if (Settings(app).clusterVoice) voice(app)
            in Handlebar.ANSWER..Handlebar.REJECT_WITH_SMS -> if (Settings(app).clusterHandlebar) scope.launch { press(app, code) }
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
