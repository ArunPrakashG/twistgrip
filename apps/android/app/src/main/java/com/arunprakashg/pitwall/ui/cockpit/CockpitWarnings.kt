package com.arunprakashg.pitwall.ui.cockpit

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.protocol.Telemetry
import kotlinx.coroutines.delay

/** Why the cockpit shows its Engine tile, most serious first. */
internal enum class EngineWarning { Light, Fault, Hot }

/** Why the cockpit shows its Battery tile. */
internal enum class BatteryWarning { NotCharging, Weak }

/** What the cockpit's Engine and Battery tiles have to say. Both null, the usual case, and the tiles stay out. */
internal data class CockpitWarnings(val engine: EngineWarning?, val battery: BatteryWarning?) {
    val any get() = engine != null || battery != null
}

/**
 * The cockpit's warnings, on the same terms as the alert rules in [Watch]. Each one comes on only once its
 * condition has held, and goes off only once the bike has held a recovered reading, so a value sitting on a
 * threshold never makes a tile blink in and out. A value the bike hasn't sent is no warning.
 */
@Composable
internal fun cockpitWarnings(): CockpitWarnings {
    val volts = { Live.batteryV.intValue }
    val rpm = { Live.rpm.intValue }
    // The bulb check lights the engine light at every start; only a light that stays on with the engine running counts.
    val light = latched(
        onAfterMs = Watch.MIL_GRACE_MS,
        on = { Live.mil.intValue != 0 && rpm() >= Watch.ENGINE_RUNNING_RPM },
        off = { Live.mil.intValue == 0 },
    )
    val fault = latched(onAfterMs = 0, on = { Live.sensorFaults.intValue > 0 }, off = { Live.sensorFaults.intValue <= 0 })
    val hot = latched(
        onAfterMs = HOLD_MS,
        on = { Live.engineTempC.intValue.let { it != Telemetry.UNKNOWN && it > HOT_C } },
        off = { Live.engineTempC.intValue.let { it == Telemetry.UNKNOWN || it <= HOT_C } },
    )
    // Off only once it charges again: dropping under the charging revs at a junction isn't a recovery.
    val notCharging = latched(
        onAfterMs = Watch.NOT_CHARGING_MS,
        on = { volts() != Telemetry.UNKNOWN && rpm() > Watch.CHARGING_RPM && volts() < Watch.CHARGED_V },
        off = { volts() == Telemetry.UNKNOWN || (volts() >= Watch.CHARGED_V && rpm() >= Watch.ENGINE_RUNNING_RPM) },
    )
    // The self-start dips the voltage for a second or two; only a dip that lasts is a weak battery.
    val weak = latched(
        onAfterMs = Watch.WEAK_BATTERY_MS,
        on = { rpm() == 0 && volts() in 1..Watch.WEAK_V },
        off = { volts() == Telemetry.UNKNOWN || volts() > Watch.WEAK_V },
    )
    return CockpitWarnings(
        engine = when { light -> EngineWarning.Light; fault -> EngineWarning.Fault; hot -> EngineWarning.Hot; else -> null },
        battery = when { notCharging -> BatteryWarning.NotCharging; weak -> BatteryWarning.Weak; else -> null },
    )
}

/**
 * True once [on] has held for [onAfterMs], false again once [off] has held for [HOLD_MS]. The live values are
 * read in a derived state, so frames arriving ten times a second recompose nothing until the answer changes.
 */
@Composable
private fun latched(onAfterMs: Long, on: () -> Boolean, off: () -> Boolean): Boolean {
    var shown by remember { mutableStateOf(false) }
    val want by remember { derivedStateOf { if (shown) !off() else on() } }
    LaunchedEffect(want) {
        if (want == shown) return@LaunchedEffect
        delay(if (want) onAfterMs else HOLD_MS)
        shown = want
    }
    return shown
}

/** The cockpit's own "Hot" line, as before. */
private const val HOT_C = 110
/** How long a recovered reading has to hold before a tile goes, and a hot engine before it shows. */
private const val HOLD_MS = 5_000L
