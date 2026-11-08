package it.triplette.polygenscroll.render

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import it.triplette.polygenscroll.model.Bounds
import it.triplette.polygenscroll.model.Item
import it.triplette.polygenscroll.model.Project
import it.triplette.polygenscroll.model.TextAlign
import it.triplette.polygenscroll.model.TextFont
import it.triplette.polygenscroll.model.coverRect
import it.triplette.polygenscroll.model.luminance
import it.triplette.polygenscroll.model.window
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Where a frame's pixels come from. `needW`/`needH` are the on-output size of the whole photo. */
fun interface PhotoSource {
    fun get(file: String, needW: Int, needH: Int): Bitmap?
}

enum class RenderMode {
    /** Empty frames show the plus sign, inviting a tap. */
    EDIT,

    /** Empty frames show a tonal stand-in, for the template gallery. */
    SAMPLE,

    /** Empty frames are left out entirely. */
    EXPORT,
}

/**
 * The one renderer. The editor, thumbnails, previews and export all draw through here, so what
 * you arrange is what comes out. Not thread-safe: use one instance per thread.
 */
class SceneRenderer {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stickerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shaderMatrix = Matrix()
    private val rect = RectF()

    private data class TextKey(
        val text: String, val font: TextFont, val size: Float, val width: Int,
        val align: TextAlign, val tracking: Float, val color: Int,
    )

    private val layouts = object : LinkedHashMap<TextKey, StaticLayout>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<TextKey, StaticLayout>?) = size > 64
    }

    /**
     * Draws the canvas in project coordinates; the caller sets up translation and scale.
     * `outputScale` is output pixels per canvas unit, which decides how large a photo is asked for.
     * Items entirely outside `visible` are skipped, so their photos are never even requested.
     */
    fun draw(
        canvas: Canvas,
        project: Project,
        photos: PhotoSource,
        mode: RenderMode,
        outputScale: Float = 1f,
        visible: Bounds? = null,
    ) {
        drawGround(canvas, project)
        project.items.forEach { item ->
            if (!item.hidden && (visible == null || mayShow(item, visible))) {
                drawItem(canvas, project, item, photos, mode, outputScale)
            }
        }
    }

    private fun mayShow(item: Item, visible: Bounds): Boolean {
        val b = item.box.bounds()
        // A drop shadow reaches past the box.
        val reach = if (item is Item.Photo && item.shadow) min(item.box.w, item.box.h) * SHADOW_REACH else 0f
        return Bounds(b.left - reach, b.top - reach, b.right + reach, b.bottom + reach).overlaps(visible)
    }

    private fun drawGround(canvas: Canvas, project: Project) {
        val g = project.ground
        paint.reset()
        val second = g.color2
        if (second == null) {
            paint.color = g.color
        } else {
            val a = Math.toRadians(g.angle.toDouble())
            val cx = project.width / 2
            val cy = project.height / 2
            val reach = (abs(cos(a)) * project.width + abs(sin(a)) * project.height).toFloat() / 2
            paint.shader = LinearGradient(
                cx - cos(a).toFloat() * reach, cy - sin(a).toFloat() * reach,
                cx + cos(a).toFloat() * reach, cy + sin(a).toFloat() * reach,
                g.color, second, Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, project.width, project.height, paint)
        paint.shader = null
    }

    /** One item on its own, outside any project: the photo carried under a finger. */
    fun drawItem(canvas: Canvas, item: Item, photos: PhotoSource, mode: RenderMode, outputScale: Float) =
        drawItem(canvas, LOOSE, item, photos, mode, outputScale)

    private fun drawItem(canvas: Canvas, project: Project, item: Item, photos: PhotoSource, mode: RenderMode, outputScale: Float) {
        val b = item.box
        canvas.save()
        canvas.translate(b.cx, b.cy)
        canvas.rotate(b.rot)
        when (item) {
            is Item.Photo -> drawPhoto(canvas, project, item, photos, mode, outputScale)
            is Item.Text -> drawText(canvas, item)
            is Item.Sticker -> drawSticker(canvas, item)
        }
        canvas.restore()
    }

    private fun drawPhoto(canvas: Canvas, project: Project, item: Item.Photo, photos: PhotoSource, mode: RenderMode, outputScale: Float) {
        if (item.file == null && mode == RenderMode.EXPORT) return
        val b = item.box
        val alpha = (item.opacity * 255).toInt().coerceIn(0, 255)
        rect.set(-b.w / 2, -b.h / 2, b.w / 2, b.h / 2)
        val rx = min(item.radius, b.w / 2)
        val ry = min(item.radius, b.h / 2)

        if (item.shadow) {
            paint.reset()
            paint.isAntiAlias = true
            paint.color = if (item.border > 0f) item.borderColor else 0xFF808080.toInt()
            paint.alpha = alpha
            val m = min(b.w, b.h)
            paint.setShadowLayer(m * SHADOW_BLUR, 0f, m * SHADOW_DROP, 0x66000000)
            canvas.drawRoundRect(rect, rx, ry, paint)
            paint.clearShadowLayer()
        }
        if (item.border > 0f || item.chin > 0f) {
            paint.reset()
            paint.isAntiAlias = true
            paint.color = item.borderColor
            paint.alpha = alpha
            canvas.drawRoundRect(rect, rx, ry, paint)
        }

        val win = item.window()
        rect.set(win.left, win.top, win.right, win.bottom)
        val irx = max(0f, rx - item.border)
        val iry = max(0f, ry - item.border)

        val file = item.file
        if (file == null) {
            drawEmptyFrame(canvas, project, item, mode, irx, iry)
            return
        }
        val cover = item.coverRect()
        val dw = cover.right - cover.left
        val dh = cover.bottom - cover.top
        val bitmap = photos.get(file, ceil(dw * outputScale).toInt(), ceil(dh * outputScale).toInt())
        paint.reset()
        paint.isAntiAlias = true
        if (bitmap == null) {
            // Still decoding: hold the frame's place instead of flashing the ground through.
            paint.color = 0xFF2A2A2A.toInt()
            paint.alpha = alpha
            canvas.drawRoundRect(rect, irx, iry, paint)
            return
        }
        // A shader rather than a clip, so rounded corners stay antialiased on every canvas type.
        val shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        shaderMatrix.setScale(dw / bitmap.width, dh / bitmap.height)
        shaderMatrix.postTranslate(cover.left, cover.top)
        shader.setLocalMatrix(shaderMatrix)
        paint.shader = shader
        paint.isFilterBitmap = true
        paint.alpha = alpha
        canvas.drawRoundRect(rect, irx, iry, paint)
        paint.shader = null
        if (item.video != null && mode != RenderMode.EXPORT) drawVideoBadge(canvas, outputScale)
    }

    /** A play mark in the frame's corner, about the same size on screen at any zoom. */
    private fun drawVideoBadge(canvas: Canvas, outputScale: Float) {
        val s = min(VIDEO_BADGE_PX / outputScale.coerceAtLeast(0.01f), min(rect.width(), rect.height()) * 0.3f)
        val l = rect.left + s * 0.4f
        val t = rect.top + s * 0.4f
        paint.reset()
        paint.isAntiAlias = true
        paint.color = 0x99000000.toInt()
        canvas.drawCircle(l + s / 2, t + s / 2, s / 2, paint)
        paint.color = 0xFFFFFFFF.toInt()
        val path = android.graphics.Path().apply {
            moveTo(l + s * 0.4f, t + s * 0.28f)
            lineTo(l + s * 0.74f, t + s * 0.5f)
            lineTo(l + s * 0.4f, t + s * 0.72f)
            close()
        }
        canvas.drawPath(path, paint)
    }

    private fun drawEmptyFrame(canvas: Canvas, project: Project, item: Item.Photo, mode: RenderMode, rx: Float, ry: Float) {
        val dark = luminance(item.borderColor.takeIf { item.border > 0f } ?: project.ground.color) < 0.5f
        paint.reset()
        paint.isAntiAlias = true
        if (mode == RenderMode.SAMPLE) {
            // A soft gradient per frame, so a template reads as photos at thumbnail size.
            val seed = item.id.hashCode()
            val top = SAMPLE_TONES[(seed and 0x7FFFFFFF) % SAMPLE_TONES.size]
            val bottom = SAMPLE_TONES[((seed ushr 8) and 0x7FFFFFFF) % SAMPLE_TONES.size]
            paint.shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom, top, bottom, Shader.TileMode.CLAMP)
            canvas.drawRoundRect(rect, rx, ry, paint)
            paint.shader = null
            return
        }
        paint.color = if (dark) 0xFF1E1E1E.toInt() else 0xFFE2E2E2.toInt()
        canvas.drawRoundRect(rect, rx, ry, paint)
        paint.color = if (dark) 0xFF7D7D7D.toInt() else 0xFF767676.toInt()
        paint.style = Paint.Style.STROKE
        // Its own outline, so frames that overlap in a layout still read as separate slots.
        paint.strokeWidth = 3f
        canvas.drawRoundRect(rect, rx, ry, paint)
        val m = min(rect.width(), rect.height())
        val arm = min(m * 0.14f, 64f)
        paint.strokeWidth = max(3f, arm * 0.1f)
        val cx = rect.centerX()
        val cy = rect.centerY()
        canvas.drawLine(cx - arm, cy, cx + arm, cy, paint)
        canvas.drawLine(cx, cy - arm, cx, cy + arm, paint)
    }

    private fun drawText(canvas: Canvas, item: Item.Text) {
        val b = item.box
        val layout = layout(item)
        val pad = item.size * 0.28f
        item.background?.let { bg ->
            paint.reset()
            paint.isAntiAlias = true
            paint.color = bg
            paint.alpha = (((bg ushr 24) and 0xFF) * item.opacity).toInt().coerceIn(0, 255)
            rect.set(-b.w / 2 - pad, -layout.height / 2f - pad * 0.6f, b.w / 2 + pad, layout.height / 2f + pad * 0.6f)
            canvas.drawRoundRect(rect, item.size * 0.12f, item.size * 0.12f, paint)
        }
        val needsLayer = item.opacity < 1f
        if (needsLayer) {
            rect.set(-b.w / 2 - pad, -layout.height / 2f - pad, b.w / 2 + pad, layout.height / 2f + pad)
            canvas.saveLayerAlpha(rect, (item.opacity * 255).toInt())
        }
        canvas.save()
        canvas.translate(-b.w / 2, -layout.height / 2f)
        layout.draw(canvas)
        canvas.restore()
        if (needsLayer) canvas.restore()
    }

    private fun drawSticker(canvas: Canvas, item: Item.Sticker) {
        val def = Stickers.get(item.sticker) ?: return
        val b = item.box
        val needsLayer = item.opacity < 1f
        if (needsLayer) {
            rect.set(-b.w / 2, -b.h / 2, b.w / 2, b.h / 2)
            canvas.saveLayerAlpha(rect, (item.opacity * 255).toInt())
        }
        canvas.save()
        canvas.translate(-b.w / 2, -b.h / 2)
        def.draw(StickerCtx(canvas, b.w, b.h, item.color, stickerPaint))
        canvas.restore()
        if (needsLayer) canvas.restore()
    }

    /** Draws one sticker into a box, for the picker tiles. */
    fun drawStickerTile(canvas: Canvas, def: StickerDef, w: Float, h: Float, color: Int) {
        canvas.save()
        def.draw(StickerCtx(canvas, w, h, color, stickerPaint))
        canvas.restore()
    }

    private fun layout(item: Item.Text): StaticLayout {
        val width = max(1, item.box.w.toInt())
        val key = TextKey(item.text, item.font, item.size, width, item.align, item.tracking, item.color)
        return layouts.getOrPut(key) { buildLayout(item, width) }
    }

    /** Height the text needs at its current width and size. */
    fun measureHeight(item: Item.Text): Float = layout(item).height.toFloat()

    private fun buildLayout(item: Item.Text, width: Int): StaticLayout {
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Fonts.get(item.font)
            textSize = item.size
            color = item.color
            letterSpacing = item.tracking
        }
        val alignment = when (item.align) {
            TextAlign.START -> Layout.Alignment.ALIGN_NORMAL
            TextAlign.CENTER -> Layout.Alignment.ALIGN_CENTER
            TextAlign.END -> Layout.Alignment.ALIGN_OPPOSITE
        }
        return StaticLayout.Builder.obtain(item.text, 0, item.text.length, tp, width)
            .setAlignment(alignment)
            .setIncludePad(false)
            .setLineSpacing(0f, 1.05f)
            .build()
    }

    private companion object {
        const val SHADOW_BLUR = 0.04f
        const val SHADOW_DROP = 0.018f
        const val SHADOW_REACH = SHADOW_BLUR + SHADOW_DROP

        val LOOSE = Project("", "")
        const val VIDEO_BADGE_PX = 64f

        val SAMPLE_TONES = intArrayOf(
            0xFF6E6E6E.toInt(), 0xFF8F8A84.toInt(), 0xFF4E5358.toInt(), 0xFFB3AEA6.toInt(),
            0xFF3A3A3A.toInt(), 0xFF9AA1A6.toInt(), 0xFF5F574F.toInt(), 0xFFCBC6BE.toInt(),
        )
    }
}

/** Recomputes every text box's height, which only the Android text stack can measure. */
fun Project.fitText(renderer: SceneRenderer = SceneRenderer()): Project = copy(
    items = items.map { item ->
        if (item is Item.Text) item.copy(box = item.box.copy(h = renderer.measureHeight(item))) else item
    },
)
