package app.dhaal.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FindInPage
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Masks
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VpnLock
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dhaal.browser.Tab
import app.dhaal.browser.VpnStatus

/** What the tools under the address can do. */
enum class Tool { Ask, Share, Bookmark, Find, Private, Vpn, Downloads, All }

/**
 * Under the address: protection for this site first, then the eight things people use most,
 * with their names, then the address itself. The address sits where the bar's was, so tapping
 * the same spot twice starts typing (a new search is never further than that).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolsSheet(
    tab: Tab,
    bookmarked: Boolean,
    vpn: VpnStatus,
    onShields: (Boolean) -> Unit,
    onShieldsDetails: () -> Unit,
    onSiteInfo: () -> Unit,
    onSearch: () -> Unit,
    onHome: () -> Unit,
    onReloadOrStop: () -> Unit,
    onTool: (Tool) -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val insecure = tab.url.startsWith("http://")
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 10.dp)) {
            // ---- protection for this site ----
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.weight(1f).heightIn(min = 60.dp).clip(RoundedCornerShape(16.dp))
                        .clickable(onClickLabel = "What is blocked here", role = Role.Button, onClick = onShieldsDetails).padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Shield, null, tint = if (tab.shieldsOn) scheme.primary else scheme.onSurfaceVariant, modifier = Modifier.size(30.dp))
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(if (tab.shieldsOn) "Protection is on" else "Protection is off here", style = MaterialTheme.typography.titleMedium)
                        Text(
                            when {
                                !tab.shieldsOn -> "This site can track you"
                                tab.blocked == 1 -> "1 ad or tracker blocked on this page"
                                tab.blocked > 1 -> "${tab.blocked} ads and trackers blocked on this page"
                                else -> "Ads and trackers are blocked here"
                            },
                            style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Switch(tab.shieldsOn, onShields, Modifier.semantics { contentDescription = "Protection on ${tab.displayHost}" })
            }
            if (insecure) Row(
                Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(16.dp)).background(scheme.error.copy(alpha = 0.16f))
                    .clickable(role = Role.Button, onClick = onSiteInfo).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Warning, null, tint = scheme.error, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text("Not secure: others on this network can see this page", style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(12.dp))

            // ---- the tools ----
            val vpnLabel = when (vpn) { VpnStatus.On -> "VPN on"; VpnStatus.Connecting -> "Connecting"; else -> "VPN" }
            val tools = listOf(
                Triple(Tool.Ask, Icons.Rounded.AutoAwesome, "Ask AI"),
                Triple(Tool.Share, Icons.Rounded.Share, "Share"),
                Triple(Tool.Bookmark, if (bookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, if (bookmarked) "Saved" else "Bookmark"),
                Triple(Tool.Find, Icons.Rounded.FindInPage, "Find"),
                Triple(Tool.Private, Icons.Rounded.Masks, "Private tab"),
                Triple(Tool.Vpn, Icons.Rounded.VpnLock, vpnLabel),
                Triple(Tool.Downloads, Icons.Rounded.Download, "Downloads"),
                Triple(Tool.All, Icons.Rounded.Apps, "All tools"),
            )
            tools.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    row.forEach { (tool, icon, label) ->
                        ToolButton(icon, label, lit = tool == Tool.Bookmark && bookmarked || tool == Tool.Vpn && vpn == VpnStatus.On, Modifier.weight(1f)) { onTool(tool) }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))

            // ---- the address, where the bar's was ----
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onHome) { Icon(Icons.Rounded.Home, "Home") }
                Row(
                    Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(26.dp)).background(scheme.surfaceContainerHighest)
                        .clickable(onClickLabel = "Search or type address", role = Role.Button, onClick = onSearch).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Search, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("Search or edit address", style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = onReloadOrStop) { Icon(if (tab.loading) Icons.Rounded.Close else Icons.Rounded.Refresh, if (tab.loading) "Stop" else "Reload") }
            }
        }
    }
}

@Composable
private fun ToolButton(icon: ImageVector, label: String, lit: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(shape = RoundedCornerShape(20.dp), color = if (lit) scheme.primary else scheme.surfaceContainerHighest, modifier = Modifier.size(56.dp)) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, null, tint = if (lit) scheme.onPrimary else scheme.onSurface, modifier = Modifier.size(24.dp)) }
        }
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
    }
}
