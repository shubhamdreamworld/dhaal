package app.dhaal.browser

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import app.dhaal.MainActivity
import app.dhaal.R
import org.mozilla.geckoview.WebNotification
import org.mozilla.geckoview.WebNotificationDelegate

/**
 * Notifications from sites you allowed, shown as Android's own; a tap opens the page. They come from
 * pages that are open in a tab: Dhaal has no push server, so nobody can reach the phone from outside.
 * The site's picture is left out: fetching it would tell the site that the note was seen.
 */
class SiteNotifications(private val context: Context) : WebNotificationDelegate {
    private val manager = context.getSystemService(NotificationManager::class.java)

    override fun onShowNotification(n: WebNotification) {
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Websites", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "From sites you allowed to notify you" })
        }
        val site = siteOf(n)
        val open = Intent(context, MainActivity::class.java).setAction(ACTION).setData(Uri.fromParts("note", n.tag, null)).putExtra(NOTE, n).putExtra(SITE, site).putExtra(PAGE, n.source.orEmpty())
        val note = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_note)
            // A private tab's words don't belong on the lock screen or in the shade.
            .setContentTitle(if (n.privateBrowsing) "A private tab has a message" else n.title)
            .setContentText(if (n.privateBrowsing) null else n.text)
            .setStyle(if (n.privateBrowsing) null else NotificationCompat.BigTextStyle().bigText(n.text))
            .setSubText(if (n.privateBrowsing) null else Uri.parse(site).host)
            .setContentIntent(PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true).setSilent(n.silent).setOngoing(false)
            .build()
        runCatching { manager.notify(n.tag, ID, note) }
        n.show()
    }

    override fun onCloseNotification(n: WebNotification) = manager.cancel(n.tag, ID)

    companion object {
        private const val CHANNEL = "sites"
        private const val ID = 7
        const val ACTION = "app.dhaal.SITE_NOTE"
        const val NOTE = "note"
        const val SITE = "site"
        const val PAGE = "page"
        private fun siteOf(n: WebNotification) = (n.origin ?: n.source).orEmpty()
    }
}
