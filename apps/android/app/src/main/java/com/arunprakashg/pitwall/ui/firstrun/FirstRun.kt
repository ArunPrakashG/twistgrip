package com.arunprakashg.pitwall.ui.firstrun

import com.arunprakashg.pitwall.ui.cockpit.CockpitTheme
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import com.arunprakashg.pitwall.designsystem.Motion
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.ui.diagnostics.DiagnosticsScreen

private const val WELCOME = 0
private const val PERMISSIONS = 1
private const val MODEL = 2
private const val PAIRING = 3
private const val FIRST_CONTACT = 4
private const val PERSONALIZE = 5

/**
 * The first launch: welcome, permissions, which bike, pairing, a first look at the bike, then accent and name.
 * [onFinished] gets true when the rider chose the demo bike instead of pairing.
 */
@Composable
fun FirstRun(theme: CockpitTheme, onTheme: (CockpitTheme) -> Unit, onFinished: (demo: Boolean) -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(WELCOME) }
    var diagnostics by rememberSaveable { mutableStateOf(false) }
    // Pairing skipped: Back from Personalize returns to pairing, not to a first look at no bike.
    var skipped by rememberSaveable { mutableStateOf(false) }

    fun back() {
        when {
            diagnostics -> diagnostics = false
            step == PERSONALIZE && skipped -> step = PAIRING
            step > WELCOME -> step -= 1
        }
    }
    BackHandler(enabled = diagnostics || step > WELCOME) { back() }

    Box(Modifier.fillMaxSize().background(Pitwall.colors.bg0).semantics { testTagsAsResourceId = true }.testTag("firstrun")) {
        if (diagnostics) {
            DiagnosticsScreen(onBack = { diagnostics = false }, modifier = Modifier.statusBarsPadding().navigationBarsPadding())
        } else AnimatedContent(
            targetState = step,
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally(tween(Motion.LONG, easing = Motion.Out)) { it / 5 * dir } + fadeIn(tween(Motion.MEDIUM)))
                    .togetherWith(slideOutHorizontally(tween(Motion.LONG, easing = Motion.Out)) { -it / 5 * dir } + fadeOut(tween(Motion.SHORT)))
            },
            label = "firstrun",
        ) { s ->
            when (s) {
                WELCOME -> Box(Modifier.testTag("firstrun-welcome")) {
                    WelcomeStep(onPair = { step = PERMISSIONS }, onDemo = { onFinished(true) })
                }
                PERMISSIONS -> PermissionsStep(onBack = ::back, onContinue = { step = MODEL })
                MODEL -> ModelStep(onBack = ::back, onContinue = { step = PAIRING })
                PAIRING -> PairingStep(
                    step = 3, onBack = ::back,
                    onDone = { skipped = false; step = FIRST_CONTACT },
                    onSkip = { skipped = true; step = PERSONALIZE },
                )
                FIRST_CONTACT -> FirstContactStep(onBack = ::back, onNext = { step = PERSONALIZE }, onDiagnostics = { diagnostics = true })
                else -> PersonalizeStep(step = 5, theme = theme, onTheme = onTheme, onBack = ::back, onDone = { onFinished(false) })
            }
        }
    }
}
