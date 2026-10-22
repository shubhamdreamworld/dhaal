package app.dhaal.ai

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.google.mediapipe.tasks.genai.llminference.LlmInference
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

    private val modelDir get() = File(context.getExternalFilesDir(null), "models").apply { mkdirs() }
    private val modelFile get() = File(modelDir, MODEL_FILE)

    init { refresh() }

    fun choose(e: AiEngine) {
        engine = e
        sp.edit { putString("engine", e.name) }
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
                else -> when {
                    modelFile.length() > 100_000_000 -> AiState.Ready
                    sp.getLong("downloadId", -1) >= 0 -> { watchDownload(); AiState.Downloading }
                    else -> AiState.NeedsDownload
                }
            }
        }
    }

    // ---- getting the model -----------------------------------------------------------------

    /** Built-in: asks Android to fetch Gemini Nano. Dhaal: downloads the model file once. */
    fun download() {
        when (active) {
            AiEngine.BuiltIn -> scope.launch {
                state = AiState.Downloading
                var total = 1L
                runCatching {
                    gemini!!.download().collect { s ->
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
                val req = DownloadManager.Request(Uri.parse(MODEL_URL))
                    .setTitle("Dhaal AI model")
                    .setDescription("One-time download, then AI works offline")
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                    .setDestinationUri(Uri.fromFile(File(modelDir, "$MODEL_FILE.part")))
                val id = context.getSystemService(DownloadManager::class.java).enqueue(req)
                sp.edit { putLong("downloadId", id) }
                state = AiState.Downloading
                watchDownload()
            }
            else -> Unit
        }
    }

    private var watching = false
    private fun watchDownload() {
        if (watching) return
        watching = true
        scope.launch {
            val dm = context.getSystemService(DownloadManager::class.java)
            while (true) {
                val id = sp.getLong("downloadId", -1)
                if (id < 0) break
                val (status, done, total) = withContext(Dispatchers.IO) {
                    dm.query(DownloadManager.Query().setFilterById(id))?.use { c ->
                        if (!c.moveToFirst()) Triple(DownloadManager.STATUS_FAILED, 0L, 1L)
                        else Triple(
                            c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                            c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
                            c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)).coerceAtLeast(1),
                        )
                    } ?: Triple(DownloadManager.STATUS_FAILED, 0L, 1L)
                }
                downloadProgress = done.toFloat() / total
                if (status == DownloadManager.STATUS_SUCCESSFUL) {
                    withContext(Dispatchers.IO) { File(modelDir, "$MODEL_FILE.part").renameTo(modelFile) }
                    sp.edit { remove("downloadId") }
                    state = AiState.Ready
                    break
                }
                if (status == DownloadManager.STATUS_FAILED) {
                    sp.edit { remove("downloadId") }
                    state = AiState.NeedsDownload
                    break
                }
                delay(1000)
            }
            watching = false
        }
    }

    fun deleteModel() {
        llm?.close(); llm = null
        modelFile.delete()
        refresh()
    }

    val modelSizeMb get() = if (modelFile.exists()) modelFile.length() / 1_048_576 else 0

    /** How much page text fits: Gemini Nano has a bigger context than the small model. */
    val pageBudget get() = if (active == AiEngine.BuiltIn) 7000 else 2600

    // ---- asking ----------------------------------------------------------------------------

    /**
     * Runs one prompt and streams the answer into [onText] (the full text so far).
     * One request at a time; the model stays loaded for the next one.
     */
    suspend fun ask(system: String, user: String, onText: (String) -> Unit): String = lock.withLock {
        when (active) {
            AiEngine.BuiltIn -> {
                val m = gemini ?: Generation.getClient().also { gemini = it }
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
                // Qwen's chat format.
                val prompt = "<|im_start|>system\n$system<|im_end|>\n<|im_start|>user\n$user<|im_end|>\n<|im_start|>assistant\n"
                val sb = StringBuilder()
                suspendCancellableCoroutine { cont ->
                    val f = engine.generateResponseAsync(prompt) { partial, done ->
                        sb.append(partial)
                        scope.launch { onText(sb.toString().removeSuffix("<|im_end|>")) }
                        if (done && cont.isActive) cont.resume(Unit)
                    }
                    f.addListener({ runCatching { f.get() }.exceptionOrNull()?.let { if (cont.isActive) cont.resumeWithException(it) } }, Runnable::run)
                }
                sb.toString().removeSuffix("<|im_end|>").trim()
            }
            else -> throw IllegalStateException("AI is off")
        }
    }

    companion object {
        const val MODEL_FILE = "qwen2.5-0.5b-instruct-q8.task"
        const val MODEL_URL = "https://huggingface.co/litert-community/Qwen2.5-0.5B-Instruct/resolve/main/Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task"
        const val MODEL_MB = 521
    }
}
