package com.arunprakashg.pitwall.account

import android.content.Context
import com.arunprakashg.pitwall.BuildConfig
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.Settings
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The rider's group account, if they made one. There is no sign-in: the server knows the account by a random
 * secret that only this phone holds. The secret, id and name are in [KEYS], which Android's backup carries to a
 * new phone; the session token is in [SESSION], which it doesn't, because the server replaces tokens.
 */
class Account(context: Context) {
    private val keys = context.applicationContext.getSharedPreferences(KEYS, Context.MODE_PRIVATE)
    private val session = context.applicationContext.getSharedPreferences(SESSION, Context.MODE_PRIVATE)

    var secret: String?
        get() = keys.getString("secret", null)
        set(v) = keys.edit().putString("secret", v).apply()
    var userId: String?
        get() = keys.getString("user_id", null)
        set(v) = keys.edit().putString("user_id", v).apply()
    var displayName: String?
        get() = keys.getString("display_name", null)
        set(v) = keys.edit().putString("display_name", v).apply()
    var token: String?
        get() = session.getString("token", null)
        set(v) = session.edit().putString("token", v).apply()

    val exists: Boolean get() = secret != null

    /** Before device accounts the app signed in with Google and kept everything in [SESSION]. */
    internal val legacyToken: String? get() = session.getString("token", null)?.takeIf { secret == null }
    internal val legacyUserId: String? get() = session.getString("user_id", null)
    internal val legacyName: String? get() = session.getString("display_name", null)

    fun forget() {
        keys.edit().clear().apply()
        session.edit().clear().apply()
    }

    companion object {
        const val KEYS = "group_account"
        const val SESSION = "account"
    }
}

object Accounts {
    private const val TAG = "Accounts"
    private val moving = Mutex()

    /** Where the API is. Tests point it at a local server. */
    @Volatile internal var base: String = BuildConfig.API_BASE

    fun api(context: Context): Api {
        val app = context.applicationContext
        return Api(base, { Account(app).token }) { renew(app) }
    }

    /** Makes the account, with the name other riders will see. Throws [ApiError] or an I/O error. */
    suspend fun create(context: Context, name: String) {
        val reply = Api(base, { null }).createDevice(name.trim())
        val user = reply.getJSONObject("user")
        Account(context).apply {
            secret = reply.getString("secret")
            userId = user.getString("id")
            displayName = user.getString("display_name")
            token = reply.getString("token")
        }
        Settings(context).riderNamePending = false
        RiderName.fromServer(context, Account(context).displayName)
        GroupSync.kick(context)
    }

    suspend fun rename(context: Context, name: String) {
        val user = api(context).setDisplayName(name.trim())
        Account(context).displayName = user.getString("display_name")
    }

    /** Deletes the account, its groups' copies of this rider's rides, and its secret. Rides on this phone stay. */
    suspend fun delete(context: Context) {
        api(context).deleteAccount()
        GroupSync.cancel(context)
        Account(context).forget()
    }

    /** A new session from the secret. False when there's no account, or the server no longer has it. */
    internal suspend fun renew(context: Context): Boolean {
        val account = Account(context)
        val secret = account.secret ?: return false
        return try {
            val reply = Api(base, { null }).deviceSession(secret)
            account.token = reply.getString("token")
            account.displayName = reply.getJSONObject("user").getString("display_name")
            RiderName.fromServer(context, account.displayName)
            true
        } catch (e: ApiError) {
            // The account was deleted, from this phone or another one restored from the same backup.
            if (e.status == 401) account.forget()
            false
        }
    }

    /**
     * A rider who signed in with Google before keeps their account and groups: the old session asks for a
     * device secret once. Safe to call on every start; does nothing unless there's an old session.
     */
    suspend fun migrate(context: Context): Unit = moving.withLock {
        val account = Account(context)
        val token = account.legacyToken ?: return
        try {
            val secret = Api(base, { token }).attachDevice()
            val id = account.legacyUserId
            val name = account.legacyName
            account.secret = secret
            account.userId = id
            account.displayName = name
            account.token = token
            RiderName.mergeOnce(context)
        } catch (e: ApiError) {
            // The old session had lapsed: there's no way back to that account without Google, so start clean.
            if (e.status == 401) account.forget()
            BikeLog.w(TAG, "moving the account failed: ${e.message}")
        }
    }
}
