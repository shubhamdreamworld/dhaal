package app.dhaal.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VpnLock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dhaal.browser.Vpn
import app.dhaal.browser.VpnStatus
import app.dhaal.data.HistoryEntity
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** The 26th-century new-tab page: warp starfield, neon grid horizon, HUD panels. */
@Composable
fun FutureHome(
    topSites: List<HistoryEntity>,
    onSearch: () -> Unit,
    onOpen: (String) -> Unit,
    blocked: Long,
    vpn: Vpn?,
    onVpn: () -> Unit,
    onRemoveSite: (String) -> Unit,
    onClearSites: () -> Unit,
) {
    var removeAsk by remember { mutableStateOf<String?>(null) }
    RemoveSiteDialog(removeAsk, onDismiss = { removeAsk = null }) { onRemoveSite(it); removeAsk = null }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF140B3D), Neon.Space, Neon.Space)))) {
        Starfield()
        NeonGrid(Modifier.align(Alignment.BottomCenter))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(28.dp))
            Text("// STARDATE ${stardate()} · SHIELDS ONLINE", style = MaterialTheme.typography.labelSmall, color = Neon.Cyan)
            Spacer(Modifier.height(10.dp))
            Text(
                "DHAAL",
                style = MaterialTheme.typography.displayMedium.merge(TextStyle(brush = Brush.linearGradient(listOf(Neon.Cyan, Color.White, Neon.Violet)))),
            )
            Text(
                "${greeting()}. Ads and trackers are blocked, and nothing you do leaves this device.",
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
            SearchConsole(onSearch)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HoloTile(
                    Icons.Rounded.Shield, if (blocked > 0) "%,d".format(blocked) else "ON", "THREATS BLOCKED",
                    Neon.Cyan, Modifier.weight(1f),
                )
                if (vpn != null) {
                    val on = vpn.status == VpnStatus.On
                    val connecting = vpn.status == VpnStatus.Connecting
                    HoloTile(
                        Icons.Rounded.VpnLock,
                        when { on -> "${vpn.countryInfo.flag} ON"; connecting -> "${vpn.progress}%"; else -> "OFF" },
                        if (on) "CLOAK ENGAGED" else if (connecting) "ENGAGING CLOAK" else "TAP TO CLOAK",
                        if (on) Color(0xFF39FF9F) else if (connecting) Neon.Amber else Neon.Violet,
                        Modifier.weight(1f), onClick = onVpn,
                    )
                }
            }
            if (topSites.isNotEmpty()) {
                Spacer(Modifier.height(26.dp))
                SitesHeader("WARP POINTS", onClearSites) { Text(it, style = MaterialTheme.typography.labelMedium, color = Neon.Violet) }
                Spacer(Modifier.height(12.dp))
                topSites.distinctBy { baseDomain(hostOf(it.url)) }.take(8).chunked(4).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                        row.forEach { s -> HexTile(hostOf(s.url), Modifier.weight(1f), onLongClick = { removeAsk = baseDomain(hostOf(s.url)) }) { onOpen(s.url) } }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            Spacer(Modifier.height(140.dp))
        }
    }
}

// ---- backdrop -----------------------------------------------------------------------------

private class Star(var x: Float, var y: Float, var z: Float)

/** Stars flying toward you, like the site's warp field. */
@Composable
private fun Starfield() {
    val stars = remember { List(170) { Star(Random.nextFloat() - 0.5f, Random.nextFloat() - 0.5f, Random.nextFloat()) } }
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) withFrameNanos { now ->
            val dt = if (last == 0L) 0f else (now - last) / 1e9f
            last = now
            stars.forEach { s ->
                s.z -= dt * 0.12f
                if (s.z <= 0.02f) { s.z = 1f; s.x = Random.nextFloat() - 0.5f; s.y = Random.nextFloat() - 0.5f }
            }
            tick = now
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        tick // redraw every frame
        val cx = size.width / 2
        val cy = size.height * 0.35f
        stars.forEach { s ->
            val k = 0.5f / s.z
            val x = cx + s.x * size.width * k
            val y = cy + s.y * size.height * k
            if (x < 0 || x > size.width || y < 0 || y > size.height) return@forEach
            val near = 1f - s.z
            drawCircle(if (s.z < 0.3f) Color(0xFFB9FAFF) else Color(0xFF7F8CFF), radius = 0.6f + near * 2.6f, center = Offset(x, y), alpha = 0.35f + near * 0.65f)
        }
    }
}

/** Perspective neon grid sliding toward you at the bottom of the screen. */
@Composable
private fun NeonGrid(modifier: Modifier) {
    val t = rememberInfiniteTransition(label = "grid")
    val move by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = LinearEasing)), label = "move")
    Canvas(modifier.fillMaxWidth().height(260.dp)) {
        val w = size.width
        val h = size.height
        val horizon = 0f
        val vanishX = w / 2
        // Vertical lines fanning out from the vanishing point.
        for (i in -12..12) {
            val bottomX = vanishX + i * w / 7f
            drawLine(Neon.Cyan.copy(alpha = 0.28f), Offset(vanishX + i * w / 60f, horizon), Offset(bottomX, h), strokeWidth = 1.5f)
        }
        // Horizontal lines, closer together near the horizon, moving down.
        for (j in 0..14) {
            val p = ((j + move) / 14f)
            val y = horizon + h * p * p
            drawLine(Neon.Violet.copy(alpha = 0.15f + 0.45f * p), Offset(0f, y), Offset(w, y), strokeWidth = 1f + 1.5f * p)
        }
        // Fade the grid into space at the horizon.
        drawRect(Brush.verticalGradient(listOf(Neon.Space, Color.Transparent), startY = 0f, endY = h * 0.45f), size = Size(w, h * 0.45f))
    }
}

// ---- HUD pieces ---------------------------------------------------------------------------

/** Search box with a neon edge that slowly rotates around it. */
@Composable
private fun SearchConsole(onClick: () -> Unit) {
    val t = rememberInfiniteTransition(label = "edge")
    val angle by t.animateFloat(0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(5000, easing = LinearEasing)), label = "angle")
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, spring(Spring.DampingRatioMediumBouncy), label = "press")
    Row(
        Modifier.scale(scale).fillMaxWidth().height(66.dp)
            .drawBehind {
                val r = size.maxDimension
                val c = Offset(size.width / 2, size.height / 2)
                val brush = Brush.linearGradient(
                    listOf(Neon.Cyan, Neon.Violet, Neon.Magenta, Neon.Cyan),
                    start = c + Offset(cos(angle) * r, sin(angle) * r), end = c - Offset(cos(angle) * r, sin(angle) * r),
                )
                drawRoundRect(Color(0xCC0B1030), cornerRadius = CornerRadius(20.dp.toPx()))
                drawRoundRect(brush, cornerRadius = CornerRadius(20.dp.toPx()), style = Stroke(2.dp.toPx()))
            }
            .clip(RoundedCornerShape(20.dp))
            .clickable(interactionSource = press, indication = null, onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = Neon.Cyan)
        Spacer(Modifier.width(14.dp))
        Text("Search the web or enter an address", style = MaterialTheme.typography.bodyLarge, color = Color(0xFFB8C6E6), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Glass panel with a glowing edge and a big readout. */
@Composable
private fun HoloTile(icon: androidx.compose.ui.graphics.vector.ImageVector, value: String, label: String, glow: Color, modifier: Modifier, onClick: (() -> Unit)? = null) {
    val shape = RoundedCornerShape(topStart = 4.dp, topEnd = 22.dp, bottomEnd = 4.dp, bottomStart = 22.dp)
    Column(
        modifier.clip(shape)
            .background(Brush.verticalGradient(listOf(glow.copy(alpha = 0.16f), Color(0xAA0B1030))))
            .border(1.dp, Brush.linearGradient(listOf(glow, glow.copy(alpha = 0.15f))), shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(16.dp),
    ) {
        Icon(icon, null, tint = glow)
        Spacer(Modifier.height(10.dp))
        Text(value, style = MaterialTheme.typography.headlineSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, style = MaterialTheme.typography.labelSmall, color = glow, maxLines = 1)
    }
}

private val Hexagon: Shape = GenericShape { size, _ ->
    val w = size.width
    val h = size.height
    moveTo(w * 0.5f, 0f); lineTo(w, h * 0.25f); lineTo(w, h * 0.75f)
    lineTo(w * 0.5f, h); lineTo(0f, h * 0.75f); lineTo(0f, h * 0.25f); close()
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun HexTile(host: String, modifier: Modifier, onLongClick: () -> Unit, onClick: () -> Unit) {
    val (a, b) = tileColors(host)
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.88f else 1f, spring(Spring.DampingRatioMediumBouncy), label = "hex")
    Column(modifier.combinedClickable(interactionSource = press, indication = null, onLongClick = onLongClick, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.scale(scale).size(62.dp).clip(Hexagon)
                .background(Brush.linearGradient(listOf(a.copy(alpha = 0.85f), Neon.Violet.copy(alpha = 0.6f))))
                .border(1.5.dp, Brush.linearGradient(listOf(Neon.Cyan, b)), Hexagon),
            contentAlignment = Alignment.Center,
        ) {
            Text(siteName(host).firstOrNull()?.uppercase() ?: "?", style = MaterialTheme.typography.titleLarge, color = Color.White)
        }
        Spacer(Modifier.height(6.dp))
        Text(siteName(host).uppercase(), style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = Color(0xFFB8C6E6), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Star Trek-style stardate, 300 years ahead. */
private fun stardate(): String {
    val c = Calendar.getInstance()
    val frac = c.get(Calendar.DAY_OF_YEAR) / 365.25
    return "%d.%03d".format(c.get(Calendar.YEAR) + 500, (frac * 1000).toInt())
}

private fun greeting(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    in 17..21 -> "Good evening"
    else -> "Night watch"
}
