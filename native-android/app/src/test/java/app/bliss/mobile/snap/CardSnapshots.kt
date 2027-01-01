package app.bliss.mobile.snap

import app.bliss.mobile.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import org.junit.Rule
import org.junit.Test

class CardSnapshots {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5, showSystemUi = false)

    @Test fun contactCard() = paparazzi.snapshot {
        BlissTheme(blissColors(false)) {
            Box(Modifier.background(MaterialTheme.colorScheme.background).padding(16.dp)) {
                androidx.compose.runtime.CompositionLocalProvider(LocalBubble provides bubbleTone(false, Look.redesignBubble)) {
                    CardBubble(MessageCard.Contact("Sirajudheen Mk", "", "person@example.com"), true, {}, "", SpanStyle())
                }
            }
        }
    }
}
