package com.stickerstudio.app.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.stickerstudio.app.data.PackRepository
import com.stickerstudio.app.media.AudioTranscoder
import com.stickerstudio.app.media.BackgroundRemover
import com.stickerstudio.app.media.FrameProvider
import com.stickerstudio.app.media.GifFrameProvider
import com.stickerstudio.app.media.ImageLoader
import com.stickerstudio.app.media.Mp4Exporter
import com.stickerstudio.app.media.SlideshowProvider
import com.stickerstudio.app.media.StillProvider
import com.stickerstudio.app.media.Timeline
import com.stickerstudio.app.media.VideoFrameProvider
import com.stickerstudio.app.media.WebpCodec
import com.stickerstudio.app.ui.Exporter
import com.stickerstudio.app.util.Graphemes
import com.stickerstudio.app.whatsapp.WhatsApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class Tool { MOVE, PEN, ERASER }

class EditorController(private val ctx: Context, val args: EditorArgs) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val repo = PackRepository.get(ctx)

    var comp by mutableStateOf(Composition.initial(args.kind)); private set
    private val undoStack = ArrayDeque<Composition>()
    private val redoStack = ArrayDeque<Composition>()
    private var lastCheckpoint = 0L
    var canUndo by mutableStateOf(false); private set
    var canRedo by mutableStateOf(false); private set

    var preview by mutableStateOf<ImageBitmap?>(null); private set
    var loading by mutableStateOf<String?>(null); private set
    var loadProgress by mutableFloatStateOf(0f); private set
    var message by mutableStateOf<String?>(null)
    var selectedText by mutableStateOf(comp.texts.firstOrNull()?.id)
    var tool by mutableStateOf(if (args.kind == CreateKind.DRAW) Tool.PEN else Tool.MOVE)
    var brush by mutableFloatStateOf(22f)
    var penColor by mutableIntStateOf(Color.WHITE)
    var saving by mutableStateOf(false); private set
    var saveStatus by mutableStateOf(""); private set
    var recording by mutableStateOf(false); private set
    var recordMs by mutableLongStateOf(0L); private set
    var audioPreview by mutableStateOf(true)
    var sourceDurationMs by mutableLongStateOf(0L); private set
    var videoHasAudio by mutableStateOf(false); private set
    var provider by mutableStateOf<FrameProvider?>(null); private set

    private var original: Bitmap? = null
    private var cutout: Bitmap? = null
    private var gifBytes: ByteArray? = null
    private var slides: List<Bitmap> = emptyList()
    private var slidesCut: List<Bitmap>? = null
    private var player: MediaPlayer? = null
    private var playerUri: String? = null
    private var recorder: MediaRecorder? = null
    private var recFile: File? = null
    private var recJob: Job? = null

    val frameMs get() = Timeline.frameMs(comp.anim.fps)
    val clipMs get() = (provider?.count ?: 0).toLong() * frameMs
    val selectedLayer get() = comp.texts.firstOrNull { it.id == selectedText }

    // ---------- lifecycle ----------

    fun start() {
        scope.launch {
            loading = "Loading…"
            try {
                withContext(Dispatchers.IO) { loadSources() }
            } catch (e: Exception) {
                message = "Could not open media: ${e.message}"
            }
            loading = null
            snapshotFlow { sourceKey(comp) }.distinctUntilChanged().collect { rebuildPreview() }
        }
        startPreviewLoop()
    }

    fun dispose() {
        scope.cancel()
        runCatching { player?.release() }
        runCatching { recorder?.release() }
        provider?.close()
    }

    private fun loadSources() {
        val uri = args.uris.firstOrNull()
        when (args.kind.source) {
            SourceKind.NONE -> {}
            SourceKind.IMAGE -> original = ImageLoader.load(ctx, uri!!, 1024)
            SourceKind.IMAGES -> slides = args.uris.take(20).map { ImageLoader.load(ctx, it, 512) }
            SourceKind.VIDEO -> {
                val d = VideoFrameProvider.durationMs(ctx, uri!!)
                sourceDurationMs = d
                videoHasAudio = VideoFrameProvider.hasAudio(ctx, uri)
                val len = min(d, if (args.kind.sound) 5000L else 3000L)
                var a = comp.anim.copy(trimStartMs = 0, trimEndMs = max(200, len))
                var au = comp.audio
                if (args.kind.sound && !videoHasAudio) {
                    au = au.copy(source = AudioSource.NONE)
                    message = "This video has no sound – pick music or record your voice in the Sound tab."
                }
                if (args.kind.sound) a = a.copy(fps = 10)
                comp = comp.copy(anim = a, audio = au.copy(sourceDurationMs = d))
            }
            SourceKind.GIF -> {
                val bytes = ctx.contentResolver.openInputStream(uri!!)!!.use { it.readBytes() }
                gifBytes = bytes
                val m = GifFrameProvider.decode(bytes) ?: throw IllegalArgumentException("Unsupported GIF")
                val d = max(100, m.duration()).toLong()
                sourceDurationMs = d
                comp = comp.copy(anim = comp.anim.copy(trimStartMs = 0, trimEndMs = min(d, 6000L)))
            }
        }
    }

    // ---------- providers ----------

    private data class SourceKey(
        val removeBg: Boolean, val removeBgFrames: Boolean, val trimStart: Long, val trimEnd: Long,
        val fps: Int, val speed: Float, val reverse: Boolean, val boomerang: Boolean,
        val durationMs: Int, val slideMs: Int, val crossfade: Boolean,
    )

    private fun sourceKey(c: Composition) = with(c.anim) {
        SourceKey(c.removeBg, removeBgFrames, trimStartMs, trimEndMs, fps, speed, reverse, boomerang, durationMs, slideMs, crossfade)
    }

    private var rebuildJob: Job? = null
    private fun rebuildPreview() {
        rebuildJob?.cancel()
        rebuildJob = scope.launch {
            val c = comp
            val slow = c.anim.removeBgFrames || args.kind.source == SourceKind.VIDEO || args.kind.source == SourceKind.GIF
            if (slow) { loading = if (c.anim.removeBgFrames) "Cutting out every frame…" else "Extracting frames…"; loadProgress = 0f }
            try {
                val p = withContext(Dispatchers.IO) { buildProvider(c, false) { loadProgress = it } }
                val old = provider
                provider = p
                if (old !== p) old?.close()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "Preview failed: ${e.message}"
            } finally {
                if (slow) loading = null
            }
        }
    }

    private fun stillCount(c: Composition) =
        if (!c.animated) 1 else max(2, min(c.anim.durationMs, Timeline.MAX_MS) / Timeline.frameMs(c.anim.fps))

    private fun times(c: Composition): List<Long> {
        val a = c.anim
        return Timeline.sourceTimes(a.trimStartMs, max(a.trimStartMs + 50, a.trimEndMs), a.fps, a.speed, a.reverse, a.boomerang)
    }

    private suspend fun buildProvider(c: Composition, final: Boolean, onProgress: (Float) -> Unit): FrameProvider {
        val processor: ((Bitmap) -> Bitmap)? = if (c.anim.removeBgFrames) BackgroundRemover::removeSync else null
        val maxSide = if (final) 512 else 300
        return when (args.kind.source) {
            SourceKind.NONE -> StillProvider(null, stillCount(c))
            SourceKind.IMAGE -> StillProvider(if (c.removeBg) cutout ?: original else original, stillCount(c))
            SourceKind.VIDEO -> VideoFrameProvider(ctx, args.uris.first(), times(c), maxSide, processor, !final).also {
                if (!final) it.preload(onProgress)
            }
            SourceKind.GIF -> {
                val movie = GifFrameProvider.decode(gifBytes!!)!!
                GifFrameProvider(movie, times(c), maxSide, processor, !final).also { if (!final) it.preload(onProgress) }
            }
            SourceKind.IMAGES -> {
                val imgs = if (c.anim.removeBgFrames) {
                    slidesCut ?: slides.mapIndexed { i, b ->
                        coroutineContext.ensureActive()
                        onProgress((i + 1f) / slides.size)
                        runCatching { BackgroundRemover.removeSync(b) }.getOrDefault(b)
                    }.also { slidesCut = it }
                } else slides
                SlideshowProvider(imgs, c.anim.slideMs, c.anim.crossfade, c.anim.fps)
            }
        }
    }

    // ---------- preview loop ----------

    private fun startPreviewLoop() = scope.launch(Dispatchers.Default) {
        val renderer = Renderer()
        val buffers = Array(3) { Bitmap.createBitmap(Renderer.SIZE, Renderer.SIZE, Bitmap.Config.ARGB_8888) }
        var k = 0
        var i = 0
        var lastComp: Composition? = null
        var lastProvider: FrameProvider? = null
        while (isActive) {
            val p = provider
            val c = comp
            if (p == null || saving) { delay(40); continue }
            val anim = c.animated
            if (!anim && c === lastComp && p === lastProvider) { delay(25); continue }
            val n = p.count
            if (i >= n) i = 0
            val t0 = SystemClock.uptimeMillis()
            val out = buffers[k++ % buffers.size]
            try {
                renderer.render(c, p.frame(i), i, n, anim, out)
            } catch (e: Exception) {
                delay(50); continue
            }
            val img = out.asImageBitmap()
            val first = i == 0
            withContext(Dispatchers.Main) {
                preview = img
                if (anim && first) restartAudio()
            }
            lastComp = c; lastProvider = p
            if (anim) {
                i++
                val wait = Timeline.frameMs(c.anim.fps) - (SystemClock.uptimeMillis() - t0)
                delay(max(1L, wait))
            }
        }
    }

    // ---------- undo / redo ----------

    private fun checkpoint(force: Boolean = false) {
        val now = SystemClock.uptimeMillis()
        if (force || now - lastCheckpoint > 600) {
            undoStack.addLast(comp)
            if (undoStack.size > 60) undoStack.removeFirst()
            redoStack.clear()
            canUndo = true; canRedo = false
        }
        lastCheckpoint = now
    }

    fun update(f: (Composition) -> Composition) {
        checkpoint()
        comp = f(comp)
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(comp)
        comp = prev
        lastCheckpoint = 0
        canUndo = undoStack.isNotEmpty(); canRedo = true
        if (selectedText != null && comp.texts.none { it.id == selectedText }) selectedText = null
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(comp)
        comp = next
        lastCheckpoint = 0
        canUndo = true; canRedo = redoStack.isNotEmpty()
    }

    // ---------- gestures ----------

    fun beginGesture() = checkpoint(force = true)

    fun transform(dx: Float, dy: Float, zoom: Float, rotation: Float) {
        val sel = selectedText
        comp = if (sel != null) {
            comp.copy(texts = comp.texts.map {
                if (it.id == sel) it.copy(
                    x = it.x + dx, y = it.y + dy,
                    size = (it.size * zoom).coerceIn(12f, 700f),
                    rotation = it.rotation + rotation
                ) else it
            })
        } else if (comp.hasBase) {
            val b = comp.base
            comp.copy(base = b.copy(
                offsetX = b.offsetX + dx, offsetY = b.offsetY + dy,
                scale = (b.scale * zoom).coerceIn(0.05f, 12f), rotation = b.rotation + rotation
            ))
        } else comp
        lastCheckpoint = SystemClock.uptimeMillis()
    }

    fun tapAt(x: Float, y: Float) {
        val hit = comp.texts.asReversed().firstOrNull { t ->
            val (w, h) = Renderer.measureText(t)
            val a = Math.toRadians(-t.rotation.toDouble())
            val dx = x - t.x; val dy = y - t.y
            val lx = dx * cos(a) - dy * sin(a)
            val ly = dx * sin(a) + dy * cos(a)
            abs(lx) <= w / 2 + 24 && abs(ly) <= h / 2 + 24
        }
        selectedText = hit?.id
    }

    private fun toBaseLocal(x: Float, y: Float): Pair<Float, Float> {
        val b = comp.base
        val dx = x - Renderer.C - b.offsetX
        val dy = y - Renderer.C - b.offsetY
        val a = Math.toRadians(-b.rotation.toDouble())
        val rx = (dx * cos(a) - dy * sin(a)).toFloat()
        val ry = (dx * sin(a) + dy * cos(a)).toFloat()
        return rx / (b.scale * if (b.flip) -1 else 1) to ry / b.scale
    }

    fun strokeStart(x: Float, y: Float) {
        checkpoint(force = true)
        when (tool) {
            Tool.PEN -> comp = comp.copy(penStrokes = comp.penStrokes + Stroke(floatArrayOf(x, y), penColor, brush))
            Tool.ERASER -> if (comp.hasBase) {
                val (lx, ly) = toBaseLocal(x, y)
                comp = comp.copy(base = comp.base.copy(eraseStrokes = comp.base.eraseStrokes + Stroke(floatArrayOf(lx, ly), 0, brush / comp.base.scale)))
            }
            Tool.MOVE -> {}
        }
    }

    fun strokeMove(x: Float, y: Float) {
        when (tool) {
            Tool.PEN -> {
                val last = comp.penStrokes.lastOrNull() ?: return
                comp = comp.copy(penStrokes = comp.penStrokes.dropLast(1) + Stroke(last.points + floatArrayOf(x, y), last.color, last.width))
            }
            Tool.ERASER -> {
                val last = comp.base.eraseStrokes.lastOrNull() ?: return
                val (lx, ly) = toBaseLocal(x, y)
                comp = comp.copy(base = comp.base.copy(eraseStrokes = comp.base.eraseStrokes.dropLast(1) + Stroke(last.points + floatArrayOf(lx, ly), 0, last.width)))
            }
            Tool.MOVE -> {}
        }
        lastCheckpoint = SystemClock.uptimeMillis()
    }

    // ---------- text ----------

    fun addText(text: String, emoji: Boolean) {
        val t = if (emoji) TextLayer(text = text, y = 256f, size = 220f, strokeWidth = 0f)
        else TextLayer(text = text, y = 420f, size = 76f)
        update { it.copy(texts = it.texts + t) }
        selectedText = t.id
        tool = Tool.MOVE
    }

    fun updateText(f: (TextLayer) -> TextLayer) {
        val id = selectedText ?: return
        update { c -> c.copy(texts = c.texts.map { if (it.id == id) f(it) else it }) }
    }

    fun deleteText() {
        val id = selectedText ?: return
        update { c -> c.copy(texts = c.texts.filterNot { it.id == id }) }
        selectedText = null
    }

    fun duplicateText() {
        val t = selectedLayer ?: return
        val copy = t.copy(id = System.nanoTime(), x = t.x + 24, y = t.y + 24)
        update { it.copy(texts = it.texts + copy) }
        selectedText = copy.id
    }

    // ---------- cutout ----------

    fun setRemoveBackground(on: Boolean) {
        if (!on) { update { it.copy(removeBg = false) }; return }
        val src = original ?: return
        if (cutout != null) { update { it.copy(removeBg = true) }; return }
        scope.launch {
            loading = "Removing background…"
            try {
                cutout = withContext(Dispatchers.Default) { BackgroundRemover.removeSync(src) }
                update { it.copy(removeBg = true) }
            } catch (e: Exception) {
                message = "Background removal failed: ${e.message ?: "unknown error"}. Google Play services may still be downloading the model – try again in a minute, or use the Eraser / Colour key."
            } finally {
                loading = null
            }
        }
    }

    fun autoFit(fill: Boolean) {
        val bmp: Bitmap? = when (args.kind.source) {
            SourceKind.IMAGE -> if (comp.removeBg) cutout ?: original else original
            else -> provider?.takeIf { it.count > 0 }?.frame(0)?.a
        }
        val ratio = bmp?.let { max(it.width, it.height).toFloat() / min(it.width, it.height) } ?: 1f
        update { it.copy(base = it.base.copy(offsetX = 0f, offsetY = 0f, rotation = 0f, scale = if (fill) ratio else 0.92f)) }
    }

    // ---------- audio ----------

    fun audioUri(c: Composition = comp): Uri? = when (c.audio.source) {
        AudioSource.NONE -> null
        AudioSource.ORIGINAL -> args.uris.firstOrNull()
        AudioSource.FILE, AudioSource.RECORDING -> c.audio.uri?.let(Uri::parse)
    }

    fun audioStartMs(c: Composition = comp) =
        if (c.audio.source == AudioSource.ORIGINAL) c.anim.trimStartMs + c.audio.offsetMs else c.audio.offsetMs

    private fun restartAudio() {
        val c = comp
        val uri = audioUri(c)
        if (!audioPreview || uri == null || recording || saving) {
            runCatching { if (player?.isPlaying == true) player?.pause() }
            return
        }
        try {
            if (player == null || playerUri != uri.toString()) {
                player?.release()
                player = MediaPlayer().apply { setDataSource(ctx, uri); prepare() }
                playerUri = uri.toString()
            }
            val v = c.audio.volume.coerceAtMost(1f)
            player!!.setVolume(v, v)
            player!!.seekTo(audioStartMs(c), MediaPlayer.SEEK_CLOSEST)
            player!!.start()
        } catch (e: Exception) {
            player?.release(); player = null; playerUri = null
        }
    }

    fun stopAudio() {
        runCatching { if (player?.isPlaying == true) player?.pause() }
    }

    fun setAudioSource(src: AudioSource) {
        if (src == AudioSource.ORIGINAL && !videoHasAudio) { message = "This clip has no sound track"; return }
        update {
            it.copy(audio = it.audio.copy(
                source = src, offsetMs = 0,
                uri = if (src == AudioSource.ORIGINAL || src == AudioSource.NONE) null else it.audio.uri,
                label = if (src == AudioSource.ORIGINAL) "Original video sound" else it.audio.label,
                sourceDurationMs = if (src == AudioSource.ORIGINAL) sourceDurationMs else it.audio.sourceDurationMs,
            ))
        }
        if (src == AudioSource.NONE) stopAudio()
    }

    fun setAudioFile(uri: Uri) {
        val dur = probeDuration(uri)
        val name = runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull() ?: "Audio file"
        update { it.copy(audio = it.audio.copy(source = AudioSource.FILE, uri = uri.toString(), label = name, offsetMs = 0, sourceDurationMs = dur)) }
    }

    private fun probeDuration(uri: Uri): Long {
        val m = MediaMetadataRetriever()
        return try {
            m.setDataSource(ctx, uri)
            m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (e: Exception) {
            0L
        } finally {
            m.release()
        }
    }

    fun startRecording() {
        try {
            stopAudio()
            val f = File(ctx.cacheDir, "voice_${System.currentTimeMillis()}.m4a")
            @Suppress("DEPRECATION")
            val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else MediaRecorder()
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(44100)
            r.setAudioEncodingBitRate(128_000)
            r.setAudioChannels(1)
            r.setMaxDuration(Timeline.MAX_MS)
            r.setOutputFile(f.path)
            r.setOnInfoListener { _, what, _ ->
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) scope.launch { stopRecording() }
            }
            r.prepare()
            r.start()
            recorder = r; recFile = f; recording = true; recordMs = 0
            recJob = scope.launch {
                val t0 = SystemClock.uptimeMillis()
                while (isActive && recording) { recordMs = SystemClock.uptimeMillis() - t0; delay(100) }
            }
        } catch (e: Exception) {
            message = "Could not start recording: ${e.message}"
            recorder?.release(); recorder = null; recording = false
        }
    }

    fun stopRecording() {
        if (!recording) return
        recording = false
        recJob?.cancel()
        runCatching { recorder?.stop() }
        recorder?.release(); recorder = null
        val f = recFile ?: return
        if (f.length() > 0) {
            val uri = Uri.fromFile(f)
            val dur = probeDuration(uri)
            update { it.copy(audio = it.audio.copy(source = AudioSource.RECORDING, uri = uri.toString(), label = "Voice recording", offsetMs = 0, sourceDurationMs = dur)) }
        } else message = "Recording was empty"
    }

    // ---------- save ----------

    fun save(onSaved: (String) -> Unit) {
        if (saving) return
        val emojis = Graphemes.emojis(comp.emojis)
        if (emojis.isEmpty() || emojis.size > WhatsApp.MAX_EMOJIS) {
            message = "Add 1–3 emojis in the Info tab (WhatsApp uses them for sticker search)"; return
        }
        val a11yMax = if (comp.animated) WhatsApp.A11Y_ANIMATED_MAX else WhatsApp.A11Y_STATIC_MAX
        if (comp.accessibilityText.length > a11yMax) { message = "Description is longer than $a11yMax characters"; return }
        if (recording) stopRecording()
        stopAudio()
        saving = true
        scope.launch {
            try {
                val msg = withContext(Dispatchers.Default) { export(comp, emojis) }
                onSaved(msg)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "Save failed: ${e.message}"
            } finally {
                saving = false
            }
        }
    }

    private suspend fun status(s: String) = withContext(Dispatchers.Main) { saveStatus = s }

    private suspend fun export(c: Composition, emojis: List<String>): String {
        status("Preparing…")
        val provider = buildProvider(c, true) {}
        try {
            val r = Renderer()
            val bmp = Bitmap.createBitmap(Renderer.SIZE, Renderer.SIZE, Bitmap.Config.ARGB_8888)
            if (!c.animated) {
                r.render(c, provider.frame(0), 0, 1, false, bmp)
                status("Compressing…")
                val res = WebpCodec.encodeStaticFit(bmp, WhatsApp.STATIC_MAX_BYTES - 512)
                repo.addSticker(args.packId, res.bytes, emojis, c.accessibilityText, bmp, null, null)
                return "Sticker saved · ${res.bytes.size / 1024} KB"
            }
            val n = max(2, provider.count)
            val fMs = Timeline.frameMs(c.anim.fps)
            val dir = File(ctx.cacheDir, "render_${System.currentTimeMillis()}").apply { mkdirs() }
            try {
                val files = ArrayList<File>(n)
                var tray: Bitmap? = null
                for (i in 0 until n) {
                    coroutineContext.ensureActive()
                    status("Rendering frame ${i + 1} / $n")
                    r.render(c, provider.frame(i % provider.count), i, n, true, bmp)
                    val f = File(dir, "f$i.png")
                    f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    files += f
                    if (i == n / 2) tray = bmp.copy(Bitmap.Config.ARGB_8888, false)
                }
                val res = WebpCodec.encodeAnimatedFit(files, fMs, WhatsApp.ANIMATED_MAX_BYTES - 2048) {
                    scope.launch { saveStatus = it }
                }
                var video: File? = null
                var audio: File? = null
                val au = audioUri(c)
                if (au != null) {
                    status("Mixing sound…")
                    val clip = n.toLong() * fMs
                    val pcm = AudioTranscoder.decodePcm(ctx, au, audioStartMs(c), clip)
                    val enc = AudioTranscoder.encodeAac(pcm, c.audio.volume, if (c.audio.fadeIn) 300 else 0, if (c.audio.fadeOut) 350 else 0)
                    audio = File(dir, "sound.m4a").also { AudioTranscoder.writeM4a(enc, it) }
                    status("Encoding sound sticker video…")
                    video = File(dir, "sound.mp4")
                    Mp4Exporter.export(files, fMs, c.audio.videoBackground, enc, video) {}
                }
                val sticker = repo.addSticker(args.packId, res.bytes, emojis, c.accessibilityText, tray, video, audio)
                if (sticker.soundVideo != null) {
                    status("Saving sound clip to gallery…")
                    val where = runCatching {
                        Exporter.saveSoundClipOnce(ctx, "${args.packId}/${sticker.file}", repo.file(args.packId, sticker.soundVideo))
                    }.getOrNull()
                    return if (where != null) "🔊 Saved! Sound clip is in $where – in WhatsApp: stickers → Create → pick it to send WITH sound"
                    else "🔊 Sticker saved – tap it and use “Send with sound”"
                }
                val fpsUsed = 1000 / (fMs * res.frameStep)
                return "Animated sticker saved · ${res.bytes.size / 1024} KB · ${res.frames} frames @ ~$fpsUsed fps"
            } finally {
                dir.deleteRecursively()
            }
        } finally {
            provider.close()
        }
    }
}
