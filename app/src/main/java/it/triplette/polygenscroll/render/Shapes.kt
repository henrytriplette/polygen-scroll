package it.triplette.polygenscroll.render

import android.graphics.Path
import android.graphics.RectF
import it.triplette.polygenscroll.model.FrameShape
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Outlines for shaped frames. Every shape fills its rectangle, so a frame's box, handles and
 * snapping work the same whatever it is cut to. The edged ones are fiddly to build (a stamp is a
 * rectangle less a hundred holes), so built paths are kept for the next frame.
 */
class FrameShapes {
    private data class Key(val shape: FrameShape, val l: Float, val t: Float, val r: Float, val b: Float, val rx: Float, val ry: Float, val seed: Int)

    private val cache = object : LinkedHashMap<Key, Path>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Path>?) = size > 48
    }

    /** The shape filling `rect`. `rx`/`ry` round a plain rectangle's corners; `seed` keeps torn edges steady. */
    fun path(shape: FrameShape, rect: RectF, rx: Float, ry: Float, seed: Int): Path {
        val key = Key(shape, rect.left, rect.top, rect.right, rect.bottom, if (shape == FrameShape.RECT) rx else 0f, if (shape == FrameShape.RECT) ry else 0f, if (shape == FrameShape.TORN) seed else 0)
        return cache.getOrPut(key) { build(shape, RectF(rect), rx, ry, seed) }
    }

    private fun build(shape: FrameShape, r: RectF, rx: Float, ry: Float, seed: Int): Path {
        val p = Path()
        val w = r.width()
        val h = r.height()
        val cx = r.centerX()
        val cy = r.centerY()
        when (shape) {
            FrameShape.RECT -> p.addRoundRect(r, rx, ry, Path.Direction.CW)
            FrameShape.OVAL -> p.addOval(r, Path.Direction.CW)
            FrameShape.PILL -> {
                val rr = min(w, h) / 2
                p.addRoundRect(r, rr, rr, Path.Direction.CW)
            }
            FrameShape.ARCH -> {
                // A full semicircle on top when the frame is tall enough, else a flatter half-ellipse.
                val rise = min(w / 2, h)
                p.moveTo(r.left, r.bottom)
                p.lineTo(r.left, r.top + rise)
                p.arcTo(RectF(r.left, r.top, r.right, r.top + rise * 2), 180f, 180f, false)
                p.lineTo(r.right, r.bottom)
                p.close()
            }
            FrameShape.HEXAGON -> polygon(p, r, floatArrayOf(0f, 0.5f, 0.25f, 0f, 0.75f, 0f, 1f, 0.5f, 0.75f, 1f, 0.25f, 1f))
            FrameShape.DIAMOND -> polygon(p, r, floatArrayOf(0.5f, 0f, 1f, 0.5f, 0.5f, 1f, 0f, 0.5f))
            FrameShape.HEART -> {
                fun x(f: Float) = r.left + w * f
                fun y(f: Float) = r.top + h * f
                p.moveTo(x(0.5f), y(1f))
                p.cubicTo(x(0.18f), y(0.78f), x(0f), y(0.56f), x(0f), y(0.3f))
                p.cubicTo(x(0f), y(0.12f), x(0.13f), y(0f), x(0.28f), y(0f))
                p.cubicTo(x(0.4f), y(0f), x(0.47f), y(0.07f), x(0.5f), y(0.17f))
                p.cubicTo(x(0.53f), y(0.07f), x(0.6f), y(0f), x(0.72f), y(0f))
                p.cubicTo(x(0.87f), y(0f), x(1f), y(0.12f), x(1f), y(0.3f))
                p.cubicTo(x(1f), y(0.56f), x(0.82f), y(0.78f), x(0.5f), y(1f))
                p.close()
            }
            FrameShape.STAR -> {
                // Five points, the lower pair resting on the bottom edge.
                val pts = FloatArray(20)
                for (i in 0 until 10) {
                    val a = -PI / 2 + i * PI / 5
                    val k = if (i % 2 == 0) 1f else 0.48f
                    pts[i * 2] = (0.5f + 0.5f * k * cos(a).toFloat())
                    pts[i * 2 + 1] = (0.5f * k * sin(a).toFloat())
                }
                // Stretch so the outline spans the full height.
                var lo = Float.MAX_VALUE
                var hi = -Float.MAX_VALUE
                for (i in 0 until 10) {
                    lo = min(lo, pts[i * 2 + 1])
                    hi = max(hi, pts[i * 2 + 1])
                }
                for (i in 0 until 10) pts[i * 2 + 1] = (pts[i * 2 + 1] - lo) / (hi - lo)
                polygon(p, r, pts)
            }
            FrameShape.FLOWER -> {
                val n = 192
                for (i in 0 until n) {
                    val a = 2 * PI * i / n
                    val k = (0.86f + 0.14f * cos(8 * a).toFloat())
                    val x = cx + (w / 2) * k * cos(a).toFloat()
                    val y = cy + (h / 2) * k * sin(a).toFloat()
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                p.close()
            }
            FrameShape.STAMP -> {
                // Perforations: half-circles bitten out along every edge, evenly from corner to corner.
                val hole = max(3f, min(w, h) * 0.022f)
                p.addRect(r, Path.Direction.CW)
                val holes = Path()
                fun edge(x0: Float, y0: Float, x1: Float, y1: Float) {
                    val len = kotlin.math.hypot(x1 - x0, y1 - y0)
                    val n = max(2, (len / (hole * 3.2f)).roundToInt())
                    for (i in 0..n) {
                        val f = i / n.toFloat()
                        holes.addCircle(x0 + (x1 - x0) * f, y0 + (y1 - y0) * f, hole, Path.Direction.CW)
                    }
                }
                edge(r.left, r.top, r.right, r.top)
                edge(r.left, r.bottom, r.right, r.bottom)
                edge(r.left, r.top, r.left, r.bottom)
                edge(r.right, r.top, r.right, r.bottom)
                p.op(holes, Path.Op.DIFFERENCE)
            }
            FrameShape.TORN -> {
                // Each edge wanders inwards by a seeded random amount, like paper torn by hand.
                val rnd = Random(seed.toLong())
                val amp = max(2f, min(w, h) * 0.03f)
                val step = max(3f, min(w, h) * 0.018f)
                fun walk(x0: Float, y0: Float, x1: Float, y1: Float, nx: Float, ny: Float, first: Boolean) {
                    val len = kotlin.math.hypot(x1 - x0, y1 - y0)
                    val n = max(2, (len / step).roundToInt())
                    for (i in 0 until n) {
                        val f = i / n.toFloat()
                        val d = amp * (0.2f + 0.8f * rnd.nextFloat())
                        val x = x0 + (x1 - x0) * f + nx * d
                        val y = y0 + (y1 - y0) * f + ny * d
                        if (first && i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                    }
                }
                walk(r.left, r.top, r.right, r.top, 0f, 1f, true)
                walk(r.right, r.top, r.right, r.bottom, -1f, 0f, false)
                walk(r.right, r.bottom, r.left, r.bottom, 0f, -1f, false)
                walk(r.left, r.bottom, r.left, r.top, 1f, 0f, false)
                p.close()
            }
        }
        return p
    }

    private fun polygon(p: Path, r: RectF, f: FloatArray) {
        p.moveTo(r.left + r.width() * f[0], r.top + r.height() * f[1])
        var i = 2
        while (i < f.size) {
            p.lineTo(r.left + r.width() * f[i], r.top + r.height() * f[i + 1])
            i += 2
        }
        p.close()
    }
}
