package com.arunprakashg.pitwall.backup

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.ParcelFileDescriptor
import android.util.Log
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.sync.RideBlob
import kotlinx.coroutines.runBlocking
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File

/**
 * Android's own backup (Google Drive, and phone-to-phone transfer). Just before each backup the agent writes a
 * snapshot; `res/xml/data_extraction_rules.xml` then sends only that and the settings files.
 */
class DeviceBackupAgent : BackupAgent() {
    override fun onBackup(oldState: ParcelFileDescriptor?, data: BackupDataOutput?, newState: ParcelFileDescriptor?) = Unit
    override fun onRestore(data: BackupDataInput?, appVersionCode: Int, newState: ParcelFileDescriptor?) = Unit

    override fun onFullBackup(data: FullBackupDataOutput) {
        // A failed snapshot must not stop the settings from being backed up.
        runCatching { DeviceBackup.writeSnapshot(this, data.quota) }.onFailure { Log.w(TAG, "snapshot failed", it) }
        super.onFullBackup(data)
    }

    override fun onRestoreFinished() {
        runCatching { DeviceBackup.restored(this) }.onFailure { Log.w(TAG, "restore failed", it) }
    }

    private companion object { const val TAG = "DeviceBackup" }
}

/**
 * What goes into Android's backup, which stops at 25 MB per app. The database is about 360 KB per hour of
 * riding, nearly all of it once-a-second samples, so the snapshot holds the database without them and each
 * ride's samples as a [RideBlob], about 9 KB an hour. If even that would pass the limit, the oldest rides keep
 * their totals but lose their readings. Raw frame logs are left out.
 */
object DeviceBackup {
    private const val DB = "pitwall.db"
    private const val DIR = "snapshot"
    private const val SAMPLES = "samples.bin"
    /** Room for the settings files and the backup's own overhead. */
    private const val HEADROOM = 1L shl 20
    private const val PAIRING_PREFS = "rtr310"

    private fun dir(context: Context) = File(context.filesDir, DIR)
    /** Set by a restore, cleared once the samples are back. Outside the backup, so it never travels. */
    private fun pending(context: Context) = File(context.noBackupFilesDir, "restore_pending")

    fun writeSnapshot(context: Context, quota: Long) {
        val app = context.applicationContext
        val tmp = File(app.filesDir, "$DIR.tmp").apply { deleteRecursively(); mkdirs() }
        val db = PitwallDb.get(app)
        val copy = File(tmp, DB)
        db.openHelper.writableDatabase.execSQL("VACUUM INTO ?", arrayOf(copy.path))
        val rideIds = ArrayList<Long>()
        SQLiteDatabase.openDatabase(copy.path, null, SQLiteDatabase.OPEN_READWRITE).use { s ->
            // Only finished rides; their readings travel separately, and frame logs not at all.
            s.execSQL("DELETE FROM ride WHERE endMs IS NULL")
            s.execSQL("DELETE FROM sample")
            s.execSQL("DELETE FROM live_trail")
            s.execSQL("DELETE FROM live_session")
            s.execSQL("UPDATE ride SET framesFile = NULL")
            s.rawQuery("SELECT id FROM ride ORDER BY startMs DESC", null).use { c -> while (c.moveToNext()) rideIds += c.getLong(0) }
        }
        SQLiteDatabase.openDatabase(copy.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.execSQL("VACUUM") }
        val budget = (if (quota > 0) quota else 25L shl 20) - HEADROOM - copy.length()
        var used = 0L
        var kept = 0
        DataOutputStream(File(tmp, SAMPLES).outputStream().buffered()).use { out ->
            for (id in rideIds) {
                val samples = runBlocking { db.rides().samples(id) }
                if (samples.isEmpty()) continue
                val blob = RideBlob.encode(samples)
                if (used + blob.size + 12 > budget) break   // newest first, so the oldest go without
                out.writeLong(id); out.writeInt(blob.size); out.write(blob)
                used += blob.size + 12
                kept++
            }
        }
        File(tmp, "$DB-journal").delete()
        val size = copy.length() + used
        val dst = dir(app)
        dst.deleteRecursively()
        check(tmp.renameTo(dst)) { "could not place the snapshot" }
        Log.i("DeviceBackup", "snapshot: ${rideIds.size} rides, readings for $kept, $size bytes of $quota")
    }

    /** Runs in the backup agent before the app starts: put the database in place and unpair the bike. */
    fun restored(context: Context) {
        val app = context.applicationContext
        val snap = File(dir(app), DB)
        if (!snap.exists()) return
        val target = app.getDatabasePath(DB)
        target.parentFile?.mkdirs()
        for (suffix in listOf("", "-wal", "-shm", "-journal")) File(target.path + suffix).delete()
        snap.copyTo(target, overwrite = true)
        // Bikes keep their rides and addresses, but none is paired with this phone until the rider pairs it here.
        runCatching { SQLiteDatabase.openDatabase(target.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.execSQL("UPDATE bike SET paired = 0") } }
        pending(app).createNewFile()
        // The bike's pairing belongs to the old phone; the new one pairs again. Model and settings stay.
        val p = app.getSharedPreferences(PAIRING_PREFS, Context.MODE_PRIVATE)
        val gone = p.all.keys.filter { it.substringBefore(':') in setOf("bike_address", "paired_addresses", "link_start_ms", "link_end_ms") }
        p.edit().apply { gone.forEach { remove(it) } }.commit()
    }

    /** At app start, after a restore: put each ride's readings back. Safe to call every launch. */
    suspend fun finishRestore(context: Context) {
        val app = context.applicationContext
        val flag = pending(app)
        if (!flag.exists()) return
        val file = File(dir(app), SAMPLES)
        val dao = PitwallDb.get(app).rides()
        var rides = 0
        if (file.exists()) DataInputStream(file.inputStream().buffered()).use { inp ->
            while (true) {
                val id = try { inp.readLong() } catch (_: EOFException) { break }
                val blob = ByteArray(inp.readInt()).also { inp.readFully(it) }
                if (dao.get(id) == null || dao.samples(id).isNotEmpty()) continue
                dao.insertSamples(RideBlob.decode(id, blob))
                rides++
            }
        }
        flag.delete()
        Log.i("DeviceBackup", "restored readings for $rides rides")
    }
}
