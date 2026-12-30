package app.dhaal

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent

/** Android's share sheet for [what], without Dhaal itself in it. False when it could not be shown. */
fun Context.shareOut(what: Intent): Boolean {
    val me = runCatching { packageManager.queryIntentActivities(what, 0) }.getOrDefault(emptyList())
        .filter { it.activityInfo.packageName == packageName }.map { ComponentName(packageName, it.activityInfo.name) }
    val sheet = Intent.createChooser(what, null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, me.toTypedArray())
    if (this !is Activity) sheet.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return runCatching { startActivity(sheet) }.isSuccess
}

fun Context.shareText(text: String) = shareOut(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text))
