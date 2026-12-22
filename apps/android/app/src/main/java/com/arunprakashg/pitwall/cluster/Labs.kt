package com.arunprakashg.pitwall.cluster

import android.app.Notification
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
import com.arunprakashg.pitwall.protocol.Nav

/**
 * Google Maps guidance and the playing track, read from what the phone already shows.
 * Both are off by default and both need notification access. Neither is verified on a bike yet.
 */
object Labs {
    private const val TAG = "Labs"
    const val MAPS_PACKAGE = "com.google.android.apps.maps"
    private const val NAV_MIN_GAP_MS = 1_000L

    /** One guidance step read from a Maps notification. */
    data class Step(val distanceM: Int, val prefix: Int, val pictogram: Int, val remainingS: Int, val remainingM: Int)

    private var lastNavMs = 0L
    private var lastStep: Step? = null

    fun isListenerEnabled(context: Context): Boolean {
        val me = ComponentName(context, LabsListener::class.java).flattenToString()
        val enabled = android.provider.Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
        return enabled.split(':').any { it == me }
    }

    /**
     * Maps' ongoing guidance notification: the distance to the next turn in the title ("200 m",
     * "1.2 km"), the instruction in the text ("Turn right onto MG Road"), and time and distance left
     * in the sub-text ("12 min · 5.3 km · 10:42 ETA"). Null when [title] holds no distance and the
     * text is not an arrival.
     */
    fun parse(title: String?, text: String?, subText: String?): Step? {
        val t = title.orEmpty()
        val x = text.orEmpty().lowercase()
        val arrived = "arrive" in x || "destination" in x || "arrive" in t.lowercase()
        val dist = distanceM(t) ?: if (arrived) 0 else return null
        val prefix = when {
            arrived -> Nav.PREFIX_NONE
            "left" in x -> Nav.PREFIX_LEFT
            "right" in x -> Nav.PREFIX_RIGHT
            "straight" in x || "continue" in x || "head " in x -> Nav.PREFIX_STRAIGHT
            else -> Nav.PREFIX_TURN
        }
        val sub = subText.orEmpty()
        val hours = Regex("""(\d+)\s*hr""").find(sub)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val mins = Regex("""(\d+)\s*min""").find(sub)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val left = Regex("""(\d+(?:[.,]\d+)?)\s*(km|m)\b""").find(sub)?.let { toMetres(it.groupValues[1], it.groupValues[2]) } ?: 0
        return Step(dist, prefix, if (arrived) Nav.ARRIVED else 0, (hours * 60 + mins) * 60, left)
    }

    private fun distanceM(s: String): Int? =
        Regex("""(\d+(?:[.,]\d+)?)\s*(km|m)\b""").find(s)?.let { toMetres(it.groupValues[1], it.groupValues[2]) }

    private fun toMetres(n: String, unit: String): Int? {
        val v = n.replace(',', '.').toDoubleOrNull() ?: return null
        return (if (unit == "km") v * 1000 else v).toInt()
    }

    /** Send a step, at most once a second unless it changed direction. */
    fun sendStep(s: Step) {
        val now = System.currentTimeMillis()
        val last = lastStep
        if (last != null && last.prefix == s.prefix && last.pictogram == s.pictogram && now - lastNavMs < NAV_MIN_GAP_MS) return
        lastStep = s
        lastNavMs = now
        Cluster.send(ClusterFrames.nav(s.distanceM, s.remainingS, s.remainingM, s.pictogram, s.prefix))
    }

    fun onMapsNotification(n: Notification) {
        val e = n.extras
        val step = parse(
            e.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            e.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            e.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
        ) ?: return
        // The large icon is Maps' own arrow. Its hash, logged, is how arrow codes get mapped later.
        val icon = n.getLargeIcon()?.let { it.resId.takeIf { id -> id != 0 } ?: it.hashCode() }
        if (step != lastStep) BikeLog.i(TAG, "maps step ${step.distanceM} m prefix ${step.prefix} icon $icon")
        sendStep(step)
    }

    // Now playing

    private var controller: MediaController? = null
    private var lastTitle = ""
    private var lastArtist = ""

    private val mediaCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) { pushTrack(metadata) }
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

    /** The title and artist last sent to the cluster, for the Calls and music page; null when nothing is. */
    val nowPlaying = androidx.compose.runtime.mutableStateOf<Pair<String, String>?>(null)

    private var appContext: Context? = null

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

    /** Music volume on the cluster's 0-15 scale. */
    fun volume(context: Context): Int {
        val am = context.getSystemService(AudioManager::class.java)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return am.getStreamVolume(AudioManager.STREAM_MUSIC) * 15 / max
    }
}

/** Notification access, for Turn-by-turn arrows and Now playing. Reads Google Maps guidance and nothing else. */
class LabsListener : NotificationListenerService() {
    override fun onListenerConnected() {
        BikeLog.i("Labs", "notification access connected")
        Labs.watchMedia(this, android.content.ComponentName(this, LabsListener::class.java))
    }

    override fun onListenerDisconnected() { BikeLog.i("Labs", "notification access disconnected"); Labs.stopMedia() }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != Labs.MAPS_PACKAGE || !sbn.isOngoing) return
        if (!Settings(this).labsNav) return
        Labs.onMapsNotification(sbn.notification)
    }
}
