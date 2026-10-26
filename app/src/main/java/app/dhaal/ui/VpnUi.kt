package app.dhaal.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.VpnLock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.dhaal.browser.TorCountries
import app.dhaal.browser.Vpn
import app.dhaal.browser.VpnStatus

private val VpnGreen = Color(0xFF2EBD6B)
private val VpnAmber = Color(0xFFE8A317)

/** Toolbar VPN button: grey = off, amber = connecting, green = protected. */
@Composable
fun VpnButton(vpn: Vpn, onClick: () -> Unit) {
    val color = when (vpn.status) {
        VpnStatus.On -> VpnGreen
        VpnStatus.Connecting -> VpnAmber
        VpnStatus.Error -> MaterialTheme.colorScheme.error
        VpnStatus.Off -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    IconButton(onClick = onClick) {
        Box(contentAlignment = Alignment.Center) {
            if (vpn.status == VpnStatus.Connecting) CircularProgressIndicator(Modifier.size(30.dp), color = VpnAmber, strokeWidth = 2.dp)
            Icon(Icons.Rounded.VpnLock, if (vpn.status == VpnStatus.On) "VPN on" else "VPN", tint = color)
        }
    }
}

/** One big button. Everything else (which way into Tor works here) is automatic. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VpnSheet(vpn: Vpn, onCheckIp: (String) -> Unit, onMessage: (String) -> Unit, onDismiss: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val on = vpn.status == VpnStatus.On
    val connecting = vpn.status == VpnStatus.Connecting
    val ring by animateColorAsState(
        when { on -> VpnGreen; connecting -> VpnAmber; else -> scheme.outline }, label = "ring",
    )
    // Pulses only while connecting (it used to tick every frame even when there was nothing to show),
    // read in the draw phase so the sheet doesn't recompose per frame.
    val pulse = if (connecting) rememberInfiniteTransition(label = "pulse").animateFloat(
        1f, 1.08f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "scale",
    ) else null

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 28.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                when { on -> "You're protected"; connecting -> "Connecting"; else -> "VPN is off" },
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
            )
            Text(
                when {
                    on -> "${vpn.countryInfo.flag} Exit: ${vpn.countryInfo.name} · via ${vpn.route.label}" +
                        // Speed hints where the choice is what slows it down (26 Oct 2026).
                        (if (vpn.country.isNotEmpty()) "\nOne country only is slower: pick ⚡ Fastest for speed." else "") +
                        (if (vpn.route == app.dhaal.browser.TorRoute.Snowflake) "\nThis network blocks normal Tor, so Snowflake is used: it is slow." else "")
                    connecting -> vpn.message
                    else -> "Free, built in, nothing to set up."
                },
                style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))

            // The button.
            Box(
                Modifier.graphicsLayer { val s = pulse?.value ?: 1f; scaleX = s; scaleY = s }.size(168.dp).clip(CircleShape)
                    .background(Brush.radialGradient(listOf(ring.copy(alpha = 0.35f), ring.copy(alpha = 0.08f))))
                    .clickable { vpn.toggle() },
                contentAlignment = Alignment.Center,
            ) {
                if (connecting) CircularProgressIndicator(progress = { vpn.progress / 100f }, modifier = Modifier.size(150.dp), color = VpnAmber, strokeWidth = 6.dp, trackColor = Color.Transparent)
                Box(Modifier.size(116.dp).clip(CircleShape).background(ring), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.PowerSettingsNew, null, tint = Color.White, modifier = Modifier.size(44.dp))
                        Text(
                            when { on -> "ON"; connecting -> "${vpn.progress}%"; else -> "CONNECT" },
                            color = Color.White, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
            Spacer(Modifier.height(24.dp))

            Text("Exit country", style = MaterialTheme.typography.titleSmall, modifier = Modifier.fillMaxWidth())
            Text(
                "\"Fastest\" connects quickest. Picking a country can make it slower.",
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TorCountries.forEach { c ->
                    FilterChip(vpn.country == c.code, { vpn.setTorCountry(c.code); if (!vpn.enabled) vpn.connect() }, label = { Text("${c.flag} ${c.name}") })
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (on) TextButton(onClick = { if (vpn.newCircuit()) onMessage("New identity: new pages use a new address") }) {
                    Icon(Icons.Rounded.Autorenew, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("New identity")
                }
                TextButton(onClick = { onCheckIp("https://check.torproject.org/") }) {
                    Icon(Icons.Rounded.Public, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Check my IP")
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Works only inside Dhaal and uses the free Tor network: your traffic hops through 3 volunteer servers, so no one sees both who you are and what you visit. " +
                    "If your network blocks Tor, Dhaal disguises the connection automatically. Pages wait until it's ready, so nothing leaks. Dhaal has no servers and keeps no logs.",
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
            )
        }
    }
}
