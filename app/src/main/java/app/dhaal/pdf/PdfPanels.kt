package app.dhaal.pdf

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** A whole-screen panel over the PDF: a title, a way out, one main button. */
@Composable
internal fun Full(title: String, action: String, enabled: Boolean, onClose: () -> Unit, onAction: () -> Unit, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onClose)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Close without changing anything") }
                Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
                Button(onClick = onAction, enabled = enabled, modifier = Modifier.padding(end = 8.dp)) { Text(action) }
            }
            content()
        }
    }
}

/** Reorder, turn, delete and take out pages. Nothing changes until Done; then it is one step to undo. */
@Composable
fun PagesPanel(a: PdfActivity, onClose: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val picks = remember { mutableStateListOf<PagePick>().apply { addAll(List(a.pages) { PagePick(it) }) } }
    // By original page, so a choice stays with its page as pages move.
    val chosen = remember { mutableStateListOf<Int>() }
    val changed = picks.size != a.pages || picks.withIndex().any { (i, p) -> p.index != i || p.turn != 0 }
    Full(if (chosen.isEmpty()) "Pages" else "${chosen.size} chosen", "Done", changed && picks.isNotEmpty(), onClose, { onClose(); a.arrange(picks.toList()) }) {
        LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.weight(1f), contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(picks, key = { _, p -> p.index }) { at, p ->
                val on = p.index in chosen
                Column(
                    Modifier.animateItem().clip(RoundedCornerShape(16.dp)).background(if (on) scheme.primary else scheme.surfaceContainerHigh)
                        .clickable(role = Role.Checkbox) { if (on) chosen -= p.index else chosen += p.index }.padding(8.dp)
                        .semantics(mergeDescendants = true) { contentDescription = "Page ${at + 1}"; selected = on },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val pic by produceState<Bitmap?>(null, p.index) { value = a.thumbnail(p.index, 320) }
                    Box(Modifier.fillMaxWidth().aspectRatio(0.8f).clip(RoundedCornerShape(8.dp)).background(scheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                        pic?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize().padding(4.dp).rotate(p.turn.toFloat()), contentScale = ContentScale.Fit) }
                        if (on) Icon(Icons.Rounded.CheckCircle, null, tint = scheme.primary, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).background(scheme.onPrimary, RoundedCornerShape(50)))
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("${at + 1}", style = MaterialTheme.typography.labelLarge, color = if (on) scheme.onPrimary else scheme.onSurface)
                }
            }
        }
        if (chosen.isEmpty()) Text("Tap pages to choose them.", color = scheme.onSurfaceVariant, modifier = Modifier.padding(20.dp))
        else Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            fun move(step: Int) {
                // Chosen pages keep their order and stop at the ends.
                val order = if (step < 0) picks.indices else picks.indices.reversed()
                for (i in order) {
                    val to = i + step
                    if (picks[i].index in chosen && to in picks.indices && picks[to].index !in chosen) picks.add(to, picks.removeAt(i))
                }
            }
            PageAction(Icons.AutoMirrored.Rounded.ArrowBack, "Earlier") { move(-1) }
            PageAction(Icons.AutoMirrored.Rounded.ArrowForward, "Later") { move(1) }
            PageAction(Icons.AutoMirrored.Rounded.RotateRight, "Turn") { picks.indices.forEach { i -> if (picks[i].index in chosen) picks[i] = picks[i].copy(turn = (picks[i].turn + 90) % 360) } }
            PageAction(Icons.Rounded.SaveAlt, "Save apart") { val take = picks.filter { it.index in chosen }.map { it.index }; onClose(); a.extract(take) }
            PageAction(Icons.Rounded.Delete, "Delete", enabled = chosen.size < picks.size) { picks.removeAll { it.index in chosen }; chosen.clear() }
        }
    }
}

@Composable
private fun PageAction(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.4f)
    Column(Modifier.clip(RoundedCornerShape(16.dp)).clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 8.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = ink); Spacer(Modifier.height(4.dp)); Text(label, style = MaterialTheme.typography.labelMedium, color = ink)
    }
}

/** Draw your signature (or use the one you kept), then put it where it goes on the page you were reading. */
@Composable
fun SignPanel(a: PdfActivity, onClose: () -> Unit) {
    var signature by remember { mutableStateOf<Bitmap?>(null) }
    var kept by remember { mutableStateOf(a.keptSignature()) }
    val s = signature; val k = kept
    when {
        s != null -> PlaceSignature(a, s, onClose)
        k != null -> Full("Your signature", "Use it", true, onClose, { signature = k }) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Image(k.asImageBitmap(), "The signature you kept", Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(24.dp)).background(Color.White).padding(24.dp), contentScale = ContentScale.Fit)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { kept = null }) { Text("Draw a new one") }
                    TextButton(onClick = { a.keepSignature(null); kept = null }) { Text("Forget this one") }
                }
            }
        }
        else -> DrawSignature(!a.private, onClose) { b, keep -> if (keep) a.keepSignature(b); signature = b }
    }
}

@Composable
private fun DrawSignature(mayKeep: Boolean, onClose: () -> Unit, onDone: (Bitmap, Boolean) -> Unit) {
    var keep by remember { mutableStateOf(false) }
    val lines = remember { mutableStateListOf<List<Offset>>() }
    var now by remember { mutableStateOf<List<Offset>>(emptyList()) }
    val pen = with(LocalDensity.current) { 3.5.dp.toPx() }
    val ink = Color(0xFF10204A)
    fun path(l: List<Offset>) = Path().apply { l.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }; if (l.size == 1) lineTo(l[0].x + 0.5f, l[0].y) }
    Full("Your signature", "Next", lines.isNotEmpty(), onClose, {
        val all = lines.flatten()
        val left = all.minOf { it.x } - pen; val top = all.minOf { it.y } - pen
        val w = (all.maxOf { it.x } + pen - left).coerceAtLeast(pen * 4); val h = (all.maxOf { it.y } + pen - top).coerceAtLeast(pen * 4)
        val b = Bitmap.createBitmap(w.roundToInt(), h.roundToInt(), Bitmap.Config.ARGB_8888)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF10204A.toInt(); strokeWidth = pen; style = android.graphics.Paint.Style.STROKE
            strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND
        }
        val c = android.graphics.Canvas(b).apply { translate(-left, -top) }
        lines.forEach { l -> c.drawPath(android.graphics.Path().apply { l.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }; if (l.size == 1) lineTo(l[0].x + 0.5f, l[0].y) }, paint) }
        onDone(b, keep)
    }) {
        Column(Modifier.padding(16.dp)) {
            Text("Sign with your finger in the white box.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            Canvas(
                Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(24.dp)).background(Color.White).semantics { contentDescription = "Signature box" }
                    .pointerInput(Unit) {
                        detectDragGestures(onDragStart = { now = listOf(it) }, onDragEnd = { if (now.isNotEmpty()) lines += now; now = emptyList() }, onDragCancel = { now = emptyList() }) { ch, _ ->
                            ch.consume(); now = now + ch.position
                        }
                    },
            ) { (lines + listOf(now)).filter { it.isNotEmpty() }.forEach { drawPath(path(it), ink, style = Stroke(pen, cap = StrokeCap.Round, join = StrokeJoin.Round)) } }
            TextButton(onClick = { lines.clear() }, enabled = lines.isNotEmpty()) { Text("Start again") }
            if (mayKeep) Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(18.dp)).toggleable(keep, role = Role.Switch) { keep = it }.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Keep it for next time", style = MaterialTheme.typography.titleSmall)
                    Text("Only in Dhaal on this phone. You can make it forget.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(keep, null)
            }
        }
    }
}

@Composable
private fun PlaceSignature(a: PdfActivity, sig: Bitmap, onClose: () -> Unit) {
    val page = remember { a.page }
    val paper by produceState<Bitmap?>(null, page) { value = a.thumbnail(page, 1400) }
    var w by remember { mutableFloatStateOf(0.35f) }
    var cx by remember { mutableFloatStateOf(0.68f) }
    var cy by remember { mutableFloatStateOf(0.82f) }
    val p = paper
    Full("Place it on page ${page + 1}", "Sign", p != null, onClose, {
        val high = w * p!!.width * sig.height / sig.width / p.height
        onClose()
        a.sign(page, sig, cx - w / 2, cy - high / 2, w)
    }) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
            if (p == null) { Text("Opening the page…"); return@BoxWithConstraints }
            val k = minOf(constraints.maxWidth.toFloat() / p.width, constraints.maxHeight.toFloat() / p.height)
            val pw = p.width * k; val ph = p.height * k
            val d = LocalDensity.current
            Box(Modifier.size(with(d) { pw.toDp() }, with(d) { ph.toDp() }).background(Color.White)) {
                Image(p.asImageBitmap(), "The page", Modifier.fillMaxSize())
                val sw = w * pw; val sh = sw * sig.height / sig.width
                Image(
                    sig.asImageBitmap(), "Your signature. Drag it into place",
                    Modifier.offset { IntOffset((cx * pw - sw / 2).roundToInt(), (cy * ph - sh / 2).roundToInt()) }.size(with(d) { sw.toDp() }, with(d) { sh.toDp() })
                        .border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp))
                        .pointerInput(pw, ph) { detectDragGestures { ch, drag -> ch.consume(); cx = (cx + drag.x / pw).coerceIn(0f, 1f); cy = (cy + drag.y / ph).coerceIn(0f, 1f) } },
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Size", fontWeight = FontWeight.Medium); Spacer(Modifier.width(16.dp))
            Slider(w, { w = it }, valueRange = 0.1f..0.8f, modifier = Modifier.semantics { contentDescription = "Signature size" })
        }
    }
}
