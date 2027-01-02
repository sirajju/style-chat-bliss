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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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

internal fun recentEmoji(context: Context): List<String> =
    context.getSharedPreferences("bliss-emoji", Context.MODE_PRIVATE).getString(RECENT_KEY, "").orEmpty()
        .split(' ').filter { it.isNotBlank() }

internal fun forgetRecentEmoji(context: Context) =
    context.getSharedPreferences("bliss-emoji", Context.MODE_PRIVATE).edit().remove(RECENT_KEY).apply()

internal fun rememberEmoji(context: Context, symbol: String) {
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
                             attached: () -> Unit, /** The keyboard is open for a search in here. */ typing: Boolean = false) {
    val context = LocalContext.current
    val api = remember { runCatching { model.callApi() }.getOrNull() }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)).background(colors.surfaceContainerLow)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                0 -> EmojiGrid(context, typing, insert = insert)
                1 -> if (api != null) StickerGrid(chat, model, api, attached)
                else -> if (api != null) GifGrid(chat, model, api, attached)
            }
        }
        // While an emoji is looked up, the results need the room.
        if (typing && tab == 0) return@Column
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

/** Every emoji for a reaction, in the keyboard's place. */
@Composable
internal fun ReactionPanel(height: androidx.compose.ui.unit.Dp, typing: Boolean, close: () -> Unit, pick: (String) -> Unit) =
    Column(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        EmojiGrid(LocalContext.current, typing, close, pick)
    }

/** How tall the panel is while the keyboard is open under it: the search box and one row of emoji. */
internal val EMOJI_SEARCH = 118.dp

@Composable
private fun EmojiCell(symbol: String, modifier: Modifier = Modifier, pick: () -> Unit) =
    Box(modifier.clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = symbol, onClick = pick), contentAlignment = Alignment.Center) { Text(symbol, fontSize = 27.sp) }

@Composable
private fun EmojiGrid(context: Context, typing: Boolean, close: (() -> Unit)? = null, insert: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    val asked = query.trim()
    val found by produceState<Pair<String, List<String>>?>(null, asked) {
        value = if (asked.isEmpty()) null else withContext(Dispatchers.Default) { asked to emojiFound(loadEmojiNames(context), asked) }
    }
    fun pick(symbol: String) { insert(symbol); rememberEmoji(context, symbol) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = if (close == null && asked.isEmpty()) 12.dp else 4.dp, top = 12.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            WebInput(query, "Search emoji", Modifier.weight(1f), icon = R.drawable.ic_search, radius = 22, search = {}) { query = it.take(40) }
            if (close != null || asked.isNotEmpty()) Tool(R.drawable.ic_x, if (asked.isEmpty()) "Close" else "Clear search", size = 18, box = 44) { if (asked.isEmpty()) close?.invoke() else query = "" }
        }
        val hits = found
        when {
            asked.isNotEmpty() && hits == null -> Unit
            asked.isNotEmpty() && hits!!.second.isEmpty() -> Text("No emoji for \u201c${hits.first}\u201d", Modifier.padding(horizontal = 24.dp, vertical = 16.dp), style = webType.bodyMedium, color = subtle)
            // One row over the keyboard; what was used last until something is typed.
            typing -> androidx.compose.foundation.lazy.LazyRow(Modifier.fillMaxWidth().padding(vertical = 4.dp), contentPadding = PaddingValues(horizontal = 10.dp)) {
                val row = if (asked.isEmpty()) recentEmoji(context).ifEmpty { emojiCategories.first().second.take(24) } else hits!!.second
                items(row.size, key = { row[it] }) { EmojiCell(row[it], Modifier.size(48.dp)) { pick(row[it]) } }
            }
            asked.isNotEmpty() -> LazyVerticalGrid(GridCells.Adaptive(44.dp), Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 6.dp)) {
                items(hits!!.second, key = { it }) { EmojiCell(it, Modifier.aspectRatio(1f)) { pick(it) } }
            }
            // Not ::pick: two references to a local function count as equal, so the shelves kept the first
            // one with its old draft, and every emoji replaced the one before.
            else -> EmojiShelves(context) { pick(it) }
        }
    }
}

@Composable
private fun EmojiShelves(context: Context, pick: (String) -> Unit) {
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
                    EmojiCell(symbol, Modifier.aspectRatio(1f)) { pick(symbol) }
                }
            }
        }
        // Recents update when the panel next opens, so the grid doesn't jump under your finger.
        DisposableEffect(Unit) { onDispose { recent = recentEmoji(context) } }
    }
}

@Composable
private fun StickerGrid(chat: Chat, model: BlissModel, api: BlissApi, attached: () -> Unit) {
    // The saved list from last time shows at once; the server's list replaces it when it arrives.
    val owner = model.screen.collectAsStateWithLifecycle().value.account?.id.orEmpty()
    var saved by remember(owner) { mutableStateOf(model.cachedStickerIds(owner)) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload, owner) {
        val fresh = withContext(Dispatchers.IO) { runCatching { api.stickers() }.getOrNull() }
        if (fresh != null) { saved = fresh; if (owner.isNotEmpty()) model.rememberStickerIds(owner, fresh) }
    }
    val list = saved.orEmpty()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var importing by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    // Hold a favourite for its sheet: move it to the top, or remove it.
    var held by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<String?>(null) }
    val account = model.screen.collectAsStateWithLifecycle().value.account
    LaunchedEffect(account?.id) { account?.let { model.stickerUsage.load(it.id) } }
    val uses by model.stickerUsage.uses.collectAsStateWithLifecycle()
    val confirm by model.confirmStickers.collectAsStateWithLifecycle()
    var confirming by remember { mutableStateOf<StickerChoice?>(null) }
    fun send(choice: StickerChoice) { attached(); model.attachLibrary(chat, choice.kind, choice.id, choice.emoji) }
    fun pick(choice: StickerChoice) { if (confirm) confirming = choice else send(choice) }
    confirming?.let { choice ->
        ConfirmSendDialog(choice, { confirming = null }, remove = if (choice.emoji) null else { { confirming = null; removing = choice.id } }) {
            confirming = null; send(choice)
        }
    }
    held?.let { id ->
        StickerSheet(model, "saved:$id", null, { model.stickerBytes(id) }, send = { _, _ -> send(StickerChoice("sticker", id, "Sticker")) }, sendLabel = "Send",
            close = { held = null; saved = model.savedStickers.value })
    }
    removing?.let { id ->
        AlertDialog({ removing = null }, title = { Text("Remove this sticker?") },
            text = { Text("It is removed from your favourites. Chats that have it keep it.") },
            confirmButton = { androidx.compose.material3.TextButton({
                removing = null
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { runCatching { api.removeSticker(id) }.isSuccess }
                    if (ok) { model.stickerUsage.forget(id); model.forgetSticker(id) }
                    notice = if (ok) "Sticker removed" else "Couldn’t remove the sticker. Try again."
                    reload++
                }
            }) { Text("Remove") } },
            dismissButton = { androidx.compose.material3.TextButton({ removing = null }) { Text("Cancel") } })
    }
    // Import the stickers WhatsApp keeps on the phone: the system folder picker opens at WhatsApp's sticker folder.
    val pickFolder = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree == null || importing.isNotEmpty()) return@rememberLauncherForActivityResult
        notice = ""
        importing = "Reading folder…"
        scope.launch {
            notice = withContext(Dispatchers.IO) {
                try {
                    val files = stickerFiles(context, tree)
                    if (files.isEmpty()) "No stickers in this folder. Choose WhatsApp › Media › WhatsApp Stickers."
                    else importStickers(context, api, files) { done, total -> importing = "Importing $done of $total…" }.summary
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { "Couldn’t import stickers. Check your connection and try again." }
            }
            importing = ""
            reload++
        }
    }
    LazyVerticalGrid(GridCells.Adaptive(76.dp), Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = importing.isEmpty(), onClickLabel = "Import stickers from WhatsApp") {
                        runCatching { pickFolder.launch(whatsappStickerFolder()) }
                    }.padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Glyph(R.drawable.ic_sticker, size = 22, color = emerald)
                    Column(Modifier.padding(start = 12.dp).weight(1f)) {
                        Text("Import from WhatsApp", style = webType.bodyLarge)
                        Text(importing.ifEmpty { notice.ifEmpty { "Add the stickers saved on this phone" } },
                            style = webType.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (importing.isNotEmpty()) androidx.compose.material3.CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                }
            }
        }
        // Recent and most used, kept on this phone; stickers removed from Saved drop out.
        val usable = { key: String -> if (key.startsWith("e:")) key.removePrefix("e:") in stickerSymbols else saved != null && key in list }
        val recent = recentStickers(uses.filterKeys(usable))
        val frequent = mostUsedStickers(uses.filterKeys(usable)).filterNot { it in recent.take(4) }
        @Composable fun Tile(key: String) {
            if (key.startsWith("e:")) {
                val symbol = key.removePrefix("e:")
                Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Send $symbol sticker") {
                    pick(StickerChoice("sticker", symbol, symbol, emoji = true))
                }, contentAlignment = Alignment.Center) { Text(symbol, fontSize = 46.sp) }
            } else LibraryTile(key, "Sticker", { model.stickerBytes(key) }, { held = key }) {
                pick(StickerChoice("sticker", key, "Sticker", fetch = { model.stickerBytes(key) }))
            }
        }
        if (recent.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { PanelHeading("Recent") }
            items(recent, key = { "recent:$it" }) { Tile(it) }
        }
        if (frequent.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { PanelHeading("Most used") }
            items(frequent, key = { "frequent:$it" }) { Tile(it) }
        }
        if (list.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { PanelHeading("Favourites") }
            items(list, key = { "saved:$it" }) { Tile(it) }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { PanelHeading("Emoji stickers") }
        items(stickerSymbols, key = { "emoji:$it" }) { Tile("e:$it") }
    }
}

@Composable
private fun GifGrid(chat: Chat, model: BlissModel, api: BlissApi, attached: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf("") }
    var gifs by remember { mutableStateOf(emptyList<GifChoice>()) }
    var notice by remember { mutableStateOf("") }
    val confirm by model.confirmStickers.collectAsStateWithLifecycle()
    var confirming by remember { mutableStateOf<StickerChoice?>(null) }
    confirming?.let { choice ->
        ConfirmSendDialog(choice, { confirming = null }) { confirming = null; attached(); model.attachLibrary(chat, "gif", choice.id) }
    }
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
                LibraryTile(gif.id, gif.title.ifBlank { "GIF" }, { api.gifPreview(gif.preview) }) {
                    if (confirm) confirming = StickerChoice("gif", gif.id, gif.title.ifBlank { "GIF" }, fetch = { api.gifPreview(gif.preview) })
                    else { attached(); model.attachLibrary(chat, "gif", gif.id) }
                }
            }
        }
    }
}

/** A sticker or GIF the person tapped; [fetch] loads its picture for the confirmation. */
internal data class StickerChoice(val kind: String, val id: String, val label: String, val emoji: Boolean = false,
                                  val fetch: (() -> ByteArray)? = null)

/** "Send this sticker?" with a large preview; saved stickers can also be removed from here. */
@Composable
private fun ConfirmSendDialog(choice: StickerChoice, dismiss: () -> Unit, remove: (() -> Unit)? = null, send: () -> Unit) {
    AlertDialog(dismiss,
        title = { Text(if (choice.kind == "gif") "Send this GIF?" else "Send this sticker?") },
        text = {
            Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                val fetch = choice.fetch
                if (choice.emoji) Text(choice.id, fontSize = 120.sp)
                else if (fetch != null) Box(Modifier.size(200.dp)) { LibraryTile("confirm:${choice.id}", choice.label, fetch, choose = null) }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(send) { Text("Send") } },
        dismissButton = {
            Row {
                if (remove != null) androidx.compose.material3.TextButton(remove) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                androidx.compose.material3.TextButton(dismiss) { Text("Cancel") }
            }
        })
}
