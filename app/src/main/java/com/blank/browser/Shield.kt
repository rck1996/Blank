package com.blank.browser

/** Matches bundled domain and endpoint rules behind blank.privacy. */
internal class Shield(lines: Sequence<String>) {
    private val domains = mutableSetOf<String>()
    private val paths = mutableMapOf<String, MutableList<String>>()

    init {
        for (line in lines.map(String::trim).filter { it.isNotEmpty() && !it.startsWith('#') }) {
            val domain = normalizeHost(line.substringBefore('/'))
            val endpoint = line.substringAfter('/', "").trimEnd('/')
            if (endpoint.isEmpty()) domains.add(domain)
            else paths.getOrPut(domain) { mutableListOf() }.add("/$endpoint")
        }
    }

    /** Broad domain rules allow the site's own resources. Specific ad endpoints also apply first-party. */
    fun blocks(host: String, pageHost: String, path: String = "/"): Boolean {
        val page = normalizeHost(pageHost)
        var candidate = normalizeHost(host)
        while (candidate.contains('.')) {
            if (paths[candidate]?.any { path == it || path.startsWith("$it/") } == true) return true
            if (candidate in domains && page != candidate && !page.endsWith(".$candidate")) return true
            candidate = candidate.substringAfter('.')
        }
        return false
    }

    companion object {
        fun normalizeHost(host: String): String = host.lowercase().trimEnd('.')
    }
}
