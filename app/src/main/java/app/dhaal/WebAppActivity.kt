package app.dhaal

import android.app.ActivityManager
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.FragmentActivity
import app.dhaal.browser.AppLock
import app.dhaal.ui.DhaalTheme
import app.dhaal.ui.LockScreen
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView

/**
 * "Use as app": one website in its own window, like an installed Android app. No address bar or
 * browser buttons; its own entry in Recents with the site's name; Back goes back in the site.
 * Links to other websites open in Dhaal. Shields, the VPN and the app lock still apply.
 */
class WebAppActivity : FragmentActivity() {
    private lateinit var session: GeckoSession
    private var canGoBack = false
    private var progress by mutableFloatStateOf(1f)
    private val lock by lazy { AppLock(this) }
    private var fullscreen by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val url = intent.dataString ?: run { finish(); return }
        val name = intent.getStringExtra(EXTRA_NAME) ?: Uri.parse(url).host.orEmpty()
        val color = intent.getIntExtra(EXTRA_COLOR, Color.BLACK)
        @Suppress("DEPRECATION")
        setTaskDescription(ActivityManager.TaskDescription(name, null, color))
        val home = Uri.parse(url).host.orEmpty().removePrefix("www.")

        val dhaal = application as DhaalApp
        dhaal.vpn // make sure the VPN / proxy routing is running before the first request
        session = GeckoSession(GeckoSessionSettings.Builder().useTrackingProtection(true).suspendMediaWhenInactive(false).build())
        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onCanGoBack(session: GeckoSession, value: Boolean) { canGoBack = value }

            // The app stays on its own site; other sites open in the full browser.
            override fun onLoadRequest(session: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny>? {
                val host = Uri.parse(request.uri).host?.removePrefix("www.") ?: return null
                val sameSite = host == home || host.endsWith(".$home") || home.endsWith(".$host")
                if (sameSite || !request.isDirectNavigation && !request.hasUserGesture || !request.uri.startsWith("http")) return null
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(request.uri), this@WebAppActivity, MainActivity::class.java))
                return GeckoResult.fromValue(AllowOrDeny.DENY)
            }

            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri), this@WebAppActivity, MainActivity::class.java))
                return null
            }
        }
        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onProgressChange(session: GeckoSession, p: Int) { progress = p / 100f }
        }
        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) { fullscreen = fullScreen }
        }
        session.open(dhaal.runtime)
        session.loadUri(url)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    fullscreen -> session.exitFullScreen()
                    canGoBack -> session.goBack()
                    else -> moveTaskToBack(true)
                }
            }
        })

        setContent {
            DhaalTheme(dhaal.prefs.value.theme, false) {
                if (lock.locked) {
                    LockScreen(lock, false, onBiometric = {})
                    return@DhaalTheme
                }
                Box(Modifier.fillMaxSize().then(if (fullscreen) Modifier else Modifier.statusBarsPadding().navigationBarsPadding())) {
                    AndroidView(factory = { GeckoView(it).apply { setSession(this@WebAppActivity.session) } }, modifier = Modifier.fillMaxSize())
                    if (progress < 1f) LinearProgressIndicator(progress = { progress }, modifier = Modifier.align(Alignment.TopCenter))
                }
            }
        }
    }

    override fun onStart() { super.onStart(); lock.onForeground() }
    override fun onStop() { lock.onBackground(); super.onStop() }

    override fun onDestroy() {
        if (::session.isInitialized) session.close()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_NAME = "name"
        const val EXTRA_COLOR = "color"
    }
}
