package com.arunprakashg.pitwall.ui.alerts

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.arunprakashg.pitwall.alerts.Voice
import com.arunprakashg.pitwall.audio.Helmet
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.designsystem.component.PillStyle
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.SwitchRow
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle

private fun name(says: Voice.Says) = when (says) {
    Voice.Says.Fuel -> "Low fuel"
    Voice.Says.Speed -> "Speed alert"
    Voice.Says.Indicator -> "Indicator left on"
    Voice.Says.Stand -> "Side stand down"
    Voice.Says.Faults -> "Faults"
}

/** The words, with the rider's own levels in them. */
private fun example(says: Voice.Says, s: Settings) = when (says) {
    Voice.Says.Fuel -> if (s.model.sendsBars) Watch.lowBarsSaid(s.lowFuelBars) else "Fuel is at ${s.lowFuelAlertPct} percent."
    Voice.Says.Speed -> "Over ${Units.speed(s.speedAlertLastKmh)}."
    Voice.Says.Indicator -> "Your indicator is still on."
    Voice.Says.Stand -> "The side stand is down."
    Voice.Says.Faults -> "The engine light is on."
}

/** Whether a headset is connected, kept up as it comes and goes. */
@Composable
private fun rememberHeadset(): Boolean {
    val context = LocalContext.current
    var on by remember { mutableStateOf(Helmet.listening(context)) }
    DisposableEffect(context) {
        val am = context.getSystemService(AudioManager::class.java)
        val watch = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) { on = Helmet.listening(context) }
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) { on = Helmet.listening(context) }
        }
        am.registerAudioDeviceCallback(watch, null)
        onDispose { am.unregisterAudioDeviceCallback(watch) }
    }
    return on
}

private fun openVoiceSettings(context: Context) {
    runCatching { context.startActivity(Intent("com.android.settings.TTS_SETTINGS")) }
        .onFailure { runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) } }
}

/** Which alerts are read out, and when; behind the first row of the alert settings. */
@Composable
fun SpokenAlertsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    var on by remember { mutableStateOf(settings.voiceOn) }
    var headsetOnly by remember { mutableStateOf(settings.voiceHeadsetOnly) }
    val headset = rememberHeadset()
    // Null while the phone's voice is still starting. Looked at again on the way back from the phone's settings.
    var voice by remember { mutableStateOf<Boolean?>(null) }
    LifecycleResumeEffect(on) {
        var here = true
        if (on) Voice.check(context) { if (here) voice = it }
        onPauseOrDispose { here = false }
    }
    DetailScaffold(
        title = "Spoken alerts", tag = "spoken-alerts-page", onBack = onBack, modifier = modifier,
        subtitle = "Hear the important ones, so you can keep your eyes on the road.",
    ) {
        GroupCard {
            SwitchRow("Speak alerts", null, on, "voice-on", first = true) {
                on = it
                settings.voiceOn = it
                if (!it) Voice.release(context)
            }
            if (on) SwitchRow(
                "Only with a headset",
                if (headsetOnly && !headset) "No headset connected, so alerts are quiet now" else "Stays quiet when nothing is connected",
                headsetOnly, "voice-headset",
            ) { headsetOnly = it; settings.voiceHeadsetOnly = it }
        }
        if (!on) return@DetailScaffold
        if (voice == false) {
            SectionHeader("NO VOICE ON THIS PHONE")
            GroupCard(Modifier.testTag("voice-missing")) {
                Column(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
                    BasicText("Your phone has no offline voice", style = rowTitle())
                    BasicText("Add an English one in the phone's text-to-speech settings. Until then, alerts only chime and show.", style = rowSub())
                }
            }
            Spacer(Modifier.height(14.dp))
            PillButton("Open voice settings", { openVoiceSettings(context) }, Modifier.fillMaxWidth().testTag("voice-settings"))
            return@DetailScaffold
        }
        SectionHeader("WHAT IT SAYS")
        GroupCard {
            Voice.Says.entries.forEachIndexed { i, says ->
                var picked by remember { mutableStateOf(settings.flag(says.key)) }
                SwitchRow(
                    name(says), if (says == Voice.Says.Faults) "Engine light, sensors, hot engine, weak battery, low tyre" else null,
                    picked, says.key.replace('_', '-'), first = i == 0, quote = "“${example(says, settings)}”",
                ) { picked = it; settings.setFlag(says.key, it) }
            }
        }
        Spacer(Modifier.height(14.dp))
        PillButton(
            "Hear a sample", { Voice.sample(context, example(Voice.Says.entries.firstOrNull { settings.flag(it.key) } ?: Voice.Says.Fuel, settings)) },
            Modifier.fillMaxWidth().testTag("voice-sample"), style = PillStyle.Secondary, enabled = voice == true,
        )
        Spacer(Modifier.height(14.dp))
        BasicText(
            "An alert that is switched off in Alert settings is never spoken, whatever is picked here. The voice works offline, so what it says never leaves your phone.",
            Modifier.padding(horizontal = 8.dp), style = rowSub().copy(lineHeight = 18.sp, color = c.text3),
        )
    }
}
