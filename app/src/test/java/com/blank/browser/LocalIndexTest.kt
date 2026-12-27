package com.blank.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalIndexTest {
    @Test
    fun wordsFoldCaseAndAccentsAndSplitAtPunctuation() {
        assertEquals(
            listOf("nandu", "torres", "del", "paine", "cafe", "2026"),
            localIndexWords("ÑANDÚ: Torres-del_Paine, cafe\u0301 (2026)")
        )
        assertEquals(emptyList<String>(), localIndexWords(" '\"%_- "))
    }

    @Test
    fun urlAcceptsWebLinksIncludingInternationalNamesAndIpv6() {
        assertEquals("https://español.example/ruta?q=uno", localIndexUrl(" https://español.example/ruta?q=uno "))
        assertEquals("http://[::1]:8000/", localIndexUrl("http://[::1]:8000/"))
        assertEquals("HTTP://localhost:8000/", localIndexUrl("HTTP://localhost:8000/"))
    }

    @Test
    fun urlRejectsOtherSchemesBadAuthoritiesAndCredentials() {
        listOf(
            "javascript:alert(1)", "file:///etc/passwd", "//example.org/path", "https:///missing",
            "https://user:password@example.org/", "https://example.org:90000/", "https://a b.example/",
            "https://%65xample.org/"
        ).forEach { assertNull(it, localIndexUrl(it)) }
    }
}
