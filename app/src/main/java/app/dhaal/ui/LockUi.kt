package app.dhaal.ui

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import app.dhaal.browser.AppLock
import kotlinx.coroutines.delay

/** Full-screen PIN pad shown while Dhaal is locked. */
@Composable
fun LockScreen(lock: AppLock, biometricAvailable: Boolean, onBiometric: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) { if (lock.useBiometric && biometricAvailable) onBiometric() }
    LaunchedEffect(lock.blockedUntil) {
        while (SystemClock.elapsedRealtime() < lock.blockedUntil) { now = SystemClock.elapsedRealtime(); delay(500) }
        now = SystemClock.elapsedRealtime()
    }
    val waitSec = ((lock.blockedUntil - now) / 1000).coerceAtLeast(0)
    fun press(d: String) {
        if (waitSec > 0 || pin.length >= 8) return
        pin += d
        error = null
    }
    fun submit() {
        if (pin.length < 4) return
        if (!lock.tryPin(pin)) { error = "Wrong PIN"; pin = "" }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(Icons.Rounded.Lock, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(12.dp))
            Text("Dhaal is locked", style = MaterialTheme.typography.headlineMedium)
            Text(
                when {
                    waitSec > 0 -> "Too many tries. Wait $waitSec s"
                    error != null -> error!!
                    else -> "Enter your PIN"
                },
                color = if (error != null || waitSec > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(maxOf(4, pin.length)) { i ->
                    Box(Modifier.size(14.dp).clip(CircleShape).background(if (i < pin.length) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest))
                }
            }
            Spacer(Modifier.height(28.dp))
            val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("bio", "0", "del"))
            rows.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    row.forEach { key ->
                        Box(
                            Modifier.size(72.dp).clip(CircleShape)
                                .background(if (key.length == 1) MaterialTheme.colorScheme.surfaceContainerHigh else androidx.compose.ui.graphics.Color.Transparent)
                                .clickable(enabled = key != "bio" || (biometricAvailable && lock.useBiometric)) {
                                    when (key) {
                                        "del" -> pin = pin.dropLast(1)
                                        "bio" -> onBiometric()
                                        else -> { press(key); if (pin.length >= 4) submit() }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            when (key) {
                                "del" -> Icon(Icons.AutoMirrored.Rounded.Backspace, "Delete")
                                "bio" -> if (biometricAvailable && lock.useBiometric) Icon(Icons.Rounded.Fingerprint, "Use fingerprint", Modifier.size(32.dp))
                                else -> Text(key, fontSize = 28.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Two-step "choose a PIN" dialog (4–8 digits, typed twice). */
@Composable
fun SetPinDialog(onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    val valid = first.length in 4..8 && first.all { it.isDigit() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose a PIN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("4 to 8 digits. You'll need it every time Dhaal opens. If you forget it, the only way back in is to clear Dhaal's data.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(first, { first = it.filter(Char::isDigit).take(8) }, label = { Text("PIN") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                OutlinedTextField(second, { second = it.filter(Char::isDigit).take(8) }, label = { Text("Repeat PIN") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    isError = second.isNotEmpty() && second != first)
            }
        },
        confirmButton = { TextButton(onClick = { onDone(first) }, enabled = valid && first == second) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Settings → App lock. */
@Composable
fun LockSettings(lock: AppLock, biometricAvailable: Boolean) {
    var setting by remember { mutableStateOf(false) }
    Column {
        Row(Modifier.fillMaxWidth().clickable { if (lock.enabled) lock.disable() else setting = true }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("App lock (PIN)", style = MaterialTheme.typography.bodyLarge)
                Text("Ask for a PIN to open Dhaal", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            androidx.compose.material3.Switch(lock.enabled, { on -> if (on) setting = true else lock.disable() })
        }
        if (lock.enabled) {
            Text("Change PIN", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth().clickable { setting = true }.padding(horizontal = 20.dp, vertical = 12.dp))
            if (biometricAvailable) {
                Row(Modifier.fillMaxWidth().clickable { lock.setBiometric(!lock.useBiometric) }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Unlock with fingerprint / face", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    androidx.compose.material3.Switch(lock.useBiometric, { lock.setBiometric(it) })
                }
            }
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text("Lock again after", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.width(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "Immediately", 1 to "1 min", 5 to "5 min", 15 to "15 min").forEach { (m, label) ->
                        androidx.compose.material3.FilterChip(lock.lockAfterMinutes == m, { lock.setLockAfter(m) }, label = { Text(label) })
                    }
                }
            }
        }
    }
    if (setting) SetPinDialog(onDone = { lock.setPin(it); setting = false }, onDismiss = { setting = false })
}
