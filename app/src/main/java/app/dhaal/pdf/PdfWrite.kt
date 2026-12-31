package app.dhaal.pdf

import android.graphics.Bitmap
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private enum class Nib(val label: String) { Pen("Pen"), Marker("Marker"), Words("Text"), Eraser("Erase") }

private val INKS = listOf("Black" to 0x202124, "Blue" to 0x1565C0, "Red" to 0xD32F2F, "Green" to 0x2E7D32)
private val MARKER_INKS = listOf("Yellow" to 0xFFD54F, "Green" to 0x81C784, "Blue" to 0x64B5F6, "Pink" to 0xF48FB1)
private val SIZES = listOf("Small", "Medium", "Large")
private val PEN = listOf(0.002f, 0.004f, 0.0085f)          // parts of the page's width
private val MARKER = listOf(0.0135f, 0.0235f, 0.037f)
private val LETTERS = listOf(0.017f, 0.023f, 0.035f)       // a line of words: parts of the page's height

/**
 * Write or draw on the page you were reading: a pen, a marker, and typed words (for forms that
 * have no boxes to type in). One finger draws, two zoom. Nothing changes until Done.
 */
@Composable
fun WritePanel(a: PdfActivity, onClose: () -> Unit) {
    val page = remember { a.page }
    val paper by produceState<Bitmap?>(null, page) { value = a.thumbnail(page, 2200) }
    val items = remember { mutableStateListOf<Any>() } // PenLine and PageWords, in the order they were made
    val past = remember { mutableStateListOf<List<Any>>() } // as it was before each change, for Undo
    val changing = { past += items.toList(); if (past.size > 100) past.removeAt(0) }
    var nib by remember { mutableStateOf(Nib.Pen) }
    var ink by remember { mutableIntStateOf(INKS[0].second) }
    var size by remember { mutableIntStateOf(1) }
    var newAt by remember { mutableStateOf<Offset?>(null) } // new words go here (parts of the page)
    var editing by remember { mutableStateOf<PageWords?>(null) }
    var leaving by remember { mutableStateOf(false) }
    val close = { if (items.isEmpty()) onClose() else leaving = true }

    Full("Write on page ${page + 1}", "Done", items.isNotEmpty(), close, {
        onClose()
        a.write(page, items.filterIsInstance<PenLine>(), items.filterIsInstance<PageWords>())
    }) {
        PageAndTools({
            Box(it.padding(horizontal = 12.dp).clipToBounds(), contentAlignment = Alignment.Center) {
                val p = paper
                if (p == null) Text("Opening the page…")
                // Words that are tapped show their own colour and size, so changing the spelling changes nothing else.
                else Paper(p, items, nib, ink, size, changing, onWords = { at -> newAt = at }, onEdit = { w -> editing = w; ink = w.rgb; size = LETTERS.indexOf(w.size).coerceAtLeast(0) })
            }
        }) { m, beside ->
            Column(m.padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val nibs = @Composable { Nib.entries.forEach { n ->
                        FilterChip(
                            selected = nib == n, label = { Text(n.label) }, modifier = Modifier.heightIn(min = 48.dp),
                            onClick = {
                                // The marker has pale colours of its own: keep the same place in the row.
                                val old = if (nib == Nib.Marker) MARKER_INKS else INKS; val new = if (n == Nib.Marker) MARKER_INKS else INKS
                                if (old !== new) ink = new[old.indexOfFirst { it.second == ink }.coerceAtLeast(0)].second
                                nib = n
                            },
                        )
                    } }
                    if (beside) FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) { nibs() }
                    else Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { nibs() }
                    IconButton(onClick = { past.removeLastOrNull()?.let { items.clear(); items.addAll(it) } }, enabled = past.isNotEmpty()) { Icon(Icons.AutoMirrored.Rounded.Undo, "Undo") }
                }
                // The eraser needs no colour; the space stays, or the page would jump.
                if (nib == Nib.Eraser) Spacer(Modifier.height(48.dp)) else FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = if (beside) Arrangement.Start else Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                    (if (nib == Nib.Marker) MARKER_INKS else INKS).forEach { (name, rgb) -> Dot(name, ink == rgb, Color(0xFF000000 or rgb.toLong()), 28) { ink = rgb } }
                    if (!beside) Box(Modifier.size(1.dp, 28.dp).background(MaterialTheme.colorScheme.outlineVariant))
                    SIZES.forEachIndexed { i, name -> Dot(name, size == i, MaterialTheme.colorScheme.onSurface, 8 + 7 * i) { size = i } }
                }
                Text(
                    when (nib) {
                        Nib.Words -> "Tap where the words go. Drag words to move them, tap them to change them."
                        Nib.Eraser -> "Rub over what you drew or wrote here to take it away."
                        else -> "Draw with one finger. Two fingers zoom and move the page."
                    },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, minLines = 2,
                )
            }
        }
    }

    val today = remember { SimpleDateFormat("dd/MM/yyyy", Locale.ENGLISH).format(Date()) }
    newAt?.let { at ->
        AskDialog("Write on the page", "Words", "Add", lines = 4, hints = listOf(today, "✓"), onDismiss = { newAt = null }) { t ->
            // The tap is where the first letter stands; words begun near the right edge still fit.
            changing()
            items += PageWords(t.trimEnd(), at.x.coerceIn(0f, 0.95f), (at.y - LETTERS[size] / 2).coerceIn(0f, 0.98f), LETTERS[size], ink)
            newAt = null
        }
    }
    editing?.let { w ->
        AskDialog("Change the words", "Words", "Change", lines = 4, start = w.text, other = "Remove" to { changing(); items.remove(w); editing = null }, onDismiss = { editing = null }) { t ->
            changing()
            val i = items.indexOf(w); if (i >= 0) items[i] = w.copy(text = t.trimEnd(), rgb = ink, size = LETTERS[size])
            editing = null
        }
    }
    if (leaving) AlertDialog(
        onDismissRequest = { leaving = false }, title = { Text("Throw this away?") }, text = { Text("What you wrote on this page hasn't been added yet.") },
        confirmButton = { TextButton(onClick = { leaving = false }) { Text("Keep writing") } }, dismissButton = { TextButton(onClick = onClose) { Text("Throw away") } },
    )
}

/** A round choice, 48 dp to touch: a colour, or how thick. */
@Composable
internal fun Dot(name: String, on: Boolean, color: Color, wide: Int, onClick: () -> Unit) = Box(
    Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.RadioButton, onClick = onClick).semantics { contentDescription = name; selected = on },
    contentAlignment = Alignment.Center,
) {
    if (on) Box(Modifier.size(42.dp).border(2.dp, MaterialTheme.colorScheme.primary, CircleShape))
    // A thin edge, or black ink would vanish on the dark bar.
    Box(Modifier.size(wide.dp).clip(CircleShape).background(color).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
}

@Composable
private fun Paper(p: Bitmap, items: MutableList<Any>, nib: Nib, ink: Int, size: Int, changing: () -> Unit, onWords: (Offset) -> Unit, onEdit: (PageWords) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val image = remember(p) { p.asImageBitmap() }
    val k = minOf(constraints.maxWidth.toFloat() / p.width, constraints.maxHeight.toFloat() / p.height)
    val pw = p.width * k; val ph = p.height * k
    val left = (constraints.maxWidth - pw) / 2; val top = (constraints.maxHeight - ph) / 2
    var zoom by remember { mutableFloatStateOf(1f) }
    var shift by remember { mutableStateOf(Offset.Zero) }
    var now by remember { mutableStateOf<List<Offset>>(emptyList()) }
    // The finger's code runs on while the choices below the page change.
    val tool by rememberUpdatedState(nib); val color by rememberUpdatedState(ink); val step by rememberUpdatedState(size)
    val words by rememberUpdatedState(onWords); val edit by rememberUpdatedState(onEdit)
    fun part(o: Offset) = Offset((o.x - left - shift.x) / zoom / pw, (o.y - top - shift.y) / zoom / ph)
    fun line(l: List<Offset>) = PenLine(FloatArray(l.size * 2) { i -> if (i % 2 == 0) l[i / 2].x else l[i / 2].y }, (if (tool == Nib.Marker) MARKER else PEN)[step], color, tool == Nib.Marker)
    fun wordsAt(o: Offset) = items.filterIsInstance<PageWords>().lastOrNull { w ->
        val near = 12f / ph
        o.x * pw in (w.x * pw - 24)..(w.x * pw + wide(w, ph) + 24) && o.y in (w.y - near)..(w.y + w.size * w.text.lines().size + near)
    }
    /** Drawn lines and words under the finger at [o]. */
    fun under(o: Offset): List<Any> = listOfNotNull(wordsAt(o)) + items.filterIsInstance<PenLine>().filter { l ->
        val near = maxOf(l.width * pw / 2, 14f / zoom)
        (0 until l.xy.size / 2).any { i ->
            val j = minOf(i + 1, l.xy.size / 2 - 1)
            apart(Offset(o.x * pw, o.y * ph), Offset(l.xy[2 * i] * pw, l.xy[2 * i + 1] * ph), Offset(l.xy[2 * j] * pw, l.xy[2 * j + 1] * ph)) <= near
        }
    }
    Canvas(
        Modifier.fillMaxSize().semantics { contentDescription = "The page"; onClick("Write in the middle of the page") { onWords(Offset(0.3f, 0.5f)); true } }
            .pointerInput(pw, ph) {
                awaitEachGesture {
                    val first = awaitFirstDown(requireUnconsumed = false)
                    val start = part(first.position)
                    var held = if (tool == Nib.Words) wordsAt(start) else null
                    var zooming = false; var moved = false; var rubbed = false
                    val draws = tool == Nib.Pen || tool == Nib.Marker
                    if (draws) now = listOf(start)
                    fun rub(at: Offset) {
                        val gone = under(at)
                        if (gone.isEmpty()) return
                        if (!rubbed) { rubbed = true; changing() }
                        items.removeAll(gone)
                    }
                    do {
                        val e = awaitPointerEvent()
                        if (e.changes.count { it.pressed } > 1) {
                            zooming = true; now = emptyList()
                            val c = e.calculateCentroid(); val z = (zoom * e.calculateZoom()).coerceIn(1f, 6f)
                            if (c != Offset.Unspecified) {
                                // What is between the fingers stays between them; the page never leaves its place.
                                val at = c - Offset(left, top)
                                val s = at - (at - shift) * (z / zoom) + e.calculatePan()
                                zoom = z
                                shift = Offset(s.x.coerceIn(pw - pw * z, 0f), s.y.coerceIn(ph - ph * z, 0f))
                            }
                        } else if (!zooming) {
                            val ch = e.changes.first { it.id == first.id || e.changes.size == 1 }
                            if (!moved && (ch.position - first.position).getDistance() > viewConfiguration.touchSlop) { moved = true; if (held != null) changing() }
                            val w = held
                            if (w != null && moved) {
                                val d = Offset((ch.position.x - ch.previousPosition.x) / zoom / pw, (ch.position.y - ch.previousPosition.y) / zoom / ph)
                                val i = items.indexOf(w)
                                if (i >= 0) held = w.copy(x = (w.x + d.x).coerceIn(0f, 0.98f), y = (w.y + d.y).coerceIn(0f, 0.98f)).also { items[i] = it }
                            } else if (tool == Nib.Eraser) {
                                (ch.historical.map { it.position } + ch.position).forEach { rub(part(it)) }
                            } else if (w == null && draws && ch.pressed) {
                                // Every point the screen measured, not only the last of each frame: fast curves stay round.
                                now = now + ch.historical.map { part(it.position) } + part(ch.position)
                            }
                        }
                        e.changes.forEach { it.consume() }
                    } while (e.changes.any { it.pressed })
                    if (!zooming) {
                        val w = held
                        when {
                            draws -> if (now.isNotEmpty()) { changing(); items += line(now) }
                            tool == Nib.Eraser -> Unit
                            moved -> Unit
                            w != null -> edit(w)
                            start.x in 0f..1f && start.y in 0f..1f -> words(start)
                        }
                    }
                    now = emptyList()
                }
            },
    ) {
        withTransform({ translate(left + shift.x, top + shift.y); scale(zoom, zoom, Offset.Zero) }) {
            drawImage(image, dstOffset = IntOffset.Zero, dstSize = IntSize(pw.roundToInt(), ph.roundToInt()))
            items.forEach { if (it is PenLine) pen(it, pw, ph) else if (it is PageWords) letters(it, pw, ph) }
            if (now.isNotEmpty()) pen(line(now), pw, ph)
        }
    }
}

/** How far [p] is from the line between [a] and [b]. */
private fun apart(p: Offset, a: Offset, b: Offset): Float {
    val d = b - a; val long = d.getDistanceSquared()
    val t = if (long == 0f) 0f else (((p.x - a.x) * d.x + (p.y - a.y) * d.y) / long).coerceIn(0f, 1f)
    return (p - (a + d * t)).getDistance()
}

/** As [PdfTools.write] will draw it: curves through the middles of the steps. */
private fun DrawScope.pen(l: PenLine, pw: Float, ph: Float) {
    val path = curve(List(l.xy.size / 2) { i -> Offset(l.xy[2 * i] * pw, l.xy[2 * i + 1] * ph) })
    drawPath(path, Color(0xFF000000 or l.rgb.toLong()).copy(alpha = if (l.marker) 0.4f else 1f), style = Stroke(l.width * pw, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** A line through the middles of the steps: round, not cornered. One place alone is a dot. */
internal fun curve(l: List<Offset>) = Path().apply {
    moveTo(l[0].x, l[0].y)
    if (l.size == 1) lineTo(l[0].x + 0.5f, l[0].y)
    for (i in 1 until l.size) if (i == l.lastIndex) quadraticTo(l[i].x, l[i].y, l[i].x, l[i].y) else quadraticTo(l[i].x, l[i].y, (l[i].x + l[i + 1].x) / 2, (l[i].y + l[i + 1].y) / 2)
}

private fun paint(w: PageWords, ph: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = w.size * ph * 0.8f; color = 0xFF000000.toInt() or w.rgb }
private fun wide(w: PageWords, ph: Float) = paint(w, ph).let { p -> w.text.lines().maxOf { p.measureText(it) } }
private fun DrawScope.letters(w: PageWords, pw: Float, ph: Float) {
    val p = paint(w, ph); val high = w.size * ph
    w.text.lines().forEachIndexed { i, t -> drawContext.canvas.nativeCanvas.drawText(t, w.x * pw, w.y * ph + high * (i + 0.78f), p) }
}
