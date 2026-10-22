package app.dhaal.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import app.dhaal.browser.BrowserViewModel
import kotlinx.coroutines.launch
import app.dhaal.browser.PendingPrompt
import app.dhaal.data.BarPosition
import org.mozilla.geckoview.GeckoView

enum class Overlay { None, Search, Tabs, History, Bookmarks, Settings }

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
    shields: @Composable (app.dhaal.browser.Tab) -> Unit = {},
    extraToolbarActions: @Composable () -> Unit = {},
) {
    val prefs by vm.prefs.state.collectAsState()
    val tab = vm.selected
    var overlay by remember { mutableStateOf(if (prefs.onboarded) Overlay.None else Overlay.None) }
    var menu by remember { mutableStateOf(false) }
    var siteInfo by remember { mutableStateOf(false) }
    var shieldsSheet by remember { mutableStateOf(false) }
    var vpnSheet by remember { mutableStateOf(false) }
    var aiSheet by remember { mutableStateOf(false) }
    var geckoView by remember { mutableStateOf<GeckoView?>(null) }
    val topSites by vm.topSites.collectAsState()
    val bookmarked by vm.bookmarkedUrls.collectAsState()
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()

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
                if (bmp != null) tab.thumbnail = Bitmap.createScaledBitmap(bmp, bmp.width / 3, bmp.height / 3, true)
            }
        }
    }

    BackHandler {
        when {
            tab.fullscreen -> tab.session.exitFullScreen()
            // In app mode Back goes back in the site; at the start it leaves app mode, not Dhaal.
            tab.appMode && !tab.canGoBack -> tab.appMode = false
            vm.findQuery != null -> vm.find(null)
            vm.zoomBar -> vm.zoomBar = false
            overlay != Overlay.None -> overlay = Overlay.None
            !vm.back() -> onExit()
        }
    }

    val imeOpen = WindowInsets.isImeVisible
    val showBar = !tab.fullscreen && !tab.appMode && !(imeOpen && !tab.isNewTab) && !(tab.barHidden && !tab.isNewTab && vm.findQuery == null && !vm.zoomBar)

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().then(if (tab.fullscreen || tab.appMode) Modifier else Modifier.statusBarsPadding())) {
            val bar: @Composable () -> Unit = {
                AnimatedVisibility(showBar, enter = fadeIn() + slideInVertically { if (prefs.barPosition == BarPosition.Bottom) it else -it }, exit = fadeOut() + slideOutVertically { if (prefs.barPosition == BarPosition.Bottom) it else -it }) {
                    Toolbar(
                        tab = tab,
                        tabCount = vm.tabs.count { it.private == tab.private },
                        onAddress = { overlay = Overlay.Search },
                        onSiteInfo = { siteInfo = true },
                        onBack = { if (!vm.back()) onExit() },
                        onForward = vm::forward,
                        onHome = { tab.url = app.dhaal.browser.NEW_TAB; tab.title = "" },
                        onTabs = { captureThumbnail(); overlay = Overlay.Tabs },
                        onMenu = { menu = true },
                        onReloadOrStop = { if (tab.loading) vm.stop() else vm.reload() },
                        onSwipeTab = { captureThumbnail(); vm.switchBy(it) },
                        onAi = { aiSheet = true },
                        extraActions = extraToolbarActions,
                        shields = { VpnButton(vm.vpn) { vpnSheet = true }; ShieldButton(tab, tab.shieldsOn) { shieldsSheet = true } },
                    )
                }
            }
            if (prefs.barPosition == BarPosition.Top) bar()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(
                    factory = { ctx -> GeckoView(ctx).also { geckoView = it } },
                    update = { view ->
                        if (view.session != tab.session) {
                            view.releaseSession()
                            view.setSession(tab.session)
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                if (tab.isNewTab) {
                    NewTabPage(
                        private = tab.private,
                        topSites = if (prefs.showTopSites) topSites else emptyList(),
                        onRemoveSite = { host -> vm.deleteSite(host) },
                        onClearSites = { vm.clearHistory() },
                        onAi = { aiSheet = true },
                        onSearch = { overlay = Overlay.Search },
                        onOpen = { vm.load(it) },
                        blocked = if (prefs.showStats) vm.shields.totalBlocked else 0,
                        vpn = vm.vpn,
                        onVpn = { vpnSheet = true },
                    )
                }
                // Dhaal's gesture controls over a fullscreen video (not in the small PiP window).
                if (tab.appMode && !tab.fullscreen && !inPip) AppModeExit { tab.appMode = false }
                if (tab.fullscreen && tab.media != null && !inPip) {
                    VideoOverlay(tab, onPip = onPip, onMessage = { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show() })
                }
            }
            FindBar(vm)
            ZoomBar(vm)
            if (prefs.barPosition == BarPosition.Bottom) Box(Modifier.then(if (showBar) Modifier.navigationBarsPadding() else Modifier)) { bar() }
        }
    }

    when (overlay) {
        Overlay.Search -> SearchOverlay(vm, if (tab.isNewTab) "" else tab.url, tab.private) { overlay = Overlay.None }
        Overlay.Tabs -> TabsGrid(vm) { overlay = Overlay.None }
        Overlay.History -> HistoryPage(vm, onOpen = { vm.load(it); overlay = Overlay.None }) { overlay = Overlay.None }
        Overlay.Bookmarks -> BookmarksPage(vm, onOpen = { vm.load(it); overlay = Overlay.None }) { overlay = Overlay.None }
        Overlay.Settings -> SettingsPage(vm) { overlay = Overlay.None }
        Overlay.None -> Unit
    }

    if (menu) MenuSheet(tab, tab.url in bookmarked, onDismiss = { menu = false }) { action ->
        menu = false
        when (action) {
            MenuAction.Forward -> vm.forward()
            MenuAction.NewTab -> vm.newTab()
            MenuAction.NewPrivate -> vm.newTab(private = true)
            MenuAction.Bookmarks -> overlay = Overlay.Bookmarks
            MenuAction.History -> overlay = Overlay.History
            MenuAction.Downloads -> onDownloads()
            MenuAction.Find -> vm.find("")
            MenuAction.Zoom -> { vm.find(null); vm.zoomBar = true }
            MenuAction.Desktop -> vm.toggleDesktop()
            MenuAction.Bookmark -> vm.toggleBookmark()
            MenuAction.Share -> onShare(tab.url)
            MenuAction.UseAsApp -> tab.appMode = true
            MenuAction.Settings -> overlay = Overlay.Settings
            // Reader (app.dhaal.reader)
            MenuAction.ReaderView -> app.dhaal.reader.ReaderEntry.readerView(context, scope, tab.url, tab.title, tab.private)
            MenuAction.Library -> app.dhaal.reader.ReaderEntry.openLibrary(context)
        }
    }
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
    if (aiSheet) AiSheet((context.applicationContext as app.dhaal.DhaalApp).ai, tab, vm.tabs.filter { !it.private }) { aiSheet = false }
    UboPopupSheet(vm.shields)
    PromptHost(vm, onPickFiles)
}
