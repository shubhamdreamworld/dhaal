package app.dhaal.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dhaal.browser.Tab

/**
 * The address bar + actions. Swipe sideways on the address pill to change tab, swipe up to
 * open the tab grid. Kept in the bottom thumb zone by default.
 */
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
) {
    val scheme = MaterialTheme.colorScheme
    val shape = if (bottom) RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp) else RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)
    Surface(
        color = scheme.surfaceContainerLow, shadowElevation = 0.dp,
        shape = shape,
        modifier = Modifier.border(1.dp, scheme.outlineVariant, shape),
    ) {
        // The bar's height never changes (the dynamic toolbar tells Gecko this height once).
        Box(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().then(if (bottom) Modifier.windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom).exclude(WindowInsets.tappableElement)) else Modifier)) {
            var drag by remember { mutableFloatStateOf(0f) }
            var dragY by remember { mutableFloatStateOf(0f) }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 2.dp)
                    .height(48.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(scheme.surfaceContainerHigh)
                    .pointerInput(tab.id) {
                        detectDragGestures(
                            onDragEnd = {
                                when {
                                    dragY < -80 -> onTabs()
                                    drag < -120 -> onSwipeTab(1)
                                    drag > 120 -> onSwipeTab(-1)
                                }
                                drag = 0f; dragY = 0f
                            },
                            onDragCancel = { drag = 0f; dragY = 0f },
                        ) { _, d -> drag += d.x; dragY += d.y }
                    }
                    .clickable(onClick = onAddress),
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
                    if (tab.isNewTab) "Search or type address" else tab.displayHost,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (tab.isNewTab) scheme.onSurfaceVariant else scheme.onSurface,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                shields()
                if (!tab.isNewTab) IconButton(onClick = onReloadOrStop) {
                    Icon(if (tab.loading) Icons.Rounded.Close else Icons.Rounded.Refresh, if (tab.loading) "Stop" else "Reload", Modifier.size(20.dp))
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp).height(52.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                IconButton(onClick = onHome) { Icon(Icons.Rounded.Home, "New tab page") }
                // The one accent button: Dhaal AI.
                Box(
                    Modifier.size(46.dp).clip(CircleShape)
                        .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(scheme.primary, scheme.tertiary)))
                        .clickable(onClick = onAi),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.AutoAwesome, "Dhaal AI", tint = Color.White) }
                IconButton(onClick = onTabs) { TabCounter(tabCount) }
                IconButton(onClick = onMenu) { Icon(Icons.Rounded.MoreVert, "Menu") }
            }
        }
        // Loading line drawn over the bar's edge, so it never changes the bar's height.
        if (tab.loading) LinearProgressIndicator(
            progress = { tab.progress },
            modifier = Modifier.align(if (bottom) Alignment.TopCenter else Alignment.BottomCenter).fillMaxWidth().height(2.dp),
            drawStopIndicator = {}, gapSize = 0.dp,
        )
        }
    }
}

@Composable
fun TabCounter(count: Int) {
    Box(
        Modifier.size(24.dp).border(2.dp, MaterialTheme.colorScheme.onSurface, RoundedCornerShape(6.dp)),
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
