package app.dhaal.ui

import android.app.role.RoleManager
import android.content.Intent
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dhaal.browser.BrowserViewModel
import app.dhaal.data.BarPosition
import app.dhaal.data.PrefsState
import app.dhaal.data.SearchEngines
import app.dhaal.data.ThemeMode
import java.text.DateFormat
import java.util.Date

@Composable
internal fun PageScaffold(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                actions()
            }
            content()
        }
    }
}

@Composable
fun HistoryPage(vm: BrowserViewModel, onOpen: (String) -> Unit, onBack: () -> Unit) {
    val history by vm.history.collectAsState()
    var q by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    val items = history.filter { q.isBlank() || it.title.contains(q, true) || it.url.contains(q, true) }
    PageScaffold("History", onBack, actions = { IconButton(onClick = { confirm = true }) { Icon(Icons.Rounded.DeleteSweep, "Clear history") } }) {
        SearchField(q) { q = it }
        if (items.isEmpty()) Empty(Icons.Rounded.History, "No history", "Pages you visit in normal tabs appear here. Private tabs are never recorded.")
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            var lastDay = ""
            items.forEach { h ->
                val day = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(h.visitedAt))
                if (day != lastDay) {
                    lastDay = day
                    item(key = "d$day") { Text(day, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp)) }
                }
                item(key = h.id) { UrlRow(h.title.ifBlank { h.url }, h.url, onClick = { onOpen(h.url) }, onDelete = { vm.deleteHistory(h.id) }) }
            }
        }
    }
    if (confirm) {
        val options = listOf("Last hour" to 3_600_000L, "Today" to 86_400_000L, "Everything" to Long.MAX_VALUE)
        var pick by remember { mutableIntStateOf(2) }
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Clear history") },
            text = {
                Column {
                    options.forEachIndexed { i, (label, _) ->
                        Row(Modifier.fillMaxWidth().clickable { pick = i }, verticalAlignment = Alignment.CenterVertically) { RadioButton(pick == i, { pick = i }); Text(label) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val span = options[pick].second
                    vm.clearHistory(if (span == Long.MAX_VALUE) 0 else System.currentTimeMillis() - span)
                    confirm = false
                }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun BookmarksPage(vm: BrowserViewModel, onOpen: (String) -> Unit, onBack: () -> Unit) {
    val bookmarks by vm.bookmarks.collectAsState()
    var q by remember { mutableStateOf("") }
    val items = bookmarks.filter { q.isBlank() || it.title.contains(q, true) || it.url.contains(q, true) }
    PageScaffold("Bookmarks", onBack) {
        SearchField(q) { q = it }
        if (items.isEmpty()) Empty(Icons.Rounded.Bookmark, "No bookmarks", "Open the menu on any page and tap Bookmark.")
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(items, key = { it.url }) { b -> UrlRow(b.title, b.url, onClick = { onOpen(b.url) }, onDelete = { vm.deleteBookmark(b.url) }) }
        }
    }
}

@Composable
private fun SearchField(q: String, onChange: (String) -> Unit) {
    TextField(
        q, onChange, singleLine = true, placeholder = { Text("Search") }, leadingIcon = { Icon(Icons.Rounded.Search, null) },
        shape = RoundedCornerShape(24.dp),
        colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

@Composable
private fun UrlRow(title: String, url: String, onClick: () -> Unit, onDelete: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 20.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val host = hostOf(url)
        val (a, _) = tileColors(host)
        Box(Modifier.size(36.dp).padding(2.dp), contentAlignment = Alignment.Center) {
            Surface(shape = RoundedCornerShape(10.dp), color = a, modifier = Modifier.fillMaxSize()) {
                Box(contentAlignment = Alignment.Center) { Text(host.firstOrNull()?.uppercase() ?: "?", color = Color.White) }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onDelete) { Icon(Icons.Rounded.Close, "Delete") }
    }
}

@Composable
internal fun Empty(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String) {
    Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@Composable
fun SettingsPage(vm: BrowserViewModel, onBack: () -> Unit) {
    val p by vm.prefs.state.collectAsState()
    val context = LocalContext.current
    fun set(block: (PrefsState) -> PrefsState) = vm.prefs.update(block)
    var sites by remember { mutableStateOf(false) }
    if (sites) {
        BackHandler { sites = false }
        SitesPage(vm) { sites = false }
        return
    }
    PageScaffold("Settings", onBack) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item { Group("General") }
            item {
                Text("Search engine", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 20.dp, top = 8.dp))
                SearchEngines.forEach { e ->
                    Row(Modifier.fillMaxWidth().clickable { set { it.copy(engineId = e.id) } }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(p.engineId == e.id, { set { it.copy(engineId = e.id) } })
                        Text(e.name)
                    }
                }
            }
            item {
                Choice("Address bar", listOf("Bottom", "Top"), if (p.barPosition == BarPosition.Bottom) 0 else 1) { i -> set { it.copy(barPosition = if (i == 0) BarPosition.Bottom else BarPosition.Top) } }
            }
            item { Choice("Theme", ThemeMode.entries.map { it.label }, p.theme.ordinal) { i -> set { it.copy(theme = ThemeMode.entries[i]) } } }
            item { Toggle("AMOLED black", "Pure black backgrounds in the dark looks. Saves power on OLED screens.", p.amoled) { v -> set { it.copy(amoled = v) } } }
            item {
                SettingRow("Make Dhaal your default browser", "Open links from other apps in Dhaal") {
                    val intent = if (Build.VERSION.SDK_INT >= 29) context.getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_BROWSER)
                    else Intent(AndroidSettings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
                    runCatching { context.startActivity(intent) }
                }
            }

            item { Group("AI") }
            item { AiSettings((context.applicationContext as app.dhaal.DhaalApp).ai) }

            item { Group("Security") }
            item {
                val bio = androidx.biometric.BiometricManager.from(context).canAuthenticate(androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK) == androidx.biometric.BiometricManager.BIOMETRIC_SUCCESS
                LockSettings(vm.lock, bio)
            }

            item { Group("Privacy") }
            item { PrivacyPromise() }
            item { SettingRow("What sites may do", "Location, notifications and other things you allowed or blocked, site by site") { sites = true } }
            item { Toggle("HTTPS-only", "Always use encrypted connections; ask before opening an unencrypted page", p.httpsOnly) { v -> set { it.copy(httpsOnly = v) }; vm.applyRuntimePrefs() } }
            item { Toggle("Search suggestions from ${p.engine.name}", "Off: suggestions come only from your history and bookmarks. On: what you type is sent to the search engine as you type.", p.suggestions) { v -> set { it.copy(suggestions = v) } } }
            item { Toggle("Warn about dangerous sites", "Uses Google Safe Browsing: shortened fingerprints of addresses are checked with Google. Takes effect after restarting Dhaal.", p.safeBrowsing) { v -> set { it.copy(safeBrowsing = v) }; vm.applyRuntimePrefs() } }
            item { Toggle("Encrypted DNS (DNS-over-HTTPS)", "Hides the sites you look up from your network/ISP, but sends the lookups to Cloudflare. Takes effect after restarting Dhaal.", p.doh) { v -> set { it.copy(doh = v) } } }
            item { Toggle("Clear data when closing Dhaal", "History, cookies, cache and open tabs are deleted when you close the app from Recents", p.clearOnExit) { v -> set { it.copy(clearOnExit = v) } } }
            item { Toggle("Show frequently visited sites", "Shortcuts on the new-tab page. Long-press one to remove it, or use Clear.", p.showTopSites) { v -> set { it.copy(showTopSites = v) } } }

            item { Group("Storage") }
            item {
                // The engine's cache of pages, images and video, with its size on the phone.
                var cacheMb by remember { mutableStateOf<Long?>(null) }
                var clearing by remember { mutableStateOf(false) }
                val scope = rememberCoroutineScope()
                LaunchedEffect(Unit) { cacheMb = vm.cacheSizeMb() }
                SettingRow(
                    if (clearing) "Clearing cache…" else "Clear cache" + (cacheMb?.let { " ($it MB)" } ?: ""),
                    "Saved copies of pages, images and videos. Sites load again from the network; logins, history and settings stay.",
                ) {
                    if (clearing) return@SettingRow
                    clearing = true
                    scope.launch {
                        vm.clearCache()
                        cacheMb = vm.cacheSizeMb()
                        clearing = false
                        android.widget.Toast.makeText(context, "Cache cleared", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }

            item { Group("About") }
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text("Dhaal ${app.dhaal.BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Built on GeckoView (Mozilla, MPL-2.0). Ad blocking by uBlock Origin (GPLv3). " +
                            "Dhaal is free software under the GNU GPL v3.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** States plainly what can leave the phone, answering "my data should not go anywhere". */
@Composable
private fun PrivacyPromise() {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Shield, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                Spacer(Modifier.width(8.dp))
                Text("Your data stays on this phone", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Dhaal has no account, no analytics, no crash uploads and no cloud backup, and the engine's own background " +
                    "connections are switched off. Only these can use the internet: the sites you open, ad-blocker filter-list " +
                    "updates (public lists, nothing about you is sent), and any option below that you turn on.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun Group(title: String) {
    Column {
        Spacer(Modifier.height(8.dp))
        HorizontalDivider(Modifier.padding(horizontal = 20.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp))
    }
}

@Composable
private fun Toggle(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked, onChange)
    }
}

@Composable
private fun SettingRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Choice(title: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(8.dp))
        Segments(options, selected, onSelect = onSelect)
    }
}

/** First launch: what Dhaal does, pick a search engine, offer to become the default browser. */
@Composable
fun Onboarding(vm: BrowserViewModel, onDone: () -> Unit) {
    var step by remember { mutableIntStateOf(0) }
    val p by vm.prefs.state.collectAsState()
    val context = LocalContext.current
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(28.dp), verticalArrangement = Arrangement.Center) {
            when (step) {
                0 -> {
                    Icon(Icons.Rounded.Shield, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(16.dp))
                    Text("Welcome to Dhaal", style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Ads, trackers and pop-ups are blocked automatically. No account, no tracking: your browsing stays on this phone.",
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                1 -> {
                    Text("Choose your search engine", style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.height(12.dp))
                    SearchEngines.forEach { e ->
                        Row(Modifier.fillMaxWidth().clickable { vm.prefs.update { it.copy(engineId = e.id) } }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(p.engineId == e.id, { vm.prefs.update { it.copy(engineId = e.id) } })
                            Text(e.name, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                else -> {
                    Text("Use Dhaal for every link?", style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.height(8.dp))
                    Text("Links from WhatsApp, email and other apps will open in Dhaal, with ads blocked.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = {
                        val intent = if (Build.VERSION.SDK_INT >= 29) context.getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_BROWSER)
                        else Intent(AndroidSettings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
                        runCatching { context.startActivity(intent) }
                    }) { Text("Set as default browser") }
                }
            }
            Spacer(Modifier.height(32.dp))
            Row(Modifier.fillMaxWidth()) {
                TextButton(onClick = onDone) { Text("Skip") }
                Spacer(Modifier.weight(1f))
                Button(onClick = { if (step < 2) step++ else onDone() }) { Text(if (step < 2) "Next" else "Start browsing") }
            }
        }
    }
}
