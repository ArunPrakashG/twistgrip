package com.arunprakashg.pitwall.ui

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.designsystem.Accent
import com.arunprakashg.pitwall.ui.common.EconomyUnit
import com.arunprakashg.pitwall.designsystem.DefaultType
import com.arunprakashg.pitwall.designsystem.PitwallTheme
import com.arunprakashg.pitwall.designsystem.Palette as NightCircuit

/** Shared sizing constants. Every screen uses these, nothing else hard-codes spacing. */
object Dimens {
    val spaceXs = 4.dp
    val spaceS = 8.dp
    val spaceM = 16.dp
    val spaceL = 24.dp

    val tileHeight = 88.dp
    val compactTileHeight = 64.dp
    val cornerRadius = 16.dp
    val iconSize = 24.dp
    val smallIconSize = 16.dp
    val borderWidth = 2.dp
    val statusIconSize = 28.dp
    val arrowSize = 48.dp
    val rpmBarHeight = 20.dp
    val topStripHeight = 48.dp
    val dotSize = 10.dp
    val gearWidth = 72.dp
}

/** Legacy names for the current screens, now mapped onto Night Circuit tokens. */
object Palette {
    val Background = NightCircuit.Bg0
    val Surface = NightCircuit.Bg1
    val Tile = NightCircuit.Bg2
    val Red = NightCircuit.Red
    val Amber = NightCircuit.Amber
    val Green = NightCircuit.Volt
    val Text = NightCircuit.Tx1
    val TextDim = NightCircuit.Tx3
    val Inactive = NightCircuit.Bg4
    val RedDim = Color(0xFF3B1412)
}

/** Narrow tabular Archivo so digits do not jitter as values change. */
val NumberStyle = TextStyle(fontFamily = DefaultType.numM.fontFamily, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")

/** The rider's look, shared by every screen so a change shows at once. */
object Appearance {
    var accent by mutableStateOf(Accent.Volt)
        private set

    /** The rider's economy unit; every readout formats through [com.arunprakashg.pitwall.ui.common.EconomyText]. */
    var economy by mutableStateOf(EconomyUnit.KmPerLitre)
        private set

    fun load(context: Context) {
        val s = Settings(context)
        accent = runCatching { Accent.valueOf(s.accent) }.getOrDefault(Accent.Volt)
        economy = runCatching { EconomyUnit.valueOf(s.economyUnit) }.getOrDefault(EconomyUnit.KmPerLitre)
    }

    fun setAccent(context: Context, a: Accent) {
        Settings(context).accent = a.name
        accent = a
    }

    fun setEconomy(context: Context, u: EconomyUnit) {
        Settings(context).economyUnit = u.name
        economy = u
    }
}

@Composable
fun Rtr310Theme(content: @Composable () -> Unit) {
    PitwallTheme(night = true, accent = Appearance.accent, content = content)
}

/** The one reusable tile. All tiles in a row get the same height; pass [compact] for dense lists. */
@Composable
fun StatTile(
    label: String,
    value: String,
    unit: String? = null,
    tint: Color = Palette.Text,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val pad = if (compact) Dimens.spaceS else Dimens.spaceM
    val valueSize = when {
        compact -> if (value.length > 5) 16.sp else 20.sp
        value.length > 6 -> 22.sp
        else -> 32.sp
    }
    Surface(
        modifier = modifier.height(if (compact) Dimens.compactTileHeight else Dimens.tileHeight),
        shape = RoundedCornerShape(Dimens.cornerRadius),
        color = Palette.Tile,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = pad, vertical = Dimens.spaceS),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = Palette.TextDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = value,
                    style = NumberStyle,
                    fontSize = valueSize,
                    color = tint,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (!unit.isNullOrEmpty()) {
                    Text(
                        text = " $unit",
                        style = MaterialTheme.typography.labelMedium,
                        color = Palette.TextDim,
                        maxLines = 1,
                        modifier = Modifier.padding(bottom = if (compact) 1.dp else Dimens.spaceXs),
                    )
                }
            }
        }
    }
}

/** Rounded dark card used by Settings and Rides. */
@Composable
fun SectionCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Dimens.cornerRadius),
        color = Palette.Tile,
        content = content,
    )
}

@Composable
fun RowScope.TileSpacer() {
    androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
}
