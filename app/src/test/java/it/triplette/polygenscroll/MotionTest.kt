package it.triplette.polygenscroll

import it.triplette.polygenscroll.model.Box
import it.triplette.polygenscroll.model.DEFAULT_MOTION_MS
import it.triplette.polygenscroll.model.Item
import it.triplette.polygenscroll.model.MAX_VIDEO_MS
import it.triplette.polygenscroll.model.MOTION_ZOOM
import it.triplette.polygenscroll.model.Motion
import it.triplette.polygenscroll.model.PANEL_W
import it.triplette.polygenscroll.model.Project
import it.triplette.polygenscroll.model.ProjectJson
import it.triplette.polygenscroll.model.Ratio
import it.triplette.polygenscroll.model.Soundtrack
import it.triplette.polygenscroll.model.atMotion
import it.triplette.polygenscroll.model.hasMotion
import it.triplette.polygenscroll.model.motionAt
import it.triplette.polygenscroll.model.plan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionTest {
    private val h = Ratio.PORTRAIT.panelH

    private fun photo(id: String, panel: Int, motion: Motion = Motion.NONE) =
        Item.Photo(id, Box((panel + 0.5f) * PANEL_W, h / 2, PANEL_W * 0.8f, h * 0.8f), file = "$id.jpg", pw = 400, ph = 500, motion = motion)

    private fun clip(id: String, panel: Int, ms: Int) =
        photo(id, panel).copy(video = "$id.mp4", videoMs = ms)

    private fun project(panels: Int, vararg items: Item, music: Soundtrack? = null) =
        Project("m", "M", Ratio.PORTRAIT, panels, items = items.toList(), soundtrack = music)

    @Test
    fun aZoomStartsAndEndsWhereItSaysAndEasesBetween() {
        val p = photo("a", 0, Motion.ZOOM_IN).copy(zoom = 1.5f)
        assertEquals(1.5f, p.atMotion(0f).zoom, 1e-4f)
        assertEquals(1.5f * (1 + MOTION_ZOOM), p.atMotion(1f).zoom, 1e-4f)
        // Eased: a quarter of the way through has covered less than a quarter of the zoom.
        assertTrue(p.atMotion(0.25f).zoom - 1.5f < 1.5f * MOTION_ZOOM * 0.25f)
        val out = photo("b", 0, Motion.ZOOM_OUT)
        assertEquals(1 + MOTION_ZOOM, out.atMotion(0f).zoom, 1e-4f)
        assertEquals(1f, out.atMotion(1f).zoom, 1e-4f)
    }

    @Test
    fun slidesSweepTheCropAndZoomInEnoughToTravel() {
        val left = photo("a", 0, Motion.LEFT).atMotion(0f)
        assertEquals(1f, left.panX, 1e-4f)
        assertEquals(-1f, photo("a", 0, Motion.LEFT).atMotion(1f).panX, 1e-4f)
        assertTrue(left.zoom > 1f)
        assertEquals(1f, photo("a", 0, Motion.DOWN).atMotion(1f).panY, 1e-4f)
        assertEquals(-1f, photo("a", 0, Motion.UP).atMotion(1f).panY, 1e-4f)
        // Out-of-range times are held at the ends.
        assertEquals(-1f, photo("a", 0, Motion.LEFT).atMotion(3f).panX, 1e-4f)
    }

    @Test
    fun onlyVisiblePhotosWithPicturesMove() {
        assertFalse(project(1, photo("a", 0)).hasMotion)
        assertFalse(project(1, photo("a", 0, Motion.ZOOM_IN).copy(file = null)).hasMotion)
        assertFalse(project(1, photo("a", 0, Motion.ZOOM_IN).copy(hidden = true)).hasMotion)
        val p = project(1, photo("a", 0, Motion.ZOOM_IN), photo("b", 0))
        assertTrue(p.hasMotion)
        val later = p.atMotion(1f)
        assertTrue((later.items[0] as Item.Photo).zoom > 1f)
        assertEquals(1f, (later.items[1] as Item.Photo).zoom, 0f)
    }

    @Test
    fun theMoveRunsOnceOverItsLengthThenHolds() {
        val p = project(1).copy(motionMs = 4_000)
        assertEquals(0f, p.motionAt(0), 0f)
        assertEquals(0.5f, p.motionAt(2_000), 1e-4f)
        assertEquals(1f, p.motionAt(9_000), 0f)
    }

    @Test
    fun panelsWithoutClipsOrMotionStayStills() {
        val plan = project(3, photo("a", 0), clip("v", 1, 3_200), photo("m", 2, Motion.ZOOM_IN)).plan()
        assertFalse(plan[0].video)
        assertEquals(3_200, plan[1].durationMs)
        assertEquals(DEFAULT_MOTION_MS, plan[2].durationMs)
        assertTrue(plan[2].moving)
        assertTrue(plan.all { it.musicFromMs == null })
    }

    @Test
    fun aPanelRunsForItsLongestClipOrItsMoveWhicheverIsLongerUpToAMinute() {
        val both = project(1, clip("v", 0, 2_000), photo("m", 0, Motion.LEFT)).plan().single()
        assertEquals(DEFAULT_MOTION_MS, both.durationMs)
        val long = project(1, clip("v", 0, 90_000)).plan().single()
        assertEquals(MAX_VIDEO_MS, long.durationMs)
    }

    @Test
    fun musicCarriesOnFromOneVideoPanelToTheNextAndWrapsAround() {
        val music = Soundtrack("s.m4a", "Song", durationMs = 12_000, startMs = 3_000)
        val plan = project(4, photo("a", 0), clip("v", 1, 6_000), photo("b", 2), photo("c", 3), music = music).plan()
        // Every panel carries it: stills become five-second videos.
        assertEquals(listOf(5_000, 6_000, 5_000, 5_000), plan.map { it.durationMs })
        assertEquals(listOf(3_000, 8_000, 2_000, 7_000), plan.map { it.musicFromMs })
    }

    @Test
    fun musicOnlyUnderVideoPanelsLeavesStillsAlone() {
        val music = Soundtrack("s.m4a", "Song", durationMs = 60_000, everyPanel = false)
        val plan = project(3, photo("a", 0), clip("v", 1, 4_000), photo("m", 2, Motion.ZOOM_IN), music = music).plan()
        assertFalse(plan[0].video)
        assertNull(plan[0].musicFromMs)
        assertEquals(0, plan[1].musicFromMs)
        assertEquals(4_000, plan[2].musicFromMs)
    }

    @Test
    fun motionSoundAndMusicSurviveASaveAndAreLeftOutWhenUnset() {
        val music = Soundtrack("s.m4a", "Song", 30_000, startMs = 1_500, volume = 0.6f, everyPanel = false)
        val p = project(2, photo("a", 0, Motion.RIGHT), clip("v", 1, 2_000).copy(muted = true), music = music).copy(motionMs = 8_000)
        val back = ProjectJson.decode(ProjectJson.encode(p))
        assertEquals(p, back)
        assertTrue("s.m4a" in back.photoFiles)

        val plain = ProjectJson.encode(project(1, photo("a", 0)))
        for (key in listOf("motion", "muted", "soundtrack", "motionMs")) assertFalse(key, "\"$key\"" in plain)
        val decoded = ProjectJson.decode(plain)
        assertEquals(DEFAULT_MOTION_MS, decoded.motionMs)
        assertNull(decoded.soundtrack)
    }
}
