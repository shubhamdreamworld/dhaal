package app.dhaal.browser

import android.app.Application
import android.app.DownloadManager
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.webkit.URLUtil
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.dhaal.DhaalApp
import app.dhaal.data.BookmarkEntity
import app.dhaal.data.BrowserDb
import app.dhaal.data.HistoryEntity
import app.dhaal.data.TabEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.WebResponse
import java.net.HttpURLConnection
import java.net.URL

/** UI events that need the Activity (start another app, ask Android for a permission...). */
sealed interface BrowserEvent {
    data class OpenExternal(val intent: Intent) : BrowserEvent
    data class Message(val text: String) : BrowserEvent
    data class AndroidPermissions(val permissions: Array<String>, val onResult: (Boolean) -> Unit) : BrowserEvent
}

class BrowserViewModel(app: Application) : AndroidViewModel(app) {
    private val dhaal = app as DhaalApp
    val runtime get() = dhaal.runtime
    val prefs = dhaal.prefs
    private val dao = BrowserDb.get(app).dao()

    val tabs = mutableStateListOf<Tab>()
    var selectedId by mutableLongStateOf(-1L)
        private set
    val selected: Tab? get() = tabs.firstOrNull { it.id == selectedId }

    /** Dialog, choice list, permission... waiting for the user; shown by the UI one at a time. */
    val prompts = mutableStateListOf<PendingPrompt>()
    val events = MutableSharedFlow<BrowserEvent>(extraBufferCapacity = 16)

    var findQuery by mutableStateOf<String?>(null)
    var findResult by mutableStateOf("")
    /** The screen's dynamic toolbar follows page scrolling: (tab, dy, scrollY), in CSS px. */
    var onPageScroll: ((Tab, Int, Int) -> Unit)? = null
    /** The zoom bar (menu → Zoom) is open over the page. */
    var zoomBar by mutableStateOf(false)

    val bookmarks = dao.bookmarks().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val bookmarkedUrls = bookmarks.map { l -> l.map { it.url }.toSet() }.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    val topSites = dao.topSites().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val history = dao.recentHistory().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** uBlock Origin + tracking protection. */
    val shields = Shields(app, dhaal.runtime).also { it.install() }

    /** PIN / fingerprint needed to open Dhaal (Settings → Security). */
    val lock = AppLock(app)

    /** The built-in Tor VPN (the VPN chip). */
    val vpn get() = dhaal.vpn

    private var nextId = System.currentTimeMillis()
    private var saveJob: Job? = null

    init {
        Zoom.init(app)
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) { dao.savedTabs() }
            if (tabs.isEmpty()) {
                saved.forEach { t -> addTab(t.url, private = false, select = t.selected, title = t.title, lazy = true) }
                if (tabs.isEmpty()) newTab()
                if (selected == null) select(tabs.last().id)
            }
        }
    }

    // ---- tabs --------------------------------------------------------------------------

    fun newTab(url: String = NEW_TAB, private: Boolean = false, parentId: Long? = null, select: Boolean = true): Tab =
        addTab(url, private, select, parentId = parentId)

    private fun addTab(url: String, private: Boolean, select: Boolean, title: String = "", parentId: Long? = null, lazy: Boolean = false, session: GeckoSession? = null): Tab {
        val s = session ?: GeckoSession(
            GeckoSessionSettings.Builder()
                .usePrivateMode(private)
                .useTrackingProtection(true)
                .suspendMediaWhenInactive(false) // keep audio playing when the tab is in the background
                .allowJavascript(true)
                .build(),
        )
        val tab = Tab(nextId++, s, private, url, title, parentId)
        attachDelegates(tab)
        shields.attach(tab)
        WebMedia.attach(getApplication(), tab)
        if (!s.isOpen) s.open(runtime)
        tabs.add(if (parentId != null) (tabs.indexOfFirst { it.id == parentId } + 1).coerceIn(0, tabs.size) else tabs.size, tab)
        if (lazy && !select) tab.lazyLoad = true else if (!tab.isNewTab && session == null) s.loadUri(url)
        if (select) select(tab.id)
        scheduleSave()
        return tab
    }

    fun select(id: Long) {
        val tab = tabs.firstOrNull { it.id == id } ?: return
        selectedId = id
        if (tab.lazyLoad) {
            tab.lazyLoad = false
            if (!tab.isNewTab) tab.session.loadUri(tab.url)
        }
        selectedSession().setActive(true)
        tabs.filter { it.id != id }.forEach { it.session.setActive(false) }
        findQuery = null
        scheduleSave()
    }

    private fun selectedSession() = selected!!.session

    fun closeTab(id: Long) {
        val idx = tabs.indexOfFirst { it.id == id }
        if (idx < 0) return
        val tab = tabs.removeAt(idx)
        WebMedia.closed(tab)
        tab.session.close()
        if (selectedId == id) {
            val next = tab.parentId?.let { p -> tabs.firstOrNull { it.id == p } }
                ?: tabs.filter { it.private == tab.private }.getOrNull((idx - 1).coerceAtLeast(0))
                ?: tabs.lastOrNull()
            if (next != null) select(next.id) else newTab(private = tab.private)
        }
        scheduleSave()
    }

    fun closeAll(private: Boolean) {
        tabs.filter { it.private == private }.map { it.id }.forEach { id ->
            tabs.first { it.id == id }.let { WebMedia.closed(it); it.session.close() }
            tabs.removeAll { it.id == id }
        }
        if (tabs.none { it.id == selectedId }) {
            val other = tabs.lastOrNull()
            if (other != null) select(other.id) else newTab()
        }
        scheduleSave()
    }

    /** Next/previous tab of the same kind, for swiping on the address bar. */
    fun switchBy(delta: Int) {
        val cur = selected ?: return
        val same = tabs.filter { it.private == cur.private }
        val i = same.indexOfFirst { it.id == cur.id }
        same.getOrNull(i + delta)?.let { select(it.id) }
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch(Dispatchers.IO) {
            delay(500)
            val normal = tabs.filter { !it.private }
            dao.clearTabs()
            dao.saveTabs(normal.mapIndexed { i, t -> TabEntity(t.id, t.url, t.title, i, t.id == selectedId) })
        }
    }

    // ---- navigation ---------------------------------------------------------------------

    /** Typed text: a web address, or else a search with the chosen engine. */
    fun load(input: String) {
        val text = input.trim()
        if (text.isEmpty()) return
        val url = toUrl(text) ?: prefs.value.engine.search(text)
        val tab = selected ?: newTab()
        tab.url = url
        tab.lazyLoad = false
        tab.session.loadUri(url)
    }

    private fun toUrl(text: String): String? {
        if (' ' in text) return null
        if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(text) || text.startsWith("about:")) return text
        val looksLikeHost = Regex("""^(localhost|(\d{1,3}\.){3}\d{1,3}|[\p{L}0-9-]+(\.[\p{L}0-9-]+)+)(:\d+)?([/?#].*)?$""").matches(text)
        return if (looksLikeHost) "https://$text" else null
    }

    fun back(): Boolean {
        val t = selected ?: return false
        if (t.canGoBack) { t.session.goBack(); return true }
        if (t.parentId != null) { closeTab(t.id); return true }
        if (!t.isNewTab) { t.url = NEW_TAB; t.title = ""; t.session.loadUri("about:blank"); return true }
        return false
    }

    fun forward() { selected?.session?.goForward() }
    fun reload() { selected?.session?.reload() }
    fun stop() { selected?.session?.stop() }

    fun toggleDesktop() {
        val t = selected ?: return
        t.desktopMode = !t.desktopMode
        t.session.settings.userAgentMode = if (t.desktopMode) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
        t.session.settings.viewportMode = if (t.desktopMode) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
        t.session.reload()
    }

    /** Page zoom, one step smaller or bigger (like Ctrl − / Ctrl +). */
    fun zoom(up: Boolean) {
        val t = selected ?: return
        if (!Zoom.set(t, Zoom.next(Zoom.levelOf(t), up))) events.tryEmit(BrowserEvent.Message("Zoom is not ready yet. Try again in a moment."))
    }

    fun resetZoom() { selected?.let { Zoom.set(it, 100) } }

    fun find(query: String?, forward: Boolean = true) {
        val t = selected ?: return
        findQuery = query
        if (query.isNullOrEmpty()) {
            t.session.finder.clear()
            findResult = ""
            return
        }
        t.session.finder.find(query, if (forward) 0 else GeckoSession.FINDER_FIND_BACKWARDS).accept { r ->
            findResult = if (r == null || !r.found) "0/0" else "${r.current}/${r.total}"
        }
    }

    // ---- bookmarks & history -------------------------------------------------------------

    fun toggleBookmark() {
        val t = selected ?: return
        if (t.isNewTab) return
        viewModelScope.launch(Dispatchers.IO) {
            if (t.url in bookmarkedUrls.value) dao.deleteBookmark(t.url) else dao.upsertBookmark(BookmarkEntity(t.url, t.title.ifBlank { t.displayHost }))
        }
    }

    fun deleteBookmark(url: String) = viewModelScope.launch(Dispatchers.IO) { dao.deleteBookmark(url) }
    fun deleteHistory(id: Long) = viewModelScope.launch(Dispatchers.IO) { dao.deleteHistory(id) }
    fun clearHistory(since: Long = 0) = viewModelScope.launch(Dispatchers.IO) {
        dao.clearHistorySince(since)
        // Saved zoom levels name the sites you visited: "all time" forgets them too.
        if (since == 0L) withContext(Dispatchers.Main) { Zoom.clearAll() }
    }
    /** Forget one site: it disappears from Warp Points, history and suggestions. */
    fun deleteSite(host: String) = viewModelScope.launch(Dispatchers.IO) { dao.deleteSite(host) }

    /** Address-bar suggestions: your own history and bookmarks; the engine's only if enabled. */
    suspend fun suggestions(q: String): List<Suggestion> = withContext(Dispatchers.IO) {
        if (q.isBlank()) return@withContext emptyList()
        val own = dao.searchBookmarks(q).map { Suggestion(it.title, it.url, SuggestionKind.Bookmark) } +
            dao.searchHistory(q).map { Suggestion(it.title.ifBlank { it.url }, it.url, SuggestionKind.History) }
        val remote = if (prefs.value.suggestions && selected?.private != true) fetchRemote(q) else emptyList()
        own.distinctBy { it.url }.take(6) + remote.map { Suggestion(it, null, SuggestionKind.Search) }
    }

    private fun fetchRemote(q: String): List<String> = runCatching {
        val template = prefs.value.engine.suggestUrl ?: return emptyList()
        val c = URL(template.replace("{q}", Uri.encode(q))).openConnection() as HttpURLConnection
        c.connectTimeout = 4000
        c.readTimeout = 4000
        val body = c.inputStream.bufferedReader().readText()
        c.disconnect()
        // OpenSearch format: ["query", ["s1", "s2", ...]]
        val arr = JSONArray(body).getJSONArray(1)
        List(arr.length().coerceAtMost(6)) { arr.getString(it) }
    }.getOrDefault(emptyList())

    // ---- Gecko delegates ----------------------------------------------------------------

    private fun attachDelegates(tab: Tab) {
        val s = tab.session
        s.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                tab.loading = true
                tab.lastScrollY = 0
                tab.pageStarts++
                tab.progress = 0.05f
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                tab.loading = false
                tab.progress = 1f
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) {
                tab.progress = progress / 100f
            }

            override fun onSecurityChange(session: GeckoSession, info: GeckoSession.ProgressDelegate.SecurityInformation) {
                tab.security = SecurityState(
                    secure = info.isSecure,
                    host = info.host.orEmpty(),
                    issuer = info.certificate?.issuerX500Principal?.name?.let { n -> Regex("O=([^,]+)").find(n)?.groupValues?.get(1) ?: n },
                    validUntil = info.certificate?.notAfter?.time,
                    mixedContent = info.mixedModeActive == GeckoSession.ProgressDelegate.SecurityInformation.CONTENT_LOADED ||
                        info.mixedModePassive == GeckoSession.ProgressDelegate.SecurityInformation.CONTENT_LOADED,
                )
            }
        }
        s.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(session: GeckoSession, url: String?, perms: MutableList<org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission>, hasUserGesture: Boolean) {
                if (url == null || url == "about:blank" && tab.isNewTab) return
                tab.url = url
                // The tracking-protection exception for this site arrives with the location change.
                tab.trackingPermission = perms.firstOrNull { it.permission == org.mozilla.geckoview.GeckoSession.PermissionDelegate.PERMISSION_TRACKING }
                tab.shieldsOn = tab.trackingPermission?.value != org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                scheduleSave()
            }

            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) { tab.canGoBack = canGoBack }
            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) { tab.canGoForward = canGoForward }

            // Sites stay in Dhaal. Links meant for other apps (tel:, mailto:, upi:, intent:...) only
            // open them after asking, and sites that try to push you into their app (YouTube,
            // Google sign-in, shopping apps) stay on the web version instead.
            override fun onLoadRequest(session: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny>? {
                val uri = request.uri
                val scheme = uri.substringBefore(':').lowercase()
                if (scheme in setOf("http", "https", "about", "data", "blob", "file", "moz-extension", "resource", "javascript")) return null
                val intent = runCatching {
                    if (scheme == "intent") Intent.parseUri(uri, Intent.URI_INTENT_SCHEME).apply { addCategory(Intent.CATEGORY_BROWSABLE); component = null; selector = null }
                    else Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addCategory(Intent.CATEGORY_BROWSABLE)
                }.getOrNull()
                // A web address hidden in the app link: keep browsing on the web.
                val web = intent?.getStringExtra("browser_fallback_url")?.takeIf { it.startsWith("http") }
                    ?: intent?.dataString?.takeIf { it.startsWith("http") }
                    ?: youtubeWeb(uri)
                if (web != null) {
                    session.loadUri(web)
                    return GeckoResult.fromValue(AllowOrDeny.DENY)
                }
                // Only when the user tapped something; pages can't throw you into other apps.
                if (intent != null && request.hasUserGesture) events.tryEmit(BrowserEvent.OpenExternal(intent))
                return GeckoResult.fromValue(AllowOrDeny.DENY)
            }

            // target=_blank and window.open: a new tab right after this one.
            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                val child = GeckoSession(GeckoSessionSettings.Builder().usePrivateMode(tab.private).useTrackingProtection(true).suspendMediaWhenInactive(false).build())
                addTab(uri, tab.private, select = true, parentId = tab.id, session = child)
                return GeckoResult.fromValue(child)
            }
        }
        s.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                tab.title = title.orEmpty()
                if (!tab.private && !tab.isNewTab && !title.isNullOrBlank()) {
                    viewModelScope.launch(Dispatchers.IO) { dao.setHistoryTitle(tab.url, title) }
                }
                scheduleSave()
            }

            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) { tab.fullscreen = fullScreen }


            override fun onCloseRequest(session: GeckoSession) { closeTab(tab.id) }

            override fun onCrash(session: GeckoSession) {
                events.tryEmit(BrowserEvent.Message("This page crashed. Reloading…"))
                if (!session.isOpen) session.open(runtime)
                session.loadUri(tab.url)
            }

            override fun onKill(session: GeckoSession) {
                if (!session.isOpen) session.open(runtime)
                session.loadUri(tab.url)
            }

            override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
                download(response.uri, response.headers["Content-Disposition"], response.headers["Content-Type"], tab.private)
            }

            override fun onContextMenu(session: GeckoSession, screenX: Int, screenY: Int, element: GeckoSession.ContentDelegate.ContextElement) {
                prompts.add(PendingPrompt.LinkMenu(element.linkUri, element.srcUri, element.title ?: element.altText, element.type))
            }
        }
        s.scrollDelegate = object : GeckoSession.ScrollDelegate {
            override fun onScrollChanged(session: GeckoSession, scrollX: Int, scrollY: Int) {
                val dy = scrollY - tab.lastScrollY
                tab.lastScrollY = scrollY
                if (tab.id == selectedId) onPageScroll?.invoke(tab, dy, scrollY)
            }
        }
        s.historyDelegate = object : GeckoSession.HistoryDelegate {
            override fun onVisited(session: GeckoSession, url: String, lastVisitedURL: String?, flags: Int): GeckoResult<Boolean>? {
                if (tab.private || flags and GeckoSession.HistoryDelegate.VISIT_TOP_LEVEL == 0) return GeckoResult.fromValue(false)
                if (flags and GeckoSession.HistoryDelegate.VISIT_UNRECOVERABLE_ERROR != 0) return GeckoResult.fromValue(false)
                viewModelScope.launch(Dispatchers.IO) {
                    val old = dao.historyFor(url)
                    dao.upsertHistory(HistoryEntity(old?.id ?: 0, url, old?.title ?: tab.title, System.currentTimeMillis(), (old?.visits ?: 0) + 1))
                }
                return GeckoResult.fromValue(true)
            }

            override fun getVisited(session: GeckoSession, urls: Array<out String>): GeckoResult<BooleanArray>? {
                if (tab.private) return null
                val result = GeckoResult<BooleanArray>()
                viewModelScope.launch(Dispatchers.IO) {
                    val visited = dao.visitedAmong(urls.toList()).toSet()
                    result.complete(BooleanArray(urls.size) { urls[it] in visited })
                }
                return result
            }
        }
        s.promptDelegate = Prompts(this)
        s.permissionDelegate = Permissions(this)
    }

    /** Settings that the running engine can change without a restart. */
    fun applyRuntimePrefs() {
        val p = prefs.value
        runtime.settings.setAllowInsecureConnections(if (p.httpsOnly) org.mozilla.geckoview.GeckoRuntimeSettings.HTTPS_ONLY else org.mozilla.geckoview.GeckoRuntimeSettings.ALLOW_ALL)
        runtime.settings.contentBlocking.setSafeBrowsing(
            if (p.safeBrowsing) org.mozilla.geckoview.ContentBlocking.SafeBrowsing.DEFAULT else org.mozilla.geckoview.ContentBlocking.SafeBrowsing.NONE,
        )
    }

    fun download(url: String, disposition: String?, mime: String?, private: Boolean) {
        val app = getApplication<Application>()
        runCatching {
            val name = URLUtil.guessFileName(url, disposition, mime)
            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle(name)
                .setMimeType(mime)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "Dhaal/$name")
            app.getSystemService(DownloadManager::class.java).enqueue(request)
            events.tryEmit(BrowserEvent.Message("Downloading $name"))
        }.onFailure { events.tryEmit(BrowserEvent.Message("Couldn't download this file")) }
    }

    override fun onCleared() {
        tabs.forEach { runCatching { it.session.close() } }
        super.onCleared()
    }
}

enum class SuggestionKind { History, Bookmark, Search }
data class Suggestion(val text: String, val url: String?, val kind: SuggestionKind)

/** YouTube's "open in the app" links (vnd.youtube:ID) → the same video on the web. */
private fun youtubeWeb(uri: String): String? {
    if (!uri.startsWith("vnd.youtube:", true)) return null
    val id = Regex("""(?:vnd\.youtube:(?://)?(?:www\.youtube\.com/watch\?v=)?)([\w-]{6,})""").find(uri)?.groupValues?.get(1) ?: return "https://m.youtube.com/"
    return "https://m.youtube.com/watch?v=$id"
}
