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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.VpnLock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dhaal.browser.Vpn
import app.dhaal.browser.VpnStatus
import app.dhaal.data.HistoryEntity
import java.util.Calendar

/**
 * The new-tab page, in the Material 3 Expressive style (bold type, varied shapes, colour
 * containers, springy feedback): Google's 2025 studies found key actions are spotted up to 4×
 * faster this way. Search sits big and central; status tiles show protection at a glance.
 */
@Composable
fun NewTabPage(
    private: Boolean,
    topSites: List<HistoryEntity>,
    onSearch: () -> Unit,
    onOpen: (String) -> Unit,
    onRemoveSite: (String) -> Unit = {},
    onClearSites: () -> Unit = {},
    onAi: () -> Unit = {},
    blocked: Long = 0,
    vpn: Vpn? = null,
    onVpn: () -> Unit = {},
    statsCard: @Composable () -> Unit = {},
    onAsk: (String) -> Unit = {},
    continueReading: ContinueReading? = null,
) {
    if (LocalNova.current) {
        NovaHome(topSites, onSearch, onOpen, blocked, vpn, onVpn, onRemoveSite, onClearSites, onAi, onAsk, continueReading)
        return
    }
    val scheme = MaterialTheme.colorScheme
    var removeAsk by remember { mutableStateOf<String?>(null) }
    RemoveSiteDialog(removeAsk, onDismiss = { removeAsk = null }) { onRemoveSite(it); removeAsk = null }
    Box(Modifier.fillMaxSize().background(scheme.surface)) {
        Aurora(if (private) listOf(Color(0xFF7C4DFF), Color(0xFFB388FF), Color(0xFF311B92)) else listOf(scheme.primary, scheme.tertiary, scheme.secondary))
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(36.dp))
            Text(
                if (private) "Private tab" else greeting(),
                style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp),
                color = scheme.onSurface,
            )
            Text(
                if (private) "No history, cookies or form data are kept after you close it."
                else "Ads and trackers blocked. Nothing you do leaves your phone.",
                style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
            SearchPill(onSearch)
            Spacer(Modifier.height(16.dp))

            // Status at a glance: protection and VPN (tap the VPN tile to change it).
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatusTile(
                    icon = Icons.Rounded.Shield,
                    value = if (blocked > 0) "%,d".format(blocked) else "On",
                    label = if (blocked > 0) "blocked" else "Shields",
                    container = scheme.primaryContainer, content = scheme.onPrimaryContainer,
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 12.dp, bottomStart = 12.dp, bottomEnd = 28.dp),
                    modifier = Modifier.weight(1f),
                )
                if (vpn != null) {
                    val on = vpn.status == VpnStatus.On
                    StatusTile(
                        icon = if (private) Icons.Rounded.VisibilityOff else Icons.Rounded.VpnLock,
                        value = when {
                            on -> vpn.countryInfo.flag + " On"
                            vpn.status == VpnStatus.Connecting -> "…"
                            else -> "Off"
                        },
                        label = if (on) "VPN on" else "VPN",
                        container = if (on) Color(0xFF2EBD6B).copy(alpha = 0.22f) else scheme.surfaceContainerHigh,
                        content = scheme.onSurface,
                        shape = RoundedCornerShape(topStart = 12.dp, topEnd = 28.dp, bottomStart = 28.dp, bottomEnd = 12.dp),
                        modifier = Modifier.weight(1f),
                        onClick = onVpn,
                    )
                }
            }

            if (!private && topSites.isNotEmpty()) {
                Spacer(Modifier.height(24.dp))
                SitesHeader("Your sites", onClearSites) { Text(it, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface) }
                Spacer(Modifier.height(10.dp))
                val sites = topSites.distinctBy { baseDomain(hostOf(it.url)) }.take(8)
                sites.chunked(4).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        row.forEachIndexed { i, s -> SiteTile(hostOf(s.url), shapeFor(hostOf(s.url)), Modifier.weight(1f), onLongClick = { removeAsk = baseDomain(hostOf(s.url)) }) { onOpen(s.url) } }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            statsCard()
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** Slowly drifting colour glow behind the header. */
@Composable
private fun Aurora(colors: List<Color>) {
    val t = rememberInfiniteTransition(label = "aurora")
    val phase by t.animateFloat(0f, 1f, infiniteRepeatable(tween(14_000, easing = LinearEasing), RepeatMode.Reverse), label = "phase")
    Canvas(Modifier.fillMaxWidth().height(380.dp)) {
        val w = size.width
        val h = size.height
        colors.forEachIndexed { i, c ->
            val x = w * (0.15f + 0.7f * ((phase + i * 0.33f) % 1f))
            val y = h * (0.15f + 0.25f * i)
            drawCircle(Brush.radialGradient(listOf(c.copy(alpha = 0.28f), Color.Transparent), Offset(x, y), w * 0.55f), w * 0.55f, Offset(x, y))
        }
    }
}

@Composable
private fun SearchPill(onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, spring(Spring.DampingRatioMediumBouncy), label = "press")
    Row(
        Modifier.scale(scale).fillMaxWidth().height(64.dp).clip(RoundedCornerShape(32.dp))
            .background(scheme.surfaceContainerHighest)
            .border(1.5.dp, Brush.linearGradient(listOf(scheme.primary.copy(alpha = 0.7f), scheme.tertiary.copy(alpha = 0.5f))), RoundedCornerShape(32.dp))
            .clickable(interactionSource = press, indication = null, onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(scheme.primary), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Search, null, tint = scheme.onPrimary)
        }
        Spacer(Modifier.width(14.dp))
        Text("Search or type address", style = MaterialTheme.typography.titleMedium, color = scheme.onSurfaceVariant)
    }
}

@Composable
private fun StatusTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector, value: String, label: String,
    container: Color, content: Color, shape: Shape, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null,
) {
    Column(
        modifier.clip(shape).background(container).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(16.dp),
    ) {
        Icon(icon, null, tint = content)
        Spacer(Modifier.height(10.dp))
        Text(value, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold), color = content, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, style = MaterialTheme.typography.labelLarge, color = content.copy(alpha = 0.8f))
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun SiteTile(host: String, shape: Shape, modifier: Modifier, onLongClick: () -> Unit = {}, onClick: () -> Unit) {
    val (a, b) = tileColors(host)
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.9f else 1f, spring(Spring.DampingRatioMediumBouncy), label = "tile")
    Column(modifier.combinedClickable(interactionSource = press, indication = null, onLongClick = onLongClick, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.scale(scale).size(60.dp).clip(shape).background(Brush.linearGradient(listOf(a, b))), contentAlignment = Alignment.Center) {
            Text(siteName(host).firstOrNull()?.uppercase() ?: "?", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            siteName(host).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
    }
}

/** Expressive shape set: each site always gets the same one. */
private fun shapeFor(seed: String): Shape = when ((seed.hashCode() and 0x7fffffff) % 4) {
    0 -> CircleShape
    1 -> RoundedCornerShape(18.dp)
    2 -> RoundedCornerShape(topStart = 30.dp, topEnd = 10.dp, bottomStart = 10.dp, bottomEnd = 30.dp)
    else -> CutCornerShape(14.dp)
}

private fun greeting(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    in 17..21 -> "Good evening"
    else -> "Hello, night owl"
}

/** Section title with a "Clear" action that asks before wiping the recent sites. */
@Composable
fun SitesHeader(title: String, onClear: () -> Unit, titleContent: @Composable (String) -> Unit) {
    var asking by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { titleContent(title) }
        TextButton(onClick = { asking = true }) { Text("Clear") }
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text("Clear recent sites?") },
        text = { Text("Deletes your browsing history in Dhaal, so these sites disappear from here and from address-bar suggestions. Bookmarks stay.") },
        confirmButton = { TextButton(onClick = { asking = false; onClear() }) { Text("Clear") } },
        dismissButton = { TextButton(onClick = { asking = false }) { Text("Cancel") } },
    )
}

/** Long-press on a recent site: forget it. */
@Composable
fun RemoveSiteDialog(host: String?, onDismiss: () -> Unit, onRemove: (String) -> Unit) {
    host ?: return
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Remove ${siteName(host).replaceFirstChar { it.uppercase() }}?") },
        text = { Text("Deletes every visit to $host from your history in Dhaal.") },
        confirmButton = { TextButton(onClick = { onRemove(host) }) { Text("Remove") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
