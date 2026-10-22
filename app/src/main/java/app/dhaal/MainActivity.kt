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
                    is BrowserEvent.OpenExternal -> runCatching { startActivity(e.intent) }.onFailure {
                        Toast.makeText(this@MainActivity, "No app can open this link", Toast.LENGTH_SHORT).show()
                    }
                    is BrowserEvent.Message -> Toast.makeText(this@MainActivity, e.text, Toast.LENGTH_SHORT).show()
                    is BrowserEvent.AndroidPermissions -> { pendingPermission = e.onResult; askPermissions.launch(e.permissions) }
                }
            }
        }

        setContent {
            val prefs by vm.prefs.state.collectAsState()
            val private = vm.selected?.private == true
            val fullscreen = vm.selected?.fullscreen == true
            // Private tabs: no screenshots or screen recording, and hidden in Recents.
            val locked = vm.lock.locked
            LaunchedEffect(private, locked) {
                if (private || locked) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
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
            DhaalTheme(prefs.theme, private) {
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
