package app.bliss.prototype

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.max

enum class N0Fault(val arg: String) {
    NONE("none"), MISSING_ROW("missing-row"), MISSING_GLYPH("missing-glyph"),
    CORRUPT_MEDIA("corrupt-media"), CORRUPT_SHEET("corrupt-sheet"), STALL_DECODE("stall-decode");
    companion object { fun parse(value: String?): N0Fault = entries.find { it.arg == value } ?: NONE }
}

data class ProtoMessage(
    val id: Long,
    val text: String,
    val isOwn: Boolean,
    val time: String,
    val day: String,
    val status: String,
    val media: String? = null,
)

private data class CachedImage(
    val bitmap: Bitmap,
    val image: ImageBitmap,
    val bytes: Int,
)

/**
 * Reference-counted single-flight coordinator with optional concurrency limiting:
 * - Concurrent callers for the same key share one decode (no duplicate work).
 * - Unrelated keys decode in parallel up to [maxConcurrency] permits (no global lock).
 * - If one waiter scrolls off-screen and cancels, shared work continues for remaining waiters.
 * - If ALL waiters cancel before completion, the underlying decode job is cancelled.
 */
private class SingleFlight<T : Any>(
    private val scope: CoroutineScope,
    private val concurrency: Semaphore? = null,
) {
    private class Entry<T : Any>(
        val deferred: CompletableDeferred<T?>,
        var waiters: Int = 1,
    ) {
        lateinit var job: Job
    }

    private val lock = Any()
    private val entries = HashMap<String, Entry<T>>()

    suspend fun run(key: String, work: suspend () -> T?): T? {
        currentCoroutineContext().ensureActive()
        if (!scope.isActive) return null
        var isOwner = false
        val entry = synchronized(lock) {
            val existing = entries[key]
            if (existing != null) {
                existing.waiters++
                existing
            } else {
                val created = Entry<T>(CompletableDeferred())
                created.job = scope.launch(start = CoroutineStart.LAZY) {
                    try {
                        currentCoroutineContext().ensureActive()
                        val result = if (concurrency != null) {
                            concurrency.withPermit {
                                currentCoroutineContext().ensureActive()
                                work()
                            }
                        } else {
                            work()
                        }
                        created.deferred.complete(result)
                    } catch (ce: CancellationException) {
                        created.deferred.cancel(ce)
                        throw ce
                    } catch (_: Throwable) {
                        created.deferred.complete(null)
                    }
                }
                created.job.invokeOnCompletion {
                    synchronized(lock) {
                        if (entries[key] === created) entries.remove(key)
                    }
                }
                entries[key] = created
                isOwner = true
                created
            }
        }
        if (isOwner) entry.job.start()
        try {
            return entry.deferred.await()
        } catch (ce: CancellationException) {
            var cancelJob: Job? = null
            synchronized(lock) {
                entry.waiters--
                if (entry.waiters <= 0 && !entry.deferred.isCompleted) {
                    if (entries[key] === entry) entries.remove(key)
                    cancelJob = entry.job
                }
            }
            cancelJob?.cancel()
            throw ce
        }
    }

    fun clear() {
        synchronized(lock) { entries.clear() }
    }
}

/**
 * Byte-bounded bitmap caches with reference-counted single-flight decoding on Dispatchers.IO.
 * Evicted bitmaps are never manually recycled, avoiding draw-time crashes while composed.
 */
class BlissEmojiStore(private val context: Context, private val fault: N0Fault = N0Fault.NONE) {
    companion object {
        const val SHEET_CACHE_MAX_BYTES = 16 * 1024 * 1024 // 16 MiB
        const val GLYPH_CACHE_MAX_BYTES = 8 * 1024 * 1024  // 8 MiB
        const val SHEET_DECODE_CONCURRENCY = 2
        const val GLYPH_DECODE_CONCURRENCY = 4
    }

    @Volatile
    private var tokenizer: BlissEmojiTokenizer? = null
    private val initLock = Any()

    private val decodeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sheetCache = object : LruCache<String, Bitmap>(SHEET_CACHE_MAX_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = max(1, value.allocationByteCount)
    }
    private val glyphCache = object : LruCache<String, CachedImage>(GLYPH_CACHE_MAX_BYTES) {
        override fun sizeOf(key: String, value: CachedImage): Int = max(1, value.bytes)
    }
    private val sheetFlight = SingleFlight<Bitmap>(decodeScope, Semaphore(SHEET_DECODE_CONCURRENCY))
    // Glyph permit is acquired only after loadSheet returns to avoid nested-permit deadlocks.
    private val glyphPermits = Semaphore(GLYPH_DECODE_CONCURRENCY)
    private val glyphFlight = SingleFlight<ImageBitmap>(decodeScope)

    val sheetCacheBytes: Int get() = sheetCache.size()
    val glyphCacheBytes: Int get() = glyphCache.size()

    suspend fun ensureLoaded() = withContext(Dispatchers.IO) {
        if (tokenizer != null) return@withContext
        synchronized(initLock) {
            if (tokenizer != null) return@withContext
            val atlasJson = context.assets.open("emoji/atlas.json").bufferedReader().use { it.readText() }
            val atlas = JSONObject(atlasJson)
            val baseEntries = HashMap<String, AtlasEntry>()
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
            }

            val modernJson = context.assets.open("emoji/modern-atlas.json").bufferedReader().use { it.readText() }
            val modern = JSONObject(modernJson)
            val modernEntries = HashMap<String, ModernEntry>()
            val mEmojis = modern.getJSONObject("emojis")
            val mKeys = mEmojis.keys()
            while (mKeys.hasNext()) {
                val key = mKeys.next()
                val arr = mEmojis.getJSONArray(key)
                modernEntries[key] = ModernEntry(arr.getInt(0), arr.getInt(1), arr.getInt(2))
            }
            val aliases = HashMap<String, String>()
            if (modern.has("aliases")) {
                val aObj = modern.getJSONObject("aliases")
                val aKeys = aObj.keys()
                while (aKeys.hasNext()) {
                    val key = aKeys.next()
                    aliases[key] = aObj.getString(key)
                }
            }
            tokenizer = BlissEmojiTokenizer(
                atlasCols = atlas.getInt("columns"),
                atlasRows = atlas.getInt("rows"),
                baseEntries = baseEntries,
                modernCols = modern.getInt("columns"),
                modernRows = modern.getInt("rows"),
                modernEntries = modernEntries,
                aliases = aliases,
            )
        }
    }

    fun tokenize(text: String, pack: EmojiPackMode): List<TextSegment> =
        tokenizer?.tokenize(text, pack) ?: listOf(TextSegment.Plain(text))

    fun isShortEmojiOnly(text: String): Boolean =
        tokenizer?.isShortEmojiOnly(text) ?: false

    fun cachedGlyph(spec: EmojiSpec): ImageBitmap? =
        glyphCache.get("${spec.assetPath}:${spec.row}:${spec.col}")?.image

    private suspend fun loadSheet(assetPath: String): Bitmap? {
        sheetCache.get(assetPath)?.let { return it }
        return sheetFlight.run(assetPath) {
            sheetCache.get(assetPath)?.let { return@run it }
            currentCoroutineContext().ensureActive()
            if (fault == N0Fault.STALL_DECODE) awaitCancellation()
            val decoded = if (fault == N0Fault.CORRUPT_SHEET) BitmapFactory.decodeByteArray(byteArrayOf(1, 2, 3), 0, 3)
            else context.assets.open(assetPath).use { stream ->
                BitmapFactory.decodeStream(stream)
            }
            currentCoroutineContext().ensureActive()
            if (decoded != null) sheetCache.put(assetPath, decoded)
            decoded
        }
    }

    suspend fun loadGlyph(spec: EmojiSpec): ImageBitmap? {
        currentCoroutineContext().ensureActive()
        val key = "${spec.assetPath}:${spec.row}:${spec.col}"
        glyphCache.get(key)?.let { return it.image }
        return glyphFlight.run(key) {
            glyphCache.get(key)?.let { return@run it.image }
            val sheet = loadSheet(spec.assetPath) ?: return@run null
            glyphPermits.withPermit {
                currentCoroutineContext().ensureActive()
                val cellW = max(1, sheet.width / spec.columns)
                val cellH = max(1, sheet.height / spec.rows)
                val left = (spec.col * cellW).coerceIn(0, max(0, sheet.width - cellW))
                val top = (spec.row * cellH).coerceIn(0, max(0, sheet.height - cellH))
                val crop = Bitmap.createBitmap(sheet, left, top, cellW, cellH)
                currentCoroutineContext().ensureActive()
                val entry = CachedImage(crop, crop.asImageBitmap(), crop.allocationByteCount)
                glyphCache.put(key, entry)
                entry.image
            }
        }
    }

    fun close() {
        sheetFlight.clear()
        glyphFlight.clear()
        decodeScope.cancel()
    }
}

class BlissMediaStore(private val context: Context, private val fault: N0Fault = N0Fault.NONE) {
    companion object {
        const val MEDIA_CACHE_MAX_BYTES = 16 * 1024 * 1024 // 16 MiB
        const val MEDIA_DECODE_CONCURRENCY = 2
    }

    private val decodeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cache = object : LruCache<String, CachedImage>(MEDIA_CACHE_MAX_BYTES) {
        override fun sizeOf(key: String, value: CachedImage): Int = max(1, value.bytes)
    }
    private val flight = SingleFlight<ImageBitmap>(decodeScope, Semaphore(MEDIA_DECODE_CONCURRENCY))

    val mediaCacheBytes: Int get() = cache.size()

    fun cached(name: String, targetMaxPx: Int = 640): ImageBitmap? = cache.get("$name@$targetMaxPx")?.image

    suspend fun load(name: String, targetMaxPx: Int = 640): ImageBitmap? {
        currentCoroutineContext().ensureActive()
        val key = "$name@$targetMaxPx"
        cache.get(key)?.let { return it.image }
        return flight.run(key) {
            cache.get(key)?.let { return@run it.image }
            currentCoroutineContext().ensureActive()
            if (fault == N0Fault.STALL_DECODE) awaitCancellation()
            val path = "media/$name"
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.assets.open(path).use { BitmapFactory.decodeStream(it, null, bounds) }
            currentCoroutineContext().ensureActive()
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / sample > targetMaxPx) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = if (fault == N0Fault.CORRUPT_MEDIA) BitmapFactory.decodeByteArray(byteArrayOf(1, 2, 3), 0, 3)
            else context.assets.open(path).use { BitmapFactory.decodeStream(it, null, opts) }
            currentCoroutineContext().ensureActive()
            if (decoded != null) {
                val entry = CachedImage(decoded, decoded.asImageBitmap(), decoded.allocationByteCount)
                cache.put(key, entry)
                entry.image
            } else {
                null
            }
        }
    }

    fun close() {
        flight.clear()
        decodeScope.cancel()
    }
}

suspend fun loadBenchmarkMessages(context: Context): List<ProtoMessage> = withContext(Dispatchers.IO) {
    val raw = context.assets.open("benchmark-dataset-v1.json").bufferedReader().use { it.readText() }
    val dataset = JSONObject(raw)
    require(dataset.getInt("version") == 1 && dataset.getInt("messageCount") == 500)
    val arr = dataset.getJSONArray("messages")
    require(arr.length() == 500)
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
