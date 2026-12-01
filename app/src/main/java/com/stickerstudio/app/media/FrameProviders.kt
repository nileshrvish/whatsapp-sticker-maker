package com.stickerstudio.app.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.yield
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class SourceFrame(val a: Bitmap?, val b: Bitmap? = null, val mix: Float = 0f)

interface FrameProvider {
    val count: Int
    fun frame(i: Int): SourceFrame
    fun close() {}
}

object Timeline {
    const val MAX_MS = 10_000

    fun frameMs(fps: Int) = (1000f / fps).roundToInt().coerceAtLeast(8)
    fun maxFrames(fps: Int) = MAX_MS / frameMs(fps)

    /** Source timestamps (ms) for each output frame of a clip. */
    fun sourceTimes(
        trimStart: Long, trimEnd: Long, fps: Int, speed: Float,
        reverse: Boolean, boomerang: Boolean,
    ): List<Long> {
        val dur = frameMs(fps)
        val outLen = (trimEnd - trimStart) / speed
        val n = max(1, (outLen / dur).toInt())
        var times = (0 until n).map { trimStart + (it * dur * speed).toLong() }
        if (reverse) times = times.reversed()
        if (boomerang && times.size > 2) times = times + times.reversed().subList(1, times.size - 1)
        return times.take(maxFrames(fps))
    }
}

/** Single bitmap (or nothing) repeated for [count] frames. */
class StillProvider(private val bitmap: Bitmap?, override val count: Int) : FrameProvider {
    private val f = SourceFrame(bitmap)
    override fun frame(i: Int) = f
}

class VideoFrameProvider(
    context: Context,
    uri: Uri,
    private val times: List<Long>,
    private val maxSide: Int,
    private val processor: ((Bitmap) -> Bitmap)?,
    private val cacheFrames: Boolean,
) : FrameProvider {
    private val mmr = MediaMetadataRetriever().apply { setDataSource(context, uri) }
    private val cache = arrayOfNulls<Bitmap>(times.size)
    private var last: Bitmap? = null
    override val count get() = times.size

    suspend fun preload(onProgress: (Float) -> Unit) {
        for (i in times.indices) {
            yield()
            frame(i)
            onProgress((i + 1f) / times.size)
        }
    }

    @Synchronized
    override fun frame(i: Int): SourceFrame {
        cache[i]?.let { return SourceFrame(it) }
        var bmp = mmr.getScaledFrameAtTime(
            times[i] * 1000, MediaMetadataRetriever.OPTION_CLOSEST, maxSide, maxSide
        ) ?: last
        val proc = processor
        if (bmp != null && proc != null && bmp !== last) { val raw: Bitmap = bmp; bmp = runCatching { proc(raw) }.getOrDefault(raw) }
        last = bmp
        if (cacheFrames) cache[i] = bmp
        return SourceFrame(bmp)
    }

    override fun close() {
        runCatching { mmr.release() }
    }

    companion object {
        fun durationMs(context: Context, uri: Uri): Long {
            val m = MediaMetadataRetriever()
            return try {
                m.setDataSource(context, uri)
                m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            } finally {
                m.release()
            }
        }

        fun hasAudio(context: Context, uri: Uri): Boolean {
            val m = MediaMetadataRetriever()
            return try {
                m.setDataSource(context, uri)
                m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
            } catch (e: Exception) {
                false
            } finally {
                m.release()
            }
        }
    }
}

@Suppress("DEPRECATION")
class GifFrameProvider(
    private val movie: android.graphics.Movie,
    private val times: List<Long>,
    maxSide: Int,
    private val processor: ((Bitmap) -> Bitmap)?,
    private val cacheFrames: Boolean,
) : FrameProvider {
    private val scale = min(1f, maxSide.toFloat() / max(movie.width(), movie.height()))
    private val w = max(1, (movie.width() * scale).roundToInt())
    private val h = max(1, (movie.height() * scale).roundToInt())
    private val duration = max(1, movie.duration())
    private val cache = arrayOfNulls<Bitmap>(times.size)
    override val count get() = times.size

    suspend fun preload(onProgress: (Float) -> Unit) {
        for (i in times.indices) {
            yield(); frame(i); onProgress((i + 1f) / times.size)
        }
    }

    @Synchronized
    override fun frame(i: Int): SourceFrame {
        cache[i]?.let { return SourceFrame(it) }
        movie.setTime((times[i] % duration).toInt())
        var bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(scale, scale)
        movie.draw(c, 0f, 0f)
        val proc = processor
        if (proc != null) { val raw = bmp; bmp = runCatching { proc(raw) }.getOrDefault(raw) }
        if (cacheFrames) cache[i] = bmp
        return SourceFrame(bmp)
    }

    companion object {
        fun decode(bytes: ByteArray): android.graphics.Movie? =
            android.graphics.Movie.decodeByteArray(bytes, 0, bytes.size)
    }
}

class SlideshowProvider(
    private val images: List<Bitmap>,
    private val slideMs: Int,
    private val crossfade: Boolean,
    fps: Int,
) : FrameProvider {
    private val frameMs = Timeline.frameMs(fps)
    override val count = min(Timeline.maxFrames(fps), max(2, images.size * slideMs / frameMs))
    private val fadeMs = min(300, slideMs / 2)

    override fun frame(i: Int): SourceFrame {
        if (images.isEmpty()) return SourceFrame(null)
        val t = i * frameMs
        val idx = (t / slideMs) % images.size
        val within = t % slideMs
        if (crossfade && images.size > 1 && within > slideMs - fadeMs) {
            val mix = (within - (slideMs - fadeMs)).toFloat() / fadeMs
            return SourceFrame(images[idx], images[(idx + 1) % images.size], mix)
        }
        return SourceFrame(images[idx])
    }
}

object ImageLoader {
    fun load(context: Context, uri: Uri, maxSide: Int): Bitmap {
        val src = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(src) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            d.isMutableRequired = false
            val s = min(1f, maxSide.toFloat() / max(info.size.width, info.size.height))
            if (s < 1f) d.setTargetSize(
                max(1, (info.size.width * s).roundToInt()),
                max(1, (info.size.height * s).roundToInt())
            )
        }
    }
}
