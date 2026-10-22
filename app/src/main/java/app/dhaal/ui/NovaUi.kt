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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Lock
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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
 * The default new-tab page: calm and clean like Brave's, futuristic through light and motion
 * rather than decoration. One accent colour, one soft glow. Top to bottom: privacy and Tor
 * status, search, an AI prompt box, continue reading, then your sites.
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
    onAsk: (String) -> Unit = {},
    continueReading: ContinueReading? = null,
) {
    val scheme = MaterialTheme.colorScheme
    var removeAsk by remember { mutableStateOf<String?>(null) }
    RemoveSiteDialog(removeAsk, onDismiss = { removeAsk = null }) { onRemoveSite(it); removeAsk = null }

    Box(Modifier.fillMaxSize().background(scheme.background)) {
        Glow()
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 20.dp)) {
            // Brand + Tor status.
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(Brush.linearGradient(listOf(Nova.Accent, Nova.AccentSoft))), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Shield, null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(10.dp))
                Text("Dhaal", style = MaterialTheme.typography.titleLarge, color = scheme.onSurface)
                Spacer(Modifier.weight(1f))
                if (vpn != null) TorPill(vpn, onVpn)
            }

            Spacer(Modifier.height(44.dp))
            Text("Browse privately.\nAsk anything.", style = MaterialTheme.typography.headlineLarge, color = scheme.onSurface)
            Spacer(Modifier.height(20.dp))
            SearchBarHero(onSearch, onAi)
            Spacer(Modifier.height(12.dp))
            AiPromptBox(onAsk)

            Spacer(Modifier.height(18.dp))
            PrivacyCard(blocked, vpn)

            if (continueReading != null) {
                Spacer(Modifier.height(12.dp))
                ContinueCard(continueReading) { onOpen(continueReading.url) }
            }

            if (topSites.isNotEmpty()) {
                Spacer(Modifier.height(26.dp))
                SitesHeader("Your sites", onClearSites) {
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
            Spacer(Modifier.height(32.dp))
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

/** Tor at a glance: off (grey), connecting with progress (amber), on with the exit country (green). */
@Composable
private fun TorPill(vpn: Vpn, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val (label, color) = when (vpn.status) {
        VpnStatus.On -> "Tor on · ${vpn.countryInfo.flag}" to Nova.Green
        VpnStatus.Connecting -> "Tor ${vpn.progress}%" to Color(0xFFFFC857)
        VpnStatus.Error -> "Tor error" to scheme.error
        VpnStatus.Off -> "Tor off" to scheme.onSurfaceVariant
    }
    Row(
        Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(scheme.surfaceContainerHigh)
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            .clickable(onClick = onClick).padding(horizontal = 12.dp)
            .semantics { contentDescription = "$label. Open VPN" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(8.dp))
        Icon(Icons.Rounded.VpnLock, null, tint = color, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = scheme.onSurface)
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
            .background(scheme.surfaceContainerHigh)
            .border(1.dp, Brush.horizontalGradient(listOf(Nova.Accent.copy(alpha = 0.6f), Color.White.copy(alpha = 0.06f))), RoundedCornerShape(30.dp))
            .clickable(interactionSource = press, indication = null, onClick = onSearch)
            .padding(start = 20.dp, end = 6.dp)
            .semantics { contentDescription = "Search or type address" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = scheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text("Search or type address", style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Nova.Accent, Color(0xFF6FD3FF)))).clickable(onClick = onAi)
                .semantics { contentDescription = "Open Dhaal AI" },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White) }
    }
}

/** Type a question and the AI sheet opens with the answer streaming. */
@Composable
private fun AiPromptBox(onAsk: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var q by remember { mutableStateOf("") }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    fun send() { val t = q.trim(); if (t.isNotEmpty()) { q = ""; keyboard?.hide(); focusManager.clearFocus(); onAsk(t) } }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(Brush.verticalGradient(listOf(Nova.Accent.copy(alpha = 0.14f), scheme.surfaceContainer)))
            .border(1.dp, scheme.outlineVariant, RoundedCornerShape(24.dp))
            .padding(start = 18.dp, end = 6.dp, top = 12.dp, bottom = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = Nova.AccentSoft, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Dhaal AI", style = MaterialTheme.typography.labelLarge, color = Nova.AccentSoft)
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Rounded.Lock, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(12.dp))
            Spacer(Modifier.width(4.dp))
            Text("on your phone", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).padding(vertical = 12.dp)) {
                if (q.isEmpty()) Text("Ask anything…", style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant)
                BasicTextField(
                    // Enter sends (a hardware or IME newline never ends up in the question).
                    q, { v -> if (v.endsWith('\n')) { q = v.trim(); send() } else q = v },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
                    cursorBrush = SolidColor(Nova.Accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send() }),
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Ask Dhaal AI anything" },
                )
            }
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(if (q.isBlank()) Color.Transparent else Nova.Accent).clickable { send() },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Rounded.Send, "Ask", tint = if (q.isBlank()) scheme.onSurfaceVariant else Color.White) }
        }
    }
}

/** What Dhaal is doing for you, in plain words. */
@Composable
private fun PrivacyCard(blocked: Long, vpn: Vpn?) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(scheme.surfaceContainer)
            .border(1.dp, scheme.outlineVariant, RoundedCornerShape(24.dp)).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(Nova.Accent.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Shield, null, tint = Nova.AccentSoft)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (blocked > 0) "%,d".format(blocked) + " trackers and ads blocked" else "Shields up",
                style = MaterialTheme.typography.titleMedium, color = scheme.onSurface,
            )
            Text(
                when (vpn?.status) {
                    VpnStatus.On -> "Tor hides your IP · nothing leaves your phone"
                    else -> "No telemetry · AI runs on your phone"
                },
                style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ContinueCard(item: ContinueReading, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(scheme.surfaceContainer)
            .border(1.dp, scheme.outlineVariant, RoundedCornerShape(24.dp))
            .clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 14.dp)
            .semantics { contentDescription = "Continue reading ${item.title}" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val (a, b) = tileColors(hostOf(item.url))
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(a, b))), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Rounded.MenuBook, null, tint = Color.White, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Continue reading", style = MaterialTheme.typography.labelMedium, color = Nova.AccentSoft)
            Text(item.title, style = MaterialTheme.typography.titleSmall, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(item.note.ifEmpty { hostOf(item.url) }, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            item.progress?.let { p ->
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(scheme.surfaceContainerHighest)) {
                    Box(Modifier.fillMaxWidth(p.coerceIn(0f, 1f)).height(4.dp).background(Nova.Accent))
                }
            }
        }
        Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = scheme.onSurfaceVariant)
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
