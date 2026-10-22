package app.dhaal.ui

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
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VpnLock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dhaal.browser.Vpn
import app.dhaal.browser.VpnStatus
import app.dhaal.data.HistoryEntity

/**
 * The default new-tab page: calm and clean like Brave's, futuristic through light and motion
 * rather than decoration. One accent colour, one soft glow, search + AI front and centre.
 */
@Composable
fun NovaHome(
    topSites: List<HistoryEntity>,
    onSearch: () -> Unit,
    onOpen: (String) -> Unit,
    blocked: Long,
    vpn: Vpn?,
    onVpn: () -> Unit,
    onRemoveSite: (String) -> Unit,
    onClearSites: () -> Unit,
    onAi: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var removeAsk by remember { mutableStateOf<String?>(null) }
    RemoveSiteDialog(removeAsk, onDismiss = { removeAsk = null }) { onRemoveSite(it); removeAsk = null }

    Box(Modifier.fillMaxSize().background(scheme.background)) {
        Glow()
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 20.dp)) {
            // Brand + privacy at a glance.
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(30.dp).clip(RoundedCornerShape(9.dp)).background(Brush.linearGradient(listOf(Nova.Accent, Nova.AccentSoft))), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Shield, null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(10.dp))
                Text("Dhaal", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                Spacer(Modifier.weight(1f))
                if (blocked > 0) StatPill("${"%,d".format(blocked)} blocked")
            }

            Spacer(Modifier.height(72.dp))
            Text(
                "Browse privately.\nAsk anything.",
                style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = scheme.onSurface,
            )
            Spacer(Modifier.height(20.dp))
            SearchBarHero(onSearch, onAi)
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickChip(Icons.Rounded.AutoAwesome, "Ask Dhaal AI", Nova.Accent, onAi)
                if (vpn != null) {
                    val on = vpn.status == VpnStatus.On
                    val connecting = vpn.status == VpnStatus.Connecting
                    QuickChip(
                        Icons.Rounded.VpnLock,
                        when { on -> "VPN on · ${vpn.countryInfo.flag}"; connecting -> "VPN ${vpn.progress}%"; else -> "VPN off" },
                        if (on) Nova.Green else if (connecting) Color(0xFFFFC857) else scheme.onSurfaceVariant,
                        onVpn,
                    )
                }
            }

            if (topSites.isNotEmpty()) {
                Spacer(Modifier.height(36.dp))
                SitesHeader("Frequently visited", onClearSites) {
                    Text(it, style = MaterialTheme.typography.titleSmall, color = scheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(8.dp))
                topSites.distinctBy { baseDomain(hostOf(it.url)) }.take(8).chunked(4).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
                        row.forEach { s ->
                            Shortcut(hostOf(s.url), Modifier.weight(1f), onLongClick = { removeAsk = baseDomain(hostOf(s.url)) }) { onOpen(s.url) }
                        }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            Spacer(Modifier.height(40.dp))
        }
    }
}

/** One soft accent glow that slowly breathes behind the search bar. */
@Composable
private fun Glow() {
    val t = rememberInfiniteTransition(label = "glow")
    val a by t.animateFloat(0.16f, 0.28f, infiniteRepeatable(tween(4000), RepeatMode.Reverse), label = "a")
    Canvas(Modifier.fillMaxWidth().height(520.dp)) {
        val c = Offset(size.width * 0.7f, size.height * 0.38f)
        drawCircle(Brush.radialGradient(listOf(Nova.Accent.copy(alpha = a), Color.Transparent), c, size.width * 0.75f), size.width * 0.75f, c)
        val c2 = Offset(size.width * 0.1f, size.height * 0.15f)
        drawCircle(Brush.radialGradient(listOf(Color(0xFF6FD3FF).copy(alpha = a * 0.45f), Color.Transparent), c2, size.width * 0.5f), size.width * 0.5f, c2)
    }
}

@Composable
private fun SearchBarHero(onSearch: () -> Unit, onAi: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.98f else 1f, spring(Spring.DampingRatioMediumBouncy), label = "press")
    Row(
        Modifier.scale(scale).fillMaxWidth().height(60.dp).clip(RoundedCornerShape(30.dp))
            .background(scheme.surfaceContainerHigh.copy(alpha = 0.92f))
            .border(1.dp, Brush.horizontalGradient(listOf(Nova.Accent.copy(alpha = 0.6f), Color.White.copy(alpha = 0.06f))), RoundedCornerShape(30.dp))
            .clickable(interactionSource = press, indication = null, onClick = onSearch)
            .padding(start = 20.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = scheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text("Search or type address", style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Nova.Accent, Color(0xFF6FD3FF)))).clickable(onClick = onAi),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.AutoAwesome, "Ask Dhaal AI", tint = Color.White) }
    }
}

@Composable
private fun StatPill(text: String) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Shield, null, tint = Nova.Accent, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun QuickChip(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun Shortcut(host: String, modifier: Modifier, onLongClick: () -> Unit, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.9f else 1f, spring(Spring.DampingRatioMediumBouncy), label = "s")
    Column(modifier.combinedClickable(interactionSource = press, indication = null, onLongClick = onLongClick, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.scale(scale).size(54.dp).clip(CircleShape).background(scheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
            Text(siteName(host).firstOrNull()?.uppercase() ?: "?", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Nova.AccentSoft)
        }
        Spacer(Modifier.height(6.dp))
        Text(siteName(host).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * "Use as app" mode: the only browser control left on screen. Starts as a labelled pill, then
 * shrinks to a faint icon in the corner after a few seconds so it doesn't cover the site.
 */
@Composable
fun androidx.compose.foundation.layout.BoxScope.AppModeExit(onExit: () -> Unit) {
    var expanded by remember { mutableStateOf(true) }
    androidx.compose.runtime.LaunchedEffect(expanded) { if (expanded) { kotlinx.coroutines.delay(3500); expanded = false } }
    val alpha by animateFloatAsState(if (expanded) 0.95f else 0.45f, label = "exitAlpha")
    Row(
        Modifier.align(Alignment.TopEnd)
            .padding(top = 14.dp, end = 12.dp)
            .graphicsLayer { this.alpha = alpha }
            .clip(RoundedCornerShape(50))
            .background(Color(0xE6101319))
            .border(1.dp, Nova.Accent.copy(alpha = 0.5f), RoundedCornerShape(50))
            .clickable { if (expanded) onExit() else expanded = true }
            .padding(horizontal = if (expanded) 14.dp else 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.CloseFullscreen, "Exit app mode", tint = Color.White, modifier = Modifier.size(18.dp))
        if (expanded) {
            Spacer(Modifier.width(8.dp))
            Text("Exit app mode", style = MaterialTheme.typography.labelLarge, color = Color.White)
        }
    }
}

