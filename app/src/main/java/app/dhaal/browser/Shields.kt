package app.dhaal.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import org.mozilla.geckoview.GeckoSession.PermissionDelegate

/**
 * Shields = uBlock Origin (bundled, built in) + Gecko's strict tracking protection.
 *
 * uBlock Origin is installed from the APK's assets as a built-in extension, so it works offline
 * from the first launch and needs no add-on store. Its toolbar badge (blocked count on the page)
 * feeds Dhaal's shield badge; its own popup is the "Advanced" panel.
 */
class Shields(private val context: Context, private val runtime: GeckoRuntime) {

    var ready by mutableStateOf(false)
        private set
    var extension: WebExtension? = null
        private set
    /** Popup session to show in a sheet when the user opens uBlock Origin's panel. */
    var popup by mutableStateOf<GeckoSession?>(null)

    private val prefs = context.getSharedPreferences("shields", Context.MODE_PRIVATE)
    var totalBlocked by mutableLongStateOf(prefs.getLong("total", 0))
        private set

    /** Pending per-tab hooks for tabs created before the extension finished installing. */
    private val waiting = mutableListOf<Tab>()

    fun install() {
        // Closed for lack of memory several times in a minute, the engine stops starting the
        // extensions' process: without this, ads would be back until Dhaal is restarted.
        runtime.webExtensionController.setExtensionProcessDelegate(object : WebExtensionController.ExtensionProcessDelegate {
            override fun onDisabledProcessSpawning() {
                Log.w("Shields", "extensions' process stopped too often: starting it again")
                Handler(Looper.getMainLooper()).postDelayed({ runtime.webExtensionController.enableExtensionProcessSpawning() }, 5000)
            }
        })
        runtime.webExtensionController
            .ensureBuiltIn("resource://android/assets/extensions/ublock/", UBO_ID)
            .accept({ ext ->
                if (ext == null) return@accept
                extension = ext
                ext.setActionDelegate(object : WebExtension.ActionDelegate {
                    // uBlock Origin asks to show its popup: render it in a GeckoSession we own.
                    override fun onOpenPopup(extension: WebExtension, action: WebExtension.Action): GeckoResult<GeckoSession> {
                        val s = GeckoSession()
                        s.open(runtime)
                        popup = s
                        return GeckoResult.fromValue(s)
                    }

                    override fun onTogglePopup(extension: WebExtension, action: WebExtension.Action): GeckoResult<GeckoSession> =
                        onOpenPopup(extension, action)
                })
                ready = true
                waiting.forEach(::attach)
                waiting.clear()
            }, { e -> Log.e("Shields", "uBlock Origin failed to install", e) })
    }

    /** Per-tab badge: uBlock Origin's count of requests blocked on the current page. */
    fun attach(tab: Tab) {
        val ext = extension ?: run { waiting += tab; return }
        tab.session.webExtensionController.setActionDelegate(ext, object : WebExtension.ActionDelegate {
            override fun onBrowserAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
                tab.uboAction = action
                val n = action.badgeText?.trim()?.toIntOrNull() ?: 0
                // Count each page's final total once: add the increase since the last badge update.
                if (n > tab.blocked) addToTotal((n - tab.blocked).toLong())
                tab.blocked = n
            }

            // Clicking the per-tab action asks this delegate (not the global one) for a popup.
            override fun onOpenPopup(extension: WebExtension, action: WebExtension.Action): GeckoResult<GeckoSession> = newPopup()
            override fun onTogglePopup(extension: WebExtension, action: WebExtension.Action): GeckoResult<GeckoSession> = newPopup()
        })
    }

    private fun newPopup(): GeckoResult<GeckoSession> {
        val s = GeckoSession()
        s.open(runtime)
        popup = s
        return GeckoResult.fromValue(s)
    }

    /** uBlock Origin's full dashboard: filter lists, trusted sites, custom filters. */
    fun dashboardUrl(): String? = extension?.metaData?.baseUrl?.let { it.trimEnd('/') + "/dashboard.html" }

    fun closePopup() {
        popup?.close()
        popup = null
    }

    private fun addToTotal(n: Long) {
        totalBlocked += n
        prefs.edit { putLong("total", totalBlocked) }
    }

    /**
     * Gecko tracking protection on/off for the current site (remembered per site). An exception
     * is the site's PERMISSION_TRACKING set to ALLOW, as Firefox for Android does it.
     */
    fun setTrackingProtection(tab: Tab, on: Boolean) {
        val perm = tab.trackingPermission ?: return
        val value = if (on) PermissionDelegate.ContentPermission.VALUE_DENY else PermissionDelegate.ContentPermission.VALUE_ALLOW
        runtime.storageController.setPermission(perm, value)
        tab.session.reload()
    }

    companion object {
        const val UBO_ID = "uBlock0@raymondhill.net"
    }
}
