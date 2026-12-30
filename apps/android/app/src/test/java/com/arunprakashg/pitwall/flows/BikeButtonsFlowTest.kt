package com.arunprakashg.pitwall.flows

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Looper
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.arunprakashg.pitwall.ble.BikeLink
import com.arunprakashg.pitwall.cluster.Calls
import com.arunprakashg.pitwall.cluster.Cluster
import com.arunprakashg.pitwall.cluster.ClusterSetup
import com.arunprakashg.pitwall.cluster.FrameTap
import com.arunprakashg.pitwall.cluster.Labs
import com.arunprakashg.pitwall.cluster.LabsListener
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.ClusterFrames
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameBuilder
import com.arunprakashg.pitwall.protocol.FrameFields
import com.arunprakashg.pitwall.protocol.Frames
import com.arunprakashg.pitwall.protocol.MusicButton
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowBluetoothDevice
import org.robolectric.shadows.ShadowTelecomManager

/** The phone's call controls, writing down what they were asked to do. */
@Implements(TelecomManager::class)
class CallControls : ShadowTelecomManager() {
    @Implementation override fun acceptRingingCall() { asked.add("answer") }
    @Implementation override fun endCall(): Boolean { asked.add("end"); return true }
    companion object { val asked = CopyOnWriteArrayList<String>() }
}

/**
 * The buttons on the bike's handlebar controlling the phone. Frames go into the real Bluetooth link as the bike sends
 * them: 5A 10 scrambled with the model's key, 5A 6B not.
 */
@RunWith(AndroidJUnit4::class)
@Config(shadows = [CallControls::class])
class BikeButtonsFlowTest {

    @get:Rule(order = 0) val permissions: GrantPermissionRule = grantAppPermissions()
    @get:Rule(order = 1) val phone: GrantPermissionRule =
        GrantPermissionRule.grant(Manifest.permission.READ_PHONE_STATE, Manifest.permission.ANSWER_PHONE_CALLS)
    @get:Rule(order = 2) val freshApp = FreshApp()

    private val context: Context get() = freshApp.context
    private val audio get() = context.getSystemService(AudioManager::class.java)
    private lateinit var link: BikeLink
    private lateinit var gatt: BluetoothGatt
    private lateinit var fromBike: BluetoothGattCallback
    private val rx = BluetoothGattCharacteristic(Frames.RX, BluetoothGattCharacteristic.PROPERTY_NOTIFY, 0)

    @Before fun connect() {
        CallControls.asked.clear()
        val bike = ShadowBluetoothDevice.newInstance("02:00:00:00:00:01")
        link = BikeLink(context, onDown = {}, onKeyOff = {}, onFrame = {})
        link.connect(bike)
        shadowOf(Looper.getMainLooper()).idle()
        gatt = shadowOf(bike).bluetoothGatts.last()
        fromBike = shadowOf(gatt).gattCallback
        handlebar(0)
    }

    @After fun disconnect() {
        shadowOf(context.getSystemService(TelephonyManager::class.java)).setCallState(TelephonyManager.CALL_STATE_IDLE)
        Thread.sleep(300)
        Calls.unwatch(context)
        link.close()
    }

    private fun send(wire: ByteArray) = fromBike.onCharacteristicChanged(gatt, rx, wire)

    /** A 5A 10 frame with [raw] in the switch byte. */
    private fun handlebar(raw: Int) {
        val f = ByteArray(Frame.SIZE)
        FrameBuilder.live(f, speedKmh = 0, odoDeciKm = 123_456, fuelPct = 60, topSpeedKmh = 100, throttlePct = 0,
            zeroTo60DeciS = -1, avgKmpl = 30, rpm = 0, handlebar = raw)
        Frame.xorInPlace(f)
        send(f)
    }

    private fun music(button: Int, scrambled: Boolean = false) {
        val f = ByteArray(Frame.SIZE)
        f[0] = 0x5A
        f[1] = 0x6B
        f[2] = button.toByte()
        f[19] = 0xFF.toByte()
        if (scrambled) Frame.xorInPlace(f)
        send(f)
    }

    /** The media keys pressed since the last look, counting each down and up as one. */
    private fun keys(): List<Int> {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        val sent = shadowOf(audio).dispatchedMediaKeyEvents.toList()
        shadowOf(audio).clearDispatchedMediaKeyEvents()
        assertEquals("every key goes down and up", sent.count { it.action == KeyEvent.ACTION_DOWN }, sent.count { it.action == KeyEvent.ACTION_UP })
        return sent.filter { it.action == KeyEvent.ACTION_DOWN }.map { it.keyCode }
    }

    private fun waitFor(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < end && !ok()) Thread.sleep(50)
        assertTrue(what, ok())
    }

    @Test fun musicButtonsControlWhatIsPlaying() {
        music(MusicButton.NEXT)
        assertEquals(listOf(KeyEvent.KEYCODE_MEDIA_NEXT), keys())

        shadowOf(audio).setIsMusicActive(true)
        music(MusicButton.PLAY_PAUSE)
        assertEquals(listOf(KeyEvent.KEYCODE_MEDIA_PAUSE), keys())
        shadowOf(audio).setIsMusicActive(false)
        music(MusicButton.PLAY_PAUSE)
        assertEquals(listOf(KeyEvent.KEYCODE_MEDIA_PLAY), keys())

        // Once only restarts the track in most players, so it goes twice when the position isn't known.
        music(MusicButton.PREVIOUS)
        assertEquals(listOf(KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_PREVIOUS), keys())

        music(MusicButton.NEXT)
        music(MusicButton.NEXT)
        assertEquals("a repeated frame is one press", listOf(KeyEvent.KEYCODE_MEDIA_NEXT), keys())

        music(MusicButton.PAUSE, scrambled = true)
        assertEquals("the scrambled form works too", listOf(KeyEvent.KEYCODE_MEDIA_PAUSE), keys())
        assertEquals("music button · pause", FrameFields.summary(FrameTap.snapshot().last().bytes))
        assertEquals("Music: pause", Settings(context).lastButton)
        assertEquals("passed on, so nothing to say", "", Settings(context).lastButtonProblem)
        music(9, scrambled = true)
        assertEquals("a button we don't know still shows it was heard", "Button 9", Settings(context).lastButton)
        assertEquals(emptyList<Int>(), keys())
    }

    /** The track was playing before the bike switched on, and it hasn't changed since. The cluster still has to hear of it. */
    @Test fun theBikeIsToldWhatIsPlayingAtEverySwitchOn() {
        Settings(context).labsMusic = true
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC), 0)
        val player = MediaSession(context, "player").controller
        shadowOf(player).setMetadata(
            MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Café song with a long name")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Test band").putLong(MediaMetadata.METADATA_KEY_DURATION, 200_000).build(),
        )
        shadowOf(player).setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 65_000, 1f).build())
        shadowOf(context.getSystemService(MediaSessionManager::class.java)).addController(player)
        Labs.watchMedia(context, ComponentName(context, LabsListener::class.java))
        try {
            repeat(2) {
                Cluster.clearLog()
                ClusterSetup.onSwitchOn(context)
                waitFor("title, artist and state were sent") {
                    shadowOf(Looper.getMainLooper()).idle()
                    Cluster.sent.value.map { it.text }.containsAll(listOf("Title · Cafe song with a", "Artist · Test band", "Album · Test band", "Music · playing"))
                }
            }
        } finally {
            Labs.stopMedia()
        }
        // Music frames carry a checksum, like the ones the bike sends. The caller's doesn't.
        val state = ClusterFrames.musicState(0, 65, 200, Labs.volume(context))
        for (f in listOf(state, ClusterFrames.musicTitle("Cafe song with a long name"), ClusterFrames.musicArtist("Test band"), ClusterFrames.musicAlbum("Test band")))
            assertTrue(ClusterFrames.describe(f), Frame.checksumOk(f))
        assertEquals("the volume is a percentage", 100, state[7].toInt())
    }

    /** The cluster drops a song a moment after it last heard the title, so it hears it for a few seconds at each change, and never during a call. */
    @Test fun theSongShowsForAFewSecondsAtEachChangeAndGivesWayToCalls() {
        /** The titles the bike is sent in [ms]. */
        fun titlesIn(ms: Long, start: String = "Title"): List<String> {
            val heard = mutableListOf<String>()
            val end = System.currentTimeMillis() + ms
            while (System.currentTimeMillis() < end) {
                shadowOf(Looper.getMainLooper()).idle()
                heard += generateSequence { Cluster.poll() }.map { ClusterFrames.describe(it) }.filter { it.startsWith(start) }
                Thread.sleep(50)
            }
            return heard
        }
        fun assertShowsThenGoes(what: String, title: String) {
            val heard = titlesIn(3_000)
            assertTrue("$what: $heard", heard.size in 3..5 && heard.all { it == "Title · $title" })
            assertEquals("$what: it goes away again", emptyList<String>(), titlesIn(1_200))
        }
        link.close()   // so the frames wait in the queue to be counted
        Settings(context).labsMusic = true
        val player = MediaSession(context, "player").controller
        val phone = shadowOf(context.getSystemService(TelephonyManager::class.java))
        fun play(state: Int) {
            shadowOf(player).setPlaybackState(PlaybackState.Builder().setState(state, 0, 1f).build())
            shadowOf(player).executeOnPlaybackStateChanged(player.playbackState!!)
        }
        fun song(title: String, artist: String = "") {
            shadowOf(player).setMetadata(
                MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title).putString(MediaMetadata.METADATA_KEY_ARTIST, artist).build(),
            )
            shadowOf(player).executeOnMetadataChanged(player.metadata!!)
        }
        song("First song")
        play(PlaybackState.STATE_PLAYING)
        shadowOf(context.getSystemService(MediaSessionManager::class.java)).addController(player)
        Live.switchTo(Source.Bike)
        Settings(context).callsOnCluster = true
        Calls.watch(context)
        try {
            Labs.watchMedia(context, ComponentName(context, LabsListener::class.java))
            assertShowsThenGoes("already playing", "First song")
            play(PlaybackState.STATE_PLAYING)
            assertEquals("a seek or the volume is no change", emptyList<String>(), titlesIn(700))
            song("Second song")
            assertShowsThenGoes("next track", "Second song")
            // A player can pause and play on while it loads the next track. That is still one change, not three.
            song("Loading song")
            val loading = titlesIn(500).toMutableList()
            play(PlaybackState.STATE_PAUSED)
            loading += titlesIn(700)
            play(PlaybackState.STATE_PLAYING)
            loading += titlesIn(3_000)
            assertTrue("a track that loads: $loading", loading.size in 3..5)
            // The artist is on the line under the title, and a player can be late with it. The last one may not stay there.
            song("Song by one", "First artist")
            assertTrue(titlesIn(3_000, "Album").let { it.size in 3..5 && it.all { a -> a == "Album · First artist" } })
            song("Song by two", "First artist")
            titlesIn(200)
            song("Song by two", "Second artist")
            val artists = titlesIn(3_000, "Album")
            assertTrue("the new artist: $artists", artists.size in 3..5 && artists.all { it == "Album · Second artist" })
            song("Second song")
            titlesIn(3_000)
            play(PlaybackState.STATE_PAUSED)
            assertShowsThenGoes("paused", "Second song")
            play(PlaybackState.STATE_PLAYING)
            assertTrue(titlesIn(1_000).isNotEmpty())

            // The phone rings while the song still shows. Nothing until the call is over, whatever the player does.
            phone.setCallState(TelephonyManager.CALL_STATE_RINGING)
            waitFor("ringing") { Calls.busy.value }
            titlesIn(200)
            play(PlaybackState.STATE_PAUSED)
            assertEquals("ringing", emptyList<String>(), titlesIn(1_200))
            phone.setCallState(TelephonyManager.CALL_STATE_OFFHOOK)
            song("Third song")
            play(PlaybackState.STATE_PLAYING)
            assertEquals("in the call", emptyList<String>(), titlesIn(1_200))
            phone.setCallState(TelephonyManager.CALL_STATE_IDLE)
            assertShowsThenGoes("after the call", "Third song")
        } finally {
            Labs.stopMedia()
            Live.switchTo(Source.None)
            Cluster.clearQueue()
        }
    }

    @Test fun volumeButtonsStepTheMediaVolume() {
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 5, 0)
        music(MusicButton.VOLUME_UP)
        music(MusicButton.VOLUME_UP)
        assertEquals(7, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        music(MusicButton.VOLUME_DOWN)
        assertEquals(6, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        assertEquals(emptyList<Int>(), keys())
    }

    @Test fun handlebarAnswersAndRejectsCalls() {
        Settings(context).clusterHandlebar = true
        handlebar(1)
        handlebar(1)
        waitFor("answered") { CallControls.asked.isNotEmpty() }
        handlebar(0)
        handlebar(2)
        waitFor("rejected") { CallControls.asked.size > 1 }
        Thread.sleep(300)
        assertEquals("one action for each press", listOf("answer", "end"), CallControls.asked.toList())
    }

    @Test fun handlebarLeavesCallsAloneWhenItsSwitchIsOff() {
        handlebar(1)
        handlebar(0)
        handlebar(2)
        Thread.sleep(500)
        assertEquals(emptyList<String>(), CallControls.asked.toList())
        // The button check still says the press came, and why nothing happened.
        assertEquals("Reject the call", Settings(context).lastButton)
        assertEquals("Answer from the handlebar is off.", Settings(context).lastButtonProblem)
    }

    @Test fun answeringFromTheHandlebarTellsTheBikeAboutTheCall() {
        Settings(context).clusterHandlebar = true
        Cluster.clearLog()
        Calls.watch(context)
        shadowOf(context.getSystemService(TelephonyManager::class.java)).setCallState(TelephonyManager.CALL_STATE_RINGING)
        waitFor("the caller frame was sent") { Cluster.sent.value.any { it.text.contains("Call", ignoreCase = true) } }
    }

    @Test fun voiceButtonOpensTheAssistant() {
        val app = shadowOf(context.applicationContext as Application)
        Settings(context).clusterVoice = true
        handlebar(0x80)   // key off, not a press
        assertNull(app.nextStartedActivity)
        handlebar(0x05)   // what the RTR 310 sends
        assertEquals(Intent.ACTION_VOICE_COMMAND, app.nextStartedActivity?.action)
    }
}
