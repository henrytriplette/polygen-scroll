package it.triplette.polygenscroll.model

import kotlin.math.max

/**
 * A slow move across a photo for video panels. Slides are named for the way the picture travels
 * on screen, so "Slide left" ends showing the photo's right side.
 */
enum class Motion(val label: String) {
    NONE("None"),
    ZOOM_IN("Zoom in"),
    ZOOM_OUT("Zoom out"),
    LEFT("Slide left"),
    RIGHT("Slide right"),
    UP("Slide up"),
    DOWN("Slide down"),
}

/** Music under the post. `file` lives with the project's photos, so backups and copies carry it. */
data class Soundtrack(
    val file: String,
    val name: String,
    val durationMs: Int,
    /** Where in the track the first video panel starts. */
    val startMs: Int = 0,
    val volume: Float = 1f,
    /** Whether still panels become videos too, so the music carries through every swipe. */
    val everyPanel: Boolean = true,
)

/** Instagram's limit for a video in a carousel. */
const val MAX_VIDEO_MS = 60_000
const val DEFAULT_MOTION_MS = 5_000
val MOTION_LENGTHS = listOf(3_000, 5_000, 8_000, 10_000, 15_000)

/** How much further in a move zooms; a slide zooms this much too, so there's always room to travel. */
const val MOTION_ZOOM = 0.18f

/** Starts and ends gently, the way a camera move would. */
private fun ease(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * (3 - 2 * x)
}

/** The frame `t` of the way through its move, 0..1. A slide sweeps the whole cropped-away area. */
fun Item.Photo.atMotion(t: Float): Item.Photo {
    val e = ease(t)
    val wide = zoom * (1 + MOTION_ZOOM)
    return when (motion) {
        Motion.NONE -> this
        Motion.ZOOM_IN -> copy(zoom = zoom * (1 + MOTION_ZOOM * e))
        Motion.ZOOM_OUT -> copy(zoom = zoom * (1 + MOTION_ZOOM * (1 - e)))
        Motion.LEFT -> copy(zoom = wide, panX = 1 - 2 * e)
        Motion.RIGHT -> copy(zoom = wide, panX = -1 + 2 * e)
        Motion.UP -> copy(zoom = wide, panY = 1 - 2 * e)
        Motion.DOWN -> copy(zoom = wide, panY = -1 + 2 * e)
    }
}

private fun Item.Photo.moves() = motion != Motion.NONE && file != null && !hidden && !cutout

val Project.hasMotion: Boolean get() = items.any { it is Item.Photo && it.moves() }

/** Every moving photo at `t` of the way through the move; the project itself when nothing moves. */
fun Project.atMotion(t: Float): Project =
    if (!hasMotion) this else copy(items = items.map { if (it is Item.Photo && it.moves()) it.atMotion(t) else it })

/** How far through the move a video panel is at `ms`: the move runs once, then holds. */
fun Project.motionAt(ms: Long): Float = (ms / motionMs.coerceAtLeast(1).toFloat()).coerceAtMost(1f)

fun Project.panelBounds(index: Int) = Bounds(index * PANEL_W, 0f, (index + 1) * PANEL_W, height)

/** Visible clips with any part on the panel. */
fun Project.clipsOn(index: Int): List<Item.Photo> {
    val panel = panelBounds(index)
    return items.filterIsInstance<Item.Photo>().filter { it.video != null && it.file != null && !it.hidden && it.box.bounds().overlaps(panel) }
}

fun Project.motionOn(index: Int): Boolean {
    val panel = panelBounds(index)
    return items.any { it is Item.Photo && it.moves() && it.box.bounds().overlaps(panel) }
}

/**
 * What one panel exports as. `durationMs` 0 is a still. A video lasts as long as its longest
 * trimmed clip, or the motion length if that's longer, up to a minute. `musicFromMs` is where
 * the soundtrack picks up, so swiping through the video panels hears one continuous track.
 */
data class PanelPlan(
    val index: Int,
    val clips: List<Item.Photo>,
    val moving: Boolean,
    val durationMs: Int,
    val musicFromMs: Int? = null,
) {
    val video: Boolean get() = durationMs > 0
}

fun Project.plan(): List<PanelPlan> {
    val music = soundtrack?.takeIf { it.durationMs > 0 }
    var heard = music?.startMs?.toLong() ?: 0L
    return (0 until panels).map { i ->
        val clips = clipsOn(i)
        val moving = motionOn(i)
        val clipMs = clips.maxOfOrNull { it.clipLengthMs } ?: 0
        val held = if (moving || music?.everyPanel == true) motionMs else 0
        val duration = max(clipMs, held).coerceAtMost(MAX_VIDEO_MS)
        val from = if (duration > 0 && music != null) (heard % music.durationMs).toInt().also { heard += duration } else null
        PanelPlan(i, clips, moving, duration, from)
    }
}
