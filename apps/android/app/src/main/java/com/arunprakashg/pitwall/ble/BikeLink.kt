package com.arunprakashg.pitwall.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.BikeState
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.cluster.Calls
import com.arunprakashg.pitwall.cluster.Cluster
import com.arunprakashg.pitwall.cluster.ClusterSetup
import com.arunprakashg.pitwall.cluster.FrameTap
import com.arunprakashg.pitwall.cluster.MusicButtons
import com.arunprakashg.pitwall.launch.Launch
import com.arunprakashg.pitwall.rides.Recorder
import com.arunprakashg.pitwall.protocol.Field
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameDecoder
import com.arunprakashg.pitwall.protocol.Frames
import com.arunprakashg.pitwall.protocol.Frames.toBikeState
import com.arunprakashg.pitwall.protocol.ModelProfile
import com.arunprakashg.pitwall.protocol.MusicButton
import com.arunprakashg.pitwall.protocol.Telemetry

/**
 * One GATT connection to the cluster. Flow: connect -> discover -> enable notify -> 5B 4A every 2 s.
 *
 * The bike's BLE module stays powered across an ignition cycle, so the link usually survives
 * ignition off/on while the cluster goes silent and reboots [live 2026-10-18]. Guards:
 *  - a keep-alive whose ack never arrives is abandoned after [ACK_TIMEOUT_MS], so the 2 s cadence
 *    never stalls (the cluster stops streaming ~9 s after the last 5B 4A it received);
 *  - silence for [RESUBSCRIBE_MS] re-enables notifications once; silence for [SILENCE_MS] (backing off
 *    to [SILENCE_MAX_MS]) tears the link down and dials again.
 *
 * Connection handling (the part that was flaky):
 *  - A GATT object is never closed right after disconnect(). It is detached first (late callbacks are
 *    ignored) and closed after [CLOSE_DELAY_MS], so the stack really sends the link termination.
 *    Closing early leaves the bike believing the old link is alive, and it then stops advertising.
 *  - Every dial waits [REDIAL_DELAY_MS] after the previous one ended (status 133 and friends).
 *  - Direct connects get their own [DIRECT_TIMEOUT_MS] timeout instead of Android's ~30 s. After
 *    [DIRECT_ATTEMPTS] misses the link falls back to autoConnect (no scan, resolved by the controller).
 */
@SuppressLint("MissingPermission")   // callers check BLUETOOTH_CONNECT
class BikeLink(
    private val context: Context,
    private val onDown: () -> Unit,
    /** The ignition went off: the bike sent its key-off event, or the stream went quiet. Once per key cycle. */
    private val onKeyOff: (atMs: Long) -> Unit,
    private val onFrame: (BikeState) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val rxBuf = ByteArray(Frame.SIZE)
    private val telemetry = Telemetry()
    private val closer = Handler(Looper.getMainLooper())   // deferred g.close() calls must survive main.removeCallbacksAndMessages
    private var device: BluetoothDevice? = null
    @Volatile private var gatt: BluetoothGatt? = null   // read on the binder thread too, to turn away a dropped link's last frames
    private var tx: BluetoothGattCharacteristic? = null
    private var rx: BluetoothGattCharacteristic? = null
    private var closed = false

    // main-thread state
    private var writeSentMs = 0L          // 0 = no write awaiting its ack
    private var statusDue = false         // a keep-alive goes before anything queued
    private var subscribedMs = 0L         // when notify was first enabled on this connection
    private var silentReconnects = 0      // consecutive reconnects that produced no frame
    private var directMisses = 0          // direct dials in a row that never connected
    private var cccdFailures = 0
    private var resubscribed = false
    private var acks = 0
    private var lastAckMs = 0L            // the bike's last answer to a write
    private var keyOff = false            // latched by the key-off event until the engine runs or the cluster restarts
    private var keyOffReported = false    // onKeyOff already called for this key cycle
    @Volatile private var key = Frame.DEFAULT_KEY   // the model's XOR key, read when the link starts
    @Volatile private var model: com.arunprakashg.pitwall.protocol.ModelProfile = com.arunprakashg.pitwall.protocol.Models.DEFAULT

    // written from the binder thread
    @Volatile private var lastFrameMs = 0L
    private var oddSize = 0               // the last unexpected frame size, so each is logged once

    /** True when a frame arrived in the last few seconds. */
    val isLive: Boolean get() = lastFrameMs != 0L && System.currentTimeMillis() - lastFrameMs < LIVE_MS

    fun connect(dev: BluetoothDevice) {
        Cluster.pump = { main.post { writeNext() } }
        closed = false
        model = Settings(context).model
        key = model.key
        Cluster.featuresEnabled = model.clusterFeatures
        Cluster.statusLayout = model.statusLayout
        device = dev
        directMisses = 0
        silentReconnects = 0
        detach("connect")
        scheduleDial(0)
    }

    /** Drop whatever we have and dial again directly. Used by the Connect button and presence events. */
    fun reconnectNow(reason: String) {
        if (device == null) return
        BikeLog.i(TAG, "reconnect now: $reason")
        directMisses = 0
        silentReconnects = 0
        detach("reconnect")
        BikeRepository.linkFlow.value = LinkState.CONNECTING
        scheduleDial(REDIAL_DELAY_MS)
    }

    fun close() {
        closed = true
        main.removeCallbacksAndMessages(null)
        gatt?.let { g ->
            gatt = null
            runCatching { g.disconnect() }
            closer.postDelayed({ runCatching { g.close() } }, CLOSE_DELAY_MS)
        }
        tx = null
        rx = null
        forget()
    }

    /** Stop using the current GATT object and close it once the stack has had time to terminate the link. */
    private fun detach(why: String) {
        main.removeCallbacks(keepAlive)
        main.removeCallbacks(dialTimeout)
        main.removeCallbacks(dial)
        val g = gatt
        gatt = null
        resetConnectionState()
        if (g != null) {
            BikeLog.i(TAG, "detach old gatt ($why)")
            runCatching { g.disconnect() }
            closer.postDelayed({ runCatching { g.close() } }, CLOSE_DELAY_MS)
        }
    }

    /** With the link gone, nothing the bike said is live any more. */
    private fun forget() {
        Live.bikeGone()
        BikeRepository.stateFlow.value = BikeState()
    }

    private fun resetConnectionState() {
        tx = null
        rx = null
        writeSentMs = 0L
        statusDue = false
        keyOff = false
        Cluster.clearQueue()
        subscribedMs = 0L
        lastFrameMs = 0L
        acks = 0
        lastAckMs = 0L
        cccdFailures = 0
        resubscribed = false
        forget()
    }

    private fun scheduleDial(delayMs: Long) {
        main.removeCallbacks(dial)
        main.postDelayed(dial, delayMs)
    }

    private val dial = Runnable {
        val dev = device
        if (closed || dev == null) return@Runnable
        val auto = directMisses >= DIRECT_ATTEMPTS
        resetConnectionState()
        BikeRepository.linkFlow.value = LinkState.CONNECTING
        BikeLog.i(TAG, "dial ${if (auto) "autoConnect" else "direct #${directMisses + 1}"} bond=${dev.bondState}")
        gatt = dev.connectGatt(context, auto, callback, BluetoothDevice.TRANSPORT_LE)
        if (!auto) main.postDelayed(dialTimeout, DIRECT_TIMEOUT_MS)
    }

    private val dialTimeout = Runnable {
        directMisses++
        BikeLog.w(TAG, "direct connect timed out ($directMisses/$DIRECT_ATTEMPTS)")
        detach("dial timeout")
        scheduleDial(REDIAL_DELAY_MS)
    }

    private fun enableNotify(g: BluetoothGatt, attempt: Int = 0) {
        val r = rx ?: return
        if (g != gatt) return
        g.setCharacteristicNotification(r, true)
        val cccd = r.getDescriptor(Frames.CCCD)
        val rc = when {
            cccd == null -> -1
            Build.VERSION.SDK_INT >= 33 -> g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            else -> @Suppress("DEPRECATION") run {
                cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                if (g.writeDescriptor(cccd)) BluetoothGatt.GATT_SUCCESS else -1
            }
        }
        if (rc != BluetoothGatt.GATT_SUCCESS) {
            BikeLog.w(TAG, "CCCD write not queued rc=$rc (attempt $attempt)")
            if (attempt < 5) main.postDelayed({ enableNotify(g, attempt + 1) }, 300) else g.disconnect()
        }
    }

    private val keepAlive = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            val g = gatt
            val c = tx
            if (writeSentMs != 0L && now - writeSentMs > ACK_TIMEOUT_MS) {
                BikeLog.w(TAG, "keep-alive ack timeout after ${now - writeSentMs} ms, sending anyway")
                writeSentMs = 0L
            }
            statusDue = true
            writeNext()
            // The signal rides on this tick rather than a timer of its own, and only while a stopped bike's rider may walk off.
            if (g != null && Watch.wantsSignal(now)) g.readRemoteRssi()

            val since = if (lastFrameMs != 0L) lastFrameMs else subscribedMs
            if (since != 0L && now - since > LIVE_MS && BikeRepository.linkFlow.value == LinkState.STREAMING) {
                BikeRepository.linkFlow.value = LinkState.CONNECTING   // shown as waiting, never a stale "Live"
                ClusterSetup.onSleep(context, lastFrameMs)
                // Still answering writes: the cluster is off. Not answering either: the bike is out of reach.
                if (lastAckMs - lastFrameMs > QUIET_ACK_MS) Watch.onKeyOff(now) else Watch.onLinkLost(now)
                reportKeyOff(lastFrameMs)
            }
            if (g != null && since != 0L && !resubscribed && now - since > RESUBSCRIBE_MS) {
                resubscribed = true
                BikeLog.w(TAG, "silent for ${now - since} ms, re-enabling notifications")
                enableNotify(g)
            }
            val limit = (SILENCE_MS shl silentReconnects.coerceAtMost(3)).coerceAtMost(SILENCE_MAX_MS)
            if (since != 0L && now - since > limit) {
                silentReconnects++
                BikeLog.w(TAG, "no frames for ${now - since} ms (limit $limit), reconnect #$silentReconnects")
                directMisses = 0
                detach("silence")
                BikeRepository.linkFlow.value = LinkState.DISCONNECTED
                onDown()
                scheduleDial(REDIAL_DELAY_MS)
                return
            }
            main.postDelayed(this, Frames.KEEPALIVE_MS)
        }
    }

    private fun reportKeyOff(atMs: Long) {
        if (keyOffReported || atMs == 0L) return
        keyOffReported = true
        onKeyOff(atMs)
    }

    /** Write the next frame if none is in flight: a due keep-alive first, then whatever is queued. */
    private fun writeNext() {
        val g = gatt ?: return
        val c = tx ?: return
        if (writeSentMs != 0L || subscribedMs == 0L) return
        val keepAlive = statusDue
        val frame = if (keepAlive) Cluster.statusFrame() else Cluster.poll() ?: return
        val plain = frame.copyOf()
        Frame.xorInPlace(frame, key)
        // Some of the scooters take writes only without an answer.
        val type = if (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE == 0 && c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0)
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        val rc = if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(c, frame, type)
        } else @Suppress("DEPRECATION") run {
            c.writeType = type
            c.value = frame
            if (g.writeCharacteristic(c)) BluetoothGatt.GATT_SUCCESS else -1
        }
        if (rc == BluetoothGatt.GATT_SUCCESS) {
            writeSentMs = System.currentTimeMillis()
            FrameTap.add(true, plain, Source.Bike)
            ClusterSetup.countSent(context)
            if (keepAlive) statusDue = false
        } else {
            BikeLog.w(TAG, "${if (keepAlive) "keep-alive" else "cluster"} write rejected rc=$rc")
        }
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            main.post {
                if (g != gatt) {   // late callback from a detached connection
                    if (newState == BluetoothProfile.STATE_CONNECTED) runCatching { g.disconnect() } else runCatching { g.close() }
                    return@post
                }
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    main.removeCallbacks(dialTimeout)
                    directMisses = 0
                    BikeLog.i(TAG, "connected status=$status")
                    g.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    BikeLog.w(TAG, "disconnected status=$status")
                    main.removeCallbacks(keepAlive)
                    main.removeCallbacks(dialTimeout)
                    val wasStreaming = subscribedMs != 0L
                    if (BikeRepository.linkFlow.value == LinkState.STREAMING) {
                        ClusterSetup.onSleep(context, lastFrameMs)
                        reportKeyOff(lastFrameMs)
                    }
                    resetConnectionState()
                    gatt = null
                    runCatching { g.close() }
                    if (closed) return@post
                    // Status 8 is the supervision timeout: the phone went out of range. Key-off doesn't drop the link.
                    if (wasStreaming && status == GATT_CONN_TIMEOUT) Watch.onLinkLost(System.currentTimeMillis())
                    BikeRepository.linkFlow.value = LinkState.DISCONNECTED
                    onDown()
                    // A refused or failed attempt counts toward the autoConnect fallback; a real drop starts over.
                    directMisses = if (wasStreaming) 0 else directMisses + 1
                    scheduleDial(if (status == 133) 2 * REDIAL_DELAY_MS else REDIAL_DELAY_MS)
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            main.post {
                if (g != gatt) return@post
                val svc = g.getService(Frames.SERVICE)
                rx = svc?.getCharacteristic(Frames.RX)
                tx = svc?.getCharacteristic(Frames.TX)
                if (status != BluetoothGatt.GATT_SUCCESS || rx == null || tx == null) {
                    BikeLog.w(TAG, "service discovery failed (status=$status, service=${svc != null}), dropping link")
                    g.disconnect()
                    return@post
                }
                BikeLog.i(TAG, "services ok, enabling notifications")
                enableNotify(g)
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            main.post {
                if (g != gatt) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    // 5/15 = bond or encryption problem (stale bond on either side); 133/others = transient
                    BikeLog.w(TAG, "CCCD write failed status=$status bond=${g.device.bondState}")
                    if (++cccdFailures <= 2) main.postDelayed({ enableNotify(g) }, 500) else g.disconnect()
                    return@post
                }
                if (subscribedMs == 0L) {
                    subscribedMs = System.currentTimeMillis()
                    BikeLog.i(TAG, "notify enabled, starting keep-alive")
                    main.removeCallbacks(keepAlive)
                    main.post(keepAlive)   // the bike stays silent until the first 5B 4A
                } else {
                    BikeLog.i(TAG, "notify re-enabled")
                }
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            main.post {
                if (g != gatt) return@post
                val waited = System.currentTimeMillis() - writeSentMs
                writeSentMs = 0L
                acks++
                if (status == BluetoothGatt.GATT_SUCCESS) lastAckMs = System.currentTimeMillis()
                if (status != BluetoothGatt.GATT_SUCCESS) BikeLog.w(TAG, "write ack status=$status after $waited ms")
                else if (acks == 1) BikeLog.i(TAG, "first keep-alive ack after $waited ms")
                writeNext()
            }
        }

        override fun onReadRemoteRssi(g: BluetoothGatt, rssi: Int, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) return
            main.post { if (g == gatt) Watch.onSignal(rssi, System.currentTimeMillis()) }
        }

        /** Android 12 delivers notifications here only; 13 and later call the overload with the value. */
        @Deprecated("Android 12 path")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < 33) onCharacteristicChanged(g, c, c.value?.copyOf() ?: return)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            if (c.uuid != Frames.RX || g != gatt) return
            val music = MusicButton.isFrame(value)
            if (value.size != Frame.SIZE && !music) {
                if (value.size != oddSize) BikeLog.w(TAG, "skipping frames of ${value.size} bytes")
                oddSize = value.size
                return
            }
            val now = System.currentTimeMillis()
            val first = lastFrameMs == 0L
            // The link outlives an ignition cycle; frames after a quiet spell mean the cluster switched on again.
            val switchedOn = first || now - lastFrameMs > LIVE_MS
            lastFrameMs = now
            if (music) {
                MusicButton.plain(value, key, rxBuf)
            } else {
                value.copyInto(rxBuf)
                Frame.xorInPlace(rxBuf, key)
            }
            // 5A 10 byte 11 = 0x80 is the cluster's ignition-off event. The bike keeps streaming for a while
            // after it (the BLE module stays powered, about a minute on 2026-10-20), so frames alone can't tell.
            // On a scooter that byte holds the mode.
            val keyOffEvent = model.frames != ModelProfile.Frames.SCOOTER && rxBuf[0] == 0x5A.toByte() && rxBuf[1] == 0x10.toByte() && rxBuf[11] == 0x80.toByte()
            FrameTap.add(false, rxBuf, Source.Bike)
            // Live starts from nothing, after a dropped link or the demo, so every value has to count as new again.
            val fresh = Live.source == Source.None
            if (first || fresh) telemetry.reset()
            if (fresh) Live.switchTo(Source.Bike)
            Live.countFrame(Source.Bike)
            if (FrameDecoder.decode(rxBuf, telemetry, now, model) && telemetry.changed != 0L) {
                BikeRepository.stateFlow.value = telemetry.toBikeState()
                Live.publish(telemetry, Source.Bike)
            }
            Recorder.onFrame(Source.Bike, rxBuf, telemetry, now)
            Watch.onFrame(Source.Bike, telemetry, now)
            com.arunprakashg.pitwall.alerts.CrashCheck.onFrame(Source.Bike, telemetry, now)
            Launch.onFrame(Source.Bike, rxBuf, telemetry, now)
            Calls.onHandlebar(context, telemetry[Field.HANDLEBAR])
            if (music) MusicButtons.onPress(context, rxBuf[2].toInt())
            val s = BikeRepository.stateFlow.value
            val engineRunning = telemetry[Field.RPM] > 0
            main.post {
                if (first) {
                    BikeLog.i(TAG, "first frame ${now - subscribedMs} ms after subscribe")
                    silentReconnects = 0
                    resubscribed = false
                }
                if (switchedOn || engineRunning) {
                    if (keyOff) BikeLog.i(TAG, "key-off cleared (${if (switchedOn) "cluster restarted" else "engine running"})")
                    keyOff = false
                    keyOffReported = false
                    com.arunprakashg.pitwall.alerts.FuelJump.onKeyOn()
                    Watch.onKeyOn()
                }
                // The same byte doubles as the official app's "location tag" press, so a running engine rules it out.
                if (keyOffEvent && !keyOff && !engineRunning) {
                    keyOff = true
                    com.arunprakashg.pitwall.alerts.FuelJump.onKeyOff()
                    Watch.onKeyOff(now)
                    BikeLog.i(TAG, "ignition-off event from the cluster")
                    BikeRepository.linkFlow.value = LinkState.DISCONNECTED   // parked, even while the module still streams
                    ClusterSetup.onSleep(context, now)
                    reportKeyOff(now)
                }
                if (!keyOff && BikeRepository.linkFlow.value != LinkState.STREAMING) BikeRepository.linkFlow.value = LinkState.STREAMING
                if (switchedOn) ClusterSetup.onSwitchOn(context)
                onFrame(s)
            }
        }
    }

    companion object {
        private const val TAG = "BikeLink"
        /** BluetoothGatt status for a supervision timeout: the other side went out of range. */
        private const val GATT_CONN_TIMEOUT = 8
        private const val ACK_TIMEOUT_MS = 3_000L
        private const val LIVE_MS = 5_000L
        /** An answer this long after the last frame means the link is fine and the cluster stopped talking. */
        private const val QUIET_ACK_MS = 2_000L
        private const val RESUBSCRIBE_MS = 5_000L
        private const val SILENCE_MS = 10_000L
        private const val SILENCE_MAX_MS = 60_000L
        private const val CLOSE_DELAY_MS = 800L
        private const val REDIAL_DELAY_MS = 1_000L
        private const val DIRECT_TIMEOUT_MS = 12_000L
        private const val DIRECT_ATTEMPTS = 3
    }
}
