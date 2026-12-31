package com.arunprakashg.pitwall.ui.look

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.bike3d.BikeDecals
import com.arunprakashg.pitwall.bike3d.BikeLook
import com.arunprakashg.pitwall.bike3d.Decal
import com.arunprakashg.pitwall.bike3d.PAINTS
import com.arunprakashg.pitwall.bike3d.Stripe
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Space
import com.arunprakashg.pitwall.designsystem.Touch
import com.arunprakashg.pitwall.ui.common.largeText
import kotlin.math.roundToInt

/** A paint, as the screen draws it. These are the rider's colours for their bike, not the app's. */
internal fun paintColor(rgb: Int) = Color(0xFF000000.toInt() or rgb)

/** What a group of controls is for, with its present value at the end. */
@Composable
internal fun Caption(text: String, value: String? = null) {
    val style = Pitwall.type.bodyStrong.copy(fontSize = 13.sp, lineHeight = 18.sp)
    Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp).padding(bottom = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        BasicText(text, Modifier.weight(1f), style = style.copy(color = Pitwall.colors.text3))
        if (value != null) BasicText(value, Modifier.testTag("look-colour-name"), style = style.copy(color = Pitwall.colors.text1))
    }
}

/** The sixteen paints, eight to a row, with the name of the one in use. */
@Composable
internal fun Swatches(rgb: Int, onPick: (Int) -> Unit) {
    val c = Pitwall.colors
    Caption("Colour", PAINTS.firstOrNull { it.rgb == rgb }?.name ?: "Your own")
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PAINTS.chunked(8).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { p ->
                    val on = p.rgb == rgb
                    Box(
                        Modifier.weight(1f).height(Touch.standard)
                            .selectable(on, interactionSource = null, indication = null, role = Role.RadioButton) { onPick(p.rgb) }
                            .semantics { contentDescription = p.name }.testTag("look-paint-${p.name}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (on) Box(Modifier.size(42.dp).border(2.dp, c.text1, CircleShape))
                        Box(Modifier.size(34.dp).clip(CircleShape).background(paintColor(p.rgb)).border(1.dp, Color.White.copy(alpha = .25f), CircleShape))
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(18.dp))
}

/** A slider on a [track] of its own colours. [says] is its value out loud. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LookSlider(
    name: String, value: Float, range: ClosedFloatingPointRange<Float>, tag: String, says: String,
    track: Brush = SolidColor(Pitwall.colors.bg4), onDone: () -> Unit, onChange: (Float) -> Unit,
) {
    val c = Pitwall.colors
    Slider(
        value.coerceIn(range), onChange,
        Modifier.fillMaxWidth().semantics { contentDescription = name; stateDescription = says }.testTag(tag),
        onValueChangeFinished = onDone, valueRange = range,
        interactionSource = remember { MutableInteractionSource() },
        thumb = { Box(Modifier.size(28.dp).clip(CircleShape).background(c.bg0).padding(3.dp).clip(CircleShape).background(Color.White)) },
        track = { Box(Modifier.fillMaxWidth().height(14.dp).clip(CircleShape).background(track)) },
    )
}

/** Tiles side by side: four across, two when the text is large. */
@Composable
internal fun <T> Tiles(options: List<T>, selected: T, label: (T) -> String, tag: (T) -> String, onPick: (T) -> Unit, picture: DrawScope.(T) -> Unit) {
    val c = Pitwall.colors
    val across = if (largeText()) 2 else 4
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.chunked(across).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { o ->
                    val on = o == selected
                    val shape = RoundedCornerShape(14.dp)
                    Column(
                        Modifier.weight(1f).heightIn(min = 68.dp).clip(shape).background(c.bg1)
                            .then(if (on) Modifier.border(2.dp, c.accent, shape) else Modifier)
                            .selectable(on, role = Role.RadioButton) { onPick(o) }.testTag(tag(o))
                            .padding(vertical = 9.dp, horizontal = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Canvas(Modifier.size(56.dp, 32.dp).clip(RoundedCornerShape(4.dp))) { picture(o) }
                        BasicText(label(o), style = Pitwall.type.bodyStrong.copy(fontSize = 12.sp, lineHeight = 16.sp, color = if (on) c.text1 else c.text2, textAlign = TextAlign.Center))
                    }
                }
                repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    Spacer(Modifier.height(18.dp))
}

@Composable
internal fun StripeTiles(look: BikeLook, onPick: (Stripe) -> Unit) {
    val c = Pitwall.colors
    Tiles(Stripe.entries, look.stripe, { it.label }, { "look-stripe-${it.name}" }, onPick) { s ->
        // Half the drawing's 112 by 64 units to a dp.
        val u = size.width / 112
        fun bar(x: Float, w: Float, color: Color, top: Float = 2f, h: Float = 60f, r: Float = 0f) = drawRoundRect(color, Offset(x * u, top * u), Size(w * u, h * u), CornerRadius(r * u))
        bar(34f, 44f, c.bg4, r = 12f)
        when (s) {
            Stripe.None -> Unit
            Stripe.Centre -> bar(48f, 16f, c.text1)
            Stripe.Twin -> { bar(45f, 8f, c.text1); bar(59f, 8f, c.text1) }
            Stripe.Offset -> { bar(60f, 11f, c.text1); bar(54f, 3f, c.text1) }
        }
    }
}

@Composable
internal fun DecalTiles(look: BikeLook, onPick: (Decal) -> Unit) {
    val c = Pitwall.colors
    val context = LocalContext.current
    Tiles(Decal.entries, look.decal, { it.label }, { "look-decal-${it.name}" }, onPick) { d ->
        if (d == Decal.None) drawLine(c.text3, Offset(size.width * .27f, size.height / 2), Offset(size.width * .73f, size.height / 2), 2.5.dp.toPx())
        else drawIntoCanvas {
            val sample = look.copy(decal = d, decalRgb = c.text1.toArgb() and 0xFFFFFF, words = "Aa", number = look.number.ifEmpty { "27" })
            BikeDecals.decal(context, it.nativeCanvas, sample, size.width, size.height, left = false)
        }
    }
}

/** A card holding one setting. */
@Composable
internal fun Setting(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Pitwall.colors.bg1).padding(horizontal = 14.dp, vertical = 4.dp), content = content)
    Spacer(Modifier.height(14.dp))
}

internal fun percent(share: Float) = "${(share * 100).roundToInt()} percent"
internal val PageEdge = Space.m
