@file:OptIn(ExperimentalMaterial3Api::class)

package com.flashcards.app

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Preview and import of a ZIP card package (cards.csv + media/). */
@Composable
fun PackageImportScreen(db: Db, back: () -> Unit) {
    val dao = db.dao()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var pickedUri by remember { mutableStateOf<Uri?>(null) }
    var pickedName by remember { mutableStateOf("") }
    var scan by remember { mutableStateOf<CardPackage.ScanResult?>(null) }
    var loading by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf(0L) }
    var newName by remember { mutableStateOf("Imported") }
    var menu by remember { mutableStateOf(false) }
    val decks by remember { dao.decks() }.collectAsState(emptyList())

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            pickedUri = uri
            pickedName = packageDisplayName(ctx, uri)
            loading = true
            scan = null
            scope.launch {
                scan = CardPackageStore.preview(ctx, uri)
                loading = false
            }
        }
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Import ZIP with media") }, navigationIcon = { BackIcon(back) })
    }) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp).verticalScroll(rememberScrollState())) {
            Text(
                "Choose a ZIP card package. It needs cards.csv at the top level and a media folder with the pictures and recordings.",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = {
                picker.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*"))
            }) { Text("Choose ZIP file") }
            if (pickedName.isNotEmpty()) Text("File: $pickedName", style = MaterialTheme.typography.bodySmall)

            if (loading) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Reading ZIP…")
                }
            }

            val result = scan
            if (result != null) {
                Spacer(Modifier.height(12.dp))
                if (result.error != null) {
                    Text(result.error, color = MaterialTheme.colorScheme.error)
                } else {
                    val lossless = result.format == CardPackage.Format.LOSSLESS
                    val cardWord = if (lossless) "card" else "row"
                    Text("Cards ready to import: ${result.cards.size}", style = MaterialTheme.typography.titleLarge)
                    if (result.format != null && result.format != CardPackage.Format.LEGACY) {
                        val allItems = result.cards.flatMap { sc -> sc.card.faces.flatMap { it.items } }
                        Text(
                            "${result.cards.size} cards · ${allItems.size} items · " +
                                "${allItems.count { it.type == "IMAGE" }} pictures · " +
                                "${allItems.count { it.type == "AUDIO" }} recordings · " +
                                "${allItems.count { it.type == "INK" }} handwriting",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (result.problems.isNotEmpty()) {
                        Text(
                            "${result.problems.size} of ${result.totalCards} $cardWord(s) skipped",
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (result.missing.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Missing files (${result.missing.size})",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                        result.missing.forEach { name ->
                            Text("• $name", style = MaterialTheme.typography.bodySmall)
                        }
                        Text("${if (lossless) "Cards" else "Rows"} that use a missing file are skipped.", style = MaterialTheme.typography.bodySmall)
                    }
                    if (result.problems.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            if (lossless) "Skipped cards" else "Skipped rows",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                        result.problems.forEach { p ->
                            AppCard(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                                Column(Modifier.padding(10.dp)) {
                                    Text(
                                        (if (lossless) "Card starting at row ${p.line}" else "Row ${p.line}") + " - ${p.reason}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                    if (p.preview.isNotBlank()) {
                                        Text(
                                            p.preview,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (result.cards.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Preview (${minOf(result.cards.size, 20)} of ${result.cards.size})",
                            style = MaterialTheme.typography.titleMedium
                        )
                        result.cards.take(20).forEach { sc ->
                            val c = sc.card
                            AppCard(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                                Column(Modifier.padding(10.dp)) {
                                    if (result.format == CardPackage.Format.LEGACY) {
                                        fun faceText(number: Int): String {
                                            val face = c.faces.firstOrNull { it.number == number }
                                            val text = face?.items
                                                ?.filter { it.type == "TEXT" || it.type == "LATEX" }
                                                ?.joinToString("\n") { it.data }
                                                .orEmpty()
                                            return text.ifBlank { "(no text)" }
                                        }
                                        Text(
                                            "Front: " + faceText(1),
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "Back: " + faceText(2),
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val media = c.faces.flatMap { f ->
                                            val side = if (f.number == 1) "front" else "back"
                                            f.items.mapNotNull { item ->
                                                when (item.type) {
                                                    "IMAGE" -> "$side image: ${item.data}"
                                                    "AUDIO" -> "$side audio: ${item.data}"
                                                    else -> null
                                                }
                                            }
                                        }
                                        if (media.isNotEmpty()) {
                                            Text(media.joinToString("  ·  "), style = MaterialTheme.typography.labelSmall)
                                        }
                                    } else {
                                        c.faces.forEach { f ->
                                            val texts = f.items
                                                .filter { it.type == "TEXT" || it.type == "LATEX" }
                                                .joinToString(" · ") {
                                                    if (it.type == "LATEX") "\$\$" + it.data + "\$\$" else it.data
                                                }
                                            Text(
                                                "Face ${f.number}: " + texts.ifBlank { "(no text)" },
                                                maxLines = 3,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val bits = ArrayList<String>()
                                            val pictures = f.items.count { it.type == "IMAGE" }
                                            val recordings = f.items.count { it.type == "AUDIO" }
                                            val ink = f.items.count { it.type == "INK" }
                                            if (pictures > 0) bits.add("$pictures picture${if (pictures == 1) "" else "s"}")
                                            if (recordings > 0) bits.add("$recordings recording${if (recordings == 1) "" else "s"}")
                                            if (ink > 0) bits.add(if (ink == 1) "handwriting" else "$ink handwriting")
                                            if (bits.isNotEmpty()) {
                                                Text(bits.joinToString(" · "), style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                        if (c.tags.isNotBlank()) {
                                            Text("Tags: ${c.tags}", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        Text("Import into", style = MaterialTheme.typography.labelMedium)
                        Box {
                            OutlinedButton(onClick = { menu = true }) {
                                Text(if (target == 0L) "New deck" else decks.firstOrNull { it.id == target }?.name ?: "Choose deck")
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("New deck") }, onClick = { target = 0L; menu = false })
                                decks.forEach { d ->
                                    DropdownMenuItem(text = { Text(d.name) }, onClick = { target = d.id; menu = false })
                                }
                            }
                        }
                        if (target == 0L) {
                            OutlinedTextField(
                                newName,
                                { newName = it },
                                label = { Text("New deck name") },
                                singleLine = true,
                                shape = fieldShape(),
                                colors = fieldColors(),
                                modifier = Modifier.fillMaxWidth().neumorphField()
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = back) { Text("Cancel") }
                        Button(
                            enabled = result.cards.isNotEmpty() && !busy && !loading,
                            onClick = {
                                val u = pickedUri
                                if (u != null && !busy) {
                                    busy = true
                                    scope.launch {
                                        try {
                                            val deckId = if (target == 0L) {
                                                dao.insertDeck(Deck(name = newName.trim().ifBlank { "Imported" }))
                                            } else target
                                            val out = CardPackageStore.importPackage(ctx, db, u, deckId)
                                            busy = false
                                            if (out.error != null) {
                                                toast(ctx, out.error)
                                            } else {
                                                val skip = if (out.skipped > 0) " (${out.skipped} row(s) skipped)" else ""
                                                toast(ctx, "Imported ${out.cards} card${if (out.cards == 1) "" else "s"}$skip")
                                                back()
                                            }
                                        } catch (e: Exception) {
                                            busy = false
                                            toast(ctx, "Import failed: ${e.message}")
                                        }
                                    }
                                }
                            }
                        ) {
                            val count = result.cards.size
                            Text(if (busy) "Importing…" else "Import $count card${if (count == 1) "" else "s"}")
                        }
                    }
                }
            } else if (!loading && pickedUri != null) {
                Spacer(Modifier.height(12.dp))
                Text("Reading…", style = MaterialTheme.typography.bodySmall)
            } else if (pickedUri == null) {
                Spacer(Modifier.height(24.dp))
                Text("No file chosen yet.", style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

private fun packageDisplayName(ctx: Context, uri: Uri): String {
    var name: String? = null
    try {
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) name = c.getString(idx)
        }
    } catch (e: Exception) {
        // ignore
    }
    return name ?: uri.lastPathSegment ?: "ZIP file"
}
