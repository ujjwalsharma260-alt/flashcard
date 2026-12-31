@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.flashcards.app

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.saveable.rememberSaveable
import com.flashcards.app.study.ResumeBehavior
import kotlin.math.max
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

fun stateLabel(state: Int, suspended: Int): String =
    if (suspended == 1) "Suspended" else when (state) {
        0 -> "New"
        1 -> "Learning"
        2 -> "Review"
        else -> "Relearning"
    }

@Composable
fun CardRowItem(r: CardRow, selected: Boolean, showDeck: Boolean, onClick: () -> Unit, onLong: () -> Unit) {
    AppCard(
        modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLong),
        fill = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    ) {
        Column(Modifier.padding(12.dp)) {
            Text((if (r.fav == 1) "★ " else "") + (if (r.bookmark == 1) "🔖 " else "") + (r.preview ?: "(handwriting / image / voice)").take(120), maxLines = 2)
            val extra = listOfNotNull(stateLabel(r.state, r.suspended), if (showDeck) r.deckName else null, r.tags.ifBlank { null })
            Text(extra.joinToString("  ·  "), style = MaterialTheme.typography.labelSmall)
        }
    }
}

// ---------- home ----------

@Composable
fun HomeScreen(
    db: Db, theme: Int, onTheme: (Int) -> Unit,
    open: (Long) -> Unit, study: (Long, Int, ResumeBehavior) -> Unit, browse: (String) -> Unit, editCard: (Long, Long) -> Unit, importText: (Long, String) -> Unit,
    openSettings: () -> Unit, openHelp: () -> Unit, openKolb: () -> Unit, openPackageImport: () -> Unit,
    openReminders: () -> Unit, studyReminder: (Long, List<Long>, Long) -> Unit
) {
    val dao = db.dao()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val flow = remember { dao.decks() }
    val decks by flow.collectAsState(emptyList())
    var q by rememberSaveable { mutableStateOf("") }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    val homeList = rememberLazyListState()
    val hitFlow = remember(q) {
        if (q.isBlank()) flowOf(emptyList<CardRow>()) else dao.browse(CardSearch.build(q.trim(), 0L, System.currentTimeMillis()))
    }
    val hits by hitFlow.collectAsState(emptyList())
    var dialog by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var tileMenu by remember { mutableStateOf(0L) }
    var showDeckOptions by remember { mutableStateOf(false) }
    var selectedDeckId by remember { mutableStateOf(0L) }
    var renameTarget by remember { mutableStateOf<DeckInfo?>(null) }
    var deleteTarget by remember { mutableStateOf<DeckInfo?>(null) }
    var renameText by remember { mutableStateOf("") }
    var csvDeck by remember { mutableStateOf(0L) }
    var deckZipId by remember { mutableStateOf(0L) }
    var deckBackupId by remember { mutableStateOf(0L) }
    var folderText by remember { mutableStateOf("") }
    var moveTarget by remember { mutableStateOf<DeckInfo?>(null) }
    var moveFolder by remember { mutableStateOf("") }
    var reminderGroups by remember { mutableStateOf<List<ReminderGroup>>(emptyList()) }
    var reminderNow by remember { mutableStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            try { ReminderScheduler.syncDueNotifications(ctx, db) } catch (e: Exception) { }
            reminderGroups = loadReminderGroups(db)
            reminderNow = System.currentTimeMillis()
            kotlinx.coroutines.delay(15_000L)
        }
    }
    val dueReminders = reminderGroups.filter { it.at <= reminderNow }
    val upcomingReminders = reminderGroups.filter { it.at > reminderNow }
    val allReminders = dueReminders + upcomingReminders
    val shown = decks.filter { q.isBlank() || it.name.contains(q.trim(), ignoreCase = true) }
    val grouped = shown.groupBy { it.folder.ifBlank { "Uncategorized" } }
    val folderNames = grouped.keys.sortedBy { it.lowercase() }
    val hasFolders = folderNames.any { it != "Uncategorized" }

    val exportL = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            val msg = try { Backup.export(ctx, db, uri) } catch (e: Exception) { "Export failed: ${e.message}" }
            toast(ctx, msg)
        }
    }
    val importL = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val msg = try { Backup.restore(ctx, db, uri) } catch (e: Exception) { "Import failed: this is not a valid backup file" }
            toast(ctx, msg)
        }
    }
    val tsvFileL = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val t = readUriText(ctx, uri)
            if (t.isNullOrBlank()) toast(ctx, "Could not read that file") else importText(0L, t.removePrefix("\uFEFF"))
        }
    }
    val exportCsvL = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch {
            val ok = try { writeUriText(ctx, uri, Csv.fromItemsCsv(dao.allItems())) } catch (e: Exception) { false }
            toast(ctx, if (ok) "Exported all cards as CSV (text and formulas only; use Export ZIP for pictures, recordings and handwriting)" else "Export failed")
        }
    }
    val exportDeckCsvL = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch {
            val ok = try { writeUriText(ctx, uri, Csv.deckCsv(dao, csvDeck)) } catch (e: Exception) { false }
            toast(ctx, if (ok) "CSV exported (text and formulas only; use Export ZIP for pictures, recordings and handwriting)" else "Export failed")
        }
    }
    val exportDeckZipL = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            val msg = try {
                CardPackageStore.export(ctx, db, dao.cardsOfDeck(deckZipId).map { it.id }, uri)
            } catch (e: Exception) { "Export failed: ${e.message}" }
            toast(ctx, msg)
        }
    }
    val exportDeckBackupL = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            val msg = try { Backup.exportDeck(ctx, db, deckBackupId, uri) } catch (e: Exception) { "Export failed: ${e.message}" }
            toast(ctx, msg)
        }
    }
    val exportAllZipL = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            val msg = try {
                CardPackageStore.export(ctx, db, dao.allCards().map { it.id }, uri)
            } catch (e: Exception) { "Export failed: ${e.message}" }
            toast(ctx, msg)
        }
    }

    val deckTile: @Composable (DeckInfo) -> Unit = { d ->
        AppCard(
            modifier = Modifier.fillMaxWidth().combinedClickable(onClick = { selectedDeckId = d.id; showDeckOptions = true }, onLongClick = { tileMenu = d.id })
        ) {
            Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(d.name, style = MaterialTheme.typography.titleLarge)
                    Text("${d.total} cards  ·  ${d.due + d.fresh} to study  (${d.fresh} new, ${d.due} wrong)")
                }
                Box {
                    IconButton(onClick = { tileMenu = d.id }) { Icon(Icons.Default.MoreVert, contentDescription = "Deck menu") }
                    DropdownMenu(expanded = tileMenu == d.id, onDismissRequest = { tileMenu = 0L }) {
                        DropdownMenuItem(text = { Text("Browse / edit cards") }, onClick = { tileMenu = 0L; open(d.id) })
                        DropdownMenuItem(text = { Text("Export deck as CSV") }, onClick = {
                            tileMenu = 0L
                            csvDeck = d.id
                            exportDeckCsvL.launch(d.name.replace(Regex("""[\\/:*?"<>|]"""), "_") + ".csv")
                        })
                        DropdownMenuItem(text = { Text("Export deck as ZIP (cards + media)") }, onClick = {
                            tileMenu = 0L
                            deckZipId = d.id
                            val safe = d.name.replace(Regex("""[\\/:*?"<>|]"""), "_")
                            exportDeckZipL.launch("$safe-package.zip")
                        })
                        DropdownMenuItem(text = { Text("Export deck as Backup (.zip)") }, onClick = {
                            tileMenu = 0L
                            deckBackupId = d.id
                            val safe = d.name.replace(Regex("""[\\/:*?"<>|]"""), "_")
                            exportDeckBackupL.launch("$safe-backup.zip")
                        })
                        DropdownMenuItem(text = { Text("Rename") }, onClick = { tileMenu = 0L; renameText = d.name; renameTarget = d })
                        DropdownMenuItem(text = { Text("Move to folder") }, onClick = { tileMenu = 0L; moveTarget = d; moveFolder = d.folder })
                        DropdownMenuItem(text = { Text("Delete deck") }, onClick = { tileMenu = 0L; deleteTarget = d })
                    }
                }
            }
        }
    }

    LaunchedEffect(searchOpen) {
        if (searchOpen) {
            try { searchFocus.requestFocus() } catch (e: Exception) { }
        }
    }

    Scaffold(
        topBar = {
            if (searchOpen) {
                TopAppBar(
                    title = {
                        OutlinedTextField(
                            value = q,
                            onValueChange = { q = it },
                            placeholder = { Text("Search decks and cards") },
                            singleLine = true,
                            shape = fieldShape(),
                            colors = fieldColors(),
                            modifier = Modifier.fillMaxWidth().focusRequester(searchFocus).neumorphField()
                        )
                    },
                    actions = {
                        IconButton(onClick = openReminders, modifier = Modifier.neumorphIcon()) {
                            Text("🔔", fontSize = 18.sp)
                        }
                        IconButton(onClick = { searchOpen = false; q = "" }, modifier = Modifier.neumorphIcon()) {
                            Icon(Icons.Default.Close, contentDescription = "Close search")
                        }
                    }
                )
            } else {
                TopAppBar(title = { Text("My Decks") }, actions = {
                    IconButton(onClick = openReminders, modifier = Modifier.neumorphIcon()) {
                        Text("🔔", fontSize = 18.sp)
                    }
                    IconButton(onClick = { searchOpen = true }, modifier = Modifier.neumorphIcon()) {
                        Icon(Icons.Default.Search, contentDescription = "Search")
                    }
                    Box {
                        IconButton(onClick = { menu = true }, modifier = Modifier.neumorphIcon()) { Icon(Icons.Default.MoreVert, contentDescription = "Menu") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Settings") }, onClick = { menu = false; openSettings() })
                            DropdownMenuItem(text = { Text("Help") }, onClick = { menu = false; openHelp() })
                            DropdownMenuItem(text = { Text("Import CSV/TSV file") }, onClick = { menu = false; tsvFileL.launch(arrayOf("text/csv", "text/comma-separated-values", "text/tab-separated-values", "text/plain", "*/*")) })
                            DropdownMenuItem(text = { Text("Import ZIP (cards + media)") }, onClick = { menu = false; openPackageImport() })
                            DropdownMenuItem(text = { Text("Export all cards as CSV") }, onClick = { menu = false; exportCsvL.launch("flashcards.csv") })
                            DropdownMenuItem(text = { Text("Export all cards as ZIP (cards + media)") }, onClick = { menu = false; exportAllZipL.launch("flashcards-package.zip") })
                            DropdownMenuItem(text = { Text("Copy TSV template") }, onClick = { menu = false; copyToClipboard(ctx, Tsv.TEMPLATE); toast(ctx, "Template copied") })
                            DropdownMenuItem(text = { Text("Export backup (Drive/OneDrive)") }, onClick = { menu = false; exportL.launch("flashcards-backup.zip") })
                            DropdownMenuItem(text = { Text("Import backup") }, onClick = { menu = false; importL.launch(arrayOf("*/*")) })
                        }
                    }
                })
            }
        },
        floatingActionButton = {
            if (!searchOpen) ExtendedFloatingActionButton(onClick = { name = ""; folderText = ""; dialog = true }) { Text("+ Create Deck") }
        }
    ) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val t = clipboardText(ctx)
                    if (t.isNullOrBlank()) toast(ctx, "Clipboard is empty. Copy the TSV from your AI first.") else importText(0L, t)
                }) { Text("Import from Clipboard") }
                OutlinedButton(onClick = { browse("") }) { Text("All cards") }
            }
            if (shown.isEmpty() && hits.isEmpty()) Text(if (q.isBlank()) "No decks yet. Tap + Create Deck." else "Nothing matches \"$q\".", Modifier.padding(24.dp))
            LazyColumn(state = homeList, verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 88.dp)) {
                if (q.isBlank()) {
                    if (allReminders.isNotEmpty()) {
                        item(key = "reminders") {
                            AppCard(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        if (dueReminders.isNotEmpty()) "⏰ Reminder: time to revise" else "🔔 Reminders",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    allReminders.forEachIndexed { idx, g ->
                                        val isDue = g.at <= reminderNow
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(
                                                Modifier.weight(1f).clickable { studyReminder(g.deckId, g.cardIds, g.at) }
                                            ) {
                                                val n = g.cardIds.size
                                                Text(
                                                    "${g.deckName}: $n wrong card${if (n == 1) "" else "s"}",
                                                    style = MaterialTheme.typography.bodyMedium
                                                )
                                                Text(
                                                    (if (isDue) "Due now · tap to study now" else "Upcoming · tap to study early") +
                                                        " · ${formatReminderTime(g.at)}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            TextButton(onClick = {
                                                scope.launch {
                                                    ReminderScheduler.dismissReminder(ctx, db, g.deckId, g.cardIds, g.at)
                                                    reminderGroups = loadReminderGroups(db)
                                                }
                                            }) { Text("Dismiss") }
                                        }
                                        if (idx < allReminders.lastIndex) HorizontalDivider()
                                    }
                                    Row(
                                        Modifier.fillMaxWidth().clickable { openReminders() },
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "Open Reminders",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            "›",
                                            style = MaterialTheme.typography.titleLarge,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                    item(key = "kolbs") {
                        AppCard(
                            modifier = Modifier.fillMaxWidth().clickable { openKolb() }
                        ) {
                            Column(Modifier.padding(16.dp)) {
                                Text("KOLBS", style = MaterialTheme.typography.titleLarge)
                                Text("Reflect on your week and plan small improvements")
                            }
                        }
                    }
                }
                if (hasFolders) {
                    folderNames.forEach { folder ->
                        item(key = "h-$folder") {
                            Text(folder, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 2.dp))
                        }
                        items(grouped.getValue(folder), key = { "d${it.id}" }) { d -> deckTile(d) }
                    }
                } else {
                    items(shown, key = { "d${it.id}" }) { d -> deckTile(d) }
                }
                if (hits.isNotEmpty()) {
                    item { Text("Matching cards", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp)) }
                    items(hits, key = { "c${it.id}" }) { h ->
                        CardRowItem(h, false, true, { editCard(h.deckId, h.id) }, { })
                    }
                }
            }
        }
    }
    renameTarget?.let { t ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename deck") },
            text = { OutlinedTextField(renameText, { renameText = it }, singleLine = true, shape = fieldShape(), colors = fieldColors(), modifier = Modifier.neumorphField(labelled = false)) },
            confirmButton = {
                TextButton(onClick = {
                    if (renameText.isNotBlank()) scope.launch { dao.renameDeck(t.id, renameText.trim()) }
                    renameTarget = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } }
        )
    }
    moveTarget?.let { t ->
        AlertDialog(
            onDismissRequest = { moveTarget = null },
            title = { Text("Move to folder") },
            text = { Column {
                OutlinedTextField(moveFolder, { moveFolder = it }, label = { Text("Folder") }, singleLine = true, shape = fieldShape(), colors = fieldColors(), modifier = Modifier.neumorphField(labelled = false))
                val existing = decks.map { it.folder }.filter { it.isNotBlank() && it != "Uncategorized" }.distinct()
                if (existing.isNotEmpty()) {
                    Text("Existing folders", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp))
                    existing.forEach { f -> TextButton(onClick = { moveFolder = f }) { Text(f) } }
                }
            } },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { dao.setDeckFolder(t.id, moveFolder.trim().ifBlank { "Uncategorized" }) }
                    moveTarget = null
                }) { Text("Move") }
            },
            dismissButton = { TextButton(onClick = { moveTarget = null }) { Text("Cancel") } }
        )
    }
    deleteTarget?.let { t ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete \"${t.name}\" and its ${t.total} cards? This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    scope.launch { dao.deleteDeckItems(t.id); dao.deleteDeckCards(t.id); dao.deleteDeck(t.id) }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } }
        )
    }
    if (dialog) AlertDialog(
        onDismissRequest = { dialog = false },
        title = { Text("New deck") },
        text = { Column {
            OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, shape = fieldShape(), colors = fieldColors(), modifier = Modifier.neumorphField())
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(folderText, { folderText = it }, label = { Text("Folder (e.g. Chemistry)") }, singleLine = true, shape = fieldShape(), colors = fieldColors(), modifier = Modifier.neumorphField())
        } },
        confirmButton = {
            TextButton(onClick = {
                if (name.isNotBlank()) scope.launch { dao.insertDeck(Deck(name = name.trim(), folder = folderText.trim().ifBlank { "Uncategorized" })) }
                dialog = false
            }) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = { dialog = false }) { Text("Cancel") } }
    )
    if (showDeckOptions) AlertDialog(
        onDismissRequest = { showDeckOptions = false },
        title = { Text("Study deck") },
        text = { Column {
            DropdownMenuItem(text = { Text("Start over") }, onClick = {
                showDeckOptions = false
                if (selectedDeckId > 0) {
                    val deckId = selectedDeckId
                    Resume.clear(ctx, deckId, 0)
                    study(deckId, 0, ResumeBehavior.Fresh)
                }
            })
            DropdownMenuItem(text = { Text("Continue from where we left off") }, onClick = {
                showDeckOptions = false
                if (selectedDeckId > 0) {
                    val deckId = selectedDeckId
                    study(deckId, 0, ResumeBehavior.Continue)
                }
            })
            DropdownMenuItem(text = { Text("Review all cards in series") }, onClick = {
                showDeckOptions = false
                if (selectedDeckId > 0) {
                    val deckId = selectedDeckId
                    study(deckId, 5, ResumeBehavior.Ask)
                }
            })
        } },
        confirmButton = { TextButton(onClick = { showDeckOptions = false }) { Text("Cancel") } }
    )
}

// ---------- deck / card browser (deckId 0 = all decks) ----------

@Composable
fun DeckScreen(
    db: Db, deckId: Long, initialQuery: String, back: () -> Unit,
    edit: (Long, Long) -> Unit, newInk: (Long) -> Unit, study: (Int, ResumeBehavior) -> Unit, importText: (String) -> Unit
) {
    val dao = db.dao()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val requestNotificationPermission = rememberNotificationPermission()
    val infoFlow = remember { dao.decks() }
    val infos by infoFlow.collectAsState(emptyList())
    val info = infos.firstOrNull { it.id == deckId }
    var q by rememberSaveable { mutableStateOf(initialQuery) }
    var newest by rememberSaveable { mutableStateOf(deckId == 0L) }
    val deckList = rememberLazyListState()
    var firstRun by remember { mutableStateOf(true) }
    LaunchedEffect(q, newest) { if (firstRun) firstRun = false else deckList.scrollToItem(0) }
    val cardFlow = remember(q, newest) { dao.browse(CardSearch.build(q, deckId, System.currentTimeMillis(), newest)) }
    val countsFlow = remember { dao.studyCounts(deckId, max(1, AppSettings.streakN), startOfTodayMs()) }
    val counts by countsFlow.collectAsState(null)
    val cards by cardFlow.collectAsState(emptyList())
    val tagFlow = remember { dao.tagLists(deckId) }
    val tagLists by tagFlow.collectAsState(emptyList())
    val allTags = remember(tagLists) {
        tagLists.flatMap { it.split(Regex("\\s+")) }.filter { it.isNotBlank() }.distinct().sorted()
    }
    var selected by remember { mutableStateOf(setOf<Long>()) }
    val selecting = selected.isNotEmpty()
    var confirmDeleteDeck by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf("") }
    var tagDialog by remember { mutableStateOf(0) }   // 1 = add, 2 = remove
    var tagText by remember { mutableStateOf("") }
    var moveDialog by remember { mutableStateOf(false) }
    var mergeDialog by remember { mutableStateOf(false) }
    var confirmDeleteCards by remember { mutableStateOf(false) }
    var exportIds by remember { mutableStateOf<List<Long>>(emptyList()) }
    var wrongCards by remember { mutableStateOf<List<Flashcard>>(emptyList()) }
    var wrongLabels by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    var wrongRefresh by remember { mutableStateOf(0) }
    var wrongDialog by remember { mutableStateOf(false) }

    LaunchedEffect(deckId, wrongRefresh) {
        if (deckId != 0L) {
            val list = dao.cardsOfDeck(deckId)
                .filter { it.misses > 0 && it.suspended == 0 }
                .sortedBy { it.id }
            val labels = mutableMapOf<Long, String>()
            for (c in list) {
                val txt = dao.items(c.id).firstOrNull { it.face == 0 && it.data.isNotBlank() }?.data?.take(80)
                labels[c.id] = txt ?: "Card #${c.id}"
            }
            wrongCards = list
            wrongLabels = labels
        } else {
            wrongCards = emptyList()
            wrongLabels = emptyMap()
        }
    }

    BackHandler(selecting) { selected = emptySet() }

    val tsvFileL = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val t = readUriText(ctx, uri)
            if (t.isNullOrBlank()) toast(ctx, "Could not read that file") else importText(t)
        }
    }
    val exportTsvL = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/tab-separated-values")) { uri ->
        if (uri != null) scope.launch {
            val ok = try { writeUriText(ctx, uri, Tsv.deckTsv(dao, deckId)) } catch (e: Exception) { false }
            toast(ctx, if (ok) "TSV exported (text and formulas only; use Export ZIP for pictures, recordings and handwriting)" else "Export failed")
        }
    }
    // NEW: Launcher for single deck backup
    val exportDeckL = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            val msg = try { Backup.exportDeck(ctx, db, deckId, uri) } catch (e: Exception) { "Export failed: ${e.message}" }
            toast(ctx, msg)
        }
    }
    val exportIdsL = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/tab-separated-values")) { uri ->
        if (uri != null) scope.launch {
            val ok = try { writeUriText(ctx, uri, Tsv.idsTsv(dao, exportIds)) } catch (e: Exception) { false }
            toast(ctx, if (ok) "Exported ${exportIds.size} cards as TSV" else "Export failed")
        }
    }
    val exportCsvL = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch {
            val ok = try { writeUriText(ctx, uri, Csv.deckCsv(dao, deckId)) } catch (e: Exception) { false }
            toast(ctx, if (ok) "CSV exported (text and formulas only; use Export ZIP for pictures, recordings and handwriting)" else "Export failed")
        }
    }
    val exportIdsCsvL = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch {
            val ok = try { writeUriText(ctx, uri, Csv.idsCsv(dao, exportIds)) } catch (e: Exception) { false }
            toast(ctx, if (ok) "Exported ${exportIds.size} cards as CSV" else "Export failed")
        }
    }
    val exportDeckZipL = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            val msg = try {
                CardPackageStore.export(ctx, db, dao.cardsOfDeck(deckId).map { it.id }, uri)
            } catch (e: Exception) { "Export failed: ${e.message}" }
            toast(ctx, msg)
        }
    }
    val exportIdsZipL = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            val msg = try {
                CardPackageStore.export(ctx, db, exportIds, uri)
            } catch (e: Exception) { "Export failed: ${e.message}" }
            toast(ctx, msg)
        }
    }

    fun runBulk(done: String, block: suspend (List<Long>) -> Unit) {
        val ids = selected.toList()
        scope.launch {
            try { block(ids); toast(ctx, done) } catch (e: Exception) { toast(ctx, "Failed: ${e.message}") }
            selected = emptySet()
        }
    }

    Scaffold(topBar = {
        if (selecting) {
            TopAppBar(
                title = { Text("${selected.size} selected") },
                navigationIcon = { IconButton(onClick = { selected = emptySet() }, modifier = Modifier.neumorphIcon()) { Icon(Icons.Default.Close, contentDescription = "Cancel selection") } },
                actions = {
                    TextButton(onClick = { selected = cards.map { it.id }.toSet() }) { Text("All") }
                    Box {
                        IconButton(onClick = { menu = true }, modifier = Modifier.neumorphIcon()) { Icon(Icons.Default.MoreVert, contentDescription = "Actions") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("⭐ Favorite") }, onClick = { menu = false; runBulk("Favorited") { Bulk.setFav(db, it, 1) } })
                            DropdownMenuItem(text = { Text("🔖 Bookmark") }, onClick = { menu = false; runBulk("Bookmarked") { Bulk.setBookmark(db, it, 1) } })
                            DropdownMenuItem(text = { Text("Remove bookmark") }, onClick = { menu = false; runBulk("Updated") { Bulk.setBookmark(db, it, 0) } })
                            DropdownMenuItem(text = { Text("Remove favorite") }, onClick = { menu = false; runBulk("Updated") { Bulk.setFav(db, it, 0) } })
                            DropdownMenuItem(text = { Text("Suspend") }, onClick = { menu = false; runBulk("Suspended") { Bulk.setSuspended(db, it, 1) } })
                            DropdownMenuItem(text = { Text("Unsuspend") }, onClick = { menu = false; runBulk("Unsuspended") { Bulk.setSuspended(db, it, 0) } })
                            DropdownMenuItem(text = { Text("Add tag…") }, onClick = { menu = false; tagText = ""; tagDialog = 1 })
                            DropdownMenuItem(text = { Text("Remove tag…") }, onClick = { menu = false; tagText = ""; tagDialog = 2 })
                            DropdownMenuItem(text = { Text("Move to deck…") }, onClick = { menu = false; moveDialog = true })
                            DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menu = false; runBulk("Duplicated") { Bulk.duplicateCards(ctx, db, it) } })
                            DropdownMenuItem(text = { Text("Export TSV") }, onClick = { menu = false; exportIds = selected.toList(); exportIdsL.launch("cards.tsv") })
                            DropdownMenuItem(text = { Text("Export CSV") }, onClick = { menu = false; exportIds = selected.toList(); exportIdsCsvL.launch("cards.csv") })
                            DropdownMenuItem(text = { Text("Export ZIP (cards + media)") }, onClick = { menu = false; exportIds = selected.toList(); exportIdsZipL.launch("cards-package.zip") })
                            DropdownMenuItem(text = { Text("Delete…") }, onClick = { menu = false; confirmDeleteCards = true })
                        }
                    }
                }
            )
        } else {
            TopAppBar(
                title = { if (deckId == 0L) Text("Cards") },
                navigationIcon = { BackIcon(back) },
                actions = {
                    Box {
                        IconButton(onClick = { menu = true }, modifier = Modifier.neumorphIcon()) { Icon(Icons.Default.MoreVert, contentDescription = "Menu") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            if (q.isNotBlank()) {
                                Text("Search results", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                                DropdownMenuItem(text = { Text("Export TSV of these results") }, onClick = {
                                    menu = false; exportIds = cards.map { it.id }; exportIdsL.launch("cards.tsv")
                                })
                                DropdownMenuItem(text = { Text("Export CSV of these results") }, onClick = {
                                    menu = false; exportIds = cards.map { it.id }; exportIdsCsvL.launch("cards.csv")
                                })
                                DropdownMenuItem(text = { Text("Export ZIP of these results (cards + media)") }, onClick = {
                                    menu = false; exportIds = cards.map { it.id }; exportIdsZipL.launch("cards-package.zip")
                                })
                                Divider()
                            }
                            if (deckId != 0L) {
                                Text("Study", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                                DropdownMenuItem(text = { Text("Browse / edit cards") }, onClick = { menu = false })
                                Divider()

                                Text("Import", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                                DropdownMenuItem(text = { Text("Import TSV from clipboard") }, onClick = {
                                    menu = false
                                    val t = clipboardText(ctx)
                                    if (t.isNullOrBlank()) toast(ctx, "Clipboard is empty") else importText(t)
                                })
                                DropdownMenuItem(text = { Text("Import CSV/TSV file") }, onClick = { menu = false; tsvFileL.launch(arrayOf("text/csv", "text/comma-separated-values", "text/tab-separated-values", "text/plain", "*/*")) })
                                Divider()

                                Text("Export", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                                DropdownMenuItem(text = { Text("Export deck as TSV") }, onClick = { menu = false; exportTsvL.launch("deck.tsv") })
                                DropdownMenuItem(text = { Text("Export deck as CSV") }, onClick = { menu = false; exportCsvL.launch("deck.csv") })
                                DropdownMenuItem(text = { Text("Export deck as ZIP (cards + media)") }, onClick = {
                                    menu = false
                                    val safe = (info?.name ?: "deck").replace(Regex("""[\\/:*?"<>|]"""), "_")
                                    exportDeckZipL.launch("$safe-package.zip")
                                })
                                DropdownMenuItem(text = { Text("Export deck as Backup (.zip)") }, onClick = { menu = false; exportDeckL.launch("deck-${info?.name ?: "export"}.zip") })
                                Divider()

                                Text("Copy", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                                DropdownMenuItem(text = { Text("Copy deck TSV to clipboard") }, onClick = {
                                    menu = false
                                    scope.launch { copyToClipboard(ctx, Tsv.deckTsv(dao, deckId)); toast(ctx, "Copied") }
                                })
                                DropdownMenuItem(text = { Text("Copy deck CSV to clipboard") }, onClick = {
                                    menu = false
                                    scope.launch { copyToClipboard(ctx, Csv.deckCsv(dao, deckId)); toast(ctx, "Copied") }
                                })
                                DropdownMenuItem(text = { Text("Copy TSV template") }, onClick = { menu = false; copyToClipboard(ctx, Tsv.TEMPLATE); toast(ctx, "Template copied") })
                                DropdownMenuItem(text = { Text("Copy CSV template") }, onClick = {
                                    menu = false
                                    copyToClipboard(ctx, Csv.CSV_TEMPLATE)
                                    toast(ctx, "Template copied")
                                })
                                Divider()

                                Text("Deck", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                                DropdownMenuItem(text = { Text("Rename deck") }, onClick = { menu = false; renameText = info?.name ?: ""; renaming = true })
                                DropdownMenuItem(text = { Text("Duplicate deck") }, onClick = {
                                    menu = false
                                    scope.launch {
                                        val n = try { Bulk.duplicateDeck(ctx, db, deckId, (info?.name ?: "Deck") + " (copy)") } catch (e: Exception) { -1 }
                                        toast(ctx, if (n >= 0) "Deck duplicated ($n cards)" else "Duplicate failed")
                                    }
                                })
                                DropdownMenuItem(text = { Text("Merge into another deck…") }, onClick = { menu = false; mergeDialog = true })
                                Divider()

                                DropdownMenuItem(text = { Text("Delete deck") }, onClick = { menu = false; confirmDeleteDeck = true })
                            }
                        }
                    }
                    if (deckId != 0L) IconButton(onClick = { confirmDeleteDeck = true }) { Icon(Icons.Default.Delete, contentDescription = "Delete deck") }
                }
            )
        }
    }) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp)) {
            if (deckId != 0L) {
                val ready = (info?.let { it.fresh + it.due } ?: 0)
                val setSize = AppSettings.sessionSize
                Text("${info?.total ?: 0} cards  |  ${info?.fresh ?: 0} new  |  ${info?.due ?: 0} wrong")
                AppCard(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Cards per study set", style = MaterialTheme.typography.labelLarge)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(10, 20, 30, 50, 0).forEach { n ->
                                FilterChip(
                                    selected = setSize == n,
                                    onClick = { AppSettings.sessionSize = n; AppSettings.save(ctx) },
                                    label = { Text(if (n == 0) "All" else "$n") }
                                )
                            }
                        }
                        Text(
                            "Study builds sets of new cards and brings wrong cards back to clear them. Quick read = every card, in order, no scheduling.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(onClick = { study(0, ResumeBehavior.Ask) }, enabled = ready > 0, modifier = Modifier.fillMaxWidth()) {
                            Text("Study  (" + (if (setSize in 1 until ready) setSize else ready) + " cards)")
                        }
                        OutlinedButton(onClick = { study(5, ResumeBehavior.Ask) }, enabled = (info?.total ?: 0) > 0, modifier = Modifier.fillMaxWidth()) {
                            Text("📖 Quick read: all cards in order")
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { study(1, ResumeBehavior.Ask) }, enabled = (counts?.bookmarked ?: 0) > 0) { Text("🔖 Bookmarked (${counts?.bookmarked ?: 0})") }
                            OutlinedButton(onClick = { study(2, ResumeBehavior.Ask) }, enabled = (counts?.favorites ?: 0) > 0) { Text("⭐ Favorites (${counts?.favorites ?: 0})") }
                            OutlinedButton(onClick = { study(3, ResumeBehavior.Ask) }, enabled = (counts?.weak ?: 0) > 0) { Text("⚠ Weak (${counts?.weak ?: 0})") }
                            OutlinedButton(onClick = { study(4, ResumeBehavior.Ask) }, enabled = (counts?.missed ?: 0) > 0) { Text("❌ Missed today (${counts?.missed ?: 0})") }
                        }
                    }
                }
                if (wrongCards.isNotEmpty()) {
                    OutlinedButton(
                        onClick = { wrongDialog = true },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                    ) { Text("🔔 Wrong cards to revise (${wrongCards.size})") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { edit(deckId, 0L) }) { Text("+ Add card") }
                    OutlinedButton(onClick = { newInk(deckId) }) { Text("✍ Pen card") }
                }
            }
            OutlinedTextField(q, { q = it }, label = { Text("Search, or use the filters below") }, singleLine = true, shape = fieldShape(), colors = fieldColors(), modifier = Modifier.fillMaxWidth().neumorphField())
            val quick = listOf("favorite", "bookmarked", "suspended", "state:new", "state:learning", "state:review", "due", "overdue", "has:image", "has:audio", "added:today", "added:7d", "added:30d")
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = newest, onClick = { newest = !newest }, label = { Text("↓ Newest first") })
                listOf<String>().plus(quick).plus(allTags.map { "tag:" + it.trimStart('#') }).forEach { t ->
                    FilterChip(selected = CardSearch.has(q, t), onClick = { q = CardSearch.toggle(q, t) }, label = { Text(t) })
                }
            }
            Text("${cards.size} cards shown" + (if (selecting) "  ·  long-press to select more" else "  ·  long-press a card to select"), style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.height(4.dp))
            LazyColumn(state = deckList, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(cards, key = { it.id }) { c ->
                    CardRowItem(
                        c, c.id in selected, deckId == 0L,
                        onClick = {
                            if (selecting) selected = if (c.id in selected) selected - c.id else selected + c.id
                            else edit(c.deckId, c.id)
                        },
                        onLong = { selected = selected + c.id }
                    )
                }
            }
        }
    }

    if (renaming) AlertDialog(
        onDismissRequest = { renaming = false },
        title = { Text("Rename deck") },
        text = { OutlinedTextField(renameText, { renameText = it }, singleLine = true, shape = fieldShape(), colors = fieldColors(), modifier = Modifier.neumorphField(labelled = false)) },
        confirmButton = {
            TextButton(onClick = {
                if (renameText.isNotBlank()) scope.launch { dao.renameDeck(deckId, renameText.trim()) }
                renaming = false
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } }
    )
    if (confirmDeleteDeck) AlertDialog(
        onDismissRequest = { confirmDeleteDeck = false },
        title = { Text("Delete this deck and its ${info?.total ?: 0} cards? This cannot be undone.") },
        confirmButton = {
            TextButton(onClick = {
                confirmDeleteDeck = false
                scope.launch { dao.deleteDeckItems(deckId); dao.deleteDeckCards(deckId); dao.deleteDeck(deckId); back() }
            }) { Text("Delete") }
        },
        dismissButton = { TextButton(onClick = { confirmDeleteDeck = false }) { Text("Cancel") } }
    )
    if (confirmDeleteCards) AlertDialog(
        onDismissRequest = { confirmDeleteCards = false },
        title = { Text("This will delete ${selected.size} cards. Continue?") },
        confirmButton = {
            TextButton(onClick = { confirmDeleteCards = false; runBulk("Deleted") { Bulk.delete(db, it) } }) { Text("Delete") }
        },
        dismissButton = { TextButton(onClick = { confirmDeleteCards = false }) { Text("Cancel") } }
    )
    if (tagDialog != 0) AlertDialog(
        onDismissRequest = { tagDialog = 0 },
        title = { Text(if (tagDialog == 1) "Add tag to ${selected.size} cards" else "Remove tag from ${selected.size} cards") },
        text = { OutlinedTextField(tagText, { tagText = it }, label = { Text("Tag, e.g. class-12") }, singleLine = true, shape = fieldShape(), colors = fieldColors(), modifier = Modifier.neumorphField()) },
        confirmButton = {
            TextButton(onClick = {
                val t = tagText
                val adding = tagDialog == 1
                tagDialog = 0
                if (t.isNotBlank()) runBulk(if (adding) "Tag added" else "Tag removed") { ids ->
                    if (adding) Bulk.addTag(db, ids, t) else Bulk.removeTag(db, ids, t)
                }
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = { tagDialog = 0 }) { Text("Cancel") } }
    )
    if (moveDialog) AlertDialog(
        onDismissRequest = { moveDialog = false },
        title = { Text("Move ${selected.size} cards to…") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                infos.forEach { d ->
                    TextButton(onClick = { moveDialog = false; runBulk("Moved to ${d.name}") { Bulk.move(db, it, d.id) } }) { Text(d.name) }
                }
            }
        },
        confirmButton = { },
        dismissButton = { TextButton(onClick = { moveDialog = false }) { Text("Cancel") } }
    )
    if (wrongDialog) AlertDialog(
        onDismissRequest = { wrongDialog = false },
        title = { Text("Wrong cards (${wrongCards.size})") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                wrongCards.forEach { c ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                            Text(wrongLabels[c.id] ?: "Card #${c.id}", maxLines = 2)
                            if (c.reminderAt > 0) {
                                Text(
                                    "⏰ " + formatReminderTime(c.reminderAt),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        TextButton(onClick = {
                            pickReminderDateTime(ctx) { at ->
                                requestNotificationPermission {
                                    scope.launch {
                                        try {
                                            ReminderScheduler.setReminder(ctx, db, deckId, listOf(c.id), at)
                                            toast(ctx, "Reminder set")
                                            wrongRefresh += 1
                                        } catch (e: Exception) { toast(ctx, "Could not set reminder") }
                                    }
                                }
                            }
                        }) { Text("⏰ Set") }
                    }
                }
                if (wrongCards.size > 1) {
                    TextButton(onClick = {
                        pickReminderDateTime(ctx) { at ->
                            requestNotificationPermission {
                                scope.launch {
                                    try {
                                        ReminderScheduler.setReminder(ctx, db, deckId, wrongCards.map { it.id }, at)
                                        toast(ctx, "Reminder set for all wrong cards")
                                        wrongRefresh += 1
                                    } catch (e: Exception) { toast(ctx, "Could not set reminder") }
                                }
                            }
                        }
                    }) { Text("⏰ Remind me to revise all") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { wrongDialog = false }) { Text("Close") } }
    )
    if (mergeDialog) AlertDialog(
        onDismissRequest = { mergeDialog = false },
        title = { Text("Move all cards into…  (this deck is then deleted)") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                infos.filter { it.id != deckId }.forEach { d ->
                    TextButton(onClick = {
                        mergeDialog = false
                        scope.launch { Bulk.mergeDecks(db, deckId, d.id); toast(ctx, "Merged into ${d.name}"); back() }
                    }) { Text(d.name) }
                }
            }
        },
        confirmButton = { },
        dismissButton = { TextButton(onClick = { mergeDialog = false }) { Text("Cancel") } }
    )
}
