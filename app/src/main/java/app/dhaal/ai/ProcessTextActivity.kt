package app.dhaal.ai

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.dhaal.DhaalApp
import app.dhaal.ui.AiSetup
import app.dhaal.ui.DhaalTheme
import kotlinx.coroutines.launch

/**
 * "Dhaal AI" in Android's text-selection menu (in Dhaal and in other apps): explain, summarize,
 * translate or improve the selected text, on the phone. "Improve writing" can replace the text
 * in editable fields.
 */
class ProcessTextActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString().orEmpty().take(4000)
        val readOnly = intent.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        if (text.isBlank()) { finish(); return }
        val app = application as DhaalApp
        val ai = app.ai

        setContent {
            DhaalTheme(app.prefs.value.theme, false) {
                val scope = rememberCoroutineScope()
                var answer by remember { mutableStateOf("") }
                var working by remember { mutableStateOf(false) }
                var task by remember { mutableStateOf<AiTask?>(null) }
                fun run(t: AiTask) {
                    task = t; answer = ""; working = true
                    scope.launch {
                        runCatching {
                            val p = AiPrompts.selection(t, text)
                            ai.ask(p.system, p.user) { answer = it }
                        }.onFailure { answer = "⚠ ${it.message}" }
                        working = false
                    }
                }
                ModalBottomSheet(onDismissRequest = { finish() }) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
                        Text("Dhaal AI", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("“${text.take(140)}${if (text.length > 140) "…" else ""}”", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(12.dp))
                        if (ai.state != AiState.Ready) {
                            AiSetup(ai)
                        } else {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(AiTask.Explain, AiTask.Summary, AiTask.Improve, AiTask.TranslateHindi).forEach { t ->
                                    AssistChip(onClick = { run(t) }, label = { Text(if (t == AiTask.TranslateHindi) "Hindi" else t.label) }, enabled = !working)
                                }
                            }
                            if (working || answer.isNotEmpty()) {
                                Spacer(Modifier.height(12.dp))
                                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(16.dp)) {
                                    if (answer.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth()) else Text(answer)
                                }
                                // Editable text: hand the rewrite back to the app it came from.
                                if (!working && !readOnly && answer.isNotBlank() && (task == AiTask.Improve || task == AiTask.TranslateHindi)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        TextButton(onClick = {
                                            setResult(RESULT_OK, Intent().putExtra(Intent.EXTRA_PROCESS_TEXT, answer.trim().trim('"')))
                                            finish()
                                        }) { Text("Replace text") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
