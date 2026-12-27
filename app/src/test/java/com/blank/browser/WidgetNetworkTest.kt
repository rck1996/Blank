package com.blank.browser

import java.io.IOException
import org.junit.Assert.assertThrows
import org.junit.Test

class WidgetNetworkTest {
    @Test fun aGrantIsLimitedToItsExactHostAndPublicEndpoint() {
        val invalid = listOf(
            "https://api.open-meteo.com.example.com/v1/forecast",
            "https://api.open-meteo.com@127.0.0.1/v1/forecast",
            "https://api.open-meteo.com:444/v1/forecast",
            "https://api.open-meteo.com/v1/forecast/extra",
            "https://en.wikipedia.org/w/api.php",
            "http://api.open-meteo.com/v1/forecast"
        )
        invalid.forEach { url ->
            assertThrows(IOException::class.java) { WidgetNetwork.get(url, "api.open-meteo.com") }
        }
    }

    @Test fun githubGrantDoesNotPermitOtherGithubApis() {
        assertThrows(IOException::class.java) { WidgetNetwork.get("https://api.github.com/user", "api.github.com") }
    }
}
