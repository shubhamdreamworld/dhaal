package app.dhaal.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.dhaal.browser.Shields
import app.dhaal.browser.Tab
import org.mozilla.geckoview.GeckoView

/** The Shields panel: the one switch most people need first, details after. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShieldsSheet(shields: Shields, tab: Tab, trackingOn: Boolean, onToggle: (Boolean) -> Unit, onAdvanced: () -> Unit, onDismiss: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(CircleShape).background(if (trackingOn) scheme.primaryContainer else scheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Shield, null, tint = if (trackingOn) scheme.onPrimaryContainer else scheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (trackingOn) "Protection is on" else "Protection is off", style = MaterialTheme.typography.titleLarge)
                    Text("for ${tab.displayHost}", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                }
                Switch(trackingOn, onToggle)
            }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Stat("${tab.blocked}", "blocked on\nthis page", Modifier.weight(1f))
                Stat("%,d".format(shields.totalBlocked), "blocked\nsince install", Modifier.weight(1f))
            }
            Spacer(Modifier.height(16.dp))
            Text(
                if (trackingOn) "Ads, trackers, cookie banners and pop-ups are blocked on this site. If the page looks broken, turn protection off for it."
                else "Protection is off for this site. Turn it back on above.",
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = onAdvanced, enabled = shields.ready, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Tune, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Ad blocker controls (uBlock Origin)")
            }
        }
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier) {
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = modifier) {
        Column(Modifier.padding(16.dp)) {
            Text(value, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** uBlock Origin's own popup, rendered from the session it asked us to open. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UboPopupSheet(shields: Shields) {
    val session = shields.popup ?: return
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = { shields.closePopup() }, sheetState = state) {
        AndroidView(
            factory = { ctx -> GeckoView(ctx).apply { setSession(session) } },
            modifier = Modifier.fillMaxWidth().height(560.dp).navigationBarsPadding(),
        )
    }
}

/** New-tab page card: how much Shields has blocked so far. */
@Composable
fun StatsCard(total: Long) {
    if (total <= 0) return
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Shield, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Spacer(Modifier.width(12.dp))
            Column {
                Text("%,d ads & trackers blocked".format(total), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                // Brave's estimate is ~50 ms saved per blocked request; ours is a rough, conservative figure.
                Text("≈ ${formatSaved(total * 50)} of loading saved", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
    }
}

private fun formatSaved(ms: Long): String {
    val s = ms / 1000
    return when {
        s < 60 -> "$s s"
        s < 3600 -> "${s / 60} min"
        else -> "%.1f h".format(s / 3600f)
    }
}
