package app.dhaal.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dhaal.browser.BrowserViewModel
import app.dhaal.browser.Tab
import app.dhaal.download.Downloads
import app.dhaal.download.FoundMedia
import app.dhaal.download.MediaFinder
import app.dhaal.download.MediaKind
import app.dhaal.download.MediaTypes
import app.dhaal.download.PageMedia
import app.dhaal.download.SaveJob
import app.dhaal.download.SaveMediaAsk
import app.dhaal.download.SaveRequest
import app.dhaal.download.SaveState
import app.dhaal.download.StoreTarget
import app.dhaal.download.YtUrl
import app.dhaal.download.Quality

/**
 * Toolbar badge: this page plays or loaded a video or a song, tap to save it. Only shown when
 * there is something (and not on YouTube while it found nothing, where it could only say no).
 */
@Composable
fun DownloadBadge(tab: Tab, onClick: () -> Unit) {
    if (tab.isNewTab) return
    val found = tab.mediaFound
    if (found == 0 && tab.media == null && !YtUrl.isVideoPage(tab.url) && !MediaTypes.isSocial(tab.url)) return
    val scheme = MaterialTheme.colorScheme
    IconButton(onClick = onClick) {
        Box {
            Icon(Icons.Rounded.Download, "Save video, audio or photo", tint = scheme.primary, modifier = Modifier.size(22.dp))
            if (found > 0) {
                Text(
                    if (found > 9) "9+" else "$found",
                    fontSize = 9.sp, fontWeight = FontWeight.Bold, color = scheme.onPrimary,
                    modifier = Modifier.align(Alignment.TopEnd).offset(x = 8.dp, y = (-6).dp)
                        .clip(RoundedCornerShape(8.dp)).background(scheme.primary).padding(horizontal = 4.dp),
                )
            }
        }
    }
}

/**
 * "Save video / audio": what the page plays or links to, each with "Video" and "Audio only"
 * (or "Save audio" for a song). Streams offer their picture sizes. Protected and live videos
 * say plainly why they can't be saved.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaveMediaSheet(vm: BrowserViewModel, tab: Tab, ask: SaveMediaAsk, onDismiss: () -> Unit, onOpenDownloads: () -> Unit) {
    var page by remember(tab.id, ask) { mutableStateOf<PageMedia?>(null) }
    var round by remember { mutableIntStateOf(0) }
    LaunchedEffect(tab.id, ask, round) {
        page = null
        page = try {
            MediaFinder.find(tab, ask.src)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e // another tab or "Look again": its own search answers, not this one's "couldn't look"
        } catch (e: Exception) {
            android.util.Log.w("Dhaal", "looking for media failed", e)
            PageMedia(emptyList(), false, false, false, false)
        }
    }
    val pageUrl = tab.url.takeIf { it.startsWith("http") }
    // Several things on one page (owner, 26 Nov 2026: "no multiple downloads option"): the sheet
    // stays open after each save and marks what is already saving; "Save all" takes them all.
    val saving = remember(tab.id, ask) { mutableStateListOf<String>() }
    fun save(m: FoundMedia, audioOnly: Boolean, quality: Quality? = null, close: Boolean = (page?.items?.size ?: 0) <= 1) {
        val photo = m.kind == MediaKind.Photo
        if (!photo) Downloads.rememberChoice(pageUrl, audioOnly)
        // A link with no name of its own keeps the file's name, not the page's (every file of a
        // page would otherwise be called after it).
        val r = if (m.kind == MediaKind.YouTube) {
            // The chosen stream (or the default: the best phone-sized picture, the best sound).
            val q = quality ?: (if (audioOnly) m.audioQualities.firstOrNull() else m.qualities.firstOrNull { it.height <= 1080 } ?: m.qualities.firstOrNull())
            if (q?.url == null) return
            SaveRequest(
                m.kind, q.url, audioOnly, m.title, pageUrl, tab.private, quality = q.id,
                audioUrl = if (audioOnly) null else q.url2, ext = q.ext, size = q.size, audioSize = if (audioOnly) 0 else q.size2,
            )
        } else {
            SaveRequest(m.kind, m.url, audioOnly, m.title, pageUrl, tab.private, mime = m.mime, quality = quality?.id)
        }
        vm.saveMedia(r)
        saving += m.url
        if (close) onDismiss()
    }
    val preferAudio = Downloads.defaultAudioOnly(pageUrl)
    val scheme = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp)) {
            Text("Save video, audio or photo", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp))
            Text(
                "Videos go to Movies/${StoreTarget.FOLDER}, music to Music/${StoreTarget.FOLDER}, photos to Pictures/${StoreTarget.FOLDER}" + if (vm.vpn.enabled) " · through the private VPN" else "",
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp),
            )
            Spacer(Modifier.height(8.dp))
            val p = page
            when {
                p == null -> Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(14.dp))
                    Text("Looking for videos, music and photos…")
                }
                p.items.isEmpty() -> Notice(
                    when {
                        p.youtubeError != null -> p.youtubeError
                        !p.answered -> "Couldn't look into this page yet. Reload it, or try again in a moment."
                        p.youtube -> "Open a video on YouTube (a watch, Shorts or youtu.be page), then tap Save video / audio."
                        p.protected -> "This video is protected and can't be saved."
                        p.needsLogin -> "This site isn't showing the post. If it asks you to log in, log in here in Dhaal, open the post, then tap Look again. A private account's posts need a login that follows it."
                        p.social -> "Nothing to save on screen. Open the post, reel or photo itself, then tap Save."
                        p.hiddenPlayer -> "This player hides its video. Play it for a few seconds, then tap Look again."
                        else -> "No video is playing on this page. On a page that lists videos, open one (tap it), let it start, then tap Save. Each video's own page can be saved."
                    },
                    locked = p.protected && !p.youtube,
                )
                else -> {
                    val savable = p.items.filter { !it.protected && !it.live && it.kind != MediaKind.YouTube }
                    val left = savable.filter { it.url !in saving }
                    if (savable.size >= 2) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${savable.size} found", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Button(enabled = left.isNotEmpty(), onClick = {
                                left.forEach { save(it, audioOnly = it.audio || (preferAudio == true && it.kind != MediaKind.Photo), close = false) }
                                onOpenDownloads()
                            }) {
                                Icon(Icons.Rounded.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                                Text(if (left.size == savable.size) "Save all" else "Save the other ${left.size}")
                            }
                        }
                    }
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                        items(p.items, key = { it.url }) { m -> MediaRow(m, preferAudio, saving = m.url in saving, onSave = { a, b, c -> save(a, b, c) }) }
                        if (p.protected) item { Notice("A video on this page is protected and can't be saved.", locked = true) }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { round++ }, enabled = page != null) {
                    Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Look again")
                }
                TextButton(onClick = onOpenDownloads) {
                    Icon(Icons.Rounded.FolderOpen, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Downloads")
                }
            }
        }
    }
}

@Composable
private fun Notice(text: String, locked: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp), verticalAlignment = Alignment.Top) {
        Icon(if (locked) Icons.Rounded.Lock else Icons.Rounded.ErrorOutline, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(14.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** "Video · MP4 · 1280×720 · 34 MB", "Stream · up to 1080p · 12:30", "Audio · MP3 · 5 MB". */
private fun describe(m: FoundMedia): String {
    val parts = ArrayList<String>()
    parts += when {
        m.kind == MediaKind.YouTube -> "YouTube"
        m.kind == MediaKind.Photo -> "Photo"
        m.kind != MediaKind.File && m.audio -> "Audio stream"
        m.kind != MediaKind.File -> "Video stream"
        m.audio -> "Audio"
        else -> "Video"
    }
    if (m.kind == MediaKind.File) MediaTypes.extFor(m.url, m.mime).uppercase().let { parts += it }
    when {
        m.qualities.size > 1 -> parts += "up to ${m.qualities.first().height.takeIf { it > 0 }?.let { "${it}p" } ?: m.qualities.first().label}"
        m.height > 0 -> parts += if (m.width > 0) "${m.width}×${m.height}" else "${m.height}p"
    }
    if (m.durationSec > 0) parts += MediaTypes.clock(m.durationSec)
    if (m.size > 0) parts += MediaTypes.size(m.size)
    return parts.joinToString(" · ")
}

/**
 * One thing to save, with "Video" and "Audio only". [preferAudio] is how this site was saved
 * last time: that button is the filled one. YouTube rows open a row of picture sizes under
 * "Video" and of sound tracks under "Audio only" (highest bit rate first).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MediaRow(m: FoundMedia, preferAudio: Boolean?, saving: Boolean, onSave: (FoundMedia, Boolean, Quality?) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var choose by remember(m.url) { mutableStateOf(false) }
    var chooseAudio by remember(m.url) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = RoundedCornerShape(12.dp), color = scheme.surfaceContainerHighest, modifier = Modifier.size(40.dp)) {
                Icon(if (m.kind == MediaKind.Photo) Icons.Rounded.Image else if (m.audio) Icons.Rounded.MusicNote else Icons.Rounded.Movie, null, Modifier.padding(9.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                val name = m.title.ifBlank { MediaTypes.fileName("", m.url, MediaTypes.extFor(m.url, m.mime), m.audio, m.kind == MediaKind.Photo).substringBeforeLast('.') }
                Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(describe(m), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(8.dp))
        if (saving) Text("Saving: see Downloads", style = MaterialTheme.typography.labelLarge, color = scheme.primary, modifier = Modifier.padding(bottom = 6.dp))
        when {
            m.protected -> Text("This video is protected and can't be saved.", style = MaterialTheme.typography.bodyMedium, color = scheme.error)
            m.live -> Text("This is a live stream. It can't be saved.", style = MaterialTheme.typography.bodyMedium, color = scheme.error)
            m.kind == MediaKind.Photo -> Button(onClick = { onSave(m, false, null) }) { Icon(Icons.Rounded.Image, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Save photo") }
            m.audio && m.audioQualities.size <= 1 -> Button(onClick = { onSave(m, true, m.audioQualities.firstOrNull()) }) { Text("Save audio") }
            else -> {
                val videoFilled = preferAudio != true
                val onVideo = { if (m.qualities.size > 1) { choose = !choose; chooseAudio = false } else onSave(m, false, null) }
                val onAudio = { if (m.audioQualities.size > 1) { chooseAudio = !chooseAudio; choose = false } else onSave(m, true, null) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!m.audio) {
                        if (videoFilled) Button(onClick = onVideo) { Icon(Icons.Rounded.Movie, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Video") }
                        else OutlinedButton(onClick = onVideo) { Icon(Icons.Rounded.Movie, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Video") }
                    }
                    if (videoFilled && !m.audio) OutlinedButton(onClick = onAudio) { Icon(Icons.Rounded.MusicNote, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Audio only") }
                    else Button(onClick = onAudio) { Icon(Icons.Rounded.MusicNote, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Audio only") }
                }
                if (choose) {
                    Text("Choose the quality", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        m.qualities.forEach { q -> FilterChip(selected = false, onClick = { onSave(m, false, q) }, label = { Text(q.label) }) }
                    }
                }
                if (chooseAudio) {
                    Text("Choose the sound", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        m.audioQualities.forEach { q -> FilterChip(selected = false, onClick = { onSave(m, true, q) }, label = { Text(q.label) }) }
                    }
                }
            }
        }
    }
    HorizontalDivider(Modifier.padding(horizontal = 24.dp))
}

/** Dhaal's downloads: what is saving now and what was saved (Menu → Downloads). */
@Composable
fun DownloadsPage(onPhoneDownloads: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize(), color = scheme.surface) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                Text("Downloads", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = { Downloads.clearFinished() }, enabled = Downloads.jobs.any { !it.active }) { Icon(Icons.Rounded.DeleteSweep, "Clear finished from this list") }
                IconButton(onClick = onPhoneDownloads) { Icon(Icons.Rounded.FolderOpen, "All downloads on the phone") }
            }
            if (Downloads.jobs.isEmpty()) {
                Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.Download, null, Modifier.size(48.dp), tint = scheme.primary)
                    Spacer(Modifier.height(12.dp))
                    Text("Nothing saved yet", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "On a page with a video or a song, tap the download button in the address bar, or Menu → Save video / audio / photo. Videos go to Movies/${StoreTarget.FOLDER}, music to Music/${StoreTarget.FOLDER}, photos to Pictures/${StoreTarget.FOLDER}.",
                        style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = onPhoneDownloads) { Text("All downloads on the phone") }
                }
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(Downloads.jobs, key = { it.id }) { j -> JobRow(j, onOpen = { if (!Downloads.open(context, j)) android.widget.Toast.makeText(context, "No app on the phone opens this file", android.widget.Toast.LENGTH_SHORT).show() }, onShare = { Downloads.share(context, j) }) }
            }
        }
    }
}

@Composable
private fun JobRow(j: SaveJob, onOpen: () -> Unit, onShare: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val icon: ImageVector = when {
        j.mime.startsWith("image/") || j.request?.kind == MediaKind.Photo -> Icons.Rounded.Image
        j.mime.startsWith("audio/") || j.request?.audioOnly == true -> Icons.Rounded.MusicNote
        j.mime.startsWith("video/") || (j.request?.kind?.let { it != MediaKind.File } == true && j.request?.audioOnly != true) || MediaTypes.extOf(j.name) in MediaTypes.videoExt -> Icons.Rounded.Movie
        else -> Icons.AutoMirrored.Rounded.InsertDriveFile
    }
    Row(
        Modifier.fillMaxWidth().clickable(enabled = j.state == SaveState.Done, onClick = onOpen).padding(start = 20.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(shape = RoundedCornerShape(10.dp), color = scheme.surfaceContainerHighest, modifier = Modifier.size(36.dp)) {
            Icon(icon, null, Modifier.padding(8.dp), tint = if (j.state == SaveState.Failed) scheme.error else scheme.onSurface)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(j.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val line = when (j.state) {
                SaveState.Queued -> "Waiting for another download to finish…"
                SaveState.Waiting, SaveState.Saving -> j.message
                SaveState.Running -> (if (j.total > 0) MediaTypes.size(j.done) + " of " + MediaTypes.size(j.total) else MediaTypes.size(j.done)) +
                    (if (j.progress >= 0) " · ${(j.progress * 100).toInt()}%" else "")
                SaveState.Done -> "Saved" + (if (j.done > 0) " · " + MediaTypes.size(j.done) else "") + " · tap to open"
                SaveState.Failed -> j.message.ifBlank { "Couldn't save" }
                SaveState.Cancelled -> "Cancelled"
            }
            Text(line, style = MaterialTheme.typography.bodySmall, color = if (j.state == SaveState.Failed) scheme.error else scheme.onSurfaceVariant, maxLines = 2)
            if (j.active) {
                Spacer(Modifier.height(4.dp))
                if (j.progress >= 0 && j.state != SaveState.Queued) LinearProgressIndicator(progress = { j.progress }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
        when {
            j.active -> IconButton(onClick = { Downloads.cancel(j) }) { Icon(Icons.Rounded.Close, "Cancel") }
            else -> {
                if (j.state == SaveState.Done) IconButton(onClick = onShare) { Icon(Icons.Rounded.Share, "Share") }
                if ((j.state == SaveState.Failed || j.state == SaveState.Cancelled) && j.request != null) IconButton(onClick = { Downloads.retry(j) }) { Icon(Icons.Rounded.Refresh, "Retry") }
                IconButton(onClick = { Downloads.remove(j) }) { Icon(Icons.Rounded.Close, "Remove from the list (the file stays)") }
            }
        }
    }
}
