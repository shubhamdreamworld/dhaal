package app.dhaal.pdf

import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.scrollBy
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
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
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

/** The page, and below it what is done to it. A phone held sideways has no height to spare: there it stands beside the page. */
@Composable
internal fun androidx.compose.foundation.layout.ColumnScope.PageAndTools(page: @Composable (Modifier) -> Unit, tools: @Composable (Modifier, beside: Boolean) -> Unit) {
    if (LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }) Row(Modifier.weight(1f)) {
        page(Modifier.weight(1f).fillMaxHeight())
        tools(Modifier.width(264.dp).fillMaxHeight().verticalScroll(rememberScrollState()), true)
    } else {
        page(Modifier.weight(1f).fillMaxWidth())
        tools(Modifier, false)
    }
}

/** Reorder, turn, delete and take out pages. Nothing changes until Done; then it is one step to undo. */
@Composable
fun PagesPanel(a: PdfActivity, onClose: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val picks = remember { mutableStateListOf<PagePick>().apply { addAll(List(a.pages) { PagePick(it) }) } }
    // By original page, so a choice stays with its page as pages move.
    val chosen = remember { mutableStateListOf<Int>() }
    var byNumber by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    val changed = picks.size != a.pages || picks.withIndex().any { (i, p) -> p.index != i || p.turn != 0 }

    // A page that is held and moved: it follows the finger and the others make room.
    val grid = rememberLazyGridState()
    val haptic = LocalHapticFeedback.current
    var held by remember { mutableStateOf<Int?>(null) }
    var pull by remember { mutableStateOf(Offset.Zero) }  // how far the held page is from its place
    var finger by remember { mutableFloatStateOf(0f) }
    fun follow() {
        val seen = grid.layoutInfo.visibleItemsInfo
        val me = seen.firstOrNull { it.key == held } ?: return
        val from = picks.indexOfFirst { it.index == held }
        if (me.index != from) return // the last move isn't laid out yet
        val x = me.offset.x + me.size.width / 2 + pull.x; val y = me.offset.y + me.size.height / 2 + pull.y
        val over = seen.firstOrNull { it.key != held && x >= it.offset.x && x < it.offset.x + it.size.width && y >= it.offset.y && y < it.offset.y + it.size.height } ?: return
        // The grid holds on to its first page; without this it would scroll away with it.
        if (from == grid.firstVisibleItemIndex || over.index == grid.firstVisibleItemIndex) grid.requestScrollToItem(grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset)
        picks.add(over.index, picks.removeAt(from))
        pull += Offset((me.offset.x - over.offset.x).toFloat(), (me.offset.y - over.offset.y).toFloat())
        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
    }
    LaunchedEffect(held) { // at the top or bottom edge the pages scroll on
        while (held != null) {
            withFrameNanos { }
            val high = grid.layoutInfo.viewportSize.height; val edge = high / 7f
            val speed = if (finger < edge) (finger - edge) / 6 else if (finger > high - edge) (finger - high + edge) / 6 else 0f
            if (speed != 0f) { pull += Offset(0f, grid.scrollBy(speed)); follow() }
        }
    }

    Full(if (chosen.isEmpty()) "Pages" else "${chosen.size} chosen", "Done", changed && picks.isNotEmpty(), { if (changed) leaving = true else onClose() }, { onClose(); a.arrange(picks.toList()) }) {
        LazyVerticalGrid(
            GridCells.Adaptive(104.dp),
            Modifier.weight(1f).pointerInput(Unit) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { o ->
                        grid.layoutInfo.visibleItemsInfo.firstOrNull { o.x >= it.offset.x && o.x < it.offset.x + it.size.width && o.y - 12.dp.toPx() >= it.offset.y && o.y - 12.dp.toPx() < it.offset.y + it.size.height }?.let {
                            held = it.key as Int; pull = Offset.Zero; finger = o.y
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                    },
                    onDragEnd = { held = null; pull = Offset.Zero }, onDragCancel = { held = null; pull = Offset.Zero },
                    onDrag = { ch, by -> if (held != null) { ch.consume(); finger = ch.position.y; pull += by; follow() } },
                )
            },
            state = grid, userScrollEnabled = held == null,
            contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(picks, key = { _, p -> p.index }) { at, p ->
                val on = p.index in chosen
                fun shift(to: Int): Boolean { if (to !in picks.indices) return false; picks.add(to, picks.removeAt(at)); return true }
                Column(
                    (if (held == p.index) Modifier.zIndex(1f).graphicsLayer { translationX = pull.x; translationY = pull.y; scaleX = 1.06f; scaleY = 1.06f; shadowElevation = 24f; shape = RoundedCornerShape(16.dp) } else Modifier.animateItem())
                        .clip(RoundedCornerShape(16.dp)).background(if (on) scheme.primary else scheme.surfaceContainerHigh)
                        .clickable(role = Role.Checkbox) { if (on) chosen -= p.index else chosen += p.index }.padding(8.dp)
                        .semantics(mergeDescendants = true) {
                            contentDescription = "Page ${at + 1}"; selected = on
                            customActions = listOf(CustomAccessibilityAction("Move earlier") { shift(at - 1) }, CustomAccessibilityAction("Move later") { shift(at + 1) })
                        },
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
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (chosen.isEmpty()) "Tap to choose, hold to move." else "", color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (chosen.isNotEmpty()) TextButton(onClick = { chosen.clear() }) { Text("None") }
            if (chosen.size < picks.size) TextButton(onClick = { chosen.clear(); chosen += picks.map { it.index } }) { Text("All") }
            if (picks.size > 9) TextButton(onClick = { byNumber = true }) { Text("By number") }
        }
        if (chosen.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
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
            PageAction(Icons.Rounded.SaveAlt, "Save apart") { a.extract(picks.filter { it.index in chosen }) }
            PageAction(Icons.Rounded.Delete, "Delete", enabled = chosen.size < picks.size) { picks.removeAll { it.index in chosen }; chosen.clear() }
        }
    }
    if (byNumber) AskDialog("Choose pages", "Like 1-5, 8", "Choose", onDismiss = { byNumber = false }, note = "1 to ${picks.size}, as they stand now.") { t ->
        val list = pageList(t, picks.size)
        if (list == null) a.toast("Type page numbers from 1 to ${picks.size}, like 1-5, 8")
        else { chosen.clear(); chosen += list.map { picks[it].index }; byNumber = false }
    }
    if (leaving) AlertDialog(
        onDismissRequest = { leaving = false }, title = { Text("Leave the pages as they were?") }, text = { Text("What you moved, turned or deleted here isn't done until you tap Done.") },
        confirmButton = { TextButton(onClick = { leaving = false }) { Text("Stay") } }, dismissButton = { TextButton(onClick = onClose) { Text("Leave") } },
    )
}

@Composable
private fun PageAction(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.4f)
    Column(Modifier.clip(RoundedCornerShape(16.dp)).clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 8.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = ink); Spacer(Modifier.height(4.dp)); Text(label, style = MaterialTheme.typography.labelMedium, color = ink)
    }
}

/** Draw your signature (or use the one you kept, or a photo of one), then put it where it goes on the page you were reading. */
@Composable
fun SignPanel(a: PdfActivity, onClose: () -> Unit) {
    var signature by remember { mutableStateOf<Bitmap?>(null) }
    var kept by remember { mutableStateOf(a.keptSignature()) }
    val s = signature; val k = kept
    when {
        s != null -> PlaceSignature(a, s, onClose)
        k != null -> Full("Your signature", "Use it", true, onClose, { signature = k }) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Image(k.asImageBitmap(), "The signature you kept", Modifier.fillMaxWidth().height(boxHeight()).clip(RoundedCornerShape(24.dp)).background(Color.White).padding(24.dp), contentScale = ContentScale.Fit)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { kept = null }) { Text("Make a new one") }
                    TextButton(onClick = { a.keepSignature(null); kept = null }) { Text("Forget this one") }
                }
            }
        }
        else -> MakeSignature(a, onClose) { b, keep -> if (keep) a.keepSignature(b); signature = b }
    }
}

/** The white box for a signature: lower when the phone lies on its side, so what is under it can be reached. */
@Composable
private fun boxHeight() = minOf(260, LocalConfiguration.current.screenHeightDp / 2).dp

private val SIGN_INKS = listOf("Blue" to 0x10204A, "Black" to 0x202124)

@Composable
private fun MakeSignature(a: PdfActivity, onClose: () -> Unit, onDone: (Bitmap, Boolean) -> Unit) {
    var keep by remember { mutableStateOf(false) }
    val lines = remember { mutableStateListOf<List<Offset>>() }
    var now by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var ink by remember { mutableIntStateOf(SIGN_INKS[0].second) }
    val photo = a.inkPhoto
    val pen = with(LocalDensity.current) { 3.5.dp.toPx() }
    val color = Color(0xFF000000 or ink.toLong())
    DisposableEffect(Unit) { onDispose { a.inkPhoto = null } }
    Full("Your signature", "Next", photo != null || lines.isNotEmpty(), onClose, {
        val b: Bitmap
        if (photo != null) {
            b = Bitmap.createBitmap(photo.width, photo.height, Bitmap.Config.ARGB_8888)
            android.graphics.Canvas(b).drawBitmap(photo, 0f, 0f, android.graphics.Paint().apply { colorFilter = android.graphics.PorterDuffColorFilter(color.toArgb(), android.graphics.PorterDuff.Mode.SRC_IN) })
        } else {
            val all = lines.flatten()
            val left = all.minOf { it.x } - pen; val top = all.minOf { it.y } - pen
            val w = (all.maxOf { it.x } + pen - left).coerceAtLeast(pen * 4); val h = (all.maxOf { it.y } + pen - top).coerceAtLeast(pen * 4)
            // Twice as fine as the screen: it is looked at closely, and printed.
            b = Bitmap.createBitmap((w * 2).roundToInt(), (h * 2).roundToInt(), Bitmap.Config.ARGB_8888)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color.toArgb(); strokeWidth = pen; style = android.graphics.Paint.Style.STROKE
                strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND
            }
            val c = android.graphics.Canvas(b).apply { scale(2f, 2f); translate(-left, -top) }
            lines.forEach { c.drawPath(curve(it).asAndroidPath(), paint) }
        }
        onDone(b, keep)
    }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text(if (photo != null) "Found in your photo." else "Sign with your finger in the white box.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            val box = Modifier.fillMaxWidth().height(boxHeight()).clip(RoundedCornerShape(24.dp)).background(Color.White)
            if (photo != null) Image(photo.asImageBitmap(), "Your signature", box.padding(24.dp), contentScale = ContentScale.Fit, colorFilter = ColorFilter.tint(color))
            else Canvas(
                box.semantics { contentDescription = "Signature box" }.pointerInput(Unit) {
                    awaitEachGesture {
                        // From the very first touch, and a touch without moving is a dot.
                        val first = awaitFirstDown()
                        first.consume(); now = listOf(first.position)
                        do {
                            val e = awaitPointerEvent()
                            e.changes.firstOrNull { it.id == first.id && it.pressed }?.let { ch -> now = now + ch.historical.map { it.position } + ch.position }
                            e.changes.forEach { it.consume() }
                        } while (e.changes.any { it.pressed })
                        lines += now; now = emptyList()
                    }
                },
            ) { (lines + listOf(now)).filter { it.isNotEmpty() }.forEach { drawPath(curve(it), color, style = Stroke(pen, cap = StrokeCap.Round, join = StrokeJoin.Round)) } }
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                SIGN_INKS.forEach { (name, rgb) -> Dot(name, ink == rgb, Color(0xFF000000 or rgb.toLong()), 28) { ink = rgb } }
                Spacer(Modifier.weight(1f))
                if (photo == null) IconButton(onClick = { lines.removeLastOrNull() }, enabled = lines.isNotEmpty()) { Icon(Icons.AutoMirrored.Rounded.Undo, "Undo the last stroke") }
                TextButton(onClick = { lines.clear(); a.inkPhoto = null }, enabled = photo != null || lines.isNotEmpty()) { Text("Start again") }
            }
            if (!a.private) Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(18.dp)).toggleable(keep, role = Role.Switch) { keep = it }.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Keep it for next time", style = MaterialTheme.typography.titleSmall)
                    Text("Only in Dhaal on this phone. You can make it forget.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(keep, null)
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = a::chooseSignature, enabled = a.busy == null, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(a.busy ?: "Use a photo of your signature") }
            Text("Dark ink on plain white paper, close up. Dhaal takes the paper away.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(12.dp))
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
        PageAndTools({
            BoxWithConstraints(it.padding(16.dp), contentAlignment = Alignment.Center) {
                if (p == null) { Text("Opening the page…"); return@BoxWithConstraints }
                val k = minOf(constraints.maxWidth.toFloat() / p.width, constraints.maxHeight.toFloat() / p.height)
                val pw = p.width * k; val ph = p.height * k
                val d = LocalDensity.current
                fun by(x: Float, y: Float): Boolean { cx = (cx + x).coerceIn(0f, 1f); cy = (cy + y).coerceIn(0f, 1f); return true }
                Box(
                    Modifier.size(with(d) { pw.toDp() }, with(d) { ph.toDp() }).background(Color.White).clipToBounds()
                        .pointerInput(pw, ph) { detectTapGestures { cx = it.x / pw; cy = it.y / ph } }
                        .pointerInput(pw, ph) { detectTransformGestures { _, pan, zoom, _ -> w = (w * zoom).coerceIn(SIGN_SIZE); by(pan.x / pw, pan.y / ph) } },
                ) {
                    Image(p.asImageBitmap(), "The page", Modifier.fillMaxSize())
                    val sw = w * pw; val sh = sw * sig.height / sig.width
                    Image(
                        sig.asImageBitmap(), "Your signature",
                        Modifier.offset { IntOffset((cx * pw - sw / 2).roundToInt(), (cy * ph - sh / 2).roundToInt()) }.requiredSize(with(d) { sw.toDp() }, with(d) { sh.toDp() })
                            .border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp))
                            .semantics {
                                customActions = listOf(
                                    CustomAccessibilityAction("Move up") { by(0f, -0.05f) }, CustomAccessibilityAction("Move down") { by(0f, 0.05f) },
                                    CustomAccessibilityAction("Move left") { by(-0.05f, 0f) }, CustomAccessibilityAction("Move right") { by(0.05f, 0f) },
                                )
                            },
                    )
                }
            }
        }) { m, _ ->
            Column(m) {
                Text("Tap where it goes, or drag it. Two fingers change its size.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Size", fontWeight = FontWeight.Medium); Spacer(Modifier.width(16.dp))
                    Slider(w, { w = it }, valueRange = SIGN_SIZE, modifier = Modifier.semantics { contentDescription = "Signature size" })
                }
            }
        }
    }
}

/** How wide a signature may be, as a part of the page. */
private val SIGN_SIZE = 0.08f..0.8f
