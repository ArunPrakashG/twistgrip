package com.arunprakashg.pitwall.cluster

import android.annotation.SuppressLint
import android.app.Notification
import android.app.Person
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import android.telecom.TelecomManager
import com.arunprakashg.pitwall.protocol.ClusterFrames

/**
 * Who is calling, as the phone's own call notification shows it: the saved name, the network's name or the number.
 * [Calls] decides when a name is used and sent, so another way of finding it only has to change this.
 *
 * No phone app is singled out. Tried with Google's; others may leave the name out or post it differently, and then
 * there is no name and the cluster says "Call".
 */
@SuppressLint("InlinedApi")   // Android 12 already fills in these extras; only their names in the SDK came later
object CallerName {
    /** [ringing] when the notification itself says the call is coming in. Some phones mark a ringing call as ongoing. */
    data class Heard(val name: String, val ringing: Boolean)

    fun isCall(n: Notification) = n.category == Notification.CATEGORY_CALL || n.extras.containsKey(Notification.EXTRA_CALL_TYPE)

    /** Null when it isn't the phone's own call, or has no name the cluster can draw. */
    fun read(context: Context, from: String, n: Notification): Heard? {
        if (!isCall(n) || !isPhone(context, from)) return null
        val name = drawn(n) ?: return null
        return Heard(name, n.extras.getInt(Notification.EXTRA_CALL_TYPE) == Notification.CallStyle.CALL_TYPE_INCOMING)
    }

    /** The name on a call notification, or null when the cluster can't draw it. */
    fun drawn(n: Notification): String? {
        val name = (person(n)?.name ?: n.extras.getCharSequence(Notification.EXTRA_TITLE))?.toString()?.trim().orEmpty()
        val drawn = ClusterFrames.clusterText(name)
        // A name in a script the cluster can't draw would leave only a stray digit of it, which says nothing.
        if (drawn.isEmpty() || (name.any { it.isLetter() } && drawn.none { it.isLetter() })) return null
        return name
    }

    /** The default phone app, or part of the system: Samsung's call screen is an app apart from its phone app. */
    private fun isPhone(context: Context, from: String): Boolean {
        if (from == context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage) return true
        val app = runCatching { context.packageManager.getApplicationInfo(from, 0) }.getOrNull() ?: return false
        return app.flags and ApplicationInfo.FLAG_SYSTEM != 0
    }

    private fun person(n: Notification): Person? =
        if (Build.VERSION.SDK_INT >= 33) n.extras.getParcelable(Notification.EXTRA_CALL_PERSON, Person::class.java)
        else @Suppress("DEPRECATION") n.extras.getParcelable(Notification.EXTRA_CALL_PERSON)
}
