package com.arunprakashg.pitwall.surfaces

import android.content.Context
import android.os.SystemClock
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.protocol.WearLink
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Phone side of the watch link. Messages go only to watches that are connected right now, looked up
 * at most once a minute; parked state is a data item the watch reads whenever it likes. Without
 * Play services or a watch, every call is a no-op.
 */
object WearBridge {
    private const val TAG = "WearBridge"
    private const val NODES_MS = 60_000L
    private const val CALL_MS = 5_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var nodes: List<String> = emptyList()
    @Volatile private var nodesAtMs = 0L
    @Volatile private var available: Boolean? = null

    fun ride(context: Context, r: WearLink.Ride) = send(context, WearLink.PATH_RIDE, WearLink.encode(r))
    fun rideEnded(context: Context) = send(context, WearLink.PATH_RIDE_END, ByteArray(0))
    fun alert(context: Context, kind: String) = send(context, WearLink.PATH_ALERT, kind.toByteArray())

    fun parked(context: Context, p: WearLink.Parked) {
        val app = context.applicationContext
        if (!playServices(app)) return
        scope.launch {
            runCatching {
                withTimeoutOrNull(CALL_MS) {
                    Wearable.getDataClient(app).putDataItem(PutDataRequest.create(WearLink.PATH_PARKED).setData(WearLink.encode(p)).setUrgent()).await()
                }
            }.onFailure { BikeLog.w(TAG, "parked: $it") }
        }
    }

    private fun send(context: Context, path: String, data: ByteArray) {
        val app = context.applicationContext
        if (!playServices(app)) return
        scope.launch {
            for (node in nodes(app)) {
                runCatching { withTimeoutOrNull(CALL_MS) { Wearable.getMessageClient(app).sendMessage(node, path, data).await() } }
            }
        }
    }

    /** Whether a watch is connected to this phone now. One lookup, for the Integrations page; false without Play services. */
    suspend fun linked(context: Context): Boolean {
        val app = context.applicationContext
        return playServices(app) && nodes(app).isNotEmpty()
    }

    private suspend fun nodes(app: Context): List<String> {
        val now = SystemClock.elapsedRealtime()
        if (nodesAtMs != 0L && now - nodesAtMs < NODES_MS) return nodes
        nodesAtMs = now
        nodes = runCatching {
            withTimeoutOrNull(CALL_MS) { Wearable.getNodeClient(app).connectedNodes.await().map { it.id } }
        }.getOrNull() ?: emptyList()
        return nodes
    }

    private fun playServices(app: Context): Boolean = available ?: runCatching {
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(app) == ConnectionResult.SUCCESS
    }.getOrDefault(false).also { available = it }
}
