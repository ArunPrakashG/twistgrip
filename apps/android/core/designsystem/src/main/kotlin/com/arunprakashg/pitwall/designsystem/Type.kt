package com.arunprakashg.pitwall.designsystem

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** One variable font file per family; each role pins its own width and weight axes. */
@OptIn(ExperimentalTextApi::class)
private fun archivo(width: Float, weight: Int) = FontFamily(
    Font(
        R.font.archivo,
        weight = FontWeight(weight),
        variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.width(width)),
    ),
)

private val Display = archivo(width = 125f, weight = 800)
private val Heading = archivo(width = 112f, weight = 700)
private val Numerals = archivo(width = 66f, weight = 700)
private val Text = archivo(width = 100f, weight = 400)
private val TextStrong = archivo(width = 100f, weight = 600)
private val Label = archivo(width = 87f, weight = 600)

@Immutable
data class PitwallType(
    val titleL: TextStyle, val titleM: TextStyle,
    /** A screen's own title: Archivo a little narrower and lighter than [titleL], so longer titles fit. */
    val heading: TextStyle,
    val body: TextStyle, val bodyStrong: TextStyle, val callout: TextStyle,
    /** Uppercase-intended data labels: Archivo a little narrow and semibold, tracked out. */
    val label: TextStyle,
    val numL: TextStyle, val numM: TextStyle,
)

private const val TNUM = "tnum"

val DefaultType = PitwallType(
    titleL = TextStyle(fontFamily = Display, fontWeight = FontWeight(800), fontSize = 32.sp, lineHeight = 36.sp),
    titleM = TextStyle(fontFamily = Display, fontWeight = FontWeight(800), fontSize = 22.sp, lineHeight = 28.sp),
    heading = TextStyle(fontFamily = Heading, fontWeight = FontWeight.Bold, fontSize = 31.sp, lineHeight = 35.sp, letterSpacing = (-0.015).em),
    body = TextStyle(fontFamily = Text, fontSize = 16.sp, lineHeight = 24.sp),
    bodyStrong = TextStyle(fontFamily = TextStrong, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 24.sp),
    callout = TextStyle(fontFamily = Text, fontSize = 14.sp, lineHeight = 20.sp),
    label = TextStyle(fontFamily = Label, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.1.em),
    numL = TextStyle(fontFamily = Numerals, fontWeight = FontWeight.Bold, fontSize = 56.sp, lineHeight = 56.sp, fontFeatureSettings = TNUM),
    numM = TextStyle(fontFamily = Numerals, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 28.sp, fontFeatureSettings = TNUM),
)
