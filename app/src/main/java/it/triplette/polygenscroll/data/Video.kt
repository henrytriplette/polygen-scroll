package it.triplette.polygenscroll.data

import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.os.Build
import java.io.Closeable
import java.io.File
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/** What a clip looks like once imported: a still for everything that draws, plus its length. */
data class ClipInfo(val poster: Bitmap, val durationMs: Int)

/** Reads a clip's first frame, already turned upright, and its length. */
internal fun probeClip(file: File, maxSide: Int): ClipInfo {
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(file.path)
        val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        check(duration > 0) { "Not a playable video" }
        val frame = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            ?: error("Could not read the video's first frame")
        return ClipInfo(fitWithin(frame, maxSide), duration.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
    } finally {
        retriever.release()
    }
}

/** The frame showing at `timeMs`, upright, for a trimmed clip's still. */
internal fun clipFrameAt(file: File, timeMs: Int, maxSide: Int): Bitmap? {
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(file.path)
        val frame = retriever.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST) ?: return null
        return fitWithin(frame, maxSide)
    } finally {
        retriever.release()
    }
}

/** Evenly spaced small frames across a clip, for the trim strip. Key frames only, so it's quick. */
fun filmstrip(file: File, durationMs: Int, count: Int, height: Int): List<Bitmap> {
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(file.path)
        return (0 until count).mapNotNull { i ->
            val t = durationMs.toLong() * 1000L * (2 * i + 1) / (2 * count)
            retriever.getScaledFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, height * 2, height)
        }
    } finally {
        retriever.release()
    }
}

private fun fitWithin(frame: Bitmap, maxSide: Int): Bitmap {
    val longest = max(frame.width, frame.height)
    if (longest <= maxSide) return frame
    val f = maxSide / longest.toFloat()
    return Bitmap.createScaledBitmap(frame, (frame.width * f).roundToInt().coerceAtLeast(1), (frame.height * f).roundToInt().coerceAtLeast(1), true)
        .also { frame.recycle() }
}

/**
 * Plays a clip forward frame by frame. [frameAt] gives the frame showing at a time, upright and
 * scaled so its longest side is about `maxSide`. Asking for an earlier time, or one well ahead,
 * seeks there, which is how a trimmed clip starts mid-way and a short clip loops.
 *
 * Between seeks, decoding runs straight through, and only frames that are actually shown are
 * converted to RGB. Clips the decoder hands back in a layout this can't read (10-bit HDR on some
 * phones) fall back to the system frame grabber: slower, but it tone-maps them properly.
 *
 * With `buffers` above 1 each new frame goes into the next of that many bitmaps, so another
 * thread can keep drawing the last one or two while this one fills; those are never recycled.
 */
class ClipFrames(private val file: File, private val maxSide: Int, private val buffers: Int = 1) : Closeable {
    private val extractor = MediaExtractor()
    private var codec: MediaCodec? = null
    private val info = MediaCodec.BufferInfo()
    private var inputDone = false
    private var outputDone = false

    /** Whether any input has gone in, and any output come out, since the decoder started. */
    private var fed = false
    private var outputSeen = false
    private var held = -1
    private var heldPts = 0L
    private var lastAsked = -1L
    private var rotation = 0
    private var bt601 = false
    private var fullRange = false

    val durationUs: Long

    /** The frame most recently returned; overwritten in place by the next one. */
    var current: Bitmap? = null
        private set

    private var retriever: MediaMetadataRetriever? = null

    init {
        extractor.setDataSource(file.path)
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
        } ?: error("No video track")
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
        rotation = if (format.containsKey(MediaFormat.KEY_ROTATION)) format.getInteger(MediaFormat.KEY_ROTATION) else 0
        // Untagged clips: standard definition is conventionally BT.601, HD and up BT.709.
        bt601 = format.containsKey(MediaFormat.KEY_HEIGHT) && format.containsKey(MediaFormat.KEY_WIDTH) &&
            minOf(format.getInteger(MediaFormat.KEY_WIDTH), format.getInteger(MediaFormat.KEY_HEIGHT)) < 720
        readColour(format)
        try {
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            if (Build.VERSION.SDK_INT >= 33) {
                // Ask HDR clips for an SDR picture, so they don't come out grey and flat.
                format.setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            }
            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(format, null, null, 0)
                start()
            }
        } catch (_: Exception) {
            useRetriever()
        }
    }

    private fun useRetriever() {
        codec?.let { runCatching { it.stop() }; it.release() }
        codec = null
        held = -1
        if (retriever == null) retriever = MediaMetadataRetriever().apply { setDataSource(file.path) }
    }

    fun frameAt(timeUs: Long): Bitmap? {
        if (codec == null) return grab(timeUs)
        return try {
            decodeTo(timeUs)
        } catch (_: UnsupportedLayout) {
            useRetriever()
            grab(timeUs)
        }
    }

    private fun grab(timeUs: Long): Bitmap? {
        val r = retriever ?: return current
        val w = current?.width ?: 0
        val frame = if (w > 0) {
            r.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, current!!.width, current!!.height)
        } else {
            r.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)?.let { fitWithin(it, maxSide) }
        } ?: return current
        if (buffers == 1) current?.recycle()
        current = frame
        return frame
    }

    private fun decodeTo(timeUs: Long): Bitmap? {
        val codec = codec!!
        val jump = if (lastAsked < 0) timeUs > SEEK_AHEAD_US else timeUs < lastAsked || timeUs - lastAsked > SEEK_AHEAD_US
        if (jump) seek(codec, timeUs)
        lastAsked = timeUs
        // The latest frame due by now: anything older is released unconverted.
        var candidate = -1
        while (true) {
            if (held < 0) {
                if (outputDone) break
                held = nextOutput(codec)
                if (held < 0) break
                heldPts = info.presentationTimeUs
            }
            if (heldPts <= timeUs + PTS_SLACK_US) {
                if (candidate >= 0) codec.releaseOutputBuffer(candidate, false)
                candidate = held
                held = -1
            } else break
        }
        if (candidate >= 0) {
            try {
                val image = codec.getOutputImage(candidate) ?: throw UnsupportedLayout()
                image.use { convert(it) }
            } finally {
                codec.releaseOutputBuffer(candidate, false)
            }
        }
        return current
    }

    /** From the key frame at or before `timeUs`; the frames up to it decode and are dropped unconverted. */
    private fun seek(codec: MediaCodec, timeUs: Long) {
        if (!fed) {
            // Nothing queued yet, so the decoder needs no flush: just start reading from there.
            extractor.seekTo(timeUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            return
        }
        // A flush before the first output throws away the stream's setup data and the decoder
        // stalls, so decode up to that first frame before flushing.
        while (!outputSeen && !outputDone) {
            val index = nextOutput(codec)
            if (index < 0) break
            codec.releaseOutputBuffer(index, false)
        }
        codec.flush()
        held = -1
        inputDone = false
        outputDone = false
        extractor.seekTo(timeUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
    }

    /** The next decoded frame's buffer index, or -1 once the clip has ended. */
    private fun nextOutput(codec: MediaCodec): Int {
        var idle = 0
        while (!outputDone) {
            if (!inputDone) {
                val inIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                if (inIndex >= 0) {
                    val buffer = codec.getInputBuffer(inIndex)!!
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                    fed = true
                }
            }
            val outIndex = codec.dequeueOutputBuffer(info, TIMEOUT_US)
            if (outIndex >= 0 || outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) outputSeen = true
            when {
                outIndex >= 0 -> {
                    val end = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    if (end) outputDone = true
                    if (info.size > 0 || !end) return outIndex
                    codec.releaseOutputBuffer(outIndex, false)
                }
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> readColour(codec.outputFormat)
                else -> if (++idle > MAX_IDLE) error("The video decoder stopped responding")
            }
        }
        return -1
    }

    private fun readColour(format: MediaFormat) {
        if (format.containsKey(MediaFormat.KEY_COLOR_STANDARD)) {
            val s = format.getInteger(MediaFormat.KEY_COLOR_STANDARD)
            bt601 = s == MediaFormat.COLOR_STANDARD_BT601_NTSC || s == MediaFormat.COLOR_STANDARD_BT601_PAL
        }
        if (format.containsKey(MediaFormat.KEY_COLOR_RANGE)) {
            fullRange = format.getInteger(MediaFormat.KEY_COLOR_RANGE) == MediaFormat.COLOR_RANGE_FULL
        }
    }

    private var yBytes = ByteArray(0)
    private var uBytes = ByteArray(0)
    private var vBytes = ByteArray(0)
    private var pixels = IntArray(0)

    private fun Image.Plane.copyInto(into: ByteArray): ByteArray {
        val buffer = buffer
        val n = buffer.remaining()
        val out = if (into.size >= n) into else ByteArray(n)
        buffer.get(out, 0, n)
        return out
    }

    /** YUV 4:2:0 to upright, scaled RGB, sampling only the pixels the output needs. */
    private fun convert(image: Image) {
        if (image.format != ImageFormat.YUV_420_888) throw UnsupportedLayout()
        val crop = image.cropRect
        val srcW = crop.width()
        val srcH = crop.height()
        val turned = rotation == 90 || rotation == 270
        val dispW = if (turned) srcH else srcW
        val dispH = if (turned) srcW else srcH
        val k = max(1f, max(dispW, dispH) / maxSide.toFloat())
        val outW = max(1, (dispW / k).toInt())
        val outH = max(1, (dispH / k).toInt())

        val planes = image.planes
        yBytes = planes[0].copyInto(yBytes)
        uBytes = planes[1].copyInto(uBytes)
        vBytes = planes[2].copyInto(vBytes)
        val yRow = planes[0].rowStride
        val yPix = planes[0].pixelStride
        val uRow = planes[1].rowStride
        val uPix = planes[1].pixelStride
        val vRow = planes[2].rowStride
        val vPix = planes[2].pixelStride
        if (pixels.size < outW * outH) pixels = IntArray(outW * outH)

        // Fixed-point coefficients, scaled by 1024.
        val yScale: Int
        val yOffset: Int
        val rv: Int
        val gu: Int
        val gv: Int
        val bu: Int
        if (fullRange) {
            yScale = 1024; yOffset = 0
            if (bt601) { rv = 1436; gu = 352; gv = 731; bu = 1815 } else { rv = 1613; gu = 192; gv = 479; bu = 1900 }
        } else {
            yScale = 1192; yOffset = 16
            if (bt601) { rv = 1634; gu = 401; gv = 833; bu = 2066 } else { rv = 1836; gu = 218; gv = 546; bu = 2163 }
        }

        val left = crop.left
        val top = crop.top
        var o = 0
        for (oy in 0 until outH) {
            val dy = (oy * k).toInt().coerceAtMost(dispH - 1)
            for (ox in 0 until outW) {
                val dx = (ox * k).toInt().coerceAtMost(dispW - 1)
                val sx: Int
                val sy: Int
                when (rotation) {
                    90 -> { sx = dy; sy = srcH - 1 - dx }
                    180 -> { sx = srcW - 1 - dx; sy = srcH - 1 - dy }
                    270 -> { sx = srcW - 1 - dy; sy = dx }
                    else -> { sx = dx; sy = dy }
                }
                val px = sx + left
                val py = sy + top
                val y = (yBytes[py * yRow + px * yPix].toInt() and 0xFF) - yOffset
                val cx = px shr 1
                val cy = py shr 1
                val u = (uBytes[cy * uRow + cx * uPix].toInt() and 0xFF) - 128
                val v = (vBytes[cy * vRow + cx * vPix].toInt() and 0xFF) - 128
                val l = y * yScale
                val r = ((l + rv * v) shr 10).coerceIn(0, 255)
                val g = ((l - gu * u - gv * v) shr 10).coerceIn(0, 255)
                val b = ((l + bu * u) shr 10).coerceIn(0, 255)
                pixels[o++] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        slot = (slot + 1) % buffers
        val bitmap = ring[slot]?.takeIf { it.width == outW && it.height == outH && !it.isRecycled }
            ?: Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888).also {
                if (buffers == 1) ring[slot]?.recycle()
                ring[slot] = it
            }
        bitmap.setPixels(pixels, 0, outW, 0, 0, outW, outH)
        current = bitmap
    }

    private val ring = arrayOfNulls<Bitmap>(buffers.coerceAtLeast(1))
    private var slot = 0

    override fun close() {
        codec?.let {
            runCatching { it.stop() }
            it.release()
        }
        codec = null
        retriever?.release()
        retriever = null
        extractor.release()
        if (buffers == 1) current?.recycle()
        current = null
    }

    private class UnsupportedLayout : Exception()

    private companion object {
        /** Further ahead than this, seeking beats decoding through everything in between. */
        const val SEEK_AHEAD_US = 2_000_000L
        const val TIMEOUT_US = 5_000L
        const val PTS_SLACK_US = 1_000L
        /** About ten seconds of a decoder producing nothing at all. */
        const val MAX_IDLE = 2_000
    }
}

/** Longest side a frame needs to be decoded at, from its size on the output. */
internal fun clipSide(needW: Float, needH: Float): Int = ceil(max(needW, needH)).toInt().coerceIn(64, 4096)
