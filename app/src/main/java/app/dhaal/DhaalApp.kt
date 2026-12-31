package app.dhaal

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import app.dhaal.browser.PrivacyLockdown
import app.dhaal.data.Prefs
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings

/** Owns the single GeckoRuntime (the Firefox engine); every tab is a GeckoSession on it. */
class DhaalApp : Application() {

    val prefs by lazy { Prefs.get(this) }

    /** The built-in Tor VPN; lives as long as the process so the tunnel survives screen changes. */
    val vpn by lazy { app.dhaal.browser.Vpn(this, runtime).also { it.install() } }

    /** Work that must finish even when the screen that started it has closed. */
    val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)
    private val forgetting = kotlinx.coroutines.sync.Mutex()

    /** "Clear data when closing": logins, site data, cache, history and open tabs. */
    suspend fun forget() = forgetting.withLock {
        val done = kotlinx.coroutines.CompletableDeferred<Unit>()
        runtime.storageController.clearData(org.mozilla.geckoview.StorageController.ClearFlags.ALL)
            .accept({ done.complete(Unit) }, { done.complete(Unit) })
        withContext(kotlinx.coroutines.Dispatchers.IO) {
            val dao = app.dhaal.data.BrowserDb.get(this@DhaalApp).dao()
            dao.clearHistorySince(0)
            dao.clearTabs()
            app.dhaal.browser.TabFiles(this@DhaalApp).clear()
        }
        kotlinx.coroutines.withTimeoutOrNull(5_000) { done.await() }
        Unit
    }

    private val aiLazy = lazy { app.dhaal.ai.DhaalAi(this) }
    /** On-device AI (built-in Gemini Nano or Dhaal's downloadable model). */
    val ai by aiLazy

    override fun onCreate() {
        super.onCreate()
        Windows.watch(this)
        // The AI never works in the background: when no Dhaal screen is visible any answer
        // being written stops and the model leaves RAM (it reloads on the next question).
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                if (aiLazy.isInitialized()) ai.onBackground()
            }
        })
    }

    val runtime: GeckoRuntime by lazy {
        val p = prefs.value
        // Here, not in onCreate: the engine's own processes run that too, while a PDF is open.
        kotlin.concurrent.thread(priority = Thread.MIN_PRIORITY) { runCatching { app.dhaal.pdf.PdfActivity.tidy(this) } }
        // Dhaal's own profile, with the "nothing leaves the phone" prefs in user.js.
        PrivacyLockdown.write(this, safeBrowsing = p.safeBrowsing, doh = p.doh, vpn = getSharedPreferences("vpn", MODE_PRIVATE).getString("mode", "Off") == "Tor")
        val settings = GeckoRuntimeSettings.Builder()
            .arguments(arrayOf("-profile", PrivacyLockdown.profileDir(this).absolutePath))
            // Strict tracking protection: ad, analytics and social trackers, fingerprinters,
            // cryptominers. Minus the "tracking content" category (2026-10-23): it blocks whole
            // CDNs such as www.gstatic.com, so every Flutter web app (CanvasKit is loaded from
            // there) stayed a blank page. uBlock Origin still blocks the trackers in it by its
            // own lists, without breaking the files sites need to run.
            .contentBlocking(
                ContentBlocking.Settings.Builder()
                    .antiTracking(ContentBlocking.AntiTracking.STRICT and ContentBlocking.AntiTracking.CONTENT.inv())
                    .safeBrowsing(if (p.safeBrowsing) ContentBlocking.SafeBrowsing.DEFAULT else ContentBlocking.SafeBrowsing.NONE)
                    .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
                    .enhancedTrackingProtectionLevel(ContentBlocking.EtpLevel.STRICT)
                    .build(),
            )
            .allowInsecureConnections(if (p.httpsOnly) GeckoRuntimeSettings.HTTPS_ONLY else GeckoRuntimeSettings.ALLOW_ALL)
            .globalPrivacyControlEnabled(true)
            .aboutConfigEnabled(BuildConfig.DEBUG)
            .consoleOutput(BuildConfig.DEBUG)
            .remoteDebuggingEnabled(false)
            // The ad blocker needs up to 1.5 GB for a few seconds when it renews its lists. In Dhaal's
            // own process that got Dhaal itself closed on phones with little memory (31 Dec 2026).
            .extensionsProcessEnabled(true)
            .build()
        GeckoRuntime.create(this, settings).also { it.webNotificationDelegate = app.dhaal.browser.SiteNotifications(this) }
    }
}
