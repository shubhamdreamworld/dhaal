package app.dhaal.ai

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import app.dhaal.DhaalApp
import app.dhaal.download.DownloadService
import app.dhaal.download.Downloads
import kotlinx.coroutines.CancellationException
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Which on-device model answers. Nothing is ever sent to a server. */
enum class AiEngine(val label: String) {
    Auto("Automatic"),
    BuiltIn("Phone's built-in AI (Gemini Nano)"),
    Dhaal("Dhaal AI model (download once)"),
    Off("Off"),
}

enum class AiState { Checking, Ready, NeedsDownload, Downloading, Unavailable, Off }

/**
 * Dhaal AI: everything runs on the phone.
 *  - Phones with Google's built-in Gemini Nano (Android AICore: recent Pixels, Galaxy S24/S25…)
 *    use it through ML Kit's Prompt API: no download in Dhaal.
 *  - Other phones download Dhaal's model once: Qwen2.5-0.5B-Instruct (Apache-2.0, ~520 MB),
 *    run by Google's MediaPipe LLM engine on the CPU/GPU.
 * Page text, questions and answers stay on the device.
 */
class DhaalAi(private val context: Context) {
    private val sp = context.getSharedPreferences("ai", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val lock = Mutex()

    var engine by mutableStateOf(runCatching { AiEngine.valueOf(sp.getString("engine", "Auto")!!) }.getOrDefault(AiEngine.Auto))
        private set
    /** The engine actually in use after "Automatic" is resolved. */
    var active by mutableStateOf<AiEngine?>(null)
        private set
    var state by mutableStateOf(AiState.Checking)
        private set
    var downloadProgress by mutableFloatStateOf(0f)
        private set
    /** Whether this phone has Google's built-in model (null = not checked yet). */
    var builtInStatus by mutableStateOf<Int?>(null)
        private set

    private var gemini: GenerativeModel? = null
    private var llm: LlmInference? = null

    /** Which of Dhaal's own models to use (Settings → AI): the standard one, or the small one. */
    var model by mutableStateOf(runCatching { DhaalModel.valueOf(sp.getString("model", "Standard")!!) }.getOrDefault(DhaalModel.Standard))
        private set

    private val modelDir get() = File(context.getExternalFilesDir(null), "models").apply { mkdirs() }
    private fun fileOf(m: DhaalModel) = File(modelDir, m.file)
    private val modelFile get() = fileOf(model)

    fun chooseModel(m: DhaalModel) {
        if (m == model) return
        model = m
        sp.edit { putString("model", m.name) }
        scope.launch { unload(); refresh() }
    }

    /** Size of a downloaded model on the phone in MB (0 = not downloaded). */
    fun sizeMb(m: DhaalModel): Long = fileOf(m).let { if (it.exists()) it.length() / 1_048_576 else 0 }

    fun deleteModel(m: DhaalModel) {
        scope.launch {
            if (m == model) unload()
            withContext(Dispatchers.IO) { fileOf(m).delete() }
            refresh()
        }
    }

    init { offerInMenus(); refresh() }

    /** "Dhaal AI" in Android's text-selection menu, here and in other apps, goes and comes with the AI. */
    private fun offerInMenus() {
        val want = if (engine == AiEngine.Off) android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED else android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        val menu = android.content.ComponentName(context, ProcessTextActivity::class.java)
        runCatching { if (context.packageManager.getComponentEnabledSetting(menu) != want) context.packageManager.setComponentEnabledSetting(menu, want, android.content.pm.PackageManager.DONT_KILL_APP) }
    }

    fun choose(e: AiEngine) {
        engine = e
        sp.edit { putString("engine", e.name) }
        shown = e != AiEngine.Off
        offerInMenus()
        refresh()
    }

    /** Works out which engine to use and whether it's ready. */
    fun refresh() {
        scope.launch {
            state = AiState.Checking
            val builtIn = withContext(Dispatchers.IO) {
                runCatching {
                    val m = gemini ?: Generation.getClient().also { gemini = it }
                    m.checkStatus()
                }.onFailure { Log.i("DhaalAi", "No built-in AI: $it") }.getOrDefault(FeatureStatus.UNAVAILABLE)
            }
            builtInStatus = builtIn
            // The check's client is not kept: it is made again when an answer is asked for.
            if (!loaded) withContext(Dispatchers.IO) { runCatching { gemini?.close() }; gemini = null }
            val pick = when (engine) {
                AiEngine.Off -> { active = null; state = AiState.Off; return@launch }
                AiEngine.Auto -> if (builtIn != FeatureStatus.UNAVAILABLE) AiEngine.BuiltIn else AiEngine.Dhaal
                else -> engine
            }
            active = pick
            state = when (pick) {
                AiEngine.BuiltIn -> when (builtIn) {
                    FeatureStatus.AVAILABLE -> AiState.Ready
                    FeatureStatus.DOWNLOADING -> AiState.Downloading
                    FeatureStatus.DOWNLOADABLE -> AiState.NeedsDownload
                    else -> AiState.Unavailable
                }
                else -> {
                    dropLegacyDownload()
                    when {
                        modelFile.length() > MIN_MODEL_BYTES -> AiState.Ready
                        downloadJob?.isActive == true -> AiState.Downloading
                        else -> AiState.NeedsDownload
                    }
                }
            }
        }
    }

    // ---- getting the model -----------------------------------------------------------------

    /** Why the last model download stopped, for the setup card; empty when it did not fail. */
    var downloadError by mutableStateOf("")
        private set
    private var downloadJob: Job? = null

    /** Bytes of a download that stopped part-way (0 = none), so the button can say "Resume". */
    val partialMb: Long get() = ModelDownload.partBytes(modelDir, model) / 1_048_576

    /** The VPN is on, so the model would come through Tor (slower; nothing leaves outside it). */
    val downloadViaTor: Boolean get() = (context.applicationContext as DhaalApp).vpn.enabled

    /** Built-in: asks Android to fetch Gemini Nano. Dhaal: downloads the model file once. */
    fun download() {
        when (active) {
            AiEngine.BuiltIn -> scope.launch {
                state = AiState.Downloading
                var total = 1L
                runCatching {
                    val m = gemini ?: Generation.getClient().also { gemini = it }
                    m.download().collect { s ->
                        when (s) {
                            is DownloadStatus.DownloadStarted -> total = s.bytesToDownload.coerceAtLeast(1)
                            is DownloadStatus.DownloadProgress -> downloadProgress = s.totalBytesDownloaded.toFloat() / total
                            is DownloadStatus.DownloadCompleted -> state = AiState.Ready
                            is DownloadStatus.DownloadFailed -> state = AiState.NeedsDownload
                            else -> Unit
                        }
                    }
                }.onFailure { state = AiState.NeedsDownload }
            }
            AiEngine.Dhaal -> {
                // Through Dhaal's own network path (the engine, or Tor when the VPN is on), never
                // Android's DownloadManager, which would fetch outside Tor: see ModelDownload.
                if (downloadJob?.isActive == true || ModelDownload.active) return
                val app = context.applicationContext as DhaalApp
                Downloads.init(app)
                downloadError = ""
                downloadProgress = 0f
                state = AiState.Downloading
                val m = model
                downloadJob = scope.launch {
                    runCatching { ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java)) }
                    val watch = launch { while (true) { downloadProgress = ModelDownload.progress; delay(500) } }
                    try {
                        withContext(Dispatchers.IO) { ModelDownload.fetch(m, modelDir, MIN_MODEL_BYTES) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        downloadError = e.message ?: "The download failed. Tap Resume to carry on."
                    } finally {
                        watch.cancel()
                        if (m == model) state = if (modelFile.length() > MIN_MODEL_BYTES) AiState.Ready else AiState.NeedsDownload
                    }
                }
            }
            else -> Unit
        }
    }

    /** Stops the running download; what is on disk stays, and the button turns into "Resume". */
    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        downloadError = ""
        if (state == AiState.Downloading) state = AiState.NeedsDownload
    }

    /**
     * Versions up to 0.1.0 handed the model to Android's DownloadManager (`downloadId` in the
     * prefs). Any such download is cancelled, not watched: it ran outside the VPN. The part file
     * it left behind is the same `<name>.part` the new path resumes from, so nothing is lost.
     */
    private fun dropLegacyDownload() {
        val id = sp.getLong("downloadId", -1)
        if (id < 0) return
        runCatching { context.getSystemService(android.app.DownloadManager::class.java)?.remove(id) }
        sp.edit { remove("downloadId"); remove("downloadFile") }
    }

    fun deleteModel() = deleteModel(model)

    val modelSizeMb get() = sizeMb(model)

    /** How much page text fits: Gemini Nano has a bigger context than the small model. */
    val pageBudget get() = if (active == AiEngine.BuiltIn) 7000 else 2600

    // ---- asking ----------------------------------------------------------------------------

    // ---- memory: the model is only in RAM while you use it ---------------------------------
    // Owner, 23 Oct 2026: "optimise ... RAM". The Dhaal model takes ~600 MB of RAM once loaded,
    // so it is closed [IDLE_UNLOAD_MS] after the last answer (and at once when Dhaal goes to the
    // background) and loaded again on the next question (a few seconds). The AI never works in
    // the background: an answer still being written when Dhaal leaves the screen is stopped.

    private var idleJob: Job? = null
    /** The request being answered, so it can be stopped when Dhaal goes to the background. */
    private var running: Job? = null

    /** Whether the model is in memory now (for Settings). */
    var loaded by mutableStateOf(false)
        private set

    private fun scheduleIdleUnload() {
        idleJob?.cancel()
        idleJob = scope.launch {
            delay(IDLE_UNLOAD_MS)
            unload()
        }
    }

    /** Frees the model's memory (it reloads on the next question). Waits for a running answer. */
    private suspend fun unload() = lock.withLock {
        withContext(Dispatchers.IO) {
            runCatching { llm?.close() }
            llm = null
            runCatching { gemini?.close() }
            gemini = null
        }
        loaded = false
        Log.i("DhaalAi", "model unloaded")
    }

    /** Dhaal left the screen: stop any answer and free the model now. */
    fun onBackground() {
        running?.cancel()
        idleJob?.cancel()
        scope.launch { unload() }
    }

    /**
     * Runs one prompt and streams the answer into [onText] (the full text so far).
     * One request at a time; the model stays loaded for a minute in case of a follow-up.
     */
    suspend fun ask(system: String, user: String, onText: (String) -> Unit): String {
        idleJob?.cancel()
        try {
            return lock.withLock {
                running = currentCoroutineContext()[Job]
                when (active) {
                    AiEngine.BuiltIn -> {
                        val m = gemini ?: Generation.getClient().also { gemini = it }
                        loaded = true
                        val sb = StringBuilder()
                        m.generateContentStream("$system\n\n$user").collect { r ->
                            sb.append(r.candidates.firstOrNull()?.text.orEmpty())
                            withContext(Dispatchers.Main) { onText(sb.toString()) }
                        }
                        sb.toString()
                    }
                    AiEngine.Dhaal -> withContext(Dispatchers.IO) {
                        val engine = llm ?: LlmInference.createFromOptions(
                            context,
                            LlmInference.LlmInferenceOptions.builder()
                                .setModelPath(modelFile.absolutePath)
                                .setMaxTokens(1280)
                                .setMaxTopK(40)
                                .build(),
                        ).also { llm = it }
                        loaded = true
                        // Qwen's (and SmolLM's) chat format.
                        val prompt = "<|im_start|>system\n$system<|im_end|>\n<|im_start|>user\n$user<|im_end|>\n<|im_start|>assistant\n"
                        val sb = StringBuilder()
                        // One session per answer, so a stopped answer really stops working.
                        val session = LlmInferenceSession.createFromOptions(
                            engine, LlmInferenceSession.LlmInferenceSessionOptions.builder().setTopK(40).build(),
                        )
                        var future: java.util.concurrent.Future<String>? = null
                        try {
                            session.addQueryChunk(prompt)
                            suspendCancellableCoroutine { cont ->
                                val f = session.generateResponseAsync { partial, done ->
                                    sb.append(partial)
                                    scope.launch { onText(sb.toString().removeSuffix("<|im_end|>")) }
                                    if (done && cont.isActive) cont.resume(Unit)
                                }
                                future = f
                                f.addListener({ runCatching { f.get() }.exceptionOrNull()?.let { if (cont.isActive) cont.resumeWithException(it) } }, Runnable::run)
                                cont.invokeOnCancellation { runCatching { session.cancelGenerateResponseAsync() } }
                            }
                        } finally {
                            // A stopped answer: let the engine finish stopping before the session goes.
                            runCatching { future?.get(10, java.util.concurrent.TimeUnit.SECONDS) }
                            runCatching { session.close() }
                        }
                        sb.toString().removeSuffix("<|im_end|>").trim()
                    }
                    else -> throw IllegalStateException("AI is off")
                }
            }
        } finally {
            running = null
            scheduleIdleUnload()
        }
    }

    companion object {
        /** False with Settings → AI → Off: no button of it shows. Read without waking the AI itself. */
        private var shown by mutableStateOf<Boolean?>(null)
        fun on(context: Context): Boolean = shown ?: (context.getSharedPreferences("ai", Context.MODE_PRIVATE).getString("engine", "") != AiEngine.Off.name).also { shown = it }
        /** A finished model file is at least this big (a broken download is smaller). */
        const val MIN_MODEL_BYTES = 100_000_000L
        /** The model leaves RAM this long after the last answer. */
        const val IDLE_UNLOAD_MS = 60_000L
    }
}

/**
 * Dhaal's downloadable models, both from Google's litert-community on Hugging Face (not gated)
 * in MediaPipe's .task format, both Apache-2.0, both using the ChatML prompt format.
 */
enum class DhaalModel(val label: String, val detail: String, val file: String, val url: String, val mb: Int) {
    Standard(
        "Standard", "Qwen2.5 0.5B · best answers",
        "qwen2.5-0.5b-instruct-q8.task",
        "https://huggingface.co/litert-community/Qwen2.5-0.5B-Instruct/resolve/main/Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
        521,
    ),
    Lite(
        "Lite", "SmolLM 135M · a third of the size and RAM, faster, simpler answers",
        "smollm-135m-instruct-q8.task",
        "https://huggingface.co/litert-community/SmolLM-135M-Instruct/resolve/main/SmolLM-135M-Instruct_multi-prefill-seq_q8_ekv1280.task",
        159,
    ),
}
