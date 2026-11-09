package it.triplette.polygenscroll

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.platform.app.InstrumentationRegistry
import it.triplette.polygenscroll.model.Box
import it.triplette.polygenscroll.model.FrameShape
import it.triplette.polygenscroll.model.Item
import it.triplette.polygenscroll.model.Look
import it.triplette.polygenscroll.model.PANEL_W
import it.triplette.polygenscroll.model.Project
import it.triplette.polygenscroll.model.Ratio
import it.triplette.polygenscroll.render.Fonts
import it.triplette.polygenscroll.render.PhotoSource
import it.triplette.polygenscroll.render.RenderMode
import it.triplette.polygenscroll.render.SceneRenderer
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.abs

/** Shapes, looks, cut-outs and playing clips, read back pixel by pixel from the real renderer. */
class RenderTest {
    private val h = Ratio.PORTRAIT.panelH

    @Before
    fun setUp() = Fonts.init(InstrumentationRegistry.getInstrumentation().targetContext)

    private fun flat(color: Int, w: Int = 200, h: Int = 250) =
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    private fun render(project: Project, source: PhotoSource, mode: RenderMode = RenderMode.EXPORT): Bitmap {
        val out = Bitmap.createBitmap(PANEL_W.toInt(), h.toInt(), Bitmap.Config.ARGB_8888)
        SceneRenderer().draw(Canvas(out), project, source, mode)
        return out
    }

    private fun full(photo: Item.Photo.() -> Item.Photo = { this }) =
        Item.Photo("p", Box(PANEL_W / 2, h / 2, PANEL_W, h), file = "f", pw = 200, ph = 250).photo()

    private fun project(vararg items: Item, look: Look = Look.NONE) =
        Project("r", "R", Ratio.PORTRAIT, 1, look = look, items = items.toList())

    private fun Bitmap.at(x: Int, y: Int) = getPixel(x, y)
    private fun close(a: Int, b: Int, tol: Int = 12) =
        abs(Color.red(a) - Color.red(b)) <= tol && abs(Color.green(a) - Color.green(b)) <= tol && abs(Color.blue(a) - Color.blue(b)) <= tol

    @Test
    fun anOvalLeavesTheCornersToTheGround() {
        val red = flat(Color.RED)
        val out = render(project(full { copy(shape = FrameShape.OVAL) }), { _, _, _ -> red })
        assertTrue(close(Color.BLACK, out.at(15, 15)))
        assertTrue(close(Color.RED, out.at(540, 675)))
        assertTrue("the oval reaches the side", close(Color.RED, out.at(8, 675)))
    }

    @Test
    fun everyShapeCoversTheMiddleAndStaysInItsBox() {
        val red = flat(Color.RED)
        FrameShape.entries.forEach { shape ->
            val small = Item.Photo("p", Box(540f, 675f, 400f, 400f), file = "f", pw = 200, ph = 250, shape = shape)
            val out = render(project(small), { _, _, _ -> red })
            assertTrue(shape.name, close(Color.RED, out.at(540, 700)))
            assertTrue(shape.name, close(Color.BLACK, out.at(540, 440)))
            assertTrue(shape.name, close(Color.BLACK, out.at(300, 675)))
        }
    }

    @Test
    fun aStampIsBittenAtTheEdgesButAMattedOneKeepsASquarePhoto() {
        val red = flat(Color.RED)
        val stamp = render(project(full { copy(shape = FrameShape.STAMP) }), { _, _, _ -> red })
        assertTrue("perforation at the corner", close(Color.BLACK, stamp.at(3, 3)))
        assertTrue(close(Color.RED, stamp.at(540, 675)))
        val matted = render(project(full { copy(shape = FrameShape.STAMP, border = 60f, borderColor = Color.WHITE) }), { _, _, _ -> red })
        assertTrue("mat", close(Color.WHITE, matted.at(540, 45)))
        assertTrue("square photo corner inside the mat", close(Color.RED, matted.at(64, 64)))
    }

    @Test
    fun aMonoLookTakesTheColourOutAndAVignetteDarkensTheCorners() {
        val red = flat(Color.rgb(200, 40, 40))
        val mono = render(project(full(), look = Look(saturation = -1f)), { _, _, _ -> red })
        val p = mono.at(540, 675)
        assertTrue("grey: $p", abs(Color.red(p) - Color.green(p)) < 4 && abs(Color.green(p) - Color.blue(p)) < 4)

        val white = flat(Color.WHITE)
        val vignetted = render(project(full(), look = Look(vignette = 1f)), { _, _, _ -> white })
        assertTrue(Color.red(vignetted.at(540, 675)) > 245)
        assertTrue("corner ${Color.red(vignetted.at(12, 12))}", Color.red(vignetted.at(12, 12)) < 150)
    }

    private fun Bitmap.lumaStats(x0: Int, y0: Int, x1: Int, y1: Int): Pair<Double, Double> {
        val v = ArrayList<Double>()
        for (y in y0 until y1 step 3) for (x in x0 until x1 step 3) {
            val p = getPixel(x, y)
            v += 0.2126 * Color.red(p) + 0.7152 * Color.green(p) + 0.0722 * Color.blue(p)
        }
        val mean = v.average()
        return mean to kotlin.math.sqrt(v.sumOf { (it - mean) * (it - mean) } / v.size)
    }

    @Test
    fun grainScattersThePixelsButKeepsTheirAverageAndTheShape() {
        val grey = flat(Color.rgb(128, 128, 128))
        val out = render(project(full { copy(shape = FrameShape.OVAL) }, look = Look(grain = 1f)), { _, _, _ -> grey })
        val (mean, sd) = out.lumaStats(340, 475, 740, 875)
        assertTrue("mean $mean", abs(mean - 128) < 8)
        assertTrue("spread $sd", sd > 10)
        // Grain is part of the print, so it never spills onto the ground outside the oval.
        assertTrue(out.at(12, 12) == Color.BLACK)
        // Without grain the same frame is flat.
        val plain = render(project(full()), { _, _, _ -> grey })
        assertTrue(plain.lumaStats(340, 475, 740, 875).second < 1)
    }

    @Test
    fun aLightLeakWarmsOneEdgeMoreThanTheMiddle() {
        fun warmth(p: Int) = Color.red(p) - Color.blue(p)
        // On a dark photo and on a pale one alike, where screen blending had no room left.
        for (v in listOf(60, 110, 215)) {
            val grey = flat(Color.rgb(v, v, v))
            val out = render(project(full(), look = Look(leak = 1f)), { _, _, _ -> grey })
            val edges = listOf(out.at(20, 675), out.at(1059, 675), out.at(540, 20), out.at(540, 1329)).map(::warmth)
            val hottest = edges.max()
            assertTrue("grey $v, edges $edges", hottest > 40)
            assertTrue("grey $v, middle ${warmth(out.at(540, 675))} vs $hottest", warmth(out.at(540, 675)) < hottest / 2)
        }
    }

    @Test
    fun aCutOutsGrainStaysOnTheSubject() {
        val subject = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        Canvas(subject).drawCircle(100f, 100f, 60f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(128, 128, 128) })
        val cut = Item.Photo("c", Box(540f, 675f, 600f, 600f), file = "c", pw = 200, ph = 200, cutout = true)
        val out = render(project(cut, look = Look(grain = 1f)), { _, _, _ -> subject })
        assertTrue("grain on the subject", out.lumaStats(460, 595, 620, 755).second > 10)
        // Between the disc and the box edge, only the ground.
        for (x in listOf(540 + 200, 540 + 260, 540 - 240)) assertTrue("x=$x", out.at(x, 675) == Color.BLACK)
        assertTrue(out.at(540 - 280, 675 - 280) == Color.BLACK)
    }

    @Test
    fun aCutOutsOutlineFollowsTheSubject() {
        // A red disc on transparency, as the segmenter hands back.
        val subject = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        Canvas(subject).drawCircle(100f, 100f, 60f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.RED })
        val cut = Item.Photo(
            "c", Box(540f, 675f, 600f, 600f), file = "c", pw = 200, ph = 200,
            cutout = true, border = 24f, borderColor = Color.WHITE,
        )
        val out = render(project(cut), { _, _, _ -> subject })
        assertTrue("subject", close(Color.RED, out.at(540, 675)))
        // The disc is 360 across on the canvas: 180 from the centre, then the outline.
        assertTrue("outline", close(Color.WHITE, out.at(540 + 180 + 10, 675)))
        assertTrue("nothing beyond", close(Color.BLACK, out.at(540 + 180 + 60, 675)))
        assertTrue("the box corner stays empty", close(Color.BLACK, out.at(540 - 290, 675 - 290)))
    }

    @Test
    fun aPlayingClipDrawsItsCurrentFrameInPlaceOfItsStill() {
        val still = flat(Color.BLUE)
        val playing = flat(Color.GREEN)
        val clip = full { copy(video = "v.mp4", videoMs = 1000) }
        val source = object : PhotoSource {
            override fun get(file: String, needW: Int, needH: Int) = still
            override fun clip(item: Item.Photo, needW: Int, needH: Int) = playing
        }
        val out = render(project(clip), source, RenderMode.EDIT)
        assertTrue(close(Color.GREEN, out.at(540, 675)))
        // Not playing: the still, with its play mark in the corner.
        val idle = render(project(clip), { _, _, _ -> still }, RenderMode.EDIT)
        assertTrue(close(Color.BLUE, idle.at(540, 675)))
    }
}
