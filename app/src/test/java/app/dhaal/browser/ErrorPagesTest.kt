package app.dhaal.browser

import org.junit.Assert.assertEquals
import org.junit.Test
import org.mozilla.geckoview.WebRequestError as E

class ErrorPagesTest {
    private fun k(cat: Int, code: Int, connecting: Boolean = false) = ErrorPages.kind(cat, code, connecting)

    @Test fun unknownHostOfflineTimeoutRefused() {
        assertEquals("host", k(E.ERROR_CATEGORY_URI, E.ERROR_UNKNOWN_HOST))
        assertEquals("offline", k(E.ERROR_CATEGORY_NETWORK, E.ERROR_OFFLINE))
        assertEquals("timeout", k(E.ERROR_CATEGORY_NETWORK, E.ERROR_NET_TIMEOUT))
        assertEquals("refused", k(E.ERROR_CATEGORY_NETWORK, E.ERROR_CONNECTION_REFUSED))
        assertEquals("reset", k(E.ERROR_CATEGORY_NETWORK, E.ERROR_NET_RESET))
    }

    @Test fun certificateErrorsAreNeverRetryableAsSomethingElse() {
        assertEquals("cert", k(E.ERROR_CATEGORY_SECURITY, E.ERROR_SECURITY_BAD_CERT))
        assertEquals("tls", k(E.ERROR_CATEGORY_SECURITY, E.ERROR_SECURITY_SSL))
        assertEquals("cert", k(E.ERROR_CATEGORY_SECURITY, E.ERROR_UNKNOWN))
        assertEquals("httpsonly", k(E.ERROR_CATEGORY_NETWORK, E.ERROR_HTTPS_ONLY))
    }

    @Test fun vpnKillSwitchIsExplainedNotBlamedOnTheSite() {
        // The kill switch points requests at a closed local port while Tor connects.
        assertEquals("vpn", k(E.ERROR_CATEGORY_PROXY, E.ERROR_PROXY_CONNECTION_REFUSED, connecting = true))
        assertEquals("vpn", k(E.ERROR_CATEGORY_NETWORK, E.ERROR_CONNECTION_REFUSED, connecting = true))
        // Tor connected but not answering: a different message.
        assertEquals("proxy", k(E.ERROR_CATEGORY_PROXY, E.ERROR_PROXY_CONNECTION_REFUSED))
    }

    @Test fun safeBrowsingAndBadAddresses() {
        assertEquals("unsafe", k(E.ERROR_CATEGORY_SAFEBROWSING, E.ERROR_SAFEBROWSING_PHISHING_URI))
        assertEquals("address", k(E.ERROR_CATEGORY_URI, E.ERROR_MALFORMED_URI))
        assertEquals("redirect", k(E.ERROR_CATEGORY_NETWORK, E.ERROR_REDIRECT_LOOP))
        assertEquals("unknown", k(E.ERROR_CATEGORY_UNKNOWN, E.ERROR_UNKNOWN))
    }
}
