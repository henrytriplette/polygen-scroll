package it.triplette.polygenscroll.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import it.triplette.polygenscroll.render.PhotoSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class Imported(val file: String, val w: Int, val h: Int)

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
        try {
            file.outputStream().use { out ->
                val format = if (keepAlpha) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                check(bitmap.compress(format, 96, out)) { "Could not encode photo" }
            }
        } catch (t: Throwable) {
            file.delete()
            throw t
        }
        return Imported(name, bitmap.width, bitmap.height)
    }

    private companion object {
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
 * On-screen photos. `get` never blocks: a miss starts a decode and returns null, and [version]
 * ticks when the bitmap lands so whatever is drawing recomposes. Bitmaps are left to the GC
 * rather than recycled, so one evicted while a frame is being drawn cannot crash the draw.
 */
class PreviewPhotos(
    private val scope: CoroutineScope,
    private val resolve: (String) -> File,
) : PhotoSource {
    var version by mutableIntStateOf(0)
        private set

    /** Longest edge to decode to. The editor lowers it as a project gains photos. */
    var longest: Int = 1600

    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 2).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val loading = ConcurrentHashMap.newKeySet<String>()

    override fun get(file: String, needW: Int, needH: Int): Bitmap? {
        cache.get(file)?.let { return it }
        if (loading.add(file)) {
            scope.launch(Dispatchers.IO) {
                val bitmap = decodePhoto(resolve(file), longest)
                withContext(Dispatchers.Main) {
                    if (bitmap != null) cache.put(file, bitmap)
                    loading.remove(file)
                    version++
                }
            }
        }
        return null
    }

    /** Blocking read for background rendering (the project thumbnail). */
    fun getBlocking(file: String): Bitmap? = cache.get(file) ?: decodePhoto(resolve(file), longest)

    /** Fewer photos can each be sharper; photos already decoded stay usable at their old size. */
    fun setBudgetFor(photoCount: Int) {
        longest = when {
            photoCount <= 3 -> 2800
            photoCount <= 12 -> 1600
            photoCount <= 30 -> 1200
            else -> 900
        }
    }
}

/** Export photos: blocking, at full output size, with a budget so long posts cannot run away. */
class ExportPhotos(private val resolve: (String) -> File) : PhotoSource {
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 3).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    override fun get(file: String, needW: Int, needH: Int): Bitmap? {
        cache.get(file)?.let { return it }
        val bitmap = try {
            decodePhoto(resolve(file), max(needW, needH))
        } catch (_: OutOfMemoryError) {
            cache.evictAll()
            decodePhoto(resolve(file), max(needW, needH))
        } ?: return null
        cache.put(file, bitmap)
        return bitmap
    }
}
