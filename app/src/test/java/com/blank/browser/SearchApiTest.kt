package com.blank.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class SearchApiTest {
    @Test fun normalizesHttpsEndpointAndKeepsProxyPath() {
        assertEquals("https://example.org", SearchApi.endpoint(" HTTPS://Example.ORG:443/ "))
        assertEquals("https://example.org:8443/my%20search", SearchApi.endpoint("https://example.org:8443/my%20search///"))
        assertEquals("https://[::1]:8000", SearchApi.endpoint("https://[::1]:8000/"))
    }

    @Test fun rejectsAmbiguousOrInsecureEndpoints() {
        val invalid = listOf(
            "http://example.org", "example.org", "https:///endpoint", "mailto:user@example.org",
            "https://user@example.org", "https://example.org?", "https://example.org/#article",
            "https://example.org:0", "https://example.org:99999", "https://example.org:",
            "https://exa mple.org", "//example.org", "https://example.org\\@example.net",
        )
        for (endpoint in invalid) {
            assertThrows(endpoint, IllegalArgumentException::class.java) { SearchApi.endpoint(endpoint) }
        }
    }

    @Test fun encodesQueryAndAddsApiRouteUnderTheBasePath() {
        val request = SearchApi.searchRequest("https://example.org/mirror/", " café & gatos? ", "local")
        assertEquals("https://example.org/mirror/search?q=caf%C3%A9+%26+gatos%3F&category=local", request.toString())
        assertThrows(IllegalArgumentException::class.java) {
            SearchApi.searchRequest("https://example.org", "café", "local&category=general")
        }
        assertThrows(IllegalArgumentException::class.java) { SearchApi.wikipediaRequest("   ") }
        assertThrows(IllegalArgumentException::class.java) { SearchApi.wikipediaRequest("a".repeat(301)) }
    }

    @Test fun routesWikipediaQueriesToSpanishArticles() {
        val request = SearchApi.wikipediaRequest("México & Perú")
        assertEquals("es.wikipedia.org", request.host)
        assertEquals("/w/api.php", request.path)
        assertFalse(request.rawQuery.contains(" "))
        assertEquals(
            "action=query&list=search&format=json&formatversion=2&srnamespace=0&srlimit=15&srprop=snippet" +
                "&srsearch=M%C3%A9xico+%26+Per%C3%BA",
            request.rawQuery
        )
    }

    @Test fun onlyReturnsNavigableHttpAndHttpsLinks() {
        assertEquals("https://example.org/M%C3%A9xico#maps", SearchApi.resultUrl("https://example.org/México#maps"))
        assertEquals("http://example.org", SearchApi.resultUrl("http://example.org"))
        assertNull(SearchApi.resultUrl("javascript:alert(1)"))
        assertNull(SearchApi.resultUrl("file:///sdcard/secrets"))
        assertNull(SearchApi.resultUrl("intent://example.org"))
        assertNull(SearchApi.resultUrl("https://me@example.org"))
        assertNull(SearchApi.resultUrl("https://%65xample.org"))
    }
}
