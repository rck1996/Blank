package com.blank.browser

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.JsResult
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import org.json.JSONObject

private var pageScript: String? = null

/** Answers a JSON object with the title, price, channel and feed of a page. Windows runs the same file. */
internal fun Context.pageScript() = pageScript ?: assets.open("widgets/page.js").bufferedReader().use { it.readText() }.also { pageScript = it }

/**
 * Opens the pages that the person follows, one at a time and out of sight. Many shops only write the price once their
 * scripts have run, so reading the file they send is not enough.
 */
@SuppressLint("SetJavaScriptEnabled")
internal class PageReader(private val activity: BrowserActivity) {
    private class Request(val url: String, val done: (String?) -> Unit)
    private val main = Handler(Looper.getMainLooper())
    private val waiting = ArrayDeque<Request>()
    private var view: WebView? = null
    private var current: Request? = null

    fun read(url: String, done: (String?) -> Unit) {
        waiting += Request(url, done)
        if (current == null) next()
    }

    fun destroy() {
        main.removeCallbacksAndMessages(null)
        waiting.clear()
        current = null
        view?.destroy()
        view = null
    }

    private fun next() {
        main.removeCallbacksAndMessages(null)
        view?.destroy()
        view = null
        val request = waiting.removeFirstOrNull()
        current = request
        if (request == null) return
        view = WebView(activity).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.setGeolocationEnabled(false)
            // Prices are found by how they look, and that needs a size.
            val width = activity.resources.displayMetrics.widthPixels
            measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(width * 2, View.MeasureSpec.EXACTLY))
            layout(0, 0, width, width * 2)
            webChromeClient = object : WebChromeClient() {
                override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean { result.cancel(); return true }
                override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean { result.cancel(); return true }
                override fun onJsPrompt(view: WebView, url: String, message: String, value: String?, result: android.webkit.JsPromptResult): Boolean { result.cancel(); return true }
            }
            webViewClient = object : WebViewClient() {
                private val host = Address.host(request.url)
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.url.scheme != "https"
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val target = request.url.host ?: return null
                    if (request.isForMainFrame || !activity.protects(host) || !activity.shield.blocks(target, host, request.url.encodedPath.orEmpty())) return null
                    return WebResourceResponse("text/plain", "UTF-8", 204, "No Content", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                }
                override fun onPageFinished(view: WebView, url: String) {
                    if (view !== this@PageReader.view) return
                    main.removeCallbacksAndMessages(null)
                    // Time for the page to ask for its price and draw it.
                    main.postDelayed({ look(last = false) }, 1500)
                }
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame && view === this@PageReader.view) finish(null)
                }
                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                    if (request.isForMainFrame && view === this@PageReader.view) finish(null)
                }
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    if (view === this@PageReader.view) finish(null)
                    return true
                }
            }
            loadUrl(request.url)
        }
        // Some pages never finish loading, and what they already show is enough.
        main.postDelayed({ look(last = true) }, 15_000)
    }

    private fun look(last: Boolean) {
        val asked = current ?: return
        view?.evaluateJavascript(activity.pageScript()) { answer ->
            if (current !== asked) return@evaluateJavascript
            val page = runCatching { JSONObject(answer) }.getOrNull()
            // Without a price there may be one on its way, so it looks once more.
            if (!last && page?.optDouble("price", 0.0) == 0.0) main.postDelayed({ look(last = true) }, 2500) else finish(page?.toString())
        }
    }

    private fun finish(result: String?) {
        val asked = current ?: return
        next()
        asked.done(result)
    }
}
