package app.dhaal.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Vrpano
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dhaal.browser.BrowserViewModel
import app.dhaal.browser.SitePermissions
import org.mozilla.geckoview.GeckoSession.PermissionDelegate
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission

private fun iconOf(kind: Int) = when (kind) {
    PermissionDelegate.PERMISSION_GEOLOCATION -> Icons.Rounded.LocationOn
    PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION -> Icons.Rounded.Notifications
    PermissionDelegate.PERMISSION_PERSISTENT_STORAGE -> Icons.Rounded.Storage
    PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS -> Icons.Rounded.Movie
    PermissionDelegate.PERMISSION_XR -> Icons.Rounded.Vrpano
    PermissionDelegate.PERMISSION_TRACKING -> Icons.Rounded.Shield
    else -> Icons.Rounded.Widgets
}

/** One thing a site was allowed or refused, and the switch to change it. */
@Composable
fun SitePermissionRow(vm: BrowserViewModel, p: ContentPermission, modifier: Modifier = Modifier) {
    val protection = p.permission == PermissionDelegate.PERMISSION_TRACKING
    // Here "allow" means "allow tracking": say it the way the shield does.
    val choices = if (protection) listOf("On" to ContentPermission.VALUE_DENY, "Off" to ContentPermission.VALUE_ALLOW)
    else listOf("Allow" to ContentPermission.VALUE_ALLOW, "Ask" to SitePermissions.FORGET, "Block" to ContentPermission.VALUE_DENY)
    var value by remember(p) { mutableIntStateOf(p.value) }
    Column(modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(iconOf(p.permission), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(12.dp))
            Text(SitePermissions.name(p.permission), style = MaterialTheme.typography.bodyLarge)
        }
        Segments(choices.map { it.first }, choices.indexOfFirst { it.second == value }, Modifier.padding(top = 6.dp)) { i ->
            value = choices[i].second
            vm.runtime.storageController.setPermission(p, value)
        }
    }
}

/** Settings → What sites may do: every site you answered, and the ones with protection off. */
@Composable
fun SitesPage(vm: BrowserViewModel, onBack: () -> Unit) {
    var all by remember { mutableStateOf<List<ContentPermission>?>(null) }
    var open by remember { mutableStateOf<String?>(null) }
    var reset by remember { mutableStateOf(false) }
    var again by remember { mutableIntStateOf(0) }
    LaunchedEffect(again) { all = SitePermissions.all(vm.runtime) }
    val sites = all.orEmpty().groupBy { hostOf(it.uri) }.toSortedMap().toList()
    PageScaffold("What sites may do", onBack, actions = { if (sites.isNotEmpty()) TextButton(onClick = { reset = true }) { Text("Reset all") } }) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Text(
                    "Sites you gave an answer, and sites with protection off. Camera and microphone are asked for every time.",
                    Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (all != null && sites.isEmpty()) item { Empty(Icons.Rounded.Widgets, "Nothing yet", "When a site asks for your location or to send notifications, your answer appears here.") }
            items(sites, key = { it.first }) { (host, perms) ->
                Column(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable { open = if (open == host) null else host }.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(shape = RoundedCornerShape(10.dp), color = tileColors(host).first, modifier = Modifier.size(32.dp)) {
                            Box(contentAlignment = Alignment.Center) { Text(host.firstOrNull()?.uppercase() ?: "?", color = Color.White) }
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(host, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(perms.joinToString(" · ", transform = ::said), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    AnimatedVisibility(open == host) { Column(Modifier.padding(start = 66.dp, end = 20.dp, bottom = 12.dp)) { perms.forEach { SitePermissionRow(vm, it) } } }
                }
            }
        }
    }
    if (reset) AlertDialog(
        onDismissRequest = { reset = false },
        title = { Text("Reset all sites?") },
        text = { Text("Dhaal forgets your answers and protection is on everywhere again. Sites ask you when they need something.") },
        confirmButton = {
            TextButton(onClick = {
                reset = false
                all.orEmpty().forEach { vm.runtime.storageController.setPermission(it, if (it.permission == PermissionDelegate.PERMISSION_TRACKING) ContentPermission.VALUE_DENY else SitePermissions.FORGET) }
                again++
            }) { Text("Reset") }
        },
        dismissButton = { TextButton(onClick = { reset = false }) { Text("Cancel") } },
    )
}

private fun said(p: ContentPermission) = when {
    p.permission == PermissionDelegate.PERMISSION_TRACKING -> "Protection off"
    p.value == ContentPermission.VALUE_ALLOW -> SitePermissions.name(p.permission) + " allowed"
    else -> SitePermissions.name(p.permission) + " blocked"
}
