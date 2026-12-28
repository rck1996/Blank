package com.blank.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.IOException
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** Per-extension key/value storage behind blank.storage. */
internal interface WidgetStorage {
    fun read(key: String): String
    fun write(key: String, value: String): Boolean
}

internal class SavedStorage(private val prefs: SharedPreferences, id: String) : WidgetStorage {
    private val prefix = "ext:$id:"
    private val isNotes = id == "notes"
    override fun read(key: String) = if (key.length > 100) "" else prefs.getString(if (isNotes && key == "text") NOTE else prefix + key, "") ?: ""
    override fun write(key: String, value: String): Boolean {
        // The note has been kept here since before widgets, and backups include it.
        if (isNotes && key == "text") {
            if (value.length > 32_000) return false
            prefs.edit().putString(NOTE, value).apply()
            return true
        }
        if (key.length > 100 || value.length > 8192) return false
        if (!prefs.contains(prefix + key) && prefs.all.keys.count { it.startsWith(prefix) } >= 32) return false
        prefs.edit().putString(prefix + key, value).apply()
        return true
    }
    private companion object { const val NOTE = "note" }
}

/** Used by the Studio preview, so trying a script never touches the data of an installed one. */
internal class TemporaryStorage : WidgetStorage {
    private val values = java.util.concurrent.ConcurrentHashMap<String, String>()
    override fun read(key: String) = values[key] ?: ""
    override fun write(key: String, value: String): Boolean {
        if (key.length > 100 || value.length > 8192 || (values.size >= 32 && !values.containsKey(key))) return false
        values[key] = value
        return true
    }
}

/**
 * Runs one extension in its own offscreen WebView with no network, files or DOM storage.
 * Home and Studio share it, so a preview behaves exactly like the installed widget.
 */
@SuppressLint("SetJavaScriptEnabled")
internal class WidgetRuntime(context: Context, source: String, private val storage: WidgetStorage, private val network: String, private val listener: Listener, size: String = "medium", private val options: JSONObject = JSONObject(), private val pages: PageReader? = null) {
    interface Listener {
        fun onReady(hasWidget: Boolean, name: String, interval: Int, settings: JSONArray) {}
        fun onRender(value: Any)
        fun onError(message: String)
        fun onLog(message: String) {}
    }

    private val environment = JSONObject().put("size", size).put("settings", options)
    private val written = options.keys().asSequence().map { options.optString(it) }.toList()
    private val main = Handler(Looper.getMainLooper())
    private val requests = java.util.concurrent.Semaphore(2)
    private var view: WebView? = WebView(context)
    private var ready = false
    private val timeout = Runnable { if (view != null) listener.onError("Tiempo agotado") }

    init {
        view!!.apply {
            this.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = false
                allowFileAccess = false
                allowContentAccess = false
                blockNetworkLoads = true
                javaScriptCanOpenWindowsAutomatically = false
            }
            addJavascriptInterface(Host(), "BlankHost")
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                override fun onPageFinished(view: WebView, url: String) {
                    if (ready || this@WidgetRuntime.view == null) return
                    ready = true
                    main.postDelayed(timeout, TIMEOUT)
                    view.evaluateJavascript("${script(context)}(${JSONObject.quote(source)},$environment)", null)
                }
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    if (this@WidgetRuntime.view != null) { destroy(); listener.onError("El script se detuvo") }
                    return true
                }
            }
            loadDataWithBaseURL(null, PAGE, "text/html", "UTF-8", null)
        }
    }

    fun render() {
        if (!ready) return
        main.removeCallbacks(timeout)
        main.postDelayed(timeout, TIMEOUT)
        view?.evaluateJavascript("window.blankRender&&window.blankRender()", null)
    }

    fun event(id: String, value: Any) {
        if (id.length > 100) return
        val encoded = if (value is String) JSONObject.quote(value) else value.toString()
        view?.evaluateJavascript("window.blankEvent&&window.blankEvent(${JSONObject.quote(id)},$encoded)", null)
    }

    fun destroy() {
        main.removeCallbacksAndMessages(null)
        view?.destroy()
        view = null
    }

    private fun receive(type: String, payload: String) {
        if (view == null) return
        if (type == "log") return listener.onLog(payload.take(2000))
        main.removeCallbacks(timeout)
        try {
            when (type) {
                "ready" -> JSONTokener(payload).nextValue().let { it as JSONObject }.let {
                    listener.onReady(it.optBoolean("widget"), it.optString("name").take(60), it.optInt("interval").coerceIn(0, 3600), it.optJSONArray("settings") ?: JSONArray())
                }
                "render" -> listener.onRender(JSONObject(payload).get("value"))
                "error" -> listener.onError(payload.take(500))
            }
        } catch (_: Exception) {
            listener.onError("Respuesta no válida")
        }
    }

    /** Called from the WebView's JavaScript thread. */
    private inner class Host {
        @JavascriptInterface fun read(key: String): String = storage.read(key)
        @JavascriptInterface fun write(key: String, value: String): Boolean = storage.write(key, value)
        @JavascriptInterface fun post(type: String, payload: String) {
            if (payload.length <= 200_000) main.post { receive(type, payload) }
            else main.post { receive("error", "Resultado demasiado grande") }
        }
        @JavascriptInterface fun fetch(id: String, url: String) = request(id, url) {
            Thread {
                try { answer(id, true, WidgetNetwork.get(url, network, written)) }
                catch (e: Exception) { answer(id, false, WidgetNetwork.explain(e)) }
                finally { requests.release() }
            }.start()
        }
        @JavascriptInterface fun page(id: String, url: String) = request(id, url) {
            main.post {
                if (view == null || pages == null || !WidgetNetwork.isChosen(url, network, written)) {
                    requests.release()
                    return@post answer(id, false, if (pages == null) "Disponible al instalarlo" else "URL no autorizada")
                }
                // Loading a whole page takes longer than one answer.
                main.removeCallbacks(timeout)
                pages.read(url) { result ->
                    requests.release()
                    answer(id, result != null, result ?: "No se pudo abrir")
                }
            }
        }
        private fun request(id: String, url: String, run: () -> Unit) {
            if (id.length > 30 || url.length > 4096) return
            if (network.isEmpty()) return answer(id, false, "Sin permiso de red")
            if (!requests.tryAcquire()) return answer(id, false, "Hay demasiadas solicitudes")
            run()
        }
        private fun answer(id: String, ok: Boolean, body: String) {
            main.post { view?.evaluateJavascript("window.blankFetched(${JSONObject.quote(id)},$ok,${JSONObject.quote(body)})", null) }
        }
    }

    private companion object {
        const val TIMEOUT = 20_000L
        const val PAGE = "<html><head><meta http-equiv='Content-Security-Policy' content=\"default-src 'none'; script-src 'unsafe-eval'\"></head><body></body></html>"
        private var script: String? = null
        /** Shared with Windows; see docs/widgets.md. */
        fun script(context: Context) = script ?: context.assets.open("widgets/runtime.js").bufferedReader().use { it.readText() }.trim().also { script = it }
    }
}

/** What each network permission covers. docs/widgets.md has the same table, which Windows follows too. */
internal object WidgetNetwork {
    /** The sites that the person wrote in the widget's settings. */
    const val CHOSEN = "*"
    /** Only for the catalog's own Gmail widget: it reads with the session that is open in the browser. */
    const val MAIL = "mail.google.com"
    private val mailPath = Regex("/mail/u/[0-9]/feed/atom")
    private val paths = mapOf(
        "api.github.com" to mapOf("api.github.com" to Regex("/repos/[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+/(actions/runs|pulls)")),
        "www.youtube.com" to mapOf("www.youtube.com" to Regex("/feeds/videos\\.xml|/@[^/]+")),
        "mindicador.cl" to mapOf("mindicador.cl" to Regex("/api(/[a-z_]+)?")),
        // Open-Meteo looks up cities on a host of its own.
        "api.open-meteo.com" to mapOf("api.open-meteo.com" to Regex("/v1/forecast"), "geocoding-api.open-meteo.com" to Regex("/v1/search")),
        "en.wikipedia.org" to mapOf("en.wikipedia.org" to Regex("/w/api\\.php"))
    )
    val hosts = paths.keys + CHOSEN
    private const val LIMIT = 4_000_000
    private val address = Regex("""(?:https?://)?([A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)+)(?:[/?#]\S*)?""")

    fun name(host: String) = if (host == CHOSEN) "los sitios que escribas en sus ajustes" else host

    fun get(raw: String, allowed: String, written: List<String> = emptyList()): String {
        val uri = secure(raw)
        if (allowed == CHOSEN) {
            if (!isChosen(raw, allowed, written)) throw IOException("URL no autorizada")
            return read(uri, redirects = 5)
        }
        if (allowed == MAIL) {
            if (uri.host != MAIL || !mailPath.matches(uri.rawPath) || uri.rawQuery != null) throw IOException("URL no autorizada")
            // The script never sees the cookies, and no redirect can take them elsewhere.
            val cookies = android.webkit.CookieManager.getInstance().getCookie(raw) ?: throw IOException("HTTP 401")
            return read(uri, cookies = cookies)
        }
        val path = paths[allowed]?.get(uri.host) ?: throw IOException("URL no autorizada")
        if (!path.matches(uri.rawPath)) throw IOException("URL no autorizada")
        return read(uri)
    }

    /** Whether [raw] belongs to a site that is [written] in the settings. */
    fun isChosen(raw: String, allowed: String, written: List<String>): Boolean {
        val host = runCatching { secure(raw).host }.getOrNull() ?: return false
        return allowed == CHOSEN && host != MAIL && written.any { text ->
            text.lineSequence().any { address.matchEntire(it.trim())?.groupValues?.get(1).equals(host, ignoreCase = true) }
        }
    }

    fun explain(error: Exception) = when (error) {
        is java.net.UnknownHostException, is java.net.ConnectException -> "Sin conexión"
        is java.net.SocketTimeoutException -> "Tardó demasiado en responder"
        else -> error.message ?: "Error de red"
    }

    private fun secure(raw: String): URI {
        val uri = try { URI(raw) } catch (_: java.net.URISyntaxException) { throw IOException("URL no válida") }
        if (uri.scheme != "https" || uri.host == null || uri.port != -1 || uri.userInfo != null || uri.rawFragment != null) throw IOException("URL no autorizada")
        return uri
    }

    /** Reads an address, without cookies unless they are given. Redirects are only followed to other public https addresses. */
    fun read(start: URI, accept: String = "*/*", token: String? = null, redirects: Int = 0, cookies: String? = null): String {
        var uri = start
        repeat(redirects + 1) {
            if (redirects > 0 && java.net.InetAddress.getAllByName(uri.host).any { it.isPrivate() }) throw IOException("URL no autorizada")
            val connection = uri.toURL().openConnection() as HttpsURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = 8000
                connection.readTimeout = 8000
                connection.setRequestProperty("User-Agent", "blank-browser")
                connection.setRequestProperty("Accept", accept)
                connection.setRequestProperty("Accept-Language", "es")
                token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
                cookies?.let { connection.setRequestProperty("Cookie", it) }
                val next = connection.getHeaderField("Location")
                when {
                    connection.responseCode == 200 -> return decode(connection.inputStream.use { limited(it) }, connection.contentType)
                    connection.responseCode in 300..308 && next != null && redirects > 0 -> uri = secure(uri.resolve(next).toString())
                    else -> throw IOException("HTTP ${connection.responseCode}")
                }
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Demasiadas redirecciones")
    }

    fun limited(input: java.io.InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16_384)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) return out.toByteArray()
            if (out.size() + count > LIMIT) throw IOException("Respuesta demasiado grande")
            out.write(buffer, 0, count)
        }
    }

    /** Older news sites still use ISO-8859-1 and only say so inside the file. */
    internal fun decode(bytes: ByteArray, type: String?): String {
        val start = String(bytes, 0, minOf(bytes.size, 1024), Charsets.ISO_8859_1)
        val name = Regex("""charset=["']?([\w-]+)""", RegexOption.IGNORE_CASE).find(type.orEmpty())
            ?: Regex("""(?:charset|encoding)=["']?([\w-]+)""", RegexOption.IGNORE_CASE).find(start)
        val charset = name?.let { runCatching { charset(it.groupValues[1]) }.getOrNull() } ?: Charsets.UTF_8
        return String(bytes, charset)
    }
}

/** Local networks, including IPv6 unique local addresses, which Java does not count as such. */
internal fun java.net.InetAddress.isPrivate() = isAnyLocalAddress || isLoopbackAddress || isLinkLocalAddress || isSiteLocalAddress || isMulticastAddress ||
    this is java.net.Inet6Address && address[0].toInt() and 0xfe == 0xfc

/** The native monitor only reads a repository's Actions runs, with the token that the person saved for it. */
internal object GitHubApi {
    private val path = Regex("/repos/[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+/actions/runs")
    val repository = Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")

    fun get(url: String, token: String?): String {
        val uri = URI(url)
        if (uri.scheme != "https" || uri.host != "api.github.com" || uri.port != -1 || uri.userInfo != null || !path.matches(uri.path)) throw IOException("URL no autorizada")
        return WidgetNetwork.read(uri, "application/vnd.github+json", token)
    }
}
