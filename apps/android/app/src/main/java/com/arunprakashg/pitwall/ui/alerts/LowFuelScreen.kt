package com.arunprakashg.pitwall.ui.alerts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.ui.common.Access
import com.arunprakashg.pitwall.ui.common.AccessCard
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.FuelBars
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.rememberAccess
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle

/** When to say the fuel is low, on a scooter: it sends bars, so the choice is a number of them. */
@Composable
fun LowFuelScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val settings = Settings(LocalContext.current)
    val notifications = rememberAccess(Access.Notifications)
    // 0 is off.
    var at by remember { mutableIntStateOf(if (settings.alertFuel) settings.lowFuelBars else 0) }
    DetailScaffold("Low fuel", "low-fuel", onBack, modifier, subtitle = "When to tell you to fill up.") {
        if (!notifications.allowed) {
            AccessCard(notifications, ALERTS_LOST, "low-fuel-permission")
            Spacer(Modifier.height(12.dp))
        }
        Column(Modifier.fillMaxWidth().clip(Shapes.card).background(c.bg1).padding(16.dp)) {
            FuelBars(at, settings.model.fuelBars.coerceAtLeast(1), tone = c.warn)
            Spacer(Modifier.height(16.dp))
            BasicText("Warn me at", style = rowTitle())
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (Settings.LOW_FUEL_BARS_STEPS + 0).forEach { n ->
                    val picked = n == at
                    BasicText(
                        if (n == 0) "Off" else Watch.bars(n),
                        Modifier.weight(1f).clip(Shapes.card).background(if (picked) c.accentFill else c.bg2)
                            .selectable(picked, role = Role.RadioButton) {
                                at = n
                                settings.alertFuel = n > 0
                                if (n > 0) { settings.lowFuelBars = n; notifications.ask() }
                            }
                            .testTag("low-fuel-$n")
                            .heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 14.dp),
                        style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = if (picked) c.onAccent else c.text1, textAlign = TextAlign.Center),
                    )
                }
            }
        }
        if (at > 0) {
            SectionHeader("AS A NOTIFICATION")
            Column(Modifier.fillMaxWidth().clip(Shapes.card).background(c.bg1).padding(16.dp).testTag("low-fuel-preview")) {
                BasicText(Watch.lowBarsTitle(at), style = rowTitle())
                Spacer(Modifier.height(2.dp))
                BasicText(Watch.LOW_BARS_DETAIL, style = rowSub())
            }
        }
    }
}
