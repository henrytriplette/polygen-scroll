package it.triplette.polygenscroll

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import it.triplette.polygenscroll.data.ExportPhotos
import it.triplette.polygenscroll.data.PreviewPhotos
import it.triplette.polygenscroll.model.Bounds
import it.triplette.polygenscroll.model.Box
import it.triplette.polygenscroll.model.Item
import it.triplette.polygenscroll.model.PANEL_W
import it.triplette.polygenscroll.model.Project
import it.triplette.polygenscroll.model.Ratio
import it.triplette.polygenscroll.render.Fonts
import it.triplette.polygenscroll.render.PhotoSource
import it.triplette.polygenscroll.render.RenderMode
import it.triplette.polygenscroll.render.SceneRenderer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import kotlin.math.max

/** What the stress test found: photos must be requested only when, and as large as, they show. */
class PhotoPipelineTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.cacheDir, "pipeline-test")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Before
    fun setUp() {
        Fonts.init(context)
        dir.mkdirs()
    }

    @After
    fun tearDown() {
        scope.cancel()
        dir.deleteRecursively()
    }

    private fun writePhoto(name: String, w: Int, h: Int): String {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        File(dir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it) }
        bitmap.recycle()
        return name
    }

    private fun frame(file: String, panel: Int, shadow: Boolean = false) = Item.Photo(
        file, Box((panel + 0.5f) * PANEL_W, 600f, 500f, 500f), file = file, pw = 1000, ph = 1000, shadow = shadow,
    )

    private fun requestedFor(project: Project, visible: Bounds?): List<String> {
        val requested = ArrayList<String>()
        val source = PhotoSource { file, _, _ -> requested += file; null }
        val canvas = Canvas(Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888))
        SceneRenderer().draw(canvas, project, source, RenderMode.EXPORT, visible = visible)
        return requested
    }

    @Test
    fun onlyPhotosInViewAreRequested() {
        val project = Project("p", "T", Ratio.PORTRAIT, 3, items = listOf(frame("a", 0), frame("b", 1), frame("c", 2)))
        val secondPanel = Bounds(PANEL_W, 0f, 2 * PANEL_W, project.height)
        assertEquals(listOf("b"), requestedFor(project, secondPanel))
        assertEquals(listOf("a", "b", "c"), requestedFor(project, null))
    }

    @Test
    fun aPhotoAcrossASeamIsRequestedForBothPanels() {
        val across = Item.Photo("x", Box(PANEL_W, 600f, 500f, 500f), file = "x", pw = 1000, ph = 1000)
        val project = Project("p", "T", Ratio.PORTRAIT, 2, items = listOf(across))
        assertEquals(listOf("x"), requestedFor(project, Bounds(0f, 0f, PANEL_W, project.height)))
        assertEquals(listOf("x"), requestedFor(project, Bounds(PANEL_W, 0f, 2 * PANEL_W, project.height)))
    }

    @Test
    fun aShadowFallingOntoAPanelKeepsItsPhoto() {
        // The box stops 10 short of the seam, but the shadow crosses it.
        val box = Box(PANEL_W - 260f, 600f, 500f, 500f)
        val shadowed = Item.Photo("s", box, file = "s", pw = 1000, ph = 1000, shadow = true)
        val project = Project("p", "T", Ratio.PORTRAIT, 2, items = listOf(shadowed))
        val next = Bounds(PANEL_W, 0f, 2 * PANEL_W, project.height)
        assertEquals(listOf("s"), requestedFor(project, next))
        assertTrue(requestedFor(project.copy(items = listOf(shadowed.copy(shadow = false))), next).isEmpty())
    }

    private fun awaitBitmap(photos: PreviewPhotos, file: String, need: Int, longest: (Bitmap) -> Boolean): Bitmap? {
        var found: Bitmap? = null
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                found = photos.get(file, need, need)
            }
            found?.let { if (longest(it)) return it }
            Thread.sleep(30)
        }
        return found
    }

    @Test
    fun previewsDecodeForTheSizeOnScreen() {
        val file = writePhoto("big.jpg", 4000, 3000)
        val photos = PreviewPhotos(scope) { File(dir, it) }
        val small = awaitBitmap(photos, file, 200) { true }
        assertNotNull(small)
        assertTrue("small was ${small!!.width}", max(small.width, small.height) <= 500)
        val large = awaitBitmap(photos, file, 1500) { max(it.width, it.height) >= 1000 }
        assertTrue("large was ${large!!.width}", max(large.width, large.height) >= 1000)
    }

    @Test
    fun aPhotoSmallerThanAskedSettlesInsteadOfDecodingForever() {
        val file = writePhoto("small.jpg", 300, 200)
        val photos = PreviewPhotos(scope) { File(dir, it) }
        assertNotNull(awaitBitmap(photos, file, 3000) { true })
        Thread.sleep(300)
        val settled = photos.version
        repeat(20) {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { photos.get(file, 3000, 3000) }
            Thread.sleep(30)
        }
        assertEquals(settled, photos.version)
    }

    @Test
    fun anUnreadableFileIsNotRetriedOnEveryFrame() {
        val photos = PreviewPhotos(scope) { File(dir, it) }
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            assertNull(photos.get("missing.jpg", 500, 500))
        }
        Thread.sleep(500)
        val settled = photos.version
        repeat(20) {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                assertNull(photos.get("missing.jpg", 500, 500))
            }
            Thread.sleep(30)
        }
        assertEquals(settled, photos.version)
    }

    @Test
    fun exportUpgradesAPhotoFirstDecodedSmall() {
        val file = writePhoto("up.jpg", 4000, 3000)
        val photos = ExportPhotos { File(dir, it) }
        val small = photos.get(file, 300, 300)!!
        assertTrue(max(small.width, small.height) < 1000)
        val large = photos.get(file, 2000, 2000)!!
        assertTrue(max(large.width, large.height) >= 2000)
        assertFalse(large.isRecycled)
        photos.release()
    }

    @Test
    fun exportKeepsAPhotoLargerThanItsWholeBudgetDrawable() {
        // Bigger than the export cache, so it is evicted the moment it goes in.
        val budget = (Runtime.getRuntime().maxMemory() / 3).toInt()
        val side = Math.ceil(Math.sqrt((budget / 4).toDouble())).toInt() + 64
        val file = writePhoto("huge.jpg", side, side)
        val photos = ExportPhotos { File(dir, it) }
        val bitmap = photos.get(file, side, side)!!
        assertFalse(bitmap.isRecycled)
        Canvas(Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)).drawBitmap(bitmap, 0f, 0f, null)
        photos.release()
    }
}
