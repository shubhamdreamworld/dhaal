package app.dhaal.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.FindInPage
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Masks
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddToHomeScreen
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.LocalLibrary
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dhaal.browser.BrowserViewModel
import app.dhaal.browser.PendingPrompt
import app.dhaal.browser.Tab
import app.dhaal.shareText
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.StorageController
import java.text.DateFormat
import java.util.Date

enum class MenuAction { Forward, NewTab, NewPrivate, Bookmarks, History, Downloads, SaveMedia, Find, Zoom, Desktop, Bookmark, Share, HomeScreen, SavePdf, UseAsApp, SiteInfo, Settings, /* Reader: */ ReaderView, Library, Pdf }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MenuSheet(tab: Tab, bookmarked: Boolean, onDismiss: () -> Unit, onAction: (MenuAction) -> Unit) {
    DhaalSheet(onDismissRequest = onDismiss) {
        val items = listOf(
            Triple(MenuAction.Forward, Icons.AutoMirrored.Rounded.ArrowForward, "Forward"),
            Triple(MenuAction.NewTab, Icons.Rounded.Add, "New tab"),
            Triple(MenuAction.NewPrivate, Icons.Rounded.Masks, "Private tab"),
            Triple(MenuAction.Bookmarks, Icons.Rounded.Bookmarks, "Bookmarks"),
            Triple(MenuAction.History, Icons.Rounded.History, "History"),
            Triple(MenuAction.Downloads, Icons.Rounded.Download, "Downloads"),
            // Owner, 29 Oct 2026: save the page's videos and music.
            Triple(MenuAction.SaveMedia, Icons.Rounded.VideoLibrary, "Save video / audio / photo"),
            Triple(MenuAction.Find, Icons.Rounded.FindInPage, "Find in page"),
            Triple(MenuAction.Zoom, Icons.Rounded.ZoomIn, "Zoom"),
            Triple(MenuAction.Desktop, Icons.Rounded.DesktopWindows, if (tab.desktopMode) "Mobile site" else "Desktop site"),
            Triple(MenuAction.Bookmark, if (bookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, if (bookmarked) "Bookmarked" else "Bookmark"),
            Triple(MenuAction.Share, Icons.Rounded.Share, "Share"),
            Triple(MenuAction.HomeScreen, Icons.Rounded.AddToHomeScreen, "Add to Home screen"),
            Triple(MenuAction.SavePdf, Icons.Rounded.PictureAsPdf, "Page as PDF"),
            Triple(MenuAction.UseAsApp, Icons.Rounded.Fullscreen, "Full screen"),
            // Reader (app.dhaal.reader)
            Triple(MenuAction.ReaderView, Icons.Rounded.AutoStories, "Reader view"),
            Triple(MenuAction.Library, Icons.Rounded.LocalLibrary, "Library"),
            Triple(MenuAction.Pdf, Icons.Rounded.PictureAsPdf, "PDF tools"),
            Triple(MenuAction.SiteInfo, Icons.Rounded.Tune, "Site information"),
            Triple(MenuAction.Settings, Icons.Rounded.Settings, "Settings"),
        ).filter { (a, _, _) ->
            !(tab.isNewTab && a in setOf(MenuAction.SaveMedia, MenuAction.Find, MenuAction.Zoom, MenuAction.Desktop, MenuAction.Bookmark, MenuAction.Share, MenuAction.HomeScreen, MenuAction.SavePdf, MenuAction.UseAsApp, MenuAction.SiteInfo, MenuAction.ReaderView) ||
                // The phone's Home screen would name a page from a private tab.
                a == MenuAction.HomeScreen && tab.private ||
                a == MenuAction.Forward && !tab.canGoForward ||
                // Already in app mode (the menu opened from the app-mode pill): nothing to switch to.
                a == MenuAction.UseAsApp && tab.appMode)
        }
        LazyVerticalGrid(GridCells.Fixed(iconsAcross()), Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp)) {
            items(items, key = { it.first }) { (action, icon, label) ->
                Column(
                    Modifier.clip(RoundedCornerShape(16.dp)).clickable { onAction(action) }.padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.size(52.dp)) {
                        Icon(icon, null, Modifier.padding(14.dp), tint = if (action == MenuAction.Bookmark && bookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** Connection, certificate and site data. No padlock: only problems are loud. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SiteInfoSheet(vm: BrowserViewModel, tab: Tab, onDismiss: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val sec = tab.security
    val https = tab.url.startsWith("https://")
    DhaalSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Text(tab.displayHost, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.Top) {
                Icon(if (https && sec.secure) Icons.Rounded.VerifiedUser else Icons.Rounded.Error, null, tint = if (https && sec.secure) scheme.primary else scheme.error)
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(
                        when {
                            !https -> "Not secure"
                            sec.mixedContent -> "Partly secure"
                            sec.secure -> "Connection is encrypted"
                            else -> "Certificate problem"
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        when {
                            !https -> "This page isn't encrypted. Anyone on this network could see or change it. Don't enter passwords or card details."
                            sec.mixedContent -> "Some parts of this page are loaded without encryption."
                            else -> "Your connection to this site is private. That doesn't mean the site itself is trustworthy, so check the address."
                        },
                        style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                    )
                    if (https && sec.issuer != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Certificate by ${sec.issuer}" + (sec.validUntil?.let { " · valid until " + DateFormat.getDateInstance().format(Date(it)) } ?: ""),
                            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
            var perms by remember(tab.url) { mutableStateOf(emptyList<GeckoSession.PermissionDelegate.ContentPermission>()) }
            LaunchedEffect(tab.url) { perms = app.dhaal.browser.SitePermissions.of(vm.runtime, tab.url, tab.private) }
            if (perms.isNotEmpty()) {
                Spacer(Modifier.height(20.dp))
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))
                Text("What this site may do", style = MaterialTheme.typography.titleMedium)
                perms.forEach { SitePermissionRow(vm, it) }
            }
            Spacer(Modifier.height(20.dp))
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = {
                val host = sec.host.ifEmpty { tab.displayHost }
                vm.runtime.storageController.clearDataFromBaseDomain(host, StorageController.ClearFlags.ALL)
                vm.events.tryEmit(app.dhaal.browser.BrowserEvent.Message("Cookies and data for $host cleared"))
                tab.session.reload()
                onDismiss()
            }) { Text("Clear cookies and site data") }
        }
    }
}

@Composable
fun FindBar(vm: BrowserViewModel) {
    val q = vm.findQuery ?: return
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextField(
                value = q, onValueChange = { vm.find(it) }, singleLine = true, placeholder = { Text("Find in page") },
                colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                modifier = Modifier.weight(1f),
            )
            Text(vm.findResult, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp))
            IconButton(onClick = { vm.find(q, forward = false) }) { Icon(Icons.Rounded.KeyboardArrowUp, "Previous match") }
            IconButton(onClick = { vm.find(q, forward = true) }) { Icon(Icons.Rounded.KeyboardArrowDown, "Next match") }
            IconButton(onClick = { vm.find(null) }) { Icon(Icons.Rounded.Close, "Close find") }
        }
    }
}

/** Page zoom, like Ctrl − / Ctrl + on a laptop (menu → Zoom). Remembered per site. */
@Composable
fun ZoomBar(vm: BrowserViewModel) {
    if (!vm.zoomBar) return
    val tab = vm.selected ?: return
    val level = app.dhaal.browser.Zoom.levelOf(tab)
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.ZoomIn, null, Modifier.padding(horizontal = 8.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                if (tab.private) "Zoom (this page)" else "Zoom · ${tab.displayHost}",
                style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { vm.zoom(up = false) }, enabled = level > app.dhaal.browser.Zoom.steps.first()) {
                Icon(Icons.Rounded.Remove, "Smaller")
            }
            TextButton(onClick = { vm.resetZoom() }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text("$level%", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            IconButton(onClick = { vm.zoom(up = true) }, enabled = level < app.dhaal.browser.Zoom.steps.last()) {
                Icon(Icons.Rounded.Add, "Bigger")
            }
            IconButton(onClick = { vm.zoomBar = false }) { Icon(Icons.Rounded.Close, "Close zoom") }
        }
    }
}

/** Shows the oldest question of the page on the screen; one from a tab behind it waits its turn. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PromptHost(vm: BrowserViewModel, onPickFiles: (PendingPrompt.File) -> Unit) {
    val tab = vm.selected
    val p = vm.prompts.firstOrNull { it.from == null || it.from === tab?.session } ?: return
    fun done() { vm.prompts.remove(p) }
    val context = LocalContext.current
    when (p) {
        is PendingPrompt.LinkMenu -> DhaalSheet(onDismissRequest = { done() }) {
            val target = p.link ?: p.src
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp)) {
                Text(target.orEmpty(), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                if (p.link != null) {
                    MenuRow(Icons.Rounded.Add, "Open in new tab") { vm.newTab(p.link, private = vm.selected?.private == true, parentId = vm.selectedId, select = false); vm.events.tryEmit(app.dhaal.browser.BrowserEvent.Message("Opened in a new tab")); done() }
                    MenuRow(Icons.Rounded.Masks, "Open in private tab") { vm.newTab(p.link, private = true, select = true); done() }
                }
                MenuRow(Icons.Rounded.ContentCopy, if (p.link != null) "Copy link" else "Copy image address") {
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("link", target))
                    done()
                }
                MenuRow(Icons.Rounded.Share, "Share") {
                    context.shareText(target.orEmpty())
                    done()
                }
                if (p.link?.startsWith("http", true) == true) MenuRow(Icons.Rounded.Download, "Download link") { vm.download(p.link); done() }
                // A long-pressed video or song: the Save sheet, with this one first.
                if (p.type == GeckoSession.ContentDelegate.ContextElement.TYPE_VIDEO || p.type == GeckoSession.ContentDelegate.ContextElement.TYPE_AUDIO) {
                    val audio = p.type == GeckoSession.ContentDelegate.ContextElement.TYPE_AUDIO
                    MenuRow(Icons.Rounded.Download, if (audio) "Save audio" else "Save video or its audio") {
                        vm.saveMediaAsk = app.dhaal.download.SaveMediaAsk(p.src?.takeIf { it.startsWith("http") })
                        done()
                    }
                }
                if (p.type == GeckoSession.ContentDelegate.ContextElement.TYPE_IMAGE && p.src != null) {
                    MenuRow(Icons.Rounded.Download, "Download image") {
                        val private = vm.selected?.private == true
                        // Through Dhaal itself (the page's login and referrer, into the gallery);
                        // Android's download manager has neither and social sites refuse it.
                        if (p.src.startsWith("http")) vm.saveMedia(app.dhaal.download.SaveRequest(app.dhaal.download.MediaKind.Photo, p.src, false, "", vm.selected?.url, private))
                        else vm.download(p.src)
                        done()
                    }
                    MenuRow(Icons.AutoMirrored.Rounded.OpenInNew, "Open image in new tab") { vm.newTab(p.src, private = vm.selected?.private == true); done() }
                }
            }
        }
        else -> EnginePrompt(p, tab?.url?.takeIf { it.startsWith("http") }?.let(::hostOf).orEmpty(), onPickFiles, ::done)
    }
}

@Composable
fun MenuRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null)
        Spacer(Modifier.width(20.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
