package app.dhaal.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.mozilla.geckoview.GeckoSession
import java.io.File

/**
 * What a normal tab needs to come back as it was after Dhaal was closed: its history, scroll and
 * what was typed (the engine's own record), and its picture in the tab list. Never for private tabs.
 */
class TabFiles(context: Context) {
    private val dir = File(context.filesDir, "tabs")
    private fun state(id: Long) = File(dir, "$id.state")
    private fun pic(id: Long) = File(dir, "$id.webp")

    fun saveState(t: Tab) { val s = t.sessionState ?: return; if (!t.private) write(state(t.id)) { it.write(s.toString().toByteArray()) } }
    fun savePic(t: Tab) { val b = t.thumbnail ?: return; if (!t.private) write(pic(t.id)) { @Suppress("DEPRECATION") b.compress(Bitmap.CompressFormat.WEBP, 70, it) } }
    fun state(t: Tab): GeckoSession.SessionState? = runCatching { GeckoSession.SessionState.fromString(state(t.id).readText()) }.getOrNull()
    fun pic(t: Tab): Bitmap? = if (t.private) null else runCatching { BitmapFactory.decodeFile(pic(t.id).path, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }) }.getOrNull()

    /** Whole or not at all: a half-written record would lose the tab's history. */
    private fun write(f: File, fill: (java.io.OutputStream) -> Unit) {
        runCatching {
            dir.mkdirs()
            val tmp = File(dir, f.name + ".tmp")
            tmp.outputStream().use(fill)
            if (!tmp.renameTo(f)) tmp.delete()
        }
    }

    fun keepOnly(ids: Set<Long>) { dir.listFiles()?.forEach { if (it.name.substringBefore('.').toLongOrNull() !in ids) it.delete() } }
    fun clear() { dir.deleteRecursively() }
}

/** A tab closed by hand, for Undo. */
class ClosedTab(val id: Long, val url: String, val title: String, val index: Int, val state: GeckoSession.SessionState?, val thumbnail: Bitmap?)
