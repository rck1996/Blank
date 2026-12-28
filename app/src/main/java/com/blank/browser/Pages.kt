package com.blank.browser

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Environment
import android.os.Message
import android.view.View
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import org.json.JSONException
import org.json.JSONObject

private const val DESKTOP_AGENT = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/%s Safari/537.36"

/** Hides DuckDuckGo's own "try our browser" prompts. */
private const val CLEAN_SEARCH = "(function(){function clean(){document.querySelectorAll('a,button').forEach(function(e){var t=(e.innerText||'').trim();if(/^(Prueba el navegador DuckDuckGo|Try the DuckDuckGo Browser)$/i.test(t)){e.style.display='none';}});}clean();new MutationObserver(clean).observe(document.body,{childList:true,subtree:true});})()"

/** Creates the WebView of [tab] and starts loading its address, if it has one. */
@SuppressLint("SetJavaScriptEnabled")
internal fun BrowserActivity.createPage(tab: Tab, load: Boolean = true): WebView {
    val page = WebView(this)
    page.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        allowFileAccess = false
        allowContentAccess = false
        useWideViewPort = true
        loadWithOverviewMode = true
        builtInZoomControls = true
        displayZoomControls = false
        setSupportMultipleWindows(true)
    }
    applyAgent(page, tab.desktop)
    applyTextSize(page)
    CookieManager.getInstance().setAcceptThirdPartyCookies(page, false)
    page.webViewClient = PageClient(this, tab)
    page.webChromeClient = PageChrome(this, tab)
    page.setDownloadListener { url, agent, disposition, mime, _ -> download(url, agent, disposition, mime) }
    page.setOnLongClickListener { linkMenu(page) }
    tab.view = page
    tab.cleaner = PageCleaner(page, ::protects).apply { protectVideo(shieldOn, shieldExceptions) }
    val state = tab.state
    tab.state = null
    if (load && (state == null || page.restoreState(state) == null)) tab.url?.let { page.loadUrl(it) }
    return page
}

/** Playing something, or holding text that has not been sent. */
private const val IN_USE = "(function(){var i,e,m=document.querySelectorAll('video,audio');for(i=0;i<m.length;i++)if(!m[i].paused)return true;" +
    "m=document.querySelectorAll('input,textarea,[contenteditable=true]');for(i=0;i<m.length;i++){e=m[i];" +
    "if(e.isContentEditable?(e.textContent||'').trim():e.type==='hidden'?false:/^(checkbox|radio)$/.test(e.type)?e.checked!==e.defaultChecked:e.value!==e.defaultValue)return true;}return false})()"

/** Releases the tabs that were left longest ago until only [keep] pages are loaded. Pages in use are left alone. */
internal fun BrowserActivity.releaseTabs(keep: Int) {
    val excess = tabs.count { it.view != null } - keep
    if (excess <= 0) return
    tabs.filter { it !== current && it.view != null && it.progress == 100 && it.error == null && it.url?.startsWith("https://") == true }
        .sortedBy { it.usedAt }.take(excess).forEach { tab ->
            val page = tab.view ?: return@forEach
            page.evaluateJavascript(IN_USE) { answer -> if (answer == "false" && tab.view === page && tab !== current) tab.release() }
        }
}

internal fun BlankActivity.applyAgent(page: WebView, desktop: Boolean) {
    val standard = android.webkit.WebSettings.getDefaultUserAgent(this)
    page.settings.userAgentString = if (desktop) {
        DESKTOP_AGENT.format(Regex("Chrome/([0-9.]+)").find(standard)?.groupValues?.get(1) ?: "130.0.0.0")
    } else {
        // blank. is a full browser, not a page embedded in another app.
        standard.replace("; wv)", ")").replace(Regex(" Version/[0-9.]+"), "")
    }
}

private class PageClient(private val activity: BrowserActivity, private val tab: Tab) : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val url = request.url.toString()
        return when (request.url.scheme?.lowercase()) {
            "https" -> { if (request.isForMainFrame) tab.clearError(); false }
            "http" -> {
                val secure = Address.upgrade(url)
                // A site that keeps sending us back to http has no secure version: let the load fail and explain it.
                if (!request.isForMainFrame || (request.isRedirect && tab.upgraded == secure)) return false
                tab.upgraded = secure
                tab.load(secure)
                true
            }
            "about", "blob", "data" -> false
            else -> { if (request.isForMainFrame) activity.openExternal(url, tab); true }
        }
    }

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val host = request.url.host?.lowercase() ?: return null
        if (request.isForMainFrame) { tab.host = host; return null }
        val pageHost = tab.host
        if (!activity.protects(pageHost) || !activity.shield.blocks(host, pageHost, request.url.encodedPath.orEmpty())) return null
        tab.blocked.incrementAndGet()
        tab.cleaner?.onBlocked(request.url.toString())
        activity.blockedTotal.incrementAndGet()
        return WebResourceResponse("text/plain", "UTF-8", 204, "No Content", emptyMap(), ByteArrayInputStream(ByteArray(0)))
    }

    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
        if (tab === activity.current) {
            activity.sitePermissions.cancel(notify = true)
            activity.closeReader()
        }
        if (url != tab.failedUrl) tab.clearError()
        tab.url = url
        tab.host = Address.host(url)
        tab.blocked.set(0)
        tab.cleaner?.reset()
        update()
    }

    override fun onPageCommitVisible(view: WebView, url: String) { tab.cleaner?.start() }

    override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
        if (tab.error == null) tab.url = url
        update()
    }

    override fun onPageFinished(view: WebView, url: String) {
        update()
        if (tab.error != null || !url.startsWith("https://") || view.url != url) return
        activity.history.add(Link(view.title.orEmpty(), url, System.currentTimeMillis()))
        val host = Address.host(url)
        val script = activity.siteRules().optString(host)
        // evaluateJavascript is not subject to the page's own content policy.
        if (script.isNotEmpty()) view.evaluateJavascript("(function(){$script\n})()", null)
        tab.cleaner?.finish()
        if (activity.protects(host) && Address.displayHost(url) == "duckduckgo.com") view.evaluateJavascript(CLEAN_SEARCH, null)
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (!request.isForMainFrame) return
        fail(request.url.toString(), when (error.errorCode) {
            ERROR_HOST_LOOKUP -> "No se encontró ${request.url.host}. Revisa la dirección o tu conexión."
            ERROR_TIMEOUT -> "${request.url.host} tardó demasiado en responder."
            ERROR_CONNECT, ERROR_IO -> "No se pudo conectar con ${request.url.host}."
            else -> if (request.url.scheme == "http") "${request.url.host} no ofrece una conexión segura y blank. solo abre páginas cifradas." else "No se pudo abrir ${request.url.host}. ${error.description}"
        })
    }

    override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
        handler.cancel()
        // Also called for resources inside a page; only the page itself deserves a full message.
        if (Address.host(error.url) == tab.host) fail(error.url, "El certificado de ${Address.displayHost(error.url)} no es válido, así que la conexión no es segura.")
    }

    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        val failed = tab.url
        tab.destroy()
        tab.progress = 100
        if (activity.current === tab && activity.screen == Screen.PAGE) {
            activity.createPage(tab, load = false)
            tab.failedUrl = failed
            tab.error = "La página dejó de funcionar."
            activity.showPage()
        }
        return true
    }

    private fun fail(url: String, message: String) {
        tab.url = url
        tab.failedUrl = url
        tab.error = message
        update()
    }

    private fun update() {
        if (activity.current !== tab) return
        activity.refreshError()
        activity.refreshChrome()
    }
}

private class PageChrome(private val activity: BrowserActivity, private val tab: Tab) : WebChromeClient() {
    private var locationRequest: android.webkit.GeolocationPermissions.Callback? = null
    override fun onPermissionRequest(request: android.webkit.PermissionRequest) = activity.sitePermissions.request(tab, request)
    override fun onPermissionRequestCanceled(request: android.webkit.PermissionRequest) = activity.sitePermissions.cancel(request)
    override fun onGeolocationPermissionsShowPrompt(origin: String, callback: android.webkit.GeolocationPermissions.Callback) {
        locationRequest = callback
        activity.sitePermissions.geolocation(tab, origin, callback)
    }
    override fun onGeolocationPermissionsHidePrompt() {
        locationRequest?.let { activity.sitePermissions.cancel(it) }
        locationRequest = null
    }

    override fun onProgressChanged(view: WebView, newProgress: Int) {
        tab.progress = newProgress
        if (activity.current === tab) activity.refreshChrome()
    }

    override fun onReceivedTitle(view: WebView, title: String) { if (tab.error == null) tab.title = title }

    override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
        // Pop-ups that nobody asked for are not opened.
        if (!isUserGesture) return false
        val child = Tab("about:blank")
        activity.tabs.add(activity.tabs.indexOf(tab) + 1, child)
        (resultMsg.obj as WebView.WebViewTransport).webView = activity.createPage(child, load = false)
        resultMsg.sendToTarget()
        activity.select(child)
        return true
    }

    override fun onCloseWindow(window: WebView) {
        val visible = activity.current === tab && activity.screen == Screen.PAGE
        activity.closeTab(tab)
        if (visible) activity.showPage()
    }

    override fun onShowFileChooser(webView: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
        activity.fileCallback?.onReceiveValue(null)
        activity.fileCallback = callback
        return try {
            @Suppress("DEPRECATION")
            activity.startActivityForResult(params.createIntent(), BrowserActivity.REQUEST_UPLOAD)
            true
        } catch (_: ActivityNotFoundException) {
            activity.fileCallback = null
            activity.toast("No hay una app para elegir archivos")
            false
        }
    }

    override fun onShowCustomView(view: View, callback: CustomViewCallback) = activity.enterFullscreen(view, callback)
    override fun onHideCustomView() = activity.exitFullscreen()
}

internal fun BrowserActivity.siteRules(): JSONObject = try { JSONObject(prefs.getString("site_rules", "{}") ?: "{}") } catch (_: JSONException) { JSONObject() }

/** Hands mailto:, tel:, intent: and similar links to another app, after asking. */
private fun BrowserActivity.openExternal(url: String, tab: Tab) {
    if (current !== tab || screen != Screen.PAGE) return
    val intent = try {
        if (url.startsWith("intent:", true)) Intent.parseUri(url, Intent.URI_INTENT_SCHEME) else Intent(Intent.ACTION_VIEW, Uri.parse(url))
    } catch (_: java.net.URISyntaxException) { return }
    val fallback = intent.getStringExtra("browser_fallback_url")?.takeIf { it.startsWith("https://") }
    // A page may only reach activities that declare themselves browsable, never a component it names.
    intent.addCategory(Intent.CATEGORY_BROWSABLE)
    intent.component = null
    intent.selector = null
    intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
    // Some pages ask again and again.
    if (externalDialog?.isShowing == true) return
    externalDialog = confirm("Abrir otra app", "${Address.displayHost(tab.url)} quiere abrir un enlace fuera de blank.", "Abrir") {
        try { startActivity(intent) } catch (_: ActivityNotFoundException) {
            if (fallback != null) tab.load(fallback) else toast("No hay una app para este enlace")
        } catch (_: SecurityException) { toast("No se pudo abrir el enlace") }
    }
}

internal fun BrowserActivity.download(url: String, agent: String?, disposition: String?, mime: String?) {
    if (url.startsWith("blob:") || url.startsWith("data:")) return downloadGenerated(url, disposition, mime)
    val source = Address.upgrade(url)
    if (!source.startsWith("https://")) return toast("Este tipo de descarga aún no es compatible")
    val name = URLUtil.guessFileName(source, disposition, mime)
    confirm("Descargar archivo", "$name\nDesde ${Address.displayHost(source)}", "Descargar") {
        try {
            val request = DownloadManager.Request(Uri.parse(source))
                .setTitle(name)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            mime?.takeIf { it.isNotEmpty() }?.let { request.setMimeType(it) }
            agent?.let { request.addRequestHeader("User-Agent", it) }
            CookieManager.getInstance().getCookie(source)?.let { request.addRequestHeader("Cookie", it) }
            getSystemService(DownloadManager::class.java)!!.enqueue(request)
            toast("Descargando $name")
        } catch (e: Exception) { toast("No se pudo descargar: ${e.message}") }
    }
}

internal fun BrowserActivity.copy(text: String) {
    getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("blank.", text))
    toast("Enlace copiado")
}

internal fun BrowserActivity.share(url: String, title: String = "") {
    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url).putExtra(Intent.EXTRA_SUBJECT, title), null))
}

private fun BrowserActivity.linkMenu(page: WebView): Boolean {
    val hit = page.hitTestResult
    val extra = hit.extra ?: return false
    val image = hit.type == WebView.HitTestResult.IMAGE_TYPE || hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
    if (!image && hit.type != WebView.HitTestResult.SRC_ANCHOR_TYPE) return false
    val url = Address.upgrade(extra)
    if (!url.startsWith("https://")) return false
    val options = mutableListOf(
        BlankActivity.Option(R.drawable.ic_plus, if (image) "Abrir imagen en otra pestaña" else "Abrir en otra pestaña") { openInNewTab(url, background = true) },
        BlankActivity.Option(R.drawable.ic_copy, "Copiar enlace") { copy(url) },
        BlankActivity.Option(R.drawable.ic_share_2, "Compartir") { share(url) }
    )
    if (image) options += BlankActivity.Option(R.drawable.ic_download, "Descargar imagen") { download(url, page.settings.userAgentString, null, null) }
    menu(Address.displayHost(url), options)
    return true
}
