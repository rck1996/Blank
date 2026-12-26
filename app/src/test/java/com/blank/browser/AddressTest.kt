package com.blank.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AddressTest {
    private val engine = SearchEngine.DUCKDUCKGO

    @Test fun hostsBecomeHttpsUrls() {
        assertEquals("https://example.com", Address.resolve(" example.com ", engine))
        assertEquals("https://example.com:8443/a?b=c#d", Address.resolve("example.com:8443/a?b=c#d", engine))
        assertEquals("https://example.com?q=1", Address.resolve("example.com?q=1", engine))
        assertEquals("https://españa.es", Address.resolve("españa.es", engine))
        assertEquals("https://192.168.1.1", Address.resolve("192.168.1.1", engine))
    }

    @Test fun plainHttpIsUpgradedInsteadOfSearched() {
        assertEquals("https://example.com/x", Address.resolve("http://example.com/x", engine))
        assertEquals("https://example.com", Address.resolve("HTTPS://example.com", engine))
        assertEquals("https://example.com/a b", Address.upgrade("http://example.com/a b"))
        assertEquals("mailto:a@b.c", Address.upgrade("mailto:a@b.c"))
    }

    @Test fun everythingElseIsSearched() {
        assertEquals("https://duckduckgo.com/?q=qu%C3%A9+es+blank.com", Address.resolve("qué es blank.com", engine))
        assertEquals("https://duckduckgo.com/?q=javascript%3Aalert%281%29", Address.resolve("javascript:alert(1)", engine))
        assertEquals("https://duckduckgo.com/?q=3.14", Address.resolve("3.14", engine))
        assertNull(Address.resolve("   ", engine))
    }

    @Test fun hostsAreReadFromUrls() {
        assertEquals("example.com", Address.displayHost("https://www.Example.com/a?b=|c"))
        assertEquals("example.com", Address.host("https://user@example.com:8443/{x}"))
        assertEquals("", Address.host(null))
    }

    @Test fun unknownEngineFallsBackToDefault() = assertEquals(SearchEngine.DUCKDUCKGO, SearchEngine.of("nope"))

    @Test fun blankSearchUsesTheConfiguredEndpoint() {
        val endpoint = "https://search.example.org/tools/?category=local"
        assertEquals("$endpoint&q=canci%C3%B3n+%26+letra", Address.resolve("canción & letra", engine, endpoint))
        assertEquals("https://example.org", Address.resolve("example.org", engine, endpoint))
        assertEquals("https://search.example.org?q=hello", Address.resolve("hello", engine, "https://search.example.org"))
    }

    @Test fun invalidBlankSearchEndpointsFallBackToTheSelectedEngine() {
        for (endpoint in listOf("http://localhost:8000", "/search", "https://user@example.org/",
                "https://example.org/#fragment", "https://example.org/?q=old", "https://example.org:99999/")) {
            assertNull(Address.blankSearchEndpoint(endpoint))
            assertEquals(engine.search("hello"), Address.resolve("hello", engine, endpoint))
        }
    }
}
