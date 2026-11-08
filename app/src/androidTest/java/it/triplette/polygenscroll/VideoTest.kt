package it.triplette.polygenscroll

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import androidx.test.platform.app.InstrumentationRegistry
import it.triplette.polygenscroll.data.ClipFrames
import it.triplette.polygenscroll.data.ExportFormat
import it.triplette.polygenscroll.data.ProjectStore
import it.triplette.polygenscroll.data.probeClip
import it.triplette.polygenscroll.export.ClipEncoder
import it.triplette.polygenscroll.export.ExportOptions
import it.triplette.polygenscroll.export.Exporter
import it.triplette.polygenscroll.model.Box
import it.triplette.polygenscroll.model.Item
import it.triplette.polygenscroll.model.PANEL_W
import it.triplette.polygenscroll.model.Project
import it.triplette.polygenscroll.model.Ratio
import it.triplette.polygenscroll.render.Fonts
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * Video frames end to end, on clips made by the app's own encoder: every frame is a flat colour
 * whose red channel counts frames, with a white block in the top-left corner to show which way up
 * it is. Reading the colour back says which frame came out where.
 */
class VideoTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = ProjectStore(context)
    private val id = "video-test"
    private val dir get() = store.photosDir(id)

    @Before
    fun setUp() {
        Fonts.init(context)
        store.delete(id)
    }

    @After
    fun tearDown() {
        store.delete(id)
        File(context.cacheDir, "export").deleteRecursively()
    }

    // Red counts frames within each run of 16; green says which run, for clips longer than that.
    // Steps this wide stay readable through two rounds of video compression.
    private fun red(frame: Int) = (frame % 16) * STEP
    private fun green(frame: Int) = 20 + (frame / 16) * 36

    private fun makeClip(name: String, w: Int, h: Int, frames: Int, rotation: Int = 0): File {
        val file = File(dir, name)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val white = Paint().apply { color = Color.WHITE }
        ClipEncoder(file, w, h, ClipEncoder.FPS, rotation).use { encoder ->
            for (f in 0 until frames) {
                bitmap.eraseColor(Color.rgb(red(f), green(f), 160))
                canvas.drawRect(0f, 0f, w / 4f, h / 4f, white)
                encoder.add(bitmap, f * 1_000_000L / ClipEncoder.FPS)
            }
            encoder.finish()
            assertEquals(frames, encoder.frames)
        }
        bitmap.recycle()
        return file
    }

    private fun Bitmap.redAt(fx: Float, fy: Float) = Color.red(getPixel((width * fx).toInt(), (height * fy).toInt()))
    private fun Bitmap.isWhiteAt(fx: Float, fy: Float): Boolean {
        val p = getPixel((width * fx).toInt(), (height * fy).toInt())
        return Color.red(p) > 220 && Color.green(p) > 220 && Color.blue(p) > 220
    }

    private fun assertFrame(expected: Int, bitmap: Bitmap?) {
        val p = bitmap!!.getPixel((bitmap.width * 0.7f).toInt(), (bitmap.height * 0.7f).toInt())
        val got = Color.red(p)
        assertTrue("wanted frame $expected (red ${red(expected)}), got red $got", abs(got - red(expected)) <= STEP / 2)
        assertTrue("wanted frame $expected (green ${green(expected)}), got green ${Color.green(p)}", abs(Color.green(p) - green(expected)) <= 12)
    }

    private fun us(frame: Int) = frame * 1_000_000L / ClipEncoder.FPS

    @Test
    fun readerSeeksStraightToATrimPointAndLoopsBackToIt() {
        val clip = makeClip("long.mp4", 320, 180, 96)
        ClipFrames(clip, 320).use { reader ->
            // Further in than the reader would decode through: it seeks instead.
            assertFrame(75, reader.frameAt(us(75)))
            assertFrame(80, reader.frameAt(us(80)))
            assertFrame(75, reader.frameAt(us(75)))
            assertFrame(3, reader.frameAt(us(3)))
        }
    }

    @Test
    fun exportPlaysOnlyTheTrimmedPart() {
        val clip = makeClip("trim.mp4", 640, 360, 90)
        val info = probeClip(clip, 2048)
        val poster = File(dir, "trim.jpg")
        poster.outputStream().use { info.poster.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        val h = Ratio.PORTRAIT.panelH
        val project = Project(
            id, "Trim test", Ratio.PORTRAIT, panels = 1,
            items = listOf(
                Item.Photo(
                    "v", Box(PANEL_W / 2, h / 2, PANEL_W, h), file = poster.name, pw = 640, ph = 360,
                    video = clip.name, videoMs = info.durationMs, trimStart = 1_000, trimEnd = 2_000,
                ),
            ),
        )
        runBlocking { Exporter(context, store).renderForSharing(project, ExportOptions(ExportFormat.JPEG, 1080)) {} }
        val out = File(context.cacheDir, "export").listFiles()!!.single()
        val extractor = MediaExtractor()
        extractor.setDataSource(out.path)
        extractor.selectTrack(0)
        var samples = 0
        while (extractor.sampleTime >= 0) {
            samples++
            extractor.advance()
        }
        extractor.release()
        assertEquals("one second of the clip", 30, samples)
        val retriever = MediaMetadataRetriever()
        retriever.setDataSource(out.path)
        assertFrame(30, retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST))
        assertFrame(45, retriever.getFrameAtTime(us(15), MediaMetadataRetriever.OPTION_CLOSEST))
        assertFrame(59, retriever.getFrameAtTime(us(29), MediaMetadataRetriever.OPTION_CLOSEST))
        retriever.release()
    }

    @Test
    fun aTrimmedClipGetsAStillFromItsNewStart() {
        val clip = makeClip("still.mp4", 320, 180, 60)
        val frame = it.triplette.polygenscroll.data.clipFrameAt(clip, 1_000, 2048)!!
        assertFrame(30, frame)
    }

    @Test
    fun readerFollowsTimeAndStartsOverForAnEarlierOne() {
        val clip = makeClip("steps.mp4", 640, 360, 30)
        ClipFrames(clip, 640).use { reader ->
            assertTrue("duration ${reader.durationUs}", reader.durationUs in 900_000L..1_100_000L)
            for (f in listOf(0, 1, 5, 12, 29)) assertFrame(f, reader.frameAt(f * 1_000_000L / ClipEncoder.FPS))
            // Back to the start, as a short clip does when it loops.
            assertFrame(3, reader.frameAt(3 * 1_000_000L / ClipEncoder.FPS))
            val frame = reader.current!!
            assertEquals(640, frame.width)
            assertTrue(frame.isWhiteAt(0.1f, 0.1f))
            assertTrue(!frame.isWhiteAt(0.9f, 0.9f))
        }
    }

    @Test
    fun readerScalesDownToTheSizeNeeded() {
        val clip = makeClip("big.mp4", 1280, 720, 4)
        ClipFrames(clip, 320).use { reader ->
            val frame = reader.frameAt(0)!!
            assertEquals(320, frame.width)
            assertEquals(180, frame.height)
        }
    }

    @Test
    fun aPortraitPhoneClipComesOutUpright() {
        // Phones record portrait as landscape pixels tagged with a quarter turn.
        val clip = makeClip("turned.mp4", 640, 360, 6, rotation = 90)
        ClipFrames(clip, 640).use { reader ->
            val frame = reader.frameAt(0)!!
            assertEquals(360, frame.width)
            assertEquals(640, frame.height)
            // A quarter turn clockwise carries the top-left corner to the top-right.
            assertTrue(frame.isWhiteAt(0.9f, 0.1f))
            assertTrue(!frame.isWhiteAt(0.1f, 0.1f))
        }
        val info = probeClip(clip, 2048)
        assertEquals(360, info.poster.width)
        assertEquals(640, info.poster.height)
        assertTrue(info.poster.isWhiteAt(0.9f, 0.1f))
    }

    @Test
    fun exportMakesAnMp4ForTheVideoPanelAndAStillForTheOther() {
        val clip = makeClip("export.mp4", 640, 360, 30)
        val info = probeClip(clip, 2048)
        val poster = File(dir, "export.jpg")
        poster.outputStream().use { info.poster.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        val stillFile = File(dir, "still.jpg")
        stillFile.outputStream().use {
            Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
                .compress(Bitmap.CompressFormat.JPEG, 92, it)
        }
        val h = Ratio.PORTRAIT.panelH
        val project = Project(
            id, "Video test", Ratio.PORTRAIT, panels = 2,
            items = listOf(
                Item.Photo("v", Box(PANEL_W / 2, h / 2, PANEL_W, h), file = poster.name, pw = 640, ph = 360, video = clip.name, videoMs = info.durationMs),
                Item.Photo("s", Box(1.5f * PANEL_W, h / 2, PANEL_W, h), file = stillFile.name, pw = 400, ph = 400),
            ),
        )
        val shared = runBlocking { Exporter(context, store).renderForSharing(project, ExportOptions(ExportFormat.JPEG, 1440)) {} }
        assertEquals(2, shared.uris.size)
        assertEquals("*/*", shared.mime)

        val files = File(context.cacheDir, "export").listFiles()!!.sortedBy { it.name }
        assertTrue(files[0].name.endsWith("_01.mp4"))
        assertTrue(files[1].name.endsWith("_02.jpg"))

        val extractor = MediaExtractor()
        extractor.setDataSource(files[0].path)
        val format = extractor.getTrackFormat(0)
        assertEquals(1080, format.getInteger(MediaFormat.KEY_WIDTH))
        assertEquals(1350, format.getInteger(MediaFormat.KEY_HEIGHT))
        extractor.selectTrack(0)
        var samples = 0
        while (extractor.sampleTime >= 0) {
            samples++
            extractor.advance()
        }
        extractor.release()
        assertEquals("one frame per 30th of a second, none dropped", 30, samples)

        // Halfway through, the output shows the source's halfway frame.
        val retriever = MediaMetadataRetriever()
        retriever.setDataSource(files[0].path)
        assertFrame(15, retriever.getFrameAtTime(15 * 1_000_000L / ClipEncoder.FPS, MediaMetadataRetriever.OPTION_CLOSEST))
        assertFrame(29, retriever.getFrameAtTime(29 * 1_000_000L / ClipEncoder.FPS, MediaMetadataRetriever.OPTION_CLOSEST))
        retriever.release()
    }

    private companion object {
        const val STEP = 16
    }
}
