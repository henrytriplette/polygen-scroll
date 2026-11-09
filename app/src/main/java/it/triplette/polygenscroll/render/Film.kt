package it.triplette.polygenscroll.render

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import it.triplette.polygenscroll.model.Look
import java.util.Random
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * What a look lays over each frame once its colour is graded: vignette, then a light leak, then
 * grain on top of everything, as it sits in the film itself. `fill` paints the frame's outline
 * with the paint it's given, so each layer follows the frame's shape.
 */
internal object Film {
    /** Grain size in canvas units at full size. */
    const val GRAIN_PX = 2f
    private const val TILE = 128
    private const val GRAIN_SIGMA = 46.0
    private const val VIGNETTE_DARK = 0.8f
    private const val LEAK_STRENGTH = 0.75f
    private const val LEAK_CORE = 0xFF9A3C
    private const val LEAK_EDGE = 0xE5452B

    /**
     * Grey noise around mid grey, which an overlay blend leaves unchanged on average. One tile,
     * made once from a fixed seed, so every surface and every export shows the same grain.
     */
    private val tile: Bitmap by lazy {
        val r = Random(7)
        val px = IntArray(TILE * TILE) {
            val v = (128 + r.nextGaussian() * GRAIN_SIGMA).toInt().coerceIn(0, 255)
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        Bitmap.createBitmap(px, TILE, TILE, Bitmap.Config.ARGB_8888)
    }

    fun overlays(look: Look, rect: RectF, alpha: Int, outputScale: Float, seed: Int, paint: Paint, matrix: Matrix, fill: (Paint) -> Unit) {
        if (look.vignette > 0f) {
            // Darkens towards the frame's corners, the way an old lens falls off.
            paint.reset()
            paint.isAntiAlias = true
            val reach = hypot(rect.width(), rect.height()) / 2
            val edge = (look.vignette * VIGNETTE_DARK * alpha).toInt().coerceIn(0, 255)
            paint.shader = RadialGradient(
                rect.centerX(), rect.centerY(), reach.coerceAtLeast(1f),
                intArrayOf(0, 0, edge shl 24), floatArrayOf(0f, 0.42f, 1f), Shader.TileMode.CLAMP,
            )
            fill(paint)
        }
        if (look.leak > 0f) {
            leak(paint, rect, look.leak, alpha, seed)
            fill(paint)
        }
        if (look.grain > 0f) {
            grain(paint, matrix, look.grain, alpha, outputScale, seed)
            fill(paint)
        }
        paint.reset()
    }

    /**
     * Grain blended over what's already drawn. Below one output pixel per grain it would average
     * away to nothing, so on small previews each grain grows to a whole screen pixel instead.
     */
    fun grain(paint: Paint, matrix: Matrix, amount: Float, alpha: Int, outputScale: Float, seed: Int) {
        paint.reset()
        paint.isAntiAlias = true
        paint.isFilterBitmap = true
        val cell = max(GRAIN_PX, 1f / outputScale.coerceAtLeast(0.01f))
        val shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        matrix.setScale(cell, cell)
        // Each frame starts somewhere else in the tile, so neighbouring frames don't repeat.
        matrix.postTranslate((seed and 0x7F) * cell, (seed ushr 7 and 0x7F) * cell)
        shader.setLocalMatrix(matrix)
        paint.shader = shader
        paint.blendMode = BlendMode.OVERLAY
        paint.alpha = (amount * alpha).toInt().coerceIn(0, 255)
    }

    /** A warm glow from just outside one edge; which edge, and where along it, follows the frame. */
    private fun leak(paint: Paint, rect: RectF, amount: Float, alpha: Int, seed: Int) {
        paint.reset()
        paint.isAntiAlias = true
        val side = seed ushr 3 and 3
        val along = 0.15f + 0.7f * ((seed ushr 5 and 0xFF) / 255f)
        val out = min(rect.width(), rect.height()) * 0.12f
        val cx: Float
        val cy: Float
        when (side) {
            0 -> { cx = rect.left - out; cy = rect.top + rect.height() * along }
            1 -> { cx = rect.right + out; cy = rect.top + rect.height() * along }
            2 -> { cx = rect.left + rect.width() * along; cy = rect.top - out }
            else -> { cx = rect.left + rect.width() * along; cy = rect.bottom + out }
        }
        val a = (amount * LEAK_STRENGTH * alpha).toInt().coerceIn(0, 255)
        paint.shader = RadialGradient(
            cx, cy, (max(rect.width(), rect.height()) * 0.6f).coerceAtLeast(1f),
            intArrayOf((a shl 24) or LEAK_CORE, (a * 55 / 100 shl 24) or LEAK_EDGE, LEAK_EDGE),
            floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP,
        )
        // Hard light rather than screen: screen has no room left on a pale photo, while hard light
        // lifts red and pulls blue down, so the leak burns orange on light and dark alike.
        paint.blendMode = BlendMode.HARD_LIGHT
    }
}
