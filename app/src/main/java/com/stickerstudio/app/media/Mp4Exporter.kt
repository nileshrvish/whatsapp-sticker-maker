package com.stickerstudio.app.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/**
 * Encodes rendered sticker frames (+ optional AAC audio) into a square H.264 MP4.
 * This is the "sound sticker" file that WhatsApp's own sticker creator can import with its sound.
 */
object Mp4Exporter {
    private const val SIZE = 512
    private const val TIMEOUT = 10_000L

    fun export(
        frames: List<File>,
        frameMs: Int,
        background: Int,
        audio: AudioTranscoder.Encoded?,
        out: File,
        loops: Int = 1,
        onProgress: (Float) -> Unit = {},
    ) {
        val fps = (1000 / frameMs).coerceIn(1, 60)
        val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, SIZE, SIZE).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, 2_500_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        enc.start()
        val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var videoTrack = -1
        var started = false
        val info = MediaCodec.BufferInfo()
        val composed = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(composed)
        val pixels = IntArray(SIZE * SIZE)

        fun drain(endOfStream: Boolean) {
            var spins = 0
            while (true) {
                val oi = enc.dequeueOutputBuffer(info, if (endOfStream) TIMEOUT else 0)
                when {
                    oi == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (!endOfStream || ++spins > 300) return
                    }
                    oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        videoTrack = muxer.addTrack(enc.outputFormat)
                        val audioTrack = audio?.let { muxer.addTrack(it.format) }
                        muxer.start()
                        started = true
                        if (audio != null && audioTrack != null) {
                            audio.samples.forEach { (bytes, i) -> muxer.writeSampleData(audioTrack, ByteBuffer.wrap(bytes), i) }
                        }
                    }
                    oi >= 0 -> {
                        val buf = enc.getOutputBuffer(oi)!!
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                        if (info.size > 0 && started) {
                            buf.position(info.offset); buf.limit(info.offset + info.size)
                            muxer.writeSampleData(videoTrack, buf, info)
                        }
                        enc.releaseOutputBuffer(oi, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                }
            }
        }

        try {
            val total = frames.size * loops
            for (n in 0 until total) {
                val bmp = BitmapFactory.decodeFile(frames[n % frames.size].path)
                composed.eraseColor(background)
                canvas.drawBitmap(bmp, 0f, 0f, null)
                bmp.recycle()
                composed.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
                var idx: Int
                do {
                    idx = enc.dequeueInputBuffer(TIMEOUT)
                    if (idx < 0) drain(false)
                } while (idx < 0)
                val image = enc.getInputImage(idx) ?: throw IllegalStateException("Encoder gave no input image")
                fillYuv(image, pixels)
                enc.queueInputBuffer(idx, 0, SIZE * SIZE * 3 / 2, n.toLong() * frameMs * 1000, 0)
                drain(false)
                onProgress((n + 1f) / total)
            }
            var idx: Int
            do {
                idx = enc.dequeueInputBuffer(TIMEOUT)
                if (idx < 0) drain(false)
            } while (idx < 0)
            enc.queueInputBuffer(idx, 0, 0, total.toLong() * frameMs * 1000, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            drain(true)
            if (started) muxer.stop()
        } finally {
            runCatching { enc.stop() }
            enc.release()
            runCatching { muxer.release() }
        }
        if (!started) throw IllegalStateException("Video encoder produced no output")
    }

    private fun fillYuv(image: Image, argb: IntArray) {
        val planes = image.planes
        val y = planes[0]; val u = planes[1]; val v = planes[2]
        val yBuf = y.buffer; val uBuf = u.buffer; val vBuf = v.buffer
        val w = image.width; val h = image.height
        for (row in 0 until h) {
            for (col in 0 until w) {
                val c = argb[row * SIZE + col]
                val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
                val yy = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                yBuf.put(row * y.rowStride + col * y.pixelStride, yy.coerceIn(0, 255).toByte())
                if (row % 2 == 0 && col % 2 == 0) {
                    val uu = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val vv = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    uBuf.put((row / 2) * u.rowStride + (col / 2) * u.pixelStride, uu.coerceIn(0, 255).toByte())
                    vBuf.put((row / 2) * v.rowStride + (col / 2) * v.pixelStride, vv.coerceIn(0, 255).toByte())
                }
            }
        }
    }
}
