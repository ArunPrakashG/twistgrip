package com.arunprakashg.pitwall.cameras

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.arunprakashg.pitwall.data.BikeLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import kotlin.random.Random

/** What the camera last said about itself. Null fields are ones this camera doesn't report. */
data class CameraStatus(
    val recording: Boolean = false,
    val batteryPct: Int? = null,
    val freeMb: Long? = null,
    /** Minutes of video the card still holds at the current settings; DJI only. */
    val freeMinutes: Long? = null,
    val tooHot: Boolean = false,
    val model: String? = null,
)

sealed interface CameraState {
    /** No camera paired, or not connected because nothing needs it. */
    data object Idle : CameraState
    data object Connecting : CameraState
    /** A DJI camera is asking the rider to allow this phone, showing [code]. */
    data class Allow(val code: Int) : CameraState
    data class Ready(val status: CameraStatus) : CameraState
    /** It couldn't be reached or said no. [reason] is for the rider. */
    data class Failed(val reason: String) : CameraState
}

/**
 * The one connection to the rider's action camera. A ride connects it for the ride. Opening the camera page
 * connects it for as long as the rider uses the app: it stays up when the page closes, and lets go a few minutes
 * after the app leaves the screen with no ride on, to come back when the app does. The bike's link is separate
 * and never waits on this.
 */
@SuppressLint("MissingPermission")   // callers hold BLUETOOTH_CONNECT, as for the bike
object ActionCamera {
    private const val TAG = "Camera"
    private const val CONNECT_TIMEOUT_MS = 20_000L
    private const val ALLOW_TIMEOUT_MS = 40_000L
    private const val GOPRO_KEEP_ALIVE_MS = 3_000L
    private const val SIGNAL_EVERY_MS = 2_000L
    /** How long the link outlasts the app leaving the screen, so a quick look at another app doesn't drop it. */
    private const val AWAY_LET_GO_MS = 5 * 60_000L
    private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    private val _state = MutableStateFlow<CameraState>(CameraState.Idle)
    val state: StateFlow<CameraState> = _state.asStateFlow()

    private val main = Handler(Looper.getMainLooper())
    private var session: Session? = null
    /** Recording asked for before the camera was ready: sent once it is. */
    private var pendingRecord: Boolean? = null
    /** The rider connected it from the camera page, so it stays while the app is in use. */
    private var kept = false
    /** Twistgrip is on the screen. A ride can run without it, from the bike's service. */
    private var visible = false
    private val away = Runnable { if (!needed()) close() }

    private fun needed() = CameraRide.riding || CameraRide.busy || (kept && visible)

    val ready: Boolean get() = _state.value is CameraState.Ready

    /** Every change and every report goes to the ride too, including one that says the same as the last: its waits are checked on them. */
    private fun say(state: CameraState) {
        _state.value = state
        CameraRide.onCamera(state)
    }

    /**
     * Connects to the paired camera, if it isn't already. Safe to call again. [keep] is for the rider's own
     * connect, from the camera page: the link then stays while the app is in use, not only while a ride needs it.
     */
    fun connect(context: Context, keep: Boolean = false) {
        CameraRide.init(context)
        main.post {
            if (keep) kept = true
            if (session != null) return@post
            val s = CameraSettings(context)
            val address = s.address ?: return@post
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                say(CameraState.Failed("Twistgrip needs Nearby devices to reach the camera"))
                return@post
            }
            val kind = s.kind ?: return@post
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return@post
            val device = runCatching { adapter.getRemoteDevice(address) }.getOrNull() ?: return@post
            if (kind == CameraKind.GOPRO && device.bondState != BluetoothDevice.BOND_BONDED) {
                say(CameraState.Failed("Pair the GoPro again"))
                return@post
            }
            session = Session(context.applicationContext, device, kind).also { it.open() }
        }
    }

    /** The rider let it go: cancel at the camera's prompt, or forget it. */
    fun disconnect() {
        main.post { kept = false; close() }
    }

    /** Nothing needs the link any more, a ride ended: let go unless the rider is still using it. */
    fun letGo() {
        main.post { if (!needed()) close() }
    }

    /** Twistgrip came onto the screen or left it. Called from the activity's onStart and onStop. */
    fun appVisible(context: Context, on: Boolean) {
        CameraRide.init(context)
        main.post {
            visible = on
            main.removeCallbacks(away)
            if (!on) main.postDelayed(away, AWAY_LET_GO_MS)
            else if (kept && session == null) connect(context)
        }
    }

    /** For flow tests, which have no camera to talk to: stands in for what a connected camera reports. */
    @androidx.annotation.VisibleForTesting
    internal fun showForTest(state: CameraState) {
        session?.close()
        session = null
        say(state)
    }

    /** For flow tests: what the camera was last told, true to record and false to stop. */
    @androidx.annotation.VisibleForTesting
    @Volatile internal var lastRecord: Boolean? = null

    private fun close() {
        main.removeCallbacks(away)
        pendingRecord = null
        session?.close()
        session = null
        say(CameraState.Idle)
    }

    /** Starts or stops recording, now if the camera is ready, else as soon as it is. */
    fun record(on: Boolean) {
        lastRecord = on
        main.post {
            val s = session
            if (s != null && _state.value is CameraState.Ready) s.record(on) else pendingRecord = on
        }
    }

    /** Drops a start or stop that is still waiting for the camera to connect. */
    fun forgetPending() {
        main.post { pendingRecord = null }
    }

    private fun lost(s: Session, reason: String) {
        if (session !== s) return
        s.close()
        session = null
        pendingRecord = null
        kept = false   // lost: the rider connects again from the page, or the next ride does
        say(CameraState.Failed(reason))
    }

    private fun readyNow(s: Session, status: CameraStatus) {
        if (session !== s) return
        val first = _state.value !is CameraState.Ready
        say(CameraState.Ready(status))
        if (first) pendingRecord?.let { pendingRecord = null; s.record(it) }
    }

    private class Session(val context: Context, val device: BluetoothDevice, val kind: CameraKind) {
        private var gatt: BluetoothGatt? = null
        private var closed = false
        private val ops = ArrayDeque<() -> Boolean>()
        private var busy = false
        private var status = CameraStatus(model = CameraSettings(context).name)
        private var signalMs = 0L

        // DJI
        private val djiReader = DjiProtocol.Reader()
        private var seq = Random.nextInt(1, 0x7FFF)
        private var verifyCode = 0
        // GoPro: one reader for each reply characteristic
        private val goReaders = mutableMapOf<UUID, GoProProtocol.Reader>()

        private val timeout = Runnable { lost(this, "Camera not found. Switch it on and keep it close.") }

        fun open() {
            say(CameraState.Connecting)
            BikeLog.i(TAG, "connect ${kind.name}")
            gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            main.postDelayed(timeout, CONNECT_TIMEOUT_MS)
        }

        fun close() {
            if (closed) return
            closed = true
            main.removeCallbacks(timeout)
            main.removeCallbacks(goKeepAlive)
            runCatching { gatt?.disconnect(); gatt?.close() }
            gatt = null
        }

        private fun char(service: UUID, c: UUID): BluetoothGattCharacteristic? = gatt?.getService(service)?.getCharacteristic(c)

        /** GATT takes one operation at a time: each waits for the last one's callback. */
        private fun queue(op: () -> Boolean) {
            ops.addLast(op)
            next()
        }

        private fun next() {
            if (busy || closed) return
            while (ops.isNotEmpty()) {
                val op = ops.removeFirst()
                if (op()) { busy = true; return }
            }
        }

        private fun done() { busy = false; next() }

        private fun subscribe(service: UUID, c: UUID) = queue {
            val g = gatt ?: return@queue false
            val ch = char(service, c) ?: return@queue false
            g.setCharacteristicNotification(ch, true)
            val d = ch.getDescriptor(CCCD) ?: return@queue false
            if (Build.VERSION.SDK_INT >= 33) {
                g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS
            } else @Suppress("DEPRECATION") run {
                d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                g.writeDescriptor(d)
            }
        }

        private fun write(service: UUID, c: UUID, bytes: ByteArray) = queue {
            val g = gatt ?: return@queue false
            val ch = char(service, c) ?: return@queue false
            if (Build.VERSION.SDK_INT >= 33) {
                g.writeCharacteristic(ch, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
            } else @Suppress("DEPRECATION") run {
                ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                ch.value = bytes
                g.writeCharacteristic(ch)
            }
        }

        /** Rides on the camera's own reports and keep-alives, and only while it waits to stop. */
        private fun readSignal() {
            val now = android.os.SystemClock.elapsedRealtime()
            if (!CameraRide.wantsSignal || now - signalMs < SIGNAL_EVERY_MS) return
            signalMs = now
            queue { gatt?.readRemoteRssi() == true }
        }

        private fun nextSeq(): Int { seq = (seq + 1) and 0xFFFF; return seq }

        private fun dji(cmd: Int, type: Int, payload: ByteArray, seqNo: Int = nextSeq()) =
            write(DjiProtocol.SERVICE, DjiProtocol.WRITE, DjiProtocol.frame(cmd, type, seqNo, payload))

        fun record(on: Boolean) {
            BikeLog.i(TAG, "record $on")
            when (kind) {
                CameraKind.DJI -> dji(DjiProtocol.RECORD, DjiProtocol.CMD_REPLY_WANTED, DjiProtocol.record(on))
                CameraKind.GOPRO -> write(GoProProtocol.SERVICE, GoProProtocol.COMMAND, GoProProtocol.shutter(on))
            }
        }

        private fun linked() {
            when (kind) {
                CameraKind.DJI -> {
                    subscribe(DjiProtocol.SERVICE, DjiProtocol.NOTIFY)
                    val settings = CameraSettings(context)
                    val firstTime = !settings.djiAllowed
                    verifyCode = Random.nextInt(1000, 10_000)
                    dji(
                        DjiProtocol.CONNECT, DjiProtocol.CMD_REPLY_NEEDED,
                        DjiProtocol.connectRequest(settings.djiRemoteId, settings.djiRemoteMac, if (firstTime) 1 else 0, verifyCode),
                    )
                    // The camera answers at once, then waits for the rider when it doesn't know this phone.
                    main.removeCallbacks(timeout)
                    main.postDelayed(timeout, ALLOW_TIMEOUT_MS)
                }
                CameraKind.GOPRO -> {
                    subscribe(GoProProtocol.SERVICE, GoProProtocol.COMMAND_REPLY)
                    subscribe(GoProProtocol.SERVICE, GoProProtocol.SETTING_REPLY)
                    subscribe(GoProProtocol.SERVICE, GoProProtocol.QUERY_REPLY)
                    // Register for updates on recording, battery and card space: the reply holds the values now.
                    write(
                        GoProProtocol.SERVICE, GoProProtocol.QUERY,
                        GoProProtocol.registerStatus(GoProProtocol.ST_ENCODING, GoProProtocol.ST_BATTERY_PCT, GoProProtocol.ST_SD_FREE_KB),
                    )
                    main.postDelayed(goKeepAlive, GOPRO_KEEP_ALIVE_MS)
                }
            }
        }

        private val goKeepAlive = object : Runnable {
            override fun run() {
                if (closed) return
                write(GoProProtocol.SERVICE, GoProProtocol.SETTING, GoProProtocol.keepAlive)
                readSignal()
                main.postDelayed(this, GOPRO_KEEP_ALIVE_MS)
            }
        }

        private fun onDji(f: DjiProtocol.Frame) {
            when (f.cmd) {
                DjiProtocol.CONNECT -> if (f.isReply) {
                    if (!DjiProtocol.ok(f.payload.copyOfRange(4.coerceAtMost(f.payload.size), f.payload.size))) {
                        lost(this, "The camera turned the connection down. Try pairing again.")
                    } else if (!CameraSettings(context).djiAllowed) {
                        say(CameraState.Allow(verifyCode))
                    }
                } else {
                    val req = DjiProtocol.cameraRequest(f.payload) ?: return
                    if (req.verifyMode != 2) return
                    if (!req.allowed) { lost(this, "The camera said no. Try again and tap allow on the camera."); return }
                    val settings = CameraSettings(context)
                    dji(DjiProtocol.CONNECT, DjiProtocol.REPLY, DjiProtocol.connectReply(settings.djiRemoteId), f.seq)
                    settings.djiAllowed = true
                    DjiProtocol.modelName(req.deviceId)?.let { settings.name = it; status = status.copy(model = it) }
                    main.removeCallbacks(timeout)
                    dji(DjiProtocol.STATUS_SUBSCRIBE, DjiProtocol.CMD_NO_REPLY, DjiProtocol.subscribeStatus())
                    readyNow(this, status)
                }
                DjiProtocol.STATUS_PUSH -> {
                    val st = DjiProtocol.status(f.payload) ?: return
                    status = status.copy(
                        recording = st.recording,
                        batteryPct = st.batteryPct,
                        freeMb = st.freeMb,
                        freeMinutes = st.freeRecordS / 60,
                        tooHot = st.heat >= 2,
                    )
                    if (_state.value is CameraState.Ready) say(CameraState.Ready(status))
                    readSignal()
                }
                DjiProtocol.RECORD -> if (f.isReply && !DjiProtocol.ok(f.payload)) BikeLog.w(TAG, "record refused")
            }
        }

        private fun onGoPro(c: UUID, msg: ByteArray) {
            val r = GoProProtocol.reply(msg) ?: return
            when (c) {
                GoProProtocol.QUERY_REPLY -> if (r.id == GoProProtocol.QUERY_REGISTER || r.id == GoProProtocol.PUSH_STATUS) {
                    val v = GoProProtocol.values(r.rest)
                    status = status.copy(
                        recording = v[GoProProtocol.ST_ENCODING]?.let { it != 0L } ?: status.recording,
                        batteryPct = v[GoProProtocol.ST_BATTERY_PCT]?.toInt()?.takeIf { it in 0..100 } ?: status.batteryPct,
                        freeMb = v[GoProProtocol.ST_SD_FREE_KB]?.let { it / 1024 } ?: status.freeMb,
                    )
                    main.removeCallbacks(timeout)
                    readyNow(this, status)
                }
                GoProProtocol.COMMAND_REPLY -> if (!r.ok) BikeLog.w(TAG, "GoPro command ${r.id} result ${r.result}")
            }
        }

        private val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                main.post {
                    if (closed) return@post
                    if (newState == BluetoothProfile.STATE_CONNECTED) {
                        g.discoverServices()
                    } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        BikeLog.i(TAG, "disconnected status=$status")
                        lost(this@Session, "Camera disconnected")
                    }
                }
            }

            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                main.post {
                    if (closed) return@post
                    val service = if (kind == CameraKind.DJI) DjiProtocol.SERVICE else GoProProtocol.SERVICE
                    if (status != BluetoothGatt.GATT_SUCCESS || g.getService(service) == null) {
                        lost(this@Session, "That doesn't look like a ${kind.label} camera")
                        return@post
                    }
                    // A bigger MTU keeps DJI status pushes in one notification; the readers cope either way.
                    if (!g.requestMtu(247)) linked()
                }
            }

            override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
                main.post { if (!closed) linked() }
            }

            override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
                main.post { done() }
            }

            override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
                main.post {
                    if (status != BluetoothGatt.GATT_SUCCESS) BikeLog.w(TAG, "write ${c.uuid} status=$status")
                    done()
                }
            }

            override fun onReadRemoteRssi(g: BluetoothGatt, rssi: Int, status: Int) {
                main.post {
                    done()
                    if (!closed && status == BluetoothGatt.GATT_SUCCESS) CameraRide.onSignal(rssi)
                }
            }

            @Deprecated("Android 12 path")
            override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
                @Suppress("DEPRECATION")
                if (Build.VERSION.SDK_INT < 33) changed(c.uuid, c.value?.copyOf() ?: return)
            }

            override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
                changed(c.uuid, value)
            }
        }

        private fun changed(c: UUID, value: ByteArray) {
            main.post {
                if (closed) return@post
                when (kind) {
                    CameraKind.DJI -> djiReader.add(value).forEach(::onDji)
                    CameraKind.GOPRO -> goReaders.getOrPut(c) { GoProProtocol.Reader() }.add(value)?.let { onGoPro(c, it) }
                }
            }
        }
    }
}
