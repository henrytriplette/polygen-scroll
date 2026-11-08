package it.triplette.polygenscroll.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Process
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import it.triplette.polygenscroll.render.PhotoSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** A photo, or a clip: then `file` is its first frame and `video` the clip itself. */
data class Imported(val file: String, val w: Int, val h: Int, val video: String? = null, val videoMs: Int = 0)

data class ImportResult(val photos: List<Imported>, val failed: Int)

/** Copies picked photos into the project with EXIF rotation baked in and size capped. */
class PhotoImporter(context: Context, private val store: ProjectStore) {
    private val resolver = context.contentResolver

    suspend fun import(projectId: String, uris: List<Uri>, onProgress: (Int) -> Unit = {}): ImportResult =
        withContext(Dispatchers.IO) {
            var failed = 0
            val out = ArrayList<Imported>()
            uris.forEachIndexed { i, uri ->
                withContext(Dispatchers.Main) { onProgress(i + 1) }
                try {
                    out += importOne(projectId, uri)
                } catch (_: Exception) {
                    failed++
                } catch (_: OutOfMemoryError) {
                    failed++
                }
            }
            ImportResult(out, failed)
        }

    private fun importOne(projectId: String, uri: Uri): Imported {
        if (resolver.getType(uri)?.startsWith("video/") == true) return importClip(projectId, uri)
        val source = ImageDecoder.createSource(resolver, uri)
        var hasAlpha = false
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            hasAlpha = info.mimeType == "image/png" || info.mimeType == "image/webp"
            val w = info.size.width
            val h = info.size.height
            val scale = min(1.0, min(MAX_SIDE.toDouble() / max(w, h), sqrt(MAX_PIXELS / (w.toDouble() * h))))
            if (scale < 1.0) decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
        }
        val keepAlpha = hasAlpha && bitmap.hasAlpha()
        val name = UUID.randomUUID().toString() + if (keepAlpha) ".png" else ".jpg"
        val file = File(store.photosDir(projectId), name)
        val imported = Imported(name, bitmap.width, bitmap.height)
        try {
            file.outputStream().use { out ->
                val format = if (keepAlpha) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                check(bitmap.compress(format, 96, out)) { "Could not encode photo" }
            }
        } catch (t: Throwable) {
            file.delete()
            throw t
        } finally {
            // Pixels live outside the Java heap, so the GC feels no pressure to free a batch of
            // these on its own: left alone, an import of 40 photos reaches hundreds of megabytes.
            bitmap.recycle()
        }
        return imported
    }

    /** Copies the clip in untouched and keeps its first frame beside it as the frame's still. */
    private fun importClip(projectId: String, uri: Uri): Imported {
        val base = UUID.randomUUID().toString()
        val dir = store.photosDir(projectId)
        val clip = File(dir, "$base.mp4")
        val poster = File(dir, "$base.jpg")
        try {
            val input = resolver.openInputStream(uri) ?: error("Could not open the video")
            input.use { src -> clip.outputStream().use { src.copyTo(it, 1 shl 16) } }
            val info = probeClip(clip, POSTER_SIDE)
            try {
                poster.outputStream().use { out ->
                    check(info.poster.compress(Bitmap.CompressFormat.JPEG, 92, out)) { "Could not encode the video's still" }
                }
                return Imported(poster.name, info.poster.width, info.poster.height, clip.name, info.durationMs)
            } finally {
                info.poster.recycle()
            }
        } catch (t: Throwable) {
            clip.delete()
            poster.delete()
            throw t
        }
    }

    /** A new still for a trimmed clip, from its frame at `timeMs`. Returns the file's name. */
    suspend fun posterAt(projectId: String, video: String, timeMs: Int): String? = withContext(Dispatchers.IO) {
        val frame = runCatching { clipFrameAt(store.photo(projectId, video), timeMs, POSTER_SIDE) }.getOrNull()
            ?: return@withContext null
        val poster = File(store.photosDir(projectId), UUID.randomUUID().toString() + ".jpg")
        try {
            poster.outputStream().use { check(frame.compress(Bitmap.CompressFormat.JPEG, 92, it)) }
            poster.name
        } catch (_: Exception) {
            poster.delete()
            null
        } finally {
            frame.recycle()
        }
    }

    private companion object {
        const val POSTER_SIDE = 2048
        const val MAX_SIDE = 8192
        const val MAX_PIXELS = 24_000_000.0
    }
}

/** Reads a stored photo at no less than the asked-for size, backing off when memory runs short. */
internal fun decodePhoto(file: File, needLongest: Int): Bitmap? {
    if (!file.exists()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    val longest = max(bounds.outWidth, bounds.outHeight)
    if (longest <= 0) return null
    var sample = 1
    while (longest / (sample * 2) >= needLongest) sample *= 2
    repeat(4) {
        try {
            return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        } catch (_: OutOfMemoryError) {
            sample *= 2
        }
    }
    return null
}

/**
 * On-screen photos. `get` never blocks: a miss starts a decode and returns the nearest size it
 * already has, and [version] ticks when the right size lands so whatever is drawing updates.
 *
 * Each photo is decoded for the size it actually occupies on screen, in power-of-two steps. A GPU
 * only keeps a screenful or two of textures, so decoding larger than that makes it re-upload them
 * on every frame. Bitmaps are left to the GC rather than recycled, so one evicted while a frame is
 * being drawn cannot crash the draw.
 */
class PreviewPhotos(
    private val scope: CoroutineScope,
    private val resolve: (String) -> File,
) : PhotoSource {
    var version by mutableIntStateOf(0)
        private set

    private val cache = object : LruCache<String, Bitmap>(
        min(Runtime.getRuntime().maxMemory() / 2, MAX_CACHE_BYTES).toInt(),
    ) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val loading = ConcurrentHashMap.newKeySet<String>()

    /** Photos that came out smaller than asked: already at full size, so asking again can't help. */
    private val fullSizeLevel = ConcurrentHashMap<String, Int>()

    /** Files that can't be read, which must not be retried on every frame. */
    private val unreadable = ConcurrentHashMap.newKeySet<String>()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val decoders = Dispatchers.IO.limitedParallelism(2)

    private fun key(file: String, level: Int) = "$file@$level"

    /** The power of two that covers `need`, up to what the screen can usefully show. */
    private fun levelFor(file: String, need: Int): Int {
        var level = MIN_LEVEL
        while (level < MAX_LEVEL && (1 shl level) < need) level++
        return min(level, fullSizeLevel[file] ?: MAX_LEVEL)
    }

    /** Sampling is coarse, so a photo a quarter short of the step is still sharp enough to use. */
    private fun decodeTarget(level: Int) = (1 shl level) * 3 / 4

    override fun get(file: String, needW: Int, needH: Int): Bitmap? {
        if (file in unreadable) return null
        val level = levelFor(file, max(needW, needH))
        cache.get(key(file, level))?.let { return it }
        request(file, level)
        // While that loads, anything is better than a blank frame: sharper first, then softer.
        for (other in level + 1..MAX_LEVEL) cache.get(key(file, other))?.let { return it }
        for (other in level - 1 downTo MIN_LEVEL) cache.get(key(file, other))?.let { return it }
        return null
    }

    private fun request(file: String, level: Int) {
        val key = key(file, level)
        if (!loading.add(key)) return
        scope.launch(decoders) {
            val target = decodeTarget(level)
            // Decoding a large JPEG takes a whole core: scrolling must always win over it.
            val tid = Process.myTid()
            val priority = Process.getThreadPriority(tid)
            Process.setThreadPriority(tid, Process.THREAD_PRIORITY_BACKGROUND)
            val bitmap = try {
                decodePhoto(resolve(file), target)
            } finally {
                Process.setThreadPriority(tid, priority)
            }
            // Starts the GPU upload off the main thread, so the frame that shows it doesn't stall.
            bitmap?.prepareToDraw()
            withContext(Dispatchers.Main) {
                if (bitmap == null) {
                    unreadable += file
                } else {
                    cache.put(key, bitmap)
                    if (max(bitmap.width, bitmap.height) < target) fullSizeLevel[file] = level
                }
                loading.remove(key)
                version++
            }
        }
    }

    /** Blocking read for background rendering (the project thumbnail). Not kept in the cache. */
    fun getBlocking(file: String, needW: Int, needH: Int): Bitmap? {
        val level = levelFor(file, max(needW, needH))
        return cache.get(key(file, level)) ?: decodePhoto(resolve(file), decodeTarget(level))
    }

    private companion object {
        const val MIN_LEVEL = 8
        const val MAX_LEVEL = 12
        const val MAX_CACHE_BYTES = 256L * 1024 * 1024
    }
}

/**
 * Export photos: blocking, at full output size, with a budget so long posts cannot run away.
 * A software canvas finishes with a bitmap as soon as it draws it, so evicted ones are recycled
 * straight away rather than waiting on the GC. The one just decoded is spared, because a photo
 * bigger than the whole budget is evicted the moment it is added and still has to be drawn.
 */
class ExportPhotos(private val resolve: (String) -> File) : PhotoSource {
    private var newest: Bitmap? = null

    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 3).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
        override fun entryRemoved(evicted: Boolean, key: String, oldValue: Bitmap, newValue: Bitmap?) {
            if (oldValue !== newest) oldValue.recycle()
        }
    }

    /** Photos smaller than asked for, already at full size: decoding them again can't help. */
    private val fullSize = HashSet<String>()

    override fun get(file: String, needW: Int, needH: Int): Bitmap? {
        val need = max(needW, needH)
        cache.get(file)?.let { if (file in fullSize || max(it.width, it.height) >= need) return it }
        val bitmap = try {
            decodePhoto(resolve(file), need)
        } catch (_: OutOfMemoryError) {
            cache.evictAll()
            decodePhoto(resolve(file), need)
        } ?: return null
        if (max(bitmap.width, bitmap.height) < need) fullSize += file
        newest = bitmap
        cache.put(file, bitmap)
        return bitmap
    }

    fun release() {
        newest = null
        cache.evictAll()
    }
}