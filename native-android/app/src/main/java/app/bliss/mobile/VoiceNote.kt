package app.bliss.mobile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** A voice note like WhatsApp: play button and waveform; the inline player takes over once loaded. */
@Composable
internal fun VoiceNote(file: MediaInfo, playback: ByteArray?, enabled: Boolean, accent: Color, muted: Color,
                       play: () -> Unit, close: () -> Unit, save: () -> Unit) {
    Column(Modifier.widthIn(min = 220.dp, max = 280.dp)) {
        if (playback != null) InlinePlayer(playback, false, close, Modifier.fillMaxWidth())
        else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(accent)
                .clickable(enabled = enabled, onClickLabel = "Play voice message", onClick = play),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.PlayArrow, "Play voice message", tint = Color.White, modifier = Modifier.size(26.dp))
            }
            // A stable pseudo-waveform: the real samples aren't decrypted until playback.
            val bars = remember(file.name, file.size) {
                val seed = (file.name.hashCode() * 31 + file.size).toLong()
                List(28) { i -> 0.25f + (((seed shr (i % 24)) xor (i * 2654435761L)) and 0xff).toFloat() / 255f * 0.75f }
            }
            Canvas(Modifier.weight(1f).height(28.dp)) {
                val step = size.width / bars.size
                bars.forEachIndexed { i, h ->
                    val bar = size.height * h
                    drawRoundRect(muted, Offset(i * step + step * .2f, (size.height - bar) / 2),
                        Size(step * .6f, bar), CornerRadius(step))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(android.text.format.Formatter.formatShortFileSize(LocalContext.current, file.size.toLong()),
                Modifier.weight(1f).padding(start = 50.dp), color = muted, style = webType.labelSmall)
            Tool(R.drawable.ic_download, "Save voice message", enabled, 14, 28, muted, click = save)
        }
    }
}
