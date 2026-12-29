package com.arunprakashg.pitwall.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Space
import com.arunprakashg.pitwall.designsystem.Touch
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.rides.Recorder
import com.arunprakashg.pitwall.store.Play
import com.arunprakashg.pitwall.store.Reviews
import com.arunprakashg.pitwall.store.Updates
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.largeText
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.onStart

private const val SUPPORT = "support@arunprakashg.com"

/** At the top of the Garage: a newer version to get, or one that has downloaded. Not while a ride records. */
@Composable
fun UpdateStrip() {
    val state by Updates.state.collectAsState()
    val hidden by Updates.hidden.collectAsState()
    val recording by Recorder.recording.collectAsState()
    val activity = LocalActivity.current ?: return
    if (recording != null) return
    when (state) {
        Updates.State.Ready -> if (!hidden) Strip("Update ready to get", "You can keep using the app", "Update", { Updates.get(activity) }) { Updates.hide(activity) }
        Updates.State.Downloaded -> Strip("Update downloaded", "Restart takes a few seconds", "Restart", { Updates.restart() }, onHide = null)
        else -> {}
    }
}

@Composable
private fun Strip(title: String, sub: String, button: String, onButton: () -> Unit, onHide: (() -> Unit)?) {
    val c = Pitwall.colors
    val words = @Composable { m: Modifier ->
        Column(m) {
            BasicText(title, style = rowTitle())
            BasicText(sub, style = rowSub())
        }
    }
    val close = @Composable {
        if (onHide != null) Box(
            Modifier.size(Touch.standard).clip(CircleShape).clickable(role = Role.Button, onClick = onHide)
                .semantics { contentDescription = "Hide until the next version" }.testTag("update-hide"),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Outlined.Close, contentDescription = null, tint = c.text3, modifier = Modifier.size(18.dp)) }
    }
    val action = @Composable { PillButton(button, onButton, Modifier.testTag("update-go")) }
    Column(
        Modifier.fillMaxWidth().padding(top = Space.xs, bottom = Space.s).clip(RoundedCornerShape(24.dp)).background(c.bg1)
            .padding(start = 16.dp, end = if (onHide != null) 6.dp else 10.dp, top = 10.dp, bottom = 10.dp).testTag("update-strip"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // With large text the button goes under the words, which would otherwise break in the middle of one.
        val under = largeText()
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            words(Modifier.weight(1f))
            if (!under) { Spacer(Modifier.width(Space.s)); action() }
            close()
        }
        if (under) action()
    }
}

/** The end of Settings: the version, the store page, and a way to write to the developer. */
@Composable
internal fun AboutSection() {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val state by Updates.state.collectAsState()
    val recording by Recorder.recording.collectAsState()
    val version = "Version ${Play.version(context)}"
    val offer: Pair<String, (() -> Unit)?>? = when (state) {
        Updates.State.Unknown -> null
        Updates.State.Latest -> "You have the latest" to null
        Updates.State.Ready -> "Update ready to get" to { activity?.let(Updates::get) }
        Updates.State.Getting -> "The next version is downloading" to null
        Updates.State.Downloaded -> if (recording != null) "Update downloaded. Restart after this ride" to null else "Update downloaded. Tap to restart" to { Updates.restart() }
    }
    SectionHeader("ABOUT TWISTGRIP")
    GroupCard {
        val tap = offer?.second
        if (tap != null) NavRow(version, offer.first, null, "about-version", { tap() }, first = true)
        else Column(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 10.dp).semantics(mergeDescendants = true) {}.testTag("about-version"), verticalArrangement = Arrangement.Center) {
            BasicText(version, style = rowTitle())
            offer?.let { BasicText(it.first, style = rowSub()) }
        }
        NavRow("Rate Twistgrip", "Opens Google Play", null, "about-rate", { Play.openPage(context) })
        NavRow("Send feedback", "Goes to the developer, not the store", null, "about-feedback", { writeToUs(context) })
    }
}

/** An email the rider writes and sends from their own mail app. Only the version is filled in. */
private fun writeToUs(context: Context) {
    val mail = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$SUPPORT?subject=" + Uri.encode("Twistgrip ${Play.version(context)} on Android")))
    runCatching { context.startActivity(mail) }.onFailure {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Email address", SUPPORT))
        Toast.makeText(context, "No email app here. $SUPPORT is copied", Toast.LENGTH_LONG).show()
    }
}

/** While a calm page is open, lets Google Play ask for a rating after a ride. */
@Composable
internal fun ReviewAfterRide(calm: Boolean) {
    val activity = LocalActivity.current ?: return
    val screen = LocalLifecycleOwner.current
    LaunchedEffect(calm, screen) {
        if (calm) screen.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            Recorder.saved.onStart { emit(0) }.collectLatest { delay(Reviews.SETTLE_MS); Reviews.ask(activity) }
        }
    }
}
