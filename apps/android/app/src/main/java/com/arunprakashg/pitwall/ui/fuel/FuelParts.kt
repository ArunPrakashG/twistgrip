package com.arunprakashg.pitwall.ui.fuel

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import java.util.Locale
import com.arunprakashg.pitwall.data.garage.FillUp
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Fuels
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes

/**
 * One chip a fuel, the usual one marked, then "+ Other" to name a new one. [onAdd] returns the
 * fuel to select, or null when the name was blank.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FuelChips(fuels: List<String>, usual: String, selected: String, onPick: (String) -> Unit, onAdd: (String) -> String?) {
    val c = Pitwall.colors
    var naming by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(naming) { if (naming) focus.requestFocus() }
    fun add() { onAdd(name)?.let { onPick(it); naming = false; name = "" } }
    FlowRow(Modifier.fillMaxWidth().testTag("fuel-chips"), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        fuels.forEach { f ->
            val on = f == selected
            val text = buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)) { append(Fuels.label(f)) }
                if (f == usual) withStyle(SpanStyle(color = if (on) c.onAccent.copy(alpha = 0.7f) else c.text3)) { append(" · usual") }
            }
            BasicText(
                text,
                Modifier.heightIn(min = 44.dp).clip(Shapes.pill).background(if (on) c.accentFill else c.bg2)
                    .selectable(on, role = Role.RadioButton) { onPick(f) }
                    .padding(horizontal = 16.dp, vertical = 12.dp).testTag("fuel-$f"),
                style = Pitwall.type.body.copy(fontSize = 14.sp, color = if (on) c.onAccent else c.text1),
            )
        }
        if (!naming) {
            BasicText(
                "+ Other",
                Modifier.heightIn(min = 44.dp).clip(Shapes.pill)
                    .drawBehind {
                        val r = size.height / 2
                        drawRoundRect(
                            c.text3.copy(alpha = 0.6f), topLeft = Offset(0.5.dp.toPx(), 0.5.dp.toPx()),
                            size = Size(size.width - 1.dp.toPx(), size.height - 1.dp.toPx()), cornerRadius = CornerRadius(r),
                            style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))),
                        )
                    }
                    .clickable(role = Role.Button, onClickLabel = "Name another fuel") { naming = true }
                    .padding(horizontal = 16.dp, vertical = 12.dp).testTag("fuel-other"),
                style = Pitwall.type.body.copy(fontSize = 14.sp, color = c.text1),
            )
        } else {
            Row(
                Modifier.heightIn(min = 44.dp).clip(Shapes.pill).border(BorderStroke(1.dp, c.accent), Shapes.pill).padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicTextField(
                    name, { name = it.take(Fuels.MAX_NAME) },
                    Modifier.widthIn(min = 80.dp, max = 140.dp).focusRequester(focus).testTag("fuel-name").semantics { contentDescription = "Fuel name" },
                    singleLine = true,
                    textStyle = Pitwall.type.body.copy(fontSize = 14.sp, color = c.text1),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { add() }),
                    cursorBrush = SolidColor(c.accent),
                    decorationBox = { inner -> Box { if (name.isEmpty()) BasicText("Name it", style = Pitwall.type.body.copy(fontSize = 14.sp, color = c.text3)); inner() } },
                )
                BasicText(
                    "Add",
                    Modifier.heightIn(min = 44.dp).clip(Shapes.pill).clickable(role = Role.Button) { add() }.padding(horizontal = 12.dp, vertical = 12.dp).testTag("fuel-add"),
                    style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, color = c.accent),
                )
            }
        }
    }
}

/** "Filled to the brim" with its switch: only a brimmed tank gives economy to the last brimmed one. */
@Composable
internal fun BrimRow(full: Boolean, onChange: (Boolean) -> Unit) {
    val c = Pitwall.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).toggleable(full, role = Role.Switch, onValueChange = onChange).testTag("fill-brim"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText("Filled to the brim", Modifier.weight(1f), style = Pitwall.type.body.copy(fontSize = 14.sp, color = c.text2))
        Box(
            Modifier.size(40.dp, 24.dp).clip(Shapes.pill).background(if (full) c.accentFill else c.bg3).padding(3.dp),
            contentAlignment = if (full) Alignment.CenterEnd else Alignment.CenterStart,
        ) { Box(Modifier.size(18.dp).clip(CircleShape).background(if (full) c.bg0 else c.text3)) }
    }
}

/** "29% to 83% · about 6.0 L · E20 petrol": what the gauge saw, if it was spotted from it, the litres and the fuel. */
internal fun fillWords(f: FillUp): String = listOfNotNull(
    if (f.fromPct != null && f.toPct != null) "${f.fromPct}% to ${f.toPct}%" else null,
    (if (f.auto) "about " else "") + "%.1f L".format(Locale.US, f.litres),
    Fuels.label(f.fuel),
).joinToString(" · ")
