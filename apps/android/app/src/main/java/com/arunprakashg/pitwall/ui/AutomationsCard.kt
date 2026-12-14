package com.arunprakashg.pitwall.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoMode
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.surfaces.Automations
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.RowDivider
import com.arunprakashg.pitwall.ui.common.SwitchRow

/** What each event is for, in the words a routine would use. */
private val EVENTS = listOf(
    Automations.BIKE_CONNECTED to "The bike switched on and linked",
    Automations.BIKE_DISCONNECTED to "The link dropped: key off, or out of range",
    Automations.RIDE_STARTED to "With fuel % and range",
    Automations.RIDE_ENDED to "Distance, time, top speed, litres and ₹",
    Automations.PARKED to "The ride ended and the spot is saved",
    Automations.ALERT to "Low fuel, indicator left on, side stand…",
)

/**
 * Settings card for automation apps: one switch, then the broadcasts to pick in Tasker or
 * MacroDroid (tap one to copy it) and a test event so a routine can be tried at the desk.
 */
@Composable
internal fun AutomationsCard(settings: Settings) {
    val c = Pitwall.colors
    val context = LocalContext.current
    var on by remember { mutableStateOf(settings.automationEvents) }
    var copied by remember { mutableStateOf<String?>(null) }
    GroupCard {
        SwitchRow(
            "Share ride events", "Tasker, MacroDroid and Routines can react to rides; no location is sent",
            on, "automation-events", first = true, icon = Icons.Outlined.AutoMode,
        ) { on = it; settings.automationEvents = it }
        AnimatedVisibility(on) {
            Column(Modifier.padding(bottom = 14.dp)) {
                RowDivider()
                Spacer(Modifier.height(12.dp))
                BasicText(
                    "In your automation app, add an Intent received event with one of these actions. Extras carry the numbers.",
                    style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 18.sp, color = c.text2),
                )
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    EVENTS.forEach { (action, what) ->
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .clickable(onClickLabel = "Copy the action", role = Role.Button) { copy(context, action); copied = action }
                                .padding(vertical = 6.dp).testTag("automation-$action"),
                        ) {
                            BasicText(
                                action.substringAfterLast('.'),
                                style = Pitwall.type.label.copy(fontSize = 11.sp, letterSpacing = 0.6.sp, color = if (copied == action) c.accent else c.text1),
                            )
                            BasicText(if (copied == action) "Copied the full action" else what, style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(14.dp)).background(c.bg2)
                        .clickable(role = Role.Button) {
                            Automations.alert(context, demo = true, kind = "test", title = "Test from Twistgrip", detail = "If your routine ran, you're set.")
                        }
                        .testTag("automation-test"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    BasicText("Send a test event", style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, color = c.text1))
                }
            }
        }
    }
}

private fun copy(context: Context, action: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Action", action))
}

/** Automations on a page of their own, from Settings. */
@Composable
fun AutomationsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    com.arunprakashg.pitwall.ui.common.DetailScaffold(
        title = "Automations",
        tag = "automations",
        onBack = onBack,
        modifier = modifier,
        subtitle = "Things your phone does when the bike connects, through Tasker, MacroDroid or Routines.",
    ) {
        AutomationsCard(settings)
    }
}
