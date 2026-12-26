package com.arunprakashg.pitwall.ui.common

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes

// Grouped-list pieces shared by the Cluster and Settings screens, shaped like the canvas boards.

/** From this text size, words that sit side by side at the usual size go under each other. */
@Composable internal fun largeText() = LocalDensity.current.fontScale >= 1.3f

@Composable internal fun rowTitle() = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, lineHeight = 20.sp, color = Pitwall.colors.text1)
@Composable internal fun rowSub() = Pitwall.type.callout.copy(fontSize = 12.sp, lineHeight = 16.sp, color = Pitwall.colors.text3)

@Composable
internal fun SectionHeader(text: String, color: Color = Pitwall.colors.text3) {
    Spacer(Modifier.height(32.dp))
    BasicText(text, Modifier.padding(start = 8.dp, bottom = 8.dp), style = Pitwall.type.label.copy(fontSize = 10.sp, letterSpacing = 1.4.sp, color = color))
}

@Composable
internal fun GroupCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Pitwall.colors.bg1).padding(horizontal = 16.dp),
        content = content,
    )
}

@Composable
internal fun RowDivider() = Box(Modifier.fillMaxWidth().height(1.dp).background(Pitwall.colors.bg2))

@Composable
internal fun TextEntry(value: String, onChange: (String) -> Unit, placeholder: String, tag: String) {
    val c = Pitwall.colors
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = Pitwall.type.body.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = c.text1),
        cursorBrush = SolidColor(c.accent),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(14.dp)).background(c.bg2).testTag(tag),
        decorationBox = { inner ->
            Box(Modifier.padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) BasicText(placeholder, style = Pitwall.type.body.copy(fontSize = 17.sp, color = c.text4))
                inner()
            }
        },
    )
}

@Composable
internal fun SwitchRow(
    title: String, subtitle: String?, checked: Boolean, tag: String,
    first: Boolean = false, enabled: Boolean = true, icon: ImageVector? = null, badge: String? = null,
    value: (@Composable () -> Unit)? = null, quote: String? = null, onChange: (Boolean) -> Unit,
) {
    if (!first) RowDivider()
    Switchable(title, subtitle, checked, tag, enabled = enabled, icon = icon, badge = badge, modifier = Modifier.heightIn(min = 64.dp), value = value, quote = quote, onChange = onChange)
}

/** Title, optional line under it, and a switch; the whole row toggles, but for a [value] with a tap of its own. [quote] is what it says out loud. */
@Composable
internal fun Switchable(
    title: String, subtitle: String?, checked: Boolean, tag: String,
    modifier: Modifier = Modifier, enabled: Boolean = true, track: Color = Pitwall.colors.accentFill,
    icon: ImageVector? = null, badge: String? = null, value: (@Composable () -> Unit)? = null, quote: String? = null, onChange: (Boolean) -> Unit,
) {
    val c = Pitwall.colors
    val x by animateFloatAsState(if (checked) 20f else 0f, tween(160), label = "knob")
    Row(
        modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .alpha(if (enabled) 1f else 0.4f).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { IconTile(icon); Spacer(Modifier.width(14.dp)) }
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            BasicText(title, style = rowTitle())
            // Its own line, so a long title and the badge never squeeze each other into a column of letters.
            if (badge != null) BasicText(badge, style = Pitwall.type.label.copy(fontSize = 10.sp, color = c.warn), maxLines = 1, softWrap = false)
            if (subtitle != null) BasicText(subtitle, style = rowSub())
            if (quote != null) BasicText(quote, Modifier.padding(top = 4.dp), style = rowSub().copy(color = c.accent))
        }
        if (value != null) { Spacer(Modifier.width(8.dp)); value() }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.size(52.dp, 32.dp).clip(Shapes.pill).background(if (checked) track else c.bg4).padding(3.dp)) {
            Box(Modifier.offset(x = x.dp).size(26.dp).clip(CircleShape).background(if (checked) c.onAccent else c.text2))
        }
    }
}

/** A setting's value. Tapping steps it to the next one; [name] says what it belongs to when it's read out. */
@Composable
internal fun ValuePill(text: String, name: String, tag: String, off: Boolean = false, onTap: () -> Unit) {
    val c = Pitwall.colors
    Box(
        Modifier.clip(Shapes.pill).background(c.bg3).clickable(role = Role.Button, onClickLabel = "Change", onClick = onTap)
            .semantics { contentDescription = "$name: $text" }.testTag(tag)
            .heightIn(min = 36.dp).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = Pitwall.type.bodyStrong.copy(fontSize = 13.sp, color = if (off) c.text3 else c.text1, fontFeatureSettings = "tnum"), maxLines = 1)
    }
}

/** Title, a line under it and a [ValuePill], for a setting without a switch. */
@Composable
internal fun ValueRow(title: String, subtitle: String?, text: String, tag: String, off: Boolean = false, first: Boolean = false, onTap: () -> Unit) {
    if (!first) RowDivider()
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            BasicText(title, style = rowTitle())
            if (subtitle != null) BasicText(subtitle, style = rowSub())
        }
        Spacer(Modifier.width(12.dp))
        ValuePill(text, title, tag, off, onTap)
    }
}

/** A 40 dp rounded tile holding a row's icon. */
@Composable
internal fun IconTile(icon: ImageVector, tint: Color = Pitwall.colors.text2, background: Color = Pitwall.colors.bg2, status: Status? = null) {
    Box {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(background), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        }
        if (status != null) StatusDot(status, Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp))
    }
}

/** Where something stands, for the dot on a row's icon. The row's own words say it too, so colour is never the only sign. */
enum class Status(val said: String) { On("On"), NeedsYou("Needs you"), Off("Off") }

/** A 12 dp dot: filled lime for on, filled amber for needs you, an outline for off. */
@Composable
internal fun StatusDot(status: Status, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val ring = Modifier.size(12.dp).clip(CircleShape)
    when (status) {
        Status.On -> Box(modifier.then(ring).background(c.bg1).padding(2.dp).clip(CircleShape).background(c.accent))
        Status.NeedsYou -> Box(modifier.then(ring).background(c.bg1).padding(2.dp).clip(CircleShape).background(c.warn))
        Status.Off -> Box(modifier.then(ring).background(c.bg1).padding(2.dp).border(2.dp, c.text4, CircleShape))
    }
}

/** A row that opens another screen: icon, title, line under it, chevron. */
@Composable
internal fun NavRow(
    title: String, subtitle: String?, icon: ImageVector?, tag: String, onClick: () -> Unit,
    first: Boolean = false, titleColor: Color = Pitwall.colors.text1, trailing: String? = null, chevron: Boolean = true,
    trailingColor: Color = Pitwall.colors.text3, status: Status? = null, iconTint: Color = Pitwall.colors.text2,
) {
    val c = Pitwall.colors
    // With large text the words at the end go under the title, which would otherwise break in the middle of a word.
    val large = largeText()
    val trailingStyle = Pitwall.type.label.copy(fontSize = 10.sp, color = trailingColor)
    if (!first) RowDivider()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button, onClick = onClick)
            .then(if (status != null) Modifier.semantics { stateDescription = status.said } else Modifier)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { IconTile(icon, tint = iconTint, status = status); Spacer(Modifier.width(14.dp)) }
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            BasicText(title, style = rowTitle().copy(color = titleColor))
            if (subtitle != null) BasicText(subtitle, style = rowSub())
            if (trailing != null && large) BasicText(trailing, Modifier.padding(top = 2.dp), style = trailingStyle)
        }
        if (trailing != null && !large) BasicText(trailing, Modifier.padding(start = 8.dp), style = trailingStyle)
        if (chevron) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = c.text4)
    }
}
