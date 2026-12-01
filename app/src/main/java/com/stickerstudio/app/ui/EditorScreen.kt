package com.stickerstudio.app.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.stickerstudio.app.editor.AudioSource
import com.stickerstudio.app.editor.CreateKind
import com.stickerstudio.app.editor.EditorArgs
import com.stickerstudio.app.editor.EditorController
import com.stickerstudio.app.editor.FilterPreset
import com.stickerstudio.app.editor.FontChoice
import com.stickerstudio.app.editor.Motion
import com.stickerstudio.app.editor.Shape
import com.stickerstudio.app.editor.SourceKind
import com.stickerstudio.app.editor.TextMotion
import com.stickerstudio.app.editor.Tool
import com.stickerstudio.app.media.Timeline
import com.stickerstudio.app.util.Graphemes
import com.stickerstudio.app.whatsapp.WhatsApp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class Tab(val label: String) {
    TIMING("Timing"), MOTION("Motion"), SOUND("Sound 🔊"), ADJUST("Adjust"), CUTOUT("Cut-out"),
    STYLE("Style"), TEXT("Text"), DRAW("Draw"), INFO("Emoji & info")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(args: EditorArgs, onClose: (String?) -> Unit) {
    val context = LocalContext.current
    val ctl = remember(args) { EditorController(context.applicationContext, args) }
    DisposableEffect(ctl) {
        ctl.start()
        onDispose { ctl.dispose() }
    }
    val c = ctl.comp
    val kind = args.kind
    val tabs = remember(kind) {
        buildList {
            if (kind.animated) add(Tab.TIMING)
            if (kind.animated && kind.source != SourceKind.NONE) add(Tab.MOTION)
            if (kind.animated) add(Tab.SOUND)
            if (kind.source != SourceKind.NONE) { add(Tab.CUTOUT); add(Tab.ADJUST) }
            add(Tab.STYLE); add(Tab.TEXT); add(Tab.DRAW); add(Tab.INFO)
        }.let { list ->
            val first = when {
                kind.sound -> Tab.SOUND
                kind.source == SourceKind.NONE && kind != CreateKind.DRAW -> Tab.TEXT
                kind == CreateKind.DRAW -> Tab.DRAW
                kind == CreateKind.PHOTO -> Tab.CUTOUT
                kind == CreateKind.ANIMATED_PHOTO -> Tab.MOTION
                else -> list.first()
            }
            listOf(first) + (list - first)
        }
    }
    var tab by remember { mutableIntStateOf(0) }
    val snack = remember { SnackbarHostState() }
    var confirmExit by remember { mutableStateOf(false) }
    var textDialog by remember { mutableStateOf<String?>(null) } // null = closed, "" new, else edit
    var editingExisting by remember { mutableStateOf(false) }
    var emojiPicker by remember { mutableStateOf(false) }

    LaunchedEffect(ctl.message) {
        ctl.message?.let { snack.showSnackbar(it); ctl.message = null }
    }
    BackHandler { if (!ctl.saving) confirmExit = true }

    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = { confirmExit = true }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                title = { Text(kind.title, maxLines = 1, style = MaterialTheme.typography.titleMedium) },
                actions = {
                    IconButton(onClick = ctl::undo, enabled = ctl.canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo") }
                    IconButton(onClick = ctl::redo, enabled = ctl.canRedo) { Icon(Icons.AutoMirrored.Filled.Redo, "Redo") }
                    Button(
                        onClick = { ctl.save { msg -> onClose(msg) } },
                        enabled = !ctl.saving && ctl.loading == null,
                        modifier = Modifier.padding(end = 8.dp)
                    ) { Text("Save") }
                }
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            // ---------- canvas ----------
            Box(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier.widthIn(max = 360.dp).fillMaxWidth().aspectRatio(1f)
                        .clip(RoundedCornerShape(12.dp))
                ) {
                    Checkerboard(Modifier.fillMaxSize())
                    ctl.preview?.let {
                        Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    }
                    Box(Modifier.fillMaxSize().pointerInput(ctl) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val k = 512f / size.width
                            if (ctl.tool != Tool.MOVE) {
                                ctl.strokeStart(down.position.x * k, down.position.y * k)
                                do {
                                    val ev = awaitPointerEvent()
                                    val ch = ev.changes.first()
                                    if (ch.pressed && ch.positionChanged()) {
                                        ctl.strokeMove(ch.position.x * k, ch.position.y * k)
                                        ch.consume()
                                    }
                                } while (ev.changes.any { it.pressed })
                            } else {
                                var moved = 0f
                                var started = false
                                do {
                                    val ev = awaitPointerEvent()
                                    val zoom = ev.calculateZoom()
                                    val pan = ev.calculatePan()
                                    val rot = ev.calculateRotation()
                                    moved += pan.getDistance() + abs(zoom - 1f) * 200f + abs(rot)
                                    if (moved > 8f && (zoom != 1f || pan != Offset.Zero || rot != 0f)) {
                                        if (!started) { ctl.beginGesture(); started = true }
                                        ctl.transform(pan.x * k, pan.y * k, zoom, rot)
                                    }
                                    ev.changes.forEach { if (it.positionChanged()) it.consume() }
                                } while (ev.changes.any { it.pressed })
                                if (moved <= 8f) ctl.tapAt(down.position.x * k, down.position.y * k)
                            }
                        }
                    })
                    ctl.loading?.let { msg ->
                        Column(
                            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator()
                            Gap(12)
                            Text(msg, color = Color.White)
                            if (ctl.loadProgress > 0f) {
                                Gap(8)
                                LinearProgressIndicator(progress = { ctl.loadProgress }, modifier = Modifier.padding(horizontal = 40.dp))
                            }
                        }
                    }
                }
            }
            // ---------- layer chips ----------
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (c.hasBase) FilterChip(
                    selected = ctl.selectedText == null && ctl.tool == Tool.MOVE,
                    onClick = { ctl.selectedText = null; ctl.tool = Tool.MOVE },
                    label = { Text(if (kind.source == SourceKind.VIDEO || kind.source == SourceKind.GIF) "🎬 Clip" else "🖼 Image") }
                )
                c.texts.forEach { t ->
                    FilterChip(
                        selected = ctl.selectedText == t.id && ctl.tool == Tool.MOVE,
                        onClick = { ctl.selectedText = t.id; ctl.tool = Tool.MOVE },
                        label = { Text(t.text.replace('\n', ' ').take(10).ifBlank { "Text" }) }
                    )
                }
                AssistChip(onClick = { editingExisting = false; textDialog = "" }, label = { Text("Text") },
                    leadingIcon = { Icon(Icons.Default.TextFields, null, Modifier.size(18.dp)) })
                AssistChip(onClick = { emojiPicker = true }, label = { Text("Emoji") },
                    leadingIcon = { Icon(Icons.Default.EmojiEmotions, null, Modifier.size(18.dp)) })
            }
            Hint(
                when (ctl.tool) {
                    Tool.PEN -> "  Draw with one finger"
                    Tool.ERASER -> "  Rub to erase parts of the image"
                    Tool.MOVE -> "  Drag · pinch · twist the selected layer. Tap text to select it."
                }
            )
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp) {
                tabs.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t.label) }) }
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                when (tabs[tab]) {
                    Tab.TIMING -> TimingTab(ctl)
                    Tab.MOTION -> MotionTab(ctl)
                    Tab.SOUND -> SoundTab(ctl)
                    Tab.ADJUST -> AdjustTab(ctl)
                    Tab.CUTOUT -> CutoutTab(ctl)
                    Tab.STYLE -> StyleTab(ctl)
                    Tab.TEXT -> TextTab(ctl, onAdd = { editingExisting = false; textDialog = "" },
                        onEdit = { editingExisting = true; textDialog = ctl.selectedLayer?.text ?: "" },
                        onEmoji = { emojiPicker = true })
                    Tab.DRAW -> DrawTab(ctl)
                    Tab.INFO -> InfoTab(ctl)
                }
                Gap(40)
            }
        }
    }

    textDialog?.let { initial ->
        TextInputDialog(initial, onDismiss = { textDialog = null }) { value ->
            if (value.isNotBlank()) {
                if (editingExisting) ctl.updateText { it.copy(text = value) } else ctl.addText(value, false)
            }
            textDialog = null
        }
    }
    if (emojiPicker) EmojiPickerDialog(onDismiss = { emojiPicker = false }) {
        ctl.addText(it, true); emojiPicker = false
    }
    if (confirmExit) AlertDialog(
        onDismissRequest = { confirmExit = false },
        title = { Text("Discard this sticker?") },
        text = { Text("Your edits will be lost.") },
        confirmButton = { TextButton(onClick = { confirmExit = false; onClose(null) }) { Text("Discard") } },
        dismissButton = { TextButton(onClick = { confirmExit = false }) { Text("Keep editing") } }
    )
    if (ctl.saving) Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
        Card {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                Gap(16)
                Text("Creating sticker…", fontWeight = FontWeight.Bold)
                Gap(6)
                Text(ctl.saveStatus, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun TextInputDialog(initial: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.isEmpty()) "Add text" else "Edit text") },
        text = {
            Column {
                OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), minLines = 2, maxLines = 5,
                    keyboardOptions = KeyboardOptions.Default, placeholder = { Text("Type something…") })
                Gap(8)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    QuickEmojis.take(40).forEach { e ->
                        Text(e, fontSize = 24.sp, modifier = Modifier.clickable { value += e }.padding(4.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(value) }) { Text("Done") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// ----------------------------------------------------------------------------------------------
// Tabs
// ----------------------------------------------------------------------------------------------

private fun fmtMs(ms: Long) = "%.1fs".format(ms / 1000f)

@Composable
private fun TimingTab(ctl: EditorController) {
    val c = ctl.comp
    val a = c.anim
    val src = ctl.args.kind.source
    if (src == SourceKind.VIDEO || src == SourceKind.GIF) {
        val dur = max(ctl.sourceDurationMs, 500L).toFloat()
        var range by remember(a.trimStartMs, a.trimEndMs) { mutableStateOf(a.trimStartMs.toFloat()..a.trimEndMs.toFloat()) }
        val maxSpan = Timeline.MAX_MS * a.speed / (if (a.boomerang) 2 else 1)
        SectionLabel("Trim clip")
        Text("${fmtMs(range.start.toLong())} → ${fmtMs(range.endInclusive.toLong())}  (source ${fmtMs(dur.toLong())})",
            style = MaterialTheme.typography.bodySmall)
        RangeSlider(
            value = range,
            onValueChange = { r ->
                var s = r.start; var e = r.endInclusive
                if (e - s > maxSpan) { if (s != range.start) e = s + maxSpan else s = e - maxSpan }
                if (e - s < 200) e = min(dur, s + 200)
                range = s..e
            },
            valueRange = 0f..dur,
            onValueChangeFinished = {
                ctl.update { it.copy(anim = it.anim.copy(trimStartMs = range.start.toLong(), trimEndMs = range.endInclusive.toLong())) }
            }
        )
        SectionLabel("Speed")
        ChipRow(listOf(0.5f, 0.75f, 1f, 1.5f, 2f, 3f), a.speed, { "${it}x" }) { s ->
            ctl.update {
                val span = it.anim.trimEndMs - it.anim.trimStartMs
                val allowed = (Timeline.MAX_MS * s / (if (it.anim.boomerang) 2 else 1)).toLong()
                it.copy(anim = it.anim.copy(speed = s, trimEndMs = it.anim.trimStartMs + min(span, allowed)))
            }
        }
        SwitchRow("Reverse", a.reverse) { v -> ctl.update { it.copy(anim = it.anim.copy(reverse = v)) } }
        SwitchRow("Boomerang (play forward then back)", a.boomerang) { v ->
            ctl.update {
                val span = it.anim.trimEndMs - it.anim.trimStartMs
                val allowed = (Timeline.MAX_MS * it.anim.speed / (if (v) 2 else 1)).toLong()
                it.copy(anim = it.anim.copy(boomerang = v, trimEndMs = it.anim.trimStartMs + min(span, allowed)))
            }
        }
    }
    if (src == SourceKind.IMAGES) {
        DeferredSlider("Time per photo", a.slideMs.toFloat(), 300f..3000f, { "${(it / 100).roundToInt() / 10f}s" }) { v ->
            ctl.update { it.copy(anim = it.anim.copy(slideMs = v.roundToInt())) }
        }
        SwitchRow("Crossfade between photos", a.crossfade) { v -> ctl.update { it.copy(anim = it.anim.copy(crossfade = v)) } }
    }
    if (src == SourceKind.IMAGE || src == SourceKind.NONE) {
        DeferredSlider("Animation length", a.durationMs.toFloat(), 500f..10000f, { "${(it / 100).roundToInt() / 10f}s" }) { v ->
            ctl.update { it.copy(anim = it.anim.copy(durationMs = (v / 100).roundToInt() * 100)) }
        }
    }
    DeferredSlider("Frames per second", a.fps.toFloat(), 4f..30f, { "${it.roundToInt()} fps" }, steps = 25) { v ->
        ctl.update { it.copy(anim = it.anim.copy(fps = v.roundToInt())) }
    }
    Text("Output: ${ctl.provider?.count ?: 0} frames · ${fmtMs(ctl.clipMs)} (WhatsApp max 10s)",
        style = MaterialTheme.typography.bodyMedium)
    Hint("Animated stickers must be under 500 KB. Shorter clips, lower FPS and simple backgrounds look sharper – the app automatically lowers quality/frame-rate until the sticker fits.")
}

@Composable
private fun DeferredSlider(
    label: String, value: Float, range: ClosedFloatingPointRange<Float>, fmt: (Float) -> String,
    steps: Int = 0, onCommit: (Float) -> Unit,
) {
    var v by remember(value) { mutableFloatStateOf(value) }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(fmt(v), style = MaterialTheme.typography.bodySmall)
        }
        androidx.compose.material3.Slider(value = v.coerceIn(range), onValueChange = { v = it }, valueRange = range,
            steps = steps, onValueChangeFinished = { onCommit(v) })
    }
}

@Composable
private fun MotionTab(ctl: EditorController) {
    val a = ctl.comp.anim
    SectionLabel("Animate the image / clip")
    MotionGrid(Motion.entries, a.motion, { it.label }) { m -> ctl.update { it.copy(anim = it.anim.copy(motion = m)) } }
    LabeledSlider("Repeats per loop", a.cycles.toFloat(), 1f..6f, "${a.cycles}×", steps = 4) { v ->
        ctl.update { it.copy(anim = it.anim.copy(cycles = v.roundToInt())) }
    }
    Hint("Text layers have their own effects in the Text tab (typewriter, rainbow, blink…).")
}

@Composable
private fun <T> MotionGrid(items: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit) {
    items.chunked(4).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            row.forEach { m ->
                FilterChip(selected = m == selected, onClick = { onPick(m) }, label = { Text(label(m), maxLines = 1) },
                    modifier = Modifier.weight(1f))
            }
            repeat(4 - row.size) { Box(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun SoundTab(ctl: EditorController) {
    val context = LocalContext.current
    val c = ctl.comp
    val au = c.audio
    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { ctl.setAudioFile(it) }
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) ctl.startRecording() else ctl.message = "Microphone permission is needed to record"
    }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(12.dp)) {
            Text("🔊 Sound stickers", fontWeight = FontWeight.Bold)
            Text(
                "WhatsApp plays sound stickers when tapped. Saving creates the animated sticker for your pack plus a matching " +
                    "512×512 sound clip (MP4). Open it from the pack screen and tap “Save to gallery”, then in WhatsApp: sticker tray → Create → pick the clip → keep original sound.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
    SectionLabel("Sound source")
    val sources = AudioSource.entries.filter { it != AudioSource.ORIGINAL || ctl.args.kind.source == SourceKind.VIDEO }
    ChipRow(sources, au.source, { it.label }) { s ->
        when (s) {
            AudioSource.FILE -> if (au.source == AudioSource.FILE && au.uri != null) ctl.setAudioSource(s) else pickAudio.launch("audio/*")
            else -> ctl.setAudioSource(s)
        }
    }
    when (au.source) {
        AudioSource.FILE -> {
            Gap()
            OutlinedButton(onClick = { pickAudio.launch("audio/*") }) {
                Icon(Icons.Default.AudioFile, null); Gap(); Text(if (au.uri == null) "Choose music / audio" else au.label, maxLines = 1)
            }
        }
        AudioSource.RECORDING -> {
            Gap()
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (ctl.recording) {
                    Button(onClick = ctl::stopRecording) { Icon(Icons.Default.Stop, null); Gap(); Text("Stop") }
                    Gap(12)
                    Text("● ${fmtMs(ctl.recordMs)} / 10s", color = Color.Red)
                } else {
                    Button(onClick = {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) ctl.startRecording()
                        else micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    }) { Icon(Icons.Default.Mic, null); Gap(); Text(if (au.uri == null) "Record voice" else "Record again") }
                    if (au.uri != null) { Gap(12); Text("Recorded ✓") }
                }
            }
        }
        else -> {}
    }
    if (au.source == AudioSource.NONE) {
        Hint("Choose a sound to make this a sound sticker. Without sound it is a normal animated sticker.")
        return
    }
    val clip = ctl.clipMs
    if (au.source != AudioSource.ORIGINAL && au.sourceDurationMs > clip + 100) {
        DeferredSlider("Start sound at", au.offsetMs.toFloat(), 0f..(au.sourceDurationMs - clip).toFloat(), { fmtMs(it.toLong()) }) { v ->
            ctl.update { it.copy(audio = it.audio.copy(offsetMs = v.toLong())) }
        }
    }
    if (au.source == AudioSource.ORIGINAL) Hint("Sound follows the trimmed part of the clip.")
    LabeledSlider("Volume", au.volume, 0f..2f, "${(au.volume * 100).roundToInt()}%") { v ->
        ctl.update { it.copy(audio = it.audio.copy(volume = v)) }
    }
    SwitchRow("Fade in", au.fadeIn) { v -> ctl.update { it.copy(audio = it.audio.copy(fadeIn = v)) } }
    SwitchRow("Fade out", au.fadeOut) { v -> ctl.update { it.copy(audio = it.audio.copy(fadeOut = v)) } }
    SwitchRow("Play sound in preview", ctl.audioPreview) { v -> ctl.audioPreview = v; if (!v) ctl.stopAudio() }
    SectionLabel("Sound clip background (video has no transparency)")
    ColorRow(au.videoBackground) { col -> ctl.update { it.copy(audio = it.audio.copy(videoBackground = col)) } }
    Hint("Sound length = sticker length (${fmtMs(clip)}). Change it in the Timing tab.")
}

@Composable
private fun AdjustTab(ctl: EditorController) {
    val b = ctl.comp.base
    SectionLabel("Filter")
    ChipRow(FilterPreset.entries, b.filter, { it.label }) { f -> ctl.update { it.copy(base = it.base.copy(filter = f)) } }
    LabeledSlider("Brightness", b.brightness, -1f..1f, "${(b.brightness * 100).roundToInt()}") { v -> ctl.update { it.copy(base = it.base.copy(brightness = v)) } }
    LabeledSlider("Contrast", b.contrast, 0.4f..2f, "${(b.contrast * 100).roundToInt()}%") { v -> ctl.update { it.copy(base = it.base.copy(contrast = v)) } }
    LabeledSlider("Saturation", b.saturation, 0f..2.5f, "${(b.saturation * 100).roundToInt()}%") { v -> ctl.update { it.copy(base = it.base.copy(saturation = v)) } }
    LabeledSlider("Opacity", b.opacity, 0.1f..1f, "${(b.opacity * 100).roundToInt()}%") { v -> ctl.update { it.copy(base = it.base.copy(opacity = v)) } }
    SectionLabel("Position")
    LabeledSlider("Zoom", b.scale, 0.1f..4f, "${(b.scale * 100).roundToInt()}%") { v -> ctl.update { it.copy(base = it.base.copy(scale = v)) } }
    LabeledSlider("Rotate", b.rotation, -180f..180f, "${b.rotation.roundToInt()}°") { v -> ctl.update { it.copy(base = it.base.copy(rotation = v)) } }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { ctl.autoFit(false) }) { Text("Fit") }
        OutlinedButton(onClick = { ctl.autoFit(true) }) { Text("Fill") }
        OutlinedButton(onClick = { ctl.update { it.copy(base = it.base.copy(rotation = (it.base.rotation + 90f) % 360f)) } }) {
            Icon(Icons.Default.RotateRight, null)
        }
        OutlinedButton(onClick = { ctl.update { it.copy(base = it.base.copy(flip = !it.base.flip)) } }) { Text("Flip") }
    }
}

@Composable
private fun CutoutTab(ctl: EditorController) {
    val c = ctl.comp
    val src = ctl.args.kind.source
    SectionLabel("Background removal")
    if (src == SourceKind.IMAGE) {
        SwitchRow("✨ Auto remove background", c.removeBg, "On-device AI keeps the main subject (people, pets, objects)") { ctl.setRemoveBackground(it) }
    } else {
        SwitchRow("✨ AI cut-out on every frame", c.anim.removeBgFrames, "Slow – processes each frame on device") { v ->
            ctl.update { it.copy(anim = it.anim.copy(removeBgFrames = v)) }
        }
    }
    SwitchRow("Colour key (green-screen / plain background)", c.base.colorKey, "Removes the colour picked below") { v ->
        ctl.update { it.copy(base = it.base.copy(colorKey = v)) }
    }
    if (c.base.colorKey) {
        LabeledSlider("Tolerance", c.base.keyTolerance, 0.02f..0.6f, "${(c.base.keyTolerance * 100).roundToInt()}") { v ->
            ctl.update { it.copy(base = it.base.copy(keyTolerance = v)) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = c.base.keyColor == null, onClick = { ctl.update { it.copy(base = it.base.copy(keyColor = null)) } },
                label = { Text("Auto (corner)") })
        }
        ColorRow(c.base.keyColor ?: 0) { col -> ctl.update { it.copy(base = it.base.copy(keyColor = col)) } }
    }
    SectionLabel("Manual eraser")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = ctl.tool == Tool.ERASER, onClick = {
            ctl.tool = if (ctl.tool == Tool.ERASER) Tool.MOVE else Tool.ERASER; ctl.selectedText = null
        }, label = { Text("🧽 Eraser") })
        FilterChip(selected = ctl.tool == Tool.MOVE, onClick = { ctl.tool = Tool.MOVE }, label = { Text("✋ Move") })
        TextButton(onClick = { ctl.update { it.copy(base = it.base.copy(eraseStrokes = it.base.eraseStrokes.dropLast(1))) } },
            enabled = c.base.eraseStrokes.isNotEmpty()) { Text("Undo stroke") }
    }
    LabeledSlider("Brush size", ctl.brush, 4f..90f, "${ctl.brush.roundToInt()}px") { ctl.brush = it }
    if (c.base.eraseStrokes.isNotEmpty()) TextButton(onClick = { ctl.update { it.copy(base = it.base.copy(eraseStrokes = emptyList())) } }) {
        Text("Restore everything erased")
    }
    SectionLabel("Crop shape")
    ChipRow(Shape.entries, c.shape, { it.label }) { s -> ctl.update { it.copy(shape = s) } }
}

@Composable
private fun StyleTab(ctl: EditorController) {
    val c = ctl.comp
    if (c.hasBase) {
        SectionLabel("Shape")
        ChipRow(Shape.entries, c.shape, { it.label }) { s -> ctl.update { it.copy(shape = s) } }
        SectionLabel("Sticker border")
        LabeledSlider("Border width", c.outlineWidth, 0f..24f, "${c.outlineWidth.roundToInt()}px") { v -> ctl.update { it.copy(outlineWidth = v) } }
        ColorRow(c.outlineColor) { col -> ctl.update { it.copy(outlineColor = col) } }
        SwitchRow("Drop shadow", c.shadow) { v -> ctl.update { it.copy(shadow = v) } }
    }
    SectionLabel("Canvas background")
    ColorRow(c.background, allowTransparent = true) { col -> ctl.update { it.copy(background = col) } }
    Hint("Transparent backgrounds look best in chats. WhatsApp stickers are always 512×512.")
}

@Composable
private fun TextTab(ctl: EditorController, onAdd: () -> Unit, onEdit: () -> Unit, onEmoji: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = onAdd) { Icon(Icons.Default.Add, null); Gap(4); Text("Text") }
        FilledTonalButton(onClick = onEmoji) { Icon(Icons.Default.EmojiEmotions, null); Gap(4); Text("Emoji") }
    }
    val t = ctl.selectedLayer
    if (t == null) {
        Hint("Select a text layer (tap it on the canvas or use the chips above) to style it.")
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("“${t.text.take(18)}”", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, "Edit text") }
        IconButton(onClick = ctl::duplicateText) { Icon(Icons.Default.ContentCopy, "Duplicate") }
        IconButton(onClick = ctl::deleteText) { Icon(Icons.Default.Delete, "Delete") }
    }
    if (ctl.comp.animated) {
        SectionLabel("Text animation")
        MotionGrid(TextMotion.entries, t.motion, { it.label }) { m -> ctl.updateText { it.copy(motion = m) } }
        if (!ctl.args.kind.source.let { it == SourceKind.IMAGE || it == SourceKind.VIDEO || it == SourceKind.GIF || it == SourceKind.IMAGES }) {
            LabeledSlider("Repeats per loop", ctl.comp.anim.cycles.toFloat(), 1f..6f, "${ctl.comp.anim.cycles}×", steps = 4) { v ->
                ctl.update { it.copy(anim = it.anim.copy(cycles = v.roundToInt())) }
            }
        }
    }
    SectionLabel("Font")
    ChipRow(FontChoice.entries, t.font, { it.label }) { f -> ctl.updateText { it.copy(font = f) } }
    LabeledSlider("Size", t.size, 16f..400f, "${t.size.roundToInt()}") { v -> ctl.updateText { it.copy(size = v) } }
    LabeledSlider("Rotation", t.rotation, -180f..180f, "${t.rotation.roundToInt()}°") { v -> ctl.updateText { it.copy(rotation = v) } }
    SectionLabel("Colour")
    ColorRow(t.color) { col -> ctl.updateText { it.copy(color = col) } }
    SectionLabel("Outline")
    LabeledSlider("Outline width", t.strokeWidth, 0f..40f, "${t.strokeWidth.roundToInt()}") { v -> ctl.updateText { it.copy(strokeWidth = v) } }
    ColorRow(t.strokeColor) { col -> ctl.updateText { it.copy(strokeColor = col) } }
    SectionLabel("Speech bubble / label")
    ColorRow(t.bubble, allowTransparent = true) { col -> ctl.updateText { it.copy(bubble = col) } }
    SwitchRow("Text shadow", t.shadow) { v -> ctl.updateText { it.copy(shadow = v) } }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { ctl.updateText { it.copy(x = 256f) } }) { Text("Center H") }
        OutlinedButton(onClick = { ctl.updateText { it.copy(y = 256f) } }) { Text("Center V") }
        OutlinedButton(onClick = { ctl.updateText { it.copy(y = 450f) } }) { Text("Bottom") }
    }
}

@Composable
private fun DrawTab(ctl: EditorController) {
    val c = ctl.comp
    SectionLabel("Tool")
    val tools = if (c.hasBase) Tool.entries else listOf(Tool.MOVE, Tool.PEN)
    ChipRow(tools, ctl.tool, {
        when (it) { Tool.MOVE -> "✋ Move"; Tool.PEN -> "🖊 Pen"; Tool.ERASER -> "🧽 Eraser" }
    }) { ctl.tool = it; if (it != Tool.MOVE) ctl.selectedText = null }
    LabeledSlider("Brush size", ctl.brush, 2f..90f, "${ctl.brush.roundToInt()}px") { ctl.brush = it }
    SectionLabel("Pen colour")
    ColorRow(ctl.penColor) { ctl.penColor = it; if (ctl.tool != Tool.PEN) ctl.tool = Tool.PEN }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { ctl.update { it.copy(penStrokes = it.penStrokes.dropLast(1)) } }, enabled = c.penStrokes.isNotEmpty()) { Text("Undo stroke") }
        OutlinedButton(onClick = { ctl.update { it.copy(penStrokes = emptyList()) } }, enabled = c.penStrokes.isNotEmpty()) { Text("Clear drawing") }
    }
}

@Composable
private fun InfoTab(ctl: EditorController) {
    val c = ctl.comp
    val count = Graphemes.emojis(c.emojis).size
    SectionLabel("Emojis (1–3) – used by WhatsApp to suggest this sticker")
    OutlinedTextField(c.emojis, { v -> ctl.update { it.copy(emojis = v) } }, Modifier.fillMaxWidth(),
        singleLine = true, isError = count !in 1..WhatsApp.MAX_EMOJIS,
        supportingText = { Text("$count / ${WhatsApp.MAX_EMOJIS}") })
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        QuickEmojis.take(60).forEach { e ->
            Text(e, fontSize = 26.sp, modifier = Modifier.clickable {
                val cur = Graphemes.emojis(c.emojis)
                val next = if (cur.size >= WhatsApp.MAX_EMOJIS) cur.drop(1) + e else cur + e
                ctl.update { it.copy(emojis = next.joinToString("")) }
            }.padding(4.dp))
        }
    }
    val max = if (c.animated) WhatsApp.A11Y_ANIMATED_MAX else WhatsApp.A11Y_STATIC_MAX
    SectionLabel("Accessibility description (optional)")
    OutlinedTextField(c.accessibilityText, { v -> ctl.update { it.copy(accessibilityText = v.take(max)) } },
        Modifier.fillMaxWidth(), minLines = 2, placeholder = { Text("e.g. Rooster crowing loudly") },
        supportingText = { Text("${c.accessibilityText.length} / $max") })
    Hint("Read aloud by screen readers in WhatsApp.")
}
