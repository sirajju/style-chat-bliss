package app.bliss.mobile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** The switch for hand effects and what each shape does. Used in Settings and in the camera's own sheet. */
@Composable
internal fun HandEffectsChoice(model: BlissModel, inset: androidx.compose.ui.unit.Dp = 12.dp) {
    val on by model.handEffects.collectAsStateWithLifecycle()
    val file by model.handModel.state.collectAsStateWithLifecycle()
    SettingsCard("Hand effects", inset) {
        SettingSwitch("Hand effects", when (val now = file) {
            is HandModel.Coming -> "Getting ready, ${now.percent}%"
            HandModel.Failed -> if (on) "Couldn’t download. Switch off and on to try again." else "Off"
            HandModel.Ready -> if (on) "Hold up a shape in the main button’s camera or a video call" else "Off"
            HandModel.Missing -> if (on) "Ready after one download of 8 MB from Google, on Wi-Fi or when you open the camera" else "Off"
        }, on, true, R.drawable.ic_sparkles, model::setHandEffects)
    }
    Column(Modifier.padding(horizontal = inset, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        HandEffect.entries.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { row.forEach { EffectTile(it, Modifier.weight(1f)) }; if (row.size == 1) Spacer(Modifier.weight(1f)) }
        }
    }
    CardNote("In the main button’s camera and in video calls. In a call both of you see your effects; for their own hands the other person needs this on too. It uses more battery, but only while that camera is on. Your hands are recognised on this phone; no picture is sent anywhere for it.", inset = inset)
}

/** What an effect looks like; a tap plays it. */
@Composable
private fun EffectTile(effect: HandEffect, modifier: Modifier) {
    var plays by remember { mutableIntStateOf(0) }
    var at by remember { mutableFloatStateOf(STILL_AT) }
    LaunchedEffect(plays) {
        if (plays == 0) return@LaunchedEffect
        val start = withFrameNanos { it }
        do withFrameNanos { at = (it - start) / 1e9f } while (at < EFFECT_SECONDS)
        at = STILL_AT
    }
    Column(modifier) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.25f).clip(RoundedCornerShape(20.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF59666B), Color(0xFF2B3236))))
            .clickable(onClickLabel = "Play ${effect.label}") { plays++ }) {
            Canvas(Modifier.fillMaxSize()) { drawIntoCanvas { it.nativeCanvas.drawHandEffect(effect, at, size.width, size.height, .5f, .78f) } }
        }
        Text(effect.label, Modifier.padding(start = 4.dp, top = 8.dp), style = webType.bodyMedium.webLine(), fontWeight = FontWeight.SemiBold)
        Text(effect.shape, Modifier.padding(start = 4.dp), style = webType.bodySmall.webLine(), color = subtle)
    }
}

private const val STILL_AT = 1.05f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HandEffectsSheet(model: BlissModel, close: () -> Unit) =
    ModalBottomSheet(close, containerColor = MaterialTheme.colorScheme.background) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) { HandEffectsChoice(model, 0.dp) }
    }
