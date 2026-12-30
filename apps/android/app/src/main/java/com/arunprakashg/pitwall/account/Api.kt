package com.arunprakashg.pitwall.account

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** The server said no for a reason that retrying won't change. [code] is the API's stable error code. */
class ApiError(val status: Int, val code: String) : Exception("$status $code")

/**
 * The Twistgrip API; see `services/api/openapi.yaml`. Every call runs off the main thread. When the server
 * refuses the session, [renew] gets a new one and the call is tried once more.
 */
class Api(private val base: String, private val token: () -> String?, private val renew: (suspend () -> Boolean)? = null) {
    private val json = "application/json".toMediaType()
    private val bytes = "application/octet-stream".toMediaType()

    private suspend fun send(method: String, path: String, body: RequestBody?): ByteArray = try {
        sendOnce(method, path, body)
    } catch (e: ApiError) {
        if (e.status != 401 || renew?.invoke() != true) throw e
        sendOnce(method, path, body)
    }

    private suspend fun sendOnce(method: String, path: String, body: RequestBody?): ByteArray = withContext(Dispatchers.IO) {
        val b = Request.Builder().url(base + path).method(method, body)
        token()?.let { b.header("Authorization", "Bearer $it") }
        client.newCall(b.build()).execute().use { r ->
            val data = r.body.bytes()
            if (!r.isSuccessful) {
                val code = runCatching { JSONObject(String(data)).getString("error") }.getOrDefault("http_${r.code}")
                throw ApiError(r.code, code)
            }
            data
        }
    }

    private suspend fun call(method: String, path: String, body: JSONObject? = null): JSONObject {
        val sent = body?.toString()?.toRequestBody(json) ?: if (method == "GET" || method == "DELETE") null else ByteArray(0).toRequestBody(json)
        val data = send(method, path, sent)
        return if (data.isEmpty()) JSONObject() else JSONObject(String(data))
    }



    suspend fun createDevice(displayName: String): JSONObject = call("POST", "/auth/device", JSONObject().put("display_name", displayName))
    suspend fun deviceSession(secret: String): JSONObject = call("POST", "/auth/device/session", JSONObject().put("secret", secret))
    suspend fun attachDevice(): String = call("POST", "/auth/device/attach").getString("secret")
    suspend fun me(): JSONObject = call("GET", "/me")
    suspend fun setDisplayName(name: String): JSONObject = call("PATCH", "/me", JSONObject().put("display_name", name))
    suspend fun deleteAccount() { call("DELETE", "/me") }

    suspend fun putRide(uuid: String, ride: JSONObject) { call("PUT", "/rides/$uuid", ride) }
    suspend fun putSamples(uuid: String, rev: Long, blob: ByteArray) { send("PUT", "/rides/$uuid/samples?rev=$rev", blob.toRequestBody(bytes)) }
    suspend fun deleteRide(uuid: String) { call("DELETE", "/rides/$uuid") }

    suspend fun groups(): JSONObject = call("GET", "/groups")
    suspend fun createGroup(title: String, description: String): JSONObject = call("POST", "/groups", JSONObject().put("title", title).put("description", description))
    suspend fun group(id: String): JSONObject = call("GET", "/groups/$id")
    suspend fun editGroup(id: String, title: String, description: String): JSONObject = call("PATCH", "/groups/$id", JSONObject().put("title", title).put("description", description))
    suspend fun deleteGroup(id: String) { call("DELETE", "/groups/$id") }
    suspend fun leaveGroup(id: String) { call("POST", "/groups/$id/leave") }
    suspend fun removeMember(id: String, user: String) { call("DELETE", "/groups/$id/members/$user") }
    suspend fun setRole(id: String, user: String, role: String) { call("PUT", "/groups/$id/members/$user", JSONObject().put("role", role)) }
    suspend fun putAvatar(id: String, image: ByteArray) { send("PUT", "/groups/$id/avatar", image.toRequestBody(bytes)) }
    suspend fun avatar(id: String): ByteArray = send("GET", "/groups/$id/avatar", null)
    suspend fun newLink(id: String): JSONObject = call("POST", "/groups/$id/link")
    suspend fun newCode(id: String): JSONObject = call("POST", "/groups/$id/code")
    suspend fun revokeLinks(id: String) { call("DELETE", "/groups/$id/link") }
    suspend fun previewLink(token: String): JSONObject = call("GET", "/join/$token")
    suspend fun joinLink(token: String): JSONObject = call("POST", "/join/$token")
    suspend fun leaderboard(id: String): JSONObject = call("GET", "/groups/$id/leaderboard")
    suspend fun groupRides(id: String): JSONObject = call("GET", "/groups/$id/rides")
    suspend fun route(id: String, session: String, user: String, ride: String): JSONObject = call("GET", "/groups/$id/rides/$session/$user/$ride/route")
    suspend fun removeRide(id: String, session: String) { call("DELETE", "/groups/$id/rides/$session") }
    suspend fun report(group: String?, user: String?, reason: String) { call("POST", "/reports", JSONObject().put("group", group ?: JSONObject.NULL).put("user", user ?: JSONObject.NULL).put("reason", reason)) }
    suspend fun block(user: String) { call("PUT", "/blocks/$user") }
    suspend fun unblock(user: String) { call("DELETE", "/blocks/$user") }
    suspend fun blocks(): JSONObject = call("GET", "/blocks")
    suspend fun startSession(group: String): JSONObject = call("POST", "/groups/$group/sessions")
    suspend fun session(id: String): JSONObject = call("GET", "/sessions/$id")
    suspend fun setSessionRole(id: String, field: String, user: String?) { call("PATCH", "/sessions/$id", JSONObject().put(field, user ?: JSONObject.NULL)) }
    suspend fun joinSession(id: String): JSONObject = call("POST", "/sessions/$id/join")
    suspend fun leaveSession(id: String) { call("POST", "/sessions/$id/leave") }
    suspend fun endSession(id: String) { call("POST", "/sessions/$id/end") }


    private companion object {
        val client: OkHttpClient by lazy {
            OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()
        }
    }
}
