package app.dhaal.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.dhaal.browser.SmartAction
import app.dhaal.browser.BrowserViewModel
import app.dhaal.browser.PendingPrompt
import app.dhaal.data.BarPosition
import org.mozilla.geckoview.GeckoView

enum class Overlay { None, Search, Tabs, History, Bookmarks, Settings, Downloads }

/**
 * The browser: one GeckoView that shows the selected tab's session, the toolbar (bottom by
 * default), and full-screen overlays for search, tabs and pages.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BrowserScreen(
    vm: BrowserViewModel,
    onPickFiles: (PendingPrompt.File) -> Unit,
    onShare: (String) -> Unit,
    onDownloads: () -> Unit,
    onExit: () -> Unit,
    onPip: () -> Unit = {},
    inPip: Boolean = false,
    /** More "/" actions for the command bar (a hook for other features, e.g. the reader). */
    extraCommands: List<ExtraCommand> = emptyList(),
    /** "Continue reading" on the new-tab page (a hook, e.g. for the reader); null = from history. */
    continueReading: ContinueReading? = null,
) {
    val prefs by vm.prefs.state.collectAsState()
    val tab = vm.selected
    var overlay by remember { mutableStateOf(if (prefs.onboarded) Overlay.None else Overlay.None) }
    var menu by remember { mutableStateOf(false) }
    var tools by remember { mutableStateOf(false) }
    var siteInfo by remember { mutableStateOf(false) }
    var shieldsSheet by remember { mutableStateOf(false) }
    var vpnSheet by remember { mutableStateOf(false) }
    var aiSheet by remember { mutableStateOf(false) }
    var aiTask by remember { mutableStateOf<app.dhaal.ai.AiTask?>(null) }
    var aiQuestion by remember { mutableStateOf<String?>(null) }
    var aiBackdrop by remember { mutableStateOf<Bitmap?>(null) }
    var clearAsk by remember { mutableStateOf(false) }
    var geckoView by remember { mutableStateOf<GeckoView?>(null) }
    val topSites by vm.topSites.collectAsState()
    val recentHistory by vm.history.collectAsState()
    val bookmarked by vm.bookmarkedUrls.collectAsState()
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // The book you are reading, for the new-tab page's "Continue reading" card.
    val readingBooks by remember { app.dhaal.reader.ReaderDb.get(context).dao().reading(1) }
        .collectAsState(initial = emptyList())
    val readingBook = readingBooks.firstOrNull()
    val appChromeDensity = LocalDensity.current.density
    val appChrome = remember { AppModeChrome(appChromeDensity) }

    if (!prefs.onboarded) {
        Onboarding(vm) { vm.prefs.update { it.copy(onboarded = true) } }
        return
    }
    if (tab == null) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {}
        return
    }

    fun captureThumbnail() {
        val view = geckoView ?: return
        if (tab.isNewTab) return
        runCatching {
            view.capturePixels().accept { bmp ->
                if (bmp != null) { tab.thumbnail = thumbnailOf(bmp); bmp.recycle() }
            }
        }
    }

    /** Opens Dhaal AI over the page, with a small snapshot of the page to blur behind it. */
    fun openAi(task: app.dhaal.ai.AiTask? = null, question: String? = null) {
        aiTask = task
        aiQuestion = question
        aiBackdrop = null
        aiSheet = true
        val view = geckoView ?: return
        if (tab.isNewTab || android.os.Build.VERSION.SDK_INT < 31) return
        runCatching {
            view.capturePixels().accept { bmp ->
                if (bmp != null) {
                    tab.thumbnail = thumbnailOf(bmp)
                    aiBackdrop = Bitmap.createScaledBitmap(bmp, bmp.width / 4, bmp.height / 4, true)
                    bmp.recycle() // the full-screen capture (~10 MB) isn't kept
                }
            }
        }
    }

    /** "/" actions from the command bar. */
    fun runCommand(c: Command) {
        when (c) {
            Command.Ai -> openAi()
            Command.Summarize -> openAi(task = app.dhaal.ai.AiTask.Summary)
            Command.NewTab -> vm.newTab()
            Command.NewPrivate -> vm.newTab(private = true)
            Command.Find -> vm.find("")
            Command.Zoom -> { vm.find(null); vm.zoomBar = true }
            Command.Tabs -> { captureThumbnail(); overlay = Overlay.Tabs }
            Command.Bookmark -> vm.toggleBookmark()
            Command.Bookmarks -> overlay = Overlay.Bookmarks
            Command.History -> overlay = Overlay.History
            Command.Downloads -> overlay = Overlay.Downloads
            Command.Share -> onShare(tab.url)
            Command.Desktop -> vm.toggleDesktop()
            Command.UseAsApp -> { tab.appMode = true; appChrome.reveal(withHint = true) }
            Command.Settings -> overlay = Overlay.Settings
            Command.ClearData -> clearAsk = true
        }
    }

    BackHandler {
        when {
            tab.fullscreen -> tab.session.exitFullScreen()
            // App mode: Back goes back in the site and brings up the controls; at the start of
            // the site's history it only shows them, and a second Back leaves app mode.
            tab.appMode -> when {
                tab.canGoBack -> { tab.session.goBack(); appChrome.reveal() }
                !appChrome.visible -> appChrome.reveal()
                else -> { appChrome.dismiss(); tab.appMode = false }
            }
            vm.findQuery != null -> vm.find(null)
            vm.zoomBar -> vm.zoomBar = false
            overlay != Overlay.None -> overlay = Overlay.None
            !vm.back() -> onExit()
        }
    }

    // ---- the dynamic toolbar (follows the finger; the page never relayouts) ----------------
    val imeOpen = WindowInsets.isImeVisible
    val bottomBar = prefs.barPosition == BarPosition.Bottom
    /** Fullscreen video and app mode: no browser bars at all. */
    val noChrome = tab.fullscreen || tab.appMode
    /** The keyboard is up for a page's text field: the toolbar steps out of the way. */
    val keyboardHides = imeOpen && !tab.isNewTab
    val density = LocalDensity.current
    val bar = remember(density) { DynamicBar(scope, density.density) }
    var extraPx by remember { mutableIntStateOf(0) } // Find/Zoom bars above the toolbar
    bar.pinned = tab.isNewTab || vm.findQuery != null || vm.zoomBar
    LaunchedEffect(tab.id, tab.pageStarts) { bar.show() }
    DisposableEffect(vm, bar) {
        vm.onPageScroll = { _, dy, y -> bar.onScroll(dy, y) }
        onDispose { vm.onPageScroll = null }
    }
    // Tell Gecko how tall the bar is and how much of it covers the page (every frame).
    LaunchedEffect(geckoView, noChrome, bottomBar, keyboardHides) {
        val gv = geckoView ?: return@LaunchedEffect
        snapshotFlow {
            val max = if (noChrome) 0 else bar.maxPx
            val shown = if (noChrome || keyboardHides) 0f else max - bar.offset
            Triple(max, shown, if (noChrome) 0 else extraPx)
        }.collect { (max, shown, extra) ->
            gv.setDynamicToolbarMaxHeight(max)
            // 0 = bar fully shown … −max = fully hidden; snap the last couple of pixels.
            var clip = (shown - max).toInt()
            if (clip + max in 0..2) clip = -max
            gv.setVerticalClipping(clip + extra)
            gv.translationY = if (!bottomBar && !noChrome) shown else 0f
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Box(
            Modifier.fillMaxSize().then(
                when {
                    // Full screen hides the bars (no padding then); a bar that stays on screen
                    // anyway keeps the page's own buttons out from under it.
                    // systemBars, not tappableElement: on the Lenovo tablet (30 Oct 2026) the
                    // tappable insets stayed after the bars were hidden and left a dark band
                    // above and below every full-screen video; hidden bars are 0 here.
                    noChrome -> Modifier.windowInsetsPadding(
                        WindowInsets.systemBars.union(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
                    )
                    // Bottom bar: the page runs under the gesture handle once the bar slides away;
                    // only 3-button navigation keeps its own strip — below the page, or beside it
                    // when the phone is turned, where it sat over the page's right edge and the
                    // video's full-screen button couldn't be touched (owner, 29 Oct 2026: "its
                    // navigation bar stops the right side down side full screen button from
                    // being touched"). The camera cut-out's side is kept clear too.
                    bottomBar -> Modifier.statusBarsPadding().windowInsetsPadding(
                        WindowInsets.tappableElement.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                            .union(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
                    )
                    else -> Modifier.statusBarsPadding().navigationBarsPadding().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                },
            ).clipToBounds(),
        ) {
            AndroidView(
                factory = { ctx ->
                    DhaalGeckoView(ctx).also { v ->
                        geckoView = v
                        v.onAnyTouch = { ev ->
                            bar.onTouch(ev)
                            if (vm.selected?.appMode == true) appChrome.onTouch(ev, v.height)
                        }
                    }
                },
                update = { view ->
                    if (view.session != tab.session) {
                        view.releaseSession()
                        view.setSession(tab.session)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            // While the VPN connects every request waits (kill switch), so a tap on a link seemed
            // to do nothing for 5-10 s (owner, 26 Oct 2026: "there should be some effect so we
            // know it's working"). Say so over the page, with the progress, until it is ready.
            if (vm.vpn.status == app.dhaal.browser.VpnStatus.Connecting && !tab.isNewTab) {
                androidx.compose.material3.Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                    shadowElevation = 6.dp,
                    modifier = Modifier.align(Alignment.TopCenter).padding(12.dp).clickable { vpnSheet = true },
                ) {
                    androidx.compose.foundation.layout.Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        androidx.compose.material3.Text(
                            "Private VPN is connecting · pages open when it's ready",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        androidx.compose.material3.Text(
                            vm.vpn.message.ifBlank { "Connecting…" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { (vm.vpn.progress / 100f).coerceIn(0.02f, 1f) },
                            modifier = Modifier.padding(top = 6.dp).fillMaxWidth(),
                        )
                    }
                }
            }
            if (tab.isNewTab) {
                val barDp = with(density) { bar.maxPx.toDp() }
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                Box(Modifier.fillMaxSize().padding(bottom = if (bottomBar) barDp else 0.dp, top = if (bottomBar) 0.dp else barDp)) {
                    NewTabPage(
                        private = tab.private,
                        topSites = if (prefs.showTopSites) topSites else emptyList(),
                        onRemoveSite = { host -> vm.deleteSite(host) },
                        onClearSites = { vm.clearHistory() },
                        onAi = { openAi() },
                        onSearch = { overlay = Overlay.Search },
                        onOpen = { if (!it.startsWith(app.dhaal.reader.ReaderEntry.BOOK_SCHEME) || !app.dhaal.reader.ReaderEntry.openBookUrl(context, it)) vm.load(it) },
                        blocked = if (prefs.showStats) vm.shields.totalBlocked else 0,
                        vpn = vm.vpn,
                        onVpn = { vpnSheet = true },
                        onDownloads = { overlay = Overlay.Downloads },
                        onPrivate = { vm.newTab(private = true) },
                        onLibrary = { app.dhaal.reader.ReaderEntry.openLibrary(context) },
                        // The book you are reading comes first, then the last unfinished web page.
                        continueReading = if (tab.private) null else continueReading ?: readingBook?.let { b ->
                            ContinueReading(b.title, app.dhaal.reader.ReaderEntry.BOOK_SCHEME + b.id, "Continue your book · " + (b.fraction * 100).toInt() + "% read", b.fraction.toFloat())
                        } ?: recentHistory.firstOrNull { h ->
                            // The last page you left without finishing: not open in a tab, not a search.
                            h.title.isNotBlank() && vm.tabs.none { it.url == h.url } && !h.url.contains("/search?") && !h.url.contains("?q=")
                        }?.let { ContinueReading(it.title, it.url, "Pick up where you left off · " + hostOf(it.url)) },
                    )
                }
                }
            }
            // Dhaal's gesture controls over a fullscreen video (not in the small PiP window).
            if (tab.appMode && !tab.fullscreen && !inPip) AppModePill(
                appChrome, tab.canGoBack,
                onBack = { tab.session.goBack() },
                onExit = { appChrome.dismiss(); tab.appMode = false },
                onMenu = { menu = true },
                // Full screen for a screen share (owner, 26 Oct 2026: eShare): turn the page to
                // landscape and back; leaving full screen gives the phone its own rotation again.
                onRotate = {
                    (context as? android.app.Activity)?.let { a ->
                        a.requestedOrientation =
                            if (a.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE)
                                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                            else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    }
                },
            )
            // A wide video that goes full screen turns the phone to landscape by itself (as the
            // YouTube app does; 26 Oct 2026, for eShare); a tall one stays upright. Out of full
            // screen and out of app mode, the phone rotates as it was set to.
            // The shape comes from the page (media.js) or Gecko, often a moment after full screen
            // starts: until then nothing turns, and a tall video is never put sideways (owner,
            // 29 Oct 2026: "portrait video is unable to play in portrait mode, they went to
            // landscape"). Only a shape that never comes falls back to landscape, after a wait.
            val shapeW = tab.fullVideoWidth.toLong().takeIf { it > 0 } ?: tab.media?.videoWidth ?: 0L
            val shapeH = tab.fullVideoHeight.toLong().takeIf { it > 0 } ?: tab.media?.videoHeight ?: 0L
            androidx.compose.runtime.LaunchedEffect(tab.appMode, tab.fullscreen, shapeW, shapeH) {
                val a = context as? android.app.Activity ?: return@LaunchedEffect
                val landscape = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                when {
                    tab.fullscreen && shapeW > 0 && shapeH > 0 ->
                        if (shapeW >= shapeH) a.requestedOrientation = landscape
                        // Tall: upright, also when it was turned for a wide one shown before it.
                        else if (a.requestedOrientation == landscape) a.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    tab.fullscreen -> {
                        kotlinx.coroutines.delay(1500)
                        a.requestedOrientation = landscape
                    }
                    !tab.appMode -> a.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }
            if (tab.fullscreen && tab.media != null && !inPip) {
                VideoOverlay(
                    tab, onPip = onPip, onMessage = { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show() },
                    onSave = { vm.saveMediaAsk = app.dhaal.download.SaveMediaAsk() },
                )
            }

            if (!noChrome) {
                val toolbar: @Composable () -> Unit = {
                    Box(Modifier.onSizeChanged { if (it.height > 0) bar.maxPx = it.height }) {
                        Toolbar(
                            tab = tab,
                            tabCount = vm.tabs.count { it.private == tab.private },
                            onAddress = { if (tab.isNewTab) overlay = Overlay.Search else tools = true },
                            onBack = { if (!vm.back()) onExit() },
                            onTabs = { captureThumbnail(); overlay = Overlay.Tabs },
                            onSmart = { action ->
                                when (action) {
                                    SmartAction.Tools -> menu = true
                                    SmartAction.Save -> vm.saveMediaAsk = app.dhaal.download.SaveMediaAsk()
                                    SmartAction.Read -> app.dhaal.reader.ReaderEntry.readerView(context, scope, tab.url, tab.title, tab.private)
                                    SmartAction.Ask -> openAi()
                                }
                            },
                            onSwipeTab = { captureThumbnail(); vm.switchBy(it) },
                            // Off is the usual state and says nothing; on, connecting or failed must be seen.
                            status = { if (vm.vpn.status != app.dhaal.browser.VpnStatus.Off) VpnButton(vm.vpn) { vpnSheet = true } },
                            bottom = bottomBar,
                            onPasteAndGo = { vm.load(it) },
                            onShare = { onShare(tab.url) },
                            onNewPrivate = { vm.newTab(private = true) },
                        )
                    }
                }
                // Find / Zoom and the bottom toolbar slide together over the bottom of the page.
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .graphicsLayer { translationY = if (bottomBar && !keyboardHides) bar.offset else 0f },
                ) {
                    Column(Modifier.onSizeChanged { extraPx = it.height }) {
                        FindBar(vm)
                        ZoomBar(vm)
                    }
                    if (bottomBar && !keyboardHides) toolbar()
                }
                if (!bottomBar && !keyboardHides) {
                    Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().graphicsLayer { translationY = -bar.offset }) { toolbar() }
                }
            }
        }
    }

    when (overlay) {
        Overlay.Search -> CommandBar(
            vm, if (tab.isNewTab) "" else tab.url, tab,
            onAskAi = { q -> openAi(question = q) },
            onCommand = { c -> runCommand(c) },
            extraCommands = extraCommands,
        ) { overlay = Overlay.None }
        Overlay.Tabs -> TabsGrid(vm, onTidy = { overlay = Overlay.None; openAi(task = app.dhaal.ai.AiTask.TidyTabs) }) { overlay = Overlay.None }
        Overlay.History -> HistoryPage(vm, onOpen = { vm.load(it); overlay = Overlay.None }) { overlay = Overlay.None }
        Overlay.Bookmarks -> BookmarksPage(vm, onOpen = { vm.load(it); overlay = Overlay.None }) { overlay = Overlay.None }
        Overlay.Settings -> SettingsPage(vm) { overlay = Overlay.None }
        // Dhaal's own list (media, and files saved through the VPN); the folder icon opens the phone's.
        Overlay.Downloads -> DownloadsPage(onPhoneDownloads = onDownloads) { overlay = Overlay.None }
        Overlay.None -> Unit
    }

    if (tools) ToolsSheet(
        tab, bookmarked = tab.url in bookmarked, vpn = vm.vpn.status,
        onShields = { on -> vm.shields.setTrackingProtection(tab, on); tab.shieldsOn = on },
        onShieldsDetails = { tools = false; shieldsSheet = true },
        onSiteInfo = { tools = false; siteInfo = true },
        onSearch = { tools = false; overlay = Overlay.Search },
        onHome = { tools = false; tab.url = app.dhaal.browser.NEW_TAB; tab.title = "" },
        onReloadOrStop = { tools = false; if (tab.loading) vm.stop() else vm.reload() },
        onTool = { tool ->
            tools = false
            when (tool) {
                Tool.Ask -> openAi()
                Tool.Share -> onShare(tab.url)
                Tool.Bookmark -> vm.toggleBookmark()
                Tool.Find -> vm.find("")
                Tool.Private -> vm.newTab(private = true)
                Tool.Vpn -> vpnSheet = true
                Tool.Downloads -> overlay = Overlay.Downloads
                Tool.All -> menu = true
            }
        },
        onDismiss = { tools = false },
    )
    if (menu) MenuSheet(tab, tab.url in bookmarked, onDismiss = { menu = false }) { action ->
        menu = false
        when (action) {
            MenuAction.Forward -> vm.forward()
            MenuAction.NewTab -> vm.newTab()
            MenuAction.NewPrivate -> vm.newTab(private = true)
            MenuAction.Bookmarks -> overlay = Overlay.Bookmarks
            MenuAction.History -> overlay = Overlay.History
            MenuAction.Downloads -> overlay = Overlay.Downloads
            MenuAction.SaveMedia -> vm.saveMediaAsk = app.dhaal.download.SaveMediaAsk()
            MenuAction.Find -> vm.find("")
            MenuAction.Zoom -> { vm.find(null); vm.zoomBar = true }
            MenuAction.Desktop -> vm.toggleDesktop()
            MenuAction.Bookmark -> vm.toggleBookmark()
            MenuAction.Share -> onShare(tab.url)
            MenuAction.UseAsApp -> { tab.appMode = true; appChrome.reveal(withHint = true) }
            MenuAction.SiteInfo -> siteInfo = true
            MenuAction.Settings -> overlay = Overlay.Settings
            // Reader (app.dhaal.reader)
            MenuAction.ReaderView -> app.dhaal.reader.ReaderEntry.readerView(context, scope, tab.url, tab.title, tab.private)
            MenuAction.Library -> app.dhaal.reader.ReaderEntry.openLibrary(context)
            MenuAction.Pdf -> app.dhaal.pdf.PdfActivity.open(context)
        }
    }
    if (clearAsk) androidx.compose.material3.AlertDialog(
        onDismissRequest = { clearAsk = false },
        title = { androidx.compose.material3.Text("Clear browsing data?") },
        text = { androidx.compose.material3.Text("History, cookies, site data and cache from all time. Open tabs stay open.") },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = {
                clearAsk = false
                vm.runtime.storageController.clearData(org.mozilla.geckoview.StorageController.ClearFlags.ALL)
                vm.clearHistory()
                android.widget.Toast.makeText(context, "Browsing data cleared", android.widget.Toast.LENGTH_SHORT).show()
            }) { androidx.compose.material3.Text("Clear") }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { clearAsk = false }) { androidx.compose.material3.Text("Cancel") } },
    )
    if (siteInfo) SiteInfoSheet(vm, tab) { siteInfo = false }
    if (shieldsSheet) ShieldsSheet(
        vm.shields, tab, tab.shieldsOn,
        onToggle = { on -> vm.shields.setTrackingProtection(tab, on); tab.shieldsOn = on },
        onAdvanced = { shieldsSheet = false; vm.shields.dashboardUrl()?.let { vm.newTab(it, private = tab.private) } },
        onDismiss = { shieldsSheet = false },
    )
    // Opening uBlock Origin's own panel replaces the Shields sheet.
    androidx.compose.runtime.LaunchedEffect(vm.shields.popup) { if (vm.shields.popup != null) shieldsSheet = false }
    if (vpnSheet) VpnSheet(
        vm.vpn,
        onCheckIp = { url -> vpnSheet = false; vm.newTab(url, private = tab.private) },
        onMessage = { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show() },
        onDismiss = { vpnSheet = false },
    )
    if (aiSheet) AiSheet(
        (context.applicationContext as app.dhaal.DhaalApp).ai, tab, vm.tabs.filter { !it.private },
        startTask = aiTask, startQuestion = aiQuestion, backdrop = aiBackdrop,
    ) { aiSheet = false; aiBackdrop = null }
    // Save video / audio (owner, 29 Oct 2026): from the badge, the menu, the video controls or a long press.
    vm.saveMediaAsk?.let { ask ->
        SaveMediaSheet(vm, tab, ask, onDismiss = { vm.saveMediaAsk = null }, onOpenDownloads = { vm.saveMediaAsk = null; overlay = Overlay.Downloads })
    }
    UboPopupSheet(vm.shields)
    PromptHost(vm, onPickFiles)
}

/**
 * A tab-grid thumbnail: a quarter of the screen's size in 16-bit colour (~0.3 MB each; it was
 * ~1 MB at a third of the size in 32-bit colour).
 */
private fun thumbnailOf(full: Bitmap): Bitmap {
    val small = Bitmap.createScaledBitmap(full, (full.width / 4).coerceAtLeast(1), (full.height / 4).coerceAtLeast(1), true)
    val packed = small.copy(Bitmap.Config.RGB_565, false) ?: return small
    if (small !== full) small.recycle()
    return packed
}
