package com.arunprakashg.pitwall.ui.look

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.bike3d.BikeCamera
import com.arunprakashg.pitwall.bike3d.BikeGl
import com.arunprakashg.pitwall.bike3d.BikeLook
import com.arunprakashg.pitwall.bike3d.BikeLooks
import com.arunprakashg.pitwall.bike3d.BikePart
import com.arunprakashg.pitwall.bike3d.BikePictures
import com.arunprakashg.pitwall.bike3d.BikeShot
import com.arunprakashg.pitwall.bike3d.BikeStage
import com.arunprakashg.pitwall.bike3d.BikeStageView
import com.arunprakashg.pitwall.bike3d.Decal
import com.arunprakashg.pitwall.bike3d.Finish
import com.arunprakashg.pitwall.bike3d.Picture
import com.arunprakashg.pitwall.bike3d.PictureSpot
import com.arunprakashg.pitwall.bike3d.Stripe
import com.arunprakashg.pitwall.bike3d.hueAndLight
import com.arunprakashg.pitwall.bike3d.shade
import com.arunprakashg.pitwall.bike3d.turnBike
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.Space
import com.arunprakashg.pitwall.designsystem.Touch
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.designsystem.component.PillStyle
import com.arunprakashg.pitwall.designsystem.component.SegmentedControl
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.common.ChoiceChips
import com.arunprakashg.pitwall.ui.common.Switchable
import com.arunprakashg.pitwall.ui.common.largeText
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class Tab { Looks, Paint, Stripes, Decals }

/** The look being worked on and the ones before it. Nothing here reaches the Garage until Save. */
@Stable
private class LookEdit(start: BikeLook) {
    var look by mutableStateOf(start); private set
    private val before = mutableStateListOf<BikeLook>()
    private var lastKey: Any? = null
    val canUndo get() = before.isNotEmpty()

    /** Changes the look as one step to undo. Changes in a row with the same [key], as from a finger on a slider, are one step. */
    fun change(key: Any? = null, to: (BikeLook) -> BikeLook) {
        val next = to(look)
        if (next == look) return
        if (key == null || key != lastKey) {
            before += look
            if (before.size > MAX_UNDO) before.removeAt(0)
        }
        lastKey = key
        look = next
    }

    /** The finger is off: what follows is a new step. */
    fun settle() { lastKey = null }

    fun undo() { look = before.removeAt(before.lastIndex); lastKey = null }

    private companion object { const val MAX_UNDO = 50 }
}

/** Your bike's look: ready-made looks, a colour for each part, stripes, decals and the rider's own picture, on the bike in 3D. */
@Composable
fun BikeLookScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Kept over a turned screen or the picture picker taking the app's memory; the steps to undo aren't.
    var kept by rememberSaveable { mutableStateOf<String?>(null) }
    val edit = remember { LookEdit(BikeLook.parse(kept) ?: BikeLooks.active(context)) }
    val look = edit.look
    SideEffect { kept = look.json() }
    var tab by rememberSaveable { mutableStateOf(Tab.Looks) }
    var part by rememberSaveable { mutableStateOf(BikePart.Tank) }
    var trouble by remember { mutableStateOf<String?>(null) }

    val seen = look.glass && tab == Tab.Paint && part == BikePart.Tank
    val stage = remember { BikeStage(look, seen, targetZ = .56f) }
    val fuel = Live.fuelOrLast()
    SideEffect {
        if (stage.look != look) stage.unlight()
        stage.look = look
        stage.glass = seen
        stage.fuel = if (fuel == Telemetry.UNKNOWN) .6f else fuel.coerceIn(0, 100) / 100f
    }
    fun pick(p: BikePart) { tab = Tab.Paint; part = p; stage.point(p) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val name = BikePictures.take(context, uri)
            if (name == null) trouble = "That file could not be opened as a picture."
            else {
                trouble = null
                edit.change { l -> l.copy(name = null, picture = l.picture?.copy(file = name, raw = name) ?: Picture(name), glass = false) }
            }
        }
    }

    Column(modifier.fillMaxSize().background(c.bg0).imePadding().testTag("bike-look")) {
        Row(Modifier.fillMaxWidth().padding(horizontal = PageEdge).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back without saving", "look-back") { BikeLooks.sweep(context); onBack() }
            BasicText(
                "Your bike's look", Modifier.weight(1f).padding(horizontal = 10.dp).semantics { heading() },
                style = Pitwall.type.bodyStrong.copy(fontSize = 19.sp, lineHeight = 24.sp, color = c.text1),
            )
            RoundButton(Icons.AutoMirrored.Outlined.Undo, "Undo", "look-undo", enabled = edit.canUndo) { edit.undo() }
        }
        Box(
            Modifier.fillMaxWidth().height(maxOf(236f, LocalConfiguration.current.screenHeightDp * .355f).dp)
                .pointerInput(stage) {
                    turnBike(stage, free = true) { at -> stage.pick(at) { p -> if (p != null) pick(p) } }
                }
                .semantics { contentDescription = "Your bike. Drag to turn it, tap a part to paint it." }
                .testTag("look-stage"),
        ) { BikeStageView(stage) }

        SegmentedControl(
            Tab.entries, tab,
            {
                tab = it
                if (it == Tab.Stripes) stage.turnTo(.75f, .62f) else if (it == Tab.Decals) stage.turnTo(.12f, .14f)
            },
            Modifier.fillMaxWidth().padding(horizontal = PageEdge).testTag("look-tabs"),
        ) { it.name }

        val scroll = rememberScrollState()
        LaunchedEffect(tab) { scroll.scrollTo(0) }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll).padding(horizontal = PageEdge).padding(top = Space.m, bottom = 10.dp)) {
            when (tab) {
                Tab.Looks -> ReadyLooks(look) { ready ->
                    // The rider's picture stays through a change of look.
                    edit.change { l -> if (l.picture == null) ready.copy(number = l.number, words = l.words) else ready.copy(number = l.number, words = l.words, picture = l.picture, glass = false) }
                }
                Tab.Paint -> PaintTab(edit, part, ::pick)
                Tab.Stripes -> {
                    StripeTiles(look) { s -> edit.change { it.copy(name = null, stripe = s) } }
                    if (look.stripe != Stripe.None) Swatches(look.stripeRgb) { rgb -> edit.change { it.copy(name = null, stripeRgb = rgb) } }
                }
                Tab.Decals -> DecalsTab(
                    edit, trouble,
                    onAdd = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    onSpot = { stage.turnTo(if (it == PictureSpot.Tail) -.25f else .12f, .14f) },
                )
            }
        }
        PillButton(
            "Save", { BikeLooks.save(context, edit.look); onBack() },
            Modifier.fillMaxWidth().padding(horizontal = PageEdge).padding(top = Space.xs, bottom = Space.s).testTag("look-save"),
            minHeight = Touch.cockpit, textSize = 17.sp,
        )
    }
}

@Composable
private fun RoundButton(icon: ImageVector, words: String, tag: String, enabled: Boolean = true, onClick: () -> Unit) {
    val c = Pitwall.colors
    Box(
        Modifier.size(46.dp).clip(CircleShape).background(c.bg2).clickable(enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = words }.testTag(tag),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = if (enabled) c.text1 else c.text4, modifier = Modifier.size(22.dp)) }
}

/** The ready-made looks, each on the bike. Their pictures are drawn once and kept while the app runs. */
@Composable
private fun ReadyLooks(look: BikeLook, onPick: (BikeLook) -> Unit) {
    val c = Pitwall.colors
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        BikeLook.READY.filter { it.name !in stills }.forEach { l ->
            BikeGl.still(context, BikeShot(l, BikeCamera(.5f, .12f, .56f), rings = false), 360, 232) { b -> if (b != null) stills[l.name!!] = b }
        }
    }
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BikeLook.READY.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { l ->
                    val on = look.name == l.name
                    val shape = RoundedCornerShape(16.dp)
                    Column(
                        Modifier.weight(1f).clip(shape).background(c.bg1).then(if (on) Modifier.border(2.dp, c.accent, shape) else Modifier)
                            .selectable(on, role = Role.RadioButton) { onPick(l) }.testTag("look-ready-${l.name}")
                            .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 10.dp),
                    ) {
                        Box(Modifier.fillMaxWidth().aspectRatio(360f / 232)) {
                            stills[l.name]?.let { Image(it.asImageBitmap(), contentDescription = null, Modifier.fillMaxSize()) }
                        }
                        BasicText(l.name!!, style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, lineHeight = 20.sp, color = c.text1))
                    }
                }
            }
        }
    }
}

private val stills = mutableStateMapOf<String, Bitmap>()

@Composable
private fun PaintTab(edit: LookEdit, part: BikePart, onPart: (BikePart) -> Unit) {
    val c = Pitwall.colors
    val look = edit.look
    val rgb = look.of(part)
    fun paint(to: Int, key: Any? = null) = edit.change(key) { it.copy(name = null, paint = it.paint + (part to to)) }

    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BikePart.entries.forEach { p ->
            val on = p == part
            val show = remember { BringIntoViewRequester() }
            // A part picked on the bike may be off the end of the row.
            LaunchedEffect(on) { if (on) show.bringIntoView() }
            Row(
                Modifier.bringIntoViewRequester(show).heightIn(min = Touch.standard).clip(Shapes.pill).background(if (on) c.text1 else c.bg2)
                    .selectable(on, role = Role.RadioButton) { onPart(p) }.testTag("look-part-${p.name}")
                    .padding(start = 11.dp, end = 15.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.size(18.dp).clip(CircleShape).background(paintColor(look.of(p))).border(1.dp, Color.White.copy(alpha = .2f), CircleShape))
                BasicText(p.label, style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, lineHeight = 20.sp, color = if (on) c.bg0 else c.text2))
            }
        }
    }
    Spacer(Modifier.height(18.dp))
    Swatches(rgb) { paint(it) }

    Caption("Any other colour")
    // Where the sliders are is theirs: a grey has no hue to put one at, and a very dark shade loses it.
    var mixed by remember(part) { mutableStateOf<Triple<Int, Float, Float>?>(null) }
    val (hue, light) = mixed?.takeIf { it.first == rgb }?.let { it.second to it.third } ?: hueAndLight(rgb)
    fun mix(h: Float, l: Float) { val to = shade(h, l); mixed = Triple(to, h, l); paint(to, "mix-$part") }
    val rainbow = remember { Brush.horizontalGradient((0..12).map { paintColor(shade(it * 30f, .5f)) }) }
    LookSlider("Colour", hue, 0f..360f, "look-hue", "${hue.roundToInt()} degrees", rainbow, edit::settle) { mix(it, light.coerceIn(.25f, .75f)) }
    LookSlider(
        "Lighter or darker", light, .08f..88f / 100, "look-light", percent(light),
        Brush.horizontalGradient(listOf(paintColor(shade(hue, .04f)), paintColor(shade(hue, .45f)), Color.White)), edit::settle,
    ) { mix(hue, it) }
    Spacer(Modifier.height(6.dp))

    if (part.painted) {
        Caption("Finish, all painted parts")
        Choice(Finish.entries, look.finish, "look-finish", { it.label }) { f -> edit.change { it.copy(name = null, finish = f) } }
        Spacer(Modifier.height(Space.m))
    }
    if (part == BikePart.Tank) GlassRow(edit)
}

@Composable
private fun GlassRow(edit: LookEdit) = Setting {
    Switchable("See-through tank", "Shows the fuel on the Garage, in place of the paint and decals", edit.look.glass, "look-glass") { on ->
        edit.change { it.copy(name = null, glass = on) }
    }
}

@Composable
private fun DecalsTab(edit: LookEdit, trouble: String?, onAdd: () -> Unit, onSpot: (PictureSpot) -> Unit) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val look = edit.look
    // A picture just picked comes into view; one that was there already leaves the page at its top.
    val opened = remember { look.picture?.raw }
    // On a see-through tank there would be nothing to see of it.
    DecalTiles(look) { d -> edit.change { it.copy(name = null, decal = d, glass = it.glass && d == Decal.None) } }
    if (look.decal == Decal.Number) WordsRow("Your number", "On the tank and the tail", look.number, "look-number", digits = true) { t ->
        edit.change("number") { it.copy(name = null, number = t.filter(Char::isDigit).take(BikeLook.MAX_NUMBER)) }
    }
    if (look.decal == Decal.Name) WordsRow("Your words", "On both sides of the tank", look.words, "look-words", digits = false) { t ->
        edit.change("words") { it.copy(name = null, words = t.take(BikeLook.MAX_WORDS)) }
    }
    if (look.decal != Decal.None) Swatches(look.decalRgb) { rgb -> edit.change { it.copy(name = null, decalRgb = rgb) } }

    BasicText("Your own picture", Modifier.padding(start = 2.dp, bottom = 10.dp, top = 4.dp).semantics { heading() }, style = Pitwall.type.bodyStrong.copy(fontSize = 16.sp, lineHeight = 22.sp, color = c.text1))
    val p = look.picture
    if (p == null) {
        val shape = RoundedCornerShape(16.dp)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(shape).background(c.bg1).border(1.5.dp, c.bg4, shape)
                .clickable(role = Role.Button, onClick = onAdd).testTag("look-add-picture").padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = null, tint = c.accent, modifier = Modifier.size(28.dp))
            Column(Modifier.padding(start = 14.dp)) {
                BasicText("Add a picture", style = rowTitle())
                BasicText("A sticker, a logo or a photo from your phone", style = rowSub())
            }
        }
        Spacer(Modifier.height(14.dp))
    } else {
        fun move(key: Any?, to: (Picture) -> Picture) = edit.change(key) { l -> l.copy(name = null, picture = l.picture?.let(to)) }
        val pad = remember { BringIntoViewRequester() }
        LaunchedEffect(p.raw) { if (p.raw != opened) pad.bringIntoView() }
        Choice(PictureSpot.entries, p.spot, "look-spot", { it.label }) { s -> move(null) { it.at(s) }; onSpot(s) }
        Spacer(Modifier.height(Space.m))
        Box(Modifier.bringIntoViewRequester(pad)) { PicturePad(look, p, edit::settle) { to -> move("pad") { to } } }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f)) {
                Caption("Size")
                LookSlider("Size", p.size, p.sizes, "look-size", percent(p.size), onDone = edit::settle) { v -> move("size") { it.copy(size = v) } }
            }
            Column(Modifier.weight(1f)) {
                Caption("Turn")
                LookSlider("Turn", p.turn, -180f..180f, "look-turn", "${p.turn.roundToInt()} degrees", onDone = edit::settle) { v -> move("turn") { it.copy(turn = v) } }
            }
        }
        Spacer(Modifier.height(10.dp))
        var plain by remember(p.raw) { mutableStateOf(true) }
        Setting {
            Switchable("Cut out the background", if (plain) "For a picture on one plain colour" else "This picture has no plain background to cut out", p.cut, "look-cut") { on ->
                if (!on) move(null) { it.copy(file = it.raw) }
                else scope.launch {
                    val cut = BikePictures.cutOut(context, p.raw)
                    if (cut == null) plain = false else if (edit.look.picture?.raw == p.raw) move(null) { it.copy(file = cut) }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val change: @Composable (Modifier) -> Unit = { PillButton("Change picture", onAdd, it.testTag("look-change-picture"), PillStyle.Secondary) }
            val remove: @Composable (Modifier) -> Unit = { PillButton("Remove", { edit.change { l -> l.copy(name = null, picture = null) } }, it.testTag("look-remove-picture"), PillStyle.Secondary) }
            if (largeText()) { change(Modifier.fillMaxWidth()); remove(Modifier.fillMaxWidth()) }
            else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { change(Modifier.weight(1f)); remove(Modifier.weight(1f)) }
        }
        Spacer(Modifier.height(12.dp))
    }
    BasicText(trouble ?: "It stays on this phone.", Modifier.padding(start = 2.dp, bottom = Space.m).testTag("look-picture-note"), style = rowSub().copy(color = if (trouble != null) c.warn else c.text3))
    if (look.decal != Decal.None || p != null) GlassRow(edit)
}

/** One of three: segments, or chips that can wrap when the text is large. */
@Composable
private fun <T : Enum<T>> Choice(options: List<T>, selected: T, tag: String, label: (T) -> String, onPick: (T) -> Unit) {
    if (largeText()) ChoiceChips(options, selected, label, { "$tag-${it.name}" }, Modifier.testTag(tag), onPick)
    else SegmentedControl(options, selected, onPick, Modifier.fillMaxWidth().testTag(tag)) { label(it) }
}

/** What to write on the bike, and the field to write it in: beside it, or under it when the text is large. */
@Composable
private fun WordsRow(title: String, sub: String, value: String, tag: String, digits: Boolean, onChange: (String) -> Unit) = Setting {
    val c = Pitwall.colors
    val words: @Composable (Modifier) -> Unit = { m -> Column(m.padding(vertical = 8.dp)) { BasicText(title, style = rowTitle()); BasicText(sub, style = rowSub()) } }
    val field: @Composable (Modifier) -> Unit = { m ->
        BasicTextField(
            value, onChange, m.heightIn(min = Touch.standard).clip(RoundedCornerShape(12.dp)).background(c.bg3).semantics { contentDescription = title }.testTag(tag),
            singleLine = true, cursorBrush = SolidColor(c.accent), textStyle = Pitwall.type.bodyStrong.copy(fontSize = 17.sp, color = c.text1),
            keyboardOptions = if (digits) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions(capitalization = KeyboardCapitalization.Words, autoCorrectEnabled = false),
            decorationBox = { inner -> Box(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), contentAlignment = Alignment.CenterStart) { inner() } },
        )
    }
    if (largeText()) { words(Modifier); field(Modifier.fillMaxWidth()); Spacer(Modifier.height(10.dp)) }
    else Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) { words(Modifier.weight(1f)); Spacer(Modifier.width(12.dp)); field(Modifier.width(150.dp)) }
}
