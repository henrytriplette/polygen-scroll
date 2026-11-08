package it.triplette.polygenscroll

import it.triplette.polygenscroll.model.Box
import it.triplette.polygenscroll.model.Item
import it.triplette.polygenscroll.model.MAX_PANELS
import it.triplette.polygenscroll.model.OVERLAY_PREFIX
import it.triplette.polygenscroll.model.PANEL_W
import it.triplette.polygenscroll.model.Project
import it.triplette.polygenscroll.model.Ratio
import it.triplette.polygenscroll.model.deletePanel
import it.triplette.polygenscroll.model.duplicatePanel
import it.triplette.polygenscroll.model.insertPanel
import it.triplette.polygenscroll.model.movePanel
import it.triplette.polygenscroll.render.Emoji
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelsTest {
    private val h = Ratio.PORTRAIT.panelH

    /** One small sticker in the middle of each panel, named by its panel. */
    private fun marked(panels: Int) = Project(
        "p", "Test", Ratio.PORTRAIT, panels,
        items = (0 until panels).map { Item.Sticker("m$it", Box((it + 0.5f) * PANEL_W, h / 2, 100f, 100f), "star") },
    )

    /** Which marker sits in each panel, left to right. */
    private fun Project.order(): List<String> = items
        .filter { it.id.startsWith("m") }
        .sortedBy { it.box.cx }
        .map { it.id.substringBefore('_') }

    private fun Project.cx(id: String) = item(id)!!.box.cx

    @Test
    fun insertingOpensABlankPanelAndShiftsWhatFollows() {
        val next = marked(3).insertPanel(1)
        assertEquals(4, next.panels)
        assertEquals(0.5f * PANEL_W, next.cx("m0"), 0.01f)
        assertEquals(2.5f * PANEL_W, next.cx("m1"), 0.01f)
        assertEquals(3.5f * PANEL_W, next.cx("m2"), 0.01f)
        assertTrue(next.items.none { it.box.cx in PANEL_W..2 * PANEL_W })
    }

    @Test
    fun insertingAtEitherEnd() {
        assertEquals(1.5f * PANEL_W, marked(2).insertPanel(0).cx("m0"), 0.01f)
        assertEquals(0.5f * PANEL_W, marked(2).insertPanel(2).cx("m0"), 0.01f)
    }

    @Test
    fun insertingStopsAtTheLimit() {
        val full = marked(MAX_PANELS)
        assertSame(full, full.insertPanel(3))
        assertSame(full, full.duplicatePanel(3) { "x" })
    }

    @Test
    fun deletingRemovesWhatIsInsideAndClosesTheGap() {
        val next = marked(4).deletePanel(1)
        assertEquals(3, next.panels)
        assertNull(next.item("m1"))
        assertEquals(listOf("m0", "m2", "m3"), next.order())
        assertEquals(1.5f * PANEL_W, next.cx("m2"), 0.01f)
    }

    @Test
    fun deletingKeepsAWidePhotoThatReachesOutside() {
        // A panorama over all three panels survives losing the middle one, still centred.
        val wide = Item.Photo("wide", Box(1.5f * PANEL_W, h / 2, 3 * PANEL_W, h), file = "p.jpg", pw = 3000, ph = 1000)
        val next = Project("p", "Test", Ratio.PORTRAIT, 3, items = listOf(wide)).deletePanel(1)
        assertEquals(PANEL_W, next.cx("wide"), 0.01f)
    }

    @Test
    fun theLastPanelCannotBeDeleted() {
        val one = marked(1)
        assertSame(one, one.deletePanel(0))
    }

    @Test
    fun movingCarriesItemsAndShufflesTheRest() {
        assertEquals(listOf("m1", "m2", "m0", "m3"), marked(4).movePanel(0, 2).order())
        assertEquals(listOf("m0", "m3", "m1", "m2"), marked(4).movePanel(3, 1).order())
        assertEquals(listOf("m1", "m0", "m2"), marked(3).movePanel(1, 0).order())
    }

    @Test
    fun duplicatingCopiesThePanelRightAfterIt() {
        var n = 0
        val next = marked(3).duplicatePanel(1) { "m1_copy${n++}" }
        assertEquals(4, next.panels)
        assertEquals(listOf("m0", "m1", "m1", "m2"), next.order())
        assertEquals(2.5f * PANEL_W, next.cx("m1_copy0"), 0.01f)
    }

    @Test
    fun overlaysKeepCoveringTheCanvas() {
        val overlay = Item.Sticker("o", Box(1.5f * PANEL_W, h / 2, 3 * PANEL_W, h), OVERLAY_PREFIX + "grain", locked = true)
        val base = marked(3).copy(items = marked(3).items + overlay)
        for (p in listOf(base.insertPanel(1), base.deletePanel(0), base.movePanel(0, 2), base.duplicatePanel(2) { "d" })) {
            val o = p.item("o")!!.box
            assertEquals(p.width / 2, o.cx, 0.01f)
            assertEquals(p.width, o.w, 0.01f)
        }
    }

    @Test
    fun clipsCountAsProjectFiles() {
        val p = Project("p", "T", items = listOf(Item.Photo("a", Box(1f, 1f, 1f, 1f), file = "a.jpg", video = "a.mp4", videoMs = 1000)))
        assertEquals(setOf("a.jpg", "a.mp4"), p.photoFiles)
        assertTrue(p.hasVideo)
    }

    @Test
    fun emojiHaveUniqueIdsAndEveryGroupHasSome() {
        assertEquals(Emoji.all.size, Emoji.all.map { it.id }.toSet().size)
        Emoji.groups.forEach { g -> assertTrue("$g is empty", Emoji.all.count { it.group == g } >= 30) }
        Emoji.all.forEach { assertSame(it, Emoji.get(it.id)) }
    }
}
