package app.bliss.mobile

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Emoji by category, in WhatsApp's order. */
internal val emojiCategories: List<Pair<String, List<String>>> = listOf(
    "😀" to "Smileys & people",
    "🐻" to "Animals & nature",
    "🍔" to "Food & drink",
    "⚽" to "Activity",
    "🚗" to "Travel & places",
    "💡" to "Objects",
    "❤️" to "Symbols",
    "🏳️" to "Flags",
).zip(listOf(
    "😀 😃 😄 😁 😆 😅 😂 🤣 🥲 🥹 ☺️ 😊 😇 🙂 🙃 😉 😌 😍 🥰 😘 😗 😙 😚 😋 😛 😝 😜 🤪 🤨 🧐 🤓 😎 🥸 🤩 🥳 🙂‍↕️ 😏 😒 🙂‍↔️ 😞 😔 😟 😕 🙁 ☹️ 😣 😖 😫 😩 🥺 😢 😭 😮‍💨 😤 😠 😡 🤬 🤯 😳 🥵 🥶 😱 😨 😰 😥 😓 🫣 🤗 🫡 🤔 🫢 🤭 🤫 🤥 😶 😶‍🌫️ 😐 😑 😬 🫨 🫠 🙄 😯 😦 😧 😮 😲 🥱 😴 🤤 😪 😵 😵‍💫 🫥 🤐 🥴 🤢 🤮 🤧 😷 🤒 🤕 🤑 🤠 😈 👿 👹 👺 🤡 💩 👻 💀 ☠️ 👽 👾 🤖 🎃 😺 😸 😹 😻 😼 😽 🙀 😿 😾 👋 🤚 🖐️ ✋ 🖖 👌 🤌 🤏 ✌️ 🤞 🫰 🤟 🤘 🤙 👈 👉 👆 🖕 👇 ☝️ 🫵 👍 👎 ✊ 👊 🤛 🤜 👏 🙌 🫶 👐 🤲 🤝 🙏 ✍️ 💅 🤳 💪 🦾 🦵 🦶 👂 👃 🧠 🫀 🫁 🦷 🦴 👀 👁️ 👅 👄 🫦 👶 🧒 👦 👧 🧑 👱 👨 🧔 👩 🧓 👴 👵 🙍 🙎 🙅 🙆 💁 🙋 🧏 🙇 🤦 🤷 👮 🕵️ 💂 🥷 👷 🫅 🤴 👸 👳 👲 🧕 🤵 👰 🤰 🫄 🤱 👼 🎅 🤶 🦸 🦹 🧙 🧚 🧛 🧜 🧝 🧞 🧟 🧌 💆 💇 🚶 🧍 🧎 🏃 💃 🕺 👯 🧖 🧗 🤺 🏇 ⛷️ 🏂 🏌️ 🏄 🚣 🏊 ⛹️ 🏋️ 🚴 🚵 🤸 🤼 🤽 🤾 🤹 🧘 🛀 🛌 👭 👫 👬 💏 💑 👪 🗣️ 👤 👥 🫂 👣".split(" "),
    "🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐻‍❄️ 🐨 🐯 🦁 🐮 🐷 🐽 🐸 🐵 🙈 🙉 🙊 🐒 🐔 🐧 🐦 🐤 🐣 🐥 🦆 🦅 🦉 🦇 🐺 🐗 🐴 🦄 🐝 🪱 🐛 🦋 🐌 🐞 🐜 🪰 🪲 🪳 🦟 🦗 🕷️ 🕸️ 🦂 🐢 🐍 🦎 🦖 🦕 🐙 🦑 🦐 🦞 🦀 🪼 🐡 🐠 🐟 🐬 🐳 🐋 🦈 🦭 🐊 🐅 🐆 🦓 🦍 🦧 🦣 🐘 🦛 🦏 🐪 🐫 🦒 🦘 🦬 🐃 🐂 🐄 🐎 🐖 🐏 🐑 🦙 🐐 🦌 🐕 🐩 🦮 🐕‍🦺 🐈 🐈‍⬛ 🪶 🐓 🦃 🦤 🦚 🦜 🦢 🦩 🕊️ 🐇 🦝 🦨 🦡 🦫 🦦 🦥 🐁 🐀 🐿️ 🦔 🐾 🐉 🐲 🌵 🎄 🌲 🌳 🌴 🪵 🌱 🌿 ☘️ 🍀 🎍 🪴 🎋 🍃 🍂 🍁 🪺 🪹 🍄 🐚 🪸 🪨 🌾 💐 🌷 🌹 🥀 🪷 🌺 🌸 🌼 🌻 🌞 🌝 🌛 🌜 🌚 🌕 🌖 🌗 🌘 🌑 🌒 🌓 🌔 🌙 🌎 🌍 🌏 🪐 💫 ⭐ 🌟 ✨ ⚡ ☄️ 💥 🔥 🌪️ 🌈 ☀️ 🌤️ ⛅ 🌥️ ☁️ 🌦️ 🌧️ ⛈️ 🌩️ 🌨️ ❄️ ☃️ ⛄ 🌬️ 💨 💧 💦 🫧 ☔ ☂️ 🌊".split(" "),
    "🍏 🍎 🍐 🍊 🍋 🍌 🍉 🍇 🍓 🫐 🍈 🍒 🍑 🥭 🍍 🥥 🥝 🍅 🍆 🥑 🥦 🥬 🥒 🌶️ 🫑 🌽 🥕 🫒 🧄 🧅 🥔 🍠 🫘 🥐 🥯 🍞 🥖 🥨 🧀 🥚 🍳 🧈 🥞 🧇 🥓 🥩 🍗 🍖 🦴 🌭 🍔 🍟 🍕 🫓 🥪 🥙 🧆 🌮 🌯 🫔 🥗 🥘 🫕 🥫 🍝 🍜 🍲 🍛 🍣 🍱 🥟 🦪 🍤 🍙 🍚 🍘 🍥 🥠 🥮 🍢 🍡 🍧 🍨 🍦 🥧 🧁 🍰 🎂 🍮 🍭 🍬 🍫 🍿 🍩 🍪 🌰 🥜 🍯 🥛 🍼 🫖 ☕ 🍵 🧃 🥤 🧋 🍶 🍺 🍻 🥂 🍷 🥃 🍸 🍹 🧉 🍾 🧊 🥄 🍴 🍽️ 🥣 🥡 🥢 🧂".split(" "),
    "⚽ 🏀 🏈 ⚾ 🥎 🎾 🏐 🏉 🥏 🎱 🪀 🏓 🏸 🏒 🏑 🥍 🏏 🪃 🥅 ⛳ 🪁 🏹 🎣 🤿 🥊 🥋 🎽 🛹 🛼 🛷 ⛸️ 🥌 🎿 🏆 🥇 🥈 🥉 🏅 🎖️ 🏵️ 🎗️ 🎫 🎟️ 🎪 🤹 🎭 🩰 🎨 🎬 🎤 🎧 🎼 🎹 🥁 🪘 🎷 🎺 🪗 🎸 🪕 🎻 🪈 🎲 ♟️ 🎯 🎳 🎮 🎰 🧩 🎉 🎊 🎈 🎁 🎀 🪅 🪩".split(" "),
    "🚗 🚕 🚙 🚌 🚎 🏎️ 🚓 🚑 🚒 🚐 🛻 🚚 🚛 🚜 🦯 🦽 🦼 🛴 🚲 🛵 🏍️ 🛺 🚨 🚔 🚍 🚘 🚖 🚡 🚠 🚟 🚃 🚋 🚞 🚝 🚄 🚅 🚈 🚂 🚆 🚇 🚊 🚉 ✈️ 🛫 🛬 🛩️ 💺 🛰️ 🚀 🛸 🚁 🛶 ⛵ 🚤 🛥️ 🛳️ ⛴️ 🚢 ⚓ 🪝 ⛽ 🚧 🚦 🚥 🚏 🗺️ 🗿 🗽 🗼 🏰 🏯 🏟️ 🎡 🎢 🎠 ⛲ ⛱️ 🏖️ 🏝️ 🏜️ 🌋 ⛰️ 🏔️ 🗻 🏕️ ⛺ 🛖 🏠 🏡 🏘️ 🏚️ 🏗️ 🏭 🏢 🏬 🏣 🏤 🏥 🏦 🏨 🏪 🏫 🏩 💒 🏛️ ⛪ 🕌 🕍 🛕 🕋 ⛩️ 🛤️ 🛣️ 🗾 🎑 🏞️ 🌅 🌄 🌠 🎇 🎆 🌇 🌆 🏙️ 🌃 🌌 🌉 🌁".split(" "),
    "⌚ 📱 📲 💻 ⌨️ 🖥️ 🖨️ 🖱️ 🖲️ 🕹️ 🗜️ 💽 💾 💿 📀 📼 📷 📸 📹 🎥 📽️ 🎞️ 📞 ☎️ 📟 📠 📺 📻 🎙️ 🎚️ 🎛️ 🧭 ⏱️ ⏲️ ⏰ 🕰️ ⌛ ⏳ 📡 🔋 🪫 🔌 💡 🔦 🕯️ 🪔 🧯 🛢️ 💸 💵 💴 💶 💷 🪙 💰 💳 💎 ⚖️ 🪜 🧰 🪛 🔧 🔨 ⚒️ 🛠️ ⛏️ 🪚 🔩 ⚙️ 🪤 🧱 ⛓️ 🧲 🔫 💣 🧨 🪓 🔪 🗡️ ⚔️ 🛡️ 🚬 ⚰️ 🪦 ⚱️ 🏺 🔮 📿 🧿 🪬 💈 ⚗️ 🔭 🔬 🕳️ 🩹 🩺 🩻 💊 💉 🩸 🧬 🦠 🧫 🧪 🌡️ 🧹 🪠 🧺 🧻 🚽 🚰 🚿 🛁 🛀 🧼 🪥 🪒 🧽 🪣 🧴 🛎️ 🔑 🗝️ 🚪 🪑 🛋️ 🛏️ 🛌 🧸 🪆 🖼️ 🪞 🪟 🛍️ 🛒 🎁 🎈 🎏 🎀 🪄 🪅 🎊 🎉 🎎 🏮 🎐 🧧 ✉️ 📩 📨 📧 💌 📥 📤 📦 🏷️ 🪧 📪 📫 📬 📭 📮 📯 📜 📃 📄 📑 🧾 📊 📈 📉 🗒️ 🗓️ 📆 📅 🗑️ 📇 🗃️ 🗳️ 🗄️ 📋 📁 📂 🗂️ 🗞️ 📰 📓 📔 📒 📕 📗 📘 📙 📚 📖 🔖 🧷 🔗 📎 🖇️ 📐 📏 🧮 📌 📍 ✂️ 🖊️ 🖋️ ✒️ 🖌️ 🖍️ 📝 ✏️ 🔍 🔎 🔏 🔐 🔒 🔓".split(" "),
    "❤️ 🩷 🧡 💛 💚 💙 🩵 💜 🖤 🩶 🤍 🤎 💔 ❤️‍🔥 ❤️‍🩹 ❣️ 💕 💞 💓 💗 💖 💘 💝 💟 ☮️ ✝️ ☪️ 🕉️ ☸️ ✡️ 🔯 🕎 ☯️ ☦️ 🛐 ⛎ ♈ ♉ ♊ ♋ ♌ ♍ ♎ ♏ ♐ ♑ ♒ ♓ 🆔 ⚛️ 🉑 ☢️ ☣️ 📴 📳 🈶 🈚 🈸 🈺 🈷️ ✴️ 🆚 💮 🉐 ㊙️ ㊗️ 🈴 🈵 🈹 🈲 🅰️ 🅱️ 🆎 🆑 🅾️ 🆘 ❌ ⭕ 🛑 ⛔ 📛 🚫 💯 💢 ♨️ 🚷 🚯 🚳 🚱 🔞 📵 🚭 ❗ ❕ ❓ ❔ ‼️ ⁉️ 🔅 🔆 〽️ ⚠️ 🚸 🔱 ⚜️ 🔰 ♻️ ✅ 🈯 💹 ❇️ ✳️ ❎ 🌐 💠 Ⓜ️ 🌀 💤 🏧 🚾 ♿ 🅿️ 🛗 🈳 🈂️ 🛂 🛃 🛄 🛅 🚹 🚺 🚼 ⚧️ 🚻 🚮 🎦 📶 🈁 🔣 ℹ️ 🔤 🔡 🔠 🆖 🆗 🆙 🆒 🆕 🆓 0️⃣ 1️⃣ 2️⃣ 3️⃣ 4️⃣ 5️⃣ 6️⃣ 7️⃣ 8️⃣ 9️⃣ 🔟 🔢 #️⃣ *️⃣ ⏏️ ▶️ ⏸️ ⏯️ ⏹️ ⏺️ ⏭️ ⏮️ ⏩ ⏪ ⏫ ⏬ ◀️ 🔼 🔽 ➡️ ⬅️ ⬆️ ⬇️ ↗️ ↘️ ↙️ ↖️ ↕️ ↔️ ↪️ ↩️ ⤴️ ⤵️ 🔀 🔁 🔂 🔄 🔃 🎵 🎶 ➕ ➖ ➗ ✖️ 🟰 ♾️ 💲 💱 ™️ ©️ ®️ 〰️ ➰ ➿ 🔚 🔙 🔛 🔝 🔜 ✔️ ☑️ 🔘 🔴 🟠 🟡 🟢 🔵 🟣 ⚫ ⚪ 🟤 🔺 🔻 🔸 🔹 🔶 🔷 🔳 🔲 ▪️ ▫️ ◾ ◽ ◼️ ◻️ 🟥 🟧 🟨 🟩 🟦 🟪 ⬛ ⬜ 🟫 🔈 🔇 🔉 🔊 🔔 🔕 📣 📢 💬 💭 🗯️ ♠️ ♣️ ♥️ ♦️ 🃏 🎴 🀄".split(" "),
    "🏳️ 🏴 🏁 🚩 🏳️‍🌈 🏳️‍⚧️ 🇮🇳 🇦🇪 🇸🇦 🇶🇦 🇰🇼 🇴🇲 🇧🇭 🇺🇸 🇬🇧 🇨🇦 🇦🇺 🇳🇿 🇮🇪 🇩🇪 🇫🇷 🇪🇸 🇮🇹 🇵🇹 🇳🇱 🇧🇪 🇨🇭 🇦🇹 🇸🇪 🇳🇴 🇩🇰 🇫🇮 🇵🇱 🇷🇺 🇺🇦 🇹🇷 🇬🇷 🇪🇬 🇿🇦 🇳🇬 🇰🇪 🇯🇵 🇰🇷 🇨🇳 🇭🇰 🇹🇼 🇸🇬 🇲🇾 🇮🇩 🇹🇭 🇻🇳 🇵🇭 🇵🇰 🇧🇩 🇱🇰 🇳🇵 🇧🇷 🇦🇷 🇲🇽 🇨🇴 🇨🇱 🇵🇪".split(" "),
)).map { (head, list) -> head.second to list }

private const val RECENT_KEY = "recent"

private fun recentEmoji(context: Context): List<String> =
    context.getSharedPreferences("bliss-emoji", Context.MODE_PRIVATE).getString(RECENT_KEY, "").orEmpty()
        .split(' ').filter { it.isNotBlank() }

internal fun forgetRecentEmoji(context: Context) =
    context.getSharedPreferences("bliss-emoji", Context.MODE_PRIVATE).edit().remove(RECENT_KEY).apply()

private fun rememberEmoji(context: Context, symbol: String) {
    val next = (listOf(symbol) + recentEmoji(context).filter { it != symbol }).take(32)
    context.getSharedPreferences("bliss-emoji", Context.MODE_PRIVATE).edit().putString(RECENT_KEY, next.joinToString(" ")).apply()
}

/** Removes the last character the user sees (a whole emoji, not half a surrogate pair). */
internal fun dropLastGrapheme(text: String): String {
    if (text.isEmpty()) return text
    val it = java.text.BreakIterator.getCharacterInstance()
    it.setText(text)
    val end = it.last()
    val start = it.previous()
    return if (start == java.text.BreakIterator.DONE) "" else text.substring(0, start) + text.substring(end)
}

/**
 * WhatsApp-style expression panel: sits where the keyboard was, stays open while you pick,
 * with Emoji, GIF and Sticker tabs along the bottom.
 */
@Composable
internal fun ExpressionPanel(chat: Chat, model: BlissModel, tab: Int, height: androidx.compose.ui.unit.Dp,
                             onTab: (Int) -> Unit, insert: (String) -> Unit, backspace: () -> Unit,
                             attached: () -> Unit) {
    val context = LocalContext.current
    val api = remember { runCatching { model.callApi() }.getOrNull() }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().height(height).background(colors.surfaceContainerLow)) {
        HorizontalDivider(color = edge)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                0 -> EmojiGrid(context, insert)
                1 -> if (api != null) StickerGrid(chat, model, api, attached)
                else -> if (api != null) GifGrid(chat, model, api, attached)
            }
        }
        HorizontalDivider(color = edge)
        Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            listOf("Emoji" to "", "GIF" to "GIF", "Stickers" to "").forEachIndexed { index, (label, glyph) ->
                val selected = index == when (tab) { 0 -> 0; 2 -> 1; else -> 2 }
                val target = when (index) { 0 -> 0; 1 -> 2; else -> 1 }
                Box(Modifier.padding(horizontal = 6.dp).clip(RoundedCornerShape(16.dp))
                    .background(if (selected) colors.secondaryContainer else Color.Transparent)
                    .clickable(onClickLabel = label) { onTab(target) }.padding(horizontal = 14.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center) {
                    val ink = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant
                    if (index == 1) Text(glyph, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = ink)
                    else Glyph(if (index == 0) R.drawable.ic_smile else R.drawable.ic_sticker, size = 20, color = ink)
                }
            }
            Spacer(Modifier.weight(1f))
            if (tab == 0) Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClickLabel = "Backspace", onClick = backspace),
                contentAlignment = Alignment.Center) {
                Text("⌫", fontSize = 22.sp, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun PanelHeading(text: String) {
    Text(text, Modifier.padding(start = 6.dp, top = 10.dp, bottom = 4.dp),
        style = webType.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun EmojiGrid(context: Context, insert: (String) -> Unit) {
    var recent by remember { mutableStateOf(recentEmoji(context)) }
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val sections = remember(recent) {
        (if (recent.isEmpty()) emptyList() else listOf("Recent" to recent)) + emojiCategories
    }
    // Index of each section header in the grid, for the category bar.
    val starts = remember(sections) {
        var at = 0
        sections.map { (_, list) -> at.also { at += list.size + 1 } }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly) {
            val current by remember { derivedStateOf { starts.indexOfLast { it <= grid.firstVisibleItemIndex }.coerceAtLeast(0) } }
            sections.forEachIndexed { i, (name, list) ->
                Box(Modifier.size(34.dp).clip(CircleShape)
                    .background(if (i == current) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                    .clickable(onClickLabel = name) { scope.launch { grid.scrollToItem(starts[i]) } },
                    contentAlignment = Alignment.Center) {
                    Text(if (name == "Recent") "🕘" else list.first(), fontSize = 17.sp)
                }
            }
        }
        LazyVerticalGrid(GridCells.Adaptive(44.dp), Modifier.fillMaxSize().padding(horizontal = 6.dp), state = grid) {
            sections.forEach { (name, list) ->
                item(span = { GridItemSpan(maxLineSpan) }, key = "h:$name") {
                    Text(name, Modifier.padding(start = 6.dp, top = 10.dp, bottom = 4.dp),
                        style = webType.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(list, key = { "$name:$it" }) { symbol ->
                    Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = symbol) {
                        insert(symbol)
                        rememberEmoji(context, symbol)
                    }, contentAlignment = Alignment.Center) {
                        Text(symbol, fontSize = 27.sp)
                    }
                }
            }
        }
        // Recents update when the panel next opens, so the grid doesn't jump under your finger.
        DisposableEffect(Unit) { onDispose { recent = recentEmoji(context) } }
    }
}

@Composable
private fun StickerGrid(chat: Chat, model: BlissModel, api: BlissApi, attached: () -> Unit) {
    var saved by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(Unit) { saved = withContext(Dispatchers.IO) { runCatching { api.stickers() }.getOrDefault(emptyList()) } }
    val list = saved.orEmpty()
    LazyVerticalGrid(GridCells.Adaptive(76.dp), Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
        if (list.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { PanelHeading("Saved") }
            items(list) { id ->
                LibraryTile(id, "Sticker", { api.libraryFile(id, false) }) { attached(); model.attachLibrary(chat, "sticker", id) }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { PanelHeading("Emoji stickers") }
        items(stickerSymbols) { symbol ->
            Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Send $symbol sticker") {
                attached(); model.attachLibrary(chat, "sticker", symbol, true)
            }, contentAlignment = Alignment.Center) { Text(symbol, fontSize = 46.sp) }
        }
    }
}

@Composable
private fun GifGrid(chat: Chat, model: BlissModel, api: BlissApi, attached: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf("") }
    var gifs by remember { mutableStateOf(emptyList<GifChoice>()) }
    var notice by remember { mutableStateOf("") }
    // Search as you type, like WhatsApp, after a short pause.
    LaunchedEffect(query) {
        delay(450)
        submitted = query.trim()
    }
    LaunchedEffect(submitted) {
        // Keep the current results on screen until the new ones arrive: no flash of an empty grid.
        if (gifs.isEmpty()) notice = "Searching…"
        try {
            gifs = withContext(Dispatchers.IO) { api.gifs(submitted) }
            notice = if (gifs.isEmpty()) "No results" else ""
        } catch (e: MessagingError) { notice = e.detail }
        catch (e: ApiFailure) { notice = if (e.status == 404) "GIFs are turned off on this server." else "GIFs unavailable." }
        catch (_: java.io.IOException) { notice = "Could not reach the GIF provider." }
    }
    Column(Modifier.fillMaxSize()) {
        WebInput(query, "Search GIFs", Modifier.fillMaxWidth().padding(8.dp), icon = R.drawable.ic_search,
            search = { submitted = query.trim() }) { query = it }
        if (notice.isNotEmpty()) Text(notice, Modifier.padding(horizontal = 16.dp), color = subtle)
        LazyVerticalGrid(GridCells.Adaptive(110.dp), Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
            items(gifs) { gif ->
                LibraryTile(gif.id, gif.title.ifBlank { "GIF" }, { api.gifPreview(gif.preview) }) { attached(); model.attachLibrary(chat, "gif", gif.id) }
            }
        }
    }
}
