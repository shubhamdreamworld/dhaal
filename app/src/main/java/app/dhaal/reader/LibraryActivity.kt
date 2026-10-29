package app.dhaal.reader

import android.app.DownloadManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dhaal.DhaalApp
import app.dhaal.ui.DhaalTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Menu → Library: your books on the phone, free catalogs, and reading stats. */
class LibraryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Light status-bar icons on the dark themes (Nova and Dark), dark ones on Light.
        val theme = (application as DhaalApp).prefs.value.theme
        val dark = theme == app.dhaal.data.ThemeMode.Future || theme == app.dhaal.data.ThemeMode.Dark ||
            theme == app.dhaal.data.ThemeMode.System && (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        val bars = if (dark) androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            else androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        super.onCreate(savedInstanceState)
        val prefs = (application as DhaalApp).prefs
        setContent {
            val p by prefs.state.collectAsState()
            DhaalTheme(p.theme, false) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                    LibraryScreen(onBack = ::finish)
                }
            }
        }
    }
}

private enum class LibTab(val label: String) { Books("Books"), Catalogs("Free books"), Stats("Stats") }

@Composable
fun LibraryScreen(onBack: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(LibTab.Books) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Box(Modifier.weight(1f)) {
            when (tab) {
                LibTab.Books -> BooksPage(onBack)
                LibTab.Catalogs -> CatalogsPage(onBack)
                LibTab.Stats -> StatsPage(onBack)
            }
        }
        NavigationBar {
            LibTab.entries.forEach { t ->
                NavigationBarItem(
                    selected = tab == t, onClick = { tab = t },
                    icon = { Icon(when (t) { LibTab.Books -> Icons.Rounded.LibraryBooks; LibTab.Catalogs -> Icons.Rounded.Public; LibTab.Stats -> Icons.Rounded.BarChart }, null) },
                    label = { Text(t.label) },
                )
            }
        }
    }
}

@Composable
internal fun LibHeader(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        actions()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BooksPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val lib = remember { Library.get(context) }
    val scope = rememberCoroutineScope()
    val books by lib.dao.books().collectAsState(initial = null)
    var filter by rememberSaveable { mutableStateOf("All") }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<BookEntity?>(null) }
    var downloads by remember { mutableStateOf(false) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) ReaderEntry.openFile(context, uri)
    }

    Column(Modifier.fillMaxSize()) {
        LibHeader("Library", onBack) {
            IconButton(onClick = { searching = !searching; if (!searching) query = "" }) { Icon(if (searching) Icons.Rounded.Close else Icons.Rounded.Search, "Search the library") }
            IconButton(onClick = { downloads = true }) { Icon(Icons.Rounded.Download, "From Dhaal's downloads") }
            IconButton(onClick = { pick.launch(Formats.pickTypes) }) { Icon(Icons.Rounded.Add, "Add a book") }
        }
        if (searching) OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), singleLine = true,
            placeholder = { Text("Title or author") }, shape = RoundedCornerShape(16.dp),
        )
        val all = books ?: return@Column
        val collections = all.flatMap { it.collectionList() }.distinct().sorted()
        val filters = listOf("All", "Reading", "Not started", "Finished", "Articles") + collections
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            filters.forEach { f -> FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f) }) }
        }
        val shown = all.filter { b ->
            (query.isBlank() || b.title.contains(query, true) || b.author.contains(query, true)) && when (filter) {
                "All" -> true
                "Reading" -> b.fraction > 0 && !b.finished
                "Not started" -> b.fraction == 0.0 && !b.finished
                "Finished" -> b.finished
                "Articles" -> b.format == "html"
                else -> filter in b.collectionList()
            }
        }
        if (all.isEmpty()) {
            EmptyLibrary(onAdd = { pick.launch(Formats.pickTypes) })
            return@Column
        }
        LazyVerticalGrid(
            GridCells.Adaptive(108.dp), Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val reading = all.filter { it.openedAt > 0 && !it.finished && it.fraction > 0 }.take(1)
            if (filter == "All" && query.isBlank() && reading.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { ContinueCard(lib, reading[0]) { ReaderActivity.open(context, reading[0].id) } }
            }
            if (shown.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Text("Nothing here yet.", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(shown, key = { it.id }) { b ->
                BookTile(lib, b, onOpen = { ReaderActivity.open(context, b.id) }, onMenu = { menuFor = b })
            }
        }
    }

    menuFor?.let { b ->
        BookMenu(lib, b, onDismiss = { menuFor = null }, onAction = { action ->
            menuFor = null
            scope.launch {
                when (action) {
                    "finished" -> lib.setFinished(b, !b.finished)
                    "delete" -> lib.delete(b)
                }
            }
        })
    }
    if (downloads) DownloadsDialog(onDismiss = { downloads = false }) { uri -> downloads = false; ReaderEntry.openFile(context, uri) }
}

@Composable
private fun EmptyLibrary(onAdd: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(Icons.AutoMirrored.Rounded.MenuBook, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text("Your books, on your phone", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            "Add EPUB, PDF, MOBI, AZW3, FB2, CBZ or TXT files, or get free books from Project Gutenberg, Standard Ebooks and the Internet Archive in “Free books”. Your place, bookmarks and notes stay on this phone.",
            textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        TextButton(onClick = onAdd) { Icon(Icons.Rounded.FolderOpen, null); Spacer(Modifier.width(8.dp)); Text("Add a book from your files") }
    }
}

@Composable
private fun coverBitmap(lib: Library, b: BookEntity) = produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, b.cover) {
    value = withContext(Dispatchers.IO) { lib.coverOf(b)?.let { f -> runCatching { BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() }.getOrNull() } }
}

@Composable
private fun Cover(lib: Library, b: BookEntity, modifier: Modifier = Modifier) {
    val bmp by coverBitmap(lib, b)
    Box(modifier.clip(RoundedCornerShape(10.dp))) {
        val img = bmp
        if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else {
            val hue = (b.title.hashCode() and 0xff) / 255f * 360f
            Box(
                Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.hsv(hue, 0.45f, 0.42f), Color.hsv((hue + 40) % 360, 0.5f, 0.25f)))).padding(10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(b.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 5, overflow = TextOverflow.Ellipsis)
            }
        }
        Text(
            b.format.uppercase(), Modifier.align(Alignment.TopEnd).padding(6.dp).background(Color(0x99000000), RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
            color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookTile(lib: Library, b: BookEntity, onOpen: () -> Unit, onMenu: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(12.dp)).combinedClickable(onClick = onOpen, onLongClick = onMenu)) {
        Cover(lib, b, Modifier.fillMaxWidth().aspectRatio(0.68f))
        Spacer(Modifier.height(6.dp))
        if (b.fraction > 0 || b.finished) {
            LinearProgressIndicator(progress = { if (b.finished) 1f else b.fraction.toFloat() }, modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)))
            Spacer(Modifier.height(4.dp))
        }
        Text(b.title, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            when { b.finished -> "Finished"; b.fraction > 0 -> "${(b.fraction * 100).toInt()}%"; else -> b.author.ifBlank { "New" } },
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ContinueCard(lib: Library, b: BookEntity, onOpen: () -> Unit) {
    Surface(onClick = onOpen, shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(lib, b, Modifier.width(56.dp).aspectRatio(0.68f))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Continue reading", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text(b.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOf(b.chapter, "${(b.fraction * 100).toInt()}%").filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(progress = { b.fraction.toFloat() }, modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookMenu(lib: Library, b: BookEntity, onDismiss: () -> Unit, onAction: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf(false) }
    var newCollection by remember { mutableStateOf("") }
    val all by lib.dao.books().collectAsState(initial = emptyList())
    val existing = (all.flatMap { it.collectionList() } + listOf("Favourites", "To read")).distinct().sorted()
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Cover(lib, b, Modifier.width(52.dp).aspectRatio(0.68f))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(b.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(listOf(b.author, b.format.uppercase(), "%.1f MB".format(b.size / 1_048_576.0)).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (b.readMs > 60_000) Text("Read for ${formatDuration(b.readMs)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("Collections", style = MaterialTheme.typography.labelLarge)
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val mine = b.collectionList()
                existing.forEach { c ->
                    FilterChip(selected = c in mine, onClick = {
                        scope.launch { lib.setCollections(b, if (c in mine) mine - c else mine + c) }
                        onDismiss()
                    }, label = { Text(c) })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(newCollection, { newCollection = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text("New collection") }, shape = RoundedCornerShape(14.dp))
                TextButton(enabled = newCollection.isNotBlank(), onClick = {
                    scope.launch { lib.setCollections(b, b.collectionList() + newCollection) }
                    onDismiss()
                }) { Text("Add") }
            }
            Spacer(Modifier.height(8.dp))
            ListItem(
                headlineContent = { Text(if (b.finished) "Mark as not finished" else "Mark as finished") },
                leadingContent = { Icon(Icons.Rounded.DoneAll, null) },
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).combinedClickableCompat { onAction("finished") },
            )
            ListItem(
                headlineContent = { Text("Delete from this phone") },
                leadingContent = { Icon(Icons.Rounded.Delete, null, tint = MaterialTheme.colorScheme.error) },
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).combinedClickableCompat { confirmDelete = true },
            )
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete “${b.title}”?") },
        text = { Text("The file, your place in it, bookmarks and highlights are removed from this phone.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; onAction("delete") }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit) = this.then(Modifier.combinedClickable(onClick = onClick))

internal fun formatDuration(ms: Long): String {
    val min = ms / 60_000
    return if (min < 60) "$min min" else "${min / 60} h ${min % 60} min"
}

/** Books Dhaal downloaded (Android keeps the list); tap one to read it. */
@Composable
private fun DownloadsDialog(onDismiss: () -> Unit, onOpen: (Uri) -> Unit) {
    val context = LocalContext.current
    val files by produceState<List<Pair<String, Uri>>?>(null) {
        value = withContext(Dispatchers.IO) {
            val dm = context.getSystemService(DownloadManager::class.java)
            runCatching {
                dm.query(DownloadManager.Query().setFilterByStatus(DownloadManager.STATUS_SUCCESSFUL))?.use { c ->
                    val out = mutableListOf<Pair<String, Uri>>()
                    while (c.moveToNext()) {
                        val id = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID))
                        val title = c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)).orEmpty()
                        if (Formats.ofName(title) == null || title.endsWith(".html", true) || title.endsWith(".htm", true)) continue
                        dm.getUriForDownloadedFile(id)?.let { out += title to it }
                    }
                    out.reversed()
                }
            }.getOrNull().orEmpty() +
                // Books saved while the VPN was on go through Dhaal's own downloads (Android's
                // download manager can't use Tor).
                withContext(Dispatchers.Main) {
                    app.dhaal.download.Downloads.init(context.applicationContext as app.dhaal.DhaalApp)
                    app.dhaal.download.Downloads.jobs.filter { j ->
                        j.state == app.dhaal.download.SaveState.Done && j.uri != null && Formats.ofName(j.name) != null &&
                            !j.name.endsWith(".html", true) && !j.name.endsWith(".htm", true)
                    }.map { it.name to it.uri!! }
                }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Open from downloads") },
        text = {
            val list = files
            when {
                list == null -> Text("Looking…")
                list.isEmpty() -> Text("No books in Dhaal's downloads yet. Books you download in Dhaal (EPUB, PDF, MOBI…) show up here.")
                else -> LazyColumn(Modifier.height(320.dp)) {
                    items(list) { (name, uri) ->
                        ListItem(headlineContent = { Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis) }, modifier = Modifier.combinedClickableCompat { onOpen(uri) })
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

