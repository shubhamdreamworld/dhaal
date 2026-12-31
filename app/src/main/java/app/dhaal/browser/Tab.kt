package app.dhaal.browser

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.mozilla.geckoview.GeckoSession

/** Address shown for a fresh tab; Dhaal draws its own new-tab page instead of loading a URL. */
const val NEW_TAB = "about:newtab"

data class SecurityState(
    val secure: Boolean = false,
    val host: String = "",
    val issuer: String? = null,
    val validUntil: Long? = null,
    val mixedContent: Boolean = false,
)

/**
 * One browser tab. Compose reads these fields directly (they are snapshot state), and the
 * Gecko delegates in [TabManager] write them.
 */
class Tab(
    val id: Long,
    val session: GeckoSession,
    val private: Boolean,
    initialUrl: String,
    initialTitle: String = "",
    /** Tab that opened this one (link with target=_blank); Back closes back to it. */
    val parentId: Long? = null,
) {
    var url by mutableStateOf(initialUrl)
    var title by mutableStateOf(initialTitle)
    var progress by mutableFloatStateOf(1f)
    var loading by mutableStateOf(false)
    var canGoBack by mutableStateOf(false)
    var canGoForward by mutableStateOf(false)
    var security by mutableStateOf(SecurityState())
    var thumbnail by mutableStateOf<Bitmap?>(null)
    var desktopMode by mutableStateOf(false)
    var fullscreen by mutableStateOf(false)
    /** The "Google often refuses sign-in over Tor" notice was shown in this tab (SignInPolicy). */
    var torSignInNoticeShown = false
    /**
     * The picture size of the video shown full screen, as the page itself measures it (media.js;
     * 0 = not known yet). Gecko's own full-screen report often has no size (the site puts its
     * player box full screen, not the video), which turned tall videos sideways.
     */
    var fullVideoWidth by mutableStateOf(0)
    var fullVideoHeight by mutableStateOf(0)
    /** Ads, trackers and other requests uBlock Origin blocked on the current page. */
    var blocked by mutableStateOf(0)
    /** Tracking protection on for this site (Shields up). */
    var shieldsOn by mutableStateOf(true)
    /** Gecko's tracking-protection permission for the current site (an exception = Shields down). */
    var trackingPermission: org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission? = null
    /** uBlock Origin's toolbar action for this tab (opens its panel). */
    var uboAction: org.mozilla.geckoview.WebExtension.Action? = null
    /**
     * The page isn't in the engine (a restored tab not shown yet, or one unloaded to free RAM):
     * it loads when it is next selected, from [sessionState] when there is one.
     */
    var lazyLoad = false
    /** The engine's saved history, scroll and form state, so an unloaded tab comes back as it was. */
    var sessionState: GeckoSession.SessionState? = null
    /** When this tab was last the selected one (elapsedRealtime), for unloading idle tabs. */
    var lastActive = android.os.SystemClock.elapsedRealtime()
    /** What this tab is playing (null = nothing). */
    var media by mutableStateOf<TabMedia?>(null)
    /** Playback speed chosen in the video controls (re-sent when the tab starts playing). */
    var speed by mutableStateOf(1.0)
    /** Videos and music the core extension saw this page load (the toolbar's download badge). */
    var mediaFound by mutableStateOf(0)
    /** The page is mostly running text (page.js), so the toolbar offers Reader view. */
    var article by mutableStateOf(false)
    /** The full-screen video zoomed to cover the screen (two-finger spread), until full screen ends. */
    var videoFill by mutableStateOf(false)
    /** Page zoom set in this tab only (a private tab; null = the site's saved level, [Zoom]). */
    var zoom by mutableStateOf<Int?>(null)
    /** "Use as app": this site full screen with no browser bars, until you leave app mode. */
    var appMode by mutableStateOf(false)
    /** Counts page loads, so the dynamic toolbar comes back whenever a new page starts. */
    /** How often it was opened again after its process ended: the screen takes hold of it anew each time. */
    var reopened by mutableIntStateOf(0)
    var pageStarts by mutableStateOf(0)
    /** Last scroll position Gecko reported (CSS px), for the toolbar's scroll deltas. */
    var lastScrollY = 0
    /** A page started loading while the VPN was still connecting (its requests were blocked): reloaded once it is on. */
    var loadedWhileBlocked = false
    /**
     * Dhaal itself opened this tab with an address and nothing has arrived yet: the bar keeps that
     * address instead of "about:blank". Never for a window a page opened: that page can write into
     * it, and the bar would vouch for words that aren't the site's.
     */
    var opening = false
    /** Another app opened this tab: Back at its first page returns there. */
    var fromApp = false
    /** The page the engine really shows (the bar can be ahead of it, or show the start page over it). */
    var page: String? = null
    var pageTitle = ""
    /** Home was tapped: the start page lies over the page of this address, and Back takes it away again. */
    var under: String? = null
    /** [sessionState] isn't in its file yet. */
    var stateDirty = false
    var lastCrash = 0L
    /** The address whose load failed (Dhaal's error page is showing for it). */
    var failedUrl: String? = null

    val isNewTab: Boolean get() = url == NEW_TAB
    val displayHost: String
        get() = if (url.startsWith("moz-extension:")) title.ifBlank { "Dhaal" } else runCatching { android.net.Uri.parse(url).host?.removePrefix("www.") }.getOrNull().orEmpty().ifEmpty { url }
}
