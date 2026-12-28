package com.arunprakashg.pitwall.cluster

import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.protocol.ClusterFrames

/**
 * The playing track, read from what the phone already shows. Off by default, needs notification
 * access, and not verified on a bike yet. Directions come through the same access: see [Guidance].
 */
object Labs {
    private const val TAG = "Labs"

    fun isListenerEnabled(context: Context): Boolean {
        val me = ComponentName(context, LabsListener::class.java).flattenToString()
        val enabled = android.provider.Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
        return enabled.split(':').any { it == me }
    }

    private var controller: MediaController? = null
    private var lastTitle: String? = null
    private var lastArtist: String? = null

    private val mediaCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            pushTrack(metadata)
            pushState(controller?.playbackState)   // the state frame carries the track's length
        }
        override fun onPlaybackStateChanged(state: PlaybackState?) { pushState(state) }
    }

    fun watchMedia(context: Context, listener: ComponentName) {
        val msm = context.getSystemService(MediaSessionManager::class.java)
        val pick = { list: List<MediaController>? -> follow(context, list?.firstOrNull()) }
        runCatching {
            msm.addOnActiveSessionsChangedListener(pick, listener)
            pick(msm.getActiveSessions(listener))
        }.onFailure { BikeLog.w(TAG, "media sessions: $it") }
    }

    fun stopMedia() {
        controller?.unregisterCallback(mediaCallback)
        controller = null
        nowPlaying.value = null
    }

    /** The title and artist last sent to the cluster, for the Experimental page; null when nothing is. */
    val nowPlaying = androidx.compose.runtime.mutableStateOf<Pair<String, String>?>(null)

    private var appContext: Context? = null

    /**
     * Sends the track that is already playing again. The cluster forgets it at every switch-on, and a track that began
     * before the bike linked was never sent at all. Also when Now playing is switched on. Call on the main thread.
     */
    fun resend() {
        val c = controller ?: return
        lastTitle = null
        lastArtist = null
        pushTrack(c.metadata)
        pushState(c.playbackState)
    }

    private fun follow(context: Context, c: MediaController?) {
        if (c?.sessionToken == controller?.sessionToken) return
        stopMedia()
        if (c == null) return
        appContext = context.applicationContext
        controller = c
        c.registerCallback(mediaCallback)
        pushTrack(c.metadata)
        pushState(c.playbackState)
    }

    private fun pushTrack(m: MediaMetadata?) {
        val ctx = appContext ?: return
        if (!Settings(ctx).labsMusic || m == null) { BikeLog.i(TAG, "track not sent: Now playing is off"); return }
        val title = m.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        val artist = m.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
        if (title != lastTitle) { lastTitle = title; Cluster.send(ClusterFrames.musicTitle(title)) }
        if (artist != lastArtist) { lastArtist = artist; Cluster.send(ClusterFrames.musicArtist(artist)) }
        nowPlaying.value = title.takeIf { it.isNotBlank() }?.let { it to artist }
    }

    private fun pushState(s: PlaybackState?) {
        val ctx = appContext ?: return
        if (!Settings(ctx).labsMusic || s == null) return
        val state = when (s.state) {
            PlaybackState.STATE_PLAYING -> 0
            PlaybackState.STATE_PAUSED -> 1
            else -> 254
        }
        val lengthS = (controller?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L) / 1000
        Cluster.send(ClusterFrames.musicState(state, (s.position / 1000).toInt(), lengthS.toInt(), volume(ctx)))
    }

    /** How far into the track the phone is; null without notification access or with nothing playing. */
    fun positionMs(): Long? {
        val s = controller?.playbackState ?: return null
        val since = if (s.state == PlaybackState.STATE_PLAYING) SystemClock.elapsedRealtime() - s.lastPositionUpdateTime else 0L
        return s.position + (since * s.playbackSpeed).toLong()
    }

    /** Music volume as the cluster takes it, 0-100. */
    fun volume(context: Context): Int {
        val am = context.getSystemService(AudioManager::class.java)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
    }
}

/** Notification access, for Turn-by-turn directions, Now playing, the caller's name and WhatsApp calls. Reads Google Maps guidance, the phone's call notification and WhatsApp's, nothing else. */
class LabsListener : NotificationListenerService() {
    override fun onListenerConnected() {
        BikeLog.i("Labs", "notification access connected")
        Labs.watchMedia(this, android.content.ComponentName(this, LabsListener::class.java))
        // Maps may already be navigating: its notification went up before this could hear it.
        runCatching { activeNotifications }.getOrNull()?.forEach { onNotificationPosted(it) }
    }

    override fun onListenerDisconnected() {
        BikeLog.i("Labs", "notification access disconnected")
        Labs.stopMedia()
        Guidance.stop()
        Calls.onWhatsAppGone(this, null)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName in WhatsAppCall.PACKAGES) return Calls.onWhatsApp(this, sbn.key, sbn.notification)
        if (CallerName.isCall(sbn.notification)) return Calls.onNotification(this, sbn.packageName, sbn.notification)
        if (sbn.packageName != Guidance.MAPS_PACKAGE || !sbn.isOngoing) return
        if (!Settings(this).labsNav) return Guidance.stop()
        Guidance.onPosted(this, sbn.key, sbn.notification)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName == Guidance.MAPS_PACKAGE) Guidance.onRemoved(sbn.key)
        if (sbn.packageName in WhatsAppCall.PACKAGES) Calls.onWhatsAppGone(this, sbn.key)
    }
}
