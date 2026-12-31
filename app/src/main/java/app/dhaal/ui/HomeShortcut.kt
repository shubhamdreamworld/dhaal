package app.dhaal.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import app.dhaal.MainActivity

/** A page as an icon on the phone's Home screen: the site's letter on its colour, as in Dhaal's tiles. */
object HomeShortcut {
    const val EXTRA = "app.dhaal.HOME_SCREEN"

    /** False: the phone's Home screen app takes no shortcuts. */
    fun add(context: Context, url: String, title: String): Boolean {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return false
        val host = hostOf(url)
        val name = title.ifBlank { siteName(host) }.take(40)
        val open = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.parse(url)).putExtra(EXTRA, true)
        val info = ShortcutInfoCompat.Builder(context, "page-" + url.hashCode())
            .setShortLabel(name).setIcon(IconCompat.createWithAdaptiveBitmap(icon(host))).setIntent(open).build()
        return runCatching { ShortcutManagerCompat.requestPinShortcut(context, info, null) }.getOrDefault(false)
    }

    private fun icon(host: String): Bitmap {
        val b = createBitmap(432, 432)
        val c = Canvas(b)
        c.drawColor(tileColors(host).first.toArgb())
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1; textSize = 180f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
        c.drawText(siteName(host).firstOrNull()?.uppercase() ?: "?", 216f, 216f - (p.ascent() + p.descent()) / 2, p)
        return b
    }
}
