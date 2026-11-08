package it.triplette.polygenscroll.model

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

data class Vec(val x: Float, val y: Float)

data class Bounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun overlaps(other: Bounds): Boolean =
        left < other.right && other.left < right && top < other.bottom && other.top < bottom
}

/** A rotated rectangle: centre, size, and rotation in degrees about the centre. */
data class Box(val cx: Float, val cy: Float, val w: Float, val h: Float, val rot: Float = 0f) {

    private val radians: Double get() = Math.toRadians(rot.toDouble())

    /** Canvas point to this box's own axes, with the origin at its centre. */
    fun toLocal(x: Float, y: Float): Vec {
        val dx = x - cx
        val dy = y - cy
        val c = cos(radians).toFloat()
        val s = sin(radians).toFloat()
        return Vec(dx * c + dy * s, -dx * s + dy * c)
    }

    fun toCanvas(lx: Float, ly: Float): Vec {
        val c = cos(radians).toFloat()
        val s = sin(radians).toFloat()
        return Vec(cx + lx * c - ly * s, cy + lx * s + ly * c)
    }

    /** Rotates a vector from canvas axes into local axes (no translation). */
    fun rotateToLocal(dx: Float, dy: Float): Vec {
        val c = cos(radians).toFloat()
        val s = sin(radians).toFloat()
        return Vec(dx * c + dy * s, -dx * s + dy * c)
    }

    fun rotateToCanvas(dx: Float, dy: Float): Vec {
        val c = cos(radians).toFloat()
        val s = sin(radians).toFloat()
        return Vec(dx * c - dy * s, dx * s + dy * c)
    }

    fun contains(x: Float, y: Float, slop: Float = 0f): Boolean {
        val l = toLocal(x, y)
        return abs(l.x) <= w / 2 + slop && abs(l.y) <= h / 2 + slop
    }

    /** Axis-aligned bounds of the rotated box. */
    fun bounds(): Bounds {
        val c = abs(cos(radians)).toFloat()
        val s = abs(sin(radians)).toFloat()
        val hw = (w * c + h * s) / 2
        val hh = (w * s + h * c) / 2
        return Bounds(cx - hw, cy - hh, cx + hw, cy + hh)
    }
}

/** Where the snapped box ended up and which guide lines to draw. */
data class Snap(val cx: Float, val cy: Float, val xs: List<Float>, val ys: List<Float>)

/**
 * Snaps a moving box's edges and centre to the seams, panel centres, canvas edges and the
 * other items. Seams come first in the target list so a tie lands on the seam: that is the
 * alignment a seamless post depends on.
 */
fun snapBox(box: Box, project: Project, ignoreId: String?, threshold: Float): Snap {
    val b = box.bounds()
    val xTargets = ArrayList<Float>()
    val yTargets = ArrayList<Float>()
    for (i in 0..project.panels) xTargets += i * PANEL_W
    for (i in 0 until project.panels) xTargets += (i + 0.5f) * PANEL_W
    yTargets += 0f
    yTargets += project.height / 2
    yTargets += project.height
    project.items.forEach { other ->
        if (other.id == ignoreId || other.hidden) return@forEach
        if (other is Item.Sticker && isOverlay(other.sticker)) return@forEach
        val o = other.box.bounds()
        xTargets += o.left
        xTargets += other.box.cx
        xTargets += o.right
        yTargets += o.top
        yTargets += other.box.cy
        yTargets += o.bottom
    }
    val dx = bestSnap(floatArrayOf(b.left, box.cx, b.right), xTargets, threshold)
    val dy = bestSnap(floatArrayOf(b.top, box.cy, b.bottom), yTargets, threshold)
    val cx = box.cx + (dx ?: 0f)
    val cy = box.cy + (dy ?: 0f)
    fun hits(edges: FloatArray, targets: List<Float>, delta: Float?): List<Float> {
        if (delta == null) return emptyList()
        return targets.filter { t -> edges.any { abs(it + delta - t) < 0.5f } }.distinct()
    }
    return Snap(
        cx, cy,
        hits(floatArrayOf(b.left, box.cx, b.right), xTargets, dx),
        hits(floatArrayOf(b.top, box.cy, b.bottom), yTargets, dy),
    )
}

private fun bestSnap(edges: FloatArray, targets: List<Float>, threshold: Float): Float? {
    var best: Float? = null
    var bestAbs = threshold
    for (target in targets) {
        for (edge in edges) {
            val d = target - edge
            if (abs(d) < bestAbs) {
                bestAbs = abs(d)
                best = d
            }
        }
    }
    return best
}

/** Profile grids show every post as a 3:4 tile. */
const val GRID_ASPECT = 3f / 4f

/** The part of the first panel a profile grid keeps: cropped to 3:4 about its middle. */
fun Project.gridCrop(): Bounds {
    val h = height
    return if (PANEL_W / h > GRID_ASPECT) {
        val w = h * GRID_ASPECT
        Bounds((PANEL_W - w) / 2, 0f, (PANEL_W + w) / 2, h)
    } else {
        val ch = PANEL_W / GRID_ASPECT
        Bounds(0f, (h - ch) / 2, PANEL_W, (h + ch) / 2)
    }
}

/** Pulls a rotation onto the nearest 45° when it is within `window` degrees of it. */
fun snapAngle(degrees: Float, window: Float = 3f): Float {
    val nearest = Math.round(degrees / 45f) * 45f
    return if (abs(degrees - nearest) < window) nearest else degrees
}

/** The area of the box the photo shows, in local coordinates, once the mat is taken off. */
fun Item.Photo.window(): Bounds {
    val hw = box.w / 2
    val hh = box.h / 2
    return Bounds(-hw + border, -hh + border, hw - border, hh - border - chin)
}

/** Where the whole photo sits, in local coordinates: scaled to cover the window, then panned. */
fun Item.Photo.coverRect(): Bounds {
    val win = window()
    val ww = max(1f, win.right - win.left)
    val wh = max(1f, win.bottom - win.top)
    val scale = max(ww / max(1, pw), wh / max(1, ph)) * zoom
    val dw = pw * scale
    val dh = ph * scale
    val cx = (win.left + win.right) / 2 + panX * (dw - ww) / 2
    val cy = (win.top + win.bottom) / 2 + panY * (dh - wh) / 2
    return Bounds(cx - dw / 2, cy - dh / 2, cx + dw / 2, cy + dh / 2)
}

/** The crop gesture: moves the photo inside its frame by a canvas-space drag, then zooms. */
fun Item.Photo.cropped(dx: Float, dy: Float, zoomBy: Float): Item.Photo {
    val win = window()
    val ww = max(1f, win.right - win.left)
    val wh = max(1f, win.bottom - win.top)
    val nextZoom = (zoom * zoomBy).coerceIn(1f, 8f)
    val scale = max(ww / max(1, pw), wh / max(1, ph)) * nextZoom
    val excessX = (pw * scale - ww) / 2
    val excessY = (ph * scale - wh) / 2
    val local = box.rotateToLocal(dx, dy)
    return copy(
        zoom = nextZoom,
        panX = if (excessX > 0.5f) (panX + local.x / excessX).coerceIn(-1f, 1f) else 0f,
        panY = if (excessY > 0.5f) (panY + local.y / excessY).coerceIn(-1f, 1f) else 0f,
    )
}
