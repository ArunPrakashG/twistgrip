package com.arunprakashg.pitwall.designsystem

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

object Space {
    val xxs = 4.dp; val xs = 8.dp; val s = 12.dp; val m = 16.dp; val l = 20.dp
    val xl = 24.dp; val xxl = 32.dp; val x3 = 40.dp; val x4 = 56.dp
}

object Shapes {
    val chip = RoundedCornerShape(10.dp)
    val card = RoundedCornerShape(16.dp)
    val sheet = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    val pill = RoundedCornerShape(percent = 50)
}

object Touch {
    /** Anything the rider hits with a glove while the bike is on. */
    val cockpit = 56.dp
    val standard = 44.dp
    const val HOLD_TO_CONFIRM_MS = 1_200
}

object Motion {
    const val FAST = 90
    const val SHORT = 160
    const val MEDIUM = 240
    const val LONG = 400
    /** Live values glide between samples rather than jump. */
    const val STREAM = 300
    const val DIGIT_ROLL = 170

    val Standard = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val Out = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
    val Roll = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
    val Stream = LinearEasing
}
