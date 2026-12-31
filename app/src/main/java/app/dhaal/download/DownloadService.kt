package app.dhaal.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import app.dhaal.MainActivity
import app.dhaal.ai.ModelDownload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Keeps Dhaal running while something downloads (a long video takes minutes, more over Tor) and
 * shows the progress in the notification shade. It stops itself when the list has nothing left
 * to do; the notification is refreshed once a second only while it runs.
 */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var loop: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        channel(this)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        runCatching { ServiceCompat.startForeground(this, ONGOING, ongoing(), type) }
            .onFailure { stopSelf(); return START_NOT_STICKY }
        if (loop?.isActive != true) loop = scope.launch {
            delay(300)
            while (Downloads.active.isNotEmpty() || ModelDownload.active) {
                getSystemService(NotificationManager::class.java).notify(ONGOING, ongoing())
                delay(1000)
            }
            ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    // Android 15 limits how long a "data sync" service may run; the downloads keep going for as
    // long as Dhaal is open, only the notification goes.
    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun ongoing(): Notification {
        val list = Downloads.active
        if (list.isEmpty() && ModelDownload.active) return modelNotification()
        val one = list.singleOrNull()
        val running = list.filter { it.progress >= 0 }
        val pct = if (running.isEmpty()) -1 else (running.sumOf { it.progress.toDouble() } / running.size * 100).toInt()
        val title = when {
            one != null && !one.private -> one.name
            one != null -> "Private download"
            else -> "Saving ${list.size} files"
        }
        val text = when {
            one?.state == SaveState.Waiting -> one.message
            one?.state == SaveState.Saving -> one.message
            one != null && one.total > 0 -> MediaTypes.size(one.done) + " of " + MediaTypes.size(one.total)
            one != null -> MediaTypes.size(one.done)
            else -> if (pct >= 0) "$pct%" else "Starting…"
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setProgress(100, pct.coerceAtLeast(0), pct < 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openApp(this))
            .build()
    }

    /** The AI model on its way in (through the same network path as every other download). */
    private fun modelNotification(): Notification {
        val pct = (ModelDownload.progress * 100).toInt()
        val text = when {
            ModelDownload.note.isNotEmpty() -> ModelDownload.note
            ModelDownload.total > 0 -> MediaTypes.size(ModelDownload.done) + " of " + MediaTypes.size(ModelDownload.total)
            else -> MediaTypes.size(ModelDownload.done)
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(ModelDownload.title)
            .setContentText(text)
            .setProgress(100, pct, ModelDownload.total <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openApp(this))
            .build()
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val ONGOING = 7001

        private fun channel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Videos, music and files Dhaal is saving"
                })
            }
        }

        private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        /** "Saved" (tap to open) or "Couldn't save" once a download ends; nothing for a cancel. */
        fun finished(context: Context, job: SaveJob) {
            if (job.state != SaveState.Done && job.state != SaveState.Failed) return
            channel(context)
            val tap = if (job.state == SaveState.Done && job.uri != null) {
                val view = (Downloads.viewing(context, job) ?: return).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                PendingIntent.getActivity(context, job.id.toInt(), view, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            } else openApp(context)
            val name = if (job.private) "Private download" else job.name
            // Notifications switched off: say it on the screen, or nobody would know.
            if (!androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()) {
                androidx.core.content.ContextCompat.getMainExecutor(context).execute {
                    android.widget.Toast.makeText(context, if (job.state == SaveState.Done) "Saved: $name" else "Couldn't save: $name", android.widget.Toast.LENGTH_LONG).show()
                }
            }
            val n = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(if (job.state == SaveState.Done) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_notify_error)
                .setContentTitle(if (job.state == SaveState.Done) "Saved: $name" else "Couldn't save: $name")
                .setContentText(if (job.state == SaveState.Done) "In ${StoreTarget.folderName(job.mime)}" else job.message)
                .setAutoCancel(true)
                .setContentIntent(tap)
                .build()
            runCatching { context.getSystemService(NotificationManager::class.java).notify((job.id % 100_000).toInt() + 8000, n) }
        }
    }
}
