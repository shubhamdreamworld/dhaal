package app.dhaal

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import app.dhaal.pdf.PdfActivity
import app.dhaal.reader.LibraryActivity
import app.dhaal.reader.ReaderActivity

/**
 * A PDF or a book is a window of its own, with its own card in Recents, so nothing that brings the
 * browser up (a link in another app, a notification, the icon) can close it and what was changed in
 * it. The icon goes back to the window that was in front last, as it does in other apps.
 */
object Windows {
    /** Put in the intent of a PDF or book opened inside Dhaal: leaving it goes back to the browser. */
    const val INSIDE = "app.dhaal.INSIDE"
    private const val LAST = "last"

    private fun store(c: Context) = c.getSharedPreferences("windows", Context.MODE_PRIVATE)
    private fun tasks(c: Context) = runCatching { c.getSystemService(ActivityManager::class.java).appTasks }.getOrDefault(emptyList())
    private fun ActivityManager.AppTask.number() = runCatching {
        @Suppress("DEPRECATION") if (android.os.Build.VERSION.SDK_INT >= 29) taskInfo?.taskId else taskInfo?.persistentId
    }.getOrNull() ?: -1

    fun watch(app: Application) = app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(a: Activity) {
            if (a is MainActivity || a is LibraryActivity || a is PdfActivity || a is ReaderActivity) store(a).edit().putInt(LAST, a.taskId).apply()
        }
        override fun onActivityCreated(a: Activity, b: Bundle?) = Unit
        override fun onActivityStarted(a: Activity) = Unit
        override fun onActivityPaused(a: Activity) = Unit
        override fun onActivityStopped(a: Activity) = Unit
        override fun onActivitySaveInstanceState(a: Activity, b: Bundle) = Unit
        override fun onActivityDestroyed(a: Activity) = Unit
    })

    /** The icon was tapped, which always brings the browser up: on to the PDF or book that was in front last. */
    fun fromIcon(browser: Activity): Boolean {
        val last = store(browser).getInt(LAST, -1)
        return last != browser.taskId && show(browser, last)
    }

    /** The windows that are open or have a card in Recents. */
    fun all(c: Context): Set<Int> = tasks(c).map { it.number() }.toSet()

    fun show(c: Context, task: Int): Boolean {
        if (task == -1) return false
        val t = tasks(c).firstOrNull { it.number() == task } ?: return false
        return runCatching { t.moveToFront() }.isSuccess
    }

    /** The browser as it was left, wherever its window is among the others. */
    fun toBrowser(from: Activity) {
        val t = tasks(from).firstOrNull { runCatching { it.taskInfo?.baseActivity?.className }.getOrNull() == MainActivity::class.java.name }
        if (t == null || runCatching { t.moveToFront() }.isFailure) from.startActivity(Intent(from, MainActivity::class.java))
    }

    /** The name on the card in Recents. */
    fun name(a: Activity, text: String) = @Suppress("DEPRECATION") a.setTaskDescription(ActivityManager.TaskDescription(text))
}
