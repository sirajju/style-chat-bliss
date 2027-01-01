package app.bliss.mobile

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Settings, Appearance: light or dark, the style and the colour of the whole app, and the text. The page itself changes as you pick. */
@Composable
internal fun AppearancePage(model: BlissModel, textSize: () -> Unit) {
    val mode by model.theme.collectAsStateWithLifecycle()
    val chatText by ChatText.setting.collectAsStateWithLifecycle()
    ThemePreview()
    SettingsCard("Brightness") {
        Row(Modifier.fillMaxWidth().padding(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ThemeMode.entries.forEach { option -> Segment(if (option == ThemeMode.System) "Automatic" else option.name, option == mode) { model.setTheme(option) } }
        }
    }
    SettingsCard("Style") {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AppStyle.entries.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { style -> StyleTile(style, style == Look.style, Modifier.weight(1f)) { model.setStyle(style) } }
                }
            }
        }
    }
    if (Look.style != AppStyle.Classic) {
        SettingsCard {
            SettingSwitch("Drawings on the home page", "The scene over your chats", Look.scenery, true, change = model::setScenery)
            SettingSwitch("Lively characters", "The one on the bar follows you, plays and brings new messages", Look.moving, true, change = model::setMoving)
        }
        SettingsCard("Chat wallpaper") {
            Row(Modifier.fillMaxWidth().padding(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StyleWall.entries.forEach { wall -> Segment(wall.label, wall == Look.wall) { model.setWall(wall) } }
            }
        }
        CardNote("A chat with its own wallpaper keeps it.")
    }
    SettingsCard("Colour") {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            paints.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth()) { row.forEach { choice -> Swatch(choice, choice === Look.paint, Modifier.weight(1f)) { model.setPaint(choice) } } }
            }
        }
    }
    CardNote("Colours the whole app. A chat with its own bubble colour keeps it.")
    val context = androidx.compose.ui.platform.LocalContext.current
    if (remember { Widgets.canAdd(context) }) {
        SettingsCard("Home screen widgets") {
            listOf(Triple(ChatsWidget::class.java, "Chats", "Four chats in a row"), Triple(FavouriteWidget::class.java, "Favourite person", "The last message, and buttons to write or call"),
                Triple(ReminderWidget::class.java, "Next reminder", "When, what and from whom"), Triple(SelfieWidget::class.java, "Selfie video", "One tap and you are filming")).forEach { (kind, name, what) ->
                SettingLink(null, name, what, true) { if (!Widgets.add(context, kind)) context.say("Your home screen can't add widgets from here.") }
            }
        }
        CardNote("With the app lock on they show no names and no messages. To pick the favourite person, use Add to home screen in the menu of their chat.")
    }
    SettingsCard {
        SettingSwitch("Pure black", "A black page in the dark look", Look.pureBlack, true, change = model::setPureBlack)
        SettingLink(null, "Text size and font", "${chatText.size.label} · ${chatText.font.label}", true, onClick = textSize)
    }
}

@Composable
private fun RowScope.Segment(label: String, on: Boolean, pick: () -> Unit) =
    Box(Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(13.dp)).background(if (on) teal else Color.Transparent)
        .selectable(on, role = Role.RadioButton, onClick = pick), contentAlignment = Alignment.Center) {
        Text(label, style = webType.labelLarge.webLine(), color = if (on) MaterialTheme.colorScheme.onPrimary else subtle, maxLines = 1)
    }

@Composable
private fun Swatch(choice: AppPaint, on: Boolean, modifier: Modifier, pick: () -> Unit) {
    val gap by animateDpAsState(if (on) 5.dp else 0.dp, label = "swatch")
    Column(modifier.clip(RoundedCornerShape(14.dp)).selectable(on, role = Role.RadioButton, onClick = pick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(52.dp).then(if (on) Modifier.border(2.dp, teal, CircleShape) else Modifier).padding(gap)
            .background(Brush.linearGradient(listOf(choice.bright, choice.deep)), CircleShape), contentAlignment = Alignment.Center) {
            if (on) Glyph(R.drawable.ic_check, size = 20, color = choice.onAccent)
        }
        Text(choice.name, Modifier.padding(top = 6.dp), style = webType.labelMedium.webLine(), maxLines = 1,
            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, color = if (on) MaterialTheme.colorScheme.onSurface else subtle)
    }
}

/** The chat list and a chat, small, in the colours of the moment. */
@Composable
internal fun ThemePreview() = Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp).clearAndSetSemantics {},
    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    val dark = night
    @Composable fun Page(color: Color, behind: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) =
        Box(Modifier.weight(1f).height(212.dp).clip(RoundedCornerShape(22.dp)).background(color).border(1.dp, edge, RoundedCornerShape(22.dp))) {
            if (behind != null) Box(Modifier.matchParentSize()) { behind() }
            Column(Modifier.fillMaxSize().padding(10.dp), content = content)
        }
    @Composable fun Line(width: Dp, color: Color, height: Dp = 6.dp) = Box(Modifier.size(width, height).background(color, CircleShape))
    Page(sidebar) {
        Text("Bliss", style = webText(15, 20, FontWeight.SemiBold).webLine(), color = MaterialTheme.colorScheme.onSurface)
        Row(Modifier.padding(top = 8.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.size(34.dp, 16.dp).background(teal, CircleShape))
            repeat(2) { Box(Modifier.size(34.dp, 16.dp).background(webCard, CircleShape).border(1.dp, edge, CircleShape)) }
        }
        listOf("Maya", "Leo", "Work").forEachIndexed { i, name ->
            val (fill, ink) = Look.avatarTint(name, dark)
            Row(Modifier.fillMaxWidth().height(34.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(24.dp).styled(Look.style, fill).background(fill, CircleShape), contentAlignment = Alignment.Center) { Text(name.take(1), style = webText(11, 14, FontWeight.Bold).webLine(), color = ink) }
                Column(Modifier.padding(start = 8.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Line(listOf(44, 36, 52)[i].dp, soft)
                    Line(listOf(66, 72, 48)[i].dp, faint.copy(alpha = .5f), 5.dp)
                }
                if (i < 2) Box(Modifier.size(14.dp).background(Look.lime2, CircleShape))
            }
        }
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth().height(30.dp).background(webCard, CircleShape).border(1.dp, edge, CircleShape),
            horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            Glyph(R.drawable.ic_messagecircle, size = 13, color = teal)
            Box(Modifier.size(26.dp).background(Look.limeBrush, CircleShape).padding(2.5.dp).background(if (dark) Look.lime1 else Look.ink, CircleShape),
                contentAlignment = Alignment.Center) { Glyph(R.drawable.ic_camera, size = 11, color = if (dark) Look.ink else Color.White) }
            Glyph(R.drawable.ic_phone, size = 13, color = faint)
        }
    }
    val wall = usualDesign()
    Page(if (dark) Night.canvas else Color.White, if (wall == 0) null else ({ Paper(wall / 6, Color.Transparent) })) {
        val own = Look.own(0, dark)
        @Composable fun Said(mine: Boolean, text: String) = Box(Modifier.fillMaxWidth().padding(bottom = 7.dp), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
            Text(text, Modifier.clip(RoundedCornerShape(13.dp)).background(if (mine) Color(own.bg) else webCard)
                .border(1.dp, if (mine) Color(own.border) else edge, RoundedCornerShape(13.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
                style = webText(12, 16).webLine(), color = if (mine) Color(own.fg) else MaterialTheme.colorScheme.onSurface)
        }
        Spacer(Modifier.weight(1f))
        Said(false, "Beach today?")
        Said(true, "Yes! At five")
        Said(false, "I'll bring snacks")
        Row(Modifier.padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.weight(1f).height(28.dp).background(webCard, CircleShape).border(1.dp, edge, CircleShape).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
                Line(40.dp, faint.copy(alpha = .5f), 5.dp)
            }
            Box(Modifier.size(28.dp).background(Look.limeBrush, CircleShape), contentAlignment = Alignment.Center) { Glyph(R.drawable.ic_send, size = 13, color = Look.limeInk) }
        }
    }
}
