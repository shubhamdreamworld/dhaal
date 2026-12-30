package app.dhaal.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import app.dhaal.browser.PendingPrompt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * <input type="file">: the camera, the photo picker or Android's file picker. The engine opens files
 * by their path, and Android gives other apps' files without one, so the page gets a copy from the
 * cache. (Until 31 Dec 2026 it was handed Android's address, and no upload ever arrived.)
 */
class FileChooser(private val activity: FragmentActivity) {
    private var now: PendingPrompt.File? = null
    /** Asked on a small sheet when a page takes photos or videos: from where? */
    private var asking by mutableStateOf<PendingPrompt.File?>(null)
    /** Large files take a moment to copy. */
    private var copying by mutableStateOf<Job?>(null)
    private var shot: File? = null
    private var film = false

    private val one = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { give(listOfNotNull(it)) }
    private val many = activity.registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { give(it) }
    private val folder = activity.registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> now?.pick(activity, listOfNotNull(uri)); now = null }
    private val onePhoto = activity.registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { give(listOfNotNull(it)) }
    private val photos = activity.registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(100)) { give(it) }
    private val picture = activity.registerForActivityResult(ActivityResultContracts.TakePicture()) { taken(it) }
    private val video = activity.registerForActivityResult(ActivityResultContracts.CaptureVideo()) { taken(it) }
    private val allowCamera = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) shoot() else { say("Dhaal needs the camera for that"); drop() } }

    fun choose(p: PendingPrompt.File) {
        drop() // an older one nobody answered
        now = p
        when {
            p.folder -> launch { folder.launch(null) }
            p.camera && (p.takes("image") || p.takes("video")) -> { film = !p.takes("image"); shoot() }
            p.types.isNotEmpty() && (p.takes("image") || p.takes("video")) -> asking = p
            else -> files(p)
        }
    }

    private fun files(p: PendingPrompt.File) = launch {
        val types = p.types.ifEmpty { listOf("*/*") }.toTypedArray()
        if (p.multiple) many.launch(types) else one.launch(types)
    }

    private fun gallery(p: PendingPrompt.File) = launch {
        val kind = when {
            p.takes("image") && p.takes("video") -> ActivityResultContracts.PickVisualMedia.ImageAndVideo
            p.takes("video") -> ActivityResultContracts.PickVisualMedia.VideoOnly
            else -> ActivityResultContracts.PickVisualMedia.ImageOnly
        }
        if (p.multiple) photos.launch(PickVisualMediaRequest(kind)) else onePhoto.launch(PickVisualMediaRequest(kind))
    }

    private fun shoot() {
        // Asked here, not at the start: Dhaal has the camera permission only for this and for sites.
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) { allowCamera.launch(Manifest.permission.CAMERA); return }
        val f = File(uploads(), if (film) "video.mp4" else "photo.jpg").also { shot = it }
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.files", f)
        launch { if (film) video.launch(uri) else picture.launch(uri) }
    }

    private fun taken(ok: Boolean) {
        val f = shot; shot = null
        if (f != null && (ok || f.length() > 0)) { now?.pick(activity, listOf(Uri.fromFile(f))); now = null } else { f?.delete(); drop() }
    }

    private fun launch(start: () -> Unit) {
        try { start() } catch (_: ActivityNotFoundException) { say("This phone has no app for that"); drop() }
    }

    private fun drop() { asking = null; now?.cancel(); now = null }
    private fun say(text: String) = Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()

    private fun give(uris: List<Uri>) {
        val p = now ?: return
        now = null
        if (uris.isEmpty()) { p.cancel(); return }
        val job = activity.lifecycleScope.launch {
            val copies = withContext(Dispatchers.IO) { runCatching { uris.map { copy(it) { isActive } } } }
            copies.onSuccess { p.pick(activity, it) }.onFailure { p.cancel(); if (isActive) say("That file couldn't be read") }
        }
        job.invokeOnCompletion { activity.runOnUiThread { copying = null } }
        activity.lifecycleScope.launch { delay(600); if (job.isActive) copying = job }
    }

    /** The page is told the file's own name, so the copy keeps it. */
    private fun copy(uri: Uri, go: () -> Boolean): Uri {
        val r = activity.contentResolver
        val name = r.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: uri.lastPathSegment.orEmpty()
        val out = File(uploads(), name.substringAfterLast('/').replace(Regex("[\\\\:*?\"<>|\\u0000-\\u001f]"), "_").trimStart('.').takeLast(120).ifBlank { "file" })
        try {
            (r.openInputStream(uri) ?: error("no data")).use { i -> out.outputStream().use { o ->
                val buf = ByteArray(1 shl 16)
                while (true) { check(go()); val n = i.read(buf); if (n < 0) break; o.write(buf, 0, n) }
            } }
        } catch (e: Throwable) { out.delete(); throw e }
        return Uri.fromFile(out)
    }

    /** A folder for each, so that two files of one name don't meet; emptied by [app.dhaal.pdf.PdfActivity.tidy]. */
    private fun uploads() = File(activity.cacheDir, "uploads/${System.nanoTime().toString(36)}").apply { mkdirs() }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun Sheets() {
        asking?.let { p ->
            fun then(go: () -> Unit) { asking = null; go() }
            DhaalSheet(onDismissRequest = ::drop) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp)) {
                    Text("Add from", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                    if (p.takes("image")) MenuRow(Icons.Rounded.PhotoCamera, "Take a photo") { then { film = false; shoot() } }
                    if (p.takes("video")) MenuRow(Icons.Rounded.Videocam, "Record a video") { then { film = true; shoot() } }
                    MenuRow(Icons.Rounded.Image, if (p.takes("image") && p.takes("video")) "Photos and videos" else if (p.takes("video")) "Videos" else "Photos") { then { gallery(p) } }
                    MenuRow(Icons.Rounded.Folder, "Files") { then { files(p) } }
                }
            }
        }
        copying?.let { job ->
            AlertDialog(
                onDismissRequest = {},
                text = { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(28.dp)); Spacer(Modifier.width(20.dp)); Text("Getting the file ready…") } },
                confirmButton = { TextButton(onClick = { job.cancel() }) { Text("Cancel") } },
            )
        }
    }
}
