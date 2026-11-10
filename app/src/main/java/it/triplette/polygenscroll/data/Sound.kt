package it.triplette.polygenscroll.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import it.triplette.polygenscroll.export.AudioMix
import it.triplette.polygenscroll.model.Soundtrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Thrown with a message fit to show as it is. */
class SoundUnreadable(message: String) : Exception(message)

/** Copies a music file in beside the project's photos, so it travels with backups and copies. */
class SoundImporter(context: Context, private val store: ProjectStore) {
    private val resolver = context.applicationContext.contentResolver

    suspend fun import(projectId: String, uri: Uri): Soundtrack = withContext(Dispatchers.IO) {
        val display = displayName(uri)
        val ext = display?.substringAfterLast('.', "")?.lowercase()?.takeIf { it.matches(Regex("[a-z0-9]{1,5}")) } ?: "audio"
        val file = File(store.photosDir(projectId), "${UUID.randomUUID()}.$ext")
        try {
            val input = resolver.openInputStream(uri) ?: throw SoundUnreadable("That file could not be opened.")
            input.use { src -> file.outputStream().use { src.copyTo(it, 1 shl 16) } }
            if (!AudioMix.hasAudio(file)) throw SoundUnreadable("That file has no sound this phone can play.")
            val duration = durationOf(file)
            if (duration < 1_000) throw SoundUnreadable("That sound is too short to use.")
            Soundtrack(file.name, display?.substringBeforeLast('.')?.ifBlank { null } ?: "Music", duration)
        } catch (t: Throwable) {
            file.delete()
            throw t
        }
    }

    private fun displayName(uri: Uri): String? = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private fun durationOf(file: File): Int {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.path)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                ?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt() ?: 0
        } catch (_: Exception) {
            0
        } finally {
            retriever.release()
        }
    }
}

/** Plays the soundtrack from a point, so a start can be chosen by ear. Main thread only. */
class SoundPreview {
    private var player: MediaPlayer? = null

    val playing: Boolean get() = player != null

    fun play(file: File, fromMs: Int, volume: Float, onEnd: () -> Unit) {
        stop()
        val p = MediaPlayer()
        try {
            p.setDataSource(file.path)
            p.prepare()
            p.seekTo(fromMs)
            p.setVolume(volume, volume)
            p.setOnCompletionListener {
                stop()
                onEnd()
            }
            p.start()
            player = p
        } catch (_: Exception) {
            p.release()
            onEnd()
        }
    }

    fun setVolume(volume: Float) {
        player?.setVolume(volume, volume)
    }

    fun stop() {
        player?.let {
            runCatching { it.stop() }
            it.release()
        }
        player = null
    }
}
