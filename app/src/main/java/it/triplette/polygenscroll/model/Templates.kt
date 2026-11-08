package it.triplette.polygenscroll.model

import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** A ground plus the colours that read on it. */
data class Tone(val key: String, val ground: Ground, val ink: Int, val dim: Int, val mat: Int)

object Tones {
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val BLACK = 0xFF000000.toInt()
    val Black = Tone("black", Ground(BLACK), WHITE, 0xFF9A9A9A.toInt(), WHITE)
    val White = Tone("white", Ground(WHITE), 0xFF0A0A0A.toInt(), 0xFF616161.toInt(), WHITE)
    val Paper = Tone("paper", Ground(0xFFEFE9DD.toInt()), 0xFF1C1A16.toInt(), 0xFF6F695E.toInt(), 0xFFFBF8F1.toInt())
    val Dusk = Tone("dusk", Ground(0xFF14131C.toInt(), 0xFF3C2B3F.toInt(), 0f), 0xFFF4EFE9.toInt(), 0xFFA79FA8.toInt(), 0xFFF4EFE9.toInt())
    val Signal = Tone("signal", Ground(0xFFFF2B32.toInt()), WHITE, 0xFFFFD0D2.toInt(), WHITE)
}

/** Builds a template's items. Sizes are fractions of a panel, so it fits any [Ratio]. */
class TemplateBuilder(val ratio: Ratio, val panels: Int, val tone: Tone) {
    val items = ArrayList<Item>()
    val pw = PANEL_W
    val ph = ratio.panelH
    val canvasW = pw * panels
    private var next = 0
    private fun id() = "t${next++}"

    /** Position and width in panels, vertical in panel heights; x and y are the top-left. */
    fun frame(
        x: Float, y: Float, w: Float, h: Float,
        rot: Float = 0f, radius: Float = 0f, border: Float = 0f, chin: Float = 0f,
        shadow: Boolean = false,
    ) {
        items += Item.Photo(
            id(), Box((x + w / 2) * pw, (y + h / 2) * ph, w * pw, h * ph, rot),
            radius = radius, border = border, chin = chin, borderColor = tone.mat, shadow = shadow,
        )
    }

    /** A frame specified by its centre and a width in panels, keeping a true aspect on any ratio. */
    fun print(cx: Float, cy: Float, w: Float, aspect: Float, rot: Float = 0f, border: Float = 0f, chin: Float = 0f, shadow: Boolean = false, radius: Float = 0f) {
        val pxW = w * pw
        items += Item.Photo(
            id(), Box(cx * pw, cy * ph, pxW, pxW / aspect, rot),
            radius = radius, border = border, chin = chin, borderColor = tone.mat, shadow = shadow,
        )
    }

    fun text(
        text: String, cx: Float, cy: Float, w: Float, size: Float,
        font: TextFont = TextFont.GROTESK_BOLD, align: TextAlign = TextAlign.START,
        color: Int = tone.ink, tracking: Float = 0f, rot: Float = 0f,
    ) {
        val lines = text.count { it == '\n' } + 1
        items += Item.Text(
            id(), Box(cx * pw, cy * ph, w * pw, size * 1.2f * lines, rot),
            text = text, font = font, size = size, color = color, align = align, tracking = tracking,
        )
    }

    fun sticker(sticker: String, cx: Float, cy: Float, w: Float, aspect: Float, color: Int = tone.ink, rot: Float = 0f, opacity: Float = 1f) {
        val pxW = w * pw
        items += Item.Sticker(id(), Box(cx * pw, cy * ph, pxW, pxW / aspect, rot), sticker, color, opacity)
    }

    /** A band stretched by canvas fractions, for tape and film that must run edge to edge. */
    fun band(sticker: String, x: Float, y: Float, w: Float, h: Float, color: Int = tone.ink) {
        items += Item.Sticker(id(), Box((x + w / 2) * pw, (y + h / 2) * ph, w * pw, h * ph), sticker, color)
    }

    fun overlay(sticker: String, color: Int = 0xFFFFFFFF.toInt(), opacity: Float = 1f) {
        items += Item.Sticker(id(), Box(canvasW / 2, ph / 2, canvasW, ph), OVERLAY_PREFIX + sticker, color, opacity, locked = true)
    }
}

class Template(
    val id: String,
    val name: String,
    val group: String,
    val panels: Int,
    val tone: Tone,
    private val build: TemplateBuilder.() -> Unit,
) {
    fun project(id: String, name: String, ratio: Ratio): Project {
        val b = TemplateBuilder(ratio, panels, tone)
        b.build()
        return Project(id, name, ratio, panels, tone.ground, items = b.items)
    }

    /** How many frames it has; independent of the ratio. */
    val photoCount: Int by lazy {
        val b = TemplateBuilder(Ratio.PORTRAIT, panels, tone)
        b.build()
        b.items.count { it is Item.Photo }
    }
}

/**
 * The gallery. Each layout is written once, then multiplied across panel counts and grounds, and
 * every result works on all four canvas ratios.
 */
object Templates {
    val groups = listOf("Seamless", "Grids", "Editorial", "Scrapbook", "Film", "Minimal")

    /** One of every layout first, then the second variants, so a group opens with its range. */
    fun inGroup(group: String): List<Template> {
        val layouts = all.filter { it.group == group }.groupBy { it.name }.values
        val deepest = layouts.maxOfOrNull { it.size } ?: 0
        return (0 until deepest).flatMap { round -> layouts.mapNotNull { it.getOrNull(round) } }
    }

    private val darkLight = listOf(Tones.Black, Tones.White)
    private val all3 = listOf(Tones.Black, Tones.White, Tones.Paper)

    val all: List<Template> = buildList {
        fun layout(group: String, name: String, panels: List<Int>, tones: List<Tone>, block: TemplateBuilder.() -> Unit) {
            panels.forEach { n ->
                tones.forEach { t ->
                    val id = "${name.lowercase().replace(' ', '-')}-$n-${t.key}"
                    add(Template(id, name, group, n, t, block))
                }
            }
        }

        // --- seamless: photos that run across the swipe -----------------------------------

        layout("Seamless", "Full bleed", listOf(2, 3, 4, 5, 6), listOf(Tones.Black)) {
            frame(0f, 0f, panels.toFloat(), 1f)
        }
        layout("Seamless", "Horizon", listOf(2, 3, 4, 5), all3) {
            frame(0f, 0.16f, panels.toFloat(), 0.56f)
            text("Where the road ran out", 0.53f, 0.81f, 0.86f, 58f)
            text("A place, a date", 0.53f, 0.875f, 0.86f, 30f, TextFont.MONO, color = tone.dim)
        }
        layout("Seamless", "Stairs", listOf(3, 4, 5, 6), all3) {
            val count = panels + 1
            for (i in 0 until count) {
                val t = i / (count - 1f)
                frame(i * (panels - 0.9f) / (count - 1f) + 0.05f, 0.06f + t * 0.42f, 0.8f, 0.46f)
            }
        }
        layout("Seamless", "Across the seam", listOf(2, 3, 4, 5), all3) {
            for (seam in 1 until panels) frame(seam - 0.42f, 0.2f, 0.84f, 0.6f)
            frame(0.08f, 0.32f, 0.4f, 0.36f)
            frame(panels - 0.48f, 0.32f, 0.4f, 0.36f)
        }
        layout("Seamless", "Wave", listOf(2, 3, 4, 5), all3) {
            val count = panels * 2
            for (i in 0 until count) {
                val y = 0.27f + sin(i * PI.toFloat() / 2f) * 0.2f
                frame(i * 0.5f + 0.03f, y, 0.44f, 0.46f)
            }
        }
        layout("Seamless", "Tumble", listOf(3, 4, 5), listOf(Tones.Paper, Tones.Black, Tones.Dusk)) {
            val rnd = Random(panels * 17)
            for (i in 0 until panels * 2 - 1) {
                val cx = 0.52f + i * 0.5f
                val cy = 0.5f + (if (i % 2 == 0) -0.13f else 0.13f)
                print(cx, cy, 0.62f, 0.86f, rot = rnd.nextFloat() * 14f - 7f, border = 18f, shadow = true)
            }
        }
        layout("Seamless", "Hero and trail", listOf(2, 3, 4, 5), all3) {
            frame(0.06f, 0.1f, 1.3f, 0.8f)
            val trail = (panels - 1.46f)
            val count = (panels - 1) * 3
            val rows = 3
            val cols = (count / rows).coerceAtLeast(1)
            for (c in 0 until cols) for (r in 0 until rows) {
                val w = trail / cols - 0.03f
                frame(1.42f + c * (trail / cols), 0.1f + r * (0.8f / rows), w, 0.8f / rows - 0.02f)
            }
        }
        layout("Seamless", "Ribbons", listOf(2, 3, 4, 5), darkLight) {
            frame(0f, 0.04f, panels * 0.62f, 0.44f)
            frame(panels * 0.63f, 0.04f, panels * 0.37f, 0.44f)
            frame(0f, 0.52f, panels * 0.38f, 0.44f)
            frame(panels * 0.39f, 0.52f, panels * 0.61f, 0.44f)
        }
        layout("Seamless", "Overlap chain", listOf(3, 4, 5), all3) {
            for (i in 0 until panels * 2) {
                print(0.3f + i * 0.49f, if (i % 2 == 0) 0.42f else 0.58f, 0.62f, 0.92f, border = 16f)
            }
        }
        layout("Seamless", "Panorama and detail", listOf(3, 4, 5), all3) {
            frame(0f, 0f, panels.toFloat(), 0.62f)
            for (i in 0 until panels) frame(i + 0.06f, 0.66f, 0.88f, 0.3f)
        }

        // --- grids: far more photos than one post normally allows --------------------------

        fun grid(name: String, cols: Int, rows: Int, panelCounts: List<Int>) =
            layout("Grids", name, panelCounts, darkLight) {
                val gap = 0.012f
                val w = (1f - gap * (cols + 1)) / cols
                val h = (1f - gap * (rows + 1) * pw / ph) / rows
                val gapY = gap * pw / ph
                for (p in 0 until panels) for (c in 0 until cols) for (r in 0 until rows) {
                    frame(p + gap + c * (w + gap), gapY + r * (h + gapY), w, h)
                }
            }
        grid("Grid 2 by 2", 2, 2, listOf(2, 3, 5))
        grid("Grid 2 by 3", 2, 3, listOf(2, 3, 4))
        grid("Grid 3 by 3", 3, 3, listOf(1, 2, 3))
        grid("Grid 3 by 4", 3, 4, listOf(1, 2))
        grid("Grid 1 by 2", 1, 2, listOf(3, 5, 10))

        layout("Grids", "Brick", listOf(2, 3, 4, 5), darkLight) {
            val rows = 3
            val gapY = 0.012f * pw / ph
            val h = (1f - gapY * (rows + 1)) / rows
            for (r in 0 until rows) {
                val shift = if (r % 2 == 0) 0f else -0.5f
                var i = 0
                while (shift + i * 1f < panels) {
                    val x = shift + i
                    val left = x.coerceAtLeast(0f) + 0.006f
                    val right = (x + 1f).coerceAtMost(panels.toFloat()) - 0.006f
                    if (right - left > 0.1f) frame(left, gapY + r * (h + gapY), right - left, h)
                    i++
                }
            }
        }
        layout("Grids", "Masonry", listOf(2, 3, 4, 5), darkLight) {
            val cols = panels * 2
            val w = 0.488f
            for (c in 0 until cols) {
                val tall = if (c % 2 == 0) 0.62f else 0.36f
                val x = c * 0.5f + 0.006f
                frame(x, 0.008f, w, tall - 0.012f)
                frame(x, tall + 0.004f, w, 1f - tall - 0.012f)
            }
        }
        layout("Grids", "Mosaic", listOf(2, 3, 4), darkLight) {
            for (p in 0 until panels) {
                val flip = p % 2 == 1
                val big = if (flip) 0.34f else 0.006f
                frame(p + big, 0.006f, 0.654f, 0.66f)
                val side = if (flip) 0.006f else 0.668f
                frame(p + side, 0.006f, 0.326f, 0.327f)
                frame(p + side, 0.339f, 0.326f, 0.327f)
                for (i in 0 until 3) frame(p + 0.006f + i * 0.331f, 0.674f, 0.326f, 0.32f)
            }
        }
        layout("Grids", "Checker", listOf(2, 3, 4), listOf(Tones.Black, Tones.Paper, Tones.Signal)) {
            val cols = 2
            val rows = 3
            for (p in 0 until panels) for (c in 0 until cols) for (r in 0 until rows) {
                if ((p * cols + c + r) % 2 == 0) frame(p + c * 0.5f, r / 3f, 0.5f, 1f / 3f)
            }
        }

        // --- editorial: words and pictures -------------------------------------------------

        layout("Editorial", "Cover story", listOf(3, 4, 5), listOf(Tones.Black, Tones.Paper)) {
            frame(0f, 0f, 1f, 1f)
            overlay("fade_bottom", 0xFF000000.toInt(), 0.75f)
            text("THE LONG\nWAY HOME", 0.5f, 0.76f, 0.88f, 118f, color = 0xFFFFFFFF.toInt())
            sticker("label_swipe", 0.77f, 0.92f, 0.3f, 3f, 0xFFFFFFFF.toInt())
            for (i in 1 until panels) {
                frame(i + 0.08f, 0.08f, 0.84f, 0.68f)
                text("Chapter $i", i + 0.5f, 0.82f, 0.84f, 56f)
                text("A short line about this picture.", i + 0.5f, 0.885f, 0.84f, 32f, TextFont.MONO, color = tone.dim)
            }
        }
        layout("Editorial", "Issue", listOf(2, 3, 4), all3) {
            text("ISSUE\n01", 0.5f, 0.2f, 0.88f, 170f, TextFont.DOTO)
            sticker("rule", 0.5f, 0.38f, 0.88f, 60f)
            text("Notes from the season: places, people and what stayed with us.", 0.5f, 0.47f, 0.88f, 40f, TextFont.MONO, color = tone.dim)
            frame(0.06f, 0.58f, 0.88f, 0.36f)
            for (i in 1 until panels) {
                frame(i + 0.06f, 0.06f, 0.88f, 0.56f)
                frame(i + 0.06f, 0.64f, 0.43f, 0.3f)
                frame(i + 0.51f, 0.64f, 0.43f, 0.3f)
            }
        }
        layout("Editorial", "Pull quote", listOf(2, 3, 4), listOf(Tones.Black, Tones.Paper, Tones.Signal)) {
            text("“Write the line you want them to remember.”", 0.5f, 0.45f, 0.84f, 96f, TextFont.SERIF_ITALIC)
            text("NAME SURNAME", 0.5f, 0.74f, 0.84f, 30f, TextFont.MONO_BOLD, color = tone.dim, tracking = 0.14f)
            for (i in 1 until panels) frame(i.toFloat(), 0f, 1f, 1f)
        }
        layout("Editorial", "Numbered steps", listOf(3, 4, 5), all3) {
            for (i in 0 until panels) {
                text("%02d".format(i + 1), i + 0.5f, 0.12f, 0.84f, 150f, TextFont.DOTO)
                frame(i + 0.08f, 0.24f, 0.84f, 0.54f)
                text("Name this step", i + 0.5f, 0.84f, 0.84f, 50f)
                text("One line on what to do.", i + 0.5f, 0.9f, 0.84f, 30f, TextFont.MONO, color = tone.dim)
            }
        }
        layout("Editorial", "Caption run", listOf(2, 3, 4, 5), all3) {
            for (i in 0 until panels) {
                frame(i + 0.1f, 0.1f, 0.8f, 0.7f)
                text("Fig. ${i + 1}", i + 0.5f, 0.85f, 0.8f, 34f, TextFont.MONO_BOLD)
            }
        }
        layout("Editorial", "Headline strip", listOf(3, 4, 5), darkLight) {
            text("SAY IT ACROSS EVERY SWIPE", panels / 2f, 0.17f, panels - 0.2f, 170f, TextFont.GROTESK_BOLD)
            frame(0f, 0.34f, panels.toFloat(), 0.66f)
        }

        // --- scrapbook: prints, tape, a bit of mess ----------------------------------------

        layout("Scrapbook", "Instant stack", listOf(2, 3, 4, 5), listOf(Tones.Paper, Tones.Black, Tones.Dusk)) {
            for (i in 0 until panels) {
                print(i + 0.32f, 0.36f, 0.58f, 0.82f, rot = -5f, border = 24f, chin = 92f, shadow = true)
                print(i + 0.7f, 0.64f, 0.58f, 0.82f, rot = 4f, border = 24f, chin = 92f, shadow = true)
                sticker("tape", i + 0.32f, 0.36f - 0.58f * pw / 0.82f / ph / 2f, 0.24f, 3.6f, 0xFFD9CDB4.toInt(), -7f, 0.9f)
            }
        }
        layout("Scrapbook", "Taped row", listOf(3, 4, 5), listOf(Tones.Paper, Tones.White)) {
            for (i in 0 until panels * 2 - 1) {
                val cx = 0.5f + i * 0.5f
                val cy = if (i % 2 == 0) 0.38f else 0.62f
                print(cx, cy, 0.46f, 0.8f, rot = if (i % 2 == 0) -3f else 3f, border = 14f, shadow = true)
                sticker(if (i % 2 == 0) "tape_stripes" else "tape_dots", cx, cy - 0.46f * pw / 0.8f / ph / 2f, 0.2f, 3.6f, 0xFFC9B79C.toInt(), if (i % 2 == 0) 5f else -6f)
            }
        }
        layout("Scrapbook", "Scatter", listOf(2, 3, 4, 5), listOf(Tones.Paper, Tones.Black, Tones.Dusk)) {
            val rnd = Random(panels * 41)
            for (i in 0 until panels * 3) {
                val cx = 0.25f + (panels - 0.5f) * (i + 0.5f) / (panels * 3f)
                val cy = 0.22f + rnd.nextFloat() * 0.56f
                print(cx, cy, 0.5f, if (i % 2 == 0) 0.8f else 1.25f, rot = rnd.nextFloat() * 24f - 12f, border = 16f, shadow = true)
            }
            sticker("spark", 0.2f, 0.14f, 0.14f, 1f, tone.ink, 8f)
            sticker("arrow_curve", panels - 0.2f, 0.88f, 0.24f, 1.5f, tone.ink, -8f)
        }
        layout("Scrapbook", "Torn notes", listOf(2, 3, 4), listOf(Tones.Paper, Tones.Black)) {
            for (i in 0 until panels) {
                frame(i + 0.1f, 0.08f, 0.8f, 0.62f, shadow = true)
                sticker("paper_torn", i + 0.5f, 0.74f, 0.74f, 3f, tone.mat, if (i % 2 == 0) -2f else 2f)
                text("write something", i + 0.5f, 0.74f, 0.6f, 44f, TextFont.SERIF_ITALIC, TextAlign.CENTER, color = 0xFF1C1A16.toInt())
            }
        }
        layout("Scrapbook", "Postcards", listOf(2, 3, 4), listOf(Tones.Paper, Tones.White)) {
            for (i in 0 until panels) {
                print(i + 0.5f, 0.3f, 0.82f, 1.4f, rot = if (i % 2 == 0) -2f else 2f, border = 18f, shadow = true)
                print(i + 0.5f, 0.7f, 0.82f, 1.4f, rot = if (i % 2 == 0) 2f else -2f, border = 18f, shadow = true)
            }
        }

        // --- film: strips and contact sheets -----------------------------------------------

        layout("Film", "Film run", listOf(2, 3, 4, 5), listOf(Tones.Black, Tones.Paper, Tones.White)) {
            val top = 0.3f
            val bandH = 0.4f
            band("film_strip", 0f, top, panels.toFloat(), bandH, 0xFF0D0D0D.toInt())
            val count = panels * 2
            for (i in 0 until count) {
                frame(i * 0.5f + 0.012f, top + bandH * 0.18f, 0.476f, bandH * 0.64f)
            }
            text("ROLL 01", 0.5f, 0.82f, 0.86f, 34f, TextFont.MONO_BOLD, color = tone.dim, tracking = 0.14f)
        }
        layout("Film", "Contact sheet", listOf(1, 2, 3, 4), listOf(Tones.Black, Tones.White)) {
            val rows = 4
            val rowH = 1f / rows
            for (r in 0 until rows) {
                band("film_strip", 0f, r * rowH + 0.008f, panels.toFloat(), rowH - 0.016f, 0xFF0D0D0D.toInt())
                val count = panels * 3
                for (i in 0 until count) {
                    frame(i / 3f + 0.008f, r * rowH + rowH * 0.2f, 1f / 3f - 0.016f, rowH * 0.6f)
                }
            }
        }
        layout("Film", "Viewfinder", listOf(2, 3, 4, 5), listOf(Tones.Black)) {
            frame(0f, 0f, panels.toFloat(), 1f)
            for (i in 0 until panels) {
                items += Item.Sticker("vf$i", Box((i + 0.5f) * pw, ph / 2, pw, ph), "viewfinder", 0xFFFFFFFF.toInt())
            }
            overlay("grain", 0xFFFFFFFF.toInt(), 0.5f)
        }
        layout("Film", "Slides", listOf(2, 3, 4), listOf(Tones.Black, Tones.Paper)) {
            for (i in 0 until panels) {
                val m = 0.42f
                frame(i + 0.1f, 0.1f, m, m * pw / ph)
                frame(i + 0.48f, 0.5f, m, m * pw / ph)
                sticker("slide_mount", i + 0.1f + m / 2, 0.1f + m * pw / ph / 2, m * 1.32f, 1f, 0xFFECE7DA.toInt())
                sticker("slide_mount", i + 0.48f + m / 2, 0.5f + m * pw / ph / 2, m * 1.32f, 1f, 0xFFECE7DA.toInt())
            }
        }

        // --- minimal: room to breathe ------------------------------------------------------

        layout("Minimal", "Gallery wall", listOf(2, 3, 4, 5, 6), all3) {
            for (i in 0 until panels) frame(i + 0.14f, 0.16f, 0.72f, 0.68f, shadow = tone !== Tones.Black)
        }
        layout("Minimal", "Passe-partout", listOf(2, 3, 4, 5), listOf(Tones.Paper, Tones.Black)) {
            for (i in 0 until panels) frame(i + 0.1f, 0.1f, 0.8f, 0.8f, border = 56f, shadow = true)
        }
        layout("Minimal", "Small centre", listOf(2, 3, 4, 5), all3) {
            for (i in 0 until panels) {
                frame(i + 0.3f, 0.34f, 0.4f, 0.32f)
                text("%02d".format(i + 1), i + 0.5f, 0.72f, 0.4f, 28f, TextFont.MONO, TextAlign.CENTER, tone.dim)
            }
        }
        layout("Minimal", "Diptych", listOf(2, 3, 4, 5), all3) {
            for (i in 0 until panels) {
                frame(i + 0.08f, 0.2f, 0.4f, 0.6f)
                frame(i + 0.52f, 0.2f, 0.4f, 0.6f)
            }
        }
        layout("Minimal", "Portholes", listOf(2, 3, 4, 5), all3) {
            for (i in 0 until panels * 2 - 1) {
                print(0.5f + i * 0.5f, if (i % 2 == 0) 0.33f else 0.67f, 0.46f, 1f, radius = 9999f)
            }
        }
        layout("Minimal", "Pills", listOf(2, 3, 4, 5), all3) {
            for (i in 0 until panels * 3) {
                val w = 0.27f
                frame(i / 3f + (1f / 3f - w) / 2, if (i % 2 == 0) 0.12f else 0.3f, w, 0.58f, radius = 9999f)
            }
        }
        layout("Minimal", "Arches", listOf(2, 3, 4), listOf(Tones.Paper, Tones.Dusk, Tones.White)) {
            for (i in 0 until panels * 2) {
                val w = 0.42f
                frame(i * 0.5f + 0.04f, 0.2f, w, 0.6f, radius = w * pw / 2)
            }
        }
    }
}

/** Default size for a newly placed photo: most of a panel, without overflowing it. */
fun fitIntoPanel(aspect: Float, ratio: Ratio, share: Float = 0.8f): Pair<Float, Float> {
    val maxW = PANEL_W * share
    val maxH = ratio.panelH * share
    val w = min(maxW, maxH * aspect)
    return w to w / aspect
}
