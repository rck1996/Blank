package com.blank.browser

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

internal data class Link(val title: String, val url: String, val time: Long = 0)

/** A list of links kept as JSON in one preference, newest first and without repeated URLs. */
internal class LinkList(private val prefs: SharedPreferences, private val key: String, private val limit: Int) {
    private var cache: List<Link>? = null
    fun reload() { cache = null }

    fun all(): List<Link> = cache ?: try {
        val saved = JSONArray(prefs.getString(key, "[]"))
        (0 until saved.length()).mapNotNull { index ->
            val item = saved.optJSONObject(index) ?: return@mapNotNull null
            Link(item.optString("title"), item.optString("url"), item.optLong("time")).takeIf { it.url.startsWith("https://") }
        }
    } catch (_: org.json.JSONException) { emptyList() }.also { cache = it }

    fun contains(url: String?) = all().any { it.url == url }
    fun add(link: Link) = save((listOf(link) + all().filter { it.url != link.url }).take(limit))
    fun append(link: Link) = save((all().filter { it.url != link.url } + link).take(limit))
    fun remove(url: String) = save(all().filter { it.url != url })
    fun rename(url: String, title: String) = save(all().map { if (it.url == url) it.copy(title = title) else it })
    fun replace(url: String, link: Link) = save(all().map { if (it.url == url) link else it }.distinctBy { it.url })
    fun clear() = save(emptyList())

    fun save(links: List<Link>) {
        cache = links
        val out = JSONArray()
        links.forEach { out.put(JSONObject().put("title", it.title).put("url", it.url).put("time", it.time)) }
        prefs.edit().putString(key, out.toString()).apply()
    }
}
