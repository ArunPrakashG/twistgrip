package com.arunprakashg.pitwall.designsystem

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** Night Circuit palette. Raw values; screens read [PitwallColors] via [Pitwall.colors]. */
object Palette {
    // Night surfaces and text
    val Bg0 = Color(0xFF07080B); val Bg1 = Color(0xFF0F1014); val Bg2 = Color(0xFF18191D)
    val Bg3 = Color(0xFF23252A); val Bg4 = Color(0xFF33353B)
    val Tx1 = Color(0xFFF4F5F8); val Tx2 = Color(0xFFBABEC6); val Tx3 = Color(0xFF8E929B); val Tx4 = Color(0xFF656971)

    // Signals (night)
    val Volt = Color(0xFFD0FA40); val Amber = Color(0xFFFFB02B); val Red = Color(0xFFFC4B44)
    val Coolant = Color(0xFF53B5F0); val Orange = Color(0xFFFF8127)
    val InkOnFill = Color(0xFF0B0C08)

    // Sunlight surfaces, text and signal inks (>= 4.5:1 on paper)
    val Paper0 = Color(0xFFF7F7F3); val Paper1 = Color(0xFFFFFFFF); val Paper2 = Color(0xFFEBECE6)
    val Ink1 = Color(0xFF101215); val Ink2 = Color(0xFF4A4D54); val Ink3 = Color(0xFF656970)
    val VoltInk = Color(0xFF517700); val AmberInk = Color(0xFF9F5700); val RedInk = Color(0xFFCC2827)
    val CoolantInk = Color(0xFF0A6A9C)
}

/** Rider-chosen accent. Amber and red are warnings and never change with it. */
enum class Accent(val night: Color, val sunlight: Color) {
    Volt(Palette.Volt, Palette.VoltInk),
    Ignition(Color(0xFFFF8127), Color(0xFFA84A00)),
    Ice(Color(0xFF63E5FF), Color(0xFF00708A)),
    Chrome(Color(0xFFD2D8DF), Color(0xFF4A5560)),
}

@Immutable
data class PitwallColors(
    val isNight: Boolean,
    val bg0: Color, val bg1: Color, val bg2: Color, val bg3: Color, val bg4: Color,
    val text1: Color, val text2: Color, val text3: Color, val text4: Color,
    /** Accent used as text, strokes and gauge fill. */
    val accent: Color,
    /** Accent used as a solid fill behind [onAccent] text. */
    val accentFill: Color,
    val onAccent: Color,
    val ok: Color, val warn: Color, val danger: Color, val coolant: Color,
)

fun nightColors(accent: Accent = Accent.Volt) = PitwallColors(
    isNight = true,
    bg0 = Palette.Bg0, bg1 = Palette.Bg1, bg2 = Palette.Bg2, bg3 = Palette.Bg3, bg4 = Palette.Bg4,
    text1 = Palette.Tx1, text2 = Palette.Tx2, text3 = Palette.Tx3, text4 = Palette.Tx4,
    accent = accent.night, accentFill = accent.night, onAccent = Palette.InkOnFill,
    ok = Palette.Volt, warn = Palette.Amber, danger = Palette.Red, coolant = Palette.Coolant,
)

fun sunlightColors(accent: Accent = Accent.Volt) = PitwallColors(
    isNight = false,
    bg0 = Palette.Paper0, bg1 = Palette.Paper1, bg2 = Palette.Paper2, bg3 = Color(0xFFDFE0D9), bg4 = Color(0xFFC9CBC3),
    text1 = Palette.Ink1, text2 = Palette.Ink2, text3 = Palette.Ink3, text4 = Color(0xFF8A8D93),
    accent = accent.sunlight, accentFill = accent.night, onAccent = Palette.InkOnFill,
    ok = Palette.VoltInk, warn = Palette.AmberInk, danger = Palette.RedInk, coolant = Palette.CoolantInk,
)
