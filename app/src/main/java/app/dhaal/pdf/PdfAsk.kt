package app.dhaal.pdf

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.dhaal.ai.AiPrompts
import app.dhaal.ai.AiState
import app.dhaal.ai.AiTask
import app.dhaal.ui.AiSetup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Dhaal AI on the open PDF, from the page being read on: the same on-phone AI as for web pages. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AskPanel(a: PdfActivity) {
    val ai = a.ai
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var question by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    fun run(task: AiTask) {
        if (working) return
        working = true; answer = ""
        scope.launch {
            try {
                val text = a.words(ai.pageBudget)
                if (text.isBlank()) answer = "There are no words here for Dhaal AI to read: these pages are pictures."
                else AiPrompts.page(task, a.name, "a PDF file", text, question).let { p -> answer = ai.ask(p.system, p.user) { answer = it } }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { answer = "Dhaal AI couldn't answer: ${e.message ?: e}" } finally { working = false }
        }
    }
    Column(Modifier.imePadding().verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Dhaal AI", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        Text("About this PDF, from page ${a.page + 1} on. It works on your phone: nothing is sent.", color = scheme.onSurfaceVariant)
        if (ai.state != AiState.Ready) { AiSetup(ai); return@Column }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(AiTask.Summary, AiTask.KeyPoints, AiTask.Explain, AiTask.TranslateHindi).forEach { t ->
                AssistChip(onClick = { run(t) }, label = { Text(t.label) }, enabled = !working, modifier = Modifier.heightIn(min = 48.dp))
            }
        }
        OutlinedTextField(
            question, { question = it }, Modifier.fillMaxWidth(), maxLines = 3, shape = RoundedCornerShape(24.dp), placeholder = { Text("Ask about this PDF") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { if (question.isNotBlank()) run(AiTask.Ask) }),
            trailingIcon = { IconButton(onClick = { run(AiTask.Ask) }, enabled = question.isNotBlank() && !working) { Icon(Icons.AutoMirrored.Rounded.Send, "Ask") } },
        )
        if (working || answer.isNotEmpty()) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(scheme.surfaceContainerHighest).padding(16.dp)) {
            if (answer.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
            else SelectionContainer { Text(answer, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        }
    }
}
