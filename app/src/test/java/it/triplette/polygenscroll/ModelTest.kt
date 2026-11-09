package it.triplette.polygenscroll

import it.triplette.polygenscroll.model.Bounds
import it.triplette.polygenscroll.model.Box
import it.triplette.polygenscroll.model.FrameShape
import it.triplette.polygenscroll.model.Ground
import it.triplette.polygenscroll.model.Item
import it.triplette.polygenscroll.model.Look
import it.triplette.polygenscroll.model.MAX_PANELS
import it.triplette.polygenscroll.model.PANEL_W
import it.triplette.polygenscroll.model.Project
import it.triplette.polygenscroll.model.ProjectJson
import it.triplette.polygenscroll.model.Ratio
import it.triplette.polygenscroll.model.Templates
import it.triplette.polygenscroll.model.TextAlign
import it.triplette.polygenscroll.model.TextFont
import it.triplette.polygenscroll.model.coverRect
import it.triplette.polygenscroll.model.cropped
import it.triplette.polygenscroll.model.flowPhotos
import it.triplette.polygenscroll.model.panoramaPanels
import it.triplette.polygenscroll.model.snapAngle
import it.triplette.polygenscroll.model.snapBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelTest {
    private val blank = Project("p", "Test", Ratio.PORTRAIT, panels = 3)

    @Test
    fun jsonRoundTripKeepsEveryField() {
        val project = blank.copy(
            ground = Ground(0xFF112233.toInt(), 0xFF445566.toInt(), 45f),
            updatedAt = 1234L,
            look = Look.PRESETS.first { it.tone != 0 }.copy(exposure = 0.25f, grain = 0.3f, leak = 0.4f),
            items = listOf(
                Item.Photo(
                    "a", Box(10f, 20f, 300f, 400f, 12f), file = "x.jpg", pw = 800, ph = 600,
                    zoom = 1.5f, panX = 0.25f, panY = -0.5f, radius = 8f, border = 4f, chin = 20f,
                    borderColor = 0xFFABCDEF.toInt(), shadow = true, opacity = 0.5f, locked = true, hidden = true,
                ),
                Item.Photo("empty", Box(1f, 2f, 3f, 4f)),
                Item.Photo(
                    "clip", Box(1f, 2f, 3f, 4f), file = "c.jpg", pw = 1080, ph = 1920, video = "c.mp4", videoMs = 15_500,
                    trimStart = 1_200, trimEnd = 9_000, shape = FrameShape.ARCH,
                ),
                Item.Photo("cut", Box(1f, 2f, 3f, 4f), file = "s.png", pw = 400, ph = 900, cutout = true, border = 6f, shadow = true),
                Item.Photo("stamp", Box(1f, 2f, 3f, 4f), shape = FrameShape.STAMP),
                Item.Text(
                    "b", Box(1f, 2f, 3f, 4f), "Hello\nthere", TextFont.DOTO, 72f, 0xFF00FF00.toInt(),
                    TextAlign.END, 0.1f, 0xFF000000.toInt(),
                ),
                Item.Sticker("c", Box(5f, 6f, 7f, 8f), "spark", 0xFFFF0000.toInt()),
            ),
        )
        assertEquals(project, ProjectJson.decode(ProjectJson.encode(project)))
    }

    @Test
    fun unknownEnumsFallBackInsteadOfFailing() {
        val json = ProjectJson.encode(blank).replace("\"PORTRAIT\"", "\"FUTURE_RATIO\"")
        assertEquals(Ratio.PORTRAIT, ProjectJson.decode(json).ratio)
    }

    @Test
    fun aMovingBoxSnapsToTheSeam() {
        val box = Box(PANEL_W + 5f, 400f, 300f, 300f)
        val snap = snapBox(box, blank, null, threshold = 10f)
        assertEquals(PANEL_W, snap.cx, 0.01f)
        assertTrue(PANEL_W in snap.xs)
    }

    @Test
    fun snappingLeavesFarAwayBoxesAlone() {
        val box = Box(PANEL_W * 0.27f, blank.height * 0.31f, 100f, 100f)
        val snap = snapBox(box, blank, null, threshold = 2f)
        assertEquals(box.cx, snap.cx, 0.01f)
        assertEquals(box.cy, snap.cy, 0.01f)
        assertTrue(snap.xs.isEmpty() && snap.ys.isEmpty())
    }

    @Test
    fun anItemDoesNotSnapToItself() {
        val own = Item.Sticker("me", Box(333f, 444f, 100f, 100f), "star")
        val project = blank.copy(items = listOf(own))
        val snap = snapBox(own.box.copy(cx = 335f, cy = 446f), project, "me", threshold = 5f)
        assertEquals(335f, snap.cx, 0.01f)
        assertEquals(446f, snap.cy, 0.01f)
    }

    @Test
    fun anglesSnapOnlyNearTheEighths() {
        assertEquals(45f, snapAngle(46.5f), 0.01f)
        assertEquals(20f, snapAngle(20f), 0.01f)
    }

    @Test
    fun rotatedBoxesHitTestInTheirOwnAxes() {
        val box = Box(0f, 0f, 200f, 20f, 90f)
        assertTrue(box.contains(0f, 90f))
        assertFalse(box.contains(90f, 0f))
    }

    @Test
    fun overlapIgnoresBoundsThatOnlyTouch() {
        val panel = Bounds(1080f, 0f, 2160f, 1350f)
        assertTrue(Box(1080f, 600f, 100f, 100f).bounds().overlaps(panel))
        assertFalse(Box(1030f, 600f, 100f, 100f).bounds().overlaps(panel))
        assertFalse(Box(1500f, 2000f, 100f, 100f).bounds().overlaps(panel))
    }

    @Test
    fun aRotatedBoxReachesPanelsItsCentreIsNotOn() {
        val panel = Bounds(1080f, 0f, 2160f, 1350f)
        val lying = Box(900f, 600f, 600f, 40f)
        assertTrue(lying.bounds().overlaps(panel))
        assertFalse(lying.copy(rot = 90f).bounds().overlaps(panel))
    }

    @Test
    fun coverAlwaysFillsTheFrame() {
        val frame = Item.Photo("f", Box(0f, 0f, 400f, 400f), file = "x", pw = 1000, ph = 500)
        for (pan in listOf(-1f, 0f, 1f)) {
            val r = frame.copy(panX = pan).coverRect()
            assertTrue(r.left <= -199.9f && r.right >= 199.9f)
            assertTrue(r.top <= -199.9f && r.bottom >= 199.9f)
        }
    }

    @Test
    fun cropStaysInsideThePhoto() {
        val frame = Item.Photo("f", Box(0f, 0f, 400f, 400f), file = "x", pw = 1000, ph = 500)
        val dragged = frame.cropped(99999f, 99999f, 1f)
        assertEquals(1f, dragged.panX, 0.001f)
        assertEquals(0f, dragged.panY, 0.001f)
        assertEquals(1f, frame.cropped(0f, 0f, 0.1f).zoom, 0.001f)
    }

    @Test
    fun scalingCarriesTextSizeAndFrameDetails() {
        val text = Item.Text("t", Box(0f, 0f, 100f, 50f), "x", size = 40f).scaled(2f) as Item.Text
        assertEquals(80f, text.size, 0.01f)
        assertEquals(200f, text.box.w, 0.01f)
        val photo = Item.Photo("p", Box(0f, 0f, 100f, 100f), radius = 10f, border = 4f, chin = 6f).scaled(2f) as Item.Photo
        assertEquals(20f, photo.radius, 0.01f)
        assertEquals(8f, photo.border, 0.01f)
        assertEquals(12f, photo.chin, 0.01f)
    }

    @Test
    fun changingRatioKeepsOverlaysCoveringTheCanvas() {
        val overlay = Item.Sticker("o", Box(1620f, 675f, 3240f, 1350f), "overlay_grain")
        val next = blank.copy(items = listOf(overlay)).withRatio(Ratio.SQUARE).withPanels(5)
        val box = next.items.single().box
        assertEquals(next.width, box.w, 0.01f)
        assertEquals(next.height, box.h, 0.01f)
    }

    @Test
    fun everyPhotoInADumpGetsAFrameInBounds() {
        val rng = java.util.Random(4)
        for (count in listOf(1, 2, 3, 7, 12, 25, 40)) {
            for (ratio in Ratio.entries) {
                val aspects = List(count) { 0.5f + rng.nextFloat() * 1.5f }
                val flow = flowPhotos(aspects, ratio)
                assertEquals(count, flow.frames.size)
                assertEquals((0 until count).toList(), flow.frames.map { it.index }.sorted())
                assertTrue(flow.panels in 1..MAX_PANELS)
                flow.frames.forEach {
                    assertTrue("$count $ratio $it", it.x >= 0f && it.x + it.w <= flow.panels * PANEL_W + 0.5f)
                    assertTrue("$count $ratio $it", it.y >= 0f && it.y + it.h <= ratio.panelH + 0.5f)
                }
            }
        }
    }

    @Test
    fun widerPanoramasGetMorePanels() {
        assertEquals(2, panoramaPanels(1f, Ratio.PORTRAIT))
        assertEquals(4, panoramaPanels(3.2f, Ratio.PORTRAIT))
        assertEquals(MAX_PANELS, panoramaPanels(100f, Ratio.SQUARE))
    }

    @Test
    fun templateIdsAreUnique() {
        val ids = Templates.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun everyTemplateBuildsOnEveryRatioAndStaysOnCanvas() {
        for (template in Templates.all) for (ratio in Ratio.entries) {
            val project = template.project("id", template.name, ratio)
            assertTrue(template.id, template.panels in 1..MAX_PANELS)
            assertTrue("${template.id} has no frames", project.items.any { it is Item.Photo })
            val ids = project.items.map { it.id }
            assertEquals("${template.id} repeats an id", ids.size, ids.toSet().size)
            project.items.forEach { item ->
                val b = item.box
                assertTrue("${template.id} $ratio centre x ${b.cx}", b.cx >= -1f && b.cx <= project.width + 1f)
                assertTrue("${template.id} $ratio centre y ${b.cy}", b.cy >= -1f && b.cy <= project.height + 1f)
                assertTrue("${template.id} $ratio size", b.w > 0f && b.h > 0f)
            }
        }
    }
}
