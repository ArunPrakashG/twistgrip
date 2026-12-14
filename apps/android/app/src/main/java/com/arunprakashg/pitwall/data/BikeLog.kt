package com.arunprakashg.pitwall.data

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Locale

/** In-memory connection log (last [MAX] lines) so a bad connect can be diagnosed from Settings, no adb needed. */
object BikeLog {
    private const val MAX = 400
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val lines = ArrayDeque<String>()
    private val flow = MutableStateFlow<List<String>>(emptyList())

    val entries: StateFlow<List<String>> = flow.asStateFlow()

    @Synchronized
    private fun add(level: Char, tag: String, msg: String) {
        lines.addLast("${fmt.format(System.currentTimeMillis())} $level $tag: $msg")
        while (lines.size > MAX) lines.removeFirst()
        flow.value = lines.toList()
    }

    fun i(tag: String, msg: String) { Log.i(tag, msg); add('I', tag, msg) }

    fun w(tag: String, msg: String) { Log.w(tag, msg); add('W', tag, msg) }

    @Synchronized
    fun text(): String = lines.joinToString("\n")

    @Synchronized
    fun clear() { lines.clear(); flow.value = emptyList() }
}
