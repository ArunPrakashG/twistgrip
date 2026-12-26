package com.arunprakashg.pitwall.routes

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

/** One opened file: what the list says about it without reading it again. */
data class RouteFile(val id: Long, val name: String, val km: Double, val turns: Int)

/** The route files the rider has opened, copied into the app's own storage so that they open again offline. */
object RouteFiles {
    /** Older ones make room for new ones. */
    private const val KEEP = 20

    private fun dir(context: Context) = File(context.filesDir, "routes").apply { mkdirs() }
    private fun file(context: Context, id: Long) = File(dir(context), "$id.gpx")
    private fun index(context: Context) = File(dir(context), "index.json")

    /** Newest first. */
    @Synchronized
    fun list(context: Context): List<RouteFile> = runCatching {
        val a = JSONArray(index(context).readText())
        (0 until a.length()).map { a.getJSONObject(it) }.map { RouteFile(it.getLong("id"), it.getString("name"), it.getDouble("km"), it.getInt("turns")) }
    }.getOrDefault(emptyList())

    private fun save(context: Context, list: List<RouteFile>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("km", it.km).put("turns", it.turns)) }
        val to = index(context)
        val tmp = File(to.path + ".tmp").apply { writeText(a.toString()) }
        tmp.renameTo(to)
    }

    /** Reads and keeps a file from another app. Throws [GpxProblem] with the reason when it can't be followed. */
    fun open(context: Context, uri: Uri): RouteFile {
        // Another app picks this address, so only one served by a provider: never a path into this app's own files.
        if (uri.scheme != "content") throw GpxProblem("Twistgrip couldn't open this file.")
        val bytes = try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > Gpx.MAX_BYTES) throw GpxProblem("This file is too big. Twistgrip opens files up to 20 MB.")
                }
                out.toByteArray()
            }
        } catch (e: GpxProblem) { throw e } catch (e: Exception) { null } ?: throw GpxProblem("Twistgrip couldn't open this file.")
        val shown = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()
        val route = Gpx.read(ByteArrayInputStream(bytes), shown?.substringBeforeLast('.')?.ifBlank { null } ?: "Route")
        return keep(context, bytes, route)
    }

    @Synchronized
    private fun keep(context: Context, bytes: ByteArray, route: PlannedRoute): RouteFile {
        val old = list(context)
        // The same file opened twice is one entry, back at the top.
        val same = old.firstOrNull { f -> file(context, f.id).let { it.length() == bytes.size.toLong() && it.readBytes().contentEquals(bytes) } }
        val id = same?.id ?: maxOf(System.currentTimeMillis(), (old.maxOfOrNull { it.id } ?: 0) + 1)
        if (same == null) file(context, id).writeBytes(bytes)
        val entry = RouteFile(id, route.name, route.lengthM / 1000, route.turns.size)
        val following = PlannedRide.following.value?.id
        val all = listOf(entry) + old.filter { it.id != id }
        val (kept, gone) = all.withIndex().partition { (i, f) -> i < KEEP || f.id == following }
        gone.forEach { file(context, it.value.id).delete() }
        save(context, kept.map { it.value })
        return entry
    }

    /** Null when it was removed since. */
    fun read(context: Context, id: Long): PlannedRoute? {
        val name = list(context).firstOrNull { it.id == id }?.name ?: return null
        return runCatching { file(context, id).inputStream().buffered().use { Gpx.read(it, name) } }.getOrNull()
    }

    @Synchronized
    fun remove(context: Context, id: Long) {
        save(context, list(context).filter { it.id != id })
        file(context, id).delete()
    }
}
