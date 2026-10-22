package app.dhaal.reader

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dhaal.DhaalApp
import app.dhaal.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

// ---- Free books (OPDS) -------------------------------------------------------------------------

@Composable
internal fun CatalogsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val runtime = (context.applicationContext as DhaalApp).runtime
    var catalog by remember { mutableStateOf<Catalog?>(null) }
    // The pages you went through in this catalog, newest last.
    val stack = remember { mutableStateListOf<String>() }

    val c = catalog
    if (c == null) {
        Column(Modifier.fillMaxSize()) {
            LibHeader("Free books", onBack)
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(Catalogs) { cat ->
                    Surface(onClick = { catalog = cat; stack.clear(); stack += cat.start }, shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Public, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(cat.name, style = MaterialTheme.typography.titleMedium)
                                Text(cat.about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                item {
                    Text(
                        "Only free, legal books: public-domain and openly licensed titles. Catalogs are fetched like any web page " +
                            "(through the VPN when it is on); what you read stays on this phone.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(4.dp),
                    )
                }
            }
        }
        return
    }

    BackHandler { if (stack.size > 1) stack.removeAt(stack.lastIndex) else catalog = null }
    val url = stack.lastOrNull() ?: c.start
    var query by remember(c) { mutableStateOf("") }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val feed by produceState<Result<OpdsFeed>?>(null, url) { value = null; value = runCatching { Opds.feed(runtime, url) } }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<String?>(null) }
    var extra by remember(url) { mutableStateOf<List<OpdsEntry>>(emptyList()) }
    var nextUrl by remember(url) { mutableStateOf<String?>(null) }
    LaunchedEffect(feed) { feed?.getOrNull()?.let { extra = emptyList(); nextUrl = it.next } }

    Column(Modifier.fillMaxSize()) {
        LibHeader(c.name, onBack = { if (stack.size > 1) stack.removeAt(stack.lastIndex) else catalog = null }) {
            IconButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(c.site)).setClass(context, MainActivity::class.java)) }) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Open the website")
            }
        }
        if (c.search != null) OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), singleLine = true,
            placeholder = { Text("Search ${c.name}") }, shape = RoundedCornerShape(16.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { if (query.isNotBlank()) { focus.clearFocus(); Opds.searchUrl(c, query)?.let { stack += it } } }),
        )
        when (val f = feed) {
            null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else -> f.fold(
                onFailure = { e ->
                    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(e.message ?: "Couldn't load the catalog", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(12.dp))
                        FilledTonalButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(c.site)).setClass(context, MainActivity::class.java)) }) { Text("Open the website") }
                    }
                },
                onSuccess = { feedOk ->
                    val all = feedOk.entries + extra
                    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (all.isEmpty()) item { Text("Nothing found.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        items(all) { e ->
                            EntryRow(runtime, e, busy == e.title, onNavigate = { e.navigation?.let { stack += it } }, onDownload = { link ->
                                if (busy != null) return@EntryRow
                                busy = e.title
                                scope.launch {
                                    val lib = Library.get(context)
                                    val book = runCatching {
                                        val (tmp, name) = Opds.download(runtime, link, e.title, lib.dir)
                                        lib.addFile(tmp, name, source = link.href, title = e.title)
                                    }.getOrNull()
                                    busy = null
                                    if (book == null) Toast.makeText(context, "Couldn't download this book", Toast.LENGTH_SHORT).show()
                                    else ReaderActivity.open(context, book.id)
                                }
                            })
                        }
                        nextUrl?.let { n ->
                            item {
                                TextButton(onClick = {
                                    scope.launch {
                                        runCatching { Opds.feed(runtime, n) }.onSuccess { more -> extra = extra + more.entries; nextUrl = more.next }
                                    }
                                }, modifier = Modifier.fillMaxWidth()) { Text("More") }
                            }
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun EntryRow(runtime: org.mozilla.geckoview.GeckoRuntime, e: OpdsEntry, busy: Boolean, onNavigate: () -> Unit, onDownload: (OpdsLink) -> Unit) {
    Surface(
        onClick = { if (e.navigation != null) onNavigate() else e.downloads.firstOrNull()?.let(onDownload) },
        shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (e.navigation == null) {
                val bmp by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, e.cover) {
                    val u = e.cover ?: return@produceState
                    value = withContext(Dispatchers.IO) {
                        runCatching {
                            GeckoWebExecutor(runtime).fetch(WebRequest(u)).poll(20_000)?.body?.use { BitmapFactory.decodeStream(it) }?.asImageBitmap()
                        }.getOrNull()
                    }
                }
                Box(Modifier.size(48.dp, 70.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                    bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                        ?: Icon(Icons.AutoMirrored.Rounded.MenuBook, null, Modifier.align(Alignment.Center))
                }
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(e.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (e.author.isNotBlank()) Text(e.author, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                if (e.navigation == null && e.downloads.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    // One button per format (the first, best one is also what a tap on the row gets).
                    e.downloads.distinctBy { formatLabel(it.type) }.forEach { l ->
                        Text(
                            formatLabel(l.type), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onDownload(l) }
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
                else if (e.summary.isNotBlank()) Text(e.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        }
    }
}

private fun formatLabel(type: String) = when {
    "epub" in type -> "EPUB"; "pdf" in type -> "PDF"; "mobipocket" in type -> "MOBI"; "amazon" in type -> "AZW3"
    "fictionbook" in type -> "FB2"; "comicbook" in type -> "CBZ"; else -> "TXT"
}

// ---- Reading stats ---------------------------------------------------------------------------

@Composable
internal fun StatsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val lib = remember { Library.get(context) }
    val books by lib.dao.books().collectAsState(initial = emptyList())
    val days by lib.dao.days().collectAsState(initial = emptyList())
    val highlights by lib.dao.highlightCount().collectAsState(initial = 0)
    var licences by remember { mutableStateOf(false) }

    val fmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.ROOT) }
    val byDay = days.associate { it.day to it.ms }
    val last14 = (13 downTo 0).map { back ->
        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -back) }
        Triple(fmt.format(cal.time), byDay[fmt.format(cal.time)] ?: 0L, cal.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.NARROW_FORMAT, Locale.getDefault()) ?: "")
    }
    var streak = 0
    run {
        val cal = Calendar.getInstance()
        if ((byDay[fmt.format(cal.time)] ?: 0) < 60_000) cal.add(Calendar.DAY_OF_YEAR, -1)
        while ((byDay[fmt.format(cal.time)] ?: 0) >= 60_000) { streak++; cal.add(Calendar.DAY_OF_YEAR, -1) }
    }
    val week = last14.takeLast(7).sumOf { it.second }

    Column(Modifier.fillMaxSize()) {
        LibHeader("Reading stats", onBack) { IconButton(onClick = { licences = true }) { Icon(Icons.Rounded.Info, "About the reader") } }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile("This week", formatDuration(week), Modifier.weight(1f))
                StatTile("Streak", if (streak == 1) "1 day" else "$streak days", Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile("Finished", "${books.count { it.finished }}", Modifier.weight(1f))
                StatTile("Reading", "${books.count { it.fraction > 0 && !it.finished }}", Modifier.weight(1f))
                StatTile("Highlights", "$highlights", Modifier.weight(1f))
            }
            StatTile("All time", formatDuration(books.sumOf { it.readMs }), Modifier.fillMaxWidth())
            Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(Modifier.padding(16.dp)) {
                    Text("Last 14 days", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(12.dp))
                    val max = (last14.maxOf { it.second }).coerceAtLeast(1)
                    Row(Modifier.fillMaxWidth().height(120.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                        last14.forEach { (_, ms, label) ->
                            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    Modifier.fillMaxWidth().height((96f * ms / max).dp.coerceAtLeast(2.dp)).clip(RoundedCornerShape(4.dp))
                                        .background(if (ms > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest),
                                )
                                Text(label, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            val top = books.filter { it.readMs > 60_000 }.sortedByDescending { it.readMs }.take(5)
            if (top.isNotEmpty()) {
                Text("Most read", style = MaterialTheme.typography.titleSmall)
                top.forEach { b ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { ReaderActivity.open(context, b.id) }.padding(8.dp)) {
                        Text(b.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(formatDuration(b.readMs), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Text("Stats are counted on this phone only and never leave it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (licences) LicencesDialog { licences = false }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = modifier) {
        Column(Modifier.padding(16.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge)
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The reader's open-source parts and their licences (assets/reader/licenses). */
@Composable
internal fun LicencesDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val text by produceState("") {
        value = withContext(Dispatchers.IO) { runCatching { context.assets.open("reader/licenses/NOTICE.txt").bufferedReader().readText() }.getOrDefault("") }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("About the reader") },
        text = {
            Column(Modifier.height(420.dp).verticalScroll(rememberScrollState())) {
                Text(text, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
