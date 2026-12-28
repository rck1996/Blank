package com.blank.browser

import java.io.IOException
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetNetworkTest {
    private fun refused(url: String, host: String) { assertThrows(url, IOException::class.java) { WidgetNetwork.get(url, host) } }

    @Test fun aGrantIsLimitedToItsExactHostAndPublicEndpoint() {
        listOf(
            "https://api.open-meteo.com.example.com/v1/forecast",
            "https://api.open-meteo.com@127.0.0.1/v1/forecast",
            "https://api.open-meteo.com:444/v1/forecast",
            "https://api.open-meteo.com/v1/forecast/extra",
            "https://en.wikipedia.org/w/api.php",
            "http://api.open-meteo.com/v1/forecast"
        ).forEach { refused(it, "api.open-meteo.com") }
    }

    @Test fun githubGrantDoesNotPermitOtherGithubApis() {
        refused("https://api.github.com/user", "api.github.com")
        refused("https://api.github.com/repos/a/b/contents", "api.github.com")
    }

    @Test fun youtubeGrantOnlyCoversChannelsAndTheirVideos() {
        refused("https://www.youtube.com/watch?v=abc", "www.youtube.com")
        refused("https://www.youtube.com/@name/community", "www.youtube.com")
        refused("https://www.youtube.com/feed/history", "www.youtube.com")
    }

    @Test fun theOpenGrantOnlyReachesSitesFromTheSettings() {
        val settings = listOf("https://a.example/rss?x=1\nb.example", "see c.example today")
        assertTrue(WidgetNetwork.isChosen("https://a.example/other", "*", settings))
        assertTrue(WidgetNetwork.isChosen("https://B.example/", "*", settings))
        listOf("https://c.example/", "https://x.a.example/", "http://a.example/", "https://a.example:8443/", "https://a.example@c.example/").forEach {
            assertFalse(it, WidgetNetwork.isChosen(it, "*", settings))
        }
        assertFalse(WidgetNetwork.isChosen("https://a.example/", "", settings))
        assertThrows(IOException::class.java) { WidgetNetwork.get("https://c.example/", "*", settings) }
    }

    @Test fun mailOnlyCoversTheInboxFeed() {
        listOf(
            "https://mail.google.com/mail/u/0/", "https://mail.google.com/mail/u/0/feed/atom?x=1", "https://mail.google.com/mail/u/0/feed/atom/all",
            "https://accounts.google.com/mail/u/0/feed/atom", "http://mail.google.com/mail/u/0/feed/atom"
        ).forEach { refused(it, "mail.google.com") }
        assertFalse(WidgetNetwork.isChosen("https://mail.google.com/mail/u/0/feed/atom", "*", listOf("https://mail.google.com/")))
        assertFalse("mail.google.com" in WidgetNetwork.hosts)
    }

    @Test fun localAddressesArePrivate() {
        listOf("127.0.0.1", "10.0.0.1", "192.168.1.1", "169.254.1.1", "::1", "fd00::1").forEach { assertTrue(it, InetAddress.getByName(it).isPrivate()) }
        assertFalse(InetAddress.getByName("1.1.1.1").isPrivate())
    }

    @Test fun textUsesTheEncodingThatTheFileDeclares() {
        val text = "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?><t>Año</t>"
        assertEquals(text, WidgetNetwork.decode(text.toByteArray(Charsets.ISO_8859_1), "text/xml"))
        assertEquals("Año", WidgetNetwork.decode("Año".toByteArray(), "text/xml; charset=UTF-8"))
    }
}
