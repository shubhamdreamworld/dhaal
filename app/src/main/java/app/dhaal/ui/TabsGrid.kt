package app.dhaal.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Masks
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dhaal.browser.BrowserViewModel
import app.dhaal.browser.Tab

/**
 * Open tabs as a card grid (cards beat side-swiping in tab-switching studies). Swipe a card
 * sideways to close it; the others glide into place. Private tabs have their own section, and
 * ✦ Tidy asks the on-device AI to group your tabs.
 */
@Composable
fun TabsGrid(vm: BrowserViewModel, onTidy: () -> Unit = {}, onDismiss: () -> Unit) {
    var privateMode by remember { mutableStateOf(vm.selected?.private == true) }
    val list = vm.tabs.filter { it.private == privateMode }
    val normalCount = vm.tabs.count { !it.private }
    val privateCount = vm.tabs.count { it.private }
    val scheme = MaterialTheme.colorScheme
    // Opens at the tab you are on, not at the oldest one.
    val at = remember(privateMode) { list.indexOfFirst { it.id == vm.selectedId }.let { if (it < 0) list.lastIndex else it }.coerceAtLeast(0) }
    val grid = androidx.compose.runtime.key(privateMode) { androidx.compose.foundation.lazy.grid.rememberLazyGridState(initialFirstVisibleItemIndex = if (at < 4) 0 else at / 2 * 2 - 2) }
    // Undo stays in reach for a while after closing something here.
    var undo by remember { mutableStateOf<String?>(null) }
    fun closing(what: String) { undo = if (privateMode) null else what }
    LaunchedEffect(vm.closed.size, undo) { if (undo != null) { kotlinx.coroutines.delay(10_000); undo = null } }
    BackHandler { onDismiss() }
    Surface(Modifier.fillMaxSize(), color = scheme.background) {
        CompositionLocalProvider(LocalContentColor provides scheme.onSurface) {
            Box(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().statusBarsPadding()) {
                    // Header: title, Tidy (AI), Done.
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (privateMode) "Private" else "Tabs", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                        if (!privateMode && list.count { !it.isNewTab } >= 3 && app.dhaal.ai.DhaalAi.on(androidx.compose.ui.platform.LocalContext.current)) Row(
                            Modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).background(Nova.Accent.copy(alpha = 0.22f))
                                .clickable(onClick = onTidy).padding(horizontal = 14.dp)
                                .semantics { contentDescription = "Tidy tabs with Dhaal AI" },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, null, tint = Nova.AccentSoft, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Tidy", style = MaterialTheme.typography.labelLarge)
                        }
                        TextButton(onClick = onDismiss) { Text("Done") }
                    }
                    // Normal | Private.
                    Row(
                        Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth().height(48.dp)
                            .clip(RoundedCornerShape(24.dp)).background(scheme.surfaceContainerHigh).padding(4.dp),
                    ) {
                        SegmentPill("Tabs · $normalCount", null, !privateMode, Nova.Accent, Modifier.weight(1f)) { privateMode = false }
                        SegmentPill("Private · $privateCount", Icons.Rounded.Masks, privateMode, Color(0xFF9B6BFF), Modifier.weight(1f)) { privateMode = true }
                    }
                    LazyVerticalGrid(
                        GridCells.Adaptive(150.dp),
                        state = grid,
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 120.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        if (privateMode) item(span = { GridItemSpan(maxLineSpan) }, key = "private-note") {
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0xFF9B6BFF).copy(alpha = 0.14f)).padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.Masks, null, tint = Color(0xFFC6B0FF))
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    "Private tabs keep no history, cookies or form data after you close them, and block screenshots.",
                                    style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (list.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }, key = "empty") {
                            Column(Modifier.fillMaxWidth().padding(top = 80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(if (privateMode) Icons.Rounded.Masks else Icons.Rounded.Language, null, Modifier.size(56.dp), tint = scheme.primary)
                                Spacer(Modifier.height(12.dp))
                                Text(if (privateMode) "No private tabs" else "No tabs", style = MaterialTheme.typography.titleMedium)
                                Text("Tap + to open one.", color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        items(list, key = { it.id }) { tab ->
                            TabCard(
                                tab, selected = tab.id == vm.selectedId,
                                onOpen = { vm.select(tab.id); onDismiss() },
                                onClose = { if (!tab.isNewTab) closing("Closed “${tab.title.ifBlank { siteName(tab.displayHost) }}”"); vm.closeByHand(tab.id) },
                                load = { vm.loadPicture(tab) },
                                modifier = Modifier.animateItem(fadeInSpec = spring(stiffness = Spring.StiffnessMediumLow), placementSpec = spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow), fadeOutSpec = spring(stiffness = Spring.StiffnessMedium)),
                            )
                        }
                    }
                }
                // Bottom actions in thumb reach, on a dark fade so the cards don't run into them.
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Brush.verticalGradient(0f to Color.Transparent, 0.35f to scheme.background.copy(alpha = 0.94f), 1f to scheme.background))
                        .navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 12.dp),
                ) {
                undo?.let { said ->
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(16.dp)).background(scheme.surfaceContainerHighest).padding(start = 16.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(said, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        TextButton(onClick = { undo = null; vm.undoClose() }) { Text("Undo") }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (list.isNotEmpty()) TextButton(onClick = { closing(if (list.size == 1) "Closed 1 tab" else "Closed ${list.size} tabs"); vm.closeAll(privateMode) }) { Text("Close all") }
                    else if (!privateMode && vm.closed.isNotEmpty() && undo == null) TextButton(onClick = { vm.undoClose() }) { Text("Reopen closed") }
                    Spacer(Modifier.weight(1f))
                    Row(
                        Modifier.height(56.dp).clip(RoundedCornerShape(28.dp))
                            .background(Brush.linearGradient(listOf(scheme.primary, scheme.tertiary)))
                            .clickable { vm.newTab(private = privateMode); onDismiss() }
                            .padding(horizontal = 22.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Add, null, tint = Color.White)
                        Spacer(Modifier.width(8.dp))
                        Text(if (privateMode) "Private tab" else "New tab", style = MaterialTheme.typography.labelLarge, color = Color.White)
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun SegmentPill(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, selected: Boolean, accent: Color, modifier: Modifier, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) accent.copy(alpha = 0.32f) else Color.Transparent, label = "seg")
    Row(
        modifier.fillMaxSize().clip(RoundedCornerShape(20.dp)).background(bg).clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)) }
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TabCard(tab: Tab, selected: Boolean, onOpen: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier, load: suspend () -> Unit = {}) {
    LaunchedEffect(tab) { load() }
    val dismiss = rememberSwipeToDismissBoxState()
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(dismiss.currentValue) {
        if (dismiss.currentValue != SwipeToDismissBoxValue.Settled) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onClose() }
    }
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(22.dp)
    SwipeToDismissBox(dismiss, backgroundContent = {}, modifier = modifier) {
        // Fades as you swipe it away.
        val gone = runCatching { kotlin.math.abs(dismiss.requireOffset()) }.getOrDefault(0f)
        Box(
            Modifier.graphicsLayer { alpha = (1f - gone / 700f).coerceIn(0.2f, 1f) }
                .clip(shape)
                .background(scheme.surfaceContainer)
                .border(if (selected) 2.dp else 1.dp, if (selected) Nova.Accent else scheme.outlineVariant, shape)
                .clickable(onClick = onOpen)
                .semantics { contentDescription = tab.title.ifBlank { tab.displayHost } + if (selected) ", current tab" else "" },
        ) {
            Box(Modifier.fillMaxWidth().aspectRatio(0.72f).background(scheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                val thumb = tab.thumbnail
                if (thumb != null) Image(thumb.asImageBitmap(), null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
                else {
                    val (a, b) = tileColors(tab.displayHost)
                    Box(Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(listOf(a, b))), contentAlignment = Alignment.Center) {
                        Text(if (tab.isNewTab) "+" else siteName(tab.displayHost).firstOrNull()?.uppercase() ?: "?", color = Color.White, style = MaterialTheme.typography.headlineSmall)
                    }
                }
            }
            // Title over a dark fade at the bottom of the card.
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF00B0D12))))
                    .padding(start = 10.dp, end = 10.dp, top = 26.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val (a, _) = tileColors(tab.displayHost)
                Box(Modifier.size(20.dp).clip(RoundedCornerShape(6.dp)).background(a), contentAlignment = Alignment.Center) {
                    Text(if (tab.isNewTab) "+" else siteName(tab.displayHost).firstOrNull()?.uppercase() ?: "+", color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    tab.title.ifBlank { if (tab.isNewTab) "New tab" else tab.displayHost },
                    style = MaterialTheme.typography.labelLarge, color = Color.White,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
            }
            // Close: a 48 dp target around a small round button.
            Box(
                Modifier.align(Alignment.TopEnd).size(48.dp).clickable(onClick = onClose).semantics { contentDescription = "Close tab" },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(28.dp).clip(CircleShape).background(Color(0xE60B0D12)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}
