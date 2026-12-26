package com.arunprakashg.pitwall.ui.firstrun

import com.arunprakashg.pitwall.account.RiderName
import com.arunprakashg.pitwall.ui.common.largeText
import com.arunprakashg.pitwall.ui.cockpit.CockpitTheme
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.designsystem.Accent
import com.arunprakashg.pitwall.designsystem.Motion
import com.arunprakashg.pitwall.designsystem.Palette
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.protocol.ClusterFrames
import com.arunprakashg.pitwall.ui.Appearance
import java.util.Locale
import kotlin.math.sin

/**
 * Step 4, and the profile screen behind Settings: accent, rider name and cockpit theme, with a
 * cockpit preview that changes as they do. [step] 0 is the Settings version.
 */
@Composable
internal fun PersonalizeStep(
    step: Int,
    theme: CockpitTheme,
    onTheme: (CockpitTheme) -> Unit,
    onBack: () -> Unit,
    onDone: () -> Unit,
) {
    val c = Pitwall.colors
    // Auto starts at Night, so that is what the preview shows.
    val sunlight = theme == CockpitTheme.Sunlight
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    var name by remember { mutableStateOf(settings.riderName) }
    val accent = Appearance.accent

    Column(Modifier.fillMaxSize().background(c.bg0).statusBarsPadding().navigationBarsPadding().testTag("personalize")) {
        StepHeader(step, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Spacer(Modifier.height(20.dp))
            StepTitle(
                "Make it yours",
                if (sunlight) "Sunlight swaps colour for ink in glare." else "Pick a cockpit colour. Change it any time.",
            )
            Spacer(Modifier.height(20.dp))
            Preview(accent, sunlight, Modifier.padding(horizontal = 24.dp))
            Spacer(Modifier.height(18.dp))
            Row(
                Modifier.padding(horizontal = 24.dp).fillMaxWidth().selectableGroup().semantics { contentDescription = "Cockpit colour" },
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                Accent.entries.forEach { a -> Swatch(a, a == accent) { Appearance.setAccent(context, a) } }
            }
            Spacer(Modifier.height(18.dp))
            Column(Modifier.padding(horizontal = 24.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1).padding(horizontal = 16.dp)) {
                val shown = ClusterFrames.clusterText(name)
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                        BasicText("Your name", style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, lineHeight = 20.sp, color = c.text1))
                        BasicText(
                            when {
                                name.isBlank() -> "For your cluster and your groups"
                                shown.isEmpty() -> "Your groups see it. The cluster shows plain letters only"
                                else -> "Shows “$shown” on the cluster at switch-on"
                            },
                            style = Pitwall.type.callout.copy(fontSize = 12.sp, lineHeight = 16.sp, color = c.text3),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    BasicTextField(
                        value = name,
                        onValueChange = { v ->
                            name = RiderName.typed(v)
                            RiderName.set(context, name)
                        },
                        singleLine = true,
                        textStyle = Pitwall.type.body.copy(fontSize = 15.sp, color = c.text1, textAlign = TextAlign.End),
                        cursorBrush = SolidColor(c.accent),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                        modifier = Modifier.width(150.dp).heightIn(min = 40.dp).testTag("personalize-name"),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterEnd) {
                                if (name.isEmpty()) BasicText("Your name", style = Pitwall.type.body.copy(fontSize = 15.sp, color = c.text4, textAlign = TextAlign.End))
                                inner()
                            }
                        },
                    )
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.06f)))
                val themes = @Composable {
                    Segments(CockpitTheme.entries.map { it.name }, theme.ordinal, tagPrefix = "theme", width = 70) { onTheme(CockpitTheme.entries[it]) }
                }
                val stacked = largeText()
                Row(Modifier.fillMaxWidth().heightIn(min = if (stacked) 48.dp else 64.dp), verticalAlignment = Alignment.CenterVertically) {
                    BasicText("Theme", Modifier.weight(1f), style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
                    if (!stacked) themes()
                }
                // With large text the three segments need the whole width.
                if (stacked) Box(Modifier.align(Alignment.End).padding(bottom = 10.dp)) { themes() }
                // What Auto does, under the row: beside the three segments there is no room on a narrow phone.
                BasicText(
                    "Auto switches to Sunlight in bright light.",
                    Modifier.padding(bottom = 14.dp),
                    style = Pitwall.type.callout.copy(fontSize = 12.sp, lineHeight = 16.sp, color = c.text3),
                )
            }
            Spacer(Modifier.height(20.dp))
        }
        Box(Modifier.padding(horizontal = 24.dp).padding(bottom = 20.dp)) {
            Cta(if (step == 0) "Done" else "Go to my garage", onDone, tag = "personalize-done", arrow = step != 0)
        }
    }
}

/** A pill of options with a sliding thumb, like the board's units and theme pickers. */
@Composable
internal fun Segments(options: List<String>, selected: Int, tagPrefix: String, width: Int = 74, onSelect: (Int) -> Unit) {
    val c = Pitwall.colors
    Row(Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(50)).background(c.bg2).padding(4.dp).selectableGroup()) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            val bg by animateColorAsState(if (on) c.bg4 else Color.Transparent, tween(Motion.MEDIUM, easing = Motion.Standard), label = "seg")
            Box(
                Modifier.widthIn(min = width.dp).heightIn(min = 36.dp).clip(RoundedCornerShape(50)).background(bg)
                    .selectable(on, role = Role.RadioButton) { onSelect(i) }.testTag("$tagPrefix-$label").padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(label, style = Pitwall.type.bodyStrong.copy(fontSize = 13.sp, color = if (on) c.text1 else c.text3), maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
internal fun Swatch(a: Accent, on: Boolean, size: Int = 48, onPick: () -> Unit) {
    val c = Pitwall.colors
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier.size((size + 10).dp).clip(CircleShape)
                .then(if (on) Modifier.border(2.dp, a.night, CircleShape) else Modifier)
                .selectable(on, role = Role.RadioButton, onClick = onPick)
                .semantics { contentDescription = a.name }
                .testTag("accent-${a.name}"),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(size.dp).clip(CircleShape).background(a.night).border(1.dp, Color.Black.copy(alpha = 0.25f), CircleShape))
        }
        BasicText(a.name, style = Pitwall.type.bodyStrong.copy(fontSize = 12.sp, lineHeight = 16.sp, color = if (on) c.text1 else c.text3))
    }
}

/** A tiny cockpit revving on its own, in the chosen accent and theme. */
@Composable
private fun Preview(accent: Accent, sunlight: Boolean, modifier: Modifier) {
    val w by rememberInfiniteTransition(label = "rev").animateFloat(
        0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(4_800, easing = LinearEasing), RepeatMode.Restart), label = "rev",
    )
    val rpm = 7_400f + 1_300f * sin(w)
    val kmh = rpm / 86f
    val acc = accent.night
    val bg = if (sunlight) Palette.Paper0 else Palette.Bg1
    val line = if (sunlight) Palette.Ink1.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.06f)
    val track = if (sunlight) Color(0xFFE2E3DC) else Palette.Bg3
    val red = if (sunlight) Palette.RedInk else Palette.Red
    val fill = if (sunlight) Palette.Ink1 else acc
    val tx = if (sunlight) Palette.Ink1 else Palette.Tx1
    val tx2 = if (sunlight) Palette.Ink2 else Palette.Tx3
    val shape = RoundedCornerShape(24.dp)
    Box(
        modifier.fillMaxWidth().height(180.dp).clip(shape).background(bg).border(1.dp, line, shape)
            .semantics(mergeDescendants = true) { contentDescription = "Cockpit preview in ${accent.name}, ${if (sunlight) "Sunlight" else "Night"} theme" },
    ) {
        if (!sunlight) {
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(Brush.radialGradient(listOf(acc.copy(alpha = 0.14f), Color.Transparent), Offset(110.dp.toPx(), 90.dp.toPx()), 150.dp.toPx()), 150.dp.toPx(), Offset(110.dp.toPx(), 90.dp.toPx()))
            }
        }
        Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
            ShiftStrip(rpm, allOn = false, gap = 3, sunlight = sunlight)
            Spacer(Modifier.height(10.dp))
            Row {
                Box(Modifier.size(170.dp, 118.dp)) {
                    Canvas(Modifier.fillMaxSize()) {
                        val u = size.width / 170f
                        val tl = Offset((85f - 58f) * u, (70f - 58f) * u)
                        val sz = Size(116f * u, 116f * u)
                        drawArc(track, 140f, 260f, false, tl, sz, style = Stroke(8f * u, cap = StrokeCap.Butt))
                        drawArc(red.copy(alpha = 0.35f), 140f + 260f * 10 / 12, 260f / 6, false, tl, sz, style = Stroke(8f * u))
                        drawArc(fill, 140f, 260f * (rpm / 12_000f).coerceIn(0f, 1f), false, tl, sz, style = Stroke(8f * u))
                    }
                    Column(Modifier.fillMaxWidth().padding(top = 42.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        BasicText(Units.speed(kmh.toInt()).toString(), style = Pitwall.type.numM.copy(fontSize = 42.sp, lineHeight = 42.sp, color = tx))
                        Mono(Units.speedUnit.uppercase(), color = tx2, size = 9, tracking = 1.6f)
                    }
                }
                Column(Modifier.weight(1f).padding(top = 6.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Mono("GEAR", color = tx2, size = 9, tracking = 1.6f)
                    Box(
                        Modifier.size(58.dp, 64.dp).clip(RoundedCornerShape(14.dp)).background(if (sunlight) Palette.Ink1 else acc),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("4", style = Pitwall.type.numM.copy(fontSize = 46.sp, lineHeight = 46.sp, fontWeight = FontWeight.ExtraBold, color = if (sunlight) Palette.Paper0 else Palette.InkOnFill))
                    }
                    BasicText(
                        String.format(Locale.US, "%,d RPM", rpm.toInt()),
                        Modifier.padding(top = 4.dp),
                        style = Pitwall.type.label.copy(fontSize = 11.sp, color = tx),
                    )
                }
            }
        }
    }
}

