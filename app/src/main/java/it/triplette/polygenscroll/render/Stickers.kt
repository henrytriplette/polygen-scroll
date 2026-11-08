package it.triplette.polygenscroll.render

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import it.triplette.polygenscroll.model.OVERLAY_PREFIX
import it.triplette.polygenscroll.model.TextFont
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** Draw context: the sticker's own box runs from (0, 0) to (w, h). */
class StickerCtx(val c: Canvas, val w: Float, val h: Float, val color: Int, val p: Paint) {
    fun fill() {
        p.reset()
        p.isAntiAlias = true
        p.style = Paint.Style.FILL
        p.color = color
    }

    fun stroke(width: Float) {
        p.reset()
        p.isAntiAlias = true
        p.style = Paint.Style.STROKE
        p.strokeWidth = width
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.color = color
    }

    /** A polygon from fractions of the box. */
    fun poly(vararg f: Float): Path = Path().apply {
        moveTo(f[0] * w, f[1] * h)
        var i = 2
        while (i < f.size) {
            lineTo(f[i] * w, f[i + 1] * h)
            i += 2
        }
        close()
    }

    fun text(s: String, font: TextFont, size: Float, x: Float, y: Float, align: Paint.Align = Paint.Align.CENTER, tracking: Float = 0f) {
        fill()
        p.typeface = Fonts.get(font)
        p.textSize = size
        p.textAlign = align
        p.letterSpacing = tracking
        c.drawText(s, x, y, p)
    }
}

class StickerDef(
    val id: String,
    val name: String,
    val group: String,
    /** Width over height at the size it is first placed. */
    val aspect: Float,
    val tintable: Boolean = true,
    val draw: StickerCtx.() -> Unit,
) {
    val overlay: Boolean get() = id.startsWith(OVERLAY_PREFIX)
}

/** All original vector art: nothing here is an image file, so it stays sharp at any size. */
object Stickers {
    val groups = listOf("Marks", "Tape", "Film", "Frames", "Labels", "Overlays")

    private fun StickerCtx.star(points: Int, inner: Float) {
        val path = Path()
        val cx = w / 2
        val cy = h / 2
        for (i in 0 until points * 2) {
            val a = -PI / 2 + i * PI / points
            val r = if (i % 2 == 0) 1f else inner
            val x = cx + cos(a).toFloat() * cx * r
            val y = cy + sin(a).toFloat() * cy * r
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        fill()
        c.drawPath(path, p)
    }

    /** Tape body with pinking-shear ends. */
    private fun tapePath(w: Float, h: Float): Path = Path().apply {
        val teeth = 6
        val depth = h / teeth / 1.5f
        val step = h / teeth
        moveTo(depth, 0f)
        lineTo(w - depth, 0f)
        for (i in 0 until teeth) {
            lineTo(w, step * (i + 0.5f))
            lineTo(w - depth, step * (i + 1))
        }
        lineTo(depth, h)
        for (i in teeth - 1 downTo 0) {
            lineTo(0f, step * (i + 0.5f))
            lineTo(depth, step * i)
        }
        close()
    }

    private fun StickerCtx.tape(pattern: StickerCtx.() -> Unit) {
        val body = tapePath(w, h)
        fill()
        p.alpha = 190
        c.drawPath(body, p)
        c.save()
        c.clipPath(body)
        pattern()
        c.restore()
    }

    private fun StickerCtx.corners(len: Float, sw: Float, inset: Float = sw) {
        stroke(sw)
        p.strokeCap = Paint.Cap.SQUARE
        val l = inset
        val t = inset
        val r = w - inset
        val b = h - inset
        c.drawLine(l, t, l + len, t, p); c.drawLine(l, t, l, t + len, p)
        c.drawLine(r, t, r - len, t, p); c.drawLine(r, t, r, t + len, p)
        c.drawLine(l, b, l + len, b, p); c.drawLine(l, b, l, b - len, p)
        c.drawLine(r, b, r - len, b, p); c.drawLine(r, b, r, b - len, p)
    }

    private fun StickerCtx.window(l: Float, t: Float, r: Float, b: Float, round: Float = 0f) {
        val path = Path().apply {
            fillType = Path.FillType.EVEN_ODD
            addRect(0f, 0f, w, h, Path.Direction.CW)
            addRoundRect(RectF(l * w, t * h, r * w, b * h), round, round, Path.Direction.CW)
        }
        fill()
        c.drawPath(path, p)
    }

    private fun StickerCtx.film(frames: Int) {
        val holeH = h * 0.1f
        val holeW = holeH * 0.75f
        val path = Path().apply {
            fillType = Path.FillType.EVEN_ODD
            addRect(0f, 0f, w, h, Path.Direction.CW)
            val count = max(4, (w / (holeW * 2.2f)).toInt())
            val step = w / count
            for (i in 0 until count) {
                val x = step * (i + 0.5f) - holeW / 2
                addRoundRect(RectF(x, h * 0.04f, x + holeW, h * 0.04f + holeH), holeW * 0.2f, holeW * 0.2f, Path.Direction.CW)
                addRoundRect(RectF(x, h * 0.96f - holeH, x + holeW, h * 0.96f), holeW * 0.2f, holeW * 0.2f, Path.Direction.CW)
            }
            if (frames > 0) {
                val gap = h * 0.04f
                val fw = (w - gap * (frames + 1)) / frames
                for (i in 0 until frames) {
                    val x = gap + i * (fw + gap)
                    addRect(x, h * 0.18f, x + fw, h * 0.82f, Path.Direction.CW)
                }
            }
        }
        fill()
        c.drawPath(path, p)
    }

    private fun StickerCtx.label(text: String, font: TextFont = TextFont.DOTO, boxed: Boolean = true, pill: Boolean = false) {
        val size = h * 0.56f
        if (boxed) {
            stroke(h * 0.05f)
            val inset = h * 0.04f
            val r = if (pill) h / 2 else h * 0.12f
            c.drawRoundRect(RectF(inset, inset, w - inset, h - inset), r, r, p)
        }
        fill()
        p.typeface = Fonts.get(font)
        p.textSize = size
        p.textAlign = Paint.Align.CENTER
        p.letterSpacing = 0.06f
        // Shrink to fit: labels are placed at one aspect but the text widths differ.
        val room = w * 0.84f
        val measured = p.measureText(text)
        if (measured > room) p.textSize = size * room / measured
        val fm = p.fontMetrics
        c.drawText(text, w / 2, h / 2 - (fm.ascent + fm.descent) / 2, p)
    }

    // --- overlay tiles --------------------------------------------------------------------

    private fun tile(size: Int, draw: Canvas.(Paint) -> Unit): Bitmap =
        Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { b ->
            Canvas(b).draw(Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() })
        }

    private val grainTile by lazy {
        Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).also { b ->
            val r = Random(7)
            val px = IntArray(256 * 256) { (r.nextInt(70) shl 24) or 0xFFFFFF }
            b.setPixels(px, 0, 256, 0, 0, 256, 256)
        }
    }

    private val halftoneTile by lazy {
        tile(24) { p -> drawCircle(12f, 12f, 5f, p) }
    }

    private val scanTile by lazy {
        tile(12) { p -> drawRect(0f, 0f, 12f, 3f, p) }
    }

    private val dotTile by lazy {
        tile(54) { p -> drawCircle(27f, 27f, 2.5f, p) }
    }

    private val gridTile by lazy {
        tile(120) { p ->
            p.style = Paint.Style.STROKE
            p.strokeWidth = 1.5f
            drawRect(0f, 0f, 120f, 120f, p)
        }
    }

    private val dustTile by lazy {
        tile(720) { p ->
            val r = Random(23)
            repeat(70) {
                p.alpha = 90 + r.nextInt(150)
                drawCircle(r.nextFloat() * 720f, r.nextFloat() * 720f, 0.8f + r.nextFloat() * 2.2f, p)
            }
            p.style = Paint.Style.STROKE
            p.strokeWidth = 1.2f
            repeat(6) {
                p.alpha = 110
                val x = r.nextFloat() * 720f
                val y = r.nextFloat() * 720f
                drawLine(x, y, x + r.nextFloat() * 28f - 14f, y + r.nextFloat() * 28f - 14f, p)
            }
        }
    }

    private fun StickerCtx.tiled(bitmap: Bitmap, scale: Float = 1f) {
        p.reset()
        p.isAntiAlias = false
        p.isFilterBitmap = true
        val shader = BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        if (scale != 1f) shader.setLocalMatrix(Matrix().apply { setScale(scale, scale) })
        p.shader = shader
        p.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        c.drawRect(0f, 0f, w, h, p)
    }

    private fun StickerCtx.paintShader(shader: Shader) {
        p.reset()
        p.isAntiAlias = true
        p.shader = shader
        c.drawRect(0f, 0f, w, h, p)
    }

    private fun transparent(color: Int) = color and 0x00FFFFFF

    // --- the library ----------------------------------------------------------------------

    val all: List<StickerDef> = listOf(
        // Marks
        StickerDef("spark", "Spark", "Marks", 1f) {
            val path = Path().apply {
                moveTo(w / 2, 0f)
                quadTo(w / 2, h / 2, w, h / 2)
                quadTo(w / 2, h / 2, w / 2, h)
                quadTo(w / 2, h / 2, 0f, h / 2)
                quadTo(w / 2, h / 2, w / 2, 0f)
                close()
            }
            fill(); c.drawPath(path, p)
        },
        StickerDef("star", "Star", "Marks", 1f) { star(5, 0.42f) },
        StickerDef("burst", "Burst", "Marks", 1f) { star(12, 0.72f) },
        StickerDef("flower", "Bloom", "Marks", 1f) {
            fill()
            for (i in 0 until 6) {
                val a = i * PI / 3
                c.drawCircle(w / 2 + cos(a).toFloat() * w * 0.27f, h / 2 + sin(a).toFloat() * h * 0.27f, w * 0.2f, p)
            }
            c.drawCircle(w / 2, h / 2, w * 0.2f, p)
        },
        StickerDef("asterisk", "Asterisk", "Marks", 1f) {
            stroke(w * 0.1f)
            for (i in 0 until 3) {
                val a = i * PI / 3 + PI / 2
                val dx = cos(a).toFloat() * w * 0.44f
                val dy = sin(a).toFloat() * h * 0.44f
                c.drawLine(w / 2 - dx, h / 2 - dy, w / 2 + dx, h / 2 + dy, p)
            }
        },
        StickerDef("plus", "Plus", "Marks", 1f) {
            stroke(w * 0.08f)
            p.strokeCap = Paint.Cap.BUTT
            c.drawLine(w / 2, 0f, w / 2, h, p)
            c.drawLine(0f, h / 2, w, h / 2, p)
        },
        StickerDef("cross", "Cross", "Marks", 1f) {
            stroke(w * 0.08f)
            c.drawLine(w * 0.1f, h * 0.1f, w * 0.9f, h * 0.9f, p)
            c.drawLine(w * 0.9f, h * 0.1f, w * 0.1f, h * 0.9f, p)
        },
        StickerDef("heart", "Heart", "Marks", 1.1f) {
            val path = Path().apply {
                moveTo(w / 2, h)
                cubicTo(-w * 0.2f, h * 0.55f, w * 0.05f, -h * 0.12f, w / 2, h * 0.22f)
                cubicTo(w * 0.95f, -h * 0.12f, w * 1.2f, h * 0.55f, w / 2, h)
                close()
            }
            fill(); c.drawPath(path, p)
        },
        StickerDef("ring", "Ring", "Marks", 1f) {
            stroke(w * 0.05f)
            c.drawOval(RectF(w * 0.04f, h * 0.04f, w * 0.96f, h * 0.96f), p)
        },
        StickerDef("disc", "Disc", "Marks", 1f) {
            fill(); c.drawOval(RectF(0f, 0f, w, h), p)
        },
        StickerDef("scribble_ring", "Scribble ring", "Marks", 1.4f) {
            stroke(h * 0.03f)
            val path = Path()
            val steps = 80
            for (i in 0..steps) {
                val t = i / steps.toFloat()
                val a = -PI / 2 + t * PI * 4.1
                val wobble = 1f - 0.06f * t + 0.02f * sin(t * 40).toFloat()
                val x = w / 2 + cos(a).toFloat() * w * 0.46f * wobble
                val y = h / 2 + sin(a).toFloat() * h * 0.46f * wobble
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            c.drawPath(path, p)
        },
        StickerDef("arrow", "Arrow", "Marks", 2.4f) {
            stroke(h * 0.1f)
            c.drawLine(h * 0.06f, h / 2, w - h * 0.06f, h / 2, p)
            c.drawLine(w - h * 0.42f, h * 0.14f, w - h * 0.06f, h / 2, p)
            c.drawLine(w - h * 0.42f, h * 0.86f, w - h * 0.06f, h / 2, p)
        },
        StickerDef("arrow_curve", "Curved arrow", "Marks", 1.5f) {
            stroke(h * 0.06f)
            val path = Path().apply {
                moveTo(w * 0.04f, h * 0.2f)
                cubicTo(w * 0.3f, h * 1.1f, w * 0.7f, h * 0.95f, w * 0.94f, h * 0.3f)
            }
            c.drawPath(path, p)
            c.drawLine(w * 0.94f, h * 0.3f, w * 0.72f, h * 0.36f, p)
            c.drawLine(w * 0.94f, h * 0.3f, w * 0.98f, h * 0.56f, p)
        },
        StickerDef("squiggle", "Squiggle", "Marks", 4f) {
            stroke(h * 0.16f)
            val path = Path()
            for (i in 0..60) {
                val t = i / 60f
                val x = h * 0.1f + t * (w - h * 0.2f)
                val y = h / 2 + sin(t * PI * 8).toFloat() * h * 0.32f
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            c.drawPath(path, p)
        },
        StickerDef("underline", "Underline", "Marks", 6f) {
            stroke(h * 0.2f)
            val path = Path().apply {
                moveTo(h * 0.2f, h * 0.35f)
                quadTo(w * 0.5f, h * 0.05f, w - h * 0.2f, h * 0.3f)
                quadTo(w * 0.6f, h * 0.4f, w * 0.3f, h * 0.8f)
            }
            c.drawPath(path, p)
        },
        StickerDef("dots", "Dot row", "Marks", 5f) {
            fill()
            for (i in 0 until 5) c.drawCircle(w * (i + 0.5f) / 5, h / 2, h * 0.3f, p)
        },
        StickerDef("crosshair", "Crosshair", "Marks", 1f) {
            stroke(w * 0.025f)
            c.drawCircle(w / 2, h / 2, w * 0.3f, p)
            c.drawLine(w / 2, 0f, w / 2, h * 0.38f, p)
            c.drawLine(w / 2, h * 0.62f, w / 2, h, p)
            c.drawLine(0f, h / 2, w * 0.38f, h / 2, p)
            c.drawLine(w * 0.62f, h / 2, w, h / 2, p)
        },
        StickerDef("barcode", "Barcode", "Marks", 2.6f) {
            fill()
            val r = Random(11)
            var x = 0f
            while (x < w) {
                val bw = h * (0.02f + r.nextFloat() * 0.07f)
                c.drawRect(x, 0f, min(w, x + bw), h, p)
                x += bw + h * (0.02f + r.nextFloat() * 0.06f)
            }
        },

        // Tape
        StickerDef("tape", "Plain tape", "Tape", 3.6f) { tape { } },
        StickerDef("tape_stripes", "Striped tape", "Tape", 3.6f) {
            tape {
                p.reset()
                p.isAntiAlias = true
                p.style = Paint.Style.STROKE
                p.strokeWidth = h * 0.12f
                p.color = 0x55000000
                var x = -h
                while (x < w) {
                    c.drawLine(x, h, x + h, 0f, p)
                    x += h * 0.45f
                }
            }
        },
        StickerDef("tape_dots", "Dotted tape", "Tape", 3.6f) {
            tape {
                p.reset()
                p.isAntiAlias = true
                p.color = 0x55000000
                val step = h * 0.32f
                var y = step / 2
                var odd = false
                while (y < h) {
                    var x = if (odd) step else step / 2
                    while (x < w) {
                        c.drawCircle(x, y, h * 0.06f, p)
                        x += step
                    }
                    y += step * 0.86f
                    odd = !odd
                }
            }
        },
        StickerDef("tape_grid", "Grid tape", "Tape", 3.6f) {
            tape {
                p.reset()
                p.style = Paint.Style.STROKE
                p.strokeWidth = h * 0.025f
                p.color = 0x55000000
                val step = h * 0.25f
                var x = 0f
                while (x < w) { c.drawLine(x, 0f, x, h, p); x += step }
                var y = 0f
                while (y < h) { c.drawLine(0f, y, w, y, p); y += step }
            }
        },
        StickerDef("paper_torn", "Torn paper", "Tape", 3f) {
            val r = Random(3)
            val path = Path()
            path.moveTo(0f, h * 0.1f)
            var x = 0f
            while (x < w) {
                x += h * 0.1f
                path.lineTo(min(x, w), h * (0.03f + r.nextFloat() * 0.1f))
            }
            while (x > 0f) {
                x -= h * 0.1f
                path.lineTo(max(x, 0f), h * (0.87f + r.nextFloat() * 0.1f))
            }
            path.close()
            fill(); c.drawPath(path, p)
        },

        // Film
        StickerDef("film_strip", "Film strip", "Film", 5f) { film(0) },
        StickerDef("film_frames", "Film frames", "Film", 3.2f) { film(3) },
        StickerDef("viewfinder", "Viewfinder", "Film", 0.8f) {
            corners(w * 0.14f, w * 0.008f, w * 0.05f)
            stroke(w * 0.006f)
            c.drawLine(w / 2 - w * 0.03f, h / 2, w / 2 + w * 0.03f, h / 2, p)
            c.drawLine(w / 2, h / 2 - w * 0.03f, w / 2, h / 2 + w * 0.03f, p)
            text("REC", TextFont.MONO_BOLD, w * 0.04f, w * 0.13f, h * 0.1f + w * 0.03f, Paint.Align.LEFT, 0.1f)
            fill(); c.drawCircle(w * 0.1f, h * 0.1f + w * 0.018f, w * 0.012f, p)
            text("00:00:24:12", TextFont.MONO, w * 0.03f, w * 0.9f, h * 0.92f, Paint.Align.RIGHT, 0.08f)
        },
        StickerDef("slide_mount", "Slide mount", "Film", 1f) {
            window(0.16f, 0.2f, 0.84f, 0.8f, w * 0.015f)
            p.color = 0x88000000.toInt()
            p.typeface = Fonts.get(TextFont.MONO_BOLD)
            p.textSize = h * 0.05f
            p.textAlign = Paint.Align.CENTER
            c.drawText("KD-24", w / 2, h * 0.13f, p)
        },
        StickerDef("frame_no", "Frame number", "Film", 3f) {
            text("▶ 24A", TextFont.MONO_BOLD, h * 0.6f, w / 2, h * 0.72f)
        },
        StickerDef("sprockets", "Sprocket edge", "Film", 12f) {
            fill()
            val hw = h * 0.5f
            val count = (w / (hw * 2.2f)).toInt().coerceAtLeast(1)
            val step = w / count
            for (i in 0 until count) {
                val x = step * (i + 0.5f) - hw / 2
                c.drawRoundRect(RectF(x, h * 0.15f, x + hw, h * 0.85f), hw * 0.2f, hw * 0.2f, p)
            }
        },

        // Frames
        StickerDef("instant", "Instant frame", "Frames", 0.82f) {
            window(0.07f, 0.06f, 0.93f, 0.8f)
        },
        StickerDef("line_frame", "Line frame", "Frames", 0.8f) {
            stroke(min(w, h) * 0.012f)
            p.strokeCap = Paint.Cap.SQUARE
            val i = min(w, h) * 0.02f
            c.drawRect(i, i, w - i, h - i, p)
        },
        StickerDef("double_frame", "Double frame", "Frames", 0.8f) {
            stroke(min(w, h) * 0.008f)
            p.strokeCap = Paint.Cap.SQUARE
            val i = min(w, h) * 0.015f
            val j = min(w, h) * 0.05f
            c.drawRect(i, i, w - i, h - i, p)
            c.drawRect(j, j, w - j, h - j, p)
        },
        StickerDef("brackets", "Brackets", "Frames", 0.8f) {
            corners(min(w, h) * 0.16f, min(w, h) * 0.014f)
        },
        StickerDef("stamp_edge", "Stamp edge", "Frames", 0.8f) {
            val r = min(w, h) * 0.022f
            val path = Path().apply {
                fillType = Path.FillType.EVEN_ODD
                addRect(0f, 0f, w, h, Path.Direction.CW)
                addRect(w * 0.08f, w * 0.08f, w * 0.92f, h - w * 0.08f, Path.Direction.CW)
            }
            fill()
            c.save()
            val edge = Path().apply {
                fillType = Path.FillType.EVEN_ODD
                addRect(0f, 0f, w, h, Path.Direction.CW)
                val nx = (w / (r * 3)).toInt().coerceAtLeast(1)
                val ny = (h / (r * 3)).toInt().coerceAtLeast(1)
                for (i in 0..nx) {
                    addCircle(w * i / nx, 0f, r, Path.Direction.CW)
                    addCircle(w * i / nx, h, r, Path.Direction.CW)
                }
                for (i in 1 until ny) {
                    addCircle(0f, h * i / ny, r, Path.Direction.CW)
                    addCircle(w, h * i / ny, r, Path.Direction.CW)
                }
            }
            c.clipPath(edge)
            c.drawPath(path, p)
            c.restore()
        },
        StickerDef("window_bar", "Window bar", "Frames", 8f) {
            stroke(h * 0.06f)
            p.strokeCap = Paint.Cap.SQUARE
            c.drawRect(h * 0.03f, h * 0.03f, w - h * 0.03f, h - h * 0.03f, p)
            fill()
            for (i in 0 until 3) c.drawCircle(h * (0.5f + i * 0.5f), h / 2, h * 0.14f, p)
        },
        StickerDef("rule", "Rule", "Frames", 20f) {
            fill(); c.drawRect(0f, h * 0.35f, w, h * 0.65f, p)
        },

        // Labels
        StickerDef("label_swipe", "Swipe", "Labels", 3f) { label("SWIPE →", pill = true) },
        StickerDef("label_more", "More", "Labels", 3f) { label("MORE →", TextFont.MONO_BOLD, pill = true) },
        StickerDef("label_new", "New", "Labels", 2.2f) { label("NEW") },
        StickerDef("label_vol", "Vol. 01", "Labels", 3f) { label("VOL.01") },
        StickerDef("label_field", "Field notes", "Labels", 4.4f) { label("FIELD NOTES", TextFont.MONO_BOLD) },
        StickerDef("label_dump", "Photo dump", "Labels", 4.4f) { label("PHOTO DUMP", boxed = false) },
        StickerDef("label_part", "Part one", "Labels", 3.2f) { label("PART ONE", TextFont.GROTESK_BOLD) },
        StickerDef("label_end", "The end", "Labels", 3.2f) { label("THE END", TextFont.SERIF_ITALIC, boxed = false) },
        StickerDef("label_roll", "Roll", "Labels", 3.4f) { label("ROLL 01", TextFont.MONO_BOLD, boxed = false) },
        StickerDef("label_seal", "Seal", "Labels", 1f) {
            stroke(w * 0.02f)
            c.drawCircle(w / 2, h / 2, w * 0.47f, p)
            c.drawCircle(w / 2, h / 2, w * 0.38f, p)
            text("OK", TextFont.DOTO, w * 0.34f, w / 2, h * 0.62f)
        },

        // Overlays span the whole canvas and keep doing so as it changes shape.
        StickerDef(OVERLAY_PREFIX + "grain", "Grain", "Overlays", 1f) { tiled(grainTile, 2f) },
        StickerDef(OVERLAY_PREFIX + "dust", "Dust", "Overlays", 1f) { tiled(dustTile) },
        StickerDef(OVERLAY_PREFIX + "halftone", "Halftone", "Overlays", 1f) { tiled(halftoneTile) },
        StickerDef(OVERLAY_PREFIX + "scan", "Scan lines", "Overlays", 1f) { tiled(scanTile) },
        StickerDef(OVERLAY_PREFIX + "dotgrid", "Dot grid", "Overlays", 1f) { tiled(dotTile) },
        StickerDef(OVERLAY_PREFIX + "grid", "Line grid", "Overlays", 1f) { tiled(gridTile) },
        StickerDef(OVERLAY_PREFIX + "fade_bottom", "Fade bottom", "Overlays", 1f) {
            paintShader(LinearGradient(0f, h * 0.45f, 0f, h, transparent(color), color, Shader.TileMode.CLAMP))
        },
        StickerDef(OVERLAY_PREFIX + "fade_top", "Fade top", "Overlays", 1f) {
            paintShader(LinearGradient(0f, 0f, 0f, h * 0.45f, color, transparent(color), Shader.TileMode.CLAMP))
        },
        StickerDef(OVERLAY_PREFIX + "sweep", "Light sweep", "Overlays", 1f) {
            paintShader(
                LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(transparent(color), color and 0x66FFFFFF, transparent(color), color and 0x44FFFFFF, transparent(color)),
                    floatArrayOf(0f, 0.3f, 0.5f, 0.72f, 1f),
                    Shader.TileMode.CLAMP,
                ),
            )
        },
        StickerDef(OVERLAY_PREFIX + "glow", "Corner glow", "Overlays", 1f) {
            val r = max(1f, max(w, h) * 0.5f)
            paintShader(RadialGradient(0f, h, r, color and 0xAAFFFFFF.toInt(), transparent(color), Shader.TileMode.CLAMP))
        },
    )

    private val byId = all.associateBy { it.id }

    /** Drawn stickers first, then the emoji sets. */
    val allGroups: List<String> = groups + Emoji.groups

    fun inGroup(group: String): List<StickerDef> =
        if (group in groups) all.filter { it.group == group } else Emoji.all.filter { it.group == group }

    fun get(id: String): StickerDef? = byId[id] ?: Emoji.get(id)
}
