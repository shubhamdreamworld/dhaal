package app.dhaal.ui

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
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Masks
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dhaal.browser.BrowserViewModel
import app.dhaal.browser.Tab

/** Card grid of open tabs (cards beat side-swiping in tab-switching studies). */
@Composable
fun TabsGrid(vm: BrowserViewModel, onDismiss: () -> Unit) {
    var privateMode by remember { mutableStateOf(vm.selected?.private == true) }
    val list = vm.tabs.filter { it.private == privateMode }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                        SegmentedButton(!privateMode, { privateMode = false }, SegmentedButtonDefaults.itemShape(0, 2), label = { Text("Tabs (${vm.tabs.count { !it.private }})") })
                        SegmentedButton(privateMode, { privateMode = true }, SegmentedButtonDefaults.itemShape(1, 2), label = { Text("Private (${vm.tabs.count { it.private }})") }, icon = { Icon(Icons.Rounded.Masks, null, Modifier.size(18.dp)) })
                    }
                    TextButton(onClick = onDismiss) { Text("Done") }
                }
                if (list.isEmpty()) {
                    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(if (privateMode) Icons.Rounded.Masks else Icons.Rounded.Language, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(12.dp))
                        Text(if (privateMode) "No private tabs" else "No tabs", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (privateMode) "Private tabs keep no history, cookies or form data after you close them." else "Tap + to open a tab.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        GridCells.Fixed(2),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 120.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(list, key = { it.id }) { tab ->
                            TabCard(tab, selected = tab.id == vm.selectedId, onOpen = { vm.select(tab.id); onDismiss() }, onClose = { vm.closeTab(tab.id) })
                        }
                    }
                }
            }
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (list.isNotEmpty()) TextButton(onClick = { vm.closeAll(privateMode) }) { Text("Close all") }
                Spacer(Modifier.weight(1f))
                ExtendedFloatingActionButton(
                    onClick = { vm.newTab(private = privateMode); onDismiss() },
                    icon = { Icon(Icons.Rounded.Add, null) },
                    text = { Text(if (privateMode) "Private tab" else "New tab") },
                )
            }
        }
    }
}

@Composable
private fun TabCard(tab: Tab, selected: Boolean, onOpen: () -> Unit, onClose: () -> Unit) {
    val dismiss = rememberSwipeToDismissBoxState()
    LaunchedEffect(dismiss.currentValue) {
        if (dismiss.currentValue != androidx.compose.material3.SwipeToDismissBoxValue.Settled) onClose()
    }
    val scheme = MaterialTheme.colorScheme
    SwipeToDismissBox(dismiss, backgroundContent = {}) {
        Column(
            Modifier
                .clip(RoundedCornerShape(18.dp))
                .border(if (selected) 2.dp else 1.dp, if (selected) scheme.primary else scheme.outlineVariant, RoundedCornerShape(18.dp))
                .background(scheme.surfaceContainer)
                .clickable(onClick = onOpen),
        ) {
            Row(Modifier.fillMaxWidth().padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    tab.title.ifBlank { if (tab.isNewTab) "New tab" else tab.displayHost },
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) { Icon(Icons.Rounded.Close, "Close tab", Modifier.size(18.dp)) }
            }
            Box(Modifier.fillMaxWidth().aspectRatio(0.78f).background(scheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                val thumb = tab.thumbnail
                if (thumb != null) Image(thumb.asImageBitmap(), null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
                else {
                    val (a, _) = tileColors(tab.displayHost)
                    Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(a), contentAlignment = Alignment.Center) {
                        Text(tab.displayHost.firstOrNull()?.uppercase() ?: "+", color = androidx.compose.ui.graphics.Color.White, style = MaterialTheme.typography.titleLarge)
                    }
                }
            }
            Text(
                if (tab.isNewTab) "New tab" else tab.displayHost, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp).width(200.dp),
            )
        }
    }
}
