package it.triplette.polygenscroll

import it.triplette.polygenscroll.model.Box
import it.triplette.polygenscroll.model.GRID_ASPECT
import it.triplette.polygenscroll.model.Item
import it.triplette.polygenscroll.model.Look
import it.triplette.polygenscroll.model.PANEL_W
import it.triplette.polygenscroll.model.Project
import it.triplette.polygenscroll.model.Ratio
import it.triplette.polygenscroll.model.gridCrop
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Looks, clip trims and the profile-grid crop: the maths the renderer and export lean on. */
class LookTest {
    /** Applies a 4×5 matrix to an opaque colour, channels 0..255. */
    private fun apply(m: FloatArray, r: Float, g: Float, b: Float): FloatArray =
        FloatArray(3) { row -> (m[row * 5] * r + m[row * 5 + 1] * g + m[row * 5 + 2] * b + m[row * 5 + 3] * 255f + m[row * 5 + 4]) }

    @Test
    fun noLookIsTheIdentity() {
        assertTrue(Look.NONE.isNone)
        assertFalse(Look.NONE.hasColour)
        val m = Look.NONE.matrix()
        assertArrayEquals(floatArrayOf(10f, 120f, 240f), apply(m, 10f, 120f, 240f), 0.001f)
        assertFalse(Look(vignette = 0.5f).hasColour)
        assertFalse(Look(vignette = 0.5f).isNone)
        // Grain and leaks are drawn over the frame, so they leave the colour matrix alone.
        assertFalse(Look(grain = 0.5f, leak = 0.5f).hasColour)
        assertFalse(Look(grain = 0.5f).isNone)
        assertFalse(Look(leak = 0.5f).isNone)
    }

    @Test
    fun anExposureStopDoublesTheLight() {
        val out = apply(Look(exposure = 1f).matrix(), 20f, 40f, 60f)
        assertArrayEquals(floatArrayOf(40f, 80f, 120f), out, 0.01f)
    }

    @Test
    fun contrastPivotsOnMidGrey() {
        val m = Look(contrast = 0.5f).matrix()
        assertArrayEquals(floatArrayOf(128f, 128f, 128f), apply(m, 128f, 128f, 128f), 0.01f)
        assertTrue(apply(m, 200f, 200f, 200f)[0] > 200f)
        assertTrue(apply(m, 50f, 50f, 50f)[0] < 50f)
    }

    @Test
    fun fadeLiftsBlackAndKeepsWhite() {
        val m = Look(fade = 1f).matrix()
        assertTrue(apply(m, 0f, 0f, 0f)[0] > 40f)
        assertEquals(255f, apply(m, 255f, 255f, 255f)[0], 0.01f)
    }

    @Test
    fun everyMonoPresetIsGreyOrToneAndKeepsBrightness() {
        Look.PRESETS.filter { it.saturation <= -1f }.forEach { preset ->
            // Untoned monochrome comes out neutral.
            val flat = preset.copy(contrast = 0f, exposure = 0f, fade = 0f)
            val out = apply(flat.matrix(), 200f, 60f, 30f)
            val luma = 0.2126f * 200f + 0.7152f * 60f + 0.0722f * 30f
            if (preset.tone == 0) {
                assertEquals(preset.name, out[0], out[1], 0.01f)
                assertEquals(preset.name, out[1], out[2], 0.01f)
            }
            val outLuma = 0.2126f * out[0] + 0.7152f * out[1] + 0.0722f * out[2]
            assertEquals(preset.name, luma, outLuma, 0.5f)
        }
    }

    @Test
    fun warmthTipsRedOverBlue() {
        val out = apply(Look(warmth = 1f).matrix(), 100f, 100f, 100f)
        assertTrue(out[0] > 100f && out[2] < 100f)
    }

    @Test
    fun presetsHaveUniqueNamesAndStayInRange() {
        assertEquals(Look.PRESETS.size, Look.PRESETS.map { it.name }.toSet().size)
        Look.PRESETS.forEach { p ->
            assertTrue(p.name, p.name.isNotBlank() && !p.isNone)
            listOf(p.exposure, p.contrast, p.saturation, p.warmth).forEach { assertTrue(p.name, it in -1f..1f) }
            listOf(p.fade, p.vignette, p.toneAmount, p.grain, p.leak).forEach { assertTrue(p.name, it in 0f..1f) }
        }
    }

    @Test
    fun trimmedClipsPlayTheirTrimmedLength() {
        val clip = Item.Photo("c", Box(0f, 0f, 10f, 10f), file = "p.jpg", video = "v.mp4", videoMs = 10_000)
        assertEquals(10_000, clip.clipLengthMs)
        assertEquals(4_000, clip.copy(trimStart = 2_000, trimEnd = 6_000).clipLengthMs)
        assertEquals(7_000, clip.copy(trimStart = 3_000).clipLengthMs)
        // An end past the clip (say after a re-import) is held to the clip.
        assertEquals(10_000, clip.copy(trimEnd = 99_000).clipEndMs)
        assertEquals(1, clip.copy(trimStart = 10_000).clipLengthMs)
    }

    @Test
    fun swappingCarriesTheTrimButNotTheFrame() {
        val clip = Item.Photo("c", Box(0f, 0f, 10f, 10f), file = "p.jpg", pw = 9, ph = 16, video = "v.mp4", videoMs = 8_000, trimStart = 500, trimEnd = 3_000)
        val frame = Item.Photo("f", Box(50f, 50f, 20f, 20f), radius = 4f, zoom = 2f)
        val filled = frame.withContentOf(clip)
        assertEquals("v.mp4", filled.video)
        assertEquals(500, filled.trimStart)
        assertEquals(3_000, filled.trimEnd)
        assertEquals(frame.box, filled.box)
        assertEquals(4f, filled.radius)
        assertEquals(1f, filled.zoom)
    }

    @Test
    fun theGridCropIsThreeByFourAndCentred() {
        Ratio.entries.forEach { ratio ->
            val p = Project("p", "P", ratio, 3)
            val c = p.gridCrop()
            val w = c.right - c.left
            val h = c.bottom - c.top
            assertEquals(ratio.label, GRID_ASPECT, w / h, 0.001f)
            assertEquals(ratio.label, PANEL_W / 2, (c.left + c.right) / 2, 0.01f)
            assertEquals(ratio.label, p.height / 2, (c.top + c.bottom) / 2, 0.01f)
            assertTrue(ratio.label, c.left >= 0f && c.right <= PANEL_W && c.top >= 0f && c.bottom <= p.height)
        }
        val tall = Project("p", "P", Ratio.TALL, 3).gridCrop()
        assertEquals(0f, tall.left, 0.01f)
        assertEquals(0f, tall.top, 0.01f)
    }
}
