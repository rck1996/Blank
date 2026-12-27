package com.blank.browser

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection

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
            if ((candidate in domains || FilterUpdates.isListed(candidate)) &&
                page != candidate && !page.endsWith(".$candidate")) return true
            candidate = candidate.substringAfter('.')
        }
        return false
    }

    companion object {
        fun normalizeHost(host: String): String = host.lowercase().trimEnd('.')
    }
}

internal object FilterUpdates {
    private const val SOURCE = "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/light-onlydomains.txt"
    private const val MAX_BYTES = 5 * 1024 * 1024
    private const val REFRESH_MS = 3 * 24 * 60 * 60 * 1000L
    private val domain = Regex("""[a-z0-9][a-z0-9-]*([.][a-z0-9][a-z0-9-]*)+""")
    private val started = AtomicBoolean()
    @Volatile private var domains: Set<String> = emptySet()
    @Volatile var updatedAt: Long = 0
        private set

    fun isListed(domain: String) = domain in domains

    fun start(context: Context, allowDownload: Boolean = true) {
        if (!started.compareAndSet(false, true)) return
        val file = File(context.noBackupFilesDir, "shield-domains.txt")
        Thread({
            val atomic = AtomicFile(file)
            try {
                if (file.length() in 1L..MAX_BYTES.toLong()) {
                    domains = parse(atomic.readFully().toString(Charsets.UTF_8))
                    if (domains.isNotEmpty()) updatedAt = file.lastModified()
                }
                if (!allowDownload || (updatedAt > 0 && System.currentTimeMillis() - updatedAt in 0 until REFRESH_MS)) return@Thread
                val connection = URL(SOURCE).openConnection() as HttpsURLConnection
                try {
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = 8000
                    connection.readTimeout = 8000
                    if (connection.responseCode != 200) return@Thread
                    val bytes = connection.inputStream.use { it.readLimited(MAX_BYTES) }
                    val next = parse(bytes.toString(Charsets.UTF_8))
                    if (next.isEmpty()) return@Thread
                    val output = atomic.startWrite()
                    try { output.write(bytes); atomic.finishWrite(output) }
                    catch (e: Exception) { atomic.failWrite(output); throw e }
                    domains = next
                    updatedAt = file.lastModified()
                } finally { connection.disconnect() }
            } catch (_: java.io.IOException) {
                // Keep the bundled rules and any previously verified list.
            }
        }, "blank-filter-update").start()
    }

    private fun parse(text: String): Set<String> = text.lineSequence()
        .map { it.trim().lowercase() }.filter { it.length <= 253 && domain.matches(it) }
        .take(200_000).toSet().takeIf { it.size >= 1000 }.orEmpty()
}
