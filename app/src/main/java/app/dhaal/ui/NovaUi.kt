package app.dhaal.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Masks
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VpnLock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dhaal.browser.Vpn
import app.dhaal.browser.VpnStatus
import app.dhaal.data.HistoryEntity

/**
 * "Continue reading" on the new-tab page: the last page you didn't finish. Dhaal fills it from
 * history; other features (the reader) can pass their own, with progress.
 */
data class ContinueReading(val title: String, val url: String, val note: String = "", val progress: Float? = null)

/**
 * The new-tab page: a few big tiles, each with its name and what it does, so the first screen
 * needs no learning (owner's choice, "Big tiles", 30 Dec 2026). Searching is the bar's address,
 * right under the thumb, so there is no second search box here.
 */
@Composable
fun TilesHome(
    topSites: List<HistoryEntity>,
    onOpen: (String) -> Unit,
    blocked: Long,
    vpn: Vpn?,
    onVpn: () -> Unit,
    onRemoveSite: (String) -> Unit,
    onClearSites: () -> Unit,
    onAi: () -> Unit,
    onDownloads: () -> Unit,
    onPrivate: () -> Unit,
    onLibrary: () -> Unit,
    continueReading: ContinueReading? = null,
) {
    val scheme = MaterialTheme.colorScheme
    var removeAsk by remember { mutableStateOf<String?>(null) }
    RemoveSiteDialog(removeAsk, onDismiss = { removeAsk = null }) { onRemoveSite(it); removeAsk = null }

    Column(
        Modifier.fillMaxSize().background(scheme.background).verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, top = 24.dp, bottom = 4.dp), verticalAlignment = Alignment.Top) {
            Text("What do you\nwant to do?", style = MaterialTheme.typography.headlineLarge, color = scheme.onSurface, modifier = Modifier.weight(1f).semantics { heading() })
            if (vpn != null) TorPill(vpn, onVpn)
        }
        val tall = topSites.isEmpty() // no sites yet: the tiles take the room
        ProtectionTile(blocked, vpn?.status == VpnStatus.On)
        TileRow(tall) {
            if (continueReading != null) {
                Tile(Icons.AutoMirrored.Rounded.MenuBook, "Keep reading", continueReading.title, Modifier.weight(1f), continueReading.progress) { onOpen(continueReading.url) }
            } else {
                Tile(Icons.AutoMirrored.Rounded.MenuBook, "Library", "Books, saved pages", Modifier.weight(1f), onClick = onLibrary)
            }
            Tile(Icons.Rounded.Download, "Downloads", "Videos, photos, music", Modifier.weight(1f), onClick = onDownloads)
        }
        TileRow(tall) {
            if (app.dhaal.ai.DhaalAi.on(androidx.compose.ui.platform.LocalContext.current)) Tile(Icons.Rounded.AutoAwesome, "Ask Dhaal AI", "Works on your phone", Modifier.weight(1f), onClick = onAi)
            Tile(Icons.Rounded.Masks, "Private tab", "Leaves no history", Modifier.weight(1f), onClick = onPrivate)
        }
        if (topSites.isNotEmpty()) {
            Column(Modifier.padding(horizontal = 4.dp)) {
                SitesHeader("Your sites", onClearSites) {
                    Text(it, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
                }
                topSites.distinctBy { baseDomain(hostOf(it.url)) }.take(8).chunked(4).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp)) {
                        row.forEach { s ->
                            Shortcut(hostOf(s.url), Modifier.weight(1f), onLongClick = { removeAsk = baseDomain(hostOf(s.url)) }) { onOpen(s.url) }
                        }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** Two tiles side by side, both as tall as the taller one (long titles, large system text). */
@Composable
private fun TileRow(tall: Boolean, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = if (tall) 156.dp else 0.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp), content = content)

/** The press every tile shares: it gives a little under the finger. */
@Composable
private fun Modifier.pressable(label: String?, onClick: () -> Unit): Modifier {
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.96f else 1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium), label = "tile")
    return this.scale(s).clip(RoundedCornerShape(28.dp)).clickable(press, ripple(), onClickLabel = label, role = Role.Button, onClick = onClick)
}

/**
 * Protection at a glance. A tap says how it works; it is not an off switch: the biggest tile on
 * the screen would be switched off by accident. Shields are turned off per site, under the address.
 */
@Composable
private fun ProtectionTile(blocked: Long, vpnOn: Boolean) {
    val scheme = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().pressable(if (open) "Hide details" else "How it works") { open = !open }
            .background(scheme.primary).padding(horizontal = 20.dp, vertical = 22.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Shield, null, tint = scheme.onPrimary, modifier = Modifier.size(64.dp))
            Spacer(Modifier.width(16.dp))
            Column {
                Text("You are protected", style = MaterialTheme.typography.headlineSmall, color = scheme.onPrimary)
                Text(
                    if (blocked > 0) "%,d".format(blocked) + " ads and trackers blocked" else "Ads and trackers are blocked",
                    style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = scheme.onPrimary,
                )
            }
        }
        AnimatedVisibility(open) {
            Text(
                (if (vpnOn) "The private VPN also hides where you are. " else "") +
                    "This is on for every site. If a page looks broken, open it, tap its address and turn protection off for that site only.",
                style = MaterialTheme.typography.bodyLarge, color = scheme.onPrimary, modifier = Modifier.padding(top = 14.dp),
            )
        }
    }
}

@Composable
private fun Tile(icon: ImageVector, title: String, note: String, modifier: Modifier, progress: Float? = null, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxHeight().heightIn(min = 116.dp).pressable(null, onClick).background(scheme.surfaceContainerHigh).padding(18.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Icon(icon, null, tint = scheme.primary, modifier = Modifier.size(30.dp))
        Column(Modifier.padding(top = 14.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = scheme.onSurface)
            Text(note, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = if (LocalDensity.current.fontScale > 1.15f) 2 else 1, overflow = TextOverflow.Ellipsis)
            if (progress != null) Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(scheme.surfaceContainerHighest)) {
                Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(4.dp).background(scheme.primary))
            }
        }
    }
}

/** The VPN (Tor) at a glance: off (grey), connecting with progress (amber), on with the exit country (green). */
@Composable
private fun TorPill(vpn: Vpn, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val (label, color) = when (vpn.status) {
        VpnStatus.On -> "VPN on · ${vpn.countryInfo.flag}" to Nova.Green
        VpnStatus.Connecting -> "VPN ${vpn.progress}%" to Color(0xFFFFC857)
        VpnStatus.Error -> "VPN error" to scheme.error
        VpnStatus.Off -> "VPN off" to scheme.onSurfaceVariant
    }
    Row(
        Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(scheme.surfaceContainerHigh)
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            .clickable(onClick = onClick).padding(horizontal = 12.dp)
            .semantics { contentDescription = "$label. Open" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(8.dp))
        Icon(Icons.Rounded.VpnLock, null, tint = color, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = scheme.onSurface)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Shortcut(host: String, modifier: Modifier, onLongClick: () -> Unit, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.9f else 1f, spring(Spring.DampingRatioMediumBouncy), label = "s")
    val (a, b) = tileColors(host)
    Column(
        modifier.combinedClickable(interactionSource = press, indication = null, onLongClick = onLongClick, onClick = onClick)
            .semantics { contentDescription = siteName(host) },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.scale(scale).size(58.dp).clip(RoundedCornerShape(20.dp)).background(scheme.surfaceContainerHigh)
                .border(1.dp, scheme.outlineVariant, RoundedCornerShape(20.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(Brush.linearGradient(listOf(a, b))), contentAlignment = Alignment.Center) {
                Text(siteName(host).firstOrNull()?.uppercase() ?: "?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(siteName(host).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
