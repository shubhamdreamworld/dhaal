package app.dhaal.pdf

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Highlight
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.automirrored.rounded.MergeType
import androidx.compose.material.icons.rounded.Numbers
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.automirrored.rounded.TextSnippet
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dhaal.ui.DhaalSheet
import app.dhaal.ui.GeckoPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class Panel { None, Tools, Contents, GoTo, Mark, Password, Watermark, Split, Pages, Write, Sign, Ask, Leave, Another }

/** Everything over and around the paper. One bar, like the browser's: its coloured button follows what you do. */
@Composable
fun PdfScreen(a: PdfActivity) {
    val scheme = MaterialTheme.colorScheme
    var panel by remember { mutableStateOf(Panel.None) }
    var searching by remember { mutableStateOf(false) }
    val open = a.version != null
    BackHandler {
        when {
            panel != Panel.None -> panel = Panel.None
            searching -> { searching = false; a.find("") }
            a.reading -> a.stopReading()
            a.unsaved -> panel = Panel.Leave
            else -> a.finish()
        }
    }
    // The bar with Copy floats over everything: it goes when a tool opens. Only marking needs the selected words.
    LaunchedEffect(panel) { if (panel != Panel.None && panel != Panel.Mark) a.unselect() }
    // A Surface, not a Box: it also gives text and icons their colour.
    Surface(Modifier.fillMaxSize(), color = scheme.background) {
        if (!open) Start(a) else Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            AnimatedVisibility(a.bars || searching) {
                if (searching) FindBar(a) { searching = false; a.find("") }
                else TopBar(a, onBack = { if (a.unsaved) panel = Panel.Leave else a.finish() }) { searching = true }
            }
            // The paper keeps its own view while panels come and go, or it would load again.
            GeckoPage(a.session, Modifier.weight(1f).fillMaxWidth(), a.comeback.count)
            AnimatedVisibility(a.bars && !searching) {
                if (a.reading) ReadingBar(a)
                else BottomBar(a, onContents = { panel = Panel.Contents }, onPage = { panel = Panel.GoTo }, onTools = { panel = Panel.Tools }, onHighlight = { panel = Panel.Mark })
            }
        }
        a.busy?.let { Working(it) }
    }
    when (panel) {
        Panel.Tools -> ToolsPanel(a, onDismiss = { panel = Panel.None }) { p ->
            // These three work on a picture of the page: what was filled in belongs on it.
            if (p == Panel.Write || p == Panel.Sign || p == Panel.Pages) { panel = Panel.None; a.settle { panel = p } } else panel = p
        }
        Panel.Contents -> ContentsPanel(a) { panel = Panel.None }
        Panel.GoTo -> AskDialog("Go to page", "1 to ${a.pages}", "Go", number = true, onDismiss = { panel = Panel.None }) { t -> t.toIntOrNull()?.let { a.goTo(it - 1) }; panel = Panel.None }
        Panel.Mark -> MarkPanel(onDismiss = { panel = Panel.None }) { kind, rgb -> a.mark(kind, rgb); panel = Panel.None }
        Panel.Password -> AskDialog(
            "Lock with a password", "New password", "Lock", secret = true, onDismiss = { panel = Panel.None },
            note = "The PDF opens only with this password. If you forget it, nobody can open the file, not even Dhaal.",
        ) { a.protect(it); panel = Panel.None }
        Panel.Watermark -> AskDialog("Watermark", "Words, like DRAFT", "Add", onDismiss = { panel = Panel.None }) { a.watermark(it.trim()); panel = Panel.None }
        Panel.Split -> AskDialog(
            "Split into files", "Pages in each file", "Split", number = true, onDismiss = { panel = Panel.None },
            note = "${a.pages} pages. The new files go to Downloads/Dhaal; this document stays as it is.",
        ) { t -> t.toIntOrNull()?.takeIf { it > 0 }?.let(a::split); panel = Panel.None }
        Panel.Pages -> PagesPanel(a) { panel = Panel.None }
        Panel.Sign -> SignPanel(a) { panel = Panel.None }
        Panel.Write -> WritePanel(a) { panel = Panel.None }
        Panel.Ask -> Sheet({ panel = Panel.None }) { AskPanel(a) }
        Panel.Leave -> AlertDialog(
            onDismissRequest = { panel = Panel.None },
            title = { Text("Leave without saving?") }, text = { Text("Your changes to this PDF haven't been saved. The file you opened is as it was.") },
            confirmButton = { TextButton(onClick = { panel = Panel.None; a.save() }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { a.finish() }) { Text("Leave") } },
        )
        Panel.Another -> AlertDialog(
            onDismissRequest = { panel = Panel.None },
            title = { Text("Save your changes first?") }, text = { Text("Your changes to this PDF haven't been saved. Opening another one leaves them behind.") },
            confirmButton = { TextButton(onClick = { panel = Panel.None; a.save() }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { panel = Panel.None; a.choosePdf() }) { Text("Don't save") } },
        )
        Panel.None -> Unit
    }
    a.fileAsk?.let { q ->
        AskDialog(
            "“${q.name}” is locked", "Its password", "Join it", secret = true, onDismiss = { q.answer.complete(null) }, key = q,
            note = if (q.wrong) "That password doesn't open it. Try again." else null,
        ) { q.answer.complete(it) }
    }
    a.passwordAsk?.let { wrong ->
        AskDialog("This PDF is locked", "Password", "Open", secret = true, onDismiss = { a.finish() }, note = if (wrong) "That password doesn't open it. Try again." else null, key = wrong) { a.unlock(it) }
    }
    a.note?.let { n -> NoteSheet(a, n) }
    a.questions.firstOrNull()?.let { q -> app.dhaal.ui.EnginePrompt(q, a.name) { a.questions.remove(q) } }
    a.problem?.let { text ->
        AlertDialog(onDismissRequest = { a.problem = null }, text = { Text(text) }, confirmButton = { TextButton(onClick = { a.problem = null }) { Text("OK") } })
    }
}

// ---- nothing open yet -----------------------------------------------------------------------------
@Composable
private fun Start(a: PdfActivity) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        IconButton(onClick = a::finish) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
        Text("PDF", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(horizontal = 6.dp).semantics { heading() })
        StartTile(Icons.Rounded.FileOpen, "Open a PDF", "Read, select, search, sign and change it", main = true, a::choosePdf)
        StartTile(Icons.Rounded.PhotoLibrary, "Photos to PDF", "One photo on each page", main = false, a::choosePhotos)
        StartTile(Icons.AutoMirrored.Rounded.MergeType, "Join PDFs", "Several files into one", main = false, a::chooseMore)
        Drafts(a)
        Text("Everything happens on your phone. Your files are never uploaded.", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, modifier = Modifier.padding(6.dp))
    }
}

/** Changes that were never saved because Dhaal was closed: nothing you did is lost. */
@Composable
private fun Drafts(a: PdfActivity) {
    val scheme = MaterialTheme.colorScheme
    val drafts = remember { mutableStateListOf<PdfActivity.Draft>() }
    LaunchedEffect(Unit) { val found = withContext(Dispatchers.IO) { a.drafts() }; drafts.clear(); drafts += found }
    if (drafts.isEmpty()) return
    var throwAway by remember { mutableStateOf<PdfActivity.Draft?>(null) }
    Text("Not saved yet", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 6.dp, top = 12.dp).semantics { heading() })
    for (d in drafts) Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(scheme.surfaceContainerHigh).clickable(onClickLabel = "Go on with it", role = Role.Button) { a.open(d) }.padding(start = 16.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.PictureAsPdf, null, tint = scheme.primary)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(d.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val now = System.currentTimeMillis()
            Text(if (now - d.at < 60_000) "Changed just now" else "Changed " + android.text.format.DateUtils.getRelativeTimeSpanString(d.at, now, 0L), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        }
        IconButton(onClick = { throwAway = d }) { Icon(Icons.Rounded.Close, "Throw the changes to ${d.name} away") }
    }
    throwAway?.let { d ->
        AlertDialog(
            onDismissRequest = { throwAway = null },
            title = { Text("Throw these changes away?") }, text = { Text("What you changed in “${d.name}” can't be brought back.") },
            confirmButton = { TextButton(onClick = { a.forget(d); drafts -= d; throwAway = null }) { Text("Throw away") } },
            dismissButton = { TextButton(onClick = { throwAway = null }) { Text("Keep") } },
        )
    }
}

@Composable
private fun StartTile(icon: ImageVector, title: String, note: String, main: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val ink = if (main) scheme.onPrimary else scheme.onSurface
    Row(
        Modifier.fillMaxWidth().heightIn(min = 96.dp).clip(RoundedCornerShape(28.dp)).background(if (main) scheme.primary else scheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClick = onClick).padding(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (main) ink else scheme.primary, modifier = Modifier.size(36.dp))
        Spacer(Modifier.width(18.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleLarge, color = ink)
            Text(note, style = MaterialTheme.typography.bodyMedium, color = if (main) ink else scheme.onSurfaceVariant)
        }
    }
}

// ---- the bars -----------------------------------------------------------------------------------------
@Composable
private fun TopBar(a: PdfActivity, onBack: () -> Unit, onSearch: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Close the PDF") }
        Text(a.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (a.canUndo) IconButton(onClick = a::undo, enabled = a.busy == null) { Icon(Icons.AutoMirrored.Rounded.Undo, "Undo the last change") }
        IconButton(onClick = a::toggleNight) { Icon(if (a.night) Icons.Rounded.LightMode else Icons.Rounded.DarkMode, if (a.night) "Light pages" else "Dark pages") }
        IconButton(onClick = onSearch) { Icon(Icons.Rounded.Search, "Find in this PDF") }
    }
}

@Composable
private fun FindBar(a: PdfActivity, onClose: () -> Unit) {
    var q by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(q) { kotlinx.coroutines.delay(300); a.find(q) }
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            q, { q = it }, Modifier.weight(1f).focusRequester(focus), singleLine = true, shape = RoundedCornerShape(24.dp), placeholder = { Text("Find in this PDF") },
            suffix = { a.found?.takeIf { q.isNotBlank() }?.let { (at, n) -> Text(if (n == 0) "None" else "$at of $n") } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { a.findNext(1) }),
        )
        val any = (a.found?.second ?: 0) > 0
        IconButton(onClick = { a.findNext(-1) }, enabled = any) { Icon(Icons.Rounded.KeyboardArrowUp, "Previous") }
        IconButton(onClick = { a.findNext(1) }, enabled = any) { Icon(Icons.Rounded.KeyboardArrowDown, "Next") }
        IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Close search") }
    }
}

@Composable
private fun BottomBar(a: PdfActivity, onContents: () -> Unit, onPage: () -> Unit, onTools: () -> Unit, onHighlight: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().background(scheme.background).navigationBarsPadding().padding(horizontal = 10.dp, vertical = 6.dp)) {
        Surface(color = scheme.surfaceContainer, shape = RoundedCornerShape(32.dp)) {
            Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onContents) { Icon(Icons.AutoMirrored.Rounded.FormatListBulleted, "Contents") }
                Box(
                    Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(24.dp)).background(scheme.surfaceContainerHighest)
                        .clickable(onClickLabel = "Go to a page", role = Role.Button, onClick = onPage),
                    contentAlignment = Alignment.Center,
                ) { Text(if (a.pages > 0) "${a.page + 1} of ${a.pages}" else "Opening…", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1) }
                Spacer(Modifier.width(6.dp))
                val (label, icon, go) = when {
                    a.selected > 0 -> Triple("Highlight", Icons.Rounded.Highlight, onHighlight)
                    a.unsaved -> Triple("Save", Icons.Rounded.Save, a::save)
                    else -> Triple("Tools", Icons.Rounded.Apps, onTools)
                }
                Row(
                    Modifier.height(48.dp).clip(RoundedCornerShape(24.dp)).background(scheme.primary).clickable(role = Role.Button) { go() }.padding(start = 12.dp, end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(icon, null, tint = scheme.onPrimary, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = scheme.onPrimary, maxLines = 1)
                }
                // While the coloured button is busy with something else, the tools stay one tap away.
                if (label != "Tools") IconButton(onClick = onTools) { Icon(Icons.Rounded.Apps, "Tools") }
                else IconButton(onClick = a::share) { Icon(Icons.Rounded.Share, "Share") }
            }
        }
    }
}

/** While Dhaal reads aloud: back a sentence, pause, on a sentence, how fast, stop. */
@Composable
private fun ReadingBar(a: PdfActivity) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().background(scheme.background).navigationBarsPadding().padding(horizontal = 10.dp, vertical = 6.dp)) {
        Surface(color = scheme.surfaceContainer, shape = RoundedCornerShape(32.dp)) {
            Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = a::nextSpeed, modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Speed ${speedName(a.speed)}" }) { Text(speedName(a.speed), fontWeight = FontWeight.Bold) }
                IconButton(onClick = { a.skipReading(-1) }) { Icon(Icons.Rounded.SkipPrevious, "Sentence before") }
                Box(Modifier.size(48.dp).clip(CircleShape).background(scheme.primary).clickable(role = Role.Button, onClick = a::pauseReading), contentAlignment = Alignment.Center) {
                    Icon(if (a.paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, if (a.paused) "Go on reading" else "Pause", tint = scheme.onPrimary)
                }
                IconButton(onClick = { a.skipReading(1) }) { Icon(Icons.Rounded.SkipNext, "Next sentence") }
                IconButton(onClick = a::stopReading) { Icon(Icons.Rounded.Close, "Stop reading") }
            }
        }
    }
}
private fun speedName(s: Float) = (if (s == s.toInt().toFloat()) "${s.toInt()}" else "$s") + "×"

@Composable
private fun Working(label: String) {
    // Takes the taps too: one change at a time.
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)).clickable(interactionSource = null, indication = null) {}, contentAlignment = Alignment.Center) {
        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                Spacer(Modifier.width(18.dp))
                Text(label, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

// ---- panels ---------------------------------------------------------------------------------------------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(onDismiss: () -> Unit, content: @Composable () -> Unit) =
    DhaalSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp).padding(bottom = 12.dp)) { content() }
    }

@Composable
private fun ToolsPanel(a: PdfActivity, onDismiss: () -> Unit, onOpen: (Panel) -> Unit) = Sheet(onDismiss) {
    fun run(f: () -> Unit): () -> Unit = { onDismiss(); f() }
    val groups = listOf(
        "Read it" to listOfNotNull(
            Triple(Icons.AutoMirrored.Rounded.VolumeUp, "Read aloud", run(a::readAloud)),
            Triple(Icons.Rounded.AutoAwesome, "Dhaal AI") { onOpen(Panel.Ask) }.takeIf { app.dhaal.ai.DhaalAi.on(a) },
            Triple(Icons.AutoMirrored.Rounded.TextSnippet, "All its text", run { a.saveText() }),
            Triple(Icons.Rounded.Image, "Pages to photos", run(a::toPhotos)),
        ),
        "Write on it" to listOf(
            Triple(Icons.Rounded.Edit, "Write or draw") { onOpen(Panel.Write) },
            Triple(Icons.Rounded.Draw, "Sign") { onOpen(Panel.Sign) },
            Triple(Icons.Rounded.Numbers, "Page numbers", run(a::number)),
            Triple(Icons.Rounded.WaterDrop, "Watermark") { onOpen(Panel.Watermark) },
        ),
        "Change it" to listOf(
            Triple(Icons.Rounded.GridView, "Pages") { onOpen(Panel.Pages) },
            Triple(Icons.AutoMirrored.Rounded.RotateRight, "Turn page", run(a::turnPage)),
            Triple(Icons.AutoMirrored.Rounded.MergeType, "Add a PDF", run(a::chooseMore)),
            Triple(Icons.Rounded.PhotoLibrary, "Add photos", run(a::choosePhotos)),
            Triple(Icons.Rounded.ContentCut, "Split") { onOpen(Panel.Split) },
            Triple(Icons.Rounded.Compress, "Make smaller", run(a::compress)),
            if (a.version?.password == null) Triple(Icons.Rounded.Lock, "Lock") { onOpen(Panel.Password) } else Triple(Icons.Rounded.LockOpen, "Remove lock", run { a.protect("") }),
        ),
        "Send it" to listOf(
            Triple(Icons.Rounded.Save, "Save a copy", run(a::save)),
            Triple(Icons.Rounded.Share, "Share", run(a::share)),
            Triple(Icons.Rounded.Print, "Print", run(a::print)),
            Triple(Icons.Rounded.FileOpen, "Open another") { if (a.unsaved) onOpen(Panel.Another) else run(a::choosePdf)() },
        ),
    )
    Column(Modifier.verticalScroll(rememberScrollState())) {
        groups.forEach { (title, tools) ->
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 10.dp, top = 8.dp, bottom = 4.dp).semantics { heading() })
            val across = app.dhaal.ui.iconsAcross()
            tools.chunked(across).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { (icon, label, go) -> Tool(icon, label, Modifier.weight(1f), go) }
                    repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        Text("To highlight, press and hold a word on the page, then tap Highlight. In a form, tap a box to fill it in.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(10.dp))
    }
}

@Composable
private fun Tool(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) = Column(
    modifier.clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp, horizontal = 2.dp),
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
) {
    Box(Modifier.size(56.dp).clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(24.dp)) }
    Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
}

@Composable
private fun ContentsPanel(a: PdfActivity, onDismiss: () -> Unit) = Sheet(onDismiss) {
    var rows by remember { mutableStateOf<List<ContentsRow>?>(null) }
    LaunchedEffect(Unit) { rows = a.contents() }
    Text("Contents", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(10.dp).semantics { heading() })
    val list = rows
    when {
        list == null -> CircularProgressIndicator(Modifier.padding(16.dp).size(28.dp))
        list.isEmpty() -> Text("This PDF has no contents list. Tap the page number below to go to a page.", modifier = Modifier.padding(10.dp))
        else -> LazyColumn(Modifier.heightIn(max = 520.dp)) {
            items(list) { r ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).clickable(enabled = r.page >= 0) { a.goTo(r.page); onDismiss() }
                        .padding(start = (10 + 16 * r.depth.coerceAtMost(4)).dp, end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(r.title, Modifier.weight(1f), style = if (r.depth == 0) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium)
                    if (r.page >= 0) Text("${r.page + 1}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** What to do with the selected words, then in which colour. */
@Composable
private fun MarkPanel(onDismiss: () -> Unit, onPick: (MarkKind, Int) -> Unit) = Sheet(onDismiss) {
    var kind by remember { mutableStateOf(MarkKind.Highlight) }
    Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(MarkKind.Highlight to "Highlight", MarkKind.Underline to "Underline", MarkKind.CrossOut to "Cross out").forEach { (k, name) ->
            FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(name) }, modifier = Modifier.heightIn(min = 48.dp))
        }
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        // Thin lines need stronger colours than a highlight does.
        (if (kind == MarkKind.Highlight) listOf("Yellow" to 0xFFD54F, "Green" to 0x81C784, "Blue" to 0x64B5F6, "Pink" to 0xF48FB1)
        else listOf("Red" to 0xD32F2F, "Green" to 0x2E7D32, "Blue" to 0x1565C0, "Black" to 0x202124)).forEach { (name, rgb) ->
            Column(Modifier.clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button) { onPick(kind, rgb) }.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(52.dp).clip(CircleShape).background(Color(0xFF000000 or rgb.toLong())))
                Spacer(Modifier.height(6.dp))
                Text(name, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** A highlight or note that was tapped: what it says, and a way to take it off. */
@Composable
private fun NoteSheet(a: PdfActivity, n: PdfNote) = Sheet({ a.note = null }) {
    val name = when (n.kind) { "Highlight" -> "Highlight"; "Underline", "Squiggly" -> "Underline"; "StrikeOut" -> "Crossed out"; "Ink" -> "Drawing"; "Text", "FreeText" -> "Note"; "Stamp" -> "Stamp"; else -> "Mark" }
    Text(name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(10.dp).semantics { heading() })
    if (n.by.isNotEmpty()) Text(n.by, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 10.dp))
    if (n.text.isNotEmpty()) SelectionContainer { Text(n.text, modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()).padding(10.dp)) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button) { a.removeNote(n) }.padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { Icon(Icons.Rounded.Delete, null); Spacer(Modifier.width(14.dp)); Text("Remove", style = MaterialTheme.typography.titleMedium) }
}

/** One question with one answer: a page number, a password, a few words. [hints] are answers one tap away. */
@Composable
internal fun AskDialog(
    title: String, label: String, action: String, onDismiss: () -> Unit, note: String? = null, number: Boolean = false, secret: Boolean = false, key: Any? = null,
    start: String = "", hints: List<String> = emptyList(), lines: Int = 1, other: Pair<String, () -> Unit>? = null, onDone: (String) -> Unit,
) {
    var field by remember(key) { mutableStateOf(TextFieldValue(start, TextRange(start.length))) }
    val text = field.text
    var shown by remember { mutableStateOf(false) }
    val done = { if (text.isNotBlank()) onDone(text) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } } // the keyboard is up at once
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                note?.let { Text(it) }
                OutlinedTextField(
                    field, { field = if (number) it.copy(it.text.filter(Char::isDigit).take(5)) else it }, modifier = Modifier.focusRequester(focus), singleLine = lines == 1, maxLines = lines, label = { Text(label) },
                    visualTransformation = if (secret && !shown) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else if (secret) KeyboardType.Password else KeyboardType.Text, imeAction = if (lines == 1) ImeAction.Done else ImeAction.Default),
                    keyboardActions = KeyboardActions(onDone = { done() }),
                    trailingIcon = if (secret) ({ TextButton(onClick = { shown = !shown }) { Text(if (shown) "Hide" else "Show") } }) else null,
                )
                if (hints.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { hints.forEach { h -> AssistChip(onClick = { field = TextFieldValue(h, TextRange(h.length)) }, label = { Text(h) }, modifier = Modifier.heightIn(min = 48.dp)) } }
            }
        },
        confirmButton = { TextButton(onClick = done, enabled = text.isNotBlank()) { Text(action) } },
        dismissButton = { other?.let { (name, go) -> TextButton(onClick = go) { Text(name) } } ?: TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
