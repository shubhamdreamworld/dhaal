package app.dhaal.browser

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Intent
import android.content.res.Configuration
import android.os.SystemClock
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.dhaal.BuildConfig
import app.dhaal.DhaalApp
import app.dhaal.data.BookmarkEntity
import app.dhaal.data.BrowserDb
import app.dhaal.data.HistoryEntity
import app.dhaal.data.TabEntity
import app.dhaal.download.Downloads
import app.dhaal.download.MediaKind
import app.dhaal.download.SaveMediaAsk
import app.dhaal.download.SaveRequest
import app.dhaal.download.StoreTarget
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
    /** Back to the app that opened Dhaal. */
    data object Leave : BrowserEvent
    /** A PDF the engine fetched, now in the cache: show it. */
    data class OpenPdf(val file: java.io.File, val name: String, val private: Boolean) : BrowserEvent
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

    private val files = TabFiles(app)
    /** Closed by hand, newest last; "Close all" is one entry. Undo brings the last one back. */
    val closed = mutableStateListOf<List<ClosedTab>>()

    init { Zoom.init(app) }

    private var started = false
    /** Reads the saved tabs. [fresh]: Dhaal was opened, not brought back by Android after it ended it. */
    fun start(fresh: Boolean) {
        if (started) return
        started = true
        viewModelScope.launch {
            // "Clear data when closing" also where Android ended Dhaal before it could.
            if (fresh && prefs.value.clearOnExit) dhaal.forget()
            val saved = withContext(Dispatchers.IO) { dao.tidyHistory(); dao.savedTabs().filter { it.url != "about:blank" } }
            // A link from another app can open a tab before the saved ones are read. That used to
            // skip restoring and then save over them: every open tab was lost. Now the saved tabs
            // come first, and the new tab stays selected at the end.
            val opened = tabs.toList()
            saved.forEach { t -> addTab(t.url, private = false, select = t.selected && opened.isEmpty(), title = t.title, lazy = true, id = t.id) }
            if (opened.isNotEmpty()) { tabs.removeAll(opened); tabs.addAll(opened) }
            restored = true
            if (tabs.isEmpty()) newTab()
            if (selected == null) select(tabs.last().id)
            scheduleSave()
        }
    }

    /** The picture in the tab list, also after a restart. */
    fun picture(t: Tab, b: android.graphics.Bitmap) {
        t.thumbnail = b
        if (!t.private) viewModelScope.launch(Dispatchers.IO) { files.savePic(t) }
    }
    suspend fun loadPicture(t: Tab) {
        if (t.thumbnail != null || t.private) return
        val b = withContext(Dispatchers.IO) { files.pic(t) }
        if (t.thumbnail == null && b != null) t.thumbnail = b
    }

    // ---- tabs --------------------------------------------------------------------------

    fun newTab(url: String = NEW_TAB, private: Boolean = false, parentId: Long? = null, select: Boolean = true): Tab =
        addTab(url, private, select, parentId = parentId)

    private fun newSession(private: Boolean) = GeckoSession(
        GeckoSessionSettings.Builder()
            .usePrivateMode(private)
            .useTrackingProtection(true)
            .suspendMediaWhenInactive(false) // keep audio playing when the tab is in the background
            .allowJavascript(true)
            .build(),
    )

    /** A tab with its delegates, not yet in the list. */
    private fun prepareTab(url: String, private: Boolean, title: String, parentId: Long?, session: GeckoSession, id: Long = nextId++): Tab {
        val tab = Tab(id, session, private, url, title, parentId)
        attachDelegates(tab)
        shields.attach(tab)
        WebMedia.attach(getApplication(), tab)
        return tab
    }

    private fun placeTab(tab: Tab, select: Boolean) {
        val parentId = tab.parentId
        tabs.add(if (parentId != null) (tabs.indexOfFirst { it.id == parentId } + 1).coerceIn(0, tabs.size) else tabs.size, tab)
        if (select) select(tab.id)
        scheduleSave()
        scheduleUnload()
    }

    private fun addTab(url: String, private: Boolean, select: Boolean, title: String = "", parentId: Long? = null, lazy: Boolean = false, id: Long = nextId++): Tab {
        val s = newSession(private)
        val tab = prepareTab(url, private, title, parentId, s, id)
        // A restored tab that isn't shown stays out of the engine (no content process, no RAM)
        // until it is selected ([wake], with its history).
        if (lazy) tab.lazyLoad = true else {
            s.open(runtime)
            if (!tab.isNewTab) { tab.opening = true; s.loadUri(url) }
        }
        placeTab(tab, select)
        return tab
    }

    /**
     * A page opened a new window (target=_blank, window.open). The engine requires a session
     * it hasn't been opened yet and opens it itself, and GeckoView refuses to show a session that
     * isn't open. So the tab gets its delegates now, and joins the list (and the screen) once
     * the engine has opened it. 0.2.2 opened it first, and every site that opens a popup (ad-heavy
     * sites do it on almost every tap) crashed Dhaal: "Must use an unopened GeckoSession instance".
     */
    private fun popupTab(uri: String, parent: Tab): GeckoSession {
        val child = newSession(parent.private)
        val tab = prepareTab(uri, parent.private, "", parent.id, child)
        viewModelScope.launch {
            val until = SystemClock.elapsedRealtime() + 5_000
            while (!child.isOpen && SystemClock.elapsedRealtime() < until) delay(10)
            if (child.isOpen) placeTab(tab, select = true)
            else Log.w("Dhaal", "popup for $uri was never opened by the engine")
        }
        return child
    }

    fun select(id: Long) {
        val tab = tabs.firstOrNull { it.id == id } ?: return
        val now = SystemClock.elapsedRealtime()
        selected?.lastActive = now
        selectedId = id
        tab.lastActive = now
        if (tab.lazyLoad) wake(tab) else reloadIfBlocked(tab)
        selectedSession().setActive(true)
        tabs.filter { it.id != id && it.session.isOpen }.forEach { it.session.setActive(false) }
        findQuery = null
        scheduleSave()
        scheduleUnload()
    }

    // ---- RAM: idle tabs leave the engine ------------------------------------------------
    // Owner, 23 Oct 2026: "optimise ... so it doesn't take too much CPU, RAM, ROM". A tab you
    // haven't looked at for [IDLE_UNLOAD_MS], or every tab but the one on screen when Android
    // says memory is short, gives its GeckoSession back (its content process can then exit).
    // The Tab stays in the list with its title, thumbnail and saved session state, and comes
    // back where it was when you select it. Never unloaded: the tab on screen, a tab playing
    // or holding the media controls (background play), and private tabs (closing their last
    // session would throw away their private cookies and logins).

    private var unloadJob: Job? = null

    private fun mediaBusy(t: Tab) = t.media?.playing == true || WebMedia.current === t

    private fun unloadable(t: Tab) = t.id != selectedId && !t.lazyLoad && !t.private && t.session.isOpen

    /** Takes a tab out of the engine; it reloads from its saved state when next selected. */
    private fun unload(t: Tab): Boolean {
        if (!unloadable(t) || mediaBusy(t)) return false
        t.session.close()
        t.lazyLoad = true
        t.loading = false
        t.progress = 1f
        t.media = null
        return true
    }

    /** Brings an unloaded or restored tab back into the engine, as it was. */
    /**
     * A tab whose process ended, opened again a moment later: opened at once, while the engine was
     * still putting the old one away, the page loaded but the screen stayed white.
     */
    private fun reopen(t: Tab, then: () -> Unit) {
        viewModelScope.launch {
            delay(300)
            if (t !in tabs) return@launch
            if (!t.session.isOpen) t.session.open(runtime)
            then()
            if (t.id == selectedId) t.session.setActive(true)
            t.reopened++
        }
    }

    private fun wake(t: Tab) {
        t.lazyLoad = false
        val s = t.session
        if (!s.isOpen) s.open(runtime)
        val state = t.sessionState ?: if (t.private || t.isNewTab) null else files.state(t)
        when {
            t.isNewTab -> Unit // Dhaal draws the new-tab page itself
            state != null -> { t.opening = true; s.restoreState(state) }
            else -> { t.opening = true; s.loadUri(t.url) }
        }
    }

    /** Unloads every tab that may be unloaded (memory pressure). */
    fun unloadInactiveTabs(): Int = tabs.toList().count { unload(it) }

    /** Wakes up once, when the next idle tab is due; no polling. */
    private fun scheduleUnload() {
        unloadJob?.cancel()
        val now = SystemClock.elapsedRealtime()
        val due = tabs.filter(::unloadable).minOfOrNull { if (mediaBusy(it)) now + IDLE_UNLOAD_MS else it.lastActive + IDLE_UNLOAD_MS } ?: return
        unloadJob = viewModelScope.launch {
            delay((due - now).coerceAtLeast(1_000))
            val t = SystemClock.elapsedRealtime()
            tabs.filter { unloadable(it) && t - it.lastActive >= IDLE_UNLOAD_MS }.forEach { unload(it) }
            scheduleUnload()
        }
    }

    private val memoryCallbacks = object : ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) {
            // RUNNING_LOW / RUNNING_CRITICAL while in front, BACKGROUND and worse once Dhaal is
            // in the list of apps Android may kill. (UI_HIDDEN alone is just "went to the back".)
            @Suppress("DEPRECATION")
            if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
            ) {
                val n = unloadInactiveTabs()
                android.util.Log.i("Dhaal", "memory trim $level: unloaded $n tabs")
            }
        }

        override fun onConfigurationChanged(newConfig: Configuration) {}
        @Deprecated("Deprecated in Java")
        override fun onLowMemory() { unloadInactiveTabs() }
    }

    init { app.registerComponentCallbacks(memoryCallbacks) }

    // ---- saving videos and music (owner, 29 Oct 2026) ------------------------------------

    /** "Save video / audio" is open for the selected tab (with a long-pressed video's address, if any). */
    var saveMediaAsk by mutableStateOf<SaveMediaAsk?>(null)

    init {
        // "Pages open when it's ready": while the VPN connects the kill switch fails every request,
        // so a page (or a video on it) opened then showed an error and stayed broken (found
        // 26 Nov 2026, "I tried to play a video but it's not running"). Once Tor is on, those tabs
        // load again: the one on screen now, the others when they are next selected.
        // The VPN is created (and starts connecting, writing its state) here, outside the
        // snapshotFlow: created inside its read-only snapshot it crashed Dhaal at launch.
        val v = vpn
        viewModelScope.launch {
            androidx.compose.runtime.snapshotFlow { v.status }.collect { s ->
                if (s != VpnStatus.On) return@collect
                selected?.let(::reloadIfBlocked)
            }
        }
        Downloads.init(dhaal)
    }

    /** The tab loaded while the VPN's kill switch was on, and the VPN is on now: load it again. */
    private fun reloadIfBlocked(t: Tab) {
        if (!t.loadedWhileBlocked || vpn.status != VpnStatus.On) return
        t.loadedWhileBlocked = false
        if (t.session.isOpen && !t.isNewTab) reloadTab(t)
    }

    init {
        // The core extension saw media on a page: the toolbar shows the download badge.
        CoreLink.on("media+") { m ->
            val url = m.optString("url").substringBefore('#')
            // The tab on screen first: the same page may also be open in another.
            (selected?.takeIf { it.url.substringBefore('#') == url } ?: tabs.firstOrNull { it.url.substringBefore('#') == url })?.mediaFound = m.optInt("count")
        }
        // Whether the page is an article (page.js): the toolbar's button says Read there.
        CoreLink.on("article") { m ->
            val url = m.optString("url").substringBefore('#')
            if (BuildConfig.DEBUG) android.util.Log.d("Dhaal", "article=${m.optBoolean("yes")} $url; tabs showing it: ${tabs.count { it.url.substringBefore('#') == url }}")
            // Every tab showing it: the same page open twice is the same article.
            tabs.filter { it.url.substringBefore('#') == url }.forEach { it.article = m.optBoolean("yes") }
        }
        // The full-screen video's real shape (media.js), so a tall one stays upright (owner,
        // 29 Oct 2026: "portrait video is unable to play in portrait mode, they went to landscape").
        CoreLink.on("shape") { m ->
            val url = m.optString("url").substringBefore('#')
            val w = m.optInt("w"); val h = m.optInt("h")
            if (w <= 0 || h <= 0) return@on
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                (tabs.firstOrNull { it.url.substringBefore('#') == url } ?: selected)?.let {
                    it.fullVideoWidth = w; it.fullVideoHeight = h
                }
            }
        }
    }

    /** Starts saving, after asking (once) to show its progress and, on Android 8–9, for storage. */
    fun saveMedia(r: SaveRequest) = withSavePermissions {
        Downloads.start(r)
        events.tryEmit(BrowserEvent.Message("Saving to " + when {
            r.kind == app.dhaal.download.MediaKind.Photo -> "Pictures"
            r.audioOnly -> "Music"
            else -> "Movies"
        } + "/${StoreTarget.FOLDER}"))
    }

    private fun withSavePermissions(go: () -> Unit) {
        val app = getApplication<Application>()
        fun granted(p: String) = androidx.core.content.ContextCompat.checkSelfPermission(app, p) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val hints = app.getSharedPreferences("hints", android.content.Context.MODE_PRIVATE)
        val need = buildList {
            if (android.os.Build.VERSION.SDK_INT >= 33 && !hints.getBoolean("askedNotify", false) && !granted(android.Manifest.permission.POST_NOTIFICATIONS)) {
                add(android.Manifest.permission.POST_NOTIFICATIONS)
            }
            if (StoreTarget.needsPermission && !granted(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)) add(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        if (need.isEmpty()) { go(); return }
        hints.edit().putBoolean("askedNotify", true).apply()
        events.tryEmit(BrowserEvent.AndroidPermissions(need.toTypedArray()) { _ ->
            // The notification is optional; the folder on Android 8–9 is not.
            if (StoreTarget.needsPermission && !granted(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
                events.tryEmit(BrowserEvent.Message("Dhaal needs the storage permission to save into Downloads"))
            } else go()
        })
    }

    private fun selectedSession() = selected!!.session

    /** A site's notification was tapped: the page that sent it, another tab of that site, or the site in a new one. */
    fun openNotified(page: String, site: String) {
        fun latest(of: (Tab) -> Boolean) = tabs.filter(of).maxByOrNull { if (it.id == selectedId) Long.MAX_VALUE else it.lastActive }
        val tab = latest { it.url.substringBefore('#') == page.substringBefore('#') } ?: latest { site.isNotEmpty() && (it.url == site || it.url.startsWith(site.trimEnd('/') + "/")) }
        if (tab != null) select(tab.id) else if (site.startsWith("http")) newTab(site)
    }

    /** From an icon on the phone's Home screen: the tab that has this page, or a new one. */
    fun openOnce(url: String) = viewModelScope.launch {
        while (!restored) delay(20)
        val t = tabs.lastOrNull { !it.private && (it.under ?: it.url) == url }
        if (t == null) { newTab(url); return@launch }
        t.under?.let { t.under = null; t.url = it; t.title = t.pageTitle }
        select(t.id)
    }

    fun closeTab(id: Long) {
        val idx = tabs.indexOfFirst { it.id == id }
        if (idx < 0) return
        val tab = tabs.removeAt(idx)
        WebMedia.closed(tab)
        prompts.removeAll { it.from === tab.session }
        tab.session.close()
        if (selectedId == id) {
            val next = tab.parentId?.let { p -> tabs.firstOrNull { it.id == p } }
                ?: tabs.filter { it.private == tab.private }.getOrNull((idx - 1).coerceAtLeast(0))
                ?: tabs.lastOrNull()
            if (next != null) select(next.id) else newTab(private = tab.private)
        }
        scheduleSave()
    }

    private fun remember(list: List<Tab>) {
        val gone = list.filter { !it.private && !it.isNewTab }.map { ClosedTab(it.id, it.url, it.title, tabs.indexOf(it), it.sessionState ?: files.state(it), it.thumbnail) }
        if (gone.isEmpty()) return
        closed += gone
        while (closed.size > 10) closed.removeAt(0)
    }

    /** Closed by hand: it can be brought back, unless it was private. */
    fun closeByHand(id: Long) { tabs.firstOrNull { it.id == id }?.let { remember(listOf(it)) }; closeTab(id) }

    fun undoClose() {
        for (c in closed.removeLastOrNull() ?: return) {
            val t = addTab(c.url, private = false, select = false, title = c.title, lazy = true, id = c.id)
            t.sessionState = c.state
            t.stateDirty = c.state != null
            t.thumbnail = c.thumbnail
            if (c.thumbnail != null) picture(t, c.thumbnail)
            tabs.remove(t); tabs.add(c.index.coerceIn(0, tabs.size), t)
        }
        scheduleSave()
    }

    fun closeAll(private: Boolean) {
        remember(tabs.filter { it.private == private })
        tabs.filter { it.private == private }.map { it.id }.forEach { id ->
            tabs.first { it.id == id }.let { t -> WebMedia.closed(t); prompts.removeAll { it.from === t.session }; t.session.close() }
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

    /** The saved tabs have been read; until then nothing is saved over them. */
    private var restored = false

    private fun scheduleSave() {
        if (!restored) return
        saveJob?.cancel()
        saveJob = viewModelScope.launch(Dispatchers.IO) {
            delay(500)
            val normal = withContext(Dispatchers.Main) { tabs.filter { !it.private } }
            val undo = withContext(Dispatchers.Main) { closed.flatten().map { it.id } }
            dao.replaceTabs(normal.mapIndexed { i, t -> TabEntity(t.id, t.url, t.title, i, t.id == selectedId) })
            for (t in normal) if (t.stateDirty) { t.stateDirty = false; files.saveState(t) }
            files.keepOnly((normal.map { it.id } + undo).toSet())
        }
    }

    // ---- navigation ---------------------------------------------------------------------

    /** Typed text: a web address, or else a search with the chosen engine. */
    fun load(input: String) {
        val text = input.trim()
        if (text.isEmpty()) return
        val url = Address.of(text) ?: prefs.value.engine.search(text)
        val tab = selected ?: newTab()
        tab.url = url
        tab.under = null
        tab.fromApp = false
        tab.lazyLoad = false
        tab.session.loadUri(url)
    }

    fun back(): Boolean {
        val t = selected ?: return false
        t.under?.let { t.under = null; t.url = it; t.title = t.pageTitle; return true }
        if (t.isNewTab) return false
        if (t.canGoBack) { t.session.goBack(); return true }
        // Another app sent you here: back to it, and the tab doesn't stay behind.
        if (t.fromApp) { closeTab(t.id); events.tryEmit(BrowserEvent.Leave); return true }
        if (t.parentId != null && tabs.any { it.id == t.parentId }) { closeTab(t.id); return true }
        // The first page of the tab: the start page, with nothing before it (onLocationChange).
        t.url = NEW_TAB; t.title = ""; t.page = null
        t.session.loadUri("about:blank")
        return true
    }

    /** The start page over the page you are on; Back brings the page back. */
    fun home() {
        val t = selected ?: return
        if (t.isNewTab) return
        t.under = t.url
        t.pageTitle = t.title
        t.url = NEW_TAB; t.title = ""
    }

    /** The typed address led to a file or nowhere: the bar goes back to the page that is there. */
    private fun settleAddress(t: Tab) {
        if (t !in tabs || t.isNewTab || t.failedUrl != null || t.url == t.page) return
        t.url = t.page ?: NEW_TAB
    }

    fun forward() { selected?.session?.goForward() }
    fun reload() { selected?.let(::reloadTab) }

    /** Reload, or on Dhaal's error page, try the address that failed again. */
    private fun reloadTab(t: Tab) {
        val failed = t.failedUrl
        if (failed != null) t.session.loadUri(failed) else t.session.reload()
    }
    fun stop() { selected?.let { it.session.stop(); if (it.page != null) settleAddress(it) } }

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

    /** How many of them were new. */
    suspend fun addBookmarks(list: List<BookmarkEntity>): Int = withContext(Dispatchers.IO) { dao.addBookmarks(list).count { it != -1L } }
    fun changeBookmark(old: BookmarkEntity, new: BookmarkEntity) = viewModelScope.launch(Dispatchers.IO) { dao.changeBookmark(old.url, new) }

    /** History since [since] (null = leave it), and the engine's logins and cache, which it can only clear whole. */
    fun clearData(since: Long?, logins: Boolean, cache: Boolean, openTabs: Boolean, done: () -> Unit) = viewModelScope.launch {
        if (openTabs) { closeAll(private = false); closed.clear() }
        if (since != null) { closed.clear(); clearHistory(since).join() }
        var flags = 0L
        if (logins) flags = flags or org.mozilla.geckoview.StorageController.ClearFlags.COOKIES or
            org.mozilla.geckoview.StorageController.ClearFlags.DOM_STORAGES or org.mozilla.geckoview.StorageController.ClearFlags.AUTH_SESSIONS
        if (cache) flags = flags or org.mozilla.geckoview.StorageController.ClearFlags.ALL_CACHES
        if (flags != 0L) {
            val ready = kotlinx.coroutines.CompletableDeferred<Unit>()
            runtime.storageController.clearData(flags).accept({ ready.complete(Unit) }, { ready.complete(Unit) })
            kotlinx.coroutines.withTimeoutOrNull(15_000) { ready.await() }
        }
        done()
    }

    fun deleteBookmark(url: String) = viewModelScope.launch(Dispatchers.IO) { dao.deleteBookmark(url) }
    suspend fun searchHistory(q: String) = withContext(Dispatchers.IO) { dao.searchHistory(q.replace("%", "").replace("_", ""), 300).sortedByDescending { it.visitedAt } }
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
        // With the VPN on, suggestions go through Tor like everything else, and not at all until it
        // is connected (26 Nov 2026: they used a bare connection, so with the VPN on what you typed
        // still reached the search engine from the phone's own address).
        val v = vpn
        if (v.enabled && v.status != VpnStatus.On) return emptyList()
        val url = URL(template.replace("{q}", Uri.encode(q)))
        val c = (if (v.enabled) url.openConnection(java.net.Proxy(java.net.Proxy.Type.SOCKS, java.net.InetSocketAddress("127.0.0.1", Vpn.SOCKS_PORT)))
            else url.openConnection()) as HttpURLConnection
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
                if (vpn.enabled && vpn.status != VpnStatus.On && url.startsWith("http")) tab.loadedWhileBlocked = true
                tab.loading = true
                tab.lastScrollY = 0
                tab.pageStarts++
                tab.progress = 0.05f
                tab.mediaFound = 0
                tab.article = false
                (session.promptDelegate as? Prompts)?.newPage()
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                tab.loading = false
                tab.progress = 1f
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) {
                tab.progress = progress / 100f
            }

            // Kept so the tab can be unloaded and brought back with its history and scroll.
            override fun onSessionStateChange(session: GeckoSession, sessionState: GeckoSession.SessionState) {
                tab.sessionState = sessionState
                if (!tab.private) { tab.stateDirty = true; scheduleSave() }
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
                if (url == "about:blank" && tab.isNewTab && tab.under == null) session.purgeHistory() // the start page is the beginning
                if (url == null || url == "about:blank" && (tab.isNewTab || tab.opening)) return
                tab.opening = false
                // Dhaal's error page keeps the address that failed in the bar (Reload tries it again).
                if (url.startsWith(ErrorPages.PREFIX)) { tab.failedUrl?.let { if (tab.under != null) tab.under = it else tab.url = it }; return }
                tab.failedUrl = null
                tab.page = url
                // A page moving on by itself under the start page doesn't push it away.
                if (tab.under != null) { tab.under = url; return }
                tab.url = url
                // The tracking-protection exception for this site arrives with the location change.
                tab.trackingPermission = perms.firstOrNull { it.permission == org.mozilla.geckoview.GeckoSession.PermissionDelegate.PERMISSION_TRACKING }
                tab.shieldsOn = tab.trackingPermission?.value != org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                // Google sign-in (SignInPolicy): tracking protection off for the sign-in pages only,
                // once, as Firefox's per-site exception; and a word about Tor, once per tab.
                if (SignInPolicy.relaxShields(url, allowedAlready = !tab.shieldsOn) && tab.trackingPermission != null) {
                    shields.setTrackingProtection(tab, on = false)
                }
                if (SignInPolicy.torNotice(url, vpn.enabled) && !tab.torSignInNoticeShown) {
                    tab.torSignInNoticeShown = true
                    events.tryEmit(BrowserEvent.Message(SignInPolicy.TOR_NOTICE))
                }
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
            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? =
                GeckoResult.fromValue(popupTab(uri, tab))

            // A page that didn't load: say why, with Try again (ErrorPages). GeckoView has no error
            // page of its own: it left a blank page titled about:blank.
            override fun onLoadError(session: GeckoSession, uri: String?, error: org.mozilla.geckoview.WebRequestError): GeckoResult<String>? {
                val connecting = vpn.enabled && vpn.status != VpnStatus.On
                val kind = ErrorPages.kind(error.category, error.code, connecting)
                Log.w("Dhaal", "load failed: ${uri?.substringBefore('?')} category=${error.category} code=${error.code} -> $kind")
                if (uri != null && uri.startsWith("http")) { tab.failedUrl = uri; if (tab.under != null) tab.under = uri else tab.url = uri }
                if (kind == "vpn") tab.loadedWhileBlocked = true
                return GeckoResult.fromValue(ErrorPages.uri(uri, kind, error.code))
            }
        }
        s.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                if (tab.under != null) { tab.pageTitle = title.orEmpty(); return }
                tab.title = if (tab.isNewTab) "" else title.orEmpty()
                if (!tab.private && !tab.isNewTab && !title.isNullOrBlank()) {
                    viewModelScope.launch(Dispatchers.IO) { dao.setHistoryTitle(tab.url, title) }
                }
                scheduleSave()
            }

            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
                if (!fullScreen) { tab.fullVideoWidth = 0; tab.fullVideoHeight = 0 }
                tab.fullscreen = fullScreen
            }


            override fun onCloseRequest(session: GeckoSession) { closeTab(tab.id) }

            // A tapped notification brings its tab to the front (window.focus() alone can't do this).
            override fun onFocusRequest(session: GeckoSession) { select(tab.id) }

            // A script that keeps the page from answering: wait for it, or stop it.
            override fun onSlowScript(session: GeckoSession, script: String): GeckoResult<org.mozilla.geckoview.SlowScriptResponse> {
                val answer = GeckoResult<org.mozilla.geckoview.SlowScriptResponse>()
                if (tab.id != selectedId || prompts.any { it is PendingPrompt.Slow && it.from === session }) answer.complete(org.mozilla.geckoview.SlowScriptResponse.CONTINUE)
                else prompts.add(PendingPrompt.Slow(tab.displayHost) { stop ->
                    answer.complete(if (stop) org.mozilla.geckoview.SlowScriptResponse.STOP else org.mozilla.geckoview.SlowScriptResponse.CONTINUE)
                }.also { it.from = session })
                return answer
            }

            override fun onCrash(session: GeckoSession) {
                if (tab.id != selectedId) { session.close(); tab.lazyLoad = true; return }
                if (tab.isNewTab) { reopen(tab) {}; return }
                // A page that crashes again and again would reload for ever.
                val now = SystemClock.elapsedRealtime()
                val again = tab.lastCrash > 0 && now - tab.lastCrash < 60_000
                tab.lastCrash = now
                if (again) { tab.failedUrl = tab.url; reopen(tab) { session.loadUri(ErrorPages.uri(tab.url, "crash", 0)) }; return }
                events.tryEmit(BrowserEvent.Message("This page crashed. Reloading…"))
                reopen(tab) { session.loadUri(tab.url) }
            }

            // Android ended the page's process to free memory: the tab on screen comes back now,
            // the others when they are next selected (reloading them all at once would just use
            // the memory up again).
            override fun onKill(session: GeckoSession) {
                if (tab.id != selectedId) { if (session.isOpen) session.close(); tab.lazyLoad = true; return }
                reopen(tab) { wake(tab) }
            }

            override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
                fun h(name: String) = response.headers.entries.firstOrNull { it.key.equals(name, true) }?.value
                val body = response.body
                // A PDF to look at (not one the site says to download) opens in Dhaal's PDF screen,
                // from the bytes the engine already has: with the page's login, through Tor when it is on.
                val pdf = h("Content-Type").orEmpty().startsWith("application/pdf", true) ||
                    h("Content-Type").orEmpty().startsWith("application/octet-stream", true) && response.uri.substringBefore('?').endsWith(".pdf", true)
                if (pdf && body != null && !h("Content-Disposition").orEmpty().trimStart().startsWith("attachment", true)) {
                    val size = h("Content-Length")?.toLongOrNull()?.takeIf { h("Content-Encoding").orEmpty().let { it.isEmpty() || it == "identity" } }
                    openPdf(tab, body, response.uri, Downloads.nameOf(response.uri, h("Content-Disposition"), "application/pdf"), size)
                    return
                }
                if (body == null) { events.tryEmit(BrowserEvent.Message("The site sent an empty file")); return }
                val name = Downloads.nameOf(response.uri, h("Content-Disposition"), h("Content-Type"))
                // The page the link was on; a window opened only for the file has none of its own.
                val page = (if (tab.url.startsWith("http") && tab.url != response.uri) tab else tabs.firstOrNull { it.id == tab.parentId })?.url
                save(
                    app.dhaal.download.NetResponse(response.statusCode, response.headers, body, response.uri),
                    // What a page made itself has a long address of its own that leads nowhere later.
                    SaveRequest(MediaKind.File, if (response.uri.startsWith("http")) response.uri else response.uri.substringBefore(':') + ":", false, name.substringBeforeLast('.'), page, tab.private, h("Content-Type"), fileName = name),
                    tab.session,
                )
                closeIfEmpty(tab, response.uri)
                settleAddress(tab)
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
                if (tab.private || !url.startsWith("http") || flags and GeckoSession.HistoryDelegate.VISIT_TOP_LEVEL == 0) return GeckoResult.fromValue(false)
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
        s.promptDelegate = Prompts({ prompts.add(it) }, { prompts.remove(it) })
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

    // ---- storage: the engine's cache (Settings → Storage) ----------------------------------

    /** Where Gecko keeps cached pages, images and media: Android's cache folder for the app. */
    private fun cacheDirs(): List<java.io.File> {
        val app = getApplication<Application>()
        return listOf(app.cacheDir, java.io.File(PrivacyLockdown.profileDir(app), "cache2"))
    }

    /** Size of the engine's cache in MB. */
    suspend fun cacheSizeMb(): Long = withContext(Dispatchers.IO) {
        cacheDirs().sumOf { d -> d.walkTopDown().filter { it.isFile }.sumOf { it.length() } } / 1_048_576
    }

    /** Clears cached pages and images (not cookies, logins, history or site settings). */
    suspend fun clearCache() {
        val done = kotlinx.coroutines.CompletableDeferred<Unit>()
        runtime.storageController
            .clearData(org.mozilla.geckoview.StorageController.ClearFlags.NETWORK_CACHE or org.mozilla.geckoview.StorageController.ClearFlags.IMAGE_CACHE)
            .accept({ done.complete(Unit) }, { done.complete(Unit) })
        done.await()
    }

    /** The page as it would be printed, in Dhaal's PDF screen: to keep, sign, mark or share. */
    fun pageAsPdf() {
        val t = selected ?: return
        if (t.isNewTab) return
        val name = app.dhaal.download.FileNames.safe(t.title.ifBlank { t.displayHost }).take(80).trim() + ".pdf"
        events.tryEmit(BrowserEvent.Message("Making the PDF…"))
        val f = java.io.File(getApplication<Application>().cacheDir, "pdf/${if (t.private) "private-" else ""}web-${System.nanoTime()}.pdf")
        fun failed() { events.tryEmit(BrowserEvent.Message("This page can't be made into a PDF")) }
        t.session.saveAsPdf().accept({ body ->
            if (body == null) failed() else viewModelScope.launch(Dispatchers.IO) {
                f.parentFile?.mkdirs()
                val ok = runCatching { body.use { i -> f.outputStream().use { i.copyTo(it) } } }.isSuccess && f.length() > 0
                if (ok) events.tryEmit(BrowserEvent.OpenPdf(f, name, t.private)) else { f.delete(); failed() }
            }
        }, { failed() })
    }

    /** [size]: how long the site said the file is, when it said; a shorter one would open with pages missing. */
    private fun openPdf(tab: Tab, body: java.io.InputStream, address: String, name: String, size: Long?) {
        events.tryEmit(BrowserEvent.Message("Opening the PDF…"))
        viewModelScope.launch(Dispatchers.IO) {
            val f = java.io.File(getApplication<Application>().cacheDir, "pdf/${if (tab.private) "private-" else ""}web-${System.nanoTime()}.pdf").apply { parentFile?.mkdirs() }
            val ok = runCatching { body.use { i -> f.outputStream().use { i.copyTo(it) } } }.isSuccess && (size == null || size == f.length())
            if (ok) {
                events.tryEmit(BrowserEvent.OpenPdf(f, name, tab.private))
                withContext(Dispatchers.Main) { closeIfEmpty(tab, address); settleAddress(tab) }
            }
            else {
                f.delete()
                withContext(Dispatchers.Main) {
                    // A tab that is showing something else keeps it; an empty one says what happened.
                    if (!tab.canGoBack && tab in tabs && (tab.url == "about:blank" || tab.url == address)) {
                        tab.failedUrl = address
                        tab.session.loadUri(ErrorPages.uri(address, "cut", 0))
                    } else events.tryEmit(BrowserEvent.Message("The connection broke before the PDF arrived. Try again."))
                }
            }
        }
    }

    /** A file on its way in, into Downloads; one that installs an app is asked about first. */
    private fun save(first: app.dhaal.download.NetResponse, r: SaveRequest, from: GeckoSession?) {
        val name = r.fileName.orEmpty()
        val go = {
            withSavePermissions {
                Downloads.startResponse(first, r)
                events.tryEmit(BrowserEvent.Message("Downloading $name"))
            }
        }
        if (!app.dhaal.download.FileNames.installsApp(name, r.mime)) { go(); return }
        val host = Uri.parse(r.referer ?: r.url).host.orEmpty().removePrefix("www.")
        prompts.add(PendingPrompt.SaveApp(name, host, go) { first.close() }.also { it.from = if (from === selected?.session) from else null })
    }

    /** "Download link" and pictures written into the page itself (data:). */
    fun download(url: String) {
        val private = selected?.private == true
        if (url.startsWith("data:", true)) {
            val head = url.substring(5).substringBefore(',')
            val bytes = runCatching {
                val rest = url.substringAfter(',')
                if (head.endsWith(";base64", true)) android.util.Base64.decode(Uri.decode(rest), android.util.Base64.DEFAULT) else Uri.decode(rest).toByteArray()
            }.getOrNull() ?: return
            val mime = head.substringBefore(';').ifEmpty { "text/plain" }
            save(
                app.dhaal.download.NetResponse(200, mapOf("Content-Type" to mime, "Content-Length" to "${bytes.size}"), bytes.inputStream(), "data:"),
                SaveRequest(MediaKind.File, "data:", false, "", null, private, mime, fileName = Downloads.nameOf("data:", null, mime)), null,
            )
            return
        }
        if (!url.startsWith("http", true)) { events.tryEmit(BrowserEvent.Message("This can't be saved from here. Use the page's own download button.")); return }
        val name = Downloads.nameOf(url, null, null)
        val go = {
            withSavePermissions {
                Downloads.start(SaveRequest(MediaKind.File, url, false, name.substringBeforeLast('.'), selected?.url, private, null, fileName = name))
                events.tryEmit(BrowserEvent.Message("Downloading $name"))
            }
        }
        if (app.dhaal.download.FileNames.installsApp(name, null)) prompts.add(PendingPrompt.SaveApp(name, Uri.parse(url).host.orEmpty().removePrefix("www."), go) {}) else go()
    }

    /** A tab opened only for a file never showed a page: it would stay behind, empty. */
    private fun closeIfEmpty(tab: Tab, address: String) {
        if (!tab.canGoBack && (tab.url == "about:blank" || tab.url == address) && tabs.size > 1) closeTab(tab.id)
    }

    override fun onCleared() {
        getApplication<Application>().unregisterComponentCallbacks(memoryCallbacks)
        tabs.forEach { runCatching { it.session.close() } }
        super.onCleared()
    }
}

/** A background tab not selected for this long leaves the engine (see [BrowserViewModel.unloadInactiveTabs]). */
const val IDLE_UNLOAD_MS = 10 * 60_000L

enum class SuggestionKind { History, Bookmark, Search }
data class Suggestion(val text: String, val url: String?, val kind: SuggestionKind)

/** YouTube's "open in the app" links (vnd.youtube:ID) → the same video on the web. */
private fun youtubeWeb(uri: String): String? {
    if (!uri.startsWith("vnd.youtube:", true)) return null
    val id = Regex("""(?:vnd\.youtube:(?://)?(?:www\.youtube\.com/watch\?v=)?)([\w-]{6,})""").find(uri)?.groupValues?.get(1) ?: return "https://m.youtube.com/"
    return "https://m.youtube.com/watch?v=$id"
}
