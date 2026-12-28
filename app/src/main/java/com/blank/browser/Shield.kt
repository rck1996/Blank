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

/** The public lists that keep blank.privacy current between versions of the app. */
internal object FilterUpdates {
    private val domain = Regex("""[a-z0-9][a-z0-9-]*([.][a-z0-9][a-z0-9-]*)+""")
    private val started = AtomicBoolean()
    @Volatile private var domains: Set<String> = emptySet()
    @Volatile var cosmetics = Cosmetics(emptySequence())
        private set

    private val domainList = PublicList(
        "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/light-onlydomains.txt", "shield-domains.txt", 3,
        { lines -> lines.map { it.trim().lowercase() }.filter { it.length <= 253 && domain.matches(it) }.take(200_000).toList() }
    ) { domains = it.toHashSet() }

    /** EasyList, by The EasyList authors (https://easylist.to), CC BY-SA 3.0 or later. Only its hiding rules are kept. */
    private val hidingList = PublicList(
        "https://easylist.to/easylist/easylist.txt", "shield-hiding.txt", 4,
        { lines -> lines.map(String::trim).filter(Cosmetics::relevant).take(100_000).toList() }
    ) { cosmetics = Cosmetics(bundled.asSequence() + it) }

    private var bundled: List<String> = emptyList()
    val domainsUpdatedAt get() = domainList.updatedAt
    val hidingUpdatedAt get() = hidingList.updatedAt

    fun isListed(domain: String) = domain in domains

    fun start(context: Context, allowDownload: Boolean = true) {
        if (!started.compareAndSet(false, true)) return
        bundled = context.assets.open("cosmetics.txt").bufferedReader().use { it.readLines() }
        cosmetics = Cosmetics(bundled.asSequence())
        Thread({
            // What is already on the phone first, so protection never waits for the network.
            val lists = listOf(domainList, hidingList)
            lists.forEach { it.load(context.noBackupFilesDir) }
            if (allowDownload) lists.forEach { it.refresh(context.noBackupFilesDir) }
        }, "blank-filter-update").start()
    }
}

/** A list published as text: cached on the phone, and downloaded again every few days. */
private class PublicList(
    private val source: String,
    private val fileName: String,
    private val days: Int,
    /** Keeps the useful lines. Fewer than 1000 means that the download is not the list. */
    private val select: (Sequence<String>) -> List<String>,
    private val use: (List<String>) -> Unit
) {
    @Volatile var updatedAt = 0L
        private set

    fun load(directory: File) = quietly {
        val file = File(directory, fileName)
        if (file.length() !in 1L..MAX_BYTES.toLong()) return@quietly
        if (accept(AtomicFile(file).readFully()) != null) updatedAt = file.lastModified()
    }

    fun refresh(directory: File) = quietly {
        if (updatedAt > 0 && System.currentTimeMillis() - updatedAt in 0 until days * DAY_MS) return@quietly
        val connection = URL(source).openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8000
            connection.readTimeout = 8000
            if (connection.responseCode != 200) return@quietly
            val lines = accept(connection.inputStream.use { it.readLimited(MAX_BYTES) }) ?: return@quietly
            val atomic = AtomicFile(File(directory, fileName))
            val output = atomic.startWrite()
            try { output.write(lines.joinToString("\n").toByteArray()); atomic.finishWrite(output) }
            catch (e: Exception) { atomic.failWrite(output); throw e }
            updatedAt = System.currentTimeMillis()
        } finally { connection.disconnect() }
    }

    private fun accept(bytes: ByteArray): List<String>? =
        select(bytes.toString(Charsets.UTF_8).lineSequence()).takeIf { it.size >= 1000 }?.also(use)

    /** Without network or space, the bundled rules and any earlier list stay in use. */
    private fun quietly(run: () -> Unit) { try { run() } catch (_: java.io.IOException) {} }

    private companion object {
        const val MAX_BYTES = 5 * 1024 * 1024
        const val DAY_MS = 24 * 60 * 60 * 1000L
    }
}
