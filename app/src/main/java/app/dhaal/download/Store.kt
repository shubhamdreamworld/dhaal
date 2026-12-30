package app.dhaal.download

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import kotlin.coroutines.resume

/**
 * A file being written into the phone's public media folders, where the gallery and the music
 * apps find it: videos in Movies/Dhaal, music in Music/Dhaal (owner, 30 Oct 2026), pictures in
 * Pictures/Dhaal, anything else in Downloads/Dhaal. Android 10 and later: through MediaStore, hidden from other apps
 * (IS_PENDING) until it is complete. Android 8–9: the folder itself (needs the storage
 * permission, asked before the download starts) and a media scan at the end.
 */
class StoreTarget private constructor(
    private val context: Context,
    private val uri: Uri?,
    private val file: File?,
    val mime: String,
) {
    fun output(): OutputStream =
        uri?.let { context.contentResolver.openOutputStream(it, "w") } ?: FileOutputStream(file!!)

    /** For MediaMuxer, which needs to seek. */
    fun descriptor(): ParcelFileDescriptor =
        uri?.let { context.contentResolver.openFileDescriptor(it, "rw") }
            ?: ParcelFileDescriptor.open(file!!, ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE)

    /** Makes the file visible to the phone; returns its address and the name Android gave it. */
    suspend fun publish(): Pair<Uri?, String> {
        val uri = uri
        if (uri != null) {
            context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            val name = runCatching {
                context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull()
            return uri to (name ?: "")
        }
        val f = file!!
        val scanned = withTimeoutOrNull(8000) {
            suspendCancellableCoroutine { c ->
                MediaScannerConnection.scanFile(context, arrayOf(f.absolutePath), arrayOf(mime)) { _, u -> if (c.isActive) c.resume(u) }
            }
        }
        return scanned to f.name
    }

    /** Throws the unfinished file away (cancelled or failed). */
    fun discard() {
        runCatching { uri?.let { context.contentResolver.delete(it, null, null) } }
        runCatching { file?.delete() }
    }

    companion object {
        const val FOLDER = "Dhaal"

        /** Where a file of [mime] goes, as the user sees it: "Movies/Dhaal", "Music/Dhaal", "Pictures/Dhaal" or "Downloads/Dhaal". */
        fun folderName(mime: String?): String = when {
            mime.orEmpty().startsWith("video/") -> "Movies/$FOLDER"
            mime.orEmpty().startsWith("audio/") -> "Music/$FOLDER"
            mime.orEmpty().startsWith("image/") -> "Pictures/$FOLDER"
            else -> "Downloads/$FOLDER"
        }

        /** The Android directory the file is filed under (Environment.DIRECTORY_*). */
        private fun directory(mime: String): String = when {
            mime.startsWith("video/") -> Environment.DIRECTORY_MOVIES
            mime.startsWith("audio/") -> Environment.DIRECTORY_MUSIC
            mime.startsWith("image/") -> Environment.DIRECTORY_PICTURES
            else -> Environment.DIRECTORY_DOWNLOADS
        }

        @RequiresApi(Build.VERSION_CODES.Q)
        private fun collection(mime: String): Uri = when {
            mime.startsWith("video/") -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            mime.startsWith("audio/") -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            mime.startsWith("image/") -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            else -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }

        /** True when Android 8–9 needs the storage permission to save into Downloads. */
        val needsPermission: Boolean get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

        fun create(context: Context, name: String, mime: String): StoreTarget {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, directory(mime) + "/" + FOLDER)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = context.contentResolver.insert(collection(mime), values)
                    ?: throw SaveException("Couldn't create the file in ${folderName(mime)}")
                return StoreTarget(context, uri, null, mime)
            }
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(directory(mime)), FOLDER)
            if (!dir.isDirectory && !dir.mkdirs()) throw SaveException("Couldn't open the ${folderName(mime)} folder (storage permission?)")
            val base = name.substringBeforeLast('.')
            val ext = name.substringAfterLast('.', "")
            var f = File(dir, name)
            var n = 1
            while (f.exists()) f = File(dir, "$base (${n++})" + if (ext.isNotEmpty()) ".$ext" else "")
            return StoreTarget(context, null, f, mime)
        }
    }
}
