package com.arunprakashg.pitwall.ui.cockpit

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat

/** The cockpit's colours: Night, Sunlight, or Auto, which picks one from the light sensor. Stored in Settings by name. */
enum class CockpitTheme { Night, Sunlight, Auto }

/**
 * What Auto shows. The first reading decides at once; after that it changes only past the far
 * threshold, and only once the light has stayed there for [HOLD_MS], so shade from a tree or a
 * bridge doesn't flick the cockpit back and forth.
 */
object AutoTheme {
    /** Direct sun on the phone. Overcast daylight is well under this. */
    const val SUN_LUX = 8_000f
    /** Back to Night only once it is properly dim: dusk, a tunnel, a garage. */
    const val NIGHT_LUX = 1_500f
    const val HOLD_MS = 3_000L

    var sunlight by mutableStateOf(false)
        private set

    private var started = false
    private var pendingSince = -1L

    /** One light-sensor reading, in lux, at [nowMs] on the elapsed-realtime clock. Main thread. */
    fun onLux(lux: Float, nowMs: Long) {
        if (!started) {
            started = true
            sunlight = lux >= SUN_LUX
            return
        }
        val flip = if (sunlight) lux <= NIGHT_LUX else lux >= SUN_LUX
        if (!flip) { pendingSince = -1L; return }
        if (pendingSince < 0) pendingSince = nowMs
        if (nowMs - pendingSince >= HOLD_MS) {
            sunlight = !sunlight
            pendingSince = -1L
        }
    }

    fun reset() {
        started = false
        pendingSince = -1L
        sunlight = false
    }
}

/** Listens to the light sensor for as long as it is composed. The cockpit composes it only in Auto. */
@Composable
fun AmbientLight() {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val sensors = context.getSystemService(SensorManager::class.java)
        val light = sensors?.getDefaultSensor(Sensor.TYPE_LIGHT)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) = AutoTheme.onLux(e.values[0], SystemClock.elapsedRealtime())
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        AutoTheme.reset()
        // No light sensor: Auto stays on Night.
        if (light != null) sensors.registerListener(listener, light, SensorManager.SENSOR_DELAY_NORMAL)
        onDispose {
            sensors?.unregisterListener(listener)
            AutoTheme.reset()
        }
    }
}

/** The status and navigation icons in ink while the light cockpit is up. The rest of the app is dark, so leaving puts them back to white. */
@Composable
internal fun SystemBarIcons(dark: Boolean) {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window, dark) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.isAppearanceLightStatusBars = dark
        bars.isAppearanceLightNavigationBars = dark
        onDispose {
            bars.isAppearanceLightStatusBars = false
            bars.isAppearanceLightNavigationBars = false
        }
    }
}
