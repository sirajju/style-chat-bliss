package app.bliss.mobile

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.*
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import org.json.JSONObject
import kotlin.math.*

// Wire identifiers and labels from src/lib/message-fx.ts.
internal val textStyles = linkedMapOf(
    "neon" to "Neon",
    "typewriter" to "Typewriter",
    "serif" to "Classic",
    "script" to "Script",
    "strong" to "Strong",
    "rainbow" to "Rainbow",
    "outline" to "Outline",
    "retro" to "Retro",
    "glitch" to "Glitch",
    "wobble" to "Wobble",
    "big" to "Big",
    "whisper" to "Whisper",
    "fire" to "Fire",
    "love" to "Love",
    "ice" to "Ice",
    "gold" to "Gold",
)
internal val sendEffects = linkedMapOf(
    "popper" to "🎉 Party popper",
    "confetti" to "🎊 Confetti",
    "balloons" to "🎈 Balloons",
    "fireworks" to "🎆 Fireworks",
    "hearts" to "💖 Hearts",
    "kiss" to "💋 Kisses",
    "stars" to "🌟 Stars",
    "snow" to "❄️ Snow",
    "petals" to "🌸 Petals",
    "bubbles" to "🫧 Bubbles",
    "money" to "💸 Money rain",
    "rain" to "🌧️ Rain",
    "lasers" to "🪩 Lasers",
    "emoji" to "😂 Emoji rain",
)

data class MessageFx(val style: String? = null, val effect: String? = null, val gift: Boolean = false) {
    init {
        require(style == null || style in textStyles)
        require(effect == null || effect in sendEffects)
    }
    val label get() = listOfNotNull("🎁 Gift".takeIf { gift }, textStyles[style], sendEffects[effect]).joinToString(" · ")
    fun json(): JSONObject = JSONObject().put("s", style).put("e", effect).apply { if (gift) put("g", true) }
    val empty get() = style == null && effect == null && !gift
}

internal fun parseFx(data: JSONObject?): MessageFx? {
    val style = data?.optString("s")?.takeIf { it in textStyles }
    val effect = data?.optString("e")?.takeIf { it in sendEffects }
    val gift = data?.optBoolean("g") == true
    return if (style == null && effect == null && !gift) null else MessageFx(style, effect, gift)
}

@Composable
internal fun fxSpan(id: String?): SpanStyle {
    val gradient = when (id) {
        "rainbow" -> listOf(0xffef4444, 0xfff59e0b, 0xff22c55e, 0xff06b6d4, 0xff6366f1, 0xffd946ef)
        "fire" -> listOf(0xffdc2626, 0xfff97316, 0xfffacc15, 0xffdc2626)
        "ice" -> listOf(0xff0284c7, 0xff38bdf8, 0xffa5f3fc, 0xff0284c7)
        "gold" -> listOf(0xffa16207, 0xffeab308, 0xfffef08a, 0xffa16207)
        else -> null
    }
    if (gradient != null) return SpanStyle(brush = Brush.horizontalGradient(gradient.map { Color(it) }), fontWeight = FontWeight.Bold)
    return when (id) {
        "serif" -> SpanStyle(fontFamily = FontFamily.Serif)
        "typewriter" -> SpanStyle(fontFamily = FontFamily.Monospace, letterSpacing = .3.sp)
        "script" -> SpanStyle(fontFamily = FontFamily.Cursive, fontSize = 18.sp)
        "strong" -> SpanStyle(fontWeight = FontWeight.Black, letterSpacing = .6.sp)
        "big" -> SpanStyle(fontWeight = FontWeight.Bold, fontSize = 22.sp)
        "whisper" -> SpanStyle(fontSize = 12.sp, fontStyle = FontStyle.Italic, color = subtle)
        "outline" -> SpanStyle(color = teal, drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(1.5f), fontWeight = FontWeight.Black)
        "retro" -> SpanStyle(fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = Color(if (night) 0xfff472b6 else 0xffbe185d),
            shadow = Shadow(Color(0xff67e8f9), Offset(3f,3f), 1f))
        "love" -> SpanStyle(fontFamily = FontFamily.Cursive, color = Color(if (night) 0xfffda4af else 0xffe11d48), fontSize = 17.sp)
        "neon" -> SpanStyle(color = if (night) Color.White else Color(0xff0e7490), fontWeight = FontWeight.SemiBold,
            shadow = Shadow(Color(0xff22d3ee), blurRadius = 10f))
        "glitch" -> SpanStyle(fontWeight = FontWeight.Bold, shadow = Shadow(Color(0xffec4899), Offset(-3f,1f), 1f))
        "wobble" -> SpanStyle(fontStyle = FontStyle.Italic, letterSpacing = .8.sp, fontWeight = FontWeight.Bold)
        else -> SpanStyle()
    }
}

@Composable
internal fun FxMenu(value: MessageFx?, close: () -> Unit, preview: (String) -> Unit, change: (MessageFx?) -> Unit) {
    DropdownMenu(true, close, Modifier.width(352.dp).heightIn(max = 480.dp), shape = RoundedCornerShape(16.dp),
        containerColor = webCard, border = BorderStroke(1.dp, edge)) {
        Column(Modifier.padding(horizontal = 12.dp)) {
            val context = androidx.compose.ui.platform.LocalContext.current
            val gift = value?.gift == true
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(12.dp))
                .border(1.dp, if (gift) Color(0xfffb7185) else edge, RoundedCornerShape(12.dp))
                .background(if (gift) Color(0xfffb7185).copy(alpha = .12f) else Color.Transparent)
                .clickable(onClickLabel = "Send as a gift") { change(MessageFx(value?.style, value?.effect, !gift).takeUnless { it.empty }) }
                .padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).background(Brush.linearGradient(listOf(Color(0xfffcd34d), Color(0xfff472b6), Color(0xff8b5cf6))), CircleShape),
                    contentAlignment = Alignment.Center) { Text("🎁", fontSize = 20.sp) }
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text("Send as a gift", style = webType.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text("It arrives wrapped; they tap to unwrap it.", style = webType.bodySmall, color = subtle)
                }
                androidx.compose.material3.Switch(gift, { change(MessageFx(value?.style, value?.effect, it).takeUnless { f -> f.empty }) })
            }
            // A fixed-height row, so the menu doesn't jump when Clear appears.
            Row(Modifier.height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("TEXT STYLE", Modifier.weight(1f), style = webType.labelMedium, color = subtle)
                androidx.compose.animation.AnimatedVisibility(value != null, enter = androidx.compose.animation.fadeIn(),
                    exit = androidx.compose.animation.fadeOut()) { TextButton({ change(null) }) { Text("Clear") } }
            }
            listOf(textStyles, sendEffects).forEachIndexed { section, choices ->
                val styles = section == 0
                if (!styles) Text("SEND EFFECT", Modifier.padding(top = 12.dp), style = webType.labelMedium, color = subtle)
                choices.entries.chunked(4).forEach { batch ->
                    Row(Modifier.fillMaxWidth()) {
                        repeat(4) { i ->
                            val choice = batch.getOrNull(i)
                            if (choice == null) Spacer(Modifier.weight(1f)) else {
                                val id = choice.key
                                val active = id == if (styles) value?.style else value?.effect
                                val shape = RoundedCornerShape(12.dp)
                                Column(Modifier.weight(1f).padding(2.dp).background(if (active) selectedBg else Color.Transparent, shape)
                                    .border(1.dp, if (active) emerald else Color.Transparent, shape)
                                    .clickable {
                                        val next = id.takeUnless { styles && active }
                                        val fx = if (styles) MessageFx(next, value?.effect, value?.gift == true) else MessageFx(value?.style, next, value?.gift == true)
                                        change(fx.takeUnless { it.empty })
                                        if (!styles) preview(id)
                                    }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    if (styles) Text("Aa", style = webType.bodyLarge.merge(fxSpan(id)))
                                    else Text(choice.value.substringBefore(' '), style = webType.headlineSmall)
                                    Text(if (styles) choice.value else choice.value.substringAfter(' '), maxLines = 1,
                                        overflow = TextOverflow.Ellipsis, color = subtle, style = webText(11,16))
                                }
                            }
                        }
                    }
                }
            }
            var auto by remember { mutableStateOf(EffectHistory.auto(context)) }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .5f))
                .clickable { auto = !auto; EffectHistory.setAuto(context, auto) }.padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("Play effects automatically", Modifier.weight(1f), style = webType.bodySmall, fontWeight = FontWeight.Medium)
                androidx.compose.material3.Switch(auto, { auto = it; EffectHistory.setAuto(context, it) })
            }
            Text("Tap an effect to preview. Tap ✨ on a message to replay it.", Modifier.padding(vertical = 8.dp), color = subtle, style = webType.bodySmall)
        }
    }
}

internal class PlaybackEffect(val id: String, val text: String)

internal fun effectCount(id: String) = when (id) {
    "confetti" -> 497
    "popper" -> 300
    "fireworks" -> 6
    "balloons" -> 19
    "kiss" -> 36
    "stars", "emoji" -> 51
    "petals" -> 31
    "bubbles" -> 37
    "snow" -> 262
    "rain" -> 505
    "lasers" -> 8
    else -> 34
}

private val fxColors = listOf(0xfff43f5e, 0xfff59e0b, 0xfffacc15, 0xff22c55e,
    0xff06b6d4, 0xff3b82f6, 0xffa855f7, 0xffec4899).map { Color(it) }

@Composable
internal fun EffectLayer(effect: PlaybackEffect, done: () -> Unit) = key(effect) {
    val progress = remember { Animatable(0f) }
    val id = effect.id
    LaunchedEffect(effect) {
        if (android.animation.ValueAnimator.areAnimatorsEnabled())
            progress.animateTo(1f, tween(if (id in listOf("kiss", "lasers", "popper")) 2300 else 4300, easing = LinearEasing))
        done()
    }
    val brush = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = android.graphics.Paint.Align.CENTER
    } }
    val symbols = remember(effect) {
        when (id) {
            "hearts" -> listOf("❤️","💖","💕","💗","💘")
            "kiss" -> listOf("💋","😘","💕")
            "stars" -> listOf("⭐","✨","🌟","💫")
            "petals" -> listOf("🌸","🌺","🌷","💮")
            "money" -> listOf("💸","💵","💰","🪙")
            "emoji" -> listOf(String(Character.toChars(effect.text.codePoints()
                .filter { it in 0x1f300..0x1faff || it in 0x2600..0x27bf }.findFirst().orElse(0x1f602))))
            else -> listOf("🎉")
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        val p = progress.value
        val w = size.width
        val h = size.height
        val canvas = drawContext.canvas.nativeCanvas
        val count = effectCount(id)
        if (id == "fireworks" || id == "lasers")
            drawRect(Color(0xff020617).copy(alpha = .36f * sin(PI.toFloat() * p).coerceAtLeast(0f)))
        fun glyph(s: String, x: Float, y: Float, px: Float, opacity: Float, angle: Float) {
            brush.textSize = px
            brush.alpha = (opacity * 255).toInt().coerceIn(0, 255)
            canvas.save()
            canvas.rotate(angle, x, y)
            canvas.drawText(s, x, y + px * .35f, brush)
            canvas.restore()
        }
        repeat(count) { i ->
            val t = when (id) {
                "popper", "kiss", "lasers" -> p
                "fireworks" -> p * 2.35f - i * .264f
                "rain" -> p * 4.5f - i * 3.45f / count
                else -> p * 1.94f - i * .92f / count
            }
            if (t !in 0f..1f) return@repeat
            val a = i * 2.4f
            val seed = (i * .618034f + .32f) % 1f
            val fade = min(1f, (1f - t) * 6)
            val color = fxColors[i % fxColors.size].copy(alpha = fade)
            val r = (i * 13 % 19 + 22).dp.toPx()
            val x = seed * w + sin(t * 8 + i) * 24.dp.toPx()
            val y = (h + 2 * r) * t - r
            when (id) {
                "lasers" -> {
                    val origin = Offset(if (i % 2 == 0) 0f else w, h)
                    val end = Offset(w * (.5f + .7f * sin(7 * t + i)), 0f)
                    drawLine(color.copy(alpha = fade * .18f), origin, end, 11.dp.toPx())
                    drawLine(color, origin, end, 2.dp.toPx())
                }
                "fireworks" -> {
                    val cx = w * (.18f + seed * .64f)
                    val cy = h * (.18f + (i % 3) * .13f)
                    if (t < .35f) {
                        val tip = Offset(cx, h - (h - cy) * (t / .35f))
                        drawLine(color, tip, tip + Offset(0f, 32.dp.toPx()), 2.dp.toPx())
                        drawCircle(Color.White, 3.dp.toPx(), tip)
                    } else {
                        val u = (t - .35f) / .65f
                        repeat(72) { j ->
                            val angle = j * 2.4f
                            val radius = min(w,h) * (.22f + j % 7 * .034f) * (2*u - u*u)
                            val ray = Offset(cos(angle), sin(angle)) * radius
                            val center = Offset(cx, cy + u*u*h*.22f)
                            drawLine(if (j % 4 == 0) Color.White.copy(alpha = fade) else color,
                                center + ray * .9f, center + ray, 2.dp.toPx(), StrokeCap.Round)
                        }
                    }
                }
                "popper", "confetti" -> {
                    val side = i % 2 == 0
                    val point = if (id == "popper") {
                        if (i < 2) glyph("🎉", if (side) r else w-r, h-r, 52.dp.toPx(), (1-3*t).coerceAtLeast(0f), if (side) 0f else -90f)
                        val dx = w * (.1f + seed * 1.1f) * (1 - exp(-5*t))
                        Offset(if (side) dx else w-dx, h * (.95f - (1.6f + i % 13 * .16f)*t + 3.1f*t*t))
                    } else Offset(x, h * (.65f*t + .6f*t*t) - 18.dp.toPx())
                    if (id == "popper" && i % 3 == 0) drawCircle(color, 3.dp.toPx(), point)
                    else rotate(t * 750 + i, point) {
                        drawRect(color, point, Size((6 + i%6).dp.toPx(), (2 + i%4).dp.toPx()))
                    }
                }
                "rain" -> drawLine(Color(0xff60a5fa).copy(alpha = .78f*fade), Offset(x,y),
                    Offset(x-3.dp.toPx(),y+(10+i%11).dp.toPx()), 1.6.dp.toPx())
                "snow" -> drawCircle(Color(0xffdbeafe).copy(alpha = fade), (2+i%5).dp.toPx(), Offset(x,y))
                "bubbles" -> {
                    drawCircle(color.copy(alpha = .6f * fade), r*.65f, Offset(x,h-y), style = Stroke(2.dp.toPx()))
                    drawCircle(Color.White.copy(alpha = fade), r*.1f, Offset(x-r*.23f,h-y-r*.29f))
                }
                "balloons" -> {
                    val center = Offset(x, h-y)
                    val string = Path().apply {
                        moveTo(x, center.y + r)
                        quadraticTo(x + r*.45f, center.y + r*1.7f, x - r*.1f, center.y + r*2.55f)
                    }
                    drawPath(string, Color.Gray.copy(alpha = fade), style = Stroke(1.dp.toPx()))
                    drawOval(color, center-Offset(.85f*r,r), Size(1.7f*r,2*r))
                    drawOval(Color.White.copy(alpha = .45f*fade), center-Offset(.45f*r,.66f*r), Size(.31f*r,.54f*r))
                }
                "kiss" -> glyph(symbols[i%3], w/2 + cos(a)*t*w*(.3f+seed*.6f),
                    h/2 + sin(a)*h*.58f*t, r, fade, 80f*t*sin(a))
                else -> glyph(symbols[i%symbols.size], if (id == "stars") x + (t-.5f)*w*.4f else x,
                    if (id == "hearts") h-y else y, r, fade, sin(a + t*5)*26)
            }
        }
    }
}

/** Effects already played on this phone, so reopening a chat doesn't replay them. */
internal object EffectHistory {
    private const val KEY = "played"
    private fun prefs(context: android.content.Context) = context.getSharedPreferences("bliss-effects", android.content.Context.MODE_PRIVATE)
    fun auto(context: android.content.Context) = prefs(context).getBoolean("auto", true)
    fun setAuto(context: android.content.Context, on: Boolean) = prefs(context).edit().putBoolean("auto", on).apply()
    fun giftOpened(context: android.content.Context, id: String) = id in prefs(context).getString("gifts", "").orEmpty().split('\n')
    @Synchronized fun openGift(context: android.content.Context, id: String) {
        val list = prefs(context).getString("gifts", "").orEmpty().split('\n').filter { it.isNotEmpty() && it != id }
        prefs(context).edit().putString("gifts", (list + id).takeLast(800).joinToString("\n")).apply()
    }
    /** Forget which messages played or were unwrapped (chat and message IDs); the auto-play setting stays. */
    @Synchronized fun clear(context: android.content.Context) = prefs(context).edit().remove(KEY).remove("gifts").apply()
    @Synchronized fun first(context: android.content.Context, id: String): Boolean {
        val prefs = context.getSharedPreferences("bliss-effects", android.content.Context.MODE_PRIVATE)
        val seen = prefs.getString(KEY, "").orEmpty().split('\n').filter { it.isNotEmpty() }
        if (id in seen) return false
        prefs.edit().putString(KEY, (seen + id).takeLast(800).joinToString("\n")).apply()
        return true
    }
}
