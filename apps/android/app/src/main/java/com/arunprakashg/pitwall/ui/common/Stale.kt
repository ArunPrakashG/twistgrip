package com.arunprakashg.pitwall.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.arunprakashg.pitwall.live.Live
import kotlinx.coroutines.delay

/** [Live.staleSeconds], checked a few times a second: with no frames arriving, nothing else would redraw the screen. */
@Composable
internal fun rememberStaleSeconds(): Int? {
    val stale by produceState<Int?>(Live.staleSeconds()) {
        while (true) {
            value = Live.staleSeconds()
            delay(250)
        }
    }
    return stale
}
