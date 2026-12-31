package app.dhaal.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.dhaal.browser.Address
import app.dhaal.browser.BrowserViewModel
import app.dhaal.data.BookmarkEntity
import app.dhaal.data.BookmarkFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Bookmarks with folders, editing, and moving them to and from other browsers. */
@Composable
fun BookmarksPage(vm: BrowserViewModel, onOpen: (String) -> Unit, onBack: () -> Unit) {
    val all by vm.bookmarks.collectAsState()
    var q by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf<String?>(null) }
    var edit by remember { mutableStateOf<BookmarkEntity?>(null) }
    var menu by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun say(s: String) = Toast.makeText(context, s, Toast.LENGTH_LONG).show()
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { to ->
        if (to != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openOutputStream(to, "wt")!!.use { it.write(BookmarkFile.write(all).toByteArray()) } }.isSuccess }
            say(if (ok) "Saved ${all.size} bookmarks" else "The file couldn't be written")
        }
    }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { from ->
        if (from != null) scope.launch {
            val got = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(from)!!.use { i ->
                        val size = context.contentResolver.openAssetFileDescriptor(from, "r")?.use { it.length } ?: 0
                        if (size > 50_000_000) emptyList() else BookmarkFile.read(i.readBytes().decodeToString())
                    }
                }.getOrDefault(emptyList())
            }
            if (got.isEmpty()) say("No bookmarks found in that file. Choose the HTML file your other browser saved.")
            else { val n = vm.addBookmarks(got); say(if (n == 0) "You already have all of them" else "Added $n bookmarks") }
        }
    }
    val folders = all.map { it.folder }.filter { it.isNotEmpty() }.distinct().sorted()
    if (folder != null && folder !in folders) folder = null
    val items = all.filter { (folder == null || it.folder == folder) && (q.isBlank() || it.title.contains(q, true) || it.url.contains(q, true) || it.folder.contains(q, true)) }
    PageScaffold("Bookmarks", onBack, actions = {
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Bring in from another browser") }, { menu = false; runCatching { load.launch(arrayOf("text/html", "application/xhtml+xml", "text/plain", "application/octet-stream")) }.onFailure { say("This phone has no file picker") } })
                if (all.isNotEmpty()) DropdownMenuItem({ Text("Save all to a file") }, { menu = false; runCatching { save.launch("Dhaal bookmarks.html") }.onFailure { say("This phone has no file picker") } })
            }
        }
    }) {
        SearchField(q) { q = it }
        if (folders.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(folder == null, { folder = null }, { Text("All") })
            folders.forEach { f -> FilterChip(folder == f, { folder = if (folder == f) null else f }, { Text(f, maxLines = 1) }) }
        }
        if (items.isEmpty()) {
            if (all.isEmpty()) Empty(Icons.Rounded.Bookmark, "No bookmarks", "Open the menu on any page and tap Bookmark. The three dots above bring in bookmarks from another browser.")
            else Empty(Icons.Rounded.Bookmark, "Nothing found", "No bookmark has these words.")
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(items, key = { it.url }) { b ->
                UrlRow(b.title, (if (folder == null && b.folder.isNotEmpty()) b.folder + "  ·  " else "") + b.url, b.url, onClick = { onOpen(b.url) }, action = Icons.Rounded.Edit, says = "Edit ${b.title}", onAction = { edit = b })
            }
        }
    }
    edit?.let { b -> EditBookmark(b, folders, onSave = { vm.changeBookmark(b, it); edit = null }, onDelete = { vm.deleteBookmark(b.url); edit = null }) { edit = null } }
}

@Composable
private fun EditBookmark(b: BookmarkEntity, folders: List<String>, onSave: (BookmarkEntity) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var title by remember { mutableStateOf(b.title) }
    var url by remember { mutableStateOf(b.url) }
    var folder by remember { mutableStateOf(b.folder) }
    val address = if (url == b.url) url else Address.of(url)?.takeIf { it.startsWith("http") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit bookmark") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(url, { url = it }, label = { Text("Address") }, singleLine = true, isError = address == null, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(folder, { folder = it.take(60) }, label = { Text("Folder (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (folders.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    folders.forEach { f -> FilterChip(folder.trim() == f, { folder = if (folder.trim() == f) "" else f }, { Text(f, maxLines = 1) }) }
                }
            }
        },
        confirmButton = { TextButton(enabled = address != null, onClick = { onSave(b.copy(url = address!!, title = title.trim().ifEmpty { hostOf(address) }, folder = folder.trim())) }) { Text("Save") } },
        dismissButton = { Row { TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }; TextButton(onClick = onDismiss) { Text("Cancel") } } },
    )
}

/** What to delete, and for history how far back. The engine can only clear logins and cache as a whole. */
@Composable
fun ClearDataDialog(vm: BrowserViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val midnight = remember { java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis }
    val now = remember { System.currentTimeMillis() }
    val spans = listOf("Last hour" to now - 3_600_000L, "Today" to midnight, "Last 7 days" to now - 7 * 86_400_000L, "Everything" to 0L)
    var span by remember { mutableIntStateOf(3) }
    var history by remember { mutableStateOf(true) }
    var logins by remember { mutableStateOf(false) }
    var cache by remember { mutableStateOf(true) }
    var tabs by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Clear browsing data") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Tick("History", "Pages you visited", history) { history = it }
                if (history) androidx.compose.foundation.layout.FlowRow(Modifier.padding(start = 12.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    spans.forEachIndexed { i, (name, _) -> FilterChip(span == i, { span = i }, { Text(name) }) }
                }
                Tick("Cookies and logins", "All sites: you are signed out everywhere", logins) { logins = it }
                Tick("Saved copies of pages and images", "All of them; pages load again from the internet", cache) { cache = it }
                Tick("Open tabs", "Closes every normal tab", tabs) { tabs = it }
                Text("Bookmarks, downloaded files and settings stay.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp, top = 8.dp))
            }
        },
        confirmButton = {
            TextButton(enabled = history || logins || cache || tabs, onClick = {
                vm.clearData(if (history) spans[span].second else null, logins, cache, tabs) { Toast.makeText(context, "Cleared", Toast.LENGTH_SHORT).show() }
                onDismiss()
            }) { Text("Clear") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Tick(title: String, about: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { onChange(!on) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(on, onChange)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
