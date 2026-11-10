package it.triplette.polygenscroll.data

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import it.triplette.polygenscroll.model.Bounds
import it.triplette.polygenscroll.model.Item
import it.triplette.polygenscroll.model.Project
import it.triplette.polygenscroll.model.atMotion
import it.triplette.polygenscroll.model.coverRect
import it.triplette.polygenscroll.render.PhotoSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** One clip to play: which item, which part of which file, and how large it shows. */
data class ClipTarget(val id: String, val video: String, val startMs: Int, val lengthMs: Int, val side: Int)

/**
 * The clips worth playing in `visible` at `scale` screen pixels per canvas unit, nearest the
 * middle first. Each decodes at a power of two that covers it on screen, capped well below export
 * size: the editor only has to show motion, and a phone has a handful of hardware decoders.
 */
fun clipTargets(project: Project, visible: Bounds, scale: Float): List<ClipTarget> {
    val mid = (visible.left + visible.right) / 2
    return project.items.asSequence()
        .filterIsInstance<Item.Photo>()
        .filter { it.video != null && it.file != null && !it.hidden && it.box.bounds().overlaps(visible) }
        .sortedBy { kotlin.math.abs(it.box.cx - mid) }
        .take(ClipPlayer.MAX_STREAMS)
        .map { item ->
            val cover = item.coverRect()
            val need = clipSide((cover.right - cover.left) * scale, (cover.bottom - cover.top) * scale)
            var side = 256
            while (side < need && side < PLAY_MAX_SIDE) side *= 2
            ClipTarget(item.id, item.video!!, item.trimStart, item.clipLengthMs, side)
        }
        .toList()
}

private const val PLAY_MAX_SIDE = 1024

/**
 * Plays clips in the editor and preview. Every clip runs off one clock, so two clips side by
 * side keep the timing they'll have in the export, each looping over its own trimmed length.
 * Frames are published to the main thread; [version] ticks with each one so the canvas redraws.
 */
@Stable
class ClipPlayer(private val scope: CoroutineScope, private val resolve: (String) -> File) {
    var version by mutableIntStateOf(0)
        private set

    private class Stream(val target: ClipTarget) {
        lateinit var job: Job
        var frame: Bitmap? = null
    }

    // Main thread only.
    private val streams = HashMap<String, Stream>()

    @Volatile
    private var clockStart = 0L

    /** Redraws every frame while photos move, since no decoder is there to do it. */
    private var ticker: Job? = null

    val playing: Boolean get() = streams.isNotEmpty() || ticker != null

    /** The frame showing for this item, if it's one of the clips playing. */
    fun frame(item: Item.Photo): Bitmap? = streams[item.id]?.takeIf { it.target.video == item.video }?.frame

    /**
     * The project as it shows right now: moving photos part way through their move, which starts
     * over every motion length, as the exported video does when Instagram loops it.
     */
    fun shown(project: Project): Project {
        if (ticker == null) return project
        val ms = project.motionMs.coerceAtLeast(1).toLong()
        return project.atMotion((SystemClock.uptimeMillis() - clockStart).mod(ms) / ms.toFloat())
    }

    /** Draws through `base`, with playing clips in place of their stills. */
    fun over(base: PhotoSource): PhotoSource = object : PhotoSource {
        override fun get(file: String, needW: Int, needH: Int) = base.get(file, needW, needH)
        override fun clip(item: Item.Photo, needW: Int, needH: Int) = frame(item)
    }

    /**
     * Plays exactly these, starting any new ones in step with the rest; the others stop. With
     * `motion`, moving photos run too, on the same clock.
     */
    fun play(targets: List<ClipTarget>, motion: Boolean = false) {
        if (!playing) clockStart = SystemClock.uptimeMillis()
        val wanted = targets.take(MAX_STREAMS).associateBy { it.id }
        val gone = streams.filter { (id, s) -> wanted[id] != s.target }
        gone.forEach { (id, s) ->
            s.job.cancel()
            streams.remove(id)
        }
        wanted.forEach { (id, t) -> if (id !in streams) streams[id] = start(t) }
        if (motion && ticker == null) {
            ticker = scope.launch(Dispatchers.Main) {
                while (isActive) {
                    version++
                    delay(FRAME_MS)
                }
            }
        } else if (!motion && ticker != null) {
            ticker?.cancel()
            ticker = null
            version++
        }
        if (gone.isNotEmpty()) version++
    }

    fun stop() = play(emptyList())

    private fun start(t: ClipTarget): Stream {
        val stream = Stream(t)
        stream.job = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            try {
                ClipFrames(resolve(t.video), t.side, buffers = 3).use { frames ->
                    while (isActive) {
                        val began = SystemClock.uptimeMillis()
                        val into = (began - clockStart).mod(t.lengthMs.toLong())
                        val bitmap = frames.frameAt((t.startMs + into) * 1000L)
                        if (bitmap != null) {
                            withContext(Dispatchers.Main) {
                                stream.frame = bitmap
                                version++
                            }
                        }
                        delay((FRAME_MS - (SystemClock.uptimeMillis() - began)).coerceAtLeast(1L))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // An unreadable clip just keeps showing its still.
            }
        }
        stream.job.start()
        return stream
    }

    companion object {
        /** Hardware decoders are few; beyond this, the farthest clips show their stills. */
        const val MAX_STREAMS = 6
        private const val FRAME_MS = 1000L / 30
    }
}
