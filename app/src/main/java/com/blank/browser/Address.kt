package com.blank.browser

import java.net.URI
import java.net.URLEncoder

/** Search engines offered in settings. The first one is the default. */
internal enum class SearchEngine(val id: String, val label: String, private val prefix: String) {
    DUCKDUCKGO("duckduckgo", "DuckDuckGo", "https://duckduckgo.com/?q="),
    BRAVE("brave", "Brave Search", "https://search.brave.com/search?q="),
    STARTPAGE("startpage", "Startpage", "https://www.startpage.com/sp/search?query="),
    ECOSIA("ecosia", "Ecosia", "https://www.ecosia.org/search?q="),
    GOOGLE("google", "Google", "https://www.google.com/search?q="),
    BING("bing", "Bing", "https://www.bing.com/search?q=");

    fun search(query: String): String = prefix + URLEncoder.encode(query, "UTF-8")

    companion object {
        fun of(id: String?): SearchEngine = entries.firstOrNull { it.id == id } ?: DUCKDUCKGO
    }
}

internal object Address {
    const val BLANK_SEARCH_ID = "blank.search"
    private val scheme = Regex("^(https?)://(.+)$", RegexOption.IGNORE_CASE)
    private val hostLike = Regex("^([\\p{L}0-9](?:[\\p{L}0-9-]*[\\p{L}0-9])?\\.)+\\p{L}{2,}\\.?(:\\d{1,5})?([/?#].*)?$")
    private val ipLike = Regex("^(\\d{1,3}\\.){3}\\d{1,3}(:\\d{1,5})?([/?#].*)?$")

    /** The https URL that [input] names, or null when it should be searched instead. */
    fun toUrl(input: String): String? {
        val text = input.trim()
        if (text.isEmpty() || text.any { it.isWhitespace() }) return null
        scheme.find(text)?.let { return "https://" + it.groupValues[2] }
        return if (hostLike.matches(text) || ipLike.matches(text)) "https://$text" else null
    }

    fun resolve(input: String, engine: SearchEngine, blankSearchEndpoint: String? = null): String? =
        if (input.isBlank()) null else toUrl(input) ?: search(input.trim(), engine, blankSearchEndpoint)

    fun search(query: String, engine: SearchEngine, blankSearchEndpoint: String?): String {
        val endpoint = blankSearchEndpoint(blankSearchEndpoint) ?: return engine.search(query)
        val separator = if (URI(endpoint).rawQuery == null) "?" else "&"
        return endpoint + separator + "q=" + URLEncoder.encode(query, "UTF-8")
    }

    fun blankSearchEndpoint(input: String?): String? {
        val url = input?.trim().orEmpty()
        val uri = try { URI(url) } catch (_: java.net.URISyntaxException) { return null }
        return url.takeIf {
            uri.scheme.equals("https", ignoreCase = true) && uri.host != null &&
                uri.port in -1..65535 && uri.port != 0 && uri.rawUserInfo == null &&
                uri.rawFragment == null && uri.query.orEmpty().split('&').none { it.substringBefore('=') == "q" }
        }
    }

    /** blank. only loads encrypted pages, so plain http links are upgraded. */
    fun upgrade(url: String): String = scheme.find(url)?.let { "https://" + it.groupValues[2] } ?: url

    fun host(url: String?): String = try {
        java.net.URI(url ?: "").host?.lowercase().orEmpty()
    } catch (_: Exception) {
        // java.net.URI rejects characters that real pages use in paths and queries.
        Regex("^[a-z]+://(?:[^/?#@]*@)?([^/?#:]+)", RegexOption.IGNORE_CASE).find(url ?: "")?.groupValues?.get(1)?.lowercase().orEmpty()
    }

    fun displayHost(url: String?): String = host(url).removePrefix("www.")
}
