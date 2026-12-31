package app.dhaal.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AddressTest {
    @Test fun sites() {
        assertEquals("https://example.com", Address.of(" example.com "))
        assertEquals("https://en.m.wikipedia.org/wiki/Shield?x=1#a", Address.of("en.m.wikipedia.org/wiki/Shield?x=1#a"))
        assertEquals("https://example.com:8443/a", Address.of("example.com:8443/a"))
        assertEquals("http://a.in/b", Address.of("http://a.in/b"))
        assertEquals("https://भारत.भारत", Address.of("भारत.भारत"))
        assertEquals("https://a.xn--h2brj9c", Address.of("a.xn--h2brj9c"))
        assertEquals("https://a.com/node.js", Address.of("a.com/node.js"))
        assertEquals("https://www.a.in/x", Address.of("//www.a.in/x"))
        assertEquals("about:config", Address.of("about:config"))
    }
    @Test fun wordsToSearchFor() {
        for (t in listOf("node.js", "report.pdf", "3.14", "v1.2", "hello", "what is ip", "a.b c", "ph.d", "1.2.3", "999.1.1.1", "12/12", "", "and/or", "javascript:alert(1)", "C++", "@name", "a@b.com")) assertNull(t, Address.of(t))
    }
    /** Opened with https they only failed. */
    @Test fun devicesAtHome() {
        assertEquals("http://192.168.1.1", Address.of("192.168.1.1"))
        assertEquals("http://127.0.0.1:8766/form.pdf", Address.of("127.0.0.1:8766/form.pdf"))
        assertEquals("http://localhost:3000", Address.of("localhost:3000"))
        assertEquals("http://router/", Address.of("router/"))
        assertEquals("http://pc:8080/a", Address.of("pc:8080/a"))
        assertEquals("http://printer.local", Address.of("printer.local"))
    }
}
