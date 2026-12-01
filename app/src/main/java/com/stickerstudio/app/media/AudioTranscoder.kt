package com.stickerstudio.app.media

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/** Decodes any Android-supported audio (or the audio track of a video) and re-encodes a trimmed AAC clip. */
object AudioTranscoder {

    class Pcm(val samples: ShortArray, val sampleRate: Int, val channels: Int) {
        val durationMs get() = samples.size.toLong() * 1000 / (sampleRate * channels)
    }

    class Encoded(val format: MediaFormat, val samples: List<Pair<ByteArray, MediaCodec.BufferInfo>>)

    private const val TIMEOUT = 10_000L

    fun decodePcm(context: Context, uri: Uri, startMs: Long, durationMs: Long): Pcm {
        val ex = MediaExtractor()
        ex.setDataSource(context, uri, null)
        try {
            val track = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IllegalStateException("No audio track found")
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            val mime = fmt.getString(MediaFormat.KEY_MIME)!!
            val startUs = startMs * 1000
            val endUs = startUs + durationMs * 1000
            ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val dec = MediaCodec.createDecoderByType(mime)
            dec.configure(fmt, null, null, 0)
            dec.start()
            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var inCh = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var floatPcm = false
            var out = ShortArray(0)
            var outLen = 0
            var maxFrames = Long.MAX_VALUE
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            try {
                while (!outputDone) {
                    if (!inputDone) {
                        val idx = dec.dequeueInputBuffer(TIMEOUT)
                        if (idx >= 0) {
                            val buf = dec.getInputBuffer(idx)!!
                            val size = ex.readSampleData(buf, 0)
                            if (size < 0 || ex.sampleTime > endUs) {
                                dec.queueInputBuffer(idx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                dec.queueInputBuffer(idx, 0, size, ex.sampleTime, 0)
                                ex.advance()
                            }
                        }
                    }
                    val oi = dec.dequeueOutputBuffer(info, TIMEOUT)
                    when {
                        oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val of = dec.outputFormat
                            rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            inCh = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            floatPcm = of.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                                    of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        }
                        oi >= 0 -> {
                            if (maxFrames == Long.MAX_VALUE) maxFrames = durationMs * rate / 1000
                            val buf = dec.getOutputBuffer(oi)!!
                            if (info.size > 0) {
                                buf.position(info.offset); buf.limit(info.offset + info.size)
                                val bytesPerSample = if (floatPcm) 4 else 2
                                val frames = info.size / (bytesPerSample * inCh)
                                val skip = if (info.presentationTimeUs < startUs)
                                    ((startUs - info.presentationTimeUs) * rate / 1_000_000).toInt() else 0
                                val outCh = min(inCh, 2)
                                val have = outLen / outCh
                                val take = min(frames - skip, (maxFrames - have).toInt())
                                if (take > 0) {
                                    if (out.size < outLen + take * outCh) out = out.copyOf(maxOf(out.size * 2, outLen + take * outCh))
                                    val ord = buf.order(ByteOrder.nativeOrder())
                                    for (f in skip until skip + take) for (c in 0 until outCh) {
                                        val pos = info.offset + (f * inCh + c) * bytesPerSample
                                        out[outLen++] = if (floatPcm) {
                                            (ord.getFloat(pos).coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                                        } else ord.getShort(pos)
                                    }
                                }
                                if (outLen / outCh >= maxFrames) outputDone = true
                            }
                            dec.releaseOutputBuffer(oi, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        }
                    }
                }
            } finally {
                runCatching { dec.stop() }
                dec.release()
            }
            if (outLen == 0) throw IllegalStateException("Audio clip is empty at this position")
            return Pcm(out.copyOf(outLen), rate, min(inCh, 2))
        } finally {
            ex.release()
        }
    }

    fun encodeAac(pcm: Pcm, volume: Float, fadeInMs: Int, fadeOutMs: Int): Encoded {
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, pcm.sampleRate, pcm.channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 32 * 1024)
        }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        enc.start()
        val totalFrames = pcm.samples.size / pcm.channels
        val fadeIn = fadeInMs.toLong() * pcm.sampleRate / 1000
        val fadeOut = fadeOutMs.toLong() * pcm.sampleRate / 1000
        val samples = ArrayList<Pair<ByteArray, MediaCodec.BufferInfo>>()
        var outFormat: MediaFormat? = null
        var frameCursor = 0
        var inputDone = false
        val info = MediaCodec.BufferInfo()
        try {
            while (true) {
                if (!inputDone) {
                    val idx = enc.dequeueInputBuffer(TIMEOUT)
                    if (idx >= 0) {
                        val buf = enc.getInputBuffer(idx)!!.order(ByteOrder.nativeOrder())
                        buf.clear()
                        val maxFrames = min(1024, buf.capacity() / (2 * pcm.channels))
                        val n = min(maxFrames, totalFrames - frameCursor)
                        val pts = frameCursor.toLong() * 1_000_000 / pcm.sampleRate
                        if (n <= 0) {
                            enc.queueInputBuffer(idx, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            for (f in frameCursor until frameCursor + n) {
                                var g = volume
                                if (fadeIn > 0 && f < fadeIn) g *= f.toFloat() / fadeIn
                                val fromEnd = totalFrames - f
                                if (fadeOut > 0 && fromEnd < fadeOut) g *= fromEnd.toFloat() / fadeOut
                                for (c in 0 until pcm.channels) {
                                    val v = (pcm.samples[f * pcm.channels + c] * g).toInt().coerceIn(-32768, 32767)
                                    buf.putShort(v.toShort())
                                }
                            }
                            enc.queueInputBuffer(idx, 0, n * 2 * pcm.channels, pts, 0)
                            frameCursor += n
                        }
                    }
                }
                val oi = enc.dequeueOutputBuffer(info, TIMEOUT)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    outFormat = enc.outputFormat
                } else if (oi >= 0) {
                    val buf = enc.getOutputBuffer(oi)!!
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        val bytes = ByteArray(info.size)
                        buf.position(info.offset); buf.get(bytes)
                        val copy = MediaCodec.BufferInfo().apply {
                            set(0, info.size, info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv())
                        }
                        samples += bytes to copy
                    }
                    enc.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } finally {
            runCatching { enc.stop() }
            enc.release()
        }
        return Encoded(outFormat ?: throw IllegalStateException("AAC encoder gave no format"), samples)
    }

    /** Writes an audio-only .m4a file. */
    fun writeM4a(encoded: Encoded, file: File) {
        val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val t = muxer.addTrack(encoded.format)
            muxer.start()
            encoded.samples.forEach { (bytes, info) -> muxer.writeSampleData(t, ByteBuffer.wrap(bytes), info) }
            muxer.stop()
        } finally {
            muxer.release()
        }
    }
}
