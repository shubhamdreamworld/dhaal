package app.dhaal

import android.app.DownloadManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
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
import app.dhaal.browser.PendingPrompt
import app.dhaal.data.BrowserDb
import app.dhaal.ui.BrowserScreen
import app.dhaal.ui.DhaalTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.mozilla.geckoview.StorageController

class MainActivity : FragmentActivity() {
    private val vm: BrowserViewModel by viewModels()
    private var inPip by androidx.compose.runtime.mutableStateOf(false)
    /** A link that wants another app: asked first, never opened silently. */
    private var askExternal by androidx.compose.runtime.mutableStateOf<Intent?>(null)

    private var pendingFiles: PendingPrompt.File? = null
    private val pickFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        pendingFiles?.pick(this, uris)
        pendingFiles = null
    }
    private var pendingPermission: ((Boolean) -> Unit)? = null
    private val askPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        pendingPermission?.invoke(result.values.all { it })
        pendingPermission = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleIntent(intent)

        lifecycleScope.launch {
            vm.events.collect { e ->
                when (e) {
                    is BrowserEvent.OpenExternal -> askExternal = e.intent
                    is BrowserEvent.OpenPdf -> app.dhaal.pdf.PdfActivity.open(this@MainActivity, e.file, e.name, e.private)
                    is BrowserEvent.Message -> Toast.makeText(this@MainActivity, e.text, Toast.LENGTH_SHORT).show()
                    is BrowserEvent.AndroidPermissions -> { pendingPermission = e.onResult; askPermissions.launch(e.permissions) }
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
                    onPickFiles = { p ->
                        pendingFiles = p
                        pickFiles.launch(p.mimeTypes.ifEmpty { listOf("*/*") }.toTypedArray())
                    },
                    onShare = { url -> startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url), null)) },
                    onDownloads = { runCatching { startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) } },
                    onExit = { moveTaskToBack(true) },
                    onPip = ::enterPip,
                    inPip = inPip,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** Links from other apps, shared text, and web searches open in a new tab. */
    private fun handleIntent(intent: Intent?) {
        intent ?: return
        val text = when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_WEB_SEARCH -> intent.getStringExtra("query")
            else -> null
        } ?: return
        val url = Regex("https?://\\S+").find(text)?.value
        if (url != null) vm.newTab(url) else { vm.newTab(); vm.load(text) }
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
            (application as DhaalApp).runtime.storageController.clearData(StorageController.ClearFlags.ALL)
            val db = BrowserDb.get(this).dao()
            lifecycleScope.launch(Dispatchers.IO) { db.clearHistorySince(0); db.clearTabs() }
        }
        super.onDestroy()
    }
}
