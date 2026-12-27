package com.blank.browser

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Bundle
import android.os.Process
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.webkit.ProcessGlobalConfig
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream
import java.io.File

/** Private browsing lives in another process with a disposable WebView directory. Always dark, to tell it apart. */
class PrivateActivity : BlankActivity() {
    private val rootDirectory by lazy { File(noBackupFilesDir, "blank-private-webview") }
    private val shield by lazy { Shield(assets.open("blocklist.txt").bufferedReader().use { it.readLines() }.asSequence()) }
    private var page: WebView? = null
    private var cleaner: PageCleaner? = null
    @Volatile private var documentHost = ""
    private var ownsDirectory = false
    private var progressValue = 100
    private var upgraded: String? = null
    private var failedUrl: String? = null
    private var keyboard = false

    private lateinit var root: LinearLayout
    private lateinit var body: FrameLayout
    private lateinit var progress: View
    private lateinit var address: EditText
    private lateinit var addressRow: View
    private lateinit var addressIcon: ImageView
    private lateinit var addressAction: ImageView
    private lateinit var navigation: View
    private lateinit var backButton: View
    private lateinit var forwardButton: View
    /** Covers the page with the welcome or an error. */
    private var cover: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        palette = Palette(true)
        setTheme(R.style.Blank_Dark)
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        FilterUpdates.start(applicationContext, allowDownload = false)
        root = column().apply { setBackgroundColor(palette.background); isFocusableInTouchMode = true }
        body = FrameLayout(this)
        root.addView(body, LinearLayout.LayoutParams(MATCH, 0, 1f))
        buildChrome()
        setContentView(root)
        edgeToEdge(root) { typing -> keyboard = typing; root.post { refresh() } }
        try {
            val web = isolatedPage()
            page = web
            body.addView(web, FrameLayout.LayoutParams(MATCH, MATCH))
            showCover("Navegación privada", "Aquí no se guardan historial, cookies ni datos de los sitios. Al cerrar, todo se borra. Tu operador y las páginas que visites aún pueden ver tu conexión.")
        } catch (_: IllegalStateException) {
            addressRow.visibility = View.GONE
            showCover("No disponible", "El motor web de este teléfono no puede crear una sesión aislada. Actualiza Android System WebView desde Google Play e inténtalo de nuevo.")
        }
        refresh()
    }

    private fun buildChrome() {
        progress = View(this).apply { setBackgroundColor(palette.orange); pivotX = 0f; scaleX = 0f }
        root.addView(progress, LinearLayout.LayoutParams(MATCH, dp(2)))
        addressIcon = icon(R.drawable.ic_search, palette.muted)
        address = EditText(this).apply {
            hint = "Busca o escribe una dirección"
            textSize = 15f
            isSingleLine = true
            setTextColor(palette.ink)
            setHintTextColor(palette.muted)
            background = null
            setPadding(0, 0, 0, 0)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            isSaveEnabled = false
            setSelectAllOnFocus(true)
            setOnEditorActionListener { _, _, _ ->
                Address.resolve(text.toString(), SearchEngine.DUCKDUCKGO)?.let { stopTyping(); load(it) }
                true
            }
            setOnFocusChangeListener { _, focused ->
                if (focused) { setText(currentUrl().orEmpty()); selectAll() }
                refresh()
            }
        }
        addressAction = iconButton(R.drawable.ic_rotate_cw, "Recargar") {
            when {
                address.hasFocus() -> address.setText("")
                progressValue < 100 -> page?.stopLoading()
                else -> reload()
            }
        }
        addressRow = row().apply {
            background = shape(palette.surface, 16)
            addView(addressIcon, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(address, LinearLayout.LayoutParams(0, MATCH, 1f))
            addView(addressAction, LinearLayout.LayoutParams(dp(48), dp(48)))
        }
        root.addView(addressRow, LinearLayout.LayoutParams(MATCH, dp(48)).apply { setMargins(dp(16), dp(6), dp(16), dp(6)) })
        navigation = row().apply {
            setPadding(dp(8), 0, dp(16), 0)
            backButton = iconButton(R.drawable.ic_arrow_left, "Atrás") { goBack() }
            forwardButton = iconButton(R.drawable.ic_arrow_right, "Adelante") { hideCover(); page?.goForward() }
            addView(backButton, LinearLayout.LayoutParams(dp(56), dp(52)))
            addView(forwardButton, LinearLayout.LayoutParams(dp(56), dp(52)))
            addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
            addView(button("Cerrar y borrar") { finishAndRemoveTask() }, LinearLayout.LayoutParams(WRAP, dp(48)))
        }
        root.addView(navigation, LinearLayout.LayoutParams(MATCH, dp(56)))
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun isolatedPage(): WebView {
        check(WebViewFeature.isStartupFeatureSupported(this, WebViewFeature.STARTUP_FEATURE_SET_DIRECTORY_BASE_PATHS))
        check(!rootDirectory.exists() || rootDirectory.deleteRecursively())
        ownsDirectory = true
        // Must happen before anything else touches WebView in this process.
        ProcessGlobalConfig.apply(ProcessGlobalConfig().setDirectoryBasePaths(this, File(rootDirectory, "data"), File(rootDirectory, "cache")))
        val web = WebView(this)
        web.isSaveEnabled = false
        web.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            setGeolocationEnabled(false)
            javaScriptCanOpenWindowsAutomatically = false
        }
        applyAgent(web, false)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false)
        web.webViewClient = Client()
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) { progressValue = newProgress; refresh() }
            override fun onShowCustomView(view: View, callback: CustomViewCallback) = enterFullscreen(view, callback)
            override fun onHideCustomView() = exitFullscreen()
        }
        // A file would outlive the session, so it is left to the regular browser.
        web.setDownloadListener { _, _, _, _, _ -> toast("Las descargas no están disponibles en privado") }
        cleaner = PageCleaner(web) { true }.apply { protectVideo(true, emptySet()) }
        return web
    }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            return when (request.url.scheme?.lowercase()) {
                "https", "about", "blob", "data" -> false
                "http" -> {
                    val secure = Address.upgrade(url)
                    // A site that keeps sending us back to http has no secure version: let the load fail and explain it.
                    if (!request.isForMainFrame || (request.isRedirect && upgraded == secure)) return false
                    load(secure)
                    upgraded = secure
                    true
                }
                else -> { if (request.isForMainFrame) toast("Este enlace necesita otra app y no se abre en privado"); true }
            }
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val host = request.url.host ?: return null
            if (request.isForMainFrame) { documentHost = host; return null }
            if (!shield.blocks(host, documentHost, request.url.encodedPath.orEmpty())) return null
            cleaner?.onBlocked(request.url.toString())
            return WebResourceResponse("text/plain", "UTF-8", 204, "No Content", emptyMap(), ByteArrayInputStream(ByteArray(0)))
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            documentHost = Address.host(url)
            cleaner?.reset()
            if (url != failedUrl) hideCover()
            refresh()
        }

        override fun onPageCommitVisible(view: WebView, url: String) { cleaner?.start() }
        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) = refresh()
        override fun onPageFinished(view: WebView, url: String) { cleaner?.finish(); refresh() }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            fail(request.url.toString(), if (request.url.scheme == "http") "${request.url.host} no ofrece una conexión segura y blank. solo abre páginas cifradas."
                else "No se pudo abrir ${request.url.host}. Revisa la dirección o tu conexión.")
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            // Also called for resources inside a page; only the page itself deserves a full message.
            if (Address.host(error.url) == documentHost) fail(error.url, "El certificado de ${Address.displayHost(error.url)} no es válido, así que la conexión no es segura.")
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            toast("La página dejó de funcionar y la sesión privada se cerró")
            finishAndRemoveTask()
            return true
        }
    }

    private fun load(url: String) {
        upgraded = null
        failedUrl = null
        hideCover()
        page?.loadUrl(url)
    }

    private fun reload() {
        val failed = failedUrl
        if (failed != null) load(failed) else page?.reload()
    }

    private fun fail(url: String, message: String) {
        failedUrl = url
        showCover("Aquí no hay nada", message, "Reintentar", ::reload)
        refresh()
    }

    private fun showCover(heading: String, message: String, action: String? = null, run: () -> Unit = {}) {
        hideCover()
        cover = column().apply {
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            setBackgroundColor(palette.background)
            setPadding(dp(32), dp(32), dp(32), dp(32))
            addView(wordmark(size = 22f).apply { setPadding(0, 0, 0, dp(24)) })
            addView(label(heading, 28f, weight = 600))
            addView(label(message, 15f, palette.muted).apply { setPadding(0, dp(12), 0, dp(24)) })
            action?.let { addView(button(it, true, run), LinearLayout.LayoutParams(WRAP, WRAP)) }
        }.also { body.addView(it, FrameLayout.LayoutParams(MATCH, MATCH)) }
    }

    private fun hideCover() {
        cover?.let(body::removeView)
        cover = null
    }

    private fun currentUrl() = failedUrl ?: page?.url?.takeIf { it.startsWith("https://") }

    private fun refresh() {
        val typing = address.hasFocus()
        val url = currentUrl()
        val loading = url != null && progressValue < 100
        if (!typing) address.setText(Address.displayHost(url))
        addressIcon.setImageResource(if (typing || url == null) R.drawable.ic_search else R.drawable.ic_shield)
        addressAction.visibility = if (typing || url != null) View.VISIBLE else View.INVISIBLE
        addressAction.setImageResource(if (typing || loading) R.drawable.ic_x else R.drawable.ic_rotate_cw)
        addressAction.contentDescription = if (typing) "Borrar texto" else if (loading) "Detener" else "Recargar"
        progress.scaleX = if (loading) maxOf(5, progressValue) / 100f else 0f
        navigation.visibility = if (keyboard) View.GONE else View.VISIBLE
        fun enable(view: View, on: Boolean) { view.isEnabled = on; view.alpha = if (on) 1f else .3f }
        enable(backButton, page?.canGoBack() == true)
        enable(forwardButton, page?.canGoForward() == true)
    }

    private fun stopTyping() {
        if (!address.hasFocus()) return
        hideKeyboard()
        root.requestFocus()
    }

    private fun goBack() {
        when {
            fullscreen != null -> exitFullscreen()
            address.hasFocus() -> stopTyping()
            page?.canGoBack() == true -> { failedUrl = null; hideCover(); page?.goBack() }
            currentUrl() != null -> confirm("¿Cerrar la sesión privada?", "Se borrarán las páginas abiertas y sus datos.", "Cerrar") { finishAndRemoveTask() }
            else -> finishAndRemoveTask()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = goBack()

    override fun onDestroy() {
        exitFullscreen()
        cleaner?.close()
        page?.let { body.removeView(it); it.stopLoading(); it.destroy() }
        page = null
        super.onDestroy()
        // On an abrupt stop, the next private launch removes this directory before opening WebView.
        if (ownsDirectory) rootDirectory.deleteRecursively()
        if (isFinishing) Process.killProcess(Process.myPid())
    }
}
