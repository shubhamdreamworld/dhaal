package app.dhaal.browser

/**
 * Signing in to Google (and so to YouTube) from inside Dhaal (owner, 30 Oct 2026: "cannot sign
 * in to YouTube with his Google account inside Dhaal").
 *
 * What Dhaal already does right, checked 30 Oct 2026: the User-Agent is GeckoView's own (the same
 * string Firefox for Android sends; Dhaal never overrides it, "Desktop mode" is Gecko's own
 * desktop UA); cookies are first-party plus Total Cookie Protection (`ACCEPT_FIRST_PARTY_AND_
 * ISOLATE_OTHERS`), the setting Firefox's strict mode uses and Google's redirect flow was built
 * for; no `resistFingerprinting`, no `webdriver`, uBlock Origin runs its stock lists, which do
 * not touch `accounts.google.com`, `apis.google.com`, `gstatic.com` or `googleapis.com`; and
 * cookies are kept across restarts unless "Clear data when closing Dhaal" is on.
 *
 * What this adds, on the pages of the sign-in flow only:
 *  - Gecko's tracking protection is switched off for them (the per-site exception Firefox for
 *    Android uses), so nothing of Google's own redirect chain can be classified away; ads on
 *    YouTube itself are still blocked, by uBlock Origin and by tracking protection there.
 *  - Dhaal's content scripts (media.js, zoom.js, page.js) do not run on them
 *    (`exclude_matches` in the core extension's manifest): Google's sign-in page checks the
 *    browser for tampering, and a page that Dhaal has not touched has nothing to find.
 *  - With the VPN on, a notice says Google often refuses or loops sign-in over Tor, and to sign
 *    in with the VPN off; nothing fails silently.
 */
object SignInPolicy {
    /** Hosts of the Google / YouTube sign-in flow: exact names, or any name under a dotted entry. */
    private val exact = setOf(
        "accounts.google.com", "accounts.youtube.com", "myaccount.google.com", "oauthaccountmanager.googleapis.com",
        "signin.google.com", "accountchooser.google.com",
    )
    private val suffixes = listOf(".accounts.google.com", ".myaccount.google.com")
    private val ccTld = Regex("""^accounts\.google\.(co\.[a-z]{2}|com\.[a-z]{2}|[a-z]{2,3})$""")

    fun host(url: String): String = url.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore(':').lowercase()

    /** The page at [url] is part of signing in to a Google account. */
    fun isSignInPage(url: String): Boolean {
        if (!url.startsWith("https://", ignoreCase = true)) return false
        val h = host(url)
        if (h in exact || suffixes.any { h.endsWith(it) } || ccTld.matches(h)) return true
        // YouTube's own sign-in entry points, before they hand over to accounts.google.com.
        if ((h == "www.youtube.com" || h == "m.youtube.com" || h == "youtube.com") && url.substringAfter(h).let { it.startsWith("/signin") || it.startsWith("/ServiceLogin") }) return true
        if (h == "www.google.com" && url.substringAfter(h).startsWith("/accounts/")) return true
        return false
    }

    /**
     * Whether tracking protection should be switched off for the page at [url] now.
     * [allowedAlready] is the site's current exception (true = already off).
     */
    fun relaxShields(url: String, allowedAlready: Boolean): Boolean = isSignInPage(url) && !allowedAlready

    /** Whether to tell the user that Tor is on while they sign in. */
    fun torNotice(url: String, vpnOn: Boolean): Boolean = vpnOn && isSignInPage(url)

    const val TOR_NOTICE = "Google often refuses or loops sign-in over Tor. If it does, turn the VPN off, sign in, then turn it back on."

    /** The manifest patterns that keep Dhaal's content scripts off the sign-in pages (mirrored in core/manifest.json). */
    val excludeMatches = listOf(
        "*://accounts.google.com/*", "*://*.accounts.google.com/*", "*://accounts.youtube.com/*",
        "*://myaccount.google.com/*", "*://*.myaccount.google.com/*", "*://accounts.google.co.in/*",
        "*://signin.google.com/*", "*://accountchooser.google.com/*",
    )
}
