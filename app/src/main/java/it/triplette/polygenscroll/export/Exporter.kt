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
import it.triplette.polygenscroll.data.ExportFormat
import it.triplette.polygenscroll.data.ExportPhotos
import it.triplette.polygenscroll.data.ProjectStore
import it.triplette.polygenscroll.model.Bounds
import it.triplette.polygenscroll.model.PANEL_W
import it.triplette.polygenscroll.model.Project
import it.triplette.polygenscroll.render.RenderMode
import it.triplette.polygenscroll.render.SceneRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

data class ExportOptions(val format: ExportFormat, val width: Int)

/**
 * Cuts the canvas into panels. Each panel is drawn on its own from the shared coordinate space
 * instead of slicing one giant bitmap, so a 20-panel post never needs a 20-panel allocation and
 * a photo crossing a seam lands on the same pixel from both sides.
 */
class Exporter(private val context: Context, private val store: ProjectStore) {

    private suspend fun renderPanels(
        project: Project,
        options: ExportOptions,
        onProgress: suspend (Int) -> Unit,
        sink: suspend (index: Int, bitmap: Bitmap) -> Unit,
    ) = withContext(Dispatchers.Default) {
        val scale = options.width / PANEL_W
        val outH = (project.height * scale).roundToInt()
        val photos = ExportPhotos { store.photo(project.id, it) }
        val renderer = SceneRenderer()
        val bitmap = Bitmap.createBitmap(options.width, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        try {
            for (i in 0 until project.panels) {
                coroutineContext.ensureActive()
                onProgress(i + 1)
                bitmap.eraseColor(0)
                canvas.save()
                canvas.scale(scale, scale)
                canvas.translate(-i * PANEL_W, 0f)
                canvas.clipRect(0f, 0f, project.width, project.height)
                // Only what lands on this panel, so a long post decodes each photo once or twice.
                val panel = Bounds(i * PANEL_W, 0f, (i + 1) * PANEL_W, project.height)
                renderer.draw(canvas, project, photos, RenderMode.EXPORT, scale, panel)
                canvas.restore()
                sink(i, bitmap)
            }
        } finally {
            photos.release()
            bitmap.recycle()
        }
    }

    private fun encode(bitmap: Bitmap, options: ExportOptions, out: OutputStream) {
        val format = when (options.format) {
            ExportFormat.JPEG -> Bitmap.CompressFormat.JPEG
            ExportFormat.PNG -> Bitmap.CompressFormat.PNG
        }
        check(bitmap.compress(format, 96, out)) { "Could not encode the panel" }
    }

    /**
     * Zero-padded so galleries and pickers keep the swipe order. The batch stamp stops a re-export
     * colliding with the last one, which would make the system rename only some of the files.
     */
    private fun fileName(project: Project, batch: String, index: Int, options: ExportOptions): String =
        "%s_%s_%02d.%s".format(safeName(project.name), batch, index + 1, options.format.ext)

    private fun batchStamp(): String = SimpleDateFormat("yyMMdd-HHmmss", Locale.ROOT).format(Date())

    private fun safeName(name: String): String =
        name.replace(Regex("""[^\p{L}\p{N} _-]"""), "").trim().ifEmpty { "scroll" }

    /** Saves to Pictures/Polygen Scroll/<name>/. A panel that fails leaves no half-written entry. */
    suspend fun saveToGallery(project: Project, options: ExportOptions, onProgress: suspend (Int) -> Unit): List<Uri> {
        val resolver = context.contentResolver
        val saved = ArrayList<Uri>()
        val folder = "${Environment.DIRECTORY_PICTURES}/Polygen Scroll/${safeName(project.name)}"
        val batch = batchStamp()
        renderPanels(project, options, onProgress) { index, bitmap ->
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName(project, batch, index, options))
                put(MediaStore.Images.Media.MIME_TYPE, options.format.mime)
                put(MediaStore.Images.Media.RELATIVE_PATH, folder)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("The gallery refused a new image")
            try {
                withContext(Dispatchers.IO) {
                    val stream = resolver.openOutputStream(uri) ?: error("Could not open the new image")
                    stream.use { encode(bitmap, options, it) }
                }
                resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
                saved += uri
            } catch (t: Throwable) {
                resolver.delete(uri, null, null)
                throw t
            }
        }
        return saved
    }

    /** Renders to the cache and returns content URIs other apps can read. */
    suspend fun renderForSharing(project: Project, options: ExportOptions, onProgress: suspend (Int) -> Unit): List<Uri> {
        val dir = File(context.cacheDir, "export").apply {
            deleteRecursively()
            mkdirs()
        }
        val authority = "${context.packageName}.files"
        val uris = ArrayList<Uri>()
        val batch = batchStamp()
        renderPanels(project, options, onProgress) { index, bitmap ->
            val file = File(dir, fileName(project, batch, index, options))
            withContext(Dispatchers.IO) { file.outputStream().use { encode(bitmap, options, it) } }
            uris += FileProvider.getUriForFile(context, authority, file)
        }
        return uris
    }

    fun shareIntent(uris: List<Uri>, options: ExportOptions, targetPackage: String? = null): Intent {
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        intent.type = options.format.mime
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
    }
}
