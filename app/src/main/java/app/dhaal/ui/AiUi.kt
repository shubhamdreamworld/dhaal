package app.dhaal.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.dhaal.ai.AiEngine
import app.dhaal.ai.AiPrompt
import app.dhaal.ai.AiPrompts
import app.dhaal.ai.AiState
import app.dhaal.ai.AiTask
import app.dhaal.ai.DhaalAi
import app.dhaal.ai.PageReader
import app.dhaal.browser.Tab
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The sparkle button's sheet: on-device AI for the current page, your tabs, or any question. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AiSheet(ai: DhaalAi, tab: Tab?, allTabs: List<Tab>, startTask: AiTask? = null, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    var answer by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var lastTask by remember { mutableStateOf<AiTask?>(null) }
    var question by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    val onPage = tab != null && !tab.isNewTab && tab.url.startsWith("http")

    fun run(task: AiTask, q: String = "") {
        job?.cancel()
        lastTask = task
        answer = ""
        working = true
        job = scope.launch {
            runCatching {
                val prompt: AiPrompt = when {
                    task == AiTask.TidyTabs -> AiPrompts.tidyTabs(allTabs.filter { !it.isNewTab }.map { it.title.ifBlank { it.displayHost } to it.displayHost })
                    task.needsPage -> {
                        val page = PageReader.read(tab!!, ai.pageBudget)
                            ?: error("Couldn't read this page yet. Wait for it to finish loading and try again.")
                        if (page.text.isBlank()) error("This page has no readable text.")
                        AiPrompts.page(task, page.title, page.url, page.text, q)
                    }
                    else -> AiPrompts.chat(q)
                }
                ai.ask(prompt.system, prompt.user) { answer = it }
            }.onFailure { e -> if (e !is kotlinx.coroutines.CancellationException) answer = "⚠ ${e.message ?: "Something went wrong"}" }
            working = false
        }
    }

    androidx.compose.runtime.LaunchedEffect(ai.state, startTask) {
        if (ai.state == AiState.Ready && startTask != null && lastTask == null) run(startTask)
    }

    ModalBottomSheet(onDismissRequest = { job?.cancel(); onDismiss() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp).imePadding()) {
            // Header
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(Brush.linearGradient(listOf(scheme.primary, scheme.tertiary))), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Dhaal AI", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        "On your phone · " + when (ai.active) { AiEngine.BuiltIn -> "Gemini Nano"; AiEngine.Dhaal -> "Dhaal model"; else -> "off" } + " · nothing is sent anywhere",
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))

            when (ai.state) {
                AiState.Ready -> {
                    if (onPage) {
                        Text("This page", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(AiTask.Summary, AiTask.KeyPoints, AiTask.Explain, AiTask.ScamCheck, AiTask.TranslateHindi).forEach { t ->
                                AssistChip(onClick = { run(t) }, label = { Text(t.label) }, enabled = !working)
                            }
                        }
                    }
                    if (allTabs.count { !it.isNewTab } >= 3) {
                        AssistChip(onClick = { run(AiTask.TidyTabs) }, label = { Text("Tidy my ${allTabs.count { !it.isNewTab }} tabs") }, enabled = !working)
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        question, { question = it },
                        Modifier.fillMaxWidth(),
                        placeholder = { Text(if (onPage) "Ask about this page…" else "Ask anything…") },
                        shape = RoundedCornerShape(20.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { if (question.isNotBlank()) run(if (onPage) AiTask.Ask else AiTask.Chat, question) }),
                        trailingIcon = {
                            if (working) IconButton(onClick = { job?.cancel(); working = false }) { Icon(Icons.Rounded.Stop, "Stop") }
                            else IconButton(onClick = { if (question.isNotBlank()) run(if (onPage) AiTask.Ask else AiTask.Chat, question) }) { Icon(Icons.AutoMirrored.Rounded.Send, "Ask") }
                        },
                    )
                    if (onPage) Text(
                        "Questions here are answered from this page. For general questions, open a new tab.",
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                    )
                    if (answer.isNotEmpty() || working) {
                        Spacer(Modifier.height(14.dp))
                        AnswerCard(answer, working, lastTask, context)
                    }
                }
                else -> AiSetup(ai)
            }
        }
    }
}

@Composable
private fun AnswerCard(answer: String, working: Boolean, task: AiTask?, context: Context) {
    val scheme = MaterialTheme.colorScheme
    // Scam check answers start with a verdict: colour the card by it.
    val verdict = when {
        task != AiTask.ScamCheck -> null
        answer.startsWith("LIKELY SCAM", true) -> Color(0xFFFF5370)
        answer.startsWith("BE CAREFUL", true) -> Color(0xFFFFB547)
        answer.startsWith("LOOKS SAFE", true) -> Color(0xFF39D98A)
        else -> null
    }
    Column(
        Modifier.fillMaxWidth().animateContentSize().clip(RoundedCornerShape(20.dp))
            .background(scheme.surfaceContainerHigh)
            .border(1.dp, verdict ?: scheme.primary.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
            .padding(16.dp),
    ) {
        if (working && answer.isEmpty()) {
            Text("Thinking on your phone…", color = scheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            Text(answer, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
            if (!working) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                IconButton(onClick = {
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Dhaal AI", answer))
                    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                }) { Icon(Icons.Rounded.ContentCopy, "Copy", Modifier.size(18.dp)) }
            }
        }
    }
    Text("AI can be wrong. Check important facts.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp, start = 4.dp))
}

/** Getting AI ready: built-in model, one-time download, or unavailable. */
@Composable
fun AiSetup(ai: DhaalAi) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(scheme.surfaceContainerHigh).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when (ai.state) {
            AiState.Checking -> { Text("Checking this phone's AI…"); LinearProgressIndicator(Modifier.fillMaxWidth()) }
            AiState.NeedsDownload -> {
                if (ai.active == AiEngine.BuiltIn) {
                    Text("Your phone has Google's built-in AI (Gemini Nano).", fontWeight = FontWeight.SemiBold)
                    Text("Android needs to fetch it once. After that it works offline.", color = scheme.onSurfaceVariant)
                } else {
                    Text("Get Dhaal's AI model", fontWeight = FontWeight.SemiBold)
                    Text(
                        "A one-time ${app.dhaal.ai.DhaalAi.MODEL_MB} MB download (use Wi-Fi). After that, summaries, questions and scam checks run fully on your phone, even offline.",
                        color = scheme.onSurfaceVariant,
                    )
                }
                Button(onClick = { ai.download() }) { Icon(Icons.Rounded.Download, null); Spacer(Modifier.width(8.dp)); Text("Download") }
            }
            AiState.Downloading -> {
                Text("Downloading AI model… ${(ai.downloadProgress * 100).toInt()}%", fontWeight = FontWeight.SemiBold)
                LinearProgressIndicator(progress = { ai.downloadProgress }, modifier = Modifier.fillMaxWidth())
                Text("You can keep browsing. It continues in the background.", color = scheme.onSurfaceVariant)
            }
            AiState.Unavailable -> Text("The built-in AI isn't available on this phone. Choose \"Dhaal AI model\" in Settings → AI.", color = scheme.onSurfaceVariant)
            AiState.Off -> {
                Text("Dhaal AI is off.", fontWeight = FontWeight.SemiBold)
                Button(onClick = { ai.choose(AiEngine.Auto) }) { Text("Turn on") }
            }
            AiState.Ready -> Unit
        }
    }
}

/** Settings → AI. */
@Composable
fun AiSettings(ai: DhaalAi) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Everything runs on your phone. Nothing you ask, and no page you read, is sent anywhere.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        val builtIn = when (ai.builtInStatus) {
            null -> "checking…"
            com.google.mlkit.genai.common.FeatureStatus.UNAVAILABLE -> "not on this phone"
            com.google.mlkit.genai.common.FeatureStatus.AVAILABLE -> "ready"
            else -> "available (needs a one-time fetch by Android)"
        }
        AiEngine.entries.forEach { e ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).then(Modifier).padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.material3.RadioButton(ai.engine == e, { ai.choose(e) })
                Column {
                    Text(e.label)
                    val sub = when (e) {
                        AiEngine.Auto -> "Uses the phone's built-in AI when it has one, otherwise Dhaal's model"
                        AiEngine.BuiltIn -> "Gemini Nano: $builtIn"
                        AiEngine.Dhaal -> "Qwen2.5 0.5B, ${DhaalAi.MODEL_MB} MB" + if (ai.modelSizeMb > 0) " · downloaded" else ""
                        AiEngine.Off -> "Hide all AI features"
                    }
                    Text(sub, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
        }
        if (ai.modelSizeMb > 0) androidx.compose.material3.TextButton(onClick = { ai.deleteModel() }) { Text("Delete Dhaal's model (${ai.modelSizeMb} MB)") }
        if (ai.state != AiState.Ready && ai.state != AiState.Off) AiSetup(ai)
    }
}

