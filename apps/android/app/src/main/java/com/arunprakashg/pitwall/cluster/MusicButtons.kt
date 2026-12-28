package com.arunprakashg.pitwall.cluster

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.protocol.MusicButton

/**
 * The bike's music buttons, done the way the stock app does them: a media key to whatever is playing, or a step of
 * the media volume. Needs no permission and no notification access. Only the real link calls this, so the demo bike
 * and a replayed ride never touch the phone's music.
 */
object MusicButtons {
    private const val TAG = "Music"

    /** The same button again within this is the cluster repeating itself, not a second press. */
    private const val REPEAT_MS = 300L

    /** Past this far into a track, players take "previous" as "start again", so it has to be sent twice. */
    private const val RESTART_AFTER_MS = 3_000L
    private const val SECOND_PRESS_MS = 200L

    private val main = Handler(Looper.getMainLooper())
    private var lastButton = -1
    private var lastMs = 0L

    /** [button] is byte 2 of a 5A 6B frame, one of [MusicButton]. */
    fun onPress(context: Context, button: Int) {
        val name = MusicButton.name(button) ?: run {
            BikeLog.w(TAG, "unknown music button $button")
            LastButton.heard(context, "Button $button", "Twistgrip doesn’t know this button yet.")
            return
        }
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        val now = SystemClock.elapsedRealtime()
        val volume = button == MusicButton.VOLUME_UP || button == MusicButton.VOLUME_DOWN
        if (!volume && button == lastButton && now - lastMs < REPEAT_MS) return
        lastButton = button
        lastMs = now
        BikeLog.i(TAG, "handlebar $name")
        LastButton.heard(context, "Music: $name")
        runCatching {
            when (button) {
                MusicButton.VOLUME_UP -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0)
                MusicButton.VOLUME_DOWN -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0)
                MusicButton.PLAY -> audio.press(KeyEvent.KEYCODE_MEDIA_PLAY)
                MusicButton.PAUSE -> audio.press(KeyEvent.KEYCODE_MEDIA_PAUSE)
                MusicButton.PLAY_PAUSE -> audio.press(if (audio.isMusicActive) KeyEvent.KEYCODE_MEDIA_PAUSE else KeyEvent.KEYCODE_MEDIA_PLAY)
                MusicButton.NEXT -> audio.press(KeyEvent.KEYCODE_MEDIA_NEXT)
                MusicButton.PREVIOUS -> {
                    audio.press(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                    val position = Labs.positionMs()   // null without notification access: assume the track is under way
                    if (position == null || position >= RESTART_AFTER_MS)
                        main.postDelayed({ audio.press(KeyEvent.KEYCODE_MEDIA_PREVIOUS) }, SECOND_PRESS_MS)
                }
            }
        }.onFailure {
            BikeLog.w(TAG, "handlebar $name failed: $it")
            LastButton.heard(context, "Music: $name", "Your phone didn’t accept it.")
        }
    }

    private fun AudioManager.press(key: Int) {
        dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
    }
}
