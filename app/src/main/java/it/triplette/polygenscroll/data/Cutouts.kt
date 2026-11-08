package it.triplette.polygenscroll.data

import android.content.Context
import android.graphics.Bitmap
import com.google.android.gms.common.moduleinstall.InstallStatusListener
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A subject lifted out of a photo: the new PNG, and where it sat in the source's own pixels. */
data class Cutout(val file: String, val w: Int, val h: Int, val left: Float, val top: Float, val right: Float, val bottom: Float)

class CutoutFailed(message: String) : Exception(message)

/**
 * Lifts the main subject out of a photo with ML Kit's on-device subject segmentation. The model
 * isn't in the APK: Google Play services fetches it once, the first time, and after that it all
 * runs on the phone. Nothing is uploaded.
 */
class CutoutMaker(context: Context, private val store: ProjectStore) {
    private val app = context.applicationContext

    private val segmenter by lazy {
        SubjectSegmentation.getClient(SubjectSegmenterOptions.Builder().enableForegroundBitmap().build())
    }

    /** `pw`/`ph` are the stored photo's size, which the returned bounds are measured in. */
    suspend fun cut(projectId: String, file: String, pw: Int, ph: Int, onStatus: (String) -> Unit): Cutout {
        ensureModel(onStatus)
        onStatus("LIFTING THE SUBJECT")
        val source = withContext(Dispatchers.IO) {
            decodePhoto(store.photo(projectId, file), INPUT_SIDE)?.let { fitInput(it) }
        } ?: throw CutoutFailed("That photo could not be read.")
        try {
            val result = segmenter.process(InputImage.fromBitmap(source, 0)).await()
            val fg = result.foregroundBitmap ?: throw CutoutFailed("No subject stood out in that photo.")
            return withContext(Dispatchers.Default) { save(projectId, fg, source.width, source.height, pw, ph) }
        } finally {
            source.recycle()
        }
    }

    /** Trims the transparent margin, saves a PNG, and maps its bounds back to the stored photo. */
    private fun save(projectId: String, fg: Bitmap, sw: Int, sh: Int, pw: Int, ph: Int): Cutout {
        try {
            val w = fg.width
            val h = fg.height
            val row = IntArray(w)
            var left = w
            var right = -1
            var top = h
            var bottom = -1
            for (y in 0 until h) {
                fg.getPixels(row, 0, w, 0, y, w, 1)
                for (x in 0 until w) {
                    if ((row[x] ushr 24) > ALPHA_FLOOR) {
                        if (x < left) left = x
                        if (x > right) right = x
                        if (y < top) top = y
                        bottom = y
                    }
                }
            }
            if (right < left || bottom < top || (right - left) * (bottom - top) < MIN_AREA) {
                throw CutoutFailed("No subject stood out in that photo.")
            }
            val pad = (max(w, h) * 0.01f).roundToInt()
            left = max(0, left - pad)
            top = max(0, top - pad)
            right = min(w - 1, right + pad)
            bottom = min(h - 1, bottom + pad)
            val cropped = Bitmap.createBitmap(fg, left, top, right - left + 1, bottom - top + 1)
            val name = UUID.randomUUID().toString() + ".png"
            val out = File(store.photosDir(projectId), name)
            try {
                out.outputStream().use { check(cropped.compress(Bitmap.CompressFormat.PNG, 100, it)) { "Could not save the cut-out" } }
            } catch (t: Throwable) {
                out.delete()
                throw t
            } finally {
                if (cropped !== fg) cropped.recycle()
            }
            // The segmenter saw a scaled copy; its bounds go back to the stored photo's pixels.
            val fx = pw / sw.toFloat()
            val fy = ph / sh.toFloat()
            return Cutout(
                name, right - left + 1, bottom - top + 1,
                left * fx, top * fy, (right + 1) * fx, (bottom + 1) * fy,
            )
        } finally {
            fg.recycle()
        }
    }

    private fun fitInput(bitmap: Bitmap): Bitmap {
        val longest = max(bitmap.width, bitmap.height)
        if (longest <= INPUT_SIDE) return bitmap
        val f = INPUT_SIDE / longest.toFloat()
        return Bitmap.createScaledBitmap(bitmap, (bitmap.width * f).roundToInt(), (bitmap.height * f).roundToInt(), true)
            .also { bitmap.recycle() }
    }

    /** Asks Play services for the model if it isn't on the phone yet, and waits for it. */
    private suspend fun ensureModel(onStatus: (String) -> Unit) {
        val installer = ModuleInstall.getClient(app)
        val available = try {
            installer.areModulesAvailable(segmenter).await().areModulesAvailable()
        } catch (_: Exception) {
            throw CutoutFailed("Cut-outs need Google Play services, which this phone doesn't have.")
        }
        if (available) return
        onStatus("GETTING THE CUT-OUT MODEL")
        suspendCancellableCoroutine { cont ->
            val listener = object : InstallStatusListener {
                override fun onInstallStatusUpdated(update: ModuleInstallStatusUpdate) {
                    update.progressInfo?.let { p ->
                        if (p.totalBytesToDownload > 0) {
                            onStatus("GETTING THE CUT-OUT MODEL %d%%".format(p.bytesDownloaded * 100 / p.totalBytesToDownload))
                        }
                    }
                    when (update.installState) {
                        ModuleInstallStatusUpdate.InstallState.STATE_COMPLETED -> {
                            installer.unregisterListener(this)
                            if (cont.isActive) cont.resume(Unit)
                        }
                        ModuleInstallStatusUpdate.InstallState.STATE_FAILED,
                        ModuleInstallStatusUpdate.InstallState.STATE_CANCELED -> {
                            installer.unregisterListener(this)
                            if (cont.isActive) cont.resumeWithException(CutoutFailed("The cut-out model couldn't be downloaded. Check the connection and try again."))
                        }
                        else -> Unit
                    }
                }
            }
            val request = ModuleInstallRequest.newBuilder().addApi(segmenter).setListener(listener).build()
            installer.installModules(request)
                .addOnSuccessListener { response ->
                    if (response.areModulesAlreadyInstalled()) {
                        installer.unregisterListener(listener)
                        if (cont.isActive) cont.resume(Unit)
                    }
                }
                .addOnFailureListener {
                    installer.unregisterListener(listener)
                    if (cont.isActive) cont.resumeWithException(CutoutFailed("The cut-out model couldn't be downloaded. Check the connection and try again."))
                }
            cont.invokeOnCancellation { installer.unregisterListener(listener) }
        }
    }

    private companion object {
        /** Big enough for a clean edge at feed size, small enough to segment in a second or two. */
        const val INPUT_SIDE = 2048
        const val ALPHA_FLOOR = 24
        const val MIN_AREA = 256
    }
}

/** Play services tasks as suspend calls, without pulling in another library for it. */
internal suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { if (cont.isActive) cont.resume(it) }
    addOnFailureListener { if (cont.isActive) cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
