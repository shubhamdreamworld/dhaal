package app.dhaal.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SignInPolicyTest {
    @Test fun googleSignInPages() {
        assertTrue(SignInPolicy.isSignInPage("https://accounts.google.com/v3/signin/identifier?continue=https://www.youtube.com/"))
        assertTrue(SignInPolicy.isSignInPage("https://accounts.google.com/ServiceLogin?service=youtube"))
        assertTrue(SignInPolicy.isSignInPage("https://accounts.youtube.com/accounts/SetSID"))
        assertTrue(SignInPolicy.isSignInPage("https://accounts.google.co.in/signin"))
        assertTrue(SignInPolicy.isSignInPage("https://accounts.google.com.br/signin"))
        assertTrue(SignInPolicy.isSignInPage("https://myaccount.google.com/"))
        assertTrue(SignInPolicy.isSignInPage("https://www.youtube.com/signin?next=/"))
        assertTrue(SignInPolicy.isSignInPage("https://m.youtube.com/ServiceLogin"))
        assertTrue(SignInPolicy.isSignInPage("https://www.google.com/accounts/Logout"))
    }

    @Test fun everythingElseIsLeftAlone() {
        assertFalse(SignInPolicy.isSignInPage("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertFalse(SignInPolicy.isSignInPage("https://m.youtube.com/"))
        assertFalse(SignInPolicy.isSignInPage("https://www.google.com/search?q=x"))
        assertFalse(SignInPolicy.isSignInPage("https://mail.google.com/"))
        assertFalse(SignInPolicy.isSignInPage("https://accounts.google.com.evil.example/signin"))
        assertFalse(SignInPolicy.isSignInPage("https://notaccounts.google.com/"))
        assertFalse(SignInPolicy.isSignInPage("http://accounts.google.com/")) // never over plain http
        assertFalse(SignInPolicy.isSignInPage("https://example.com/accounts.google.com/"))
    }

    @Test fun shieldsRelaxOnceOnly() {
        assertTrue(SignInPolicy.relaxShields("https://accounts.google.com/signin", allowedAlready = false))
        assertFalse(SignInPolicy.relaxShields("https://accounts.google.com/signin", allowedAlready = true))
        assertFalse(SignInPolicy.relaxShields("https://www.youtube.com/", allowedAlready = false))
    }

    @Test fun torNoticeOnlyWhereItMatters() {
        assertTrue(SignInPolicy.torNotice("https://accounts.google.com/signin", vpnOn = true))
        assertFalse(SignInPolicy.torNotice("https://accounts.google.com/signin", vpnOn = false))
        assertFalse(SignInPolicy.torNotice("https://www.youtube.com/", vpnOn = true))
    }

    @Test fun manifestExclusionsCoverTheSignInHosts() {
        // The core extension's manifest must keep Dhaal's scripts off every sign-in host this policy knows.
        val manifest = java.io.File(listOf(".", "app").first { java.io.File(it, "src/main/assets/extensions/core/manifest.json").exists() }, "src/main/assets/extensions/core/manifest.json").readText()
        for (pattern in SignInPolicy.excludeMatches) {
            assertTrue("manifest.json lacks exclude_matches $pattern", manifest.contains("\"$pattern\""))
        }
        assertEquals(3, Regex("\"exclude_matches\"").findAll(manifest).count()) // media.js, page.js, zoom.js
    }
}
