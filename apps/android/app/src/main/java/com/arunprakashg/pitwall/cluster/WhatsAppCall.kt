package com.arunprakashg.pitwall.cluster

import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import com.arunprakashg.pitwall.data.BikeLog

/**
 * A WhatsApp call, as its own call notification shows it. The phone doesn't report these as calls, so the notification
 * is all there is: who it is, whether it still rings, and the buttons WhatsApp put on it. Messages are never read.
 *
 * Written from Android's call notification, which WhatsApp may or may not follow on every phone. Not yet tried with a
 * real call. Without the notification's own buttons the handlebar can't answer, and the button check says so.
 */
@SuppressLint("InlinedApi")   // Android 12 already fills in these extras; only their names in the SDK came later
class WhatsAppCall private constructor(
    /** Null when it has no name the cluster can draw. */
    val name: String?,
    val ringing: Boolean,
    private val answer: PendingIntent?,
    private val decline: PendingIntent?,
    private val hangUp: PendingIntent?,
) {
    /** The button for what the rider pressed, or null if WhatsApp didn't put one there. */
    fun button(answering: Boolean): PendingIntent? = when {
        answering -> answer
        ringing -> decline ?: hangUp
        else -> hangUp ?: decline
    }

    companion object {
        /** WhatsApp and WhatsApp Business. */
        val PACKAGES = setOf("com.whatsapp", "com.whatsapp.w4b")

        /** Null when [n] isn't a call that rings or is up. */
        fun read(n: Notification): WhatsAppCall? {
            if (!CallerName.isCall(n)) return null
            val ringing = when (n.extras.getInt(Notification.EXTRA_CALL_TYPE)) {
                Notification.CallStyle.CALL_TYPE_INCOMING -> true
                Notification.CallStyle.CALL_TYPE_ONGOING -> false
                // One that doesn't say: only a ringing call asks to take over the screen.
                else -> n.fullScreenIntent != null
            }
            return WhatsAppCall(
                CallerName.drawn(n), ringing,
                n.intent(Notification.EXTRA_ANSWER_INTENT), n.intent(Notification.EXTRA_DECLINE_INTENT), n.intent(Notification.EXTRA_HANG_UP_INTENT),
            )
        }

        private fun Notification.intent(key: String): PendingIntent? =
            if (Build.VERSION.SDK_INT >= 33) extras.getParcelable(key, PendingIntent::class.java)
            else @Suppress("DEPRECATION") extras.getParcelable(key)

        /** Presses one of the notification's buttons. Answering opens WhatsApp, so its screen has to be let through. */
        fun press(context: Context, button: PendingIntent) {
            val options = if (Build.VERSION.SDK_INT < 34) null else
                @Suppress("DEPRECATION") ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle()
            runCatching { button.send(context, 0, null, null, null, null, options) }
                .onFailure { BikeLog.w("Calls", "WhatsApp call button failed: $it") }
        }
    }
}
