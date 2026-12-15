package com.arunprakashg.pitwall.account

import android.content.Context
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.Settings
import java.io.IOException

/**
 * The rider's one name: the Garage greeting, the cluster at switch-on, and what other riders see in groups.
 * It lives in [Settings.riderName]. A group account keeps the server's copy in [Account.displayName]; a change
 * made here is marked pending and reaches the server on the next [sync], so it also works offline.
 * The cluster gets its own cut of it at send time ([com.arunprakashg.pitwall.protocol.ClusterFrames.clusterText]).
 */
object RiderName {
    private const val TAG = "RiderName"
    /** The server's limit for a name other riders see. */
    const val MAX = 40

    /** What a field keeps while the rider types: no control characters, at most [MAX]. Not trimmed yet. */
    fun typed(raw: String): String = raw.filterNot { it.isISOControl() }.take(MAX)

    fun get(context: Context): String = Settings(context).riderName

    /** Saves the name on this phone at once. With a group account, the server gets it on the next [sync]. */
    fun set(context: Context, name: String) {
        val settings = Settings(context)
        val clean = typed(name)
        if (clean == settings.riderName) return
        settings.riderName = clean
        if (Account(context).exists) settings.riderNamePending = true
    }

    /** Sends a pending change to the server. True when nothing is left to send. */
    suspend fun sync(context: Context): Boolean {
        val settings = Settings(context)
        if (!settings.riderNamePending) return true
        val name = settings.riderName.trim()
        if (!Account(context).exists || name.isEmpty()) { settings.riderNamePending = false; return true }
        return try {
            Accounts.rename(context, name)
            // Typed again while that was on its way: keep it pending for the next pass.
            if (settings.riderName.trim() == name) settings.riderNamePending = false
            !settings.riderNamePending
        } catch (e: ApiError) {
            BikeLog.w(TAG, "rename refused: ${e.message}")
            // The server won't take this name (4xx): stop retrying it; the rider sees the old one in groups.
            if (e.status in 400..499 && e.status != 401) settings.riderNamePending = false
            false
        } catch (e: IOException) {
            false
        }
    }

    /**
     * The server's name, after a sign-in from the secret or from another phone restored from the same backup.
     * Taken only when this phone has nothing of its own waiting to go up.
     */
    fun fromServer(context: Context, serverName: String?) {
        val settings = Settings(context)
        if (serverName.isNullOrBlank() || settings.riderNamePending) return
        if (settings.riderName != serverName) settings.riderName = typed(serverName)
    }

    /**
     * Until 0.17 the rider name and the group name were set apart. Once, the group name wins, because that's
     * the one other riders already know. Waits while an old Google session is still being moved over.
     */
    fun mergeOnce(context: Context) {
        val settings = Settings(context)
        if (settings.namesMerged) return
        val account = Account(context)
        if (account.legacyToken != null) return
        val groupName = account.displayName
        if (account.exists && !groupName.isNullOrBlank() && groupName != settings.riderName) settings.riderName = typed(groupName)
        settings.namesMerged = true
    }
}
