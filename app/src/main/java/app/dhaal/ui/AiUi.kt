package app.dhaal.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.dhaal.R
import app.dhaal.ai.AiEngine
import app.dhaal.ai.AiPrompt
import app.dhaal.ai.AiPrompts
import app.dhaal.ai.AiState
import app.dhaal.ai.AiTask
import app.dhaal.ai.DhaalAi
import app.dhaal.ai.DhaalModel
import app.dhaal.ai.PageReader
import app.dhaal.browser.Tab
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Getting AI ready: built-in model, one-time download, or unavailable. */
@Composable
fun AiSetup(ai: DhaalAi) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(scheme.surfaceContainerHigh).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when (ai.state) {
            AiState.Checking -> { Text(stringResource(R.string.ai_checking)); LinearProgressIndicator(Modifier.fillMaxWidth()) }
            AiState.NeedsDownload -> {
                val partial = if (ai.active == AiEngine.BuiltIn) 0L else ai.partialMb
                if (ai.active == AiEngine.BuiltIn) {
                    Text(stringResource(R.string.ai_builtin_title), fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.ai_builtin_fetch), color = scheme.onSurfaceVariant)
                } else {
                    Text(stringResource(R.string.ai_get_model), fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.ai_get_model_detail, ai.model.mb), color = scheme.onSurfaceVariant)
                    if (ai.downloadViaTor) Text(stringResource(R.string.ai_download_via_tor), color = scheme.onSurfaceVariant)
                    if (ai.downloadError.isNotEmpty()) Text(ai.downloadError, color = scheme.error)
                }
                Button(onClick = { ai.download() }) {
                    Icon(Icons.Rounded.Download, null); Spacer(Modifier.width(8.dp))
                    Text(if (partial > 0) stringResource(R.string.ai_resume_from, partial) else stringResource(R.string.ai_download))
                }
            }
            AiState.Downloading -> {
                Text(stringResource(R.string.ai_downloading, (ai.downloadProgress * 100).toInt()), fontWeight = FontWeight.SemiBold)
                LinearProgressIndicator(progress = { ai.downloadProgress }, modifier = Modifier.fillMaxWidth())
                if (ai.active == AiEngine.Dhaal) {
                    Text(
                        if (ai.downloadViaTor) stringResource(R.string.ai_downloading_tor) else stringResource(R.string.ai_downloading_open),
                        color = scheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { ai.cancelDownload() }) { Icon(Icons.Rounded.Stop, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.ai_stop_download)) }
                } else {
                    Text(stringResource(R.string.ai_downloading_open), color = scheme.onSurfaceVariant)
                }
            }
            AiState.Unavailable -> Text(stringResource(R.string.ai_unavailable), color = scheme.onSurfaceVariant)
            AiState.Off -> {
                Text(stringResource(R.string.ai_off), fontWeight = FontWeight.SemiBold)
                Button(onClick = { ai.choose(AiEngine.Auto) }) { Text(stringResource(R.string.ai_turn_on)) }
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
        Text(stringResource(R.string.ai_settings_note), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        val builtIn = when (ai.builtInStatus) {
            null -> "checking…"
            com.google.mlkit.genai.common.FeatureStatus.UNAVAILABLE -> "not on this phone"
            com.google.mlkit.genai.common.FeatureStatus.AVAILABLE -> "ready"
            else -> "available (needs a one-time fetch by Android)"
        }
        AiEngine.entries.forEach { e ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { ai.choose(e) }.padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.material3.RadioButton(ai.engine == e, { ai.choose(e) })
                Column {
                    Text(e.label)
                    val sub = when (e) {
                        AiEngine.Auto -> "Uses the phone's built-in AI when it has one, otherwise Dhaal's model"
                        AiEngine.BuiltIn -> "Gemini Nano: $builtIn"
                        AiEngine.Dhaal -> "${ai.model.label}: ${ai.model.detail}, ${ai.model.mb} MB" + if (ai.modelSizeMb > 0) " · downloaded" else ""
                        AiEngine.Off -> "Hide all AI features"
                    }
                    Text(sub, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
        }
        // Which Dhaal model, and what each one takes on the phone. The model is in RAM only while
        // you use it (it is closed a minute after the last answer).
        if (ai.engine != AiEngine.Off && ai.engine != AiEngine.BuiltIn) {
            Spacer(Modifier.height(8.dp))
            Text("Dhaal model", style = MaterialTheme.typography.titleSmall)
            DhaalModel.entries.forEach { m ->
                val size = ai.sizeMb(m)
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { ai.chooseModel(m) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.RadioButton(ai.model == m, { ai.chooseModel(m) })
                    Column(Modifier.weight(1f)) {
                        Text(m.label + if (m == DhaalModel.Standard) " (default)" else "")
                        Text(
                            m.detail + " · " + if (size > 0) "$size MB on this phone" else "${m.mb} MB download",
                            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                        )
                    }
                    if (size > 0) TextButton(onClick = { ai.deleteModel(m) }) { Text("Delete") }
                }
            }
        }
        if (ai.state != AiState.Ready && ai.state != AiState.Off) AiSetup(ai)
    }
}

