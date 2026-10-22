package app.dhaal.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SearchEngine(val id: String, val name: String, val searchUrl: String, val suggestUrl: String?) {
    fun search(q: String) = searchUrl.replace("{q}", android.net.Uri.encode(q))
}

val SearchEngines = listOf(
    SearchEngine("ddg", "DuckDuckGo", "https://duckduckgo.com/?q={q}", "https://duckduckgo.com/ac/?q={q}&type=list"),
    SearchEngine("google", "Google", "https://www.google.com/search?q={q}", "https://suggestqueries.google.com/complete/search?client=firefox&q={q}"),
    SearchEngine("brave", "Brave Search", "https://search.brave.com/search?q={q}", "https://search.brave.com/api/suggest?q={q}"),
    SearchEngine("startpage", "Startpage", "https://www.startpage.com/do/search?q={q}", null),
    SearchEngine("bing", "Bing", "https://www.bing.com/search?q={q}", "https://api.bing.com/osjson.aspx?query={q}"),
    SearchEngine("ecosia", "Ecosia", "https://www.ecosia.org/search?q={q}", "https://ac.ecosia.org/autocomplete?q={q}&type=list"),
)

enum class BarPosition { Bottom, Top }
/** Future = the "Nova" look: clean dark with one accent (default). */
enum class ThemeMode(val label: String) { Future("Nova"), System("System"), Light("Light"), Dark("Dark") }

data class PrefsState(
    val onboarded: Boolean = false,
    val engineId: String = "ddg",
    val barPosition: BarPosition = BarPosition.Bottom,
    val theme: ThemeMode = ThemeMode.Future,
    val httpsOnly: Boolean = true,
    /** Off by default: suggestions send every keystroke to the search engine. */
    val suggestions: Boolean = false,
    /** Off by default: Google Safe Browsing lookups leave the device. */
    val safeBrowsing: Boolean = false,
    /** Off by default: DNS-over-HTTPS sends lookups to Cloudflare. */
    val doh: Boolean = false,
    val clearOnExit: Boolean = false,
    val showStats: Boolean = true,
    /** Warp Points (most visited sites) on the new-tab page. */
    val showTopSites: Boolean = true,
    /** Pure black backgrounds (saves power on OLED screens). */
    val amoled: Boolean = false,
) {
    val engine: SearchEngine get() = SearchEngines.firstOrNull { it.id == engineId } ?: SearchEngines[0]
}

/** App settings, shared by the whole process. */
class Prefs private constructor(private val sp: SharedPreferences) {
    private val _state = MutableStateFlow(read())
    val state: StateFlow<PrefsState> = _state.asStateFlow()
    val value get() = _state.value

    fun update(block: (PrefsState) -> PrefsState) {
        val n = block(_state.value)
        _state.value = n
        sp.edit {
            putBoolean("onboarded", n.onboarded)
            putString("engine", n.engineId)
            putString("bar", n.barPosition.name)
            putString("theme2", n.theme.name)
            putBoolean("httpsOnly", n.httpsOnly)
            putBoolean("suggestions", n.suggestions)
            putBoolean("safeBrowsing", n.safeBrowsing)
            putBoolean("doh", n.doh)
            putBoolean("clearOnExit", n.clearOnExit)
            putBoolean("showStats", n.showStats)
            putBoolean("showTopSites", n.showTopSites)
            putBoolean("amoled", n.amoled)
        }
    }

    private fun read(): PrefsState {
        val d = PrefsState()
        return PrefsState(
            onboarded = sp.getBoolean("onboarded", d.onboarded),
            engineId = sp.getString("engine", d.engineId)!!,
            barPosition = runCatching { BarPosition.valueOf(sp.getString("bar", d.barPosition.name)!!) }.getOrDefault(d.barPosition),
            theme = runCatching { ThemeMode.valueOf(sp.getString("theme2", d.theme.name)!!) }.getOrDefault(d.theme),
            httpsOnly = sp.getBoolean("httpsOnly", d.httpsOnly),
            suggestions = sp.getBoolean("suggestions", d.suggestions),
            safeBrowsing = sp.getBoolean("safeBrowsing", d.safeBrowsing),
            doh = sp.getBoolean("doh", d.doh),
            clearOnExit = sp.getBoolean("clearOnExit", d.clearOnExit),
            showStats = sp.getBoolean("showStats", d.showStats),
            showTopSites = sp.getBoolean("showTopSites", d.showTopSites),
            amoled = sp.getBoolean("amoled", d.amoled),
        )
    }

    companion object {
        @Volatile private var instance: Prefs? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: Prefs(context.applicationContext.getSharedPreferences("prefs", Context.MODE_PRIVATE)).also { instance = it }
        }
    }
}
