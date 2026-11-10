package it.triplette.polygenscroll.export

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * One sound under a video panel: `file` plays from `beginUs`, and on reaching `windowEndUs` goes
 * back to `windowStartUs`. That covers a trimmed clip looping and a soundtrack wrapping round.
 */
internal data class AudioPart(
    val file: File,
    val windowStartUs: Long,
    val windowEndUs: Long,
    val beginUs: Long,
    val gain: Float,
)

/** AAC ready for the muxer: its format, with the codec setup, and every encoded packet. */
internal class EncodedAudio(val format: MediaFormat, val packets: List<Packet>) {
    class Packet(val data: ByteArray, val timeUs: Long, val flags: Int)
}

/**
 * Mixes the sounds under a panel into stereo at [RATE] and encodes them as AAC. Each source is
 * decoded by the system, resampled to one rate and laid into a float buffer; if the sum would
 * clip, the whole mix is turned down to fit rather than distorting.
 */
internal object AudioMix {
    const val RATE = 48_000
    private const val BIT_RATE = 160_000
    private const val TIMEOUT_US = 10_000L
    private const val MAX_IDLE = 1_000

    /** Whether the file has a sound track the phone can decode. */
    fun hasAudio(file: File): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.path)
            audioTrack(extractor) >= 0
        } catch (_: Exception) {
            false
        } finally {
            extractor.release()
        }
    }

    private fun audioTrack(extractor: MediaExtractor): Int = (0 until extractor.trackCount).firstOrNull {
        extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
    } ?: -1

    /** Interleaved stereo for `durationUs`, or null when none of the parts had any sound. */
    fun mix(parts: List<AudioPart>, durationUs: Long): FloatArray? {
        val frames = framesIn(durationUs)
        val out = FloatArray(frames * 2)
        var any = false
        for (part in parts) {
            val window = part.windowEndUs - part.windowStartUs
            if (window <= 0) continue
            var at = 0
            var from = part.beginUs.coerceIn(part.windowStartUs, part.windowEndUs - 1)
            while (at < frames) {
                val wanted = durationUs * (frames - at) / frames
                val to = min(part.windowEndUs, from + wanted)
                val got = decodeInto(part.file, from, to, part.gain, out, at)
                if (got <= 0) break
                any = true
                at += got
                from = part.windowStartUs
            }
        }
        if (!any) return null
        var peak = 0f
        for (v in out) peak = max(peak, abs(v))
        if (peak > 1f) for (i in out.indices) out[i] /= peak
        return out
    }

    fun framesIn(durationUs: Long): Int = ceil(durationUs * RATE / 1_000_000.0).toInt().coerceAtLeast(1)

    /**
     * Adds `fromUs`..`toUs` of the file into `out` from frame `at`, resampled to [RATE] stereo.
     * Returns how many output frames that span covers (0 if it had no sound).
     */
    private fun decodeInto(file: File, fromUs: Long, toUs: Long, gain: Float, out: FloatArray, at: Int): Int {
        val outFrames = out.size / 2
        val span = min(framesIn(toUs - fromUs), outFrames - at)
        if (span <= 0) return 0
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.path)
            val track = audioTrack(extractor)
            if (track < 0) return 0
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var floats = false
            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()
            extractor.seekTo(fromUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            // Linear resampling: each output frame sits between the two input frames around it.
            var havePrev = false
            var prevPos = 0.0
            var prevL = 0f
            var prevR = 0f
            var written = 0
            var inputDone = false
            var idle = 0
            val info = MediaCodec.BufferInfo()
            while (true) {
                if (!inputDone) {
                    val index = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (index >= 0) {
                        val buffer = decoder.getInputBuffer(index)!!
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0 || extractor.sampleTime > toUs + 100_000) {
                            decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val index = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = decoder.outputFormat
                        rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        floats = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    }
                    index >= 0 -> {
                        idle = 0
                        val end = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        val buffer = decoder.getOutputBuffer(index)!!.order(ByteOrder.LITTLE_ENDIAN)
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        val step = channels.coerceAtLeast(1) * (if (floats) 4 else 2)
                        val n = info.size / step
                        var done = false
                        for (i in 0 until n) {
                            val l = sample(buffer, floats)
                            val r = if (channels > 1) sample(buffer, floats) else l
                            for (c in 2 until channels) sample(buffer, floats)
                            val tUs = info.presentationTimeUs + i * 1_000_000L / rate
                            val pos = (tUs - fromUs) * RATE / 1_000_000.0
                            if (havePrev && pos > prevPos) {
                                var k = max(0.0, floor(prevPos) + 1).toInt()
                                while (k <= pos && k < span) {
                                    val f = ((k - prevPos) / (pos - prevPos)).toFloat()
                                    val o = (at + k) * 2
                                    out[o] += gain * (prevL + (l - prevL) * f)
                                    out[o + 1] += gain * (prevR + (r - prevR) * f)
                                    written = max(written, k + 1)
                                    k++
                                }
                            }
                            havePrev = true
                            prevPos = pos
                            prevL = l
                            prevR = r
                            if (pos >= span) {
                                done = true
                                break
                            }
                        }
                        decoder.releaseOutputBuffer(index, false)
                        if (done || end) break
                    }
                    else -> if (++idle > MAX_IDLE) error("The audio decoder stopped responding")
                }
            }
            // A source that ends early leaves silence; the span still counts, so a loop restarts on time.
            return if (written > 0) span else 0
        } catch (_: Exception) {
            // A sound the phone can't decode is left out rather than failing the whole export.
            return 0
        } finally {
            codec?.let {
                runCatching { it.stop() }
                it.release()
            }
            extractor.release()
        }
    }

    private fun sample(buffer: ByteBuffer, floats: Boolean): Float =
        if (floats) buffer.float else buffer.short / 32768f

    fun encode(pcm: FloatArray): EncodedAudio {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val frames = pcm.size / 2
            val packets = ArrayList<EncodedAudio.Packet>()
            var outFormat: MediaFormat? = null
            var fed = 0
            var inputDone = false
            var idle = 0
            val info = MediaCodec.BufferInfo()
            while (true) {
                if (!inputDone) {
                    val index = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (index >= 0) {
                        val buffer = codec.getInputBuffer(index)!!.order(ByteOrder.LITTLE_ENDIAN)
                        buffer.clear()
                        val n = min(buffer.capacity() / 4, frames - fed)
                        val timeUs = fed * 1_000_000L / RATE
                        if (n <= 0) {
                            codec.queueInputBuffer(index, 0, 0, timeUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            for (i in fed * 2 until (fed + n) * 2) {
                                buffer.putShort((pcm[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort())
                            }
                            codec.queueInputBuffer(index, 0, n * 4, timeUs, 0)
                            fed += n
                        }
                    }
                }
                val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> outFormat = codec.outputFormat
                    index >= 0 -> {
                        idle = 0
                        val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (!config && info.size > 0) {
                            val buffer = codec.getOutputBuffer(index)!!
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            val data = ByteArray(info.size).also { buffer.get(it) }
                            packets += EncodedAudio.Packet(data, info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv())
                        }
                        codec.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                    else -> if (++idle > MAX_IDLE) error("The audio encoder never finished")
                }
            }
            return EncodedAudio(outFormat ?: error("The audio encoder gave no format"), packets)
        } finally {
            runCatching { codec.stop() }
            codec.release()
        }
    }
}
