package app.dhaal.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Masks
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dhaal.browser.Tab
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * The floating toolbar: one rounded card that hovers over the page (M3 Expressive's floating
 * toolbar), with the address pill on top and the actions under it.
 *
 * Address pill gestures (each with a haptic tick): swipe sideways to change tab (the pill
 * follows the finger and springs back), swipe up for the tab grid, long-press for a quick
 * menu (copy link, paste and go, share, new private tab).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Toolbar(
    tab: Tab,
    tabCount: Int,
    onAddress: () -> Unit,
    onSiteInfo: () -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onHome: () -> Unit,
    onTabs: () -> Unit,
    onMenu: () -> Unit,
    onReloadOrStop: () -> Unit,
    onSwipeTab: (Int) -> Unit,
    onAi: () -> Unit = {},
    extraActions: @Composable () -> Unit = {},
    shields: @Composable () -> Unit = {},
    bottom: Boolean = true,
    onPasteAndGo: (String) -> Unit = {},
    onShare: () -> Unit = {},
    onNewPrivate: () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val shape = RoundedCornerShape(28.dp)
    // The bar's height never changes (the dynamic toolbar tells Gecko this height once).
    Box(
        Modifier.fillMaxWidth()
            .then(if (bottom) Modifier.windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom).exclude(WindowInsets.tappableElement)) else Modifier)
            .padding(horizontal = 10.dp)
            .padding(top = if (bottom) 4.dp else 6.dp, bottom = if (bottom) 8.dp else 4.dp),
    ) {
        // Opaque on purpose: translucent pixels over the page's SurfaceView show the page far
        // more than their alpha suggests. The "glass" is a lit edge and a soft top gradient.
        Surface(
            color = scheme.surfaceContainer, shape = shape, shadowElevation = 8.dp,
            modifier = Modifier.border(
                1.dp,
                Brush.verticalGradient(listOf(Nova.Accent.copy(alpha = 0.38f), scheme.outlineVariant.copy(alpha = 0.6f))),
                shape,
            ),
        ) {
            Box(Modifier.background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.045f), Color.Transparent)))) {
                Column(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 2.dp)) {
                    // ---- address pill ----
                    val swipe = remember(tab.id) { Animatable(0f) }
                    var dragX by remember { mutableFloatStateOf(0f) }
                    var dragY by remember { mutableFloatStateOf(0f) }
                    var ticked by remember { mutableStateOf(false) }
                    var quickMenu by remember { mutableStateOf(false) }
                    val limit = with(density) { 72.dp.toPx() }
                    Box {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .graphicsLayer {
                                    translationX = swipe.value
                                    alpha = 1f - (abs(swipe.value) / (limit * 3)).coerceAtMost(0.3f)
                                }
                                .clip(RoundedCornerShape(24.dp))
                                .background(scheme.surfaceContainerHighest)
                                .pointerInput(tab.id) {
                                    detectDragGestures(
                                        onDragStart = { dragX = 0f; dragY = 0f; ticked = false },
                                        onDragEnd = {
                                            when {
                                                dragY < -80 && abs(dragY) > abs(dragX) -> { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onTabs() }
                                                dragX < -120 -> { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onSwipeTab(1) }
                                                dragX > 120 -> { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onSwipeTab(-1) }
                                            }
                                            dragX = 0f; dragY = 0f
                                            scope.launch { swipe.animateTo(0f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium)) }
                                        },
                                        onDragCancel = {
                                            dragX = 0f; dragY = 0f
                                            scope.launch { swipe.animateTo(0f, spring(Spring.DampingRatioMediumBouncy)) }
                                        },
                                    ) { _, d ->
                                        dragX += d.x; dragY += d.y
                                        if (!ticked && (abs(dragX) > 120 || dragY < -80)) { ticked = true; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                                        if (abs(dragX) > abs(dragY)) scope.launch { swipe.snapTo((dragX * 0.5f).coerceIn(-limit, limit)) }
                                    }
                                }
                                .combinedClickable(
                                    onClickLabel = "Search or type address",
                                    onLongClickLabel = "Quick actions",
                                    onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); quickMenu = true },
                                    onClick = onAddress,
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // Site info: a settings-style icon, not a padlock (people read the padlock as "safe").
                            val insecure = !tab.isNewTab && tab.url.startsWith("http://")
                            IconButton(onClick = onSiteInfo, enabled = !tab.isNewTab) {
                                Icon(
                                    if (insecure) Icons.Rounded.Warning else if (tab.isNewTab) Icons.Rounded.Search else Icons.Rounded.Tune,
                                    if (insecure) "Not secure: site information" else "Site information",
                                    tint = if (insecure) scheme.error else scheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            if (insecure) {
                                Text("Not secure", color = scheme.error, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(
                                if (tab.isNewTab) "Search or ask anything" else tab.displayHost,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (tab.isNewTab) FontWeight.Normal else FontWeight.Medium,
                                color = if (tab.isNewTab) scheme.onSurfaceVariant else scheme.onSurface,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            shields()
                            if (!tab.isNewTab) IconButton(onClick = onReloadOrStop) {
                                Icon(if (tab.loading) Icons.Rounded.Close else Icons.Rounded.Refresh, if (tab.loading) "Stop" else "Reload", Modifier.size(20.dp))
                            }
                        }
                        // Loading line along the bottom of the pill.
                        if (tab.loading) LinearProgressIndicator(
                            progress = { tab.progress },
                            modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 18.dp).fillMaxWidth().height(2.dp).clip(RoundedCornerShape(1.dp)),
                            color = Nova.AccentSoft, trackColor = Color.Transparent,
                            drawStopIndicator = {}, gapSize = 0.dp,
                        )
                        QuickMenu(
                            open = quickMenu, tab = tab, onDismiss = { quickMenu = false },
                            onCopy = {
                                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Link", tab.url))
                                Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
                            },
                            onPaste = {
                                // Reads the clipboard only when tapped (Android shows its "pasted" notice).
                                val text = context.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                                if (!text.isNullOrBlank()) onPasteAndGo(text) else Toast.makeText(context, "Nothing to paste", Toast.LENGTH_SHORT).show()
                            },
                            onShare = onShare, onNewPrivate = onNewPrivate,
                        )
                    }
                    // ---- actions ----
                    Row(
                        Modifier.fillMaxWidth().height(54.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BarIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
                        BarIcon(Icons.Rounded.Home, "New tab page", onHome)
                        AiOrb(onAi)
                        BouncyButton("Tabs: $tabCount open", onTabs) { TabCounter(tabCount) }
                        BarIcon(Icons.Rounded.MoreVert, "Menu", onMenu)
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickMenu(open: Boolean, tab: Tab, onDismiss: () -> Unit, onCopy: () -> Unit, onPaste: () -> Unit, onShare: () -> Unit, onNewPrivate: () -> Unit) {
    DropdownMenu(open, onDismiss, shape = RoundedCornerShape(18.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
        if (!tab.isNewTab) DropdownMenuItem({ Text("Copy link") }, { onDismiss(); onCopy() }, leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) })
        DropdownMenuItem({ Text("Paste and go") }, { onDismiss(); onPaste() }, leadingIcon = { Icon(Icons.Rounded.ContentPaste, null) })
        if (!tab.isNewTab) DropdownMenuItem({ Text("Share") }, { onDismiss(); onShare() }, leadingIcon = { Icon(Icons.Rounded.Share, null) })
        DropdownMenuItem({ Text("New private tab") }, { onDismiss(); onNewPrivate() }, leadingIcon = { Icon(Icons.Rounded.Masks, null) })
    }
}

/** A 48 dp icon button that dips on press with a spring. */
@Composable
private fun BarIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    BouncyButton(label, onClick) { Icon(icon, null, tint = MaterialTheme.colorScheme.onSurface) }
}

@Composable
private fun BouncyButton(label: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.86f else 1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium), label = "press")
    Box(
        Modifier.size(48.dp).scale(s).clip(CircleShape)
            .clickable(interactionSource = press, indication = androidx.compose.material3.ripple(bounded = true), onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** The one accent button: Dhaal AI. */
@Composable
private fun AiOrb(onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.88f else 1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium), label = "orb")
    Box(
        Modifier.size(width = 64.dp, height = 44.dp).scale(s).clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(scheme.primary, scheme.tertiary)))
            .clickable(interactionSource = press, indication = androidx.compose.material3.ripple(color = Color.White)) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick()
            }
            .semantics { contentDescription = "Dhaal AI" },
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White) }
}

@Composable
fun TabCounter(count: Int) {
    // A little spring bump whenever the count changes.
    val bump = remember { Animatable(1f) }
    LaunchedEffect(count) { bump.snapTo(1.25f); bump.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow)) }
    Box(
        Modifier.size(24.dp).scale(bump.value).border(2.dp, MaterialTheme.colorScheme.onSurface, RoundedCornerShape(7.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(if (count > 99) ":D" else "$count", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
fun Chip(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text, style = MaterialTheme.typography.labelSmall, color = color, fontWeight = FontWeight.Bold,
        modifier = modifier.clip(RoundedCornerShape(8.dp)).background(color.copy(alpha = 0.16f)).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}
