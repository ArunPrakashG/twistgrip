package com.arunprakashg.pitwall.ui.firstrun

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.ui.common.ModelPicker

/** Step 2: which bike it is. The choice sets the key, the names and what the app is allowed to send. */
@Composable
internal fun ModelStep(onBack: () -> Unit, onContinue: () -> Unit) {
    val c = Pitwall.colors
    val model by BikeRepository.model.collectAsState()
    Column(Modifier.fillMaxSize().background(c.bg0).statusBarsPadding().navigationBarsPadding().testTag("firstrun-model")) {
        StepHeader(2, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Spacer(Modifier.height(28.dp))
            StepTitle("Which bike is it?", "Twistgrip speaks the same Bluetooth language across TVS petrol bikes. This sets the details.")
            Spacer(Modifier.height(24.dp))
            Box(Modifier.padding(horizontal = 24.dp)) { ModelPicker() }
            Spacer(Modifier.height(16.dp))
            BasicText(
                "Not listed? Other petrol bikes need a capture from a real one first.",
                Modifier.padding(horizontal = 24.dp),
                style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 19.sp, color = c.text3),
            )
            Spacer(Modifier.height(20.dp))
        }
        Box(Modifier.padding(horizontal = 24.dp).padding(bottom = 20.dp)) {
            Cta("Continue with ${model.shortName}", onContinue, tag = "firstrun-model-continue")
        }
    }
}
