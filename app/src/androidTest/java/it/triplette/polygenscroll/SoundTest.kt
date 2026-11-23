package it.triplette.polygenscroll

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import androidx.test.platform.app.InstrumentationRegistry
import it.triplette.polygenscroll.data.ExportFormat
import it.triplette.polygenscroll.data.ProjectStore
import it.triplette.polygenscroll.export.AudioMix
import it.triplette.polygenscroll.export.AudioPart
import it.triplette.polygenscroll.export.ClipEncoder
import it.triplette.polygenscroll.export.ExportOptions
import it.triplette.polygenscroll.export.Exporter
import it.triplette.polygenscroll.model.Box
import it.triplette.polygenscroll.model.Item
import it.triplette.polygenscroll.model.Motion
import it.triplette.polygenscroll.model.PANEL_W
import it.triplette.polygenscroll.model.Project
import it.triplette.polygenscroll.model.Ratio
import it.triplette.polygenscroll.model.Soundtrack
import it.triplette.polygenscroll.render.Fonts
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/** Sound from file to MP4: decoding, resampling, looping, mixing, and what export does with it. */
class SoundTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = ProjectStore(context)
    private val id = "sound-test"
    private val dir get() = store.photosDir(id)
    private val h = Ratio.PORTRAIT.panelH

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

    /** A plain WAV of a sine: mono and at a rate that isn't the mix's, so it has to be resampled. */
    private fun wav(name: String, hz: Double, seconds: Double, rate: Int = 22_050, amp: Double = 0.5): File {
        val n = (rate * seconds).toInt()
        val data = ByteBuffer.allocate(44 + n * 2).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + n * 2).put("WAVE".toByteArray())
        data.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        data.put("data".toByteArray()).putInt(n * 2)
        for (i in 0 until n) data.putShort((sin(2 * PI * hz * i / rate) * amp * 32767).toInt().toShort())
        return File(dir, name).apply { writeBytes(data.array()) }
    }

    private fun rms(pcm: FloatArray, fromFrame: Int, toFrame: Int): Double {
        var sum = 0.0
        for (f in fromFrame until toFrame) sum += pcm[f * 2] * pcm[f * 2].toDouble()
        return sqrt(sum / (toFrame - fromFrame))
    }

    private fun crossings(pcm: FloatArray, fromFrame: Int, toFrame: Int): Int {
        var n = 0
        for (f in fromFrame + 1 until toFrame) if ((pcm[(f - 1) * 2] < 0) != (pcm[f * 2] < 0)) n++
        return n
    }

    private val second = AudioMix.RATE

    @Test
    fun aMonoSourceIsResampledAndLoopsRoundItsWindow() {
        val tone = wav("tone.wav", 441.0, 1.0)
        // A second of tone, starting half way in, stretched over a second and a half by wrapping.
        val pcm = AudioMix.mix(listOf(AudioPart(tone, 0, 1_000_000, 500_000, 1f)), 1_500_000)!!
        assertEquals(second * 3 / 2 * 2, pcm.size)
        val quarter = second / 4
        for (q in 0 until 6) {
            val r = rms(pcm, q * quarter + 200, (q + 1) * quarter - 200)
            assertTrue("quarter $q rms $r", abs(r - 0.5 / sqrt(2.0)) < 0.05)
        }
        // 441 Hz crosses zero 882 times a second, whatever rate it came in at.
        val c = crossings(pcm, 0, second)
        assertTrue("crossings $c", c in 860..900)
        for (f in 0 until second step 997) assertEquals(pcm[f * 2], pcm[f * 2 + 1], 0f)
    }

    @Test
    fun gainScalesAPartAndALoudSumIsTurnedDownRatherThanClipped() {
        val tone = wav("tone.wav", 300.0, 1.0, amp = 0.8)
        val quiet = AudioMix.mix(listOf(AudioPart(tone, 0, 1_000_000, 0, 0.5f)), 1_000_000)!!
        assertTrue(abs(rms(quiet, 1000, second - 1000) - 0.4 / sqrt(2.0)) < 0.04)
        val loud = AudioMix.mix(List(3) { AudioPart(tone, 0, 1_000_000, 0, 1f) }, 1_000_000)!!
        assertTrue(loud.maxOf { abs(it) } <= 1f)
        assertTrue(loud.maxOf { abs(it) } > 0.95f)
    }

    @Test
    fun aFileWithoutSoundIsSkipped() {
        val silent = File(dir, "silent.mp4")
        // 128 is the smallest some phones' hardware encoders take (Snapdragon's among them).
        val bitmap = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        ClipEncoder(silent, 128, 128, ClipEncoder.FPS).use { e ->
            repeat(5) { e.add(bitmap, it * 33_333L) }
            e.finish()
        }
        assertTrue(!AudioMix.hasAudio(silent))
        assertEquals(null, AudioMix.mix(listOf(AudioPart(silent, 0, 100_000, 0, 1f)), 100_000))
    }

    private data class Track(val mime: String, val durationUs: Long)

    private fun tracks(file: File): List<Track> {
        val ex = MediaExtractor()
        ex.setDataSource(file.path)
        val out = (0 until ex.trackCount).map {
            val f = ex.getTrackFormat(it)
            Track(f.getString(MediaFormat.KEY_MIME)!!, if (f.containsKey(MediaFormat.KEY_DURATION)) f.getLong(MediaFormat.KEY_DURATION) else 0L)
        }
        ex.release()
        return out
    }

    private fun exported(): List<File> = File(context.cacheDir, "export").listFiles()!!.sortedBy { it.name }

    private fun export(project: Project) = runBlocking {
        Exporter(context, store).renderForSharing(project, ExportOptions(ExportFormat.JPEG, 1080)) {}
    }

    /** A pale photo with a dark square in the middle, whose width on screen shows the zoom. */
    private fun target(): File = File(dir, "target.jpg").apply {
        val b = Bitmap.createBitmap(400, 500, Bitmap.Config.ARGB_8888)
        b.eraseColor(Color.rgb(230, 230, 230))
        Canvas(b).drawRect(150f, 200f, 250f, 300f, Paint().apply { color = Color.rgb(20, 20, 20) })
        outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }
    }

    private fun darkRun(frame: Bitmap): Int {
        val y = frame.height / 2
        return (0 until frame.width).count { Color.red(frame.getPixel(it, y)) < 100 }
    }

    @Test
    fun aZoomingPhotoWithMusicExportsAsAVideoWithSound() {
        val music = wav("song.wav", 440.0, 10.0)
        val photo = Item.Photo("p", Box(PANEL_W / 2, h / 2, PANEL_W, h), file = target().name, pw = 400, ph = 500, motion = Motion.ZOOM_IN)
        val project = Project(id, "Zoom", Ratio.PORTRAIT, 1, items = listOf(photo), motionMs = 3_000, soundtrack = Soundtrack(music.name, "Song", 10_000))
        val shared = export(project)
        assertEquals("video/mp4", shared.mime)
        val out = exported().single()
        val t = tracks(out)
        assertEquals(listOf("video/avc", "audio/mp4a-latm"), t.map { it.mime })
        assertTrue("audio ${t[1].durationUs}", abs(t[1].durationUs - 3_000_000) < 100_000)

        val r = MediaMetadataRetriever()
        r.setDataSource(out.path)
        val first = darkRun(r.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST)!!)
        val last = darkRun(r.getFrameAtTime(2_950_000, MediaMetadataRetriever.OPTION_CLOSEST)!!)
        r.release()
        // The square covers 270 of 1080 across at the start, and 18% more at the end.
        assertTrue("first $first", abs(first - 270) < 12)
        assertTrue("last $last", abs(last - 270 * 1.18) < 14)

        val sound = AudioMix.mix(listOf(AudioPart(out, 0, 3_000_000, 0, 1f)), 3_000_000)!!
        val level = rms(sound, second / 2, second * 5 / 2)
        assertTrue("level $level", abs(level - 0.5 / sqrt(2.0)) < 0.06)
    }

    @Test
    fun musicUnderEveryPanelTurnsStillsIntoVideosThatPickUpWhereTheLastLeftOff() {
        // A tone that is louder in its second half, so where each panel starts in it can be heard.
        val n = 22_050 * 4
        val data = ByteBuffer.allocate(44 + n * 2).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + n * 2).put("WAVE".toByteArray())
        data.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(22_050).putInt(44_100).putShort(2).putShort(16)
        data.put("data".toByteArray()).putInt(n * 2)
        for (i in 0 until n) {
            val amp = if (i < n / 2) 0.1 else 0.6
            data.putShort((sin(2 * PI * 330 * i / 22_050.0) * amp * 32767).toInt().toShort())
        }
        val music = File(dir, "steps.wav").apply { writeBytes(data.array()) }
        val still = File(dir, "still.jpg").apply {
            outputStream().use { Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        }
        val items = (0 until 2).map { Item.Photo("s$it", Box((it + 0.5f) * PANEL_W, h / 2, PANEL_W, h), file = still.name, pw = 200, ph = 200) }
        val project = Project(id, "Steps", Ratio.PORTRAIT, 2, items = items, motionMs = 2_000, soundtrack = Soundtrack(music.name, "Steps", 4_000))
        export(project)
        val files = exported()
        assertEquals(2, files.size)
        val levels = files.map { f ->
            assertEquals(2, tracks(f).size)
            val pcm = AudioMix.mix(listOf(AudioPart(f, 0, 2_000_000, 0, 1f)), 2_000_000)!!
            rms(pcm, second / 4, second * 7 / 4)
        }
        assertTrue("first panel hears the quiet half: $levels", abs(levels[0] - 0.1 / sqrt(2.0)) < 0.03)
        assertTrue("second panel hears the loud half: $levels", abs(levels[1] - 0.6 / sqrt(2.0)) < 0.06)
        // Held stills still give a frame every 30th of a second.
        val ex = MediaExtractor()
        ex.setDataSource(files[0].path)
        ex.selectTrack(0)
        var frames = 0
        while (ex.sampleTime >= 0) {
            frames++
            ex.advance()
        }
        ex.release()
        assertEquals(60, frames)
    }

    @Test
    fun aClipKeepsItsOwnSoundUnlessMuted() {
        // A clip with a tone in it, made by the app's own encoder.
        val tone = wav("clip-tone.wav", 500.0, 1.0)
        val pcm = AudioMix.mix(listOf(AudioPart(tone, 0, 1_000_000, 0, 1f)), 1_000_000)!!
        val clipFile = File(dir, "voice.mp4")
        val bitmap = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }
        ClipEncoder(clipFile, 320, 240, ClipEncoder.FPS, audio = AudioMix.encode(pcm)).use { e ->
            repeat(30) { e.add(bitmap, it * 1_000_000L / ClipEncoder.FPS) }
            e.finish()
        }
        assertTrue(AudioMix.hasAudio(clipFile))
        val poster = File(dir, "voice.jpg").apply { outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
        val clip = Item.Photo(
            "v", Box(PANEL_W / 2, h / 2, PANEL_W, h), file = poster.name, pw = 320, ph = 240,
            video = clipFile.name, videoMs = 1_000,
        )
        export(Project(id, "Voice", Ratio.PORTRAIT, 1, items = listOf(clip)))
        val heard = exported().single()
        assertEquals(listOf("video/avc", "audio/mp4a-latm"), tracks(heard).map { it.mime })
        val back = AudioMix.mix(listOf(AudioPart(heard, 0, 1_000_000, 0, 1f)), 1_000_000)!!
        assertTrue(rms(back, second / 4, second * 3 / 4) > 0.25)

        export(Project(id, "Muted", Ratio.PORTRAIT, 1, items = listOf(clip.copy(muted = true))))
        assertEquals(listOf("video/avc"), tracks(exported().single()).map { it.mime })
    }
}
