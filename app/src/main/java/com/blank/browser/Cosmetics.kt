package com.blank.browser

/**
 * The element hiding half of blank.privacy: finds the EasyList rules that apply to a page.
 *
 * Lists hold thousands of generic rules, so most are looked up by the class or id they need and a page
 * only receives the ones that can match it.
 */
internal class Cosmetics(lines: Sequence<String>) {
    private class Generic(val selector: String, val except: Set<String>)

    private val byToken = HashMap<String, MutableList<Generic>>()
    private val always = mutableListOf<Generic>()
    private val byHost = HashMap<String, MutableList<String>>()
    private val exceptions = HashMap<String, MutableSet<String>>()
    private val removed = HashSet<String>()
    private val hideNothing = HashSet<String>()
    private val hideNoGeneric = HashSet<String>()
    var size = 0
        private set

    init { lines.forEach(::add) }

    private fun add(raw: String) {
        val line = raw.trim()
        if (line.isEmpty() || line[0] == '!' || line[0] == '[') return
        if (line.startsWith("@@")) return allow(line)
        val mark = line.indexOf('#')
        if (mark < 0) return
        val exception = line.startsWith("#@#", mark)
        if (!exception && !line.startsWith("##", mark)) return
        val selector = line.substring(mark + if (exception) 3 else 2).trim()
        if (!supported(selector)) return
        val hosts = line.substring(0, mark).split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        val included = hosts.filter { it[0] != '~' }
        if (exception) {
            if (included.isEmpty()) removed.add(selector)
            included.forEach { exceptions.getOrPut(it) { HashSet() }.add(selector) }
            return
        }
        size++
        val excluded = hosts.filter { it[0] == '~' }.map { it.drop(1) }
        if (included.isNotEmpty()) {
            included.forEach { byHost.getOrPut(it) { mutableListOf() }.add(selector) }
            excluded.forEach { exceptions.getOrPut(it) { HashSet() }.add(selector) }
            return
        }
        val rule = Generic(selector, excluded.toSet())
        val key = leadingToken.find(selector)?.value
        // "a, b" can match without the first token, so it cannot be looked up by it.
        if (key == null || selector.contains(',')) always.add(rule) else byToken.getOrPut(key) { mutableListOf() }.add(rule)
    }

    /** `@@||example.com^$generichide` and `$elemhide` turn hiding off where it is known to break a site. */
    private fun allow(line: String) {
        val match = hideOption.find(line) ?: return
        val options = match.groupValues[2].split(',')
        if ("elemhide" in options || "ehide" in options) hideNothing.add(match.groupValues[1].lowercase())
        else if ("generichide" in options || "ghide" in options) hideNoGeneric.add(match.groupValues[1].lowercase())
    }

    /** Selectors to apply on every page of [host] from the start. */
    fun forHost(host: String): List<String> {
        val names = parents(host)
        if (names.any { it in hideNothing }) return emptyList()
        val specific = names.flatMap { byHost[it].orEmpty() }
        val generic = if (names.any { it in hideNoGeneric }) emptyList() else applicable(always, names)
        return allowed(specific + generic, names)
    }

    /** Selectors needed by the classes (".name") and ids ("#name") found in a page of [host]. */
    fun forTokens(host: String, tokens: Iterable<String>): List<String> {
        val names = parents(host)
        if (names.any { it in hideNothing || it in hideNoGeneric }) return emptyList()
        return allowed(tokens.flatMap { applicable(byToken[it].orEmpty(), names) }, names)
    }

    private fun applicable(rules: List<Generic>, names: List<String>) =
        rules.filter { rule -> rule.except.isEmpty() || names.none { it in rule.except } }.map { it.selector }

    private fun allowed(selectors: List<String>, names: List<String>): List<String> {
        val local = names.mapNotNull { exceptions[it] }
        return selectors.filter { selector -> selector !in removed && local.none { selector in it } }.distinct()
    }

    companion object {
        private val leadingToken = Regex("^[.#][A-Za-z0-9_-]+(?![\\\\A-Za-z0-9_-])")
        private val hideOption = Regex("^@@\\|\\|([^/^*$]+)\\^?\\$(.+)$")
        // Extensions to CSS that need a full filter engine, and script rules, are left out.
        private val extended = Regex(":-abp-|:has-text\\(|:matches-|:xpath\\(|:upward\\(|:remove\\(|:style\\(|:contains\\(|:min-text-length\\(|:watch-attr\\(|:others\\(")

        private fun supported(selector: String) = selector.isNotEmpty() && selector[0] != '+' && selector[0] != '^' &&
            '{' !in selector && '}' !in selector && !extended.containsMatchIn(selector)

        /** Whether [line] of a downloaded list is of any use here. Everything else is not worth storing. */
        fun relevant(line: String): Boolean {
            if (line.startsWith("!") || line.startsWith("[")) return false
            if (line.startsWith("@@")) return "hide" in line && hideOption.containsMatchIn(line)
            return "##" in line || "#@#" in line
        }

        /** "a.b.com" is covered by rules for a.b.com, b.com and com. */
        private fun parents(host: String): List<String> =
            generateSequence(Shield.normalizeHost(host).takeIf { it.isNotEmpty() }) { it.substringAfter('.', "").takeIf(String::isNotEmpty) }.toList()
    }
}
