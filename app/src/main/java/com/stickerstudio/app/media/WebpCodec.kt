package com.stickerstudio.app.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Static WebP via Bitmap.compress, animated WebP via a small RIFF muxer that wraps
 * individually compressed frames (VP8/VP8L + ALPH chunks) into ANMF chunks.
 */
object WebpCodec {

    fun encodeFrame(bmp: Bitmap, quality: Int): ByteArray {
        val format = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY
        else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
        val out = ByteArrayOutputStream()
        bmp.compress(format, quality.coerceIn(1, 99), out)
        return out.toByteArray()
    }

    class Result(val bytes: ByteArray, val quality: Int, val frameStep: Int, val frames: Int)

    fun encodeStaticFit(bmp: Bitmap, maxBytes: Int): Result {
        var last: ByteArray? = null
        for (q in intArrayOf(92, 85, 78, 70, 60, 50, 40, 30, 20, 10, 5)) {
            val b = encodeFrame(bmp, q)
            last = b
            if (b.size <= maxBytes) return Result(b, q, 1, 1)
        }
        throw IllegalStateException("Could not compress sticker below ${maxBytes / 1024} KB (${last!!.size / 1024} KB)")
    }

    /**
     * Encodes PNG frame files into an animated WebP no larger than [maxBytes], lowering quality
     * first and then dropping frames (keeping total duration) until it fits.
     */
    fun encodeAnimatedFit(
        frames: List<File>,
        frameMs: Int,
        maxBytes: Int,
        onProgress: (String) -> Unit = {},
    ): Result {
        val qualities = intArrayOf(85, 72, 60, 48, 36, 26, 18, 10)
        for (step in 1..6) {
            val picked = frames.indices.filter { it % step == 0 }
            if (picked.size < 2 && step > 1) break
            // Binary search on quality for this step
            var lo = 0
            var hi = qualities.size - 1
            var best: Result? = null
            // Quick check: lowest quality must fit, otherwise go to next step
            val lowest = encode(frames, picked, frameMs, qualities.last()) { onProgress("Compressing (frame skip $step)… $it") }
            if (lowest.size > maxBytes) continue
            best = Result(lowest, qualities.last(), step, picked.size)
            while (lo < hi) {
                val mid = (lo + hi) / 2
                val q = qualities[mid]
                val b = encode(frames, picked, frameMs, q) { onProgress("Compressing at quality $q… $it") }
                if (b.size <= maxBytes) {
                    best = Result(b, q, step, picked.size)
                    hi = mid
                } else lo = mid + 1
            }
            return best!!
        }
        throw IllegalStateException("Animation is too complex to fit in ${maxBytes / 1024} KB. Try a shorter clip, lower FPS or smaller subject.")
    }

    private fun encode(frames: List<File>, picked: List<Int>, frameMs: Int, q: Int, progress: (String) -> Unit): ByteArray {
        val encoded = ArrayList<ByteArray>(picked.size)
        val opts = BitmapFactory.Options().apply { inMutable = false }
        picked.forEachIndexed { n, i ->
            val bmp = BitmapFactory.decodeFile(frames[i].path, opts)
            encoded += encodeFrame(bmp, q)
            bmp.recycle()
            if (n % 5 == 0) progress("${n * 100 / picked.size}%")
        }
        // Each kept frame lasts until the next kept frame, so the total never exceeds the original length
        val durations = picked.mapIndexed { n, i -> ((if (n + 1 < picked.size) picked[n + 1] else frames.size) - i) * frameMs }
        return mux(encoded, durations, 512, 512)
    }

    fun mux(frames: List<ByteArray>, durationsMs: List<Int>, width: Int, height: Int, loops: Int = 0): ByteArray {
        val body = ByteArrayOutputStream()
        // VP8X: flags = ANIMATION | ALPHA
        val vp8x = ByteArrayOutputStream().apply {
            write(0x10 or 0x02); write(0); write(0); write(0)
            write24(width - 1); write24(height - 1)
        }.toByteArray()
        body.writeChunk("VP8X", vp8x)
        val anim = ByteArrayOutputStream().apply {
            write(0); write(0); write(0); write(0) // background color (transparent)
            write(loops and 0xFF); write((loops shr 8) and 0xFF)
        }.toByteArray()
        body.writeChunk("ANIM", anim)
        frames.forEachIndexed { i, frame ->
            val payload = ByteArrayOutputStream()
            payload.write24(0); payload.write24(0) // x/2, y/2
            payload.write24(width - 1); payload.write24(height - 1)
            payload.write24(durationsMs[i].coerceAtLeast(8))
            payload.write(0x02) // do not blend, no disposal -> each frame fully replaces canvas
            extractImageChunks(frame).forEach { payload.write(it) }
            body.writeChunk("ANMF", payload.toByteArray())
        }
        val content = body.toByteArray()
        val out = ByteArrayOutputStream(content.size + 12)
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        out.write32(content.size + 4)
        out.write("WEBP".toByteArray(Charsets.US_ASCII))
        out.write(content)
        return out.toByteArray()
    }

    /** Returns raw ALPH / VP8 / VP8L chunks (with headers and padding) from a still WebP file. */
    private fun extractImageChunks(webp: ByteArray): List<ByteArray> {
        require(webp.size > 12 && String(webp, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                String(webp, 8, 4, Charsets.US_ASCII) == "WEBP") { "Not a WebP image" }
        val chunks = ArrayList<ByteArray>()
        var pos = 12
        while (pos + 8 <= webp.size) {
            val fourcc = String(webp, pos, 4, Charsets.US_ASCII)
            val size = (webp[pos + 4].toInt() and 0xFF) or
                    ((webp[pos + 5].toInt() and 0xFF) shl 8) or
                    ((webp[pos + 6].toInt() and 0xFF) shl 16) or
                    ((webp[pos + 7].toInt() and 0xFF) shl 24)
            val total = 8 + size + (size and 1)
            if (fourcc == "ALPH" || fourcc == "VP8 " || fourcc == "VP8L") {
                val end = minOf(pos + total, webp.size)
                val c = webp.copyOfRange(pos, end)
                chunks += if (c.size < total) c + ByteArray(total - c.size) else c
            }
            pos += total
        }
        require(chunks.isNotEmpty()) { "WebP frame has no image data" }
        return chunks
    }

    private fun ByteArrayOutputStream.write24(v: Int) {
        write(v and 0xFF); write((v shr 8) and 0xFF); write((v shr 16) and 0xFF)
    }

    private fun ByteArrayOutputStream.write32(v: Int) {
        write(v and 0xFF); write((v shr 8) and 0xFF); write((v shr 16) and 0xFF); write((v shr 24) and 0xFF)
    }

    private fun ByteArrayOutputStream.writeChunk(fourcc: String, data: ByteArray) {
        write(fourcc.toByteArray(Charsets.US_ASCII))
        write32(data.size)
        write(data)
        if (data.size % 2 == 1) write(0)
    }
}
