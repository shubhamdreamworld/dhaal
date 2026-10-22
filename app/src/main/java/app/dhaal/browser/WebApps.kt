package app.dhaal.browser

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.toColorInt
import app.dhaal.WebAppActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest

/**
 * "Use as app": pins a home-screen icon that opens the site in [WebAppActivity]. Name, colour and
 * icon come from the site's web app manifest when it has one (fetched through Gecko, so Shields
 * and the VPN apply); otherwise a letter icon in the site's colour.
 */
object WebApps {
    fun supported(context: Context) = ShortcutManagerCompat.isRequestPinShortcutSupported(context)

    suspend fun install(context: Context, runtime: GeckoRuntime, tab: Tab): Boolean {
        val m = tab.manifest
        val url = m?.optString("start_url")?.takeIf { it.startsWith("http") } ?: tab.url
        val host = Uri.parse(url).host.orEmpty().removePrefix("www.")
        val name = (m?.optString("short_name")?.ifBlank { null } ?: m?.optString("name")?.ifBlank { null }
            ?: tab.title.ifBlank { host }).take(24)
        val color = runCatching { m?.optString("theme_color")?.toColorInt() }.getOrNull()
            ?: siteColor(host)
        val icon = bestIconUrl(m)?.let { fetchBitmap(runtime, it) }
        val bitmap = maskable(icon, name, color)

        val intent = Intent(context, WebAppActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setData(Uri.parse(url))
            .putExtra(WebAppActivity.EXTRA_NAME, name)
            .putExtra(WebAppActivity.EXTRA_COLOR, color)
        val info = ShortcutInfoCompat.Builder(context, "webapp:$host")
            .setShortLabel(name)
            .setLongLabel(name)
            .setIcon(IconCompat.createWithAdaptiveBitmap(bitmap))
            .setIntent(intent)
            .build()
        return ShortcutManagerCompat.requestPinShortcut(context, info, null)
    }

    /** Largest square-ish PNG/WebP icon in the manifest (Gecko gives absolute URLs). */
    private fun bestIconUrl(m: JSONObject?): String? {
        val icons = m?.optJSONArray("icons") ?: return null
        return (0 until icons.length()).mapNotNull { icons.optJSONObject(it) }
            .filter { !it.optString("type").contains("svg") && it.optString("src").startsWith("http") }
            .maxByOrNull { o -> o.optString("sizes").split(" ").maxOfOrNull { it.substringBefore('x').toIntOrNull() ?: 0 } ?: 0 }
            ?.optString("src")
    }

    private suspend fun fetchBitmap(runtime: GeckoRuntime, url: String): Bitmap? = withTimeoutOrNull(8000) {
        withContext(Dispatchers.IO) {
            runCatching {
                val res = GeckoWebExecutor(runtime).fetch(WebRequest(url)).poll(8000)
                res?.body?.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
        }
    }

    /** Adaptive icon: the site's icon centred in the safe zone, or its first letter. */
    private fun maskable(icon: Bitmap?, name: String, color: Int): Bitmap {
        val size = 432
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(if (icon != null) android.graphics.Color.WHITE else color)
        if (icon != null) {
            val inner = (size * 0.58f).toInt()
            val scaled = Bitmap.createScaledBitmap(icon, inner, inner, true)
            c.drawBitmap(scaled, (size - inner) / 2f, (size - inner) / 2f, Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = android.graphics.Color.WHITE
                textSize = size * 0.38f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val letter = name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "•"
            c.drawText(letter, size / 2f, size / 2f - (p.descent() + p.ascent()) / 2, p)
        }
        return out
    }

    private fun siteColor(host: String): Int {
        val palette = intArrayOf(0xFF3D5AFE.toInt(), 0xFF00897B.toInt(), 0xFFD81B60.toInt(), 0xFF6D4C41.toInt(), 0xFF5E35B1.toInt(), 0xFFF4511E.toInt(), 0xFF1E88E5.toInt(), 0xFF43A047.toInt())
        return palette[(host.hashCode() and 0x7fffffff) % palette.size]
    }
}
