package com.stickerstudio.app.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.media.MediaPlayer
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Gif
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stickerstudio.app.data.PackRepository
import com.stickerstudio.app.data.Sticker
import com.stickerstudio.app.data.StickerPack
import com.stickerstudio.app.editor.CreateKind
import com.stickerstudio.app.editor.EditorArgs
import com.stickerstudio.app.editor.SourceKind
import com.stickerstudio.app.whatsapp.WhatsApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun iconFor(k: CreateKind): ImageVector = when (k) {
    CreateKind.PHOTO -> Icons.Default.Image
    CreateKind.TEXT -> Icons.Default.TextFields
    CreateKind.EMOJI -> Icons.Default.EmojiEmotions
    CreateKind.DRAW -> Icons.Default.Brush
    CreateKind.VIDEO -> Icons.Default.Videocam
    CreateKind.GIF -> Icons.Default.Gif
    CreateKind.SLIDESHOW -> Icons.Default.Collections
    CreateKind.ANIMATED_PHOTO -> Icons.Default.AutoAwesome
    CreateKind.ANIMATED_TEXT -> Icons.Default.TextFields
    CreateKind.ANIMATED_EMOJI -> Icons.Default.EmojiEmotions
    CreateKind.SOUND_VIDEO -> Icons.Default.GraphicEq
    CreateKind.SOUND_PHOTO -> Icons.Default.MusicNote
    CreateKind.SOUND_TEXT -> Icons.Default.MusicNote
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PackScreen(packId: String, flash: String?, onFlashShown: () -> Unit, onBack: () -> Unit, onCreate: (EditorArgs) -> Unit) {
    val context = LocalContext.current
    val repo = remember { PackRepository.get(context) }
    val packs by repo.packs.collectAsState()
    val pack = packs.firstOrNull { it.id == packId } ?: run { LaunchedEffect(Unit) { onBack() }; return }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showCreate by remember { mutableStateOf(false) }
    var pendingKind by remember { mutableStateOf<CreateKind?>(null) }
    var detail by remember { mutableStateOf<Sticker?>(null) }
    var errors by remember { mutableStateOf<List<String>>(emptyList()) }
    var chooseApp by remember { mutableStateOf<List<String>>(emptyList()) }
    var editInfo by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(flash) { flash?.let { snack.showSnackbar(it); onFlashShown() } }

    fun go(kind: CreateKind, uris: List<Uri>) = onCreate(EditorArgs(pack.id, kind, uris))

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val k = pendingKind; if (uri != null && k != null) go(k, listOf(uri))
    }
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val k = pendingKind; if (uri != null && k != null) go(k, listOf(uri))
    }
    val pickMany = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        val k = pendingKind; if (uris.isNotEmpty() && k != null) go(k, uris)
    }
    val pickGif = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val k = pendingKind; if (uri != null && k != null) go(k, listOf(uri))
    }
    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val msg = runCatching {
                withContext(Dispatchers.IO) {
                    val bytes = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                    val info = com.stickerstudio.app.data.StickerImport.inspect(bytes)
                    val limit = if (pack.animated) WhatsApp.ANIMATED_MAX_BYTES else WhatsApp.STATIC_MAX_BYTES
                    require(info.width == 512 && info.height == 512) { "Sticker must be 512×512 (this one is ${info.width}×${info.height})" }
                    require(info.animated == pack.animated) {
                        if (pack.animated) "This file is a static sticker – import it into a static pack" else "This file is animated – import it into an animated pack"
                    }
                    require(bytes.size <= limit) { "File is ${bytes.size / 1024} KB, WhatsApp allows ${limit / 1024} KB" }
                    val tray = android.graphics.ImageDecoder.decodeBitmap(
                        android.graphics.ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes))
                    ) { d, _, _ -> d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE }
                    repo.addSticker(pack.id, bytes, listOf(if (info.hasSoundTag) "🔊" else "😀"), "", tray, null, null)
                    if (info.hasSoundTag) "Imported as-is · sound tag kept 🔊" else "Imported as-is"
                }
            }.getOrElse { "Import failed: ${it.message}" }
            snack.showSnackbar(msg)
        }
    }
    val addToWhatsApp = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        scope.launch {
            if (res.resultCode == Activity.RESULT_OK) snack.showSnackbar("Pack added to WhatsApp 🎉")
            else {
                val err = res.data?.getStringExtra("validation_error")
                snack.showSnackbar(if (err != null) "WhatsApp rejected the pack: $err" else "Pack was not added")
            }
        }
    }

    fun launchFor(kind: CreateKind) {
        if (pack.stickers.size >= PackRepository.MAX_STICKERS) {
            scope.launch { snack.showSnackbar("This pack already has 30 stickers") }; return
        }
        pendingKind = kind
        when (kind.source) {
            SourceKind.NONE -> go(kind, emptyList())
            SourceKind.IMAGE -> pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            SourceKind.VIDEO -> pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            SourceKind.IMAGES -> pickMany.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            SourceKind.GIF -> pickGif.launch("image/gif")
        }
    }

    fun addToApp(pkg: String) {
        try {
            if (WhatsApp.isWhitelisted(context, pkg, pack.id)) {
                scope.launch { snack.showSnackbar("Already in ${WhatsApp.label(pkg)} – changes sync automatically") }
                return
            }
            addToWhatsApp.launch(WhatsApp.addPackIntent(pack, pkg))
        } catch (e: ActivityNotFoundException) {
            scope.launch { snack.showSnackbar("${WhatsApp.label(pkg)} could not be opened") }
        }
    }

    fun onAddClicked() {
        val errs = WhatsApp.validate(context, pack)
        if (errs.isNotEmpty()) { errors = errs; return }
        val apps = WhatsApp.installedApps(context)
        when (apps.size) {
            0 -> scope.launch { snack.showSnackbar("WhatsApp is not installed") }
            1 -> addToApp(apps.first())
            else -> chooseApp = apps
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                title = { Text(pack.name, maxLines = 1) },
                actions = {
                    IconButton(onClick = { editInfo = true }) { Icon(Icons.Default.Edit, "Edit details") }
                    IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Delete pack") }
                }
            )
        }
    ) { pad ->
        LazyVerticalGrid(
            GridCells.Fixed(3),
            Modifier.padding(pad).fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) { PackHeader(pack, repo, ::onAddClicked) }
            item {
                Card(
                    Modifier.aspectRatio(1f).clickable { showCreate = true },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                ) {
                    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Icon(Icons.Default.Add, null, Modifier.size(36.dp))
                        Text("New sticker", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            items(pack.stickers, key = { it.file }) { s ->
                Box(
                    Modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { detail = s }
                ) {
                    StickerImage(repo.file(pack.id, s.file), Modifier.fillMaxSize().padding(6.dp))
                    if (s.hasSound) Text("🔊", fontSize = 16.sp,
                        modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)
                            .background(Color.Black.copy(alpha = 0.5f), CircleShape).padding(4.dp))
                }
            }
        }
    }

    if (showCreate) ModalBottomSheet(onDismissRequest = { showCreate = false }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(
                if (pack.animated) "Create an animated sticker" else "Create a static sticker",
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            CreateKind.entries.filter { it.animated == pack.animated }.forEach { k ->
                ListItem(
                    headlineContent = { Text(k.title, fontWeight = if (k.sound) FontWeight.Bold else null) },
                    supportingContent = { Text(k.subtitle) },
                    leadingContent = { Icon(iconFor(k), null, tint = if (k.sound) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary) },
                    modifier = Modifier.clickable { showCreate = false; launchFor(k) }
                )
            }
            ListItem(
                headlineContent = { Text("Import sticker file (keep as-is)") },
                supportingContent = { Text("Add a ready-made 512×512 .webp without re-encoding – keeps any tags inside it") },
                leadingContent = { Icon(Icons.Default.Download, null, tint = MaterialTheme.colorScheme.primary) },
                modifier = Modifier.clickable {
                    showCreate = false
                    if (pack.stickers.size >= PackRepository.MAX_STICKERS) scope.launch { snack.showSnackbar("This pack already has 30 stickers") }
                    else importFile.launch(arrayOf("image/webp", "application/octet-stream"))
                }
            )
            if (!pack.animated) Text(
                "Want motion or 🔊 sound? Create an Animated pack – WhatsApp doesn't allow mixing static and animated stickers in one pack.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(20.dp)
            )
        }
    }

    detail?.let { s -> StickerDetailDialog(pack, s, repo, onDismiss = { detail = null }, onMessage = { scope.launch { snack.showSnackbar(it) } }) }

    if (errors.isNotEmpty()) AlertDialog(
        onDismissRequest = { errors = emptyList() },
        title = { Text("Not ready for WhatsApp yet") },
        text = { Text(errors.joinToString("\n") { "• $it" }) },
        confirmButton = { TextButton(onClick = { errors = emptyList() }) { Text("OK") } }
    )
    if (chooseApp.isNotEmpty()) AlertDialog(
        onDismissRequest = { chooseApp = emptyList() },
        title = { Text("Add to…") },
        text = {
            Column {
                chooseApp.forEach { pkg ->
                    TextButton(onClick = { chooseApp = emptyList(); addToApp(pkg) }) { Text(WhatsApp.label(pkg)) }
                }
            }
        },
        confirmButton = {}
    )
    if (editInfo) PackInfoDialog(pack, onDismiss = { editInfo = false }) { updated -> repo.update(updated); editInfo = false }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete “${pack.name}”?") },
        text = { Text("Stickers already added to WhatsApp stay there until you remove them in WhatsApp.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; repo.delete(pack.id); onBack() }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
    )
}

@Composable
private fun PackHeader(pack: StickerPack, repo: PackRepository, onAdd: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(72.dp).clip(RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                Checkerboard(Modifier.size(72.dp), 8f)
                val tray = pack.trayFile?.let { repo.file(pack.id, it) }
                if (tray != null && tray.exists()) StickerImage(tray, Modifier.size(64.dp))
            }
            Column(Modifier.padding(start = 14.dp)) {
                Text(pack.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("by ${pack.publisher}", style = MaterialTheme.typography.bodyMedium)
                Text(
                    (if (pack.animated) "Animated pack" else "Static pack") + " · ${pack.stickers.size}/30",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary
                )
            }
        }
        Gap(12)
        val ready = pack.stickers.size >= PackRepository.MIN_STICKERS
        Button(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
            Text(if (ready) "Add to WhatsApp" else "Add to WhatsApp (needs ${PackRepository.MIN_STICKERS - pack.stickers.size} more)")
        }
        val soundStickers = pack.stickers.filter { it.hasSound }
        if (soundStickers.isNotEmpty()) {
            val context = LocalContext.current
            Gap(8)
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                Column(Modifier.padding(12.dp)) {
                    Text("🔊 Get your stickers WITH sound", fontWeight = FontWeight.Bold)
                    Text(
                        "Pack copies are silent. If your WhatsApp has no sound option in Create, send the clips to a friend who has it – " +
                            "they make the sound stickers and send them back. Then tap each one in your chat → Add to Favourites / sticker pack.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Gap(8)
                    Button(onClick = {
                        if (!Exporter.askFriendForSoundSticker(context, soundStickers.map { repo.file(pack.id, it.soundVideo!!) }))
                            android.widget.Toast.makeText(context, "WhatsApp is not installed", android.widget.Toast.LENGTH_SHORT).show()
                    }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Share, null); Gap(6)
                        Text(if (soundStickers.size == 1) "Ask a friend to add sound" else "Ask a friend to add sound (${soundStickers.size} clips)")
                    }
                }
            }
        }
    }
}

@Composable
private fun StickerDetailDialog(
    pack: StickerPack, s: Sticker, repo: PackRepository,
    onDismiss: () -> Unit, onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember { mutableStateOf(false) }
    var showHowTo by remember { mutableStateOf(false) }
    var savedAt by remember { mutableStateOf("") }
    var showFriendTip by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { player?.release() } }
    val file = repo.file(pack.id, s.file)
    val index = pack.stickers.indexOfFirst { it.file == s.file }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("Sticker ${index + 1}  ${s.emojis.joinToString("")}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp))) {
                    Checkerboard(Modifier.fillMaxSize())
                    StickerImage(file, Modifier.fillMaxSize())
                }
                Text("${file.length() / 1024} KB · ${if (pack.animated) "animated" else "static"} WebP 512×512",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                if (s.accessibilityText.isNotBlank()) Text(s.accessibilityText, style = MaterialTheme.typography.bodySmall)
                if (s.hasSound) {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Text("🔊 Sound sticker", fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            if (playing) { player?.pause(); playing = false }
                            else {
                                val f = repo.file(pack.id, s.soundAudio ?: s.soundVideo!!)
                                player?.release()
                                player = MediaPlayer().apply {
                                    setDataSource(f.path); prepare(); start()
                                    setOnCompletionListener { playing = false }
                                }
                                playing = true
                            }
                        }) {
                            Icon(if (playing) Icons.Default.Stop else Icons.Default.PlayArrow, null)
                            Text(if (playing) "Stop" else "Play sound")
                        }
                    }
                    Text("The pack copy is silent (WhatsApp doesn't allow sound in third-party packs yet).",
                        style = MaterialTheme.typography.bodySmall)
                    Button(onClick = {
                        if (Exporter.askFriendForSoundSticker(context, listOf(repo.file(pack.id, s.soundVideo!!)))) showFriendTip = true
                        else onMessage("WhatsApp is not installed")
                    }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Share, null); Gap(6); Text("Ask a friend to add sound")
                    }
                    OutlinedButton(onClick = {
                        scope.launch {
                            val r = runCatching {
                                withContext(Dispatchers.IO) {
                                    Exporter.saveSoundClipOnce(context, "${pack.id}/${s.file}", repo.file(pack.id, s.soundVideo!!))
                                }
                            }
                            r.onFailure { onMessage("Could not save clip: ${it.message}") }
                            r.onSuccess { savedAt = it; showHowTo = true }
                        }
                    }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.GraphicEq, null); Gap(6); Text("My WhatsApp has the sound option")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            runCatching { Exporter.share(context, repo.file(pack.id, s.soundVideo!!), "video/mp4") }
                        }) { Icon(Icons.Default.Share, null); Gap(4); Text("Share clip") }
                        if (s.soundAudio != null) OutlinedButton(onClick = {
                            scope.launch {
                                val msg = runCatching {
                                    withContext(Dispatchers.IO) { Exporter.saveToGallery(context, repo.file(pack.id, s.soundAudio), false) }
                                }.fold({ "Audio saved to $it" }, { "Save failed: ${it.message}" })
                                onMessage(msg)
                            }
                        }) { Text("Save audio") }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { repo.moveSticker(pack.id, s.file, -1) }, enabled = index > 0) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Move left")
                    }
                    IconButton(onClick = { repo.moveSticker(pack.id, s.file, 1) }, enabled = index < pack.stickers.size - 1) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Move right")
                    }
                    TextButton(onClick = {
                        runCatching { repo.setTrayFromSticker(pack.id, s.file) }
                            .onSuccess { onMessage("Tray icon updated") }
                            .onFailure { onMessage("Could not set tray: ${it.message}") }
                    }) { Text("Use as tray icon") }
                    IconButton(onClick = { repo.removeSticker(pack.id, s.file); onDismiss() }) {
                        Icon(Icons.Default.Delete, "Delete", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    )
    if (showFriendTip) AlertDialog(
        onDismissRequest = { showFriendTip = false },
        title = { Text("When your friend sends it back 💌") },
        text = {
            Text(
                "1. Open the chat and tap the sound sticker they sent.\n" +
                    "2. Tap “Add to Favourites” (or “Add to sticker pack”).\n" +
                    "3. It's now in YOUR sticker tray with sound 🔊 – send it to anyone, as many times as you like."
            )
        },
        confirmButton = { TextButton(onClick = { showFriendTip = false }) { Text("Got it") } }
    )
    if (showHowTo) AlertDialog(
        onDismissRequest = { showHowTo = false },
        title = { Text("🔊 Clip ready – 4 taps in WhatsApp") },
        text = {
            Text(
                "Saved to: $savedAt\n\n" +
                    "1. Open any chat → tap the sticker icon in the message box.\n" +
                    "2. Tap “Create” (+).\n" +
                    "3. Pick the clip (Movies › Sticker Studio, newest first).\n" +
                    "4. Make sure the speaker icon is ON, then send.\n\n" +
                    "Tip: long-press the sent sticker → Add to Favourites to reuse it with sound."
            )
        },
        confirmButton = {
            TextButton(onClick = {
                showHowTo = false
                if (!Exporter.openWhatsApp(context)) onMessage("WhatsApp is not installed")
            }) { Text("Open WhatsApp") }
        },
        dismissButton = { TextButton(onClick = { showHowTo = false }) { Text("Later") } }
    )
}

@Composable
private fun PackInfoDialog(pack: StickerPack, onDismiss: () -> Unit, onSave: (StickerPack) -> Unit) {
    var name by remember { mutableStateOf(pack.name) }
    var publisher by remember { mutableStateOf(pack.publisher) }
    var email by remember { mutableStateOf(pack.publisherEmail) }
    var website by remember { mutableStateOf(pack.publisherWebsite) }
    var privacy by remember { mutableStateOf(pack.privacyPolicy) }
    var license by remember { mutableStateOf(pack.licenseAgreement) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pack details") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it.take(128) }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(publisher, { publisher = it.take(128) }, label = { Text("Publisher") }, singleLine = true)
                OutlinedTextField(email, { email = it }, label = { Text("Publisher email (optional)") }, singleLine = true)
                OutlinedTextField(website, { website = it }, label = { Text("Website (optional)") }, singleLine = true)
                OutlinedTextField(privacy, { privacy = it }, label = { Text("Privacy policy URL (optional)") }, singleLine = true)
                OutlinedTextField(license, { license = it }, label = { Text("License URL (optional)") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && publisher.isNotBlank(), onClick = {
                onSave(pack.copy(name = name.trim(), publisher = publisher.trim(), publisherEmail = email.trim(),
                    publisherWebsite = website.trim(), privacyPolicy = privacy.trim(), licenseAgreement = license.trim()))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
