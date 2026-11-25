package app.dhaal.browser

import android.net.Uri
import org.mozilla.geckoview.WebRequestError

/**
 * What a failed page load shows (found 26 Nov 2026: GeckoView has no error page of its own, so a
 * site that didn't load left a blank white page with "about:blank" in the address bar, no reason
 * and no way to try again). The page itself is assets/errorpage/error.html; this picks which of
 * its messages fits the engine's error.
 */
object ErrorPages {
    /** The message for [code] (a [WebRequestError] code) in [category]. */
    fun kind(category: Int, code: Int, vpnConnecting: Boolean): String = when {
        code == WebRequestError.ERROR_PROXY_CONNECTION_REFUSED || code == WebRequestError.ERROR_UNKNOWN_PROXY_HOST ->
            if (vpnConnecting) "vpn" else "proxy"
        // While the kill switch is on every request fails this way, whatever the site.
        vpnConnecting && category == WebRequestError.ERROR_CATEGORY_NETWORK -> "vpn"
        code == WebRequestError.ERROR_UNKNOWN_HOST -> "host"
        code == WebRequestError.ERROR_OFFLINE -> "offline"
        code == WebRequestError.ERROR_CONNECTION_REFUSED -> "refused"
        code == WebRequestError.ERROR_NET_TIMEOUT -> "timeout"
        code == WebRequestError.ERROR_NET_RESET || code == WebRequestError.ERROR_NET_INTERRUPT -> "reset"
        code == WebRequestError.ERROR_SECURITY_BAD_CERT -> "cert"
        code == WebRequestError.ERROR_SECURITY_SSL -> "tls"
        code == WebRequestError.ERROR_HTTPS_ONLY -> "httpsonly"
        code == WebRequestError.ERROR_REDIRECT_LOOP -> "redirect"
        category == WebRequestError.ERROR_CATEGORY_SAFEBROWSING -> "unsafe"
        code == WebRequestError.ERROR_MALFORMED_URI || code == WebRequestError.ERROR_UNKNOWN_PROTOCOL -> "address"
        category == WebRequestError.ERROR_CATEGORY_CONTENT -> "content"
        category == WebRequestError.ERROR_CATEGORY_SECURITY -> "cert"
        else -> "unknown"
    }

    const val PREFIX = "resource://android/assets/errorpage/"

    /** The error page's address for a load of [url] that failed. */
    fun uri(url: String?, kind: String, code: Int): String =
        PREFIX + "error.html?kind=" + Uri.encode(kind) +
            "&code=" + code + "&url=" + Uri.encode(url.orEmpty())
}
