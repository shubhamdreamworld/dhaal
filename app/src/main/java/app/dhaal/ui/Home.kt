package app.dhaal.ui

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dhaal.browser.Vpn
import app.dhaal.browser.VpnStatus
import app.dhaal.data.HistoryEntity

/**
 * The new-tab page: big tiles ([TilesHome]), and for a private tab a quieter page that says
 * what private means, with search and protection.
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
    onDownloads: () -> Unit = {},
    onPrivate: () -> Unit = {},
    onLibrary: () -> Unit = {},
    continueReading: ContinueReading? = null,
) {
    if (!private) {
        TilesHome(topSites, onOpen, blocked, vpn, onVpn, onRemoveSite, onClearSites, onAi, onDownloads, onPrivate, onLibrary, continueReading)
        return
    }
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(scheme.surface)) {
        Aurora(listOf(Color(0xFF7C4DFF), Color(0xFFB388FF), Color(0xFF311B92)))
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(36.dp))
            Text(
                "Private tab",
                style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp),
                color = scheme.onSurface,
            )
            Text(
                "No history, cookies or form data are kept after you close it.",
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
                    label = if (blocked > 0) "blocked" else "Protection",
                    container = scheme.primaryContainer, content = scheme.onPrimaryContainer,
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 12.dp, bottomStart = 12.dp, bottomEnd = 28.dp),
                    modifier = Modifier.weight(1f),
                )
                if (vpn != null) {
                    val on = vpn.status == VpnStatus.On
                    StatusTile(
                        icon = Icons.Rounded.VisibilityOff,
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

            Spacer(Modifier.height(24.dp))
        }
    }
}

/**
 * Colour glow behind the header. It drifts once into place when the page opens and then stays
 * still: an endless drift redrew the new-tab page every frame for as long as it was on screen.
 */
@Composable
private fun Aurora(colors: List<Color>) {
    val drift = remember { androidx.compose.animation.core.Animatable(0.2f) }
    LaunchedEffect(Unit) { drift.animateTo(0.5f, tween(2_400, easing = LinearOutSlowInEasing)) }
    Canvas(Modifier.fillMaxWidth().height(380.dp)) {
        val phase = drift.value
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
