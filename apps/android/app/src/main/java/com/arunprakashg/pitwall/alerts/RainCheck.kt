package com.arunprakashg.pitwall.alerts

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import com.arunprakashg.pitwall.R
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.surfaces.DeepLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Says at switch-on when rain is likely in the next few hours. Off until the rider turns it on, because it sends
 * something: the end of the last ride, rounded to about 10 km, goes to Open-Meteo and the forecast comes back. No
 * name, account or bike goes with it, and the location is never read for it. At most one question an hour.
 */
object RainCheck {
    private const val TAG = "RainCheck"
    private const val CHANNEL = "rain"
    private const val NOTICE = 72

    /** From this chance on, in percent, rain counts as likely. */
    const val LIKELY = 50
    private const val HOURS = 6
    private const val HOUR_MS = 3_600_000L

    /** The hour from [startMs]; [pct] is null when the service gave no chance for it. */
    data class Hour(val startMs: Long, val pct: Int?)

    data class Forecast(val atMs: Long, val hours: List<Hour>) {
        /** The first hour rain is likely in, or null. */
        val rain: Hour? get() = hours.firstOrNull { (it.pct ?: 0) >= LIKELY }
        fun fresh(nowMs: Long) = nowMs - atMs in 0 until HOUR_MS
    }

    /** Why the latest check brought nothing. */
    enum class Miss { NoInternet, NoAnswer, NoArea }

    /** [forecast] is the last one that came; [miss] is set when a check at [missMs], after it, brought none. */
    data class Last(val forecast: Forecast? = null, val miss: Miss? = null, val missMs: Long = 0)

    private var seen by mutableStateOf<Last?>(null)

    /** The time now and the service's address; a flow test changes them. */
    internal var clock: () -> Long = System::currentTimeMillis
    internal const val SERVICE = "https://api.open-meteo.com"
    internal var service = SERVICE

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var asking: Job? = null
    private val client by lazy { OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).connectTimeout(10, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).build() }

    // Not in the phone's backup: a forecast is worth nothing on another phone.
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("rain", Context.MODE_PRIVATE)

    fun last(context: Context): Last = seen ?: read(context).also { seen = it }

    /** The forecast to show: rain is likely in it, and it is less than an hour old. */
    fun headsUp(context: Context, nowMs: Long = clock()): Forecast? =
        last(context).takeIf { it.miss == null }?.forecast?.takeIf { it.fresh(nowMs) && it.rain != null }

    /** "Rain likely from 5 PM". */
    fun title(f: Forecast): String = f.rain!!.let { if (it.startMs <= f.atMs) "Rain likely now" else "Rain likely from ${hour(it.startMs)}" }

    /** "70% · around where your last ride ended". */
    fun where(f: Forecast): String = "${f.rain!!.pct}% · around where your last ride ended"

    fun hour(ms: Long): String = Calendar.getInstance().apply { timeInMillis = ms }.let { Clock.minuteOfDay(it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE)) }

    fun set(context: Context, on: Boolean) {
        Settings(context).rainCheck = on
        if (!on) forget(context)
    }

    internal fun forget(context: Context) {
        asking?.cancel()
        prefs(context).edit().clear().commit()
        seen = Last()
        context.getSystemService(NotificationManager::class.java).cancel(NOTICE)
    }

    /** The rider's own bike was switched on. */
    fun onSwitchOn(context: Context) {
        val app = context.applicationContext
        if (!Settings(app).rainCheck || asking?.isActive == true) return
        if (clock() - prefs(app).getLong("asked", 0) in 0 until HOUR_MS) return
        asking = scope.launch { check(app) }
    }

    private suspend fun check(context: Context) {
        val now = clock()
        val rides = PitwallDb.get(context).rides()
        val end = rides.lastOwn(Bikes.current(context))?.let { rides.lastFix(it.id) }
        val lat = end?.lat; val lon = end?.lon
        if (lat == null || lon == null) return missed(context, Miss.NoArea, now)
        // Noted before asking, so a crash or a flat battery can't turn into asking again and again.
        prefs(context).edit().putLong("asked", now).commit()
        val url = "$service/v1/forecast?latitude=${rough(lat)}&longitude=${rough(lon)}" +
            "&hourly=precipitation_probability&forecast_hours=${HOURS + 1}&timeformat=unixtime&timezone=auto"
        try {
            val hours = client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) { BikeLog.w(TAG, "answer ${r.code}"); null } else hours(r.body.string(), now)
            }
            if (hours == null) return missed(context, Miss.NoAnswer, now)
            keep(context, Last(Forecast(now, hours)))
        } catch (e: Exception) {
            // These never reached the service, so the next switch-on may ask.
            val offline = e is UnknownHostException || e is ConnectException || e is NoRouteToHostException
            if (offline) prefs(context).edit().remove("asked").commit()
            BikeLog.w(TAG, "no forecast: ${e.javaClass.simpleName}")
            missed(context, if (offline) Miss.NoInternet else Miss.NoAnswer, now)
        }
    }

    /** To 0.1 of a degree, about 10 km. */
    private fun rough(deg: Double) = String.format(Locale.US, "%.1f", deg)

    /** The six hours from [nowMs], or null when the answer can't be read. Each value is for the hour before its time. */
    private fun hours(body: String, nowMs: Long): List<Hour>? = runCatching {
        val hourly = JSONObject(body).getJSONObject("hourly")
        val times = hourly.getJSONArray("time")
        val chances = hourly.getJSONArray("precipitation_probability")
        (0 until times.length())
            .map { i -> Hour(times.getLong(i) * 1000 - HOUR_MS, if (chances.isNull(i)) null else chances.getInt(i).coerceIn(0, 100)) }
            .filter { it.startMs + HOUR_MS > nowMs }
            .take(HOURS)
            .takeIf { hours -> hours.any { it.pct != null } }
    }.getOrNull()

    private fun missed(context: Context, why: Miss, nowMs: Long) = keep(context, last(context).copy(miss = why, missMs = nowMs))

    /** Turned off while the answer was on its way: it is dropped. */
    private fun keep(context: Context, l: Last) {
        if (!Settings(context).rainCheck) return
        prefs(context).edit().apply {
            l.forecast?.let { f ->
                putLong("got", f.atMs)
                putString("hours", f.hours.joinToString(",") { "${it.startMs}:${it.pct ?: ""}" })
            }
            putString("miss", l.miss?.name).putLong("miss_at", l.missMs)
        }.commit()
        seen = l
        if (l.miss == null && l.forecast?.rain != null) notify(context, l.forecast)
    }

    private fun read(context: Context): Last {
        val p = prefs(context)
        val forecast = p.getString("hours", null)?.let { text ->
            Forecast(p.getLong("got", 0), text.split(",").mapNotNull { h -> h.split(":").let { (at, pct) -> at.toLongOrNull()?.let { Hour(it, pct.toIntOrNull()) } } })
        }
        return Last(forecast, Miss.entries.firstOrNull { it.name == p.getString("miss", null) }, p.getLong("miss_at", 0))
    }

    private fun notify(context: Context, f: Forecast) {
        Clock.load(context)   // may run before the app's screen has
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Rain check", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_pitwall)
            .setContentTitle(title(f))
            .setContentText(where(f))
            .setSilent(true)
            .setContentIntent(DeepLink.pending(context, DeepLink.GARAGE))
            .setAutoCancel(true)
            .setTimeoutAfter(HOUR_MS)   // gone when the forecast is too old to go by
            .build()
        runCatching { nm.notify(NOTICE, n) }.onFailure { BikeLog.w(TAG, "notice: $it") }
    }
}
