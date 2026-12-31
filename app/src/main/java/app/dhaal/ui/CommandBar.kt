package app.dhaal.ui

import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ShortText
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FindInPage
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Masks
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tab
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dhaal.browser.BrowserViewModel
import app.dhaal.browser.Suggestion
import app.dhaal.browser.SuggestionKind
import app.dhaal.browser.Tab
import kotlinx.coroutines.delay

/** What the command bar can do besides opening a page ("/" actions). */
enum class Command(val slash: String, val label: String, val icon: ImageVector, val needsPage: Boolean = false) {
    Ai("ai", "Ask Dhaal AI", Icons.Rounded.AutoAwesome),
    Summarize("summarize", "Summarize this page", Icons.AutoMirrored.Rounded.ShortText, needsPage = true),
    NewTab("new", "New tab", Icons.Rounded.Add),
    NewPrivate("private", "New private tab", Icons.Rounded.Masks),
    Find("find", "Find in page", Icons.Rounded.FindInPage, needsPage = true),
    Zoom("zoom", "Zoom", Icons.Rounded.ZoomIn, needsPage = true),
    Tabs("tabs", "Show tabs", Icons.Rounded.ViewAgenda),
    Bookmark("bookmark", "Bookmark this page", Icons.Rounded.BookmarkAdd, needsPage = true),
    Bookmarks("bookmarks", "Bookmarks", Icons.Rounded.Bookmarks),
    History("history", "History", Icons.Rounded.History),
    Downloads("downloads", "Downloads", Icons.Rounded.Download),
    Share("share", "Share this page", Icons.Rounded.Share, needsPage = true),
    Desktop("desktop", "Desktop site", Icons.Rounded.DesktopWindows, needsPage = true),
    UseAsApp("full", "Full screen", Icons.Rounded.Fullscreen, needsPage = true),
    Settings("settings", "Settings", Icons.Rounded.Settings),
    ClearData("clear", "Clear browsing data", Icons.Rounded.DeleteSweep),
}

/**
 * Extra "/" commands from other features (for example the reader: `/reader`). They appear in
 * the list exactly like the built-in ones.
 */
data class ExtraCommand(val slash: String, val label: String, val icon: ImageVector, val run: () -> Unit)

/**
 * One bar for everything: type an address, search, ask the AI, jump to an open tab, or type
 * "/" for actions (new private tab, find, zoom, settings, clear data…).
 */
@Composable
fun CommandBar(
    vm: BrowserViewModel,
    initial: String,
    current: Tab,
    onAskAi: (String) -> Unit,
    onCommand: (Command) -> Unit,
    extraCommands: List<ExtraCommand> = emptyList(),
    onDismiss: () -> Unit,
) {
    val private = current.private
    var field by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    var suggestions by remember { mutableStateOf<List<Suggestion>>(emptyList()) }
    val focus = remember { FocusRequester() }
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val engine = vm.prefs.value.engine
    val text = field.text
    val q = text.trim()
    val commandMode = q.startsWith("/")
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(text) {
        delay(150)
        suggestions = if (commandMode || q.isEmpty()) emptyList() else vm.suggestions(text)
    }
    BackHandler { onDismiss() }

    val ai = app.dhaal.ai.DhaalAi.on(context)
    // Commands that make sense here, filtered by what follows the "/".
    val needle = q.removePrefix("/").lowercase()
    val builtIn = Command.entries.filter { (!it.needsPage || !current.isNewTab) && !(it == Command.UseAsApp && current.appMode) && (ai || it != Command.Ai && it != Command.Summarize) }
        .filter { needle.isEmpty() || it.slash.startsWith(needle) || it.label.lowercase().contains(needle) }
    val extras = extraCommands.filter { needle.isEmpty() || it.slash.startsWith(needle) || it.label.lowercase().contains(needle) }
    // Open tabs whose title or address matches what you typed.
    val tabMatches = if (q.length < 2 || commandMode) emptyList() else vm.tabs.filter {
        it.id != current.id && it.private == private && !it.isNewTab &&
            (it.title.contains(q, true) || it.url.contains(q, true))
    }.take(3)

    fun go(t: String) { vm.load(t); onDismiss() }
    fun run(c: Command) { onDismiss(); onCommand(c) }
    fun submit() {
        when {
            commandMode -> builtIn.firstOrNull()?.let { run(it) } ?: extras.firstOrNull()?.let { onDismiss(); it.run() }
            q.isNotEmpty() -> go(q)
        }
    }

    Surface(Modifier.fillMaxSize(), color = scheme.background) {
        CompositionLocalProvider(LocalContentColor provides scheme.onSurface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
                // ---- the field ----
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Close") }
                    Row(
                        Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(26.dp)).background(scheme.surfaceContainerHigh)
                            .border(1.5.dp, Brush.horizontalGradient(listOf(Nova.Accent, Nova.AccentSoft.copy(alpha = 0.3f))), RoundedCornerShape(26.dp))
                            .padding(start = 16.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (commandMode) Icons.Rounded.Terminal else Icons.Rounded.Search, null,
                            tint = if (commandMode) Nova.AccentSoft else scheme.onSurfaceVariant, modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Box(Modifier.weight(1f)) {
                            if (text.isEmpty()) Text(
                                if (private || !ai) (if (private) "Search privately, or type / for actions" else "Search, or type / for actions") else "Search, ask AI, or type / for actions",
                                style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            BasicTextField(
                                field, { field = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
                                cursorBrush = SolidColor(Nova.Accent),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
                                keyboardActions = KeyboardActions(onGo = { submit() }),
                                modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Address, search or command" },
                            )
                        }
                        if (text.isNotEmpty()) IconButton(onClick = { field = TextFieldValue("") }) { Icon(Icons.Rounded.Close, "Clear", Modifier.size(20.dp)) }
                    }
                }

                // ---- quick actions under the field ----
                if (q.isEmpty()) Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (ai) QuickAction(Icons.Rounded.AutoAwesome, "Ask AI", accent = true) { onDismiss(); onCommand(Command.Ai) }
                    // Reads the clipboard only when tapped, so Android's "pasted" notice is expected.
                    QuickAction(Icons.Rounded.ContentPaste, "Paste") {
                        val clip = context.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                        if (!clip.isNullOrBlank()) field = TextFieldValue(clip, TextRange(clip.length))
                    }
                    if (!private) QuickAction(Icons.Rounded.Masks, "Private tab") { run(Command.NewPrivate) }
                    if (!current.isNewTab) QuickAction(Icons.Rounded.FindInPage, "Find") { run(Command.Find) }
                    QuickAction(Icons.Rounded.Terminal, "Commands") { field = TextFieldValue("/", TextRange(1)) }
                }

                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp)) {
                    if (commandMode || q.isEmpty()) {
                        if (q.isEmpty()) {
                            val others = vm.tabs.filter { it.id != current.id && it.private == private && !it.isNewTab }.takeLast(4).reversed()
                            if (others.isNotEmpty()) {
                                item { SectionLabel("Open tabs") }
                                items(others, key = { "t" + it.id }) { t -> TabRow(t) { vm.select(t.id); onDismiss() } }
                            }
                            item { SectionLabel("Actions · type / to filter") }
                        }
                        items(extras, key = { "x" + it.slash }) { c -> CommandRow(c.icon, c.label, "/" + c.slash) { onDismiss(); c.run() } }
                        items(builtIn, key = { "c" + it.name }) { c -> CommandRow(c.icon, c.label, "/" + c.slash, danger = c == Command.ClearData) { run(c) } }
                        if (commandMode && builtIn.isEmpty() && extras.isEmpty()) item {
                            Text("No action called “$q”", color = scheme.onSurfaceVariant, modifier = Modifier.padding(20.dp))
                        }
                    } else {
                        // Ask the AI: the second most common thing after going somewhere.
                        if (ai) item { AskRow(q) { onDismiss(); onAskAi(q) } }
                        if (tabMatches.isNotEmpty()) {
                            item { SectionLabel("Switch to tab") }
                            items(tabMatches, key = { "t" + it.id }) { t -> TabRow(t) { vm.select(t.id); onDismiss() } }
                        }
                        item { SectionLabel(if (private) "Search privately" else "Search and visit") }
                        item { SuggestRow(Icons.Rounded.Search, "Search “$q”", engine.name) { go(q) } }
                        items(suggestions) { s ->
                            when (s.kind) {
                                SuggestionKind.Search -> SuggestRow(Icons.Rounded.Search, s.text, null, onFill = { field = TextFieldValue(s.text, TextRange(s.text.length)) }) { go(s.text) }
                                SuggestionKind.Bookmark -> SuggestRow(Icons.Rounded.Bookmark, s.text, s.url) { go(s.url!!) }
                                SuggestionKind.History -> SuggestRow(Icons.Rounded.History, s.text, s.url) { go(s.url!!) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickAction(icon: ImageVector, label: String, accent: Boolean = false, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.height(40.dp).clip(RoundedCornerShape(20.dp))
            .background(if (accent) Nova.Accent.copy(alpha = 0.24f) else scheme.surfaceContainerHigh)
            .clickable(onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (accent) Nova.AccentSoft else scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 6.dp),
    )
}

@Composable
private fun AskRow(q: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clip(RoundedCornerShape(20.dp))
            .background(Brush.horizontalGradient(listOf(Nova.Accent.copy(alpha = 0.26f), scheme.surfaceContainerHigh)))
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(Brush.linearGradient(listOf(scheme.primary, scheme.tertiary))), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Ask Dhaal AI", style = MaterialTheme.typography.labelLarge, color = Nova.AccentSoft)
            Text(q, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text("On device", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
    }
}

@Composable
private fun TabRow(t: Tab, onClick: () -> Unit) {
    val (a, _) = tileColors(t.displayHost)
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(a), contentAlignment = Alignment.Center) {
            Text(siteName(t.displayHost).firstOrNull()?.uppercase() ?: "?", color = Color.White, style = MaterialTheme.typography.labelLarge)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(t.title.ifBlank { t.displayHost }, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t.displayHost, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        Icon(Icons.Rounded.Tab, "Switch to tab", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun CommandRow(icon: ImageVector, label: String, slash: String, danger: Boolean = false, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().height(52.dp).clickable(onClick = onClick).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (danger) scheme.error else scheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = if (danger) scheme.error else scheme.onSurface, modifier = Modifier.weight(1f))
        Text(
            slash, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(scheme.surfaceContainerHigh).padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun SuggestRow(icon: ImageVector, title: String, subtitle: String?, onFill: (() -> Unit)? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 20.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onFill != null) IconButton(onClick = onFill) { Icon(Icons.Rounded.NorthWest, "Fill in", Modifier.size(20.dp)) }
    }
}
