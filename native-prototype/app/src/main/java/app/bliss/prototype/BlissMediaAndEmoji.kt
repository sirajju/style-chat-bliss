package app.bliss.prototype

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.max

data class ProtoMessage(
    val id: Long,
    val text: String,
    val isOwn: Boolean,
    val time: String,
    val day: String,
    val status: String,
    val media: String? = null,
)

enum class EmojiPackMode(val id: String, val label: String) {
    TWEMOJI("twemoji", "Twemoji"),
    NOTO("noto", "Noto"),
    SYSTEM("system", "System"),
}

sealed interface TextSegment {
    data class Plain(val text: String) : TextSegment
    data class Emoji(val text: String, val spec: EmojiSpec) : TextSegment
}

data class EmojiSpec(
    val assetPath: String,
    val columns: Int,
    val rows: Int,
    val row: Int,
    val col: Int,
)

private data class AtlasEntry(
    val sheet: Int,
    val row: Int,
    val col: Int,
    val hasTwemoji: Boolean,
    val hasNoto: Boolean,
)

private data class ModernEntry(
    val sheet: Int,
    val row: Int,
    val col: Int,
)

class BlissEmojiStore(private val context: Context) {
    @Volatile
    private var initialized = false
    private val initLock = Any()

    private var atlasCols = 8
    private var atlasRows = 6
    private var modernCols = 16
    private var modernRows = 16

    private val baseEntries = HashMap<String, AtlasEntry>()
    private val modernEntries = HashMap<String, ModernEntry>()
    private val aliases = HashMap<String, String>()
    private var maxKeyLength = 1

    private val sheetCache = object : LruCache<String, Bitmap>(8) {}
    private val glyphCache = object : LruCache<String, ImageBitmap>(256) {}
    private val decodeLock = Any()

    suspend fun ensureLoaded() = withContext(Dispatchers.IO) {
        if (initialized) return@withContext
        synchronized(initLock) {
            if (initialized) return@withContext
            val atlasJson = context.assets.open("emoji/atlas.json").bufferedReader().use { it.readText() }
            val atlas = JSONObject(atlasJson)
            atlasCols = atlas.getInt("columns")
            atlasRows = atlas.getInt("rows")
            val emojis = atlas.getJSONObject("emojis")
            val eKeys = emojis.keys()
            while (eKeys.hasNext()) {
                val key = eKeys.next()
                val obj = emojis.getJSONObject(key)
                baseEntries[key] = AtlasEntry(
                    sheet = obj.getInt("sheet"),
                    row = obj.getInt("row"),
                    col = obj.getInt("col"),
                    hasTwemoji = obj.optBoolean("twemoji", false),
                    hasNoto = obj.optBoolean("noto", false),
                )
                if (key.length > maxKeyLength) maxKeyLength = key.length
            }

            val modernJson = context.assets.open("emoji/modern-atlas.json").bufferedReader().use { it.readText() }
            val modern = JSONObject(modernJson)
            modernCols = modern.getInt("columns")
            modernRows = modern.getInt("rows")
            val mEmojis = modern.getJSONObject("emojis")
            val mKeys = mEmojis.keys()
            while (mKeys.hasNext()) {
                val key = mKeys.next()
                val arr = mEmojis.getJSONArray(key)
                modernEntries[key] = ModernEntry(arr.getInt(0), arr.getInt(1), arr.getInt(2))
                if (key.length > maxKeyLength) maxKeyLength = key.length
            }
            if (modern.has("aliases")) {
                val aObj = modern.getJSONObject("aliases")
                val aKeys = aObj.keys()
                while (aKeys.hasNext()) {
                    val key = aKeys.next()
                    aliases[key] = aObj.getString(key)
                    if (key.length > maxKeyLength) maxKeyLength = key.length
                }
            }
            initialized = true
        }
    }

    private fun resolveSpec(token: String, pack: EmojiPackMode): EmojiSpec? {
        if (pack == EmojiPackMode.SYSTEM || token.contains('\uFE0E')) return null
        val canonical = if (baseEntries.containsKey(token) || modernEntries.containsKey(token)) token else aliases[token] ?: return null
        val base = baseEntries[canonical]
        if (base != null) {
            val supported = (pack == EmojiPackMode.TWEMOJI && base.hasTwemoji) || (pack == EmojiPackMode.NOTO && base.hasNoto)
            if (supported) {
                return EmojiSpec(
                    assetPath = "emoji/${pack.id}-${base.sheet}.webp",
                    columns = atlasCols,
                    rows = atlasRows,
                    row = base.row,
                    col = base.col,
                )
            }
        }
        val fallback = modernEntries[canonical] ?: return null
        return EmojiSpec(
            assetPath = "emoji/modern-${fallback.sheet}.webp",
            columns = modernCols,
            rows = modernRows,
            row = fallback.row,
            col = fallback.col,
        )
    }

    /** Longest-match tokenizer keeping ZWJ, flag, and skin-tone sequences intact on API 23+. */
    fun tokenize(text: String, pack: EmojiPackMode): List<TextSegment> {
        if (!initialized || pack == EmojiPackMode.SYSTEM || text.all { it.code < 128 }) {
            return listOf(TextSegment.Plain(text))
        }
        val out = ArrayList<TextSegment>()
        val plain = StringBuilder()
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (ch.code < 128) {
                plain.append(ch)
                i++
                continue
            }
            var matchedLen = 0
            var matchedSpec: EmojiSpec? = null
            val limit = minOf(text.length, i + maxKeyLength)
            for (end in limit downTo i + 1) {
                val candidate = text.substring(i, end)
                val spec = resolveSpec(candidate, pack)
                if (spec != null) {
                    matchedLen = end - i
                    matchedSpec = spec
                    break
                }
            }
            if (matchedSpec != null && matchedLen > 0) {
                if (plain.isNotEmpty()) {
                    out.add(TextSegment.Plain(plain.toString()))
                    plain.setLength(0)
                }
                out.add(TextSegment.Emoji(text.substring(i, i + matchedLen), matchedSpec))
                i += matchedLen
            } else {
                plain.append(ch)
                i++
            }
        }
        if (plain.isNotEmpty()) out.add(TextSegment.Plain(plain.toString()))
        return out
    }

    fun isEmojiOnly(segments: List<TextSegment>): Boolean {
        var count = 0
        for (seg in segments) {
            when (seg) {
                is TextSegment.Emoji -> count++
                is TextSegment.Plain -> if (seg.text.isNotBlank()) return false
            }
        }
        return count in 1..3
    }

    fun cachedGlyph(spec: EmojiSpec): ImageBitmap? {
        val key = "${spec.assetPath}:${spec.row}:${spec.col}"
        return glyphCache.get(key)
    }

    suspend fun loadGlyph(spec: EmojiSpec): ImageBitmap? = withContext(Dispatchers.IO) {
        val key = "${spec.assetPath}:${spec.row}:${spec.col}"
        glyphCache.get(key)?.let { return@withContext it }
        synchronized(decodeLock) {
            glyphCache.get(key)?.let { return@withContext it }
            val sheet = sheetCache.get(spec.assetPath) ?: run {
                val decoded = context.assets.open(spec.assetPath).use { stream ->
                    BitmapFactory.decodeStream(stream)
                } ?: return@withContext null
                sheetCache.put(spec.assetPath, decoded)
                decoded
            }
            val cellW = max(1, sheet.width / spec.columns)
            val cellH = max(1, sheet.height / spec.rows)
            val left = (spec.col * cellW).coerceIn(0, max(0, sheet.width - cellW))
            val top = (spec.row * cellH).coerceIn(0, max(0, sheet.height - cellH))
            val crop = Bitmap.createBitmap(sheet, left, top, cellW, cellH).asImageBitmap()
            glyphCache.put(key, crop)
            crop
        }
    }
}

class BlissMediaStore(private val context: Context) {
    private val cache = object : LruCache<String, ImageBitmap>(12) {}
    private val lock = Any()

    fun cached(name: String): ImageBitmap? = cache.get(name)

    suspend fun load(name: String, targetMaxPx: Int = 640): ImageBitmap? = withContext(Dispatchers.IO) {
        cache.get(name)?.let { return@withContext it }
        synchronized(lock) {
            cache.get(name)?.let { return@withContext it }
            val path = "media/$name"
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.assets.open(path).use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / sample > targetMaxPx) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = context.assets.open(path).use { BitmapFactory.decodeStream(it, null, opts) }
                ?: return@withContext null
            val image = decoded.asImageBitmap()
            cache.put(name, image)
            image
        }
    }
}

suspend fun loadBenchmarkMessages(context: Context): List<ProtoMessage> = withContext(Dispatchers.IO) {
    val raw = context.assets.open("benchmark-dataset-v1.json").bufferedReader().use { it.readText() }
    val arr = JSONObject(raw).getJSONArray("messages")
    List(arr.length()) { idx ->
        val obj = arr.getJSONObject(idx)
        ProtoMessage(
            id = obj.getLong("id"),
            text = obj.getString("text"),
            isOwn = obj.getBoolean("isOwn"),
            time = obj.getString("time"),
            day = obj.getString("day"),
            status = obj.getString("status"),
            media = if (obj.isNull("media")) null else obj.getString("media"),
        )
    }
}
