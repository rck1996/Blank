package com.blank.browser

import android.text.Html
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URISyntaxException
import java.net.URLEncoder
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

internal object SearchApi {
    private const val MAX_QUERY_LENGTH = 300
    private const val MAX_URL_LENGTH = 4096
    private const val MAX_RESPONSE_BYTES = 512 * 1024
    private const val MAX_RESULTS = 40
    private const val WIKIPEDIA_RESULTS = 15
    private const val WIKIPEDIA_ORIGIN = "https://es.wikipedia.org"
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 18_000
    private const val RESPONSE_DEADLINE_MS = 28_000
    private const val USER_AGENT = "BlankSearch/0.1 (https://github.com/rck1996/blank.search)"
    private val categories = setOf("general", "images", "news", "it", "local")
    private val whitespace = Regex("[\\s\\p{Z}]+")

    fun endpoint(raw: String): String {
        val value = raw.trim()
        val uri = if (value.length <= MAX_URL_LENGTH) webUri(value) else null
        require(uri != null && uri.scheme.equals("https", ignoreCase = true)) {
            "Introduce una dirección HTTPS válida."
        }
        require(uri.rawQuery == null && uri.rawFragment == null) {
            "Usa una dirección de servidor sin parámetros ni fragmentos."
        }

        val authority = uri.rawAuthority.lowercase(Locale.ROOT)
        val host = if (uri.port == 443) authority.substringBeforeLast(':') else authority
        val path = uri.normalize().rawPath.trimEnd('/')
        return URI("https://$host$path").toASCIIString()
    }

    @Throws(IOException::class)
    fun search(base: String, query: String, category: String = "general"): List<Hit> {
        val response = getJson(searchRequest(base, query, category), "Blank.search")
        return parse("Blank.search") {
            val hits = readHits(response.getJSONArray("results"), MAX_RESULTS) { row ->
                val url = resultUrl(row.text("url")) ?: return@readHits null
                val title = clean(row.text("title"), 300).ifBlank { url }
                val source = when (row.text("source")) {
                    "local" -> "Índice local"
                    "web" -> "Web"
                    else -> "Blank.search"
                }
                Hit(title, url, clean(row.text("content"), 700), source)
            }
            if (hits.isEmpty() && response.text("warning").isNotBlank()) {
                throw IOException("La búsqueda web no está disponible en tu instancia de Blank.search.")
            }
            hits
        }
    }

    @Throws(IOException::class)
    fun wikipedia(query: String): List<Hit> {
        val response = getJson(wikipediaRequest(query), "Wikipedia")
        if (response.has("error")) throw IOException("Wikipedia no pudo completar la búsqueda.")

        return parse("Wikipedia") {
            readHits(response.getJSONObject("query").getJSONArray("search"), WIKIPEDIA_RESULTS) { row ->
                val title = clean(row.text("title"), 300)
                val pageId = row.optLong("pageid")
                if (pageId <= 0 || title.isBlank()) return@readHits null

                val snippet = Html.fromHtml(row.text("snippet"), Html.FROM_HTML_MODE_COMPACT).toString()
                Hit(title, "$WIKIPEDIA_ORIGIN/?curid=$pageId", clean(snippet, 700), "Wikipedia en español")
            }
        }
    }

    internal fun searchRequest(base: String, query: String, category: String): URI {
        require(category in categories) { "La categoría de búsqueda no es válida." }
        return URI("${endpoint(base)}/search?q=${encodedQuery(query)}&category=$category")
    }

    internal fun wikipediaRequest(query: String): URI = URI(
        "$WIKIPEDIA_ORIGIN/w/api.php?action=query&list=search&format=json&formatversion=2" +
            "&srnamespace=0&srlimit=$WIKIPEDIA_RESULTS&srprop=snippet&srsearch=${encodedQuery(query)}"
    )

    internal fun resultUrl(raw: String): String? {
        val candidate = raw.trim()
        if (candidate.length > MAX_URL_LENGTH) return null
        return webUri(candidate)?.toASCIIString()
    }

    private fun webUri(value: String): URI? {
        val uri = try {
            URI(value)
        } catch (_: URISyntaxException) {
            return null
        }
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        if ((scheme != "https" && scheme != "http") || uri.host.isNullOrEmpty() || uri.rawUserInfo != null ||
            uri.rawAuthority.endsWith(':') || (uri.port != -1 && uri.port !in 1..65535)
        ) {
            return null
        }
        return uri
    }

    private fun encodedQuery(raw: String): String {
        val query = raw.trim()
        require(query.isNotEmpty() && query.length <= MAX_QUERY_LENGTH) {
            "Escribe una búsqueda de hasta $MAX_QUERY_LENGTH caracteres."
        }
        return URLEncoder.encode(query, Charsets.UTF_8.name())
    }

    private fun JSONObject.text(key: String): String = (opt(key) as? String).orEmpty()

    private fun clean(value: String, maxLength: Int): String =
        whitespace.replace(value, " ").trim().take(maxLength)

    private inline fun readHits(rows: JSONArray, limit: Int, decode: (JSONObject) -> Hit?): List<Hit> {
        val seen = HashSet<String>()
        val hits = ArrayList<Hit>()
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            val hit = decode(row) ?: continue
            if (seen.add(hit.url)) hits.add(hit)
            if (hits.size == limit) break
        }
        return hits
    }

    private inline fun <T> parse(service: String, decode: () -> T): T = try {
        decode()
    } catch (error: JSONException) {
        throw ResponseException("$service devolvió una respuesta inválida.", error)
    }

    private class ResponseException(message: String, cause: Throwable? = null) : IOException(message, cause)

    private fun getJson(address: URI, service: String): JSONObject {
        val connection = address.toURL().openConnection() as HttpsURLConnection
        val startedAt = System.nanoTime()
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", USER_AGENT)

            val status = connection.responseCode
            if (status !in 200..299) throw ResponseException("$service respondió con el código HTTP $status.")
            if (connection.contentLengthLong > MAX_RESPONSE_BYTES) {
                throw ResponseException("La respuesta de $service es demasiado grande.")
            }
            val type = connection.contentType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
            if (type != "application/json" && type?.endsWith("+json") != true) {
                throw ResponseException("$service devolvió un formato de respuesta inesperado.")
            }
            val bytes = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
                    if ((System.nanoTime() - startedAt) / 1_000_000 > RESPONSE_DEADLINE_MS) {
                        throw SocketTimeoutException()
                    }
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (bytes.size() + count > MAX_RESPONSE_BYTES) {
                        throw ResponseException("La respuesta de $service es demasiado grande.")
                    }
                    bytes.write(buffer, 0, count)
                }
            }
            return parse(service) { JSONObject(bytes.toString(Charsets.UTF_8.name())) }
        } catch (error: SocketTimeoutException) {
            throw IOException("$service tardó demasiado en responder.", error)
        } catch (error: ResponseException) {
            throw error
        } catch (error: InterruptedIOException) {
            throw error
        } catch (error: IOException) {
            throw IOException("No se pudo conectar con $service.", error)
        } finally {
            connection.disconnect()
        }
    }
}
