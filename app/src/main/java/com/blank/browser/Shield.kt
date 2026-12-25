package com.blank.browser

/** Domain matcher behind blank.privacy. A listed domain also covers its subdomains. */
internal class Shield(lines: Sequence<String>) {
    private val domains: Set<String> = lines.map { it.trim().lowercase() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toHashSet()

    private fun listed(host: String): String? {
        var name = host.lowercase().trimEnd('.')
        while (name.contains('.')) {
            if (name in domains) return name
            name = name.substringAfter('.')
        }
        return null
    }

    /** Whether a request to [host] made by a page on [pageHost] should be blocked. Sites may always load themselves. */
    fun blocks(host: String, pageHost: String): Boolean {
        val match = listed(host) ?: return false
        return !(pageHost == match || pageHost.endsWith(".$match"))
    }
}
