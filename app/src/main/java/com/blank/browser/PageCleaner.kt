package com.blank.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.util.concurrent.ConcurrentLinkedQueue
import org.json.JSONArray
import org.json.JSONException

/**
 * Removes what blocking requests leaves behind in one WebView: empty boxes, ads served by the page itself and
 * YouTube's ad breaks. Pages get no way to call back into blank.; it only reads the value each script returns.
 */
internal class PageCleaner(private val view: WebView, private val protects: (String) -> Boolean) {
    private val script = asset(view.context, "hide.js")
    private val blocked = ConcurrentLinkedQueue<String>()
    private val handler = Handler(Looper.getMainLooper())
    private var youtube: ScriptHandler? = null
    private var closed = false
    private var lastScroll = 0L

    init {
        // Pages often load more ads as you read.
        view.setOnScrollChangeListener { _, _, _, _, _ ->
            val now = System.currentTimeMillis()
            if (now - lastScroll > 1500) { lastScroll = now; handler.postDelayed(::pass, 1000) }
        }
    }

    /** Called from WebView's network thread with each blocked address. */
    fun onBlocked(url: String) { if (blocked.size < 500) blocked.add(url) }

    /** A new document is about to replace this one. */
    fun reset() {
        handler.removeCallbacksAndMessages(null)
        blocked.clear()
    }

    /** The document is visible: hide what is known for this site before its ads arrive. */
    fun start() { host()?.let { clean(FilterUpdates.cosmetics.forHost(it)) } }

    fun finish() {
        start()
        longArrayOf(1000, 3000, 8000).forEach { handler.postDelayed(::pass, it) }
    }

    private fun pass() = clean(emptyList())

    private fun host(): String? = view.takeIf { !closed }?.url?.takeIf { it.startsWith("https://") }?.let(Address::host)?.takeIf(protects)

    private fun clean(selectors: List<String>) {
        val host = host() ?: return
        view.evaluateJavascript("$script(${JSONArray(selectors)},${JSONArray(blocked.toList())})") { result ->
            val tokens = try { JSONArray(result).let { list -> List(list.length()) { list.optString(it) } } } catch (_: JSONException) { emptyList() }
            // The page may have changed while the script ran.
            if (tokens.isEmpty() || host() != host) return@evaluateJavascript
            val needed = FilterUpdates.cosmetics.forTokens(host, tokens)
            if (needed.isNotEmpty()) clean(needed)
        }
    }

    /** Applies from the next page load. [exceptions] are the sites where the user turned protection off; [fast] also asks for videos without ads. */
    fun protectVideo(on: Boolean, exceptions: Set<String>, fast: Boolean = false) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        youtube?.remove()
        youtube = if (!on) null else WebViewCompat.addDocumentStartJavaScript(
            view, "${asset(view.context, "youtube.js")}(${JSONArray(exceptions.toList())},$fast);",
            setOf("https://youtube.com", "https://*.youtube.com", "https://*.youtube-nocookie.com")
        )
    }

    fun close() {
        closed = true
        reset()
    }

    private companion object {
        val assets = HashMap<String, String>()
        /** Each file is one function expression, ready to be called with its arguments. */
        fun asset(context: Context, name: String) = assets.getOrPut(name) {
            context.assets.open(name).bufferedReader().use { it.readText() }.trim()
        }
    }
}
