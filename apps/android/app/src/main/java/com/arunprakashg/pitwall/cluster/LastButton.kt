package com.arunprakashg.pitwall.cluster

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.arunprakashg.pitwall.data.Settings

/**
 * The last button the bike sent, for the button check on the Calls and music page: whether a press reaches the phone
 * at all, and if it did nothing, why. Kept in [Settings], so it can be read after the ride.
 */
object LastButton {
    /** [problem] says why the press did nothing, or is empty when it was passed on. */
    data class Press(val name: String, val atMs: Long, val problem: String)

    private val main = Handler(Looper.getMainLooper())

    var press by mutableStateOf<Press?>(null)
        private set

    fun load(context: Context) {
        val s = Settings(context)
        press = if (s.lastButtonMs == 0L) null else Press(s.lastButton, s.lastButtonMs, s.lastButtonProblem)
    }

    fun heard(context: Context, name: String, problem: String = "") {
        val p = Press(name, System.currentTimeMillis(), problem)
        val s = Settings(context)
        s.lastButton = p.name
        s.lastButtonProblem = p.problem
        s.lastButtonMs = p.atMs
        main.post { press = p }
    }
}
