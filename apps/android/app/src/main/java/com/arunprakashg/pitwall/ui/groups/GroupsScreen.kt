package com.arunprakashg.pitwall.ui.groups

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.account.RiderName
import com.arunprakashg.pitwall.account.Account
import com.arunprakashg.pitwall.account.Accounts
import com.arunprakashg.pitwall.account.ApiError
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.ui.Confirm
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.designsystem.component.PillStyle
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle
import kotlinx.coroutines.launch
import org.json.JSONObject

/** What to tell the rider when a call fails. Being offline is the usual reason, and says so. */
internal fun Throwable.say(): String = when ((this as? ApiError)?.code) {
    null -> "Couldn't reach Twistgrip. Check your connection."
    "bad_title" -> "A group needs a title of up to 60 characters."
    "group_full" -> "This group is full."
    "too_many_groups" -> "You're in as many groups as an account can be."
    "already_live" -> "This group already has a ride going."
    "ended" -> "That ride has ended."
    "bad_display_name" -> "A name needs 1 to 40 characters."
    "too_many" -> "Too many new accounts right now. Try again in an hour."
    "too_many_tries" -> "Too many wrong codes. Try again in an hour."
    "too_many_reports" -> "That's today's limit for reports."
    else -> if ((this as ApiError).status == 404) "That's no longer available." else "That didn't work. Try again."
}

/** Joining says more than [say] when nothing is found: a code read out at a stop is easy to mistype. */
private fun Throwable.sayJoin(): String =
    if (this is ApiError && status == 404) "That link or code doesn't work. Check it, or ask for a new one." else say()

/** A link, the token from one, or a short code. */
internal fun joinToken(text: String): String = text.trim().substringAfterLast('#').substringAfterLast('/')

internal fun JSONObject.list(key: String): List<JSONObject> = optJSONArray(key)?.let { a -> List(a.length()) { a.getJSONObject(it) } }.orEmpty()

@Composable
internal fun Field(value: String, onChange: (String) -> Unit, hint: String, tag: String, modifier: Modifier = Modifier, words: Boolean = false, lines: Int = 1, caps: Boolean = false) {
    val c = Pitwall.colors
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = lines == 1,
        minLines = lines,
        textStyle = Pitwall.type.body.copy(fontSize = 15.sp, color = c.text1),
        cursorBrush = SolidColor(c.accent),
        keyboardOptions = KeyboardOptions(capitalization = if (caps) KeyboardCapitalization.Characters else if (words) KeyboardCapitalization.Sentences else KeyboardCapitalization.None, autoCorrectEnabled = false),
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(c.bg2).padding(horizontal = 14.dp, vertical = 13.dp).testTag(tag),
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) BasicText(hint, style = Pitwall.type.body.copy(fontSize = 15.sp, color = c.text3))
                inner()
            }
        },
    )
}

@Composable
internal fun Note(text: String, modifier: Modifier = Modifier, tag: String = "groups-note") {
    BasicText(text, modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp).testTag(tag), style = rowSub().copy(fontSize = 13.sp, lineHeight = 19.sp, color = Pitwall.colors.text2))
}

@Composable
fun GroupsScreen(onBack: () -> Unit, onOpenGroup: (String) -> Unit, modifier: Modifier = Modifier, joinToken: String? = null) {
    val context = LocalContext.current
    val api = remember { Accounts.api(context) }
    val scope = rememberCoroutineScope()
    var groups by remember { mutableStateOf<List<JSONObject>?>(null) }
    var blocked by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var joining by remember { mutableStateOf(joinToken != null) }
    var link by remember { mutableStateOf(joinToken.orEmpty()) }
    var preview by remember { mutableStateOf<JSONObject?>(null) }
    var reload by remember { mutableStateOf(0) }
    val account = remember { Account(context) }
    var hasAccount by remember { mutableStateOf(account.exists) }
    var name by remember { mutableStateOf(RiderName.get(context)) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(reload, hasAccount) {
        if (!hasAccount) {
            // A rider who signed in with Google before may get here, from a link, before the app moved them over.
            runCatching { Accounts.migrate(context) }
            hasAccount = account.exists
            return@LaunchedEffect
        }
        runCatching { groups = api.groups().list("groups"); blocked = api.blocks().list("blocked"); error = null }.onFailure { error = it.say() }
        // The secret can stop working, if the account was deleted from another phone.
        if (!account.exists) { hasAccount = false; error = null }
    }
    LaunchedEffect(joinToken, hasAccount) {
        if (hasAccount && joinToken != null) runCatching { preview = api.previewLink(joinToken) }.onFailure { error = it.sayJoin() }
    }

    DetailScaffold("Groups", "groups-screen", onBack, modifier) {
        error?.let { Note(it, tag = "groups-error") }
        if (!hasAccount) {
            // No sign-in: a name is all a group needs. The account lives on this phone and in its backup.
            Note("Groups let you ride together and compare efficiency on group rides. Other riders see your name. No email or sign-in needed.", tag = "groups-signed-out")
            Spacer(Modifier.height(10.dp))
            Field(name, { name = RiderName.typed(it) }, "Your name", "account-name", words = true)
            Spacer(Modifier.height(10.dp))
            PillButton(if (busy) "Setting up…" else "Continue", {
                busy = true
                scope.launch {
                    RiderName.set(context, name)
                    runCatching { Accounts.create(context, name); hasAccount = true; error = null }.onFailure { error = it.say() }
                    busy = false
                }
            }, Modifier.fillMaxWidth().testTag("account-create"), enabled = name.isNotBlank() && !busy)
            return@DetailScaffold
        }
        SectionHeader("YOUR GROUPS")
        val list = groups
        if (list != null && list.isEmpty()) Note("No groups yet. Start one, or join with a link or code from someone in it.", tag = "groups-empty")
        if (!list.isNullOrEmpty()) GroupCard {
            list.forEachIndexed { n, g ->
                val count = g.optInt("member_count")
                NavRow(g.getString("title"), "$count ${if (count == 1) "rider" else "riders"}", Icons.Outlined.Groups, "group-${g.getString("title")}", { onOpenGroup(g.getString("id")) }, first = n == 0)
            }
        }
        Spacer(Modifier.height(12.dp))
        if (creating) {
            Field(title, { title = it.take(60) }, "Group title", "group-title", words = true)
            Spacer(Modifier.height(8.dp))
            Field(description, { description = it.take(280) }, "What's the group about? (optional)", "group-description", words = true, lines = 2)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("Cancel", { creating = false }, Modifier.weight(1f), style = PillStyle.Secondary)
                PillButton("Create", {
                    scope.launch {
                        runCatching { onOpenGroup(api.createGroup(title.trim(), description.trim()).getString("id")) }.onFailure { error = it.say() }
                    }
                }, Modifier.weight(1f).testTag("group-create"), enabled = title.isNotBlank())
            }
        } else {
            PillButton("New group", { creating = true; joining = false }, Modifier.fillMaxWidth().testTag("group-new"), style = PillStyle.Secondary)
        }
        Spacer(Modifier.height(8.dp))
        if (joining) {
            preview?.let { p ->
                val count = p.optInt("member_count")
                Note("${p.getString("title")}, $count ${if (count == 1) "rider" else "riders"}", tag = "join-preview")
            } ?: Field(link, { link = it }, "Paste a link or type a code", "join-link", caps = true)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("Cancel", { joining = false; preview = null }, Modifier.weight(1f), style = PillStyle.Secondary)
                PillButton("Join", {
                    scope.launch {
                        runCatching { onOpenGroup(api.joinLink(joinToken(link)).getString("id")) }.onFailure { error = it.sayJoin() }
                    }
                }, Modifier.weight(1f).testTag("join-go"), enabled = link.isNotBlank())
            }
        } else {
            PillButton("Join with a link or code", { joining = true; creating = false }, Modifier.fillMaxWidth().testTag("join-open"), style = PillStyle.Secondary)
        }
        SectionHeader("YOUR NAME")
        if (renaming) {
            Field(name, { name = RiderName.typed(it) }, "Your name", "account-name", words = true)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("Cancel", { renaming = false; name = RiderName.get(context) }, Modifier.weight(1f), style = PillStyle.Secondary)
                PillButton("Save", {
                    RiderName.set(context, name.trim())
                    renaming = false
                    scope.launch {
                        error = if (RiderName.sync(context)) null else "Saved on this phone. Your groups see it once you're online."
                    }
                }, Modifier.weight(1f).testTag("account-rename-save"), enabled = name.isNotBlank())
            }
        } else {
            GroupCard {
                NavRow(name, "Your groups and your cluster show it. Tap to change", Icons.Outlined.Groups, "account-rename", { renaming = true }, first = true, chevron = false)
                NavRow("Delete group account", "Leaves every group. Your rides on this phone stay", Icons.Outlined.DeleteOutline, "account-delete", { deleting = !deleting }, titleColor = Pitwall.colors.danger, chevron = false)
            }
            if (deleting) {
                Spacer(Modifier.height(8.dp))
                Confirm("Delete your group account? You leave every group, and your group rides go from them.", "Delete", "account-delete-yes", onCancel = { deleting = false }) {
                    scope.launch {
                        runCatching { Accounts.delete(context); hasAccount = false; groups = null; blocked = emptyList(); name = RiderName.get(context); deleting = false }.onFailure { error = it.say() }
                    }
                }
            }
        }
        if (blocked.isNotEmpty()) {
            SectionHeader("BLOCKED RIDERS")
            GroupCard {
                blocked.forEach { b ->
                    val rider = b.getString("name")
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("blocked-$rider"), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        BasicText(rider, Modifier.weight(1f), style = rowTitle())
                        PillButton("Unblock", {
                            scope.launch { runCatching { api.unblock(b.getString("id")); blocked = blocked - b; error = null }.onFailure { error = it.say() } }
                        }, Modifier.semantics { contentDescription = "Unblock $rider" }.testTag("unblock-$rider"), style = PillStyle.Secondary)
                    }
                }
            }
            Note("You and a blocked rider don't see each other's rides or scores in any group.", tag = "blocked-note")
        }
        Spacer(Modifier.height(24.dp))
    }
}
