package com.arunprakashg.pitwall.designsystem

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/**
 * Reduce Motion: the system's "Remove animations". Sweeps jump to their end, digits swap in place
 * and shift lights hold steady. The needle still glides: one that teleports is harder to read.
 */
object ReduceMotion {
    /** Overrides the system setting while set; null follows it. */
    var forced: Boolean? by mutableStateOf(null)

    @Composable
    fun on(): Boolean {
        val context = LocalContext.current
        val system = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
        return forced ?: system
    }
}
