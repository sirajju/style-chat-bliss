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
import androidx.compose.ui.graphics.*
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

data class MessageFx(val style: String? = null, val effect: String? = null) {
    init {
        require(style == null || style in textStyles)
        require(effect == null || effect in sendEffects)
    }
    val label get() = listOfNotNull(textStyles[style], sendEffects[effect]).joinToString(" · ")
    fun json(): JSONObject = JSONObject().put("s", style).put("e", effect)
}

internal fun parseFx(data: JSONObject?): MessageFx? {
    val style = data?.optString("s")?.takeIf { it in textStyles }
    val effect = data?.optString("e")?.takeIf { it in sendEffects }
    return if (style == null && effect == null) null else MessageFx(style, effect)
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
internal fun FxMenu(value: MessageFx?, close: () -> Unit, change: (MessageFx?) -> Unit) {
    DropdownMenu(true, close, Modifier.width(352.dp).heightIn(max = 480.dp), shape = RoundedCornerShape(16.dp),
        containerColor = webCard, border = BorderStroke(1.dp, edge)) {
        Column(Modifier.padding(horizontal = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("TEXT STYLE", Modifier.weight(1f), style = webType.labelMedium, color = subtle)
                if (value != null) TextButton({ change(null) }) { Text("Clear") }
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
                                        val next = id.takeUnless { active }
                                        val fx = if (styles) MessageFx(next, value?.effect) else MessageFx(value?.style, next)
                                        change(fx.takeIf { it.style != null || it.effect != null })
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
            Text("Tap ✨ on a message to replay its effect.", Modifier.padding(vertical = 8.dp), color = subtle, style = webType.bodySmall)
        }
    }
}

internal class PlaybackEffect(val id: String, val text: String)

@Composable
internal fun EffectLayer(effect: PlaybackEffect, done: () -> Unit) = key(effect) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(effect) {
        if (android.animation.ValueAnimator.areAnimatorsEnabled()) progress.animateTo(1f, tween(2400, easing = LinearEasing))
        done()
    }
    val brush = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    val icon = remember(effect) {
        val first = effect.text.codePoints().filter { it in 0x1f300..0x1faff }.findFirst()
        if (effect.id == "emoji" && first.isPresent) String(Character.toChars(first.asInt))
        else sendEffects.getValue(effect.id).substringBefore(' ')
    }
    Canvas(Modifier.fillMaxSize()) {
        val canvas = drawContext.canvas.nativeCanvas
        val rise = effect.id in listOf("hearts", "kiss", "balloons", "bubbles")
        repeat(54) { i ->
            val t = (progress.value * 1.6f - (i % 13) * .045f)
            if (t !in 0f..1f) return@repeat
            val angle = i * 2.4f
            val x = (i * .618f % 1f) * size.width + sin(t * 8 + i) * 14.dp.toPx()
            val y = (if (rise) 1 - t else t) * (size.height + 120f) - 60f
            val color = Color.hsv(i * 47f % 360, .75f, .98f, min(1f, (1 - t) * 5))
            when (effect.id) {
                "lasers" -> drawLine(color, Offset(size.width / 2, size.height), Offset(x, y), 2.dp.toPx())
                "popper", "fireworks" -> {
                    val radius = t * size.width * .6f
                    drawCircle(color, 4.dp.toPx(), Offset(size.width / 2 + cos(angle) * radius,
                        size.height * .45f + sin(angle) * radius + 110f * t * t))
                }
                "rain" -> drawLine(Color(0xff38bdf8), Offset(x,y), Offset(x - 4f, y + 26f), 3f)
                "confetti" -> drawRect(color, Offset(x,y), androidx.compose.ui.geometry.Size(8.dp.toPx(), 4.dp.toPx()))
                else -> {
                    brush.textSize = (18 + i % 16).dp.toPx()
                    brush.alpha = (color.alpha * 255).toInt()
                    canvas.drawText(icon, x, y, brush)
                }
            }
        }
    }
}
