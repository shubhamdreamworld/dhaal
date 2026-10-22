package app.dhaal.browser

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import org.json.JSONObject

/**
 * Page zoom, like Ctrl − / Ctrl + on a laptop: a level per site (50 %–200 %), remembered for
 * ordinary tabs and kept to the page in a private tab (nothing about it is written down). The
 * core extension's zoom.js applies it before the page draws; the levels reach it through
 * [CoreLink] on every connect and on every change.
 */
object Zoom {
    /** The steps − and + move through, as on a desktop browser. */
    val steps = listOf(50, 67, 75, 80, 90, 100, 110, 125, 150, 175, 200)

    private var sp: android.content.SharedPreferences? = null
    // Compose state, so the zoom bar's percentage updates the moment a level changes.
    private val levels = androidx.compose.runtime.mutableStateMapOf<String, Int>()

    fun init(context: Context) {
        if (sp != null) return
        sp = context.getSharedPreferences("zoom", Context.MODE_PRIVATE).also { p ->
            p.all.forEach { (host, v) -> (v as? Int)?.let { levels[host] = it } }
        }
        CoreLink.onConnected { pushAll() }
    }

    fun hostOf(url: String): String = runCatching { Uri.parse(url).host }.getOrNull().orEmpty()

    /** The level this tab shows: its own if set this session (a private tab), else the site's. */
    fun levelOf(tab: Tab): Int = tab.zoom ?: levels[hostOf(tab.url)] ?: 100

    fun next(level: Int, up: Boolean): Int =
        if (up) steps.firstOrNull { it > level } ?: steps.last()
        else steps.lastOrNull { it < level } ?: steps.first()

    /** Sets [tab]'s site to [percent]; false when the extension is not connected yet. */
    fun set(tab: Tab, percent: Int): Boolean {
        val host = hostOf(tab.url)
        if (host.isEmpty()) return false
        val p = percent.coerceIn(steps.first(), steps.last())
        val msg = JSONObject().put("type", "zoom").put("host", host).put("factor", p / 100.0)
        if (tab.private) {
            tab.zoom = p
            return CoreLink.tell(msg.put("save", false).put("url", tab.url))
        }
        tab.zoom = null
        if (p == 100) levels.remove(host) else levels[host] = p
        sp?.edit { if (p == 100) remove(host) else putInt(host, p) }
        return CoreLink.tell(msg.put("save", true))
    }

    private fun pushAll() {
        val map = JSONObject()
        levels.forEach { (host, p) -> map.put(host, p / 100.0) }
        CoreLink.tell(JSONObject().put("type", "zooms").put("zooms", map))
    }

    /** Forgets every saved level (Settings → clear browsing data). */
    fun clearAll() {
        levels.clear()
        sp?.edit { clear() }
        pushAll()
    }
}
