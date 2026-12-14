package com.arunprakashg.pitwall.ui.firstrun

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.arunprakashg.pitwall.designsystem.Motion
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes

private class Perm(val permission: String, val key: String, val title: String, val need: String, val body: String, val icon: ImageVector)

// Android 12 has no notification permission: notifications are on until the rider turns them off.
private val PERMS = listOfNotNull(
    Perm(
        Manifest.permission.BLUETOOTH_CONNECT, "nearby", "Nearby devices", "REQUIRED",
        "Connects to your bike's cluster. Twistgrip only talks to the bike you pair.", Icons.Outlined.Bluetooth,
    ),
    Perm(
        Manifest.permission.ACCESS_FINE_LOCATION, "location", "Location", "RECOMMENDED",
        "Draws your route and saves where you parked. Used only while a ride records.", Icons.Outlined.LocationOn,
    ),
    if (Build.VERSION.SDK_INT < 33) null else Perm(
        Manifest.permission.POST_NOTIFICATIONS, "notifications", "Notifications", "RECOMMENDED",
        "A live ride notification, plus alerts like an indicator left on.", Icons.Outlined.Notifications,
    ),
)

private fun Context.has(permission: String) =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

/** Step 1: each permission is asked for by its own button, with its reason beside it. */
@Composable
internal fun PermissionsStep(onBack: () -> Unit, onContinue: () -> Unit) {
    val c = Pitwall.colors
    val context = LocalContext.current
    var granted by remember { mutableStateOf(PERMS.associate { it.permission to context.has(it.permission) }) }
    // Asked once already: a second tap after a refusal opens the app's settings instead.
    var asked by rememberSaveable { mutableStateOf(setOf<String>()) }
    fun refresh() { granted = PERMS.associate { it.permission to context.has(it.permission) } }
    LifecycleResumeEffect(Unit) {
        refresh()
        onPauseOrDispose { }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }

    fun ask(p: Perm) {
        if (granted[p.permission] == true) return
        val activity = context as? Activity
        val blocked = p.permission in asked && activity?.shouldShowRequestPermissionRationale(p.permission) == false
        if (blocked) {
            context.startActivity(
                Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
            )
        } else {
            asked = asked + p.permission
            launcher.launch(p.permission)
        }
    }

    val ready = granted[Manifest.permission.BLUETOOTH_CONNECT] == true
    Column(Modifier.fillMaxSize().background(c.bg0).statusBarsPadding().navigationBarsPadding().testTag("firstrun-permissions")) {
        StepHeader(1, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Spacer(Modifier.height(28.dp))
            StepTitle(if (PERMS.size == 3) "Three permissions, each with a job" else "Two permissions, each with a job", "Change any of them later in Settings.")
            Spacer(Modifier.height(24.dp))
            Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PERMS.forEach { p -> PermCard(p, granted[p.permission] == true) { ask(p) } }
            }
            Spacer(Modifier.height(20.dp))
            Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.Top) {
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = c.text2, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                BasicText(
                    "Your rides stay on this phone. No account, no ads, no tracking. Export or delete everything from Settings.",
                    style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 19.sp, color = c.text3),
                )
            }
            Spacer(Modifier.height(20.dp))
        }
        Box(Modifier.padding(horizontal = 24.dp).padding(bottom = 20.dp)) {
            if (ready) Cta("Continue", onContinue, tag = "firstrun-continue")
            else Cta("Allow nearby devices to continue", {}, tag = "firstrun-continue", enabled = false)
        }
    }
}

@Composable
private fun PermCard(p: Perm, allowed: Boolean, onAllow: () -> Unit) {
    val c = Pitwall.colors
    val anim = tween<Color>(Motion.MEDIUM, easing = Motion.Standard)
    val ring by animateColorAsState(if (allowed) c.accent.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.05f), anim, label = "ring")
    val tile by animateColorAsState(if (allowed) c.accent.copy(alpha = 0.12f) else c.bg2, anim, label = "tile")
    val ico by animateColorAsState(if (allowed) c.accent else c.text2, anim, label = "ico")
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(c.bg1).border(1.dp, ring, shape).padding(start = 18.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(tile), contentAlignment = Alignment.Center) {
                Icon(p.icon, contentDescription = null, tint = ico, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                BasicText(p.title, style = Pitwall.type.bodyStrong.copy(fontSize = 16.sp, lineHeight = 20.sp, color = c.text1))
                Mono(if (allowed) "ALLOWED" else p.need, color = if (allowed) c.accent else c.text3, tracking = 1.2f)
            }
            Spacer(Modifier.width(8.dp))
            Row(
                Modifier.width(108.dp).height(44.dp).clip(Shapes.pill)
                    .background(if (allowed) c.accent.copy(alpha = 0.12f) else c.bg3)
                    .clickable(enabled = !allowed, role = Role.Button, onClick = onAllow)
                    .semantics { contentDescription = if (allowed) "${p.title} allowed" else "Allow ${p.title.lowercase()}" }
                    .testTag("perm-${p.key}"),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (allowed) {
                    Icon(Icons.Outlined.Check, contentDescription = null, tint = c.accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                }
                BasicText(
                    if (allowed) "Allowed" else "Allow",
                    style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = if (allowed) c.accent else c.text1),
                )
            }
        }
        BasicText(p.body, style = Pitwall.type.callout.copy(lineHeight = 20.sp, color = c.text3))
    }
}
