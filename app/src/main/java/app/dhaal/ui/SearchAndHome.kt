package app.dhaal.ui

import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dhaal.browser.BrowserViewModel
import app.dhaal.browser.Suggestion
import app.dhaal.browser.SuggestionKind
import app.dhaal.data.HistoryEntity
import kotlinx.coroutines.delay

/** Full-screen address entry with suggestions. */
@Composable
fun SearchOverlay(vm: BrowserViewModel, initial: String, private: Boolean, onDismiss: () -> Unit) {
    var field by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    var suggestions by remember { mutableStateOf<List<Suggestion>>(emptyList()) }
    val focus = remember { FocusRequester() }
    val context = LocalContext.current
    val engine = vm.prefs.value.engine
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(field.text) {
        delay(150)
        suggestions = vm.suggestions(field.text)
    }
    fun go(text: String) {
        vm.load(text)
        onDismiss()
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Close") }
                TextField(
                    value = field,
                    onValueChange = { field = it },
                    placeholder = { Text(if (private) "Search privately with ${engine.name}" else "Search with ${engine.name} or type address") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
                    keyboardActions = KeyboardActions(onGo = { go(field.text) }),
                    shape = RoundedCornerShape(24.dp),
                    colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                    trailingIcon = { if (field.text.isNotEmpty()) IconButton(onClick = { field = TextFieldValue("") }) { Icon(Icons.Rounded.Close, "Clear") } },
                    modifier = Modifier.weight(1f).focusRequester(focus),
                )
            }
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Reads the clipboard only when tapped, so Android's "pasted" notice is expected.
                AssistChip(
                    onClick = {
                        val text = context.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                        if (!text.isNullOrBlank()) field = TextFieldValue(text, TextRange(text.length))
                    },
                    label = { Text("Paste") },
                    leadingIcon = { Icon(Icons.Rounded.ContentPaste, null, Modifier.size(18.dp)) },
                )
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
                if (field.text.isNotBlank()) item {
                    SuggestionRow(Icons.Rounded.Search, "Search “${field.text}”", engine.name) { go(field.text) }
                }
                items(suggestions) { s ->
                    when (s.kind) {
                        SuggestionKind.Search -> SuggestionRow(Icons.Rounded.Search, s.text, null, onFill = { field = TextFieldValue(s.text, TextRange(s.text.length)) }) { go(s.text) }
                        SuggestionKind.Bookmark -> SuggestionRow(Icons.Rounded.Bookmark, s.text, s.url) { go(s.url!!) }
                        SuggestionKind.History -> SuggestionRow(Icons.Rounded.History, s.text, s.url) { go(s.url!!) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SuggestionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String?, onFill: (() -> Unit)? = null, onClick: () -> Unit) {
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

/** What a fresh tab shows: search, shortcuts, and (phase 2) the Shields stats card. */
@Composable
fun NewTabPage(
    private: Boolean,
    topSites: List<HistoryEntity>,
    onSearch: () -> Unit,
    onOpen: (String) -> Unit,
    statsCard: @Composable () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().background(scheme.surface).statusBarsPadding().padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(48.dp))
        Box(Modifier.size(72.dp).clip(CircleShape).background(scheme.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Shield, null, tint = scheme.onPrimaryContainer, modifier = Modifier.size(40.dp))
        }
        Spacer(Modifier.height(12.dp))
        Text(if (private) "Private tab" else "Dhaal", style = MaterialTheme.typography.headlineMedium, color = scheme.onSurface)
        Text(
            if (private) "Nothing you do here is saved: no history, cookies or form data once you close it."
            else "Ads and trackers are blocked. Nothing you do is sent anywhere.",
            style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Surface(onClick = onSearch, shape = RoundedCornerShape(28.dp), color = scheme.surfaceContainerHighest, modifier = Modifier.fillMaxWidth().height(56.dp)) {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Search, null, tint = scheme.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                Text("Search or type address", color = scheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(16.dp))
        statsCard()
        if (!private && topSites.isNotEmpty()) {
            val sites = topSites.distinctBy { hostOf(it.url) }.take(8)
            LazyVerticalGrid(GridCells.Fixed(4), Modifier.fillMaxWidth().padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(sites, key = { it.url }) { s -> Shortcut(hostOf(s.url), s.title) { onOpen(s.url) } }
            }
        }
    }
}

@Composable
private fun Shortcut(host: String, title: String, onClick: () -> Unit) {
    val (a, _) = tileColors(host)
    Column(Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(a), contentAlignment = Alignment.Center) {
            Text(host.firstOrNull()?.uppercase() ?: "?", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(6.dp))
        Text(host.substringBefore('.').replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

fun hostOf(url: String): String = runCatching { android.net.Uri.parse(url).host?.removePrefix("www.") }.getOrNull().orEmpty().ifEmpty { url }

private val tilePairs = listOf(
    Color(0xFF0E7C66) to Color(0xFF6FD9BD), Color(0xFF3949AB) to Color(0xFF8C9EFF), Color(0xFFC62828) to Color(0xFFFF8A80),
    Color(0xFF6A1B9A) to Color(0xFFCE93D8), Color(0xFFEF6C00) to Color(0xFFFFCC80), Color(0xFF00838F) to Color(0xFF80DEEA),
)
fun tileColors(seed: String) = tilePairs[(seed.hashCode() and 0x7fffffff) % tilePairs.size]
