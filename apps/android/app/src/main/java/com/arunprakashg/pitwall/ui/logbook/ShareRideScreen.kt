package com.arunprakashg.pitwall.ui.logbook

import com.arunprakashg.pitwall.data.Units
import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.share.SharedBike
import com.arunprakashg.pitwall.ui.logbook.RideFiles.CardOptions
import com.arunprakashg.pitwall.ui.logbook.RideFiles.CardStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Pick a card look and what goes on it, then save or share the image. The preview is the image itself. */
@Composable
fun ShareRideScreen(ride: Ride, samples: List<Sample>, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var styleName by rememberSaveable { mutableStateOf(CardStyle.Night.name) }
    var hideEnds by rememberSaveable { mutableStateOf(true) }
    var showTop by rememberSaveable { mutableStateOf(true) }
    var showFuel by rememberSaveable { mutableStateOf(true) }
    var showBike by rememberSaveable { mutableStateOf(true) }
    val bike by produceState<SharedBike?>(null, ride.bikeId) { value = withContext(Dispatchers.IO) { SharedBike.of(context, ride.bikeId) } }
    val options = CardOptions(CardStyle.valueOf(styleName), hideEnds, showTop, showFuel, showBike)
    val card by produceState<Bitmap?>(null, options, samples) {
        value = withContext(Dispatchers.Default) { RideFiles.renderCard(context, ride, samples, options) }
    }
    val tooShort = remember(samples) { RideFiles.hasGpx(samples) && RideFiles.withoutEnds(samples) == null }
    val endsText = if (hideEnds && tooShort) "This ride stayed too close to where it started or finished, so its speed is drawn instead of its route"
        else "Leaves the route off within 500 m of each end, and the places out of the title, so home stays private"
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            val bmp = RideFiles.renderCard(context, ride, samples, options)
            context.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }
    }
    fun share() = scope.launch {
        val file = withContext(Dispatchers.Default) { RideFiles.shareCard(context, ride, samples, options) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Share ride"))
    }

    Column(modifier.fillMaxSize().background(c.bg0).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).testTag("share-ride")) {
        Box(Modifier.fillMaxWidth().height(56.dp)) {
            Box(
                Modifier.align(Alignment.CenterStart).size(44.dp).clip(CircleShape).background(c.bg2).clickable(onClickLabel = "Back", onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = c.text1, modifier = Modifier.size(20.dp)) }
            BasicText("Share a ride", Modifier.align(Alignment.Center), style = Pitwall.type.bodyStrong.copy(fontSize = 17.sp, color = c.text1))
        }
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp).aspectRatio(1080f / 1350f).clip(RoundedCornerShape(24.dp)).background(c.bg1)
                .border(1.dp, c.text1.copy(alpha = 0.08f), RoundedCornerShape(24.dp))
                .semantics { contentDescription = "Card preview, ${options.style.label}" },
        ) {
            card?.let { Image(it.asImageBitmap(), contentDescription = null, Modifier.fillMaxSize()) }
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CardStyle.entries.forEach { st -> StyleChip(st, st == options.style, Modifier.weight(1f)) { styleName = st.name } }
        }
        Spacer(Modifier.height(16.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1).padding(horizontal = 14.dp)) {
            bike?.takeIf { it.look != null }?.let {
                Toggle("Your bike", bikeSays(it), showBike, "ride-card-bike") { on -> showBike = on }
                Box(Modifier.fillMaxWidth().height(1.dp).background(c.text1.copy(alpha = 0.06f)))
            }
            Toggle("Hide start and finish", endsText, hideEnds) { hideEnds = it }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.text1.copy(alpha = 0.06f)))
            Toggle("Show top speed", "${Units.speed(ride.maxSpeedKmh)} ${Units.speedUnit} goes on the card", showTop) { showTop = it }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.text1.copy(alpha = 0.06f)))
            Toggle("Show mileage and cost", "Economy and fuel cost go under the figures", showFuel) { showFuel = it }
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(52.dp).clip(CircleShape).background(c.bg2)
                    .clickable(onClickLabel = "Save image") { save.launch("${RideFiles.baseName(ride)}.png") },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.FileDownload, contentDescription = "Save image", tint = c.text1, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.width(10.dp))
            PillButton("Share image", onClick = { share() }, Modifier.weight(1f))
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun StyleChip(st: CardStyle, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = Pitwall.colors
    Column(modifier.clickable(role = Role.RadioButton, onClickLabel = "Use the ${st.label} card", onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(
            Modifier.fillMaxWidth().aspectRatio(0.9f).clip(RoundedCornerShape(12.dp)).background(Color(st.bg))
                .border(if (selected) 2.dp else 1.dp, if (selected) c.accent else c.text1.copy(alpha = 0.1f), RoundedCornerShape(12.dp)),
        ) {
            val ink = Color(st.ink)
            drawLine(ink, Offset(size.width * 0.14f, size.height * 0.16f), Offset(size.width * 0.5f, size.height * 0.16f), 2.dp.toPx(), StrokeCap.Round)
            drawLine(ink.copy(alpha = 0.5f), Offset(size.width * 0.14f, size.height * 0.26f), Offset(size.width * 0.38f, size.height * 0.26f), 1.5.dp.toPx(), StrokeCap.Round)
            val loop = Path().apply {
                moveTo(size.width * 0.3f, size.height * 0.72f)
                cubicTo(size.width * 0.05f, size.height * 0.5f, size.width * 0.35f, size.height * 0.3f, size.width * 0.6f, size.height * 0.36f)
                cubicTo(size.width * 0.95f, size.height * 0.42f, size.width * 0.85f, size.height * 0.8f, size.width * 0.5f, size.height * 0.76f)
            }
            drawPath(loop, Color(st.line[1]), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            for (k in 0..2) drawLine(ink.copy(alpha = 0.4f), Offset(size.width * (0.14f + k * 0.26f), size.height * 0.88f), Offset(size.width * (0.3f + k * 0.26f), size.height * 0.88f), 1.5.dp.toPx())
        }
        Spacer(Modifier.height(6.dp))
        BasicText(st.label, style = Pitwall.type.callout.copy(fontSize = 12.sp, color = if (selected) c.text1 else c.text3))
    }
}

/** What the switch for the bike says under its name, here and for a month or a year. */
internal fun bikeSays(bike: SharedBike) = if (bike.painted) "In the paint and decals you gave it" else "As it stands on the Garage"

@Composable
private fun Toggle(title: String, sub: String, on: Boolean, tag: String = "", onChange: (Boolean) -> Unit) {
    val c = Pitwall.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).testTag(tag).toggleable(on, role = Role.Switch, onValueChange = onChange).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            BasicText(title, style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, color = c.text1))
            BasicText(sub, style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
        }
        Box(
            Modifier.size(44.dp, 26.dp).clip(Shapes.pill).background(if (on) c.accentFill else c.bg3).padding(3.dp),
            contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
        ) { Box(Modifier.size(20.dp).clip(CircleShape).background(if (on) c.bg0 else c.text3)) }
    }
}
