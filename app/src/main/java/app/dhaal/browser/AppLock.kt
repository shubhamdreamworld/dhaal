package app.dhaal.browser

import android.content.Context
import android.os.SystemClock
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * PIN (and optional fingerprint) needed to open Dhaal. The PIN is never stored: only a salted
 * PBKDF2 hash. After 5 wrong tries the lock waits 30 seconds before accepting another.
 */
class AppLock(context: Context) {
    private val sp = context.getSharedPreferences("lock", Context.MODE_PRIVATE)

    var enabled by mutableStateOf(sp.getString("hash", null) != null)
        private set
    var locked by mutableStateOf(enabled)
        private set
    var useBiometric by mutableStateOf(sp.getBoolean("bio", true))
        private set
    /** Minutes in the background before the lock comes back (0 = every time). */
    var lockAfterMinutes by mutableStateOf(sp.getInt("after", 0))
        private set
    var blockedUntil by mutableLongStateOf(0L)
        private set

    private var failures = 0
    private var backgroundAt = 0L

    fun setPin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        sp.edit {
            putString("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            putString("hash", Base64.encodeToString(hash(pin, salt), Base64.NO_WRAP))
        }
        enabled = true
        locked = false
    }

    fun disable() {
        sp.edit { remove("hash"); remove("salt") }
        enabled = false
        locked = false
    }

    fun setBiometric(on: Boolean) { useBiometric = on; sp.edit { putBoolean("bio", on) } }
    fun setLockAfter(minutes: Int) { lockAfterMinutes = minutes; sp.edit { putInt("after", minutes) } }

    /** Returns true and unlocks when the PIN is right. */
    fun tryPin(pin: String): Boolean {
        if (SystemClock.elapsedRealtime() < blockedUntil) return false
        val salt = sp.getString("salt", null)?.let { Base64.decode(it, Base64.NO_WRAP) } ?: return false
        val stored = sp.getString("hash", null) ?: return false
        val ok = java.security.MessageDigest.isEqual(Base64.decode(stored, Base64.NO_WRAP), hash(pin, salt))
        if (ok) {
            failures = 0
            locked = false
        } else if (++failures >= 5) {
            failures = 0
            blockedUntil = SystemClock.elapsedRealtime() + 30_000
        }
        return ok
    }

    fun unlockWithBiometric() { failures = 0; locked = false }

    fun onBackground() { backgroundAt = SystemClock.elapsedRealtime() }

    fun onForeground() {
        if (!enabled || locked || backgroundAt == 0L) return
        if (SystemClock.elapsedRealtime() - backgroundAt >= lockAfterMinutes * 60_000L) locked = true
    }

    private fun hash(pin: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pin.toCharArray(), salt, 120_000, 256)).encoded
}
