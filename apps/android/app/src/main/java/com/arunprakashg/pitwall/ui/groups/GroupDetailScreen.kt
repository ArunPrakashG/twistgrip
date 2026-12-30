package com.arunprakashg.pitwall.ui.groups

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.arunprakashg.pitwall.account.Account
import com.arunprakashg.pitwall.account.ApiError
import com.arunprakashg.pitwall.account.Accounts
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.designsystem.component.PillStyle
import com.arunprakashg.pitwall.groups.GroupRide
import com.arunprakashg.pitwall.groups.QrCode
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.ui.Confirm
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val AVATAR_PX = 256

/** Centre-cropped and small: the server takes up to 256 KB. */
private fun avatarBytes(context: Context, uri: Uri): ByteArray? {
    val src = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: return null
    val side = min(src.width, src.height)
    val square = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
    val small = Bitmap.createScaledBitmap(square, AVATAR_PX, AVATAR_PX, true)
    return ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
}

@Composable
fun GroupDetailScreen(id: String, onBack: () -> Unit, onOpenLive: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val api = remember { Accounts.api(context) }
    val me = remember { Account(context).userId }
    val scope = rememberCoroutineScope()
    var group by remember { mutableStateOf<JSONObject?>(null) }
    var board by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var sessions by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var avatar by remember { mutableStateOf<Bitmap?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var said by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    var editing by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<String?>(null) }
    var reporting by remember { mutableStateOf<String?>(null) }
    var reason by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf<String?>(null) }
    var route by remember { mutableStateOf<List<Pair<Double, Double>>?>(null) }
    // The invite link on show as a QR code. Kept when the phone is turned, which it will be while it's held up.
    var qr by rememberSaveable { mutableStateOf<String?>(null) }
    var makingQr by remember { mutableStateOf(false) }
    var code by rememberSaveable { mutableStateOf<String?>(null) }
    var makingCode by remember { mutableStateOf(false) }

    fun act(done: String? = null, block: suspend () -> Unit) {
        scope.launch { runCatching { block(); said = done; error = null; reload++ }.onFailure { error = it.say(); said = null } }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) act("Picture updated") {
            val bytes = withContext(Dispatchers.Default) { avatarBytes(context, uri) } ?: throw ApiError(415, "bad_image")
            api.putAvatar(id, bytes)
        }
    }

    LaunchedEffect(reload) {
        runCatching {
            val g = api.group(id)
            group = g
            title = g.getString("title")
            description = g.optString("description")
            board = api.leaderboard(id).list("riders")
            sessions = api.groupRides(id).list("sessions")
            if (g.optBoolean("has_avatar")) avatar = api.avatar(id).let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        }.onFailure { e ->
            // Removed from the group, or it was deleted, while this was open.
            if ((e as? ApiError)?.status == 404) onBack() else error = e.say()
        }
    }

    val g = group
    DetailScaffold(g?.getString("title") ?: "Group", "group-screen", onBack, modifier) {
        error?.let { Note(it, tag = "group-error") }
        said?.let { Note(it, tag = "group-said") }
        if (g == null) return@DetailScaffold
        val role = g.getString("role")
        val manager = role == "owner" || role == "admin"
        val title0 = g.getString("title")

        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            val a = avatar
            val c = Pitwall.colors
            val pictureTap = if (manager) Modifier.clickable { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } else Modifier
            if (a != null) {
                Image(a.asImageBitmap(), "Group picture", Modifier.size(56.dp).clip(CircleShape).then(pictureTap).testTag("group-avatar"), contentScale = ContentScale.Crop)
            } else {
                Column(Modifier.size(56.dp).clip(CircleShape).background(c.bg2).then(pictureTap).testTag("group-avatar"), Arrangement.Center, Alignment.CenterHorizontally) {
                    BasicText(title0.take(1).uppercase(), style = Pitwall.type.bodyStrong.copy(color = c.text2))
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                val text = g.optString("description")
                if (text.isNotBlank()) BasicText(text, style = rowSub())
                if (manager) BasicText("Edit title and description", Modifier.padding(top = 4.dp).clickable { editing = !editing }.testTag("group-edit"), style = rowSub().copy(color = c.accent))
            }
        }
        if (editing) {
            Field(title, { title = it.take(60) }, "Group title", "group-edit-title", words = true)
            Spacer(Modifier.height(8.dp))
            Field(description, { description = it.take(280) }, "Description", "group-edit-description", words = true, lines = 2)
            Spacer(Modifier.height(10.dp))
            PillButton("Save", { editing = false; act { api.editGroup(id, title.trim(), description.trim()) } }, Modifier.fillMaxWidth().testTag("group-edit-save"), enabled = title.isNotBlank())
        }

        SectionHeader("GROUP RIDE")
        val live = g.optString("live_session").takeIf { it.isNotBlank() && it != "null" }
        if (live != null) {
            Note("A ride is going now. Your position stays on the server only while you're riding, and others see your speed, status and distance, not where you are.", tag = "group-live-note")
            PillButton("Join the ride", {
                scope.launch {
                    runCatching {
                        api.joinSession(live)
                        GroupRide.begin(context, live, id, title0)
                        onOpenLive(live)
                    }.onFailure { error = it.say() }
                }
            }, Modifier.fillMaxWidth().testTag("group-live-join"))
        } else {
            Note("Everyone taps in before setting off. You're the front rider unless you hand it over.", tag = "group-live-note")
            PillButton("Start a group ride", {
                scope.launch {
                    runCatching {
                        val s = api.startSession(id).getString("id")
                        GroupRide.begin(context, s, id, title0)
                        onOpenLive(s)
                    }.onFailure { error = it.say(); reload++ }
                }
            }, Modifier.fillMaxWidth().testTag("group-live-start"))
        }

        if (board.isNotEmpty()) {
            SectionHeader("EFFICIENCY ON GROUP RIDES")
            GroupCard {
                board.forEach { r ->
                    val score = if (r.isNull("score")) "–" else r.getInt("score").toString()
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp).testTag("board-${r.getString("name")}"), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            BasicText(r.getString("name"), style = rowTitle())
                            // The server keeps the bike by its id. One this version doesn't know is left out, never shown as another bike.
                            val bike = Models.all.firstOrNull { it.id == r.optString("model") }?.shortName
                            val rides = r.optInt("rides")
                            val said = listOfNotNull(rode(r), "$rides ${if (rides == 1) "ride" else "rides"}", bike).joinToString()
                            BasicText("$said${if (r.optBoolean("provisional")) " (provisional)" else ""}", style = rowSub())
                        }
                        BasicText(score, style = Pitwall.type.bodyStrong.copy(color = Pitwall.colors.text1))
                    }
                }
            }
        }

        if (sessions.isNotEmpty()) {
            SectionHeader("RIDES TOGETHER")
            val day = remember { SimpleDateFormat("d MMM yyyy", Locale.getDefault()) }
            GroupCard {
                sessions.forEach { s ->
                    val session = s.getString("session")
                    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp).testTag("session-$session")) {
                        BasicText(day.format(Date(s.getLong("started_ms"))), style = rowTitle())
                        s.list("riders").forEach { r ->
                            val mine = r.getString("user") == me
                            val line = "${r.getString("name")}, ${rode(r)}"
                            BasicText(line, Modifier.padding(top = 6.dp).clickable {
                                act {
                                    val pts = api.route(id, session, r.getString("user"), r.getString("ride")).optJSONArray("route")
                                    route = pts?.let { a -> List(a.length()) { a.getJSONArray(it).let { p -> p.getDouble(0) to p.getDouble(1) } } }
                                }
                            }.testTag("route-open"), style = rowSub())
                            if (mine) BasicText("Remove my ride from this group", Modifier.padding(top = 4.dp).clickable { confirm = "ride:$session" }.testTag("ride-remove"), style = rowSub().copy(color = Pitwall.colors.accent))
                        }
                        if (confirm == "ride:$session") Confirm("This takes your ride out of the group for good. It stays in your own history.", "Remove", "ride-remove-yes", onCancel = { confirm = null }) {
                            confirm = null
                            act("Ride removed") { api.removeRide(id, session) }
                        }
                    }
                }
            }
        }
        route?.let { pts ->
            Spacer(Modifier.height(8.dp))
            if (pts.size < 2) Note("Too short to show. The first and last kilometre of everyone's ride stay private.", tag = "route-empty")
            else RouteLine(pts)
        }

        SectionHeader("RIDERS")
        GroupCard {
            g.list("members").forEach { m ->
                val user = m.getString("id")
                val isMe = user == me
                Column(Modifier.fillMaxWidth().testTag("member-${m.getString("name")}")) {
                    Row(Modifier.fillMaxWidth().clickable(enabled = !isMe) { selected = if (selected == user) null else user }.padding(vertical = 12.dp).testTag("member-tap-${m.getString("name")}"), verticalAlignment = Alignment.CenterVertically) {
                        BasicText(m.getString("name") + if (isMe) " (you)" else "", Modifier.weight(1f), style = rowTitle())
                        val r = m.getString("role")
                        if (r != "member") BasicText(r.replaceFirstChar { it.uppercase() }, style = rowSub())
                    }
                    if (selected == user) {
                        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillButton("Block", { confirm = "block:$user" }, Modifier.weight(1f).testTag("member-block"), style = PillStyle.Secondary)
                            PillButton("Report", { reporting = user; reason = "" }, Modifier.weight(1f).testTag("member-report"), style = PillStyle.Secondary)
                        }
                        if (manager && m.getString("role") != "owner") Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (role == "owner") {
                                val admin = m.getString("role") == "admin"
                                PillButton(if (admin) "Remove admin" else "Make admin", { act { api.setRole(id, user, if (admin) "member" else "admin") } }, Modifier.weight(1f).testTag("member-admin"), style = PillStyle.Secondary)
                            }
                            PillButton("Remove", { confirm = "kick:$user" }, Modifier.weight(1f).testTag("member-remove"), style = PillStyle.Danger)
                        }
                        if (confirm == "block:$user") Confirm("You won't see each other's rides or scores in any group. They aren't told. You can unblock them on the Groups page.", "Block", "member-block-yes", onCancel = { confirm = null }) {
                            confirm = null; selected = null
                            act("Blocked") { api.block(user) }
                        }
                        if (confirm == "kick:$user") Confirm("They'll need a new link to come back.", "Remove", "member-remove-yes", onCancel = { confirm = null }) {
                            confirm = null; selected = null
                            act { api.removeMember(id, user) }
                        }
                        if (reporting == user) ReportBox(reason, { reason = it }, onCancel = { reporting = null }) {
                            reporting = null
                            act("Thanks. We'll look at it.") { api.report(id, user, reason.trim()) }
                        }
                    }
                }
            }
        }

        if (manager) {
            SectionHeader("INVITE")
            Note("Riders join with a link, a QR code or a short code you read out. Links and QR codes work for 30 days, a short code for 24 hours.")
            Spacer(Modifier.height(6.dp))
            PillButton("Share a link", {
                scope.launch {
                    runCatching {
                        val url = api.newLink(id).getString("url")
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url), "Share link"))
                    }.onFailure { error = it.say() }
                }
            }, Modifier.fillMaxWidth().testTag("invite-link"))
            Spacer(Modifier.height(8.dp))
            PillButton("Show a QR code", {
                makingQr = true
                scope.launch {
                    runCatching { qr = api.newLink(id).getString("url") }.onFailure { error = it.say() }
                    makingQr = false
                }
            }, Modifier.fillMaxWidth().testTag("invite-qr"), style = PillStyle.Secondary, enabled = !makingQr)
            Spacer(Modifier.height(8.dp))
            PillButton("Get a code to read out", {
                makingCode = true
                scope.launch {
                    runCatching { code = api.newCode(id).getString("code") }.onFailure { error = it.say() }
                    makingCode = false
                }
            }, Modifier.fillMaxWidth().testTag("invite-code-new"), style = PillStyle.Secondary, enabled = !makingCode)
            Spacer(Modifier.height(8.dp))
            PillButton("Turn off old invites", { act("Old links and codes no longer work") { api.revokeLinks(id) } }, Modifier.fillMaxWidth().testTag("invite-revoke"), style = PillStyle.Secondary)
        }

        qr?.let { link -> remember(link) { QrCode.of(link) } }?.let { InviteQrSheet(title0, it, onDismiss = { qr = null }) }
        code?.let { JoinCodeSheet(title0, it, onDismiss = { code = null }) }

        SectionHeader("THIS GROUP")
        if (reporting == "group") ReportBox(reason, { reason = it }, onCancel = { reporting = null }) {
            reporting = null
            act("Thanks. We'll look at it.") { api.report(id, null, reason.trim()) }
        } else PillButton("Report this group", { reporting = "group"; reason = "" }, Modifier.fillMaxWidth().testTag("group-report"), style = PillStyle.Secondary)
        Spacer(Modifier.height(8.dp))
        if (confirm == "leave") Confirm(if (role == "owner") "The group passes to another rider. Your rides in it stay until you remove them." else "Your rides in it stay until you remove them.", "Leave", "group-leave-yes", onCancel = { confirm = null }) {
            scope.launch { runCatching { api.leaveGroup(id); onBack() }.onFailure { error = it.say() } }
        } else PillButton("Leave group", { confirm = "leave" }, Modifier.fillMaxWidth().testTag("group-leave"), style = PillStyle.Secondary)
        if (role == "owner") {
            Spacer(Modifier.height(8.dp))
            if (confirm == "delete") Confirm("This removes the group for everyone. Each rider keeps their own rides.", "Delete", "group-delete-yes", onCancel = { confirm = null }) {
                scope.launch { runCatching { api.deleteGroup(id); onBack() }.onFailure { error = it.say() } }
            } else PillButton("Delete group", { confirm = "delete" }, Modifier.fillMaxWidth().testTag("group-delete"), style = PillStyle.Danger)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun ReportBox(reason: String, onChange: (String) -> Unit, onCancel: () -> Unit, onSend: () -> Unit) {
    Field(reason, { onChange(it.take(500)) }, "What's wrong?", "report-reason", words = true, lines = 2)
    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 8.dp)) {
        PillButton("Cancel", onCancel, Modifier.weight(1f), style = PillStyle.Secondary)
        PillButton("Send report", onSend, Modifier.weight(1f).testTag("report-send"), enabled = reason.isNotBlank())
    }
}

/** The shared part of a ride, as a line with no map underneath. Reads well enough and needs no tile service. */
@Composable
private fun RouteLine(points: List<Pair<Double, Double>>) {
    val colour = Pitwall.colors.accent
    Canvas(Modifier.fillMaxWidth().height(220.dp).testTag("route-line")) {
        val k = cos(Math.toRadians(points[0].first))
        val xs = points.map { it.second * k }
        val ys = points.map { it.first }
        val span = max(xs.max() - xs.min(), ys.max() - ys.min()).coerceAtLeast(1e-6)
        val pad = 12.dp.toPx()
        val scale = min(size.width - 2 * pad, size.height - 2 * pad) / span.toFloat()
        val at = { i: Int -> Offset(pad + ((xs[i] - xs.min()) * scale).toFloat(), size.height - pad - ((ys[i] - ys.min()) * scale).toFloat()) }
        val path = Path().apply {
            at(0).let { moveTo(it.x, it.y) }
            for (i in 1 until points.size) at(i).let { lineTo(it.x, it.y) }
        }
        drawPath(path, colour, style = Stroke(3.dp.toPx()))
    }
}

/** How far a rider went, as the server counts it. */
private fun rode(r: JSONObject) = Units.distText(r.optDouble("km").roundToInt(), " ")
