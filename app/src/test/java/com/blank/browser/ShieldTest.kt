package com.blank.browser

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShieldTest {
    private val shield = Shield(sequenceOf("# ads", "ads.com", "", "track.example.org"))

    @Test fun blocksListedDomainsAndSubdomains() {
        assertTrue(shield.blocks("ads.com", "news.com"))
        assertTrue(shield.blocks("a.b.ADS.com", "news.com"))
        assertTrue(shield.blocks("track.example.org", "example.org"))
    }

    @Test fun leavesLookalikesAlone() {
        assertFalse(shield.blocks("notads.com", "news.com"))
        assertFalse(shield.blocks("ads.com.mx", "news.com"))
        assertFalse(shield.blocks("example.org", "news.com"))
    }

    @Test fun sitesCanLoadThemselves() {
        assertFalse(shield.blocks("cdn.ads.com", "www.ads.com"))
        assertFalse(shield.blocks("ads.com", "ads.com"))
        assertFalse(shield.blocks("cdn.ads.com", "WWW.ADS.COM."))
    }

    @Test fun endpointRulesBlockEmbeddedAdsWithoutBlockingOtherSiteContent() {
        val shield = Shield(sequenceOf("publisher.example/ad/serve"))
        assertTrue(shield.blocks("www.publisher.example", "publisher.example", "/ad/serve"))
        assertTrue(shield.blocks("publisher.example", "publisher.example", "/ad/serve/frame"))
        assertFalse(shield.blocks("publisher.example", "elsewhere.example", "/ad/served"))
        assertFalse(shield.blocks("publisher.example", "elsewhere.example", "/articles/ads"))
    }

    @Test fun bundledListKeepsPreviouslyBlockedHosts() {
        val bundled = Shield(File("src/main/assets/blocklist.txt").readLines().asSequence())
        listOf("doubleclick.net", "googlesyndication.com", "googleadservices.com", "adnxs.com").forEach { assertTrue(it, bundled.blocks("x.$it", "news.com")) }
    }
}
