package com.arunprakashg.pitwall.alerts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.arunprakashg.pitwall.audio.Helmet
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.garage.AlertKind
import java.util.Locale

/**
 * Reads the important alerts out, in the phone's own voice, so the rider can keep looking at the road. Off until they
 * turn it on. It uses only a voice that works offline, so what it says never leaves the phone. Music gets quieter
 * while it speaks, and it never speaks over a call.
 */
object Voice {
    private const val TAG = "Voice"
    /** Waiting behind another alert for longer than this, it would be old news. */
    private const val STALE_MS = 8_000L
    private const val NO_ANSWER_MS = 15_000L

    /** The alerts it can read out, each with its own switch. A lower [rank] is said first when two come at once. */
    enum class Says(val key: String, val rank: Int, val kinds: Set<String>) {
        Fuel("voice_fuel", 2, setOf(AlertKind.FUEL_LOW)),
        Speed("voice_speed", 1, setOf(SPEED)),
        Indicator("voice_indicator", 2, setOf(AlertKind.INDICATOR)),
        Stand("voice_stand", 2, setOf(AlertKind.STAND)),
        Faults("voice_faults", 0, setOf(AlertKind.MIL, AlertKind.SENSOR, AlertKind.ENGINE_HOT, AlertKind.NOT_CHARGING, AlertKind.BATTERY_LOW, AlertKind.TYRE_LOW));

        companion object { fun of(kind: String) = entries.firstOrNull { kind in it.kinds } }
    }

    /** Twistgrip's own speed alert, which isn't in the alert history and so has no kind of its own there. */
    const val SPEED = "speed_alert"

    /** What does the talking. Swapped in tests, where the phone has no voice. */
    interface Speaker {
        /** Calls back with whether there is a voice that works offline. */
        fun open(ready: (Boolean) -> Unit)
        /** Says it, then calls back, also when it couldn't. */
        fun say(text: String, done: () -> Unit)
        fun close()
    }

    internal var speaker: (Context) -> Speaker = ::PhoneVoice

    private class Line(val text: String, val rank: Int, val atMs: Long)

    private var open: Speaker? = null
    /** Null while the voice is still starting. */
    private var ready: Boolean? = null
    private val waiting = ArrayList<Line>()
    private var saying: Line? = null
    private var focus: AudioFocusRequest? = null

    /** Gets the voice ready, which takes about a second, so the first alert isn't late. */
    @Synchronized
    fun warm(context: Context) {
        if (Settings(context).voiceOn) open(context.applicationContext)
    }

    /** Reads out an alert that has just fired, if the rider wants this one. */
    @Synchronized
    fun alert(context: Context, kind: String, text: String) {
        val s = Settings(context)
        val says = Says.of(kind) ?: return
        if (!s.voiceOn || !s.flag(says.key)) return
        if (s.voiceHeadsetOnly && !Helmet.listening(context)) return
        line(context.applicationContext, Line(text, says.rank, SystemClock.elapsedRealtime()))
    }

    /** The settings page's sample. The rider asked for it, so it plays without a headset too. */
    @Synchronized
    fun sample(context: Context, text: String) {
        if (saying == null) line(context.applicationContext, Line(text, 0, SystemClock.elapsedRealtime()))
    }

    /** Whether this phone has a voice that works offline. Looks again each time, as the rider may have just added one. */
    fun check(context: Context, found: (Boolean) -> Unit) {
        val probe = speaker(context.applicationContext)
        probe.open { found(it); probe.close() }
    }

    /** The ride is over. */
    @Synchronized
    fun release(context: Context) {
        waiting.clear()
        saying = null
        quiet(context)
        close()
    }

    private fun open(a: Context) {
        if (open != null) return
        val s = speaker(a).also { open = it }
        s.open { ok ->
            synchronized(this) {
                if (open !== s) return@synchronized
                ready = ok
                if (ok) next(a) else { BikeLog.i(TAG, "no offline voice"); waiting.clear(); close() }
            }
        }
    }

    private fun close() {
        open?.close()
        open = null
        ready = null
    }

    private fun line(a: Context, l: Line) {
        waiting += l
        open(a)
        if (ready == true) next(a)
    }

    private fun next(a: Context) {
        val now = SystemClock.elapsedRealtime()
        // One that never said it was done must not silence the rest of the ride.
        if (saying?.let { now - it.atMs < NO_ANSWER_MS } == true) return
        waiting.removeAll { now - it.atMs > STALE_MS }
        val l = waiting.minByOrNull { it.rank }
        saying = null
        if (l == null) return quiet(a)
        waiting -= l
        if (!duck(a)) { waiting.clear(); return }
        val s = open ?: return
        val said = Line(l.text, l.rank, now)
        saying = said
        BikeLog.i(TAG, "says: ${l.text}")
        s.say(l.text) { synchronized(this) { if (saying === said) { saying = null; next(a) } } }
    }

    /** Asks the music to get quieter. False during a call, which it must not talk over. */
    private fun duck(a: Context): Boolean {
        val am = a.getSystemService(AudioManager::class.java)
        if (am.mode != AudioManager.MODE_NORMAL) return false
        if (focus != null) return true
        val r = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(SOUND)
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) release(a)
            }.build()
        if (am.requestAudioFocus(r) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        focus = r
        return true
    }

    /** The music comes back. */
    private fun quiet(a: Context) {
        focus?.let { a.getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
        focus = null
    }

    /** Navigation guidance is what plays over music in a headset, at the music's volume. */
    private val SOUND: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

    /** The phone's text-to-speech, with an installed English voice that needs no network. */
    private class PhoneVoice(private val context: Context) : Speaker {
        private var tts: TextToSpeech? = null
        private var done: (() -> Unit)? = null

        override fun open(ready: (Boolean) -> Unit) {
            tts = TextToSpeech(context) { status ->
                // The answer can come before the constructor has returned.
                android.os.Handler(android.os.Looper.getMainLooper()).post { ready(status == TextToSpeech.SUCCESS && pick()) }
            }
        }

        private fun pick(): Boolean {
            val t = tts ?: return false
            fun ok(v: android.speech.tts.Voice?) = v != null && !v.isNetworkConnectionRequired && v.locale.language == Locale.ENGLISH.language &&
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in v.features.orEmpty()
            val country = Locale.getDefault().country
            val voice = runCatching {
                t.voice?.takeIf(::ok) ?: t.voices.orEmpty().filter(::ok).sortedBy { it.name }
                    .maxWithOrNull(compareBy({ it.locale.country == country }, { it.quality }))
            }.getOrNull() ?: return false
            t.voice = voice
            t.setAudioAttributes(SOUND)
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) = Unit
                override fun onDone(id: String?) { if (id == WORDS) finished() }
                @Deprecated("Deprecated in Java") override fun onError(id: String?) = finished()
                override fun onError(id: String?, code: Int) = finished()
                override fun onStop(id: String?, interrupted: Boolean) = finished()
            })
            return true
        }

        private fun finished() { done?.also { done = null }?.invoke() }

        override fun say(text: String, done: () -> Unit) {
            this.done = done
            val t = tts
            // The alert's own chime goes first, and the music has a moment to get quieter.
            t?.playSilentUtterance(CHIME_MS, TextToSpeech.QUEUE_FLUSH, "wait")
            if (t == null || t.speak(text, TextToSpeech.QUEUE_ADD, Bundle(), WORDS) != TextToSpeech.SUCCESS) finished()
        }

        override fun close() { done = null; tts?.shutdown(); tts = null }

        private companion object { const val WORDS = "words"; const val CHIME_MS = 450L }
    }
}
