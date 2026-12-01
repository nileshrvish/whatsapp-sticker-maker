package com.stickerstudio.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stickerstudio.app.data.PackRepository
import com.stickerstudio.app.data.StickerPack

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val repo = remember { PackRepository.get(context) }
    val packs by repo.packs.collectAsState()
    var showNew by remember { mutableStateOf(false) }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Sticker Studio", fontWeight = FontWeight.Bold) }) },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { showNew = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("New pack") })
        }
    ) { pad ->
        LazyColumn(
            Modifier.padding(pad).fillMaxSize(),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { IntroCard() }
            if (packs.isEmpty()) item {
                Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                    Text("No packs yet.\nTap “New pack” to start.", style = MaterialTheme.typography.bodyLarge)
                }
            }
            items(packs, key = { it.id }) { PackCard(it, repo) { onOpen(it.id) } }
        }
    }
    if (showNew) NewPackDialog(onDismiss = { showNew = false }) { name, publisher, animated ->
        showNew = false
        onOpen(repo.create(name, publisher, animated).id)
    }
}

@Composable
private fun IntroCard() {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(16.dp)) {
            Text("Make WhatsApp stickers", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "• Static: photo cut-outs, text, emoji, doodles\n" +
                    "• Animated: video, GIF, slideshow, animated photo / text / emoji\n" +
                    "• 🔊 Sound stickers: add a clip's sound, music or your voice\n" +
                    "A pack holds 3–30 stickers and is either static or animated.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun PackCard(pack: StickerPack, repo: PackRepository, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                Checkerboard(Modifier.size(64.dp), 8f)
                val tray = pack.trayFile?.let { repo.file(pack.id, it) }
                if (tray != null && tray.exists()) StickerImage(tray, Modifier.size(56.dp))
                else Text(if (pack.animated) "🎞" else "🖼", fontSize = 28.sp)
            }
            Column(Modifier.padding(start = 14.dp).weight(1f)) {
                Text(pack.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(pack.publisher, style = MaterialTheme.typography.bodySmall)
                val sounds = pack.stickers.count { it.hasSound }
                Text(
                    (if (pack.animated) "Animated" else "Static") + " · ${pack.stickers.size}/30 stickers" +
                        if (sounds > 0) " · 🔊 $sounds" else "",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
fun NewPackDialog(onDismiss: () -> Unit, onCreate: (String, String, Boolean) -> Unit) {
    var name by remember { mutableStateOf("") }
    var publisher by remember { mutableStateOf("") }
    var animated by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New sticker pack") },
        text = {
            Column {
                OutlinedTextField(name, { name = it.take(128) }, label = { Text("Pack name") }, singleLine = true)
                Gap()
                OutlinedTextField(publisher, { publisher = it.take(128) }, label = { Text("Author / publisher") }, singleLine = true)
                Gap(12)
                Row(Modifier.fillMaxWidth().clickable { animated = true }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(animated, { animated = true })
                    Column {
                        Text("Animated pack")
                        Text("Video, GIF, motion effects, 🔊 sound stickers", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Row(Modifier.fillMaxWidth().clickable { animated = false }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(!animated, { animated = false })
                    Column {
                        Text("Static pack")
                        Text("Photo cut-outs, text, emoji, doodles", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onCreate(name, publisher, animated) }, enabled = name.isNotBlank() && publisher.isNotBlank()) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
