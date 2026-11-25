package app.dhaal.browser

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import app.dhaal.MainActivity
import org.torproject.jni.TorService

/**
 * Tor, kept running until the owner switches the VPN off (owner, 26 Nov 2026: "make that vpn
 * remain connected until we off it").
 *
 * tor-android's [TorService] only lived while Dhaal's window process held a binding to it. When
 * that process ended (a crash, Android reclaiming memory, the app swiped away) Tor stopped, and
 * the next start built a new connection from 0%. This is the same service, started and shown
 * as an ongoing notification, in Dhaal's own ":tor" process: it carries on whatever happens to
 * the window, and Android restarts it (with the same settings) if it ever has to end it. [Vpn]
 * reconnects to it instead of starting another one.
 */
class DhaalTorService : TorService() {

    override fun onCreate() {
        super.onCreate() // starts tor
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Private VPN", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while Dhaal's Tor VPN is on"
                setShowBadge(false)
            })
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("Dhaal VPN is on")
            .setContentText("Dhaal's browsing goes through Tor. Turn it off in Dhaal.")
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(open)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        // Started by binding only (Android refused a foreground start from the background):
        // Tor still runs, just without the notification's protection.
        runCatching { ServiceCompat.startForeground(this, NOTIFICATION, n, type) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        return START_STICKY
    }

    companion object {
        private const val CHANNEL = "vpn"
        private const val NOTIFICATION = 7101
    }
}
