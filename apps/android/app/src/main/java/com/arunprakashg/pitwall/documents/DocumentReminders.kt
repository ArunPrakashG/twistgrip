package com.arunprakashg.pitwall.documents

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.arunprakashg.pitwall.R
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.bikes.Bike
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.surfaces.DeepLink
import com.arunprakashg.pitwall.ui.common.Access
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Says when a document is about to run out: once on the day the rider picked and once on the last day, at ten in the
 * morning, and then nothing more. One alarm is set, for the next of them; nothing runs in between.
 */
object DocumentReminders {
    private const val TAG = "DocumentReminders"
    private const val CHANNEL = "documents"
    private const val NOTICE = 71
    private val AT: LocalTime = LocalTime.of(10, 0)
    internal const val ACTION_DUE = "com.arunprakashg.pitwall.DOCUMENT_DUE"
    internal const val ACTION_AGAIN = "com.arunprakashg.pitwall.DOCUMENT_AGAIN"
    internal const val EXTRA_ID = "document"

    /** The time now; a flow test moves it. */
    internal var clock: () -> Long = System::currentTimeMillis

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun now(): Long = clock()
    fun today(): LocalDate = Instant.ofEpochMilli(now()).atZone(ZoneId.systemDefault()).toLocalDate()

    private fun LocalDate.atTen(): Long = atTime(AT).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun days(d: BikeDocument): List<LocalDate> {
        val until = d.until ?: return emptyList()
        if (d.remindDays == 0) return emptyList()
        return listOfNotNull(until.minusDays(d.remindDays.toLong()), until, d.againOn).distinct().sorted()
    }

    /** The next day a reminder shows, or null when there is none to come. */
    fun nextDay(d: BikeDocument): LocalDate? = days(d).firstOrNull { it.atTen() > now() }

    /** From anywhere: shows what is due and sets the alarm for what comes next, [then] says it is done. */
    fun check(context: Context, then: () -> Unit = {}) {
        scope.launch { try { run(context.applicationContext) } finally { then() } }
    }

    private val turn = Mutex()
    internal suspend fun run(context: Context) = turn.withLock {
        val docs = Documents.load(context)
        if (docs.isEmpty()) return@withLock alarm(context, null)
        val bikes = PitwallDb.get(context).bikes().list().associateBy { it.id }
        // A forgotten bike's documents are out of sight, and so are their reminders. The licence always counts.
        val seen = docs.filter { d -> d.bikeId == null || bikes[d.bikeId]?.let { it.paired || it.address == null } == true }
        val now = now()
        // One that can't show yet isn't used up: it shows once notifications are allowed.
        if (Access.Notifications.allowed(context)) {
            for (d in seen) if (days(d).any { it.atTen() in (d.toldMs + 1)..now }) {
                show(context, d, bikes[d.bikeId])
                Documents.edit(context, d.id) { it.copy(toldMs = now, againOn = it.againOn?.takeIf { day -> day.atTen() > now }) }
            }
        }
        alarm(context, seen.mapNotNull { d -> nextDay(d)?.atTen() }.minOrNull())
    }

    /** "Remind me in a week", from the notification. */
    internal suspend fun again(context: Context, id: String) {
        notices(context).cancel(id, NOTICE)
        Documents.edit(context, id) { it.copy(againOn = today().plusWeeks(1), toldMs = now()) }
        run(context)
    }

    /** The document was added, renewed or deleted: what its notification says may no longer be so. */
    fun changed(context: Context, id: String) {
        notices(context).cancel(id, NOTICE)
        check(context)
    }

    private fun notices(context: Context) = context.getSystemService(NotificationManager::class.java)

    private fun show(context: Context, d: BikeDocument, bike: Bike?) {
        val until = d.until ?: return
        val left = d.daysLeft(today()) ?: return
        val whose = bike?.let { if (it.name == Bikes.defaultName(it.modelId)) "Your ${Models.byId(it.modelId).shortName}." else "${it.name}." }
        val text = listOfNotNull(whose, if (left > 0) "Valid until ${date(until)}." else null).joinToString(" ")
        val nm = notices(context)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Documents running out", NotificationManager.IMPORTANCE_DEFAULT))
        val open = DeepLink.pending(context, DeepLink.document(d.id))
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_pitwall)
            .setContentTitle("${d.title} ${runsOut(d, today())!!.replaceFirstChar { it.lowercase() }}")
            .setContentText(text.ifEmpty { null })
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(0, "Open", open)
            // Within the last week the next reminder is the last day's anyway.
            .apply { if (left > 7) addAction(0, "Remind me in a week", broadcast(context, ACTION_AGAIN, d.id)) }
            .build()
        runCatching { nm.notify(d.id, NOTICE, n) }.onFailure { BikeLog.w(TAG, "notice: $it") }
    }

    private fun alarm(context: Context, atMs: Long?) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val due = broadcast(context, ACTION_DUE, null)
        // A few minutes either way don't matter here, so it needs no exact-alarm permission.
        if (atMs == null) am.cancel(due) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, due)
    }

    private fun broadcast(context: Context, what: String, id: String?): PendingIntent = PendingIntent.getBroadcast(
        context, (what + id).hashCode(), Intent(context, DocumentReminderReceiver::class.java).setAction(what).putExtra(EXTRA_ID, id), PendingIntent.FLAG_IMMUTABLE,
    )

    /** "14 Jan 2027". */
    fun date(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK))

    /** "18 Dec", with the year only when it isn't this one. */
    fun shortDate(d: LocalDate, today: LocalDate): String = if (d.year == today.year) d.format(DateTimeFormatter.ofPattern("d MMM", Locale.UK)) else date(d)

    /** "Runs out in 23 days", "Ran out on 18 Dec"; null for a document with no date. */
    fun runsOut(d: BikeDocument, today: LocalDate): String? {
        val left = d.daysLeft(today) ?: return null
        return when {
            left < 0 -> "Ran out on ${shortDate(d.until!!, today)}"
            left == 0L -> "Runs out today"
            left == 1L -> "Runs out tomorrow"
            else -> "Runs out in $left days"
        }
    }
}

/** The reminder's alarm, and its "Remind me in a week" button. */
class DocumentReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val done = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    DocumentReminders.ACTION_DUE -> DocumentReminders.run(app)
                    DocumentReminders.ACTION_AGAIN -> intent.getStringExtra(DocumentReminders.EXTRA_ID)?.let { DocumentReminders.again(app, it) }
                }
            } finally {
                done?.finish()
            }
        }
    }
}
