package com.arunprakashg.pitwall.documents

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.AtomicFile
import androidx.core.graphics.createBitmap
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.bikes.Bike
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.math.roundToInt

/** What a document is. One that [needsDate] is only worth keeping with the day it runs out. */
enum class DocKind(val label: String, val needsDate: Boolean) {
    Insurance("Insurance", true),
    Puc("PUC", true),
    Rc("RC", false),
    /** The rider's own, so it shows under every bike. */
    Licence("Driving licence", true),
    Other("Something else", false),
}

/** One document under a bike's profile: a copy of it, the day it runs out, or both. */
data class BikeDocument(
    val id: String = UUID.randomUUID().toString(),
    val kind: DocKind,
    /** What the rider calls it; only for [DocKind.Other]. */
    val name: String? = null,
    /** Which bike it belongs to; null for the rider's licence. */
    val bikeId: Long?,
    /** The copy's file name in this document's own folder. */
    val file: String? = null,
    /** When this copy was kept: a renewed one can have the same file name. */
    val copiedMs: Long = 0,
    val until: LocalDate? = null,
    /** How many days before [until] to remind the rider; 0 for no reminder. */
    val remindDays: Int = REMIND_DAYS.first(),
    /** Reminders up to this moment have been shown, or were already past when the date was set. */
    val toldMs: Long = 0,
    /** The day the rider asked to be reminded again. */
    val againOn: LocalDate? = null,
) {
    val title: String get() = if (kind == DocKind.Other) name?.takeIf { it.isNotBlank() } ?: "Other document" else kind.label

    /** Days left; 0 on the last day and negative after it. */
    fun daysLeft(today: LocalDate): Long? = until?.let { ChronoUnit.DAYS.between(today, it) }

    fun standing(today: LocalDate): Standing {
        val left = daysLeft(today) ?: return Standing.Fine
        return when {
            left < 0 -> Standing.RanOut
            left <= remindDays -> Standing.RunningOut
            else -> Standing.Fine
        }
    }

    companion object {
        /** What "Remind me" steps through; off comes last. */
        val REMIND_DAYS = listOf(30, 15, 7, 0)
    }
}

enum class Standing { RanOut, RunningOut, Fine }

/**
 * The rider's copies of their papers. They stay in the app's own storage on this phone: not in the ride database,
 * and not in `res/xml/data_extraction_rules.xml`, so Android's backup never takes them.
 */
object Documents {
    private const val DIR = "documents"
    private const val DRAFT = "document-draft"
    /** A file past this is more likely a mistake than a policy, and it is read into memory. */
    private const val MAX_BYTES = 25 shl 20
    /** Long side of a kept photo: an A4 page stays readable at about 250 dots an inch. */
    private const val MAX_PHOTO_PX = 3000

    private val lock = Mutex()
    private val docs = MutableStateFlow<List<BikeDocument>?>(null)
    /** Every document, or null until [load] has read them. */
    val all: StateFlow<List<BikeDocument>?> = docs.asStateFlow()

    private fun dir(context: Context) = File(context.filesDir, DIR)
    private fun index(context: Context) = AtomicFile(File(dir(context), "index.json"))

    suspend fun load(context: Context): List<BikeDocument> = lock.withLock { read(context) }

    private suspend fun read(context: Context): List<BikeDocument> = docs.value ?: withContext(Dispatchers.IO) {
        val f = index(context)
        val read = if (!f.baseFile.exists()) emptyList() else runCatching {
            val a = JSONArray(f.readFully().decodeToString())
            (0 until a.length()).mapNotNull { i -> runCatching { a.getJSONObject(i).document() }.getOrNull() }
        }.onFailure { BikeLog.w("Documents", "index: $it") }.getOrDefault(emptyList())
        read.also { docs.value = it }
    }

    private suspend fun change(context: Context, edit: (List<BikeDocument>) -> List<BikeDocument>) = lock.withLock {
        val now = edit(read(context))
        withContext(Dispatchers.IO) {
            dir(context).mkdirs()
            val f = index(context)
            val out = f.startWrite()
            try {
                out.write(JSONArray(now.map { it.json() }).toString().encodeToByteArray())
                f.finishWrite(out)
            } catch (e: Exception) {
                f.failWrite(out)
                throw e
            }
        }
        docs.value = now
    }

    /** Keeps [doc], new or changed. A [draft] becomes its copy, in place of the one it had. */
    suspend fun save(context: Context, doc: BikeDocument, draft: File? = null): BikeDocument {
        val kept = if (draft == null) doc else withContext(Dispatchers.IO) {
            val home = File(dir(context), doc.id).apply { mkdirs() }
            // Named after what it is, because that is the name another app shows when it is shared.
            val name = doc.title.replace(Regex("[^\\p{L}\\p{N} ._-]"), " ").trim().ifEmpty { "Document" } + "." + draft.extension
            val fresh = File(home, "new")
            draft.copyTo(fresh, overwrite = true)
            check(fresh.renameTo(File(home, name))) { "could not keep the copy" }
            home.listFiles()?.filter { it.name != name }?.forEach { it.delete() }   // the copy this one replaces
            draft.delete()
            doc.copy(file = name, copiedMs = System.currentTimeMillis())
        }
        change(context) { list -> if (list.any { it.id == doc.id }) list.map { if (it.id == doc.id) kept else it } else list + kept }
        return kept
    }

    /** Changes the document as it stands now, so two changes at once don't undo each other. */
    suspend fun edit(context: Context, id: String, change: (BikeDocument) -> BikeDocument) =
        change(context) { list -> list.map { if (it.id == id) change(it) else it } }

    suspend fun delete(context: Context, doc: BikeDocument) {
        change(context) { list -> list.filter { it.id != doc.id } }
        withContext(Dispatchers.IO) { File(dir(context), doc.id).deleteRecursively() }
    }

    /** [doc]'s copy, or null when it has none. */
    fun copy(context: Context, doc: BikeDocument): File? = doc.file?.let { File(File(dir(context), doc.id), it) }?.takeIf { it.exists() }

    fun isPdf(file: File) = file.extension == "pdf"

    /**
     * Reads a photo or a PDF the rider picked into a draft, for [save] to keep. A photo is written again as a plain
     * JPEG, which turns it the right way up and leaves out where it was taken. Throws [Refused] with the reason.
     */
    suspend fun draft(context: Context, from: Uri): File = withContext(Dispatchers.IO) {
        val home = File(context.cacheDir, DRAFT).apply { mkdirs() }
        val kept = try {
            read(context, from, home, UUID.randomUUID().toString())
        } catch (e: Refused) {
            throw e
        } catch (e: Exception) {
            BikeLog.w("Documents", "draft: $e")
            throw Refused("Couldn't read that file")
        }
        home.listFiles()?.filter { it != kept }?.forEach { it.delete() }   // an earlier pick
        kept
    }

    private fun read(context: Context, from: Uri, home: File, name: String): File {
        val type = context.contentResolver.getType(from).orEmpty()
        val pdf = type == "application/pdf" || from.path.orEmpty().endsWith(".pdf", ignoreCase = true)
        val out = ByteArrayOutputStream()
        (context.contentResolver.openInputStream(from) ?: throw Refused("Couldn't read that file")).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                if (out.size() > MAX_BYTES) throw Refused("That file is over ${MAX_BYTES shr 20} MB")
            }
        }
        if (pdf) return File(home, "$name.pdf").also { f -> f.outputStream().use(out::writeTo) }
        val read = runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(out.toByteArray()))) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val long = maxOf(info.size.width, info.size.height)
                if (long > MAX_PHOTO_PX) {
                    val k = MAX_PHOTO_PX.toFloat() / long
                    d.setTargetSize((info.size.width * k).roundToInt().coerceAtLeast(1), (info.size.height * k).roundToInt().coerceAtLeast(1))
                }
            }
        }.getOrElse { throw Refused("That isn't a photo or a PDF") }
        // A JPEG has no see-through parts and would turn them black, under black text.
        val photo = if (!read.hasAlpha()) read else createBitmap(read.width, read.height).also {
            it.eraseColor(Color.WHITE)
            Canvas(it).drawBitmap(read, 0f, 0f, null)
        }
        return File(home, "$name.jpg").also { f -> f.outputStream().use { photo.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
    }

    /** Why a file can't be kept, in words for the rider. */
    class Refused(message: String) : Exception(message)

    fun dropDraft(context: Context) { File(context.cacheDir, DRAFT).deleteRecursively() }

    /** Forgets everything, for a fresh start. */
    fun clear(context: Context) {
        dir(context).deleteRecursively()
        dropDraft(context)
        docs.value = null
    }

    private fun BikeDocument.json() = JSONObject()
        .put("id", id).put("kind", kind.name).put("name", name).put("bikeId", bikeId).put("file", file).put("copiedMs", copiedMs)
        .put("until", until?.toString()).put("remindDays", remindDays).put("toldMs", toldMs).put("againOn", againOn?.toString())

    private fun JSONObject.document() = BikeDocument(
        id = getString("id"), kind = DocKind.valueOf(getString("kind")), name = text("name"),
        bikeId = if (has("bikeId")) getLong("bikeId") else null, file = text("file"), copiedMs = getLong("copiedMs"),
        until = text("until")?.let(LocalDate::parse), remindDays = getInt("remindDays"), toldMs = getLong("toldMs"),
        againOn = text("againOn")?.let(LocalDate::parse),
    )

    private fun JSONObject.text(key: String): String? = if (has(key)) getString(key) else null
}

/** The documents to show under [bike]: its own and the rider's licence, the ones that need attention first. */
fun List<BikeDocument>.under(bike: Bike, today: LocalDate): List<BikeDocument> =
    filter { it.bikeId == null || it.bikeId == bike.id }
        .sortedWith(compareBy({ if (it.standing(today) == Standing.Fine) 1 else 0 }, { if (it.standing(today) == Standing.Fine) 0L else it.until!!.toEpochDay() }, { it.kind }))
