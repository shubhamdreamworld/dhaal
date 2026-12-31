package app.dhaal

import android.Manifest
import android.app.DownloadManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import app.dhaal.browser.BrowserEvent
import app.dhaal.browser.BrowserViewModel
import app.dhaal.browser.SiteNotifications
import app.dhaal.browser.WebMedia
import app.dhaal.data.BrowserDb
import app.dhaal.ui.BrowserScreen
import app.dhaal.ui.DhaalTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.StorageController

class MainActivity : FragmentActivity() {
    private val vm: BrowserViewModel by viewModels()
    private var inPip by androidx.compose.runtime.mutableStateOf(false)
    /** A link that wants another app: asked first, never opened silently. */
    private var askExternal by androidx.compose.runtime.mutableStateOf<Intent?>(null)

    private val files = app.dhaal.ui.FileChooser(this)
    private var pendingPermission: ((Boolean) -> Unit)? = null
    /** What Android no longer asks about because it was refused twice: only its settings can change that. */
    private var refused by androidx.compose.runtime.mutableStateOf<String?>(null)
    private val askPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        // The rough location is enough for a site that wanted the exact one.
        val rough = result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        val no = result.filter { (p, ok) -> !ok && !(rough && p == Manifest.permission.ACCESS_FINE_LOCATION) }.keys
        val shut = no.filter { !shouldShowRequestPermissionRationale(it) }
        if (shut.isNotEmpty() && SystemClock.elapsedRealtime() - permissionsAsked < 400) refused = when {
            shut.any { "LOCATION" in it } -> "your location"
            Manifest.permission.CAMERA in shut -> "the camera"
            Manifest.permission.RECORD_AUDIO in shut -> "the microphone"
            Manifest.permission.POST_NOTIFICATIONS in shut -> "notifications"
            else -> null
        }
        pendingPermission?.invoke(no.isEmpty())
        pendingPermission = null
    }
    private var permissionsAsked = 0L

    /** Passkeys and security keys: the engine asks Android (or Google Play services) in a window of theirs. */
    private var engineWaits: GeckoResult<Intent>? = null
    private val forEngine = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val data = r.data
        if (r.resultCode == RESULT_OK && data != null) engineWaits?.complete(data) else engineWaits?.completeExceptionally(IllegalStateException("cancelled"))
        engineWaits = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        vm.start(fresh = savedInstanceState == null)
        if (savedInstanceState == null) arrive(intent)
        (application as DhaalApp).runtime.activityDelegate = GeckoRuntime.ActivityDelegate { ask ->
            GeckoResult<Intent>().also { engineWaits = it; forEngine.launch(androidx.activity.result.IntentSenderRequest.Builder(ask.intentSender).build()) }
        }

        lifecycleScope.launch {
            vm.events.collect { e ->
                when (e) {
                    is BrowserEvent.OpenExternal -> askExternal = e.intent
                    is BrowserEvent.OpenPdf -> app.dhaal.pdf.PdfActivity.open(this@MainActivity, e.file, e.name, e.private)
                    BrowserEvent.Leave -> moveTaskToBack(true)
                    is BrowserEvent.Message -> Toast.makeText(this@MainActivity, e.text, Toast.LENGTH_SHORT).show()
                    is BrowserEvent.AndroidPermissions -> { pendingPermission?.invoke(false); pendingPermission = e.onResult; permissionsAsked = SystemClock.elapsedRealtime(); askPermissions.launch(e.permissions) }
                }
            }
        }
        setContent {
            val prefs by vm.prefs.state.collectAsState()
            val private = vm.selected?.private == true
            val fullscreen = vm.selected?.fullscreen == true || vm.selected?.appMode == true
            // Private tabs: no screenshots or screen recording, and hidden in Recents.
            val locked = vm.lock.locked
            // System bars match the theme: light icons on the dark looks, a dark strip behind
            // 3-button navigation instead of Android's light default.
            val darkUi = private || when (prefs.theme) {
                app.dhaal.data.ThemeMode.Future, app.dhaal.data.ThemeMode.Dark -> true
                app.dhaal.data.ThemeMode.Light -> false
                app.dhaal.data.ThemeMode.System -> androidx.compose.foundation.isSystemInDarkTheme()
            }
            val barScrim = if (prefs.amoled && !private) 0xFF000000.toInt() else if (private) 0xFF1B1430.toInt() else 0xFF0B0D12.toInt()
            LaunchedEffect(darkUi, barScrim) {
                if (darkUi) enableEdgeToEdge(
                    statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
                    navigationBarStyle = androidx.activity.SystemBarStyle.dark(barScrim),
                ) else enableEdgeToEdge()
            }
            LaunchedEffect(private, locked) {
                if (private || locked) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            // Leaving the app during a fullscreen video shrinks it into a picture-in-picture window.
            val playingVideo = vm.selected?.fullscreen == true && vm.selected?.media?.playing == true
            LaunchedEffect(playingVideo) {
                if (android.os.Build.VERSION.SDK_INT >= 31) runCatching { setPictureInPictureParams(pipParams().setAutoEnterEnabled(playingVideo).build()) }
            }
            LaunchedEffect(fullscreen) {
                val c = WindowCompat.getInsetsController(window, window.decorView)
                if (fullscreen) {
                    c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    c.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    c.show(WindowInsetsCompat.Type.systemBars())
                }
            }
            DhaalTheme(prefs.theme, private, prefs.amoled) {
                askExternal?.let { target ->
                    val app = runCatching { packageManager.resolveActivity(target, 0)?.loadLabel(packageManager)?.toString() }.getOrNull()
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { askExternal = null },
                        title = { androidx.compose.material3.Text(if (app != null) "Open $app?" else "Open another app?") },
                        text = { androidx.compose.material3.Text("This link wants to leave Dhaal and open ${app ?: "another app"}.") },
                        confirmButton = {
                            androidx.compose.material3.TextButton(onClick = {
                                askExternal = null
                                runCatching { startActivity(target) }.onFailure { Toast.makeText(this@MainActivity, "No app can open this link", Toast.LENGTH_SHORT).show() }
                            }) { androidx.compose.material3.Text("Open") }
                        },
                        dismissButton = { androidx.compose.material3.TextButton(onClick = { askExternal = null }) { androidx.compose.material3.Text("Stay in Dhaal") } },
                    )
                }
                if (locked) {
                    app.dhaal.ui.LockScreen(vm.lock, biometricAvailable(), onBiometric = ::showBiometric)
                    return@DhaalTheme
                }
                BrowserScreen(
                    vm = vm,
                    onPickFiles = files::choose,
                    onShare = { url -> shareText(url) },
                    onDownloads = { runCatching { startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) } },
                    onExit = { moveTaskToBack(true) },
                    onPip = ::enterPip,
                    inPip = inPip,
                )
                files.Sheets()
                refused?.let { what ->
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { refused = null },
                        title = { androidx.compose.material3.Text("Android doesn't let Dhaal use $what") },
                        text = { androidx.compose.material3.Text("It was refused before, so Android no longer asks. You can allow it in Android's settings, under Permissions, and try again.") },
                        confirmButton = {
                            androidx.compose.material3.TextButton(onClick = {
                                refused = null
                                runCatching { startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
                            }) { androidx.compose.material3.Text("Open settings") }
                        },
                        dismissButton = { androidx.compose.material3.TextButton(onClick = { refused = null }) { androidx.compose.material3.Text("Not now") } },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        arrive(intent)
    }

    private fun arrive(intent: Intent) {
        if (intent.hasCategory(Intent.CATEGORY_LAUNCHER)) Windows.fromIcon(this) else handleIntent(intent)
    }

    /** Links from other apps, shared text, and web searches open in a new tab. */
    private fun handleIntent(intent: Intent?) {
        intent ?: return
        if (intent.action == SiteNotifications.ACTION) {
            @Suppress("DEPRECATION") intent.getParcelableExtra<org.mozilla.geckoview.WebNotification>(SiteNotifications.NOTE)?.click()
            vm.openNotified(intent.getStringExtra(SiteNotifications.PAGE).orEmpty(), intent.getStringExtra(SiteNotifications.SITE).orEmpty())
            return
        }
        if (intent.action == WebMedia.ACTION) { WebMedia.current?.let { vm.select(it.id) }; return }
        val text = when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_WEB_SEARCH -> intent.getStringExtra("query")
            else -> null
        } ?: return
        val url = Regex("https?://\\S+").find(text)?.value
        if (url != null && intent.getBooleanExtra(app.dhaal.ui.HomeShortcut.EXTRA, false)) { vm.openOnce(url); return }
        if (url != null) vm.newTab(url).fromApp = intent.action == Intent.ACTION_VIEW else { vm.newTab(); vm.load(text) }
    }

    /** Shape of the PiP window: the video's own aspect ratio (Android allows 1:2.39 to 2.39:1). */
    private fun pipParams(): android.app.PictureInPictureParams.Builder {
        val t = vm.selected
        val w = t?.fullVideoWidth?.toLong()?.takeIf { it > 0 } ?: t?.media?.videoWidth ?: 0L
        val h = t?.fullVideoHeight?.toLong()?.takeIf { it > 0 } ?: t?.media?.videoHeight ?: 0L
        val ratio = if (w > 0 && h > 0) w.toDouble() / h else 16.0 / 9
        val r = ratio.coerceIn(1 / 2.39 + 0.01, 2.39 - 0.01)
        return android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational((r * 1000).toInt(), 1000))
    }

    private fun enterPip() {
        runCatching { enterPictureInPictureMode(pipParams().build()) }
    }

    // Android 8–11 have no auto-enter: go to PiP when the user presses Home during a video.
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val t = vm.selected
        if (android.os.Build.VERSION.SDK_INT < 31 && t?.fullscreen == true && t.media?.playing == true) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
    }

    override fun onStart() {
        super.onStart()
        vm.lock.onForeground()
    }

    override fun onStop() {
        vm.lock.onBackground()
        super.onStop()
    }

    private fun biometricAvailable(): Boolean =
        androidx.biometric.BiometricManager.from(this)
            .canAuthenticate(androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK) == androidx.biometric.BiometricManager.BIOMETRIC_SUCCESS

    /** Android's own fingerprint / face dialog; Dhaal never sees the biometric data. */
    private fun showBiometric() {
        if (!biometricAvailable()) return
        val prompt = androidx.biometric.BiometricPrompt(
            this,
            androidx.core.content.ContextCompat.getMainExecutor(this),
            object : androidx.biometric.BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: androidx.biometric.BiometricPrompt.AuthenticationResult) {
                    vm.lock.unlockWithBiometric()
                }
            },
        )
        prompt.authenticate(
            androidx.biometric.BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock Dhaal")
                .setNegativeButtonText("Use PIN")
                .setAllowedAuthenticators(androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK)
                .build(),
        )
    }

    override fun onDestroy() {
        // "Clear data when closing Dhaal": only when the user really leaves (not on rotation).
        if (isFinishing && vm.prefs.value.clearOnExit) {
            val app = application as DhaalApp
            app.scope.launch { app.forget() }
        }
        super.onDestroy()
    }
}
