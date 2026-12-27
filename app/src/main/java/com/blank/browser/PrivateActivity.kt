package com.blank.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Process
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.webkit.ProcessGlobalConfig
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream
import java.io.File

/** Private browsing lives in another process with a disposable WebView directory. */
class PrivateActivity : Activity() {
    private val rootDirectory by lazy { File(noBackupFilesDir, "blank-private-webview") }
    private var page: WebView? = null
    @Volatile private var documentHost = ""
    private var ownsDirectory = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        FilterUpdates.start(applicationContext, allowDownload = false)
        val cream = Color.rgb(241, 239, 233)
        val background = Color.rgb(30, 29, 28)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(background)
            fitsSystemWindows = true
        }
        setContentView(root)
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val back = Button(this).apply { text = "←"; contentDescription = "Atrás" }
        val close = Button(this).apply { text = "Cerrar"; setOnClickListener { finishAndRemoveTask() } }
        val heading = TextView(this).apply { text = "Blank · Privado"; setTextColor(cream); textSize = 17f }
        bar.addView(back)
        bar.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(close)
        root.addView(bar)
        val description = TextView(this).apply {
            setTextColor(cream)
            text = "La sesión se mantiene separada del navegador habitual."
            setPadding(16, 4, 16, 12)
        }
        root.addView(description)

        try {
            check(WebViewFeature.isStartupFeatureSupported(this, WebViewFeature.STARTUP_FEATURE_SET_DIRECTORY_BASE_PATHS))
            check(!rootDirectory.exists() || rootDirectory.deleteRecursively())
            ownsDirectory = true
            ProcessGlobalConfig.apply(ProcessGlobalConfig().setDirectoryBasePaths(
                this, File(rootDirectory, "data"), File(rootDirectory, "cache")))
            val shield = Shield(assets.open("blocklist.txt").bufferedReader().use { it.readLines() }.asSequence())
            val slots = assets.open("ad-slots.js").bufferedReader().use { it.readText() }
            val address = EditText(this).apply {
                hint = "Buscar o escribir una dirección"
                setHintTextColor(0xffaea99e.toInt())
                setTextColor(cream)
                isSingleLine = true
                imeOptions = EditorInfo.IME_ACTION_GO
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
                isSaveEnabled = false
            }
            val web = WebView(this).also { page = it }
            web.isSaveEnabled = false
            web.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            web.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                setGeolocationEnabled(false)
                javaScriptCanOpenWindowsAutomatically = false
            }
            CookieManager.getInstance().setAcceptThirdPartyCookies(web, false)
            web.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                    request.url.scheme != "https"

                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val host = request.url.host ?: return null
                    if (request.isForMainFrame) { documentHost = host; return null }
                    return if (shield.blocks(host, documentHost, request.url.encodedPath.orEmpty()))
                        WebResourceResponse("text/plain", "UTF-8", 204, "No Content", emptyMap(), ByteArrayInputStream(byteArrayOf()))
                    else null
                }

                override fun onPageFinished(view: WebView, url: String) {
                    if (!address.hasFocus()) address.setText(url)
                    view.evaluateJavascript(slots, null)
                }
            }
            back.setOnClickListener { if (web.canGoBack()) web.goBack() }
            address.setOnEditorActionListener { _, action, _ ->
                if (action != EditorInfo.IME_ACTION_GO) return@setOnEditorActionListener false
                Address.resolve(address.text.toString(), SearchEngine.DUCKDUCKGO)?.let {
                    address.clearFocus()
                    (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                        .hideSoftInputFromWindow(address.windowToken, 0)
                    web.loadUrl(it)
                }
                true
            }
            root.addView(address)
            root.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
            web.requestFocus()
        } catch (_: IllegalStateException) {
            description.text = "El motor de este dispositivo no pudo crear una sesión aislada."
        }
    }

    override fun onDestroy() {
        val web = page
        page = null
        if (web != null) {
            (web.parent as? android.view.ViewGroup)?.removeView(web)
            web.stopLoading()
            web.destroy()
        }
        super.onDestroy()
        // On an abrupt stop, the next private launch removes this directory before opening WebView.
        if (ownsDirectory) rootDirectory.deleteRecursively()
        if (isFinishing) Process.killProcess(Process.myPid())
    }
}
