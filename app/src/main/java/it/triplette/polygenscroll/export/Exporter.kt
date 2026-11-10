package it.triplette.polygenscroll.export

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import it.triplette.polygenscroll.data.ClipFrames
import it.triplette.polygenscroll.data.ExportFormat
import it.triplette.polygenscroll.data.ExportPhotos
import it.triplette.polygenscroll.data.ProjectStore
import it.triplette.polygenscroll.data.clipSide
import it.triplette.polygenscroll.model.Item
import it.triplette.polygenscroll.model.PANEL_W
import it.triplette.polygenscroll.model.PanelPlan
import it.triplette.polygenscroll.model.Project
import it.triplette.polygenscroll.model.atMotion
import it.triplette.polygenscroll.model.coverRect
import it.triplette.polygenscroll.model.motionAt
import it.triplette.polygenscroll.model.panelBounds
import it.triplette.polygenscroll.model.plan
import it.triplette.polygenscroll.render.PhotoSource
import it.triplette.polygenscroll.render.RenderMode
import it.triplette.polygenscroll.render.SceneRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.coroutines.coroutineContext
import kotlin.math.ceil
import kotlin.math.roundToInt

data class ExportOptions(val format: ExportFormat, val width: Int)

/** Where an export has got to. `clip` runs 0..1 through a video panel, null for a still. */
data class ExportProgress(val panel: Int, val clip: Float? = null)

/** One finished panel: a still, or a video already encoded to a temporary file. */
private sealed interface Panel {
    class Still(val bitmap: Bitmap) : Panel
    class Clip(val file: File) : Panel
}

/**
 * Cuts the canvas into panels. Each panel is drawn on its own from the shared coordinate space
 * instead of slicing one giant bitmap, so a 20-panel post never needs a 20-panel allocation and
 * a photo crossing a seam lands on the same pixel from both sides.
 *
 * A panel any clip or moving photo reaches becomes an MP4, as [Project.plan] lays out; with a
 * soundtrack on every panel, stills do too. Videos are always 1080 wide, the most Instagram keeps,
 * and carry their clips' sound mixed with the soundtrack.
 */
class Exporter(private val context: Context, private val store: ProjectStore) {

    private suspend fun renderPanels(
        project: Project,
        options: ExportOptions,
        onProgress: suspend (ExportProgress) -> Unit,
        sink: suspend (index: Int, panel: Panel) -> Unit,
    ) = withContext(Dispatchers.Default) {
        val photos = ExportPhotos { store.photo(project.id, it) }
        val renderer = SceneRenderer()
        val still = Frame(options.width, project)
        var clip: Frame? = null
        val clipDir = File(context.cacheDir, "clips").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            for (plan in project.plan()) {
                val i = plan.index
                coroutineContext.ensureActive()
                onProgress(ExportProgress(i + 1))
                if (!plan.video) {
                    still.draw(renderer, project, i, photos)
                    sink(i, Panel.Still(still.bitmap))
                } else {
                    val frame = clip ?: Frame(VIDEO_WIDTH, project).also { clip = it }
                    val file = File(clipDir, "panel_%02d.mp4".format(i + 1))
                    encodeClip(project, plan, frame, renderer, photos, file) { f ->
                        onProgress(ExportProgress(i + 1, f))
                    }
                    try {
                        sink(i, Panel.Clip(file))
                    } finally {
                        file.delete()
                    }
                }
            }
        } finally {
            photos.release()
            still.bitmap.recycle()
            clip?.bitmap?.recycle()
            clipDir.deleteRecursively()
        }
    }

    /** A reusable panel-sized bitmap and its canvas. */
    private class Frame(val width: Int, project: Project) {
        val scale = width / PANEL_W
        val bitmap: Bitmap = Bitmap.createBitmap(width, (project.height * scale).roundToInt(), Bitmap.Config.ARGB_8888)
        private val canvas = Canvas(bitmap)

        fun draw(renderer: SceneRenderer, project: Project, index: Int, photos: PhotoSource) {
            bitmap.eraseColor(0)
            canvas.save()
            canvas.scale(scale, scale)
            canvas.translate(-index * PANEL_W, 0f)
            canvas.clipRect(0f, 0f, project.width, project.height)
            // Only what lands on this panel, so a long post decodes each photo once or twice.
            renderer.draw(canvas, project, photos, RenderMode.EXPORT, scale, project.panelBounds(index))
            canvas.restore()
        }
    }

    /** The sounds under one video panel: its clips' own, unless muted, and the soundtrack. */
    private fun soundFor(project: Project, plan: PanelPlan, durationUs: Long): EncodedAudio? {
        val parts = ArrayList<AudioPart>()
        for (clip in plan.clips) {
            if (clip.muted) continue
            val f = store.photo(project.id, clip.video!!)
            if (!AudioMix.hasAudio(f)) continue
            parts += AudioPart(f, clip.trimStart * 1000L, clip.clipEndMs * 1000L, clip.trimStart * 1000L, 1f)
        }
        val music = project.soundtrack
        val from = plan.musicFromMs
        if (music != null && from != null && music.volume > 0f) {
            val f = store.photo(project.id, music.file)
            if (f.exists()) parts += AudioPart(f, 0L, music.durationMs * 1000L, from * 1000L, music.volume)
        }
        if (parts.isEmpty()) return null
        val pcm = AudioMix.mix(parts, durationUs) ?: return null
        return AudioMix.encode(pcm)
    }

    private suspend fun encodeClip(
        project: Project,
        plan: PanelPlan,
        frame: Frame,
        renderer: SceneRenderer,
        stills: ExportPhotos,
        file: File,
        onFrame: suspend (Float) -> Unit,
    ) {
        val index = plan.index
        val videos = plan.clips
        val durationUs = plan.durationMs * 1000L
        val count = ceil(durationUs * ClipEncoder.FPS / 1_000_000.0).toInt().coerceAtLeast(1)
        val audio = soundFor(project, plan, count * 1_000_000L / ClipEncoder.FPS)
        // Nothing changes from frame to frame: draw once and hold it for the panel's length.
        val still = videos.isEmpty() && !plan.moving
        // EGL and the codecs belong to the thread that made them, so the whole clip stays on one.
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { thread ->
            withContext(thread) {
                // One reader per frame, since two frames can play different parts of one clip.
                val readers = videos.associate { item ->
                    val cover = item.coverRect()
                    val need = clipSide((cover.right - cover.left) * frame.scale, (cover.bottom - cover.top) * frame.scale)
                    item.id to ClipFrames(store.photo(project.id, item.video!!), need)
                }
                try {
                    val source = object : PhotoSource {
                        override fun get(file: String, needW: Int, needH: Int) = stills.get(file, needW, needH)
                        override fun clip(item: Item.Photo, needW: Int, needH: Int) = readers[item.id]?.current
                    }
                    if (plan.moving) {
                        // Both ends of the move first, so each photo decodes once at the largest
                        // size it reaches instead of again on every frame of a zoom.
                        frame.draw(renderer, project.atMotion(1f), index, source)
                        frame.draw(renderer, project.atMotion(0f), index, source)
                    }
                    ClipEncoder(file, frame.bitmap.width, frame.bitmap.height, ClipEncoder.FPS, audio = audio).use { encoder ->
                        for (f in 0 until count) {
                            coroutineContext.ensureActive()
                            val t = f * 1_000_000L / ClipEncoder.FPS
                            // Each clip loops over its own trimmed part.
                            videos.forEach { v ->
                                readers.getValue(v.id).frameAt(v.trimStart * 1000L + t % (v.clipLengthMs * 1000L))
                            }
                            if (!still || f == 0) {
                                val shown = if (plan.moving) project.atMotion(project.motionAt(t / 1000)) else project
                                frame.draw(renderer, shown, index, source)
                            }
                            encoder.add(frame.bitmap, t)
                            if (f % 10 == 0) onFrame(f / count.toFloat())
                        }
                        encoder.finish()
                    }
                } finally {
                    readers.values.forEach { it.close() }
                }
            }
        }
    }

    private fun encode(bitmap: Bitmap, options: ExportOptions, out: OutputStream) {
        val format = when (options.format) {
            ExportFormat.JPEG -> Bitmap.CompressFormat.JPEG
            ExportFormat.PNG -> Bitmap.CompressFormat.PNG
        }
        check(bitmap.compress(format, 96, out)) { "Could not encode the panel" }
    }

    private fun write(panel: Panel, options: ExportOptions, out: OutputStream) {
        when (panel) {
            is Panel.Still -> encode(panel.bitmap, options, out)
            is Panel.Clip -> panel.file.inputStream().use { it.copyTo(out, 1 shl 16) }
        }
    }

    /**
     * Zero-padded so galleries and pickers keep the swipe order. The batch stamp stops a re-export
     * colliding with the last one, which would make the system rename only some of the files.
     */
    private fun fileName(project: Project, batch: String, index: Int, ext: String): String =
        "%s_%s_%02d.%s".format(safeName(project.name), batch, index + 1, ext)

    private fun Panel.ext(options: ExportOptions) = if (this is Panel.Clip) "mp4" else options.format.ext
    private fun Panel.mime(options: ExportOptions) = if (this is Panel.Clip) VIDEO_MIME else options.format.mime

    private fun batchStamp(): String = SimpleDateFormat("yyMMdd-HHmmss", Locale.ROOT).format(Date())

    private fun safeName(name: String): String =
        name.replace(Regex("""[^\p{L}\p{N} _-]"""), "").trim().ifEmpty { "scroll" }

    /** Saves to Pictures/Polygen Scroll/<name>/. A panel that fails leaves no half-written entry. */
    suspend fun saveToGallery(project: Project, options: ExportOptions, onProgress: suspend (ExportProgress) -> Unit): List<Uri> {
        val resolver = context.contentResolver
        val saved = ArrayList<Uri>()
        val folder = "${Environment.DIRECTORY_PICTURES}/Polygen Scroll/${safeName(project.name)}"
        val batch = batchStamp()
        renderPanels(project, options, onProgress) { index, panel ->
            val video = panel is Panel.Clip
            val collection = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName(project, batch, index, panel.ext(options)))
                put(MediaStore.MediaColumns.MIME_TYPE, panel.mime(options))
                put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values) ?: error("The gallery refused a new file")
            try {
                withContext(Dispatchers.IO) {
                    val stream = resolver.openOutputStream(uri) ?: error("Could not open the new file")
                    stream.use { write(panel, options, it) }
                }
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                saved += uri
            } catch (t: Throwable) {
                resolver.delete(uri, null, null)
                throw t
            }
        }
        return saved
    }

    /** What a finished share holds: the files, and the one MIME type that covers them all. */
    data class Shared(val uris: List<Uri>, val mime: String)

    /** Renders to the cache and returns content URIs other apps can read. */
    suspend fun renderForSharing(project: Project, options: ExportOptions, onProgress: suspend (ExportProgress) -> Unit): Shared {
        val dir = File(context.cacheDir, "export").apply {
            deleteRecursively()
            mkdirs()
        }
        val authority = "${context.packageName}.files"
        val uris = ArrayList<Uri>()
        val mimes = HashSet<String>()
        val batch = batchStamp()
        renderPanels(project, options, onProgress) { index, panel ->
            val file = File(dir, fileName(project, batch, index, panel.ext(options)))
            withContext(Dispatchers.IO) { file.outputStream().use { write(panel, options, it) } }
            uris += FileProvider.getUriForFile(context, authority, file)
            mimes += panel.mime(options)
        }
        return Shared(uris, mimes.singleOrNull() ?: "*/*")
    }

    fun shareIntent(shared: Shared, targetPackage: String? = null): Intent {
        val uris = shared.uris
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        intent.type = shared.mime
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // ClipData is what actually carries the read grant to the receiver for multiple URIs.
        val clip = ClipData.newRawUri("", uris.first())
        uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        intent.clipData = clip
        targetPackage?.let { intent.setPackage(it) }
        return intent
    }

    companion object {
        const val INSTAGRAM = "com.instagram.android"
        const val VIDEO_WIDTH = 1080
        const val VIDEO_MIME = "video/mp4"
    }
}
