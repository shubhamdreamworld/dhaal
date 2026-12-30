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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Draw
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
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.automirrored.rounded.TextSnippet
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.mozilla.geckoview.GeckoView

private enum class Panel { None, Tools, Contents, GoTo, Colors, Password, Watermark, Split, Pages, Sign, Leave }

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
            a.unsaved -> panel = Panel.Leave
            else -> a.finish()
        }
    }
    // A Surface, not a Box: it also gives text and icons their colour.
    Surface(Modifier.fillMaxSize(), color = scheme.background) {
        if (!open) Start(a) else Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            AnimatedVisibility(a.bars || searching) {
                if (searching) FindBar(a) { searching = false; a.find("") }
                else TopBar(a, onBack = { if (a.unsaved) panel = Panel.Leave else a.finish() }) { searching = true }
            }
            // The paper keeps its own view while panels come and go, or it would load again.
            AndroidView(factory = { c -> GeckoView(c).apply { setSession(a.session) } }, onRelease = { it.releaseSession() }, modifier = Modifier.weight(1f).fillMaxWidth())
            AnimatedVisibility(a.bars && !searching) {
                BottomBar(a, onContents = { panel = Panel.Contents }, onPage = { panel = Panel.GoTo }, onTools = { panel = Panel.Tools }, onHighlight = { panel = Panel.Colors })
            }
        }
        a.busy?.let { Working(it) }
    }
    when (panel) {
        Panel.Tools -> ToolsPanel(a, onDismiss = { panel = Panel.None }) { panel = it }
        Panel.Contents -> ContentsPanel(a) { panel = Panel.None }
        Panel.GoTo -> AskDialog("Go to page", "1 to ${a.pages}", "Go", number = true, onDismiss = { panel = Panel.None }) { t -> t.toIntOrNull()?.let { a.goTo(it - 1) }; panel = Panel.None }
        Panel.Colors -> ColorsPanel(onDismiss = { panel = Panel.None }) { a.highlight(it); panel = Panel.None }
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
        Panel.Leave -> AlertDialog(
            onDismissRequest = { panel = Panel.None },
            title = { Text("Leave without saving?") }, text = { Text("Your changes to this PDF haven't been saved. The file you opened is as it was.") },
            confirmButton = { TextButton(onClick = { panel = Panel.None; a.save() }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { a.finish() }) { Text("Leave") } },
        )
        Panel.None -> Unit
    }
    a.passwordAsk?.let { wrong ->
        AskDialog("This PDF is locked", "Password", "Open", secret = true, onDismiss = { a.finish() }, note = if (wrong) "That password doesn't open it. Try again." else null, key = wrong) { a.unlock(it) }
    }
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
        Text("Everything happens on your phone. Your files are never uploaded.", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, modifier = Modifier.padding(6.dp))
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
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp).padding(bottom = 12.dp)) { content() }
    }

@Composable
private fun ToolsPanel(a: PdfActivity, onDismiss: () -> Unit, onOpen: (Panel) -> Unit) = Sheet(onDismiss) {
    fun run(f: () -> Unit): () -> Unit = { onDismiss(); f() }
    val groups = listOf(
        "Change it" to listOf(
            Triple(Icons.Rounded.GridView, "Pages") { onOpen(Panel.Pages) },
            Triple(Icons.Rounded.Draw, "Sign") { onOpen(Panel.Sign) },
            Triple(Icons.AutoMirrored.Rounded.RotateRight, "Turn page", run(a::turnPage)),
            Triple(Icons.AutoMirrored.Rounded.MergeType, "Add a PDF", run(a::chooseMore)),
            Triple(Icons.Rounded.Compress, "Make smaller", run(a::compress)),
            if (a.version?.password == null) Triple(Icons.Rounded.Lock, "Lock") { onOpen(Panel.Password) } else Triple(Icons.Rounded.LockOpen, "Remove lock", run { a.protect("") }),
            Triple(Icons.Rounded.Numbers, "Page numbers", run(a::number)),
            Triple(Icons.Rounded.WaterDrop, "Watermark") { onOpen(Panel.Watermark) },
        ),
        "Take from it" to listOf(
            Triple(Icons.Rounded.Save, "Save a copy", run(a::save)),
            Triple(Icons.Rounded.Share, "Share", run(a::share)),
            Triple(Icons.Rounded.Print, "Print", run(a::print)),
            Triple(Icons.Rounded.ContentCut, "Split") { onOpen(Panel.Split) },
            Triple(Icons.Rounded.Image, "Pages to photos", run(a::toPhotos)),
            Triple(Icons.AutoMirrored.Rounded.TextSnippet, "All its text", run { a.saveText() }),
            Triple(Icons.Rounded.PhotoLibrary, "Photos to PDF", run(a::choosePhotos)),
            Triple(Icons.Rounded.FileOpen, "Open another", run(a::choosePdf)),
        ),
    )
    Column(Modifier.verticalScroll(rememberScrollState())) {
        groups.forEach { (title, tools) ->
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 10.dp, top = 8.dp, bottom = 4.dp).semantics { heading() })
            tools.chunked(4).forEach { row -> Row(Modifier.fillMaxWidth()) { row.forEach { (icon, label, go) -> Tool(icon, label, Modifier.weight(1f), go) } } }
        }
        Text("To highlight, press and hold a word on the page, then tap Highlight.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(10.dp))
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

@Composable
private fun ColorsPanel(onDismiss: () -> Unit, onPick: (Int) -> Unit) = Sheet(onDismiss) {
    Text("Highlight in", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(10.dp))
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        listOf("Yellow" to 0xFFD54F, "Green" to 0x81C784, "Blue" to 0x64B5F6, "Pink" to 0xF48FB1).forEach { (name, rgb) ->
            Column(Modifier.clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button) { onPick(rgb) }.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(52.dp).clip(CircleShape).background(Color(0xFF000000 or rgb.toLong())))
                Spacer(Modifier.height(6.dp))
                Text(name, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** One question with one answer: a page number, a password, a few words. */
@Composable
private fun AskDialog(
    title: String, label: String, action: String, onDismiss: () -> Unit, note: String? = null, number: Boolean = false, secret: Boolean = false, key: Any? = null, onDone: (String) -> Unit,
) {
    var text by remember(key) { mutableStateOf("") }
    var shown by remember { mutableStateOf(false) }
    val done = { if (text.isNotBlank()) onDone(text) }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                note?.let { Text(it) }
                OutlinedTextField(
                    text, { text = if (number) it.filter(Char::isDigit).take(5) else it }, singleLine = true, label = { Text(label) },
                    visualTransformation = if (secret && !shown) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else if (secret) KeyboardType.Password else KeyboardType.Text, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { done() }),
                    trailingIcon = if (secret) ({ TextButton(onClick = { shown = !shown }) { Text(if (shown) "Hide" else "Show") } }) else null,
                )
            }
        },
        confirmButton = { TextButton(onClick = done, enabled = text.isNotBlank()) { Text(action) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
