package com.arunprakashg.pitwall.ui.garage

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.bike3d.BikeCamera
import com.arunprakashg.pitwall.bike3d.BikeLooks
import com.arunprakashg.pitwall.bike3d.BikeStage
import com.arunprakashg.pitwall.bike3d.BikeStageView
import com.arunprakashg.pitwall.bike3d.turnBike
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.designsystem.Motion
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.ReduceMotion
import com.arunprakashg.pitwall.designsystem.Space
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.live.Tyre

/** What the fuel in the tank says, shared by the bike in 3D and the drawing. */
internal class TankReading(val fuel: Int, val stale: Boolean, val words: String) {
    val known = fuel != Telemetry.UNKNOWN
    val low = fuel in 0..15
    val label = "$fuel%" + if (low) " · low" else ""
}

/**
 * The bike in 3D, painted as the rider chose, across the whole width. A sideways drag turns it; a tap opens Fuel. The
 * fuel stands in a glass tank, or, where the rider wants their paint there, only in the label above it. With no reading
 * the tank is always painted: an empty glass one would say the bike is out of fuel.
 */
@Composable
internal fun Tank3d(reading: TankReading, onOpenFuel: () -> Unit, onOpenHealth: () -> Unit) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val look = remember(Bikes.active.longValue, BikeLooks.changes.intValue) { BikeLooks.active(context) }
    val stage = remember { BikeStage(look, look.glass && reading.known, targetZ = .60f) }
    val level by animateFloatAsState(
        if (reading.known) reading.fuel.coerceIn(0, 100) / 100f else 0f,
        if (ReduceMotion.on()) snap() else tween(Motion.LONG, easing = Motion.Standard),
        label = "fuel",
    )
    SideEffect {
        stage.look = look
        stage.glass = look.glass && reading.known
        stage.lowFuel = reading.low
    }
    LaunchedEffect(level) { stage.fuel = level }
    val height = maxOf(226f, LocalConfiguration.current.screenHeightDp * .315f).dp
    val tone = if (reading.low) c.warn else c.accent
    val dim = if (reading.stale) 0.55f else 1f
    Box(
        Modifier
            .layout { measurable, constraints ->
                // Out to the screen's edges, past the page's own margins.
                val more = (Space.m * 2).roundToPx()
                val p = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + more, maxWidth = constraints.maxWidth + more))
                layout(constraints.maxWidth, p.height) { p.place(-more / 2, 0) }
            }
            .fillMaxWidth()
            .height(height)
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClickLabel = "Open fuel", onClick = onOpenFuel)
            .pointerInput(stage) { turnBike(stage, free = false) }
            .semantics(mergeDescendants = true) { contentDescription = reading.words }
            .testTag("garage-tank"),
    ) {
        BikeStageView(stage, Modifier.graphicsLayer { alpha = dim }.testTag("garage-bike-3d"))
        if (reading.known) {
            val style = Pitwall.type.numM.copy(fontSize = 20.sp, lineHeight = 22.sp, color = tone)
            // The label hangs off the tank's cap and goes with it as the bike turns.
            Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = if (reading.stale) 0.7f else 1f }) {
                if (!stage.ready) return@Canvas
                val (cap, turn) = lead(stage.camera, size.width, size.height, density)
                val line = Path().apply { moveTo(cap.x, cap.y); lineTo(turn.x, turn.y); lineTo(turn.x - 50.dp.toPx(), turn.y) }
                drawPath(line, tone, alpha = 0.55f, style = Stroke(1.dp.toPx()))
            }
            BasicText(
                reading.label,
                Modifier.layout { m, constraints ->
                    val p = m.measure(constraints.copy(minWidth = 0, minHeight = 0))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        val (_, turn) = lead(stage.camera, constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat(), density)
                        val x = (turn.x - 50.dp.toPx()).toInt().coerceIn(0, maxOf(0, constraints.maxWidth - p.width))
                        p.place(x, (turn.y - p.height - 3.dp.toPx()).toInt().coerceAtLeast(0))
                    }
                }.graphicsLayer { alpha = if (reading.stale) 0.7f else 1f }.testTag("garage-tank-level"),
                style = style, maxLines = 1,
            )
        }
    }
    Tyres3d(stage, height, onOpenHealth)
}

/** From the tank's cap to where the leader turns level, up and to the left. */
private fun lead(camera: BikeCamera, w: Float, h: Float, density: Float): Pair<Offset, Offset> {
    val (x, y) = camera.project(-.02f, 0f, .965f, w, h)
    return Offset(x, y) to Offset(maxOf(66 * density, x - 52 * density), maxOf(27 * density, y - 34 * density))
}

/** Each tyre's pressure under its wheel, on a bike that sends one, staying under it as the bike turns. */
@Composable
private fun Tyres3d(stage: BikeStage, stageHeight: Dp, onOpenHealth: () -> Unit) {
    val rear = Tyre.of(rear = true)
    val front = Tyre.of(rear = false)
    if (rear == null && front == null) return
    val alertPsi = Settings(LocalContext.current).tyreLowPsi
    Layout(
        content = {
            if (rear != null) TyreLabel("Rear", rear, alertPsi, onOpenHealth, Modifier.layoutId(-1))
            if (front != null) TyreLabel("Front", front, alertPsi, onOpenHealth, Modifier.layoutId(1))
        },
        Modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val w = constraints.maxWidth
        val placed = measurables.map { it.layoutId as Int to it.measure(Constraints(maxWidth = w / 2)) }
        layout(w, placed.maxOf { it.second.height }) {
            val edge = Space.m.toPx()
            val at = placed.map { (end, p) ->
                val x = stage.camera.project(end * BikeCamera.AXLE_X, 0f, .3f, w + 2 * edge, stageHeight.toPx()).first - edge
                p to x
            }.sortedBy { it.second }
            var from = 0
            at.forEachIndexed { i, (p, x) ->
                // Side by side when the wheels come in line, rather than over each other.
                val after = at.drop(i + 1).sumOf { it.first.width }
                val left = (x - p.width / 2).toInt().coerceIn(from, maxOf(from, w - after - p.width))
                p.place(IntOffset(left, 0))
                from = left + p.width
            }
        }
    }
}
