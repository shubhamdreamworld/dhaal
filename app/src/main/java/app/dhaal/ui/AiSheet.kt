package app.dhaal.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ShortText
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.FormatListBulleted
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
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

private enum class SheetStop { Peek, Half, Full }

/**
 * Dhaal AI as a sheet over the page: drag it between peek, half and full. The page behind is
 * a blurred snapshot (RenderEffect, Android 12+) or simply dimmed on older phones.
 * Answers stream in word by word into a TL;DR card with copy, share and redo.
 */
@Composable
fun AiSheet(
    ai: DhaalAi,
    tab: Tab?,
    allTabs: List<Tab>,
    startTask: AiTask? = null,
    startQuestion: String? = null,
    backdrop: Bitmap? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val scheme = MaterialTheme.colorScheme
    var answer by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var lastTask by remember { mutableStateOf<AiTask?>(null) }
    var lastQuestion by remember { mutableStateOf("") }
    var question by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    val onPage = tab != null && !tab.isNewTab && tab.url.startsWith("http")
    val openTabs = allTabs.count { !it.isNewTab }

    fun run(task: AiTask, q: String = "") {
        job?.cancel()
        lastTask = task
        lastQuestion = q
        answer = ""
        working = true
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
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
    fun ask() {
        keyboard?.hide(); focusManager.clearFocus()
        val q = question.trim()
        if (q.isEmpty()) return
        question = ""
        run(if (onPage) AiTask.Ask else AiTask.Chat, q)
    }
    fun close() { job?.cancel(); onDismiss() }

    // Opened with a question or task: put the keyboard away so the answer has room.
    LaunchedEffect(Unit) { if (startQuestion != null || startTask != null) { keyboard?.hide(); focusManager.clearFocus() } }
    LaunchedEffect(ai.state, startTask, startQuestion) {
        if (ai.state == AiState.Ready && lastTask == null) {
            when {
                startQuestion != null -> run(AiTask.Chat, startQuestion)
                startTask != null -> run(startTask)
            }
        }
    }
    BackHandler { close() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val h = constraints.maxHeight.toFloat()
        val fullY = h * 0.07f
        val halfY = h * 0.40f
        val peekY = (h - with(density) { 330.dp.toPx() }).coerceAtLeast(halfY)
        fun yOf(stop: SheetStop) = when (stop) { SheetStop.Peek -> peekY; SheetStop.Half -> halfY; SheetStop.Full -> fullY }
        val y = remember { Animatable(h) }
        val sheetSpring = spring<Float>(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow)
        fun snap(stop: SheetStop) = scope.launch { y.animateTo(yOf(stop), sheetSpring) }
        val busy = answer.isNotEmpty() || working || startTask != null || startQuestion != null
        LaunchedEffect(Unit) { y.animateTo(yOf(if (busy) SheetStop.Half else SheetStop.Peek), sheetSpring) }
        // An answer needs room: grow from peek to half as soon as one starts.
        LaunchedEffect(working) { if (working && y.targetValue > halfY + 1f) snap(SheetStop.Half) }
        // A long answer used to be cut off at half height until you dragged the sheet up. Now
        // the sheet grows to full height as soon as the answer no longer fits, and the text
        // follows the newest words (unless you scrolled up to read).
        val bodyScroll = rememberScrollState()
        LaunchedEffect(bodyScroll) {
            var lastMax = 0
            snapshotFlow { bodyScroll.maxValue }.collect { max ->
                val following = bodyScroll.value >= lastMax - 24
                lastMax = max
                if (!working || max <= 0) return@collect
                if (y.targetValue > fullY + 1f && !y.isRunning) snap(SheetStop.Full)
                if (following) bodyScroll.scrollTo(max)
            }
        }

        // ---- the page behind: blurred snapshot (12+) or a plain dim ----
        val shown = ((h - y.value) / (h - peekY).coerceAtLeast(1f)).coerceIn(0f, 1f)
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { alpha = shown }
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { close() }
                .semantics { contentDescription = "Close Dhaal AI" },
        ) {
            if (backdrop != null && Build.VERSION.SDK_INT >= 31) {
                // Lined up with the page (which starts under the status bar), then frosted.
                Box(Modifier.fillMaxSize().background(scheme.background)) {
                    Image(backdrop.asImageBitmap(), null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize().statusBarsPadding().blur(10.dp))
                }
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.38f)))
            } else {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)))
            }
        }

        // ---- the sheet ----
        val sheetH = with(density) { (h - y.value).coerceAtLeast(0f).toDp() }
        val drag = rememberDraggableState { d -> scope.launch { y.snapTo((y.value + d).coerceIn(fullY, h)) } }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(sheetH)
                .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                .background(scheme.surfaceContainerLow)
                .border(1.dp, Brush.verticalGradient(listOf(Nova.Accent.copy(alpha = 0.45f), Color.Transparent)), RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                .imePadding(),
        ) { CompositionLocalProvider(LocalContentColor provides scheme.onSurface) {
            // Handle + header: drag here to move the sheet between its stops.
            Column(
                Modifier.fillMaxWidth().draggable(
                    drag, Orientation.Vertical,
                    onDragStopped = { v ->
                        val cur = y.value
                        when {
                            cur > peekY + 90 || (v > 2500 && cur >= peekY - 10) -> close()
                            else -> {
                                val stops = SheetStop.entries
                                val target = if (kotlin.math.abs(v) > 900) {
                                    if (v > 0) stops.filter { yOf(it) > cur }.minByOrNull { yOf(it) } ?: SheetStop.Peek
                                    else stops.filter { yOf(it) < cur }.maxByOrNull { yOf(it) } ?: SheetStop.Full
                                } else stops.minBy { kotlin.math.abs(yOf(it) - cur) }
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                snap(target)
                            }
                        }
                    },
                ),
            ) {
                Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(width = 40.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(scheme.onSurfaceVariant.copy(alpha = 0.5f)))
                }
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    AiMark(working)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Dhaal AI", style = MaterialTheme.typography.titleLarge)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Lock, null, tint = Nova.Green, modifier = Modifier.size(12.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "On this phone · " + when (ai.active) { AiEngine.BuiltIn -> "Gemini Nano"; AiEngine.Dhaal -> "Dhaal model"; else -> "off" },
                                style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                    IconButton(onClick = { close() }) { Icon(Icons.Rounded.Close, "Close Dhaal AI") }
                }
                if (onPage) Text(
                    "Reading: " + tab!!.title.ifBlank { tab.displayHost },
                    style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp),
                )
                // Context chips.
                if (ai.state == AiState.Ready) Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (onPage) {
                        AiChip(Icons.Rounded.ShortText, "Summarize", lastTask == AiTask.Summary) { run(AiTask.Summary) }
                        AiChip(Icons.Rounded.FormatListBulleted, "Key points", lastTask == AiTask.KeyPoints) { run(AiTask.KeyPoints) }
                        AiChip(Icons.Rounded.Lightbulb, "Explain", lastTask == AiTask.Explain) { run(AiTask.Explain) }
                        AiChip(Icons.Rounded.GppMaybe, "Is this a scam?", lastTask == AiTask.ScamCheck) { run(AiTask.ScamCheck) }
                        AiChip(Icons.Rounded.Translate, "हिंदी", lastTask == AiTask.TranslateHindi) { run(AiTask.TranslateHindi) }
                    }
                    if (openTabs >= 3) AiChip(Icons.Rounded.ViewAgenda, "Tidy my $openTabs tabs", lastTask == AiTask.TidyTabs) { run(AiTask.TidyTabs) }
                    if (!onPage && openTabs < 3) {
                        AiChip(Icons.Rounded.Lightbulb, "Explain an idea", false) { question = "Explain simply: " }
                        AiChip(Icons.Rounded.Translate, "Translate to Hindi", false) { question = "Translate to Hindi: " }
                    }
                }
            }

            // Body: setup, or the answer.
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(bodyScroll).padding(horizontal = 16.dp),
            ) {
                if (ai.state != AiState.Ready) {
                    Spacer(Modifier.height(4.dp))
                    AiSetup(ai)
                } else if (answer.isNotEmpty() || working) {
                    if (lastQuestion.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Text(
                                lastQuestion, style = MaterialTheme.typography.bodyMedium, color = scheme.onPrimaryContainer,
                                modifier = Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp)).background(scheme.primaryContainer).padding(horizontal = 14.dp, vertical = 10.dp),
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    AnswerCard(answer, working, lastTask, onCopy = {
                        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Dhaal AI", answer))
                        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                    }, onShare = {
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, answer), null))
                    }, onRedo = { lastTask?.let { run(it, lastQuestion) } })
                } else {
                    Text(
                        if (onPage) "Pick a chip, or ask anything about this page. It never leaves your phone."
                        else "Ask anything. Answers are made on your phone, even offline.",
                        style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                    )
                }
                Spacer(Modifier.height(12.dp))
            }

            // Prompt box, pinned to the bottom of the sheet (above the keyboard).
            if (ai.state == AiState.Ready) Row(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp)
                    .clip(RoundedCornerShape(26.dp)).background(scheme.surfaceContainerHighest)
                    .border(1.dp, Brush.horizontalGradient(listOf(Nova.Accent.copy(alpha = 0.55f), scheme.outlineVariant)), RoundedCornerShape(26.dp))
                    .padding(start = 18.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f).padding(vertical = 14.dp)) {
                    if (question.isEmpty()) Text(if (onPage) "Ask about this page…" else "Ask anything…", color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                    BasicTextField(
                        // Enter sends (a hardware or IME newline never ends up in the question).
                        question, { v -> if (v.endsWith('\n')) { question = v.trim(); ask() } else question = v },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
                        cursorBrush = SolidColor(Nova.Accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { ask() }),
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) snap(SheetStop.Full) }
                            .semantics { contentDescription = if (onPage) "Ask about this page" else "Ask anything" },
                    )
                }
                if (working) IconButton(onClick = { job?.cancel(); working = false }) { Icon(Icons.Rounded.Stop, "Stop") }
                else Box(
                    Modifier.size(48.dp).clip(CircleShape).background(if (question.isBlank()) Color.Transparent else Nova.Accent).clickable { ask() },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.AutoMirrored.Rounded.Send, "Ask", tint = if (question.isBlank()) scheme.onSurfaceVariant else Color.White) }
            }
        } }
    }
}

/** The AI's mark: a gradient orb that slowly turns while it is thinking. */
@Composable
private fun AiMark(working: Boolean) {
    val scheme = MaterialTheme.colorScheme
    // Turns only while thinking (an idle infinite animation redrew every frame for nothing),
    // and the angle is read in the draw phase, so nothing recomposes per frame.
    val angle = if (working) rememberInfiniteTransition(label = "mark").animateFloat(0f, 360f, infiniteRepeatable(tween(2400)), label = "angle") else null
    Box(
        Modifier.size(40.dp).graphicsLayer { rotationZ = angle?.value ?: 0f }.clip(CircleShape)
            .background(Brush.sweepGradient(listOf(scheme.primary, scheme.tertiary, Nova.AccentSoft, scheme.primary))),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = -(angle?.value ?: 0f) }) }
}

@Composable
private fun AiChip(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.height(40.dp).clip(RoundedCornerShape(20.dp))
            .background(if (selected) Nova.Accent.copy(alpha = 0.28f) else scheme.surfaceContainerHigh)
            .border(1.dp, if (selected) Nova.Accent else scheme.outlineVariant, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (selected) Nova.AccentSoft else scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = scheme.onSurface)
    }
}

/** The answer as a TL;DR card: a label, the text (bullets and bold kept), a caret while it streams. */
@Composable
private fun AnswerCard(answer: String, working: Boolean, task: AiTask?, onCopy: () -> Unit, onShare: () -> Unit, onRedo: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    // Scam check answers start with a verdict: colour the card by it.
    val verdict: Pair<String, Color>? = when {
        task != AiTask.ScamCheck -> null
        answer.startsWith("LIKELY SCAM", true) -> "Likely scam" to Color(0xFFFF5370)
        answer.startsWith("BE CAREFUL", true) -> "Be careful" to Color(0xFFFFB547)
        answer.startsWith("LOOKS SAFE", true) -> "Looks safe" to Color(0xFF39D98A)
        else -> null
    }
    val accent = verdict?.second ?: Nova.Accent
    val label = when (task) {
        AiTask.Summary -> "TL;DR"
        AiTask.KeyPoints -> "Key points"
        AiTask.Explain -> "In simple words"
        AiTask.ScamCheck -> "Scam check"
        AiTask.TranslateHindi -> "हिंदी सार"
        AiTask.TidyTabs -> "Your tabs, tidied"
        AiTask.Ask -> "From this page"
        else -> "Answer"
    }
    Column(
        Modifier.fillMaxWidth().animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)).clip(RoundedCornerShape(24.dp))
            .background(Brush.verticalGradient(listOf(accent.copy(alpha = 0.16f), scheme.surfaceContainerHigh)))
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(24.dp))
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label.uppercase(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = accent)
            if (verdict != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    verdict.first, style = MaterialTheme.typography.labelLarge, color = Color(0xFF0B0D12),
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(verdict.second).padding(horizontal = 10.dp, vertical = 3.dp),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        if (working && answer.isEmpty()) {
            Text("Reading and thinking on your phone…", color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(Modifier.fillMaxWidth().clip(RoundedCornerShape(2.dp)), color = accent, trackColor = scheme.surfaceContainerHighest)
        } else {
            val text = if (verdict != null) answer.substringAfter('\n', "").trim().ifEmpty { answer } else answer
            FormattedAnswer(text, working, accent)
            AnimatedVisibility(!working, enter = fadeIn()) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    Text("AI can be wrong. Check important facts.", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    IconButton(onClick = onRedo) { Icon(Icons.Rounded.Refresh, "Ask again", Modifier.size(20.dp)) }
                    IconButton(onClick = onCopy) { Icon(Icons.Rounded.ContentCopy, "Copy answer", Modifier.size(20.dp)) }
                    IconButton(onClick = onShare) { Icon(Icons.Rounded.Share, "Share answer", Modifier.size(20.dp)) }
                }
            }
        }
    }
}

/**
 * Plain model text → paragraphs and bullet rows; **bold** kept; a caret while streaming.
 * The caret no longer blinks: blinking re-laid-out the whole answer every frame, even long
 * after it had finished.
 */
@Composable
private fun FormattedAnswer(text: String, streaming: Boolean, accent: Color) {
    val scheme = MaterialTheme.colorScheme
    val caretAlpha = 0.85f
    val lines = text.trim().lines().filter { it.isNotBlank() }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        lines.forEachIndexed { i, raw ->
            val line = raw.trim()
            val bullet = Regex("""^([-*•]|\d+[.)])\s+""").find(line)
            val body = if (bullet != null) line.substring(bullet.range.last + 1) else line
            val last = i == lines.lastIndex
            val styled = buildAnnotatedString {
                append(boldSpans(body))
                if (streaming && last) withStyle(SpanStyle(color = accent.copy(alpha = caretAlpha))) { append(" ▍") }
            }
            if (bullet != null) Row {
                val mark = bullet.value.trim()
                Text(if (mark.first().isDigit()) mark else "•", color = accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.width(24.dp))
                Text(styled, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
            } else Text(styled, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
        }
        if (lines.isEmpty() && streaming) Text("▍", color = accent.copy(alpha = caretAlpha))
    }
}

private fun boldSpans(s: String): AnnotatedString = buildAnnotatedString {
    val parts = s.split("**")
    parts.forEachIndexed { i, p -> if (i % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(p) } else append(p) }
}
