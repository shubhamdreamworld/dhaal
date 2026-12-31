package app.dhaal.ui

import android.content.Intent
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import app.dhaal.browser.PendingPrompt
import app.dhaal.shareOut
import kotlinx.coroutines.delay
import org.mozilla.geckoview.GeckoSession.PromptDelegate.DateTimePrompt
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.IsoFields
import java.util.Locale

/**
 * What a page asks the user: message boxes, sign-in, lists, dates, colours, sharing, permissions.
 * The browser and the PDF screen both show it. [host] is the site on the screen; a page can put any
 * words in a message box, so the box says whose words they are.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnginePrompt(p: PendingPrompt, host: String, onFiles: (PendingPrompt.File) -> Unit = { it.cancel() }, done: () -> Unit) {
    val context = LocalContext.current
    when (p) {
        is PendingPrompt.Alert -> SaysBox(p, host, onDismiss = { p.ok(); done() }) { close -> TextButton(onClick = { close(); p.ok(); done() }) { Text("OK") } }
        is PendingPrompt.Confirm -> SaysBox(p, host, onDismiss = { p.cancel(); done() }) { close ->
            TextButton(onClick = { close(); p.answer(false); done() }) { Text("Cancel") }
            TextButton(onClick = { close(); p.answer(true); done() }) { Text("OK") }
        }
        is PendingPrompt.Text -> {
            var text by remember(p) { mutableStateOf(p.default) }
            SaysBox(p, host, onDismiss = { p.cancel(); done() }, field = { OutlinedTextField(text, { text = it }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) }) { close ->
                TextButton(onClick = { close(); p.cancel(); done() }) { Text("Cancel") }
                TextButton(onClick = { close(); p.answer(text); done() }) { Text("OK") }
            }
        }
        is PendingPrompt.Auth -> {
            var user by remember(p) { mutableStateOf("") }
            var pass by remember(p) { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { p.cancel(); done() },
                title = { Text("Sign in to ${hostOf(p.host)}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        p.message?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        OutlinedTextField(user, { user = it }, label = { Text("Username") }, singleLine = true)
                        OutlinedTextField(pass, { pass = it }, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                    }
                },
                confirmButton = { TextButton(onClick = { p.answer(user, pass); done() }) { Text("Sign in") } },
                dismissButton = { TextButton(onClick = { p.cancel(); done() }) { Text("Cancel") } },
            )
        }
        is PendingPrompt.Choice -> ChoiceSheet(p, done)
        is PendingPrompt.File -> LaunchedEffect(p) { onFiles(p); done() }
        is PendingPrompt.Folder -> AlertDialog(
            onDismissRequest = { p.cancel(); done() },
            title = { Text("Upload this folder?") },
            text = { Text("Every file in ${if (p.name.isBlank()) "it" else "“${p.name}”"} goes to ${host.ifEmpty { "this site" }}.") },
            confirmButton = { TextButton(onClick = { p.answer(true); done() }) { Text("Upload") } },
            dismissButton = { TextButton(onClick = { p.cancel(); done() }) { Text("Cancel") } },
        )
        is PendingPrompt.DateTime -> DateTimeDialog(p, done)
        is PendingPrompt.Color -> ColorSheet(p, done)
        is PendingPrompt.Share -> LaunchedEffect(p) {
            val words = listOfNotNull(p.text?.takeIf { it.isNotBlank() }, p.uri?.takeIf { it.isNotBlank() }).joinToString("\n")
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, words)
            p.title?.takeIf { it.isNotBlank() }?.let { send.putExtra(Intent.EXTRA_SUBJECT, it).putExtra(Intent.EXTRA_TITLE, it) }
            p.done(context.shareOut(send))
            done()
        }
        is PendingPrompt.Popup -> PopupNote(p, done)
        is PendingPrompt.LeavePage -> AlertDialog(
            onDismissRequest = { p.answer(false); done() },
            title = { Text("Leave this page?") },
            text = { Text("Changes you made may not be saved.") },
            confirmButton = { TextButton(onClick = { p.answer(true); done() }) { Text("Leave") } },
            dismissButton = { TextButton(onClick = { p.answer(false); done() }) { Text("Stay") } },
        )
        is PendingPrompt.Repost -> AlertDialog(
            onDismissRequest = { p.answer(false); done() },
            title = { Text("Send the form again?") },
            text = { Text("This page needs data you entered earlier. Sending it again may repeat an action, like a payment.") },
            confirmButton = { TextButton(onClick = { p.answer(true); done() }) { Text("Resend") } },
            dismissButton = { TextButton(onClick = { p.answer(false); done() }) { Text("Cancel") } },
        )
        is PendingPrompt.Permission -> DhaalSheet(onDismissRequest = { p.cancel(); done() }) {
            var camera by remember(p) { mutableStateOf(p.camera) }
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
                Text("${p.host.ifEmpty { "This site" }} wants to ${p.what}", style = MaterialTheme.typography.titleMedium)
                p.note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp)) }
                if (p.cameras.size > 1) Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    p.cameras.forEachIndexed { i, name -> FilterChip(selected = camera == i, onClick = { camera = i }, label = { Text(name) }) }
                }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = { p.answer(false); done() }, modifier = Modifier.weight(1f)) { Text("Block") }
                    Button(onClick = { p.answer(true, camera); done() }, modifier = Modifier.weight(1f)) { Text("Allow") }
                }
            }
        }
        is PendingPrompt.SaveApp -> AlertDialog(
            onDismissRequest = { p.cancel(); done() },
            title = { Text("Download an app?") },
            text = { Text("“${p.name}” from ${p.host.ifEmpty { "this site" }} can install an app on your phone. Apps from websites are a common way to get a virus. Keep it only if you trust the site.") },
            confirmButton = { TextButton(onClick = { p.go(); done() }) { Text("Download") } },
            dismissButton = { TextButton(onClick = { p.cancel(); done() }) { Text("Cancel") } },
        )
        is PendingPrompt.Slow -> AlertDialog(
            onDismissRequest = { p.cancel(); done() },
            title = { Text("This page is not responding") },
            text = { Text("Something on ${p.host} has kept it busy for a while. Wait a little longer, or stop it; the page may then work only partly.") },
            confirmButton = { TextButton(onClick = { p.say(true); done() }) { Text("Stop it") } },
            dismissButton = { TextButton(onClick = { p.cancel(); done() }) { Text("Wait") } },
        )
        is PendingPrompt.LinkMenu -> Unit // the browser's own ([PromptHost])
    }
}

/** alert(), confirm() and prompt(): whose words they are, and a way out when they don't stop. */
@Composable
private fun SaysBox(p: PendingPrompt.Says, host: String, onDismiss: () -> Unit, field: @Composable () -> Unit = {}, buttons: @Composable (close: () -> Unit) -> Unit) {
    var stop by remember(p) { mutableStateOf(false) }
    val close = { if (stop) p.hush() }
    AlertDialog(
        onDismissRequest = { close(); onDismiss() },
        title = { Text(p.title?.takeIf { it.isNotBlank() } ?: if (host.isEmpty()) "This page says" else "$host says", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                Text(p.message.orEmpty(), Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()))
                field()
                if (p.nags) Row(Modifier.fillMaxWidth().clickable(role = Role.Checkbox) { stop = !stop }.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(stop, null)
                    Spacer(Modifier.width(10.dp))
                    Text("Don't let this page show more messages", style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = { buttons(close) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChoiceSheet(p: PendingPrompt.Choice, done: () -> Unit) {
    val chosen = remember(p) { mutableStateListOf<String>().apply { addAll(p.items.filter { it.selected }.map { it.id }) } }
    DhaalSheet(onDismissRequest = { p.cancel(); done() }) {
        p.title?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) }
        val list = androidx.compose.foundation.lazy.rememberLazyListState((p.items.indexOfFirst { it.selected } - 2).coerceAtLeast(0))
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 480.dp), state = list) {
            items(p.items, key = { it.id + it.label }) { item ->
                if (item.separator && !item.enabled) {
                    Text(item.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                } else {
                    val on = if (p.multiple) item.id in chosen else item.selected
                    Row(
                        Modifier.fillMaxWidth().semantics { selected = on }.clickable(enabled = item.enabled) {
                            if (p.multiple) { if (item.id in chosen) chosen.remove(item.id) else chosen.add(item.id) } else { p.pick(listOf(item.id)); done() }
                        }.padding(horizontal = 24.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (p.multiple) { Checkbox(on, null); Spacer(Modifier.width(12.dp)) }
                        Text(
                            item.label, style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                            color = if (item.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        )
                    }
                }
            }
        }
        // Under the list, not at its end: with a long list it was out of sight.
        if (p.multiple) Button(onClick = { p.pick(chosen.toList()); done() }, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) { Text("Done") }
        Spacer(Modifier.navigationBarsPadding())
    }
}

/** Dates and times the way the page wants them written, picked on Android's own calendar and clock. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateTimeDialog(p: PendingPrompt.DateTime, done: () -> Unit) {
    val leave = { p.cancel(); done() }
    val clear: @Composable () -> Unit = { if (!p.value.isNullOrEmpty()) TextButton(onClick = { p.answer(""); done() }) { Text("Clear") } }
    val start = remember(p) { dayIn(p.value) }
    val from = remember(p) { dayIn(p.min) }
    val to = remember(p) { dayIn(p.max, last = true) }
    if (p.type == DateTimePrompt.Type.MONTH) {
        MonthDialog(YearMonth.from(start ?: today(from, to)), from?.let(YearMonth::from), to?.let(YearMonth::from), leave, clear) { p.answer(it.toString()); done() }
        return
    }
    val withTime = p.type == DateTimePrompt.Type.TIME || p.type == DateTimePrompt.Type.DATETIME_LOCAL
    var day by remember(p) { mutableStateOf<LocalDate?>(null) }
    if (p.type != DateTimePrompt.Type.TIME && day == null) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = start?.millis(),
            initialDisplayedMonthMillis = (start ?: today(from, to)).withDayOfMonth(1).millis(),
            yearRange = (from?.year ?: 1900)..(to?.year ?: 2100).coerceAtLeast(from?.year ?: 1900),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis.day().let { (from == null || it >= from) && (to == null || it <= to) }
                override fun isSelectableYear(year: Int) = (from == null || year >= from.year) && (to == null || year <= to.year)
            },
        )
        DatePickerDialog(
            onDismissRequest = leave,
            confirmButton = {
                TextButton(enabled = state.selectedDateMillis != null, onClick = {
                    val d = state.selectedDateMillis!!.day()
                    when (p.type) {
                        DateTimePrompt.Type.DATETIME_LOCAL -> day = d
                        DateTimePrompt.Type.WEEK -> { p.answer("%04d-W%02d".format(Locale.ROOT, d.get(IsoFields.WEEK_BASED_YEAR), d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR))); done() }
                        else -> { p.answer(d.toString()); done() }
                    }
                }) { Text(if (withTime) "Next" else "OK") }
            },
            dismissButton = { clear(); TextButton(onClick = leave) { Text("Cancel") } },
        ) {
            DatePicker(
                state, modifier = Modifier.weight(1f, fill = false),
                title = { Text(if (p.type == DateTimePrompt.Type.WEEK) "Pick a day in the week you want" else "Pick a date", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 24.dp, top = 16.dp)) },
            )
        }
        return
    }
    val at = remember(p) { runCatching { LocalTime.parse(p.value.orEmpty().substringAfter('T')) }.getOrNull() ?: LocalTime.now() }
    val clock = rememberTimePickerState(at.hour, at.minute, is24Hour = DateFormat.is24HourFormat(LocalContext.current))
    TimePickerDialog(
        onDismissRequest = leave, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Pick a time", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(bottom = 16.dp)) },
        confirmButton = {
            TextButton(onClick = {
                val time = "%02d:%02d".format(Locale.ROOT, clock.hour, clock.minute)
                p.answer(day?.let { "${it}T$time" } ?: time); done()
            }) { Text("OK") }
        },
        dismissButton = { if (day == null) clear(); TextButton(onClick = { if (day != null) day = null else leave() }) { Text(if (day != null) "Back" else "Cancel") } },
    ) { TimePicker(clock) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonthDialog(start: YearMonth, from: YearMonth?, to: YearMonth?, leave: () -> Unit, clear: @Composable () -> Unit, onPick: (YearMonth) -> Unit) {
    var month by remember { mutableStateOf(start) }
    fun ok(m: YearMonth) = (from == null || m >= from) && (to == null || m <= to)
    AlertDialog(
        onDismissRequest = leave,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${month.year}", Modifier.weight(1f))
                IconButton(onClick = { month = month.minusYears(1) }, enabled = from == null || month.year > from.year) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "The year before") }
                IconButton(onClick = { month = month.plusYears(1) }, enabled = to == null || month.year < to.year) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "The year after") }
            }
        },
        text = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 4) {
                for (i in 1..12) {
                    val m = month.withMonth(i)
                    FilterChip(selected = m == month, onClick = { month = m }, enabled = ok(m), label = { Text(m.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())) })
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(month) }, enabled = ok(month)) { Text("OK") } },
        dismissButton = { Row { clear(); TextButton(onClick = leave) { Text("Cancel") } } },
    )
}

private fun LocalDate.millis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
private fun Long.day(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()
private fun today(from: LocalDate?, to: LocalDate?): LocalDate = LocalDate.now().let { if (from != null && it < from) from else if (to != null && it > to) to else it }

/** The day in "2026-12-31", "2026-12-31T09:30", "2026-12" or "2026-W53"; of a month or a week the first one, or the [last]. */
internal fun dayIn(value: String?, last: Boolean = false): LocalDate? {
    if (value.isNullOrEmpty()) return null
    return runCatching {
        when {
            "W" in value -> LocalDate.parse("$value-${if (last) 7 else 1}", DateTimeFormatter.ISO_WEEK_DATE)
            "T" in value -> LocalDateTime.parse(value).toLocalDate()
            value.count { it == '-' } == 1 -> YearMonth.parse(value).let { if (last) it.atEndOfMonth() else it.atDay(1) }
            else -> LocalDate.parse(value)
        }
    }.getOrNull()
}

/** <input type="color">: the page's own suggestions or a simple palette, and three sliders for any other. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ColorSheet(p: PendingPrompt.Color, done: () -> Unit) {
    val hsv = remember(p) { FloatArray(3).also { android.graphics.Color.colorToHSV(runCatching { android.graphics.Color.parseColor(p.value) }.getOrDefault(android.graphics.Color.BLACK), it) } }
    var hue by remember(p) { mutableFloatStateOf(hsv[0]) }
    var sat by remember(p) { mutableFloatStateOf(hsv[1]) }
    var light by remember(p) { mutableFloatStateOf(hsv[2]) }
    val color = android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, light))
    val hex = "#%06x".format(Locale.ROOT, color and 0xFFFFFF)
    DhaalSheet(onDismissRequest = { p.cancel(); done() }) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).background(Color(color), RoundedCornerShape(12.dp)).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp)))
                Spacer(Modifier.width(16.dp))
                Column { Text("Pick a colour", style = MaterialTheme.typography.titleMedium); Text(hex, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            FlowRow(Modifier.padding(vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                p.offered.ifEmpty { PALETTE }.take(24).forEach { c ->
                    val rgb = runCatching { android.graphics.Color.parseColor(c) }.getOrNull() ?: return@forEach
                    val on = rgb and 0xFFFFFF == color and 0xFFFFFF
                    Box(
                        Modifier.size(44.dp).background(Color(rgb), CircleShape)
                            .border(if (on) 3.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape)
                            .semantics { contentDescription = c; selected = on }
                            .clickable(role = Role.RadioButton) { FloatArray(3).also { android.graphics.Color.colorToHSV(rgb, it) }.let { hue = it[0]; sat = it[1]; light = it[2] } },
                    )
                }
            }
            for ((name, value, set) in listOf(Triple("Colour", hue / 360f) { v: Float -> hue = v * 360f }, Triple("Strength", sat) { v: Float -> sat = v }, Triple("Brightness", light) { v: Float -> light = v })) {
                Text(name, style = MaterialTheme.typography.labelLarge)
                Slider(value.coerceIn(0f, 1f), set, Modifier.semantics { contentDescription = name })
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { p.cancel(); done() }, modifier = Modifier.weight(1f)) { Text("Cancel") }
                Button(onClick = { p.pick(hex); done() }, modifier = Modifier.weight(1f)) { Text("Use it") }
            }
        }
    }
}
private val PALETTE = listOf("#000000", "#5f6368", "#ffffff", "#d93025", "#e8710a", "#f9ab00", "#1e8e3e", "#12b5cb", "#1a73e8", "#8430ce", "#e52592", "#795548")

/** A note at the bottom for a few seconds; the page goes on without its window unless it is opened. */
@Composable
private fun PopupNote(p: PendingPrompt.Popup, done: () -> Unit) {
    // Longer for those who need it (Android's "time to take action"; TalkBack).
    val wait = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(8_000, containsText = true, containsControls = true) ?: 8_000
    LaunchedEffect(p) { delay(wait); p.cancel(); done() }
    Popup(alignment = Alignment.BottomCenter) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = RoundedCornerShape(16.dp), shadowElevation = 6.dp,
            modifier = Modifier.navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 84.dp),
        ) {
            Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Pop-up blocked" + (p.uri?.let(::hostOf)?.takeIf { it.isNotBlank() && it != "about:blank" }?.let { ": $it" } ?: ""), Modifier.weight(1f, fill = false), maxLines = 2, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { p.open(); done() }) { Text("Open") }
                IconButton(onClick = { p.cancel(); done() }) { Icon(Icons.Rounded.Close, "Close") }
            }
        }
    }
}
