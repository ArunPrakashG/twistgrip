package com.arunprakashg.pitwall.ui.groups

import android.graphics.Bitmap
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.groups.QrCode

/** The invite link as a code to hold up at a meeting point. Riders scan it with their phone's own camera. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InviteQrSheet(group: String, code: QrCode, onDismiss: () -> Unit) {
    val c = Pitwall.colors
    BrightWhileOpen()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.bg1,
        contentColor = c.text1,
    ) {
        Column(
            Modifier.keepScreenOn().fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp).testTag("invite-qr-sheet"),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BasicText(group, style = Pitwall.type.titleM.copy(color = c.text1, textAlign = TextAlign.Center))
            Spacer(Modifier.height(14.dp))
            // On its side the phone is short, and the whole code has to be on the screen to scan.
            val tall = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
            QrImage(code, "QR code to join $group", Modifier.widthIn(max = min(360.dp, tall * 0.6f)).fillMaxWidth().aspectRatio(1f).testTag("invite-qr-code"))
            Spacer(Modifier.height(14.dp))
            BasicText(
                "Riders scan this with their phone's camera to join. It works for 30 days, and anyone with a photo of it can use it until you turn off old invites.",
                style = Pitwall.type.callout.copy(color = c.text2, textAlign = TextAlign.Center),
            )
            Spacer(Modifier.height(16.dp))
            PillButton("Done", onDismiss, Modifier.fillMaxWidth().testTag("invite-qr-done"))
        }
    }
}

/** Always black on white with the four-module margin the standard asks for: some cameras can't read light on dark. */
@Composable
private fun QrImage(code: QrCode, says: String, modifier: Modifier = Modifier) {
    // One pixel per module, scaled up as one picture. Drawn as separate squares, light seams show between them
    // when the sheet settles on part of a pixel, and the code stops scanning.
    val picture = remember(code) {
        val side = code.size + 2 * MARGIN
        val pixels = IntArray(side * side) { i ->
            val x = i % side - MARGIN
            val y = i / side - MARGIN
            if (x in 0 until code.size && y in 0 until code.size && code.isDark(x, y)) Color.Black.toArgb() else Color.White.toArgb()
        }
        Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    Canvas(modifier.clip(Shapes.card).semantics { contentDescription = says }) {
        drawRect(Color.White)
        val side = (size.minDimension / picture.width).toInt().coerceAtLeast(1) * picture.width
        drawImage(
            picture,
            dstOffset = IntOffset(((size.width - side) / 2).toInt(), ((size.height - side) / 2).toInt()),
            dstSize = IntSize(side, side),
            filterQuality = FilterQuality.None,
        )
    }
}

private const val MARGIN = 4

/** Full brightness for this window only, so the code reads in the sun. It goes back when the sheet closes. */
@Composable
internal fun BrightWhileOpen() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val before = window.attributes.screenBrightness
        window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL }
        onDispose { window.attributes = window.attributes.apply { screenBrightness = before } }
    }
}
