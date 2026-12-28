package com.blank.browser

import android.annotation.SuppressLint
import android.text.TextUtils
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

/** What Mozilla's Readability found in a page. [content] is HTML written by the site. */
internal class Article(val title: String, val byline: String, val site: String, val language: String, val direction: String, val content: String)

/** Finds the article in the current page and shows it in blank.'s own type. */
internal fun BrowserActivity.openReader() {
    val tab = current ?: return
    val page = tab.view ?: return
    val url = tab.url ?: return
    val library = assets.open("readability.js").bufferedReader().use { it.readText() }
    // Works on a copy, so the page itself stays as it was. "module" is hidden in case the page defines one.
    page.evaluateJavascript("""(function(){try{var module;$library
        ;var a=new Readability(document.cloneNode(true)).parse();
        if(!a||(a.textContent||'').trim().length<400)return null;
        return JSON.stringify({title:a.title||document.title,byline:a.byline||'',site:a.siteName||'',lang:a.lang||'',dir:a.dir||'',content:a.content});
        }catch(e){return null}})()""") { result ->
        if (current !== tab || tab.view !== page || tab.url != url || screen != Screen.PAGE || isFinishing) return@evaluateJavascript
        val article = parseArticle(result) ?: return@evaluateJavascript toast("No hay un artículo que leer en esta página")
        showReader(readerView(article, url))
    }
}

internal fun parseArticle(result: String?): Article? = try {
    (JSONTokener(result.orEmpty()).nextValue() as? String)?.let(::JSONObject)?.let {
        Article(it.getString("title"), it.optString("byline"), it.optString("site"), it.optString("lang"), it.optString("dir"), it.getString("content"))
    }
} catch (_: JSONException) { null }

@SuppressLint("SetJavaScriptEnabled")
private fun BrowserActivity.readerView(article: Article, url: String) = WebView(this).apply {
    // The text comes from the site, so nothing in it may run. The page's policy below says the same.
    settings.javaScriptEnabled = false
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
    applyTextSize(this)
    setBackgroundColor(palette.background)
    val host = Address.host(url)
    webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val target = Address.upgrade(request.url.toString())
            if (request.hasGesture() && target.startsWith("https://")) openUrl(target)
            return true
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val target = request.url.host ?: return null
            if (!protects(host) || !shield.blocks(target, host, request.url.encodedPath.orEmpty())) return null
            return WebResourceResponse("text/plain", "UTF-8", 204, "No Content", emptyMap(), ByteArrayInputStream(ByteArray(0)))
        }
    }
    loadDataWithBaseURL(url, readerPage(article, Address.displayHost(url), palette) { name ->
        val font = if (name == "semibold") R.font.figtree_semibold else R.font.figtree_regular
        Base64.encodeToString(resources.openRawResource(font).use { it.readBytes() }, Base64.NO_WRAP)
    }, "text/html", "UTF-8", null)
}

internal fun readerPage(article: Article, host: String, palette: Palette, font: (String) -> String): String {
    fun color(value: Int) = "#%06x".format(value and 0xffffff)
    fun safe(value: String) = TextUtils.htmlEncode(value)
    val direction = if (article.direction == "rtl") "rtl" else "ltr"
    val details = listOf(article.site.ifBlank { host }, article.byline).map(String::trim).filter(String::isNotEmpty).distinctBy(String::lowercase).joinToString(" · ")
    return """<!DOCTYPE html><html lang="${safe(article.language)}" dir="$direction"><head><meta charset="utf-8">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src https: data:; style-src 'unsafe-inline'; font-src data:; form-action 'none'; base-uri 'none'">
<meta name="viewport" content="width=device-width, initial-scale=1"><meta name="color-scheme" content="${if (palette.dark) "dark" else "light"}">
<style>
@font-face{font-family:Figtree;src:url(data:font/ttf;base64,${font("regular")})}
@font-face{font-family:Figtree;font-weight:600;src:url(data:font/ttf;base64,${font("semibold")})}
*{box-sizing:border-box;max-width:100%}
body{margin:0 auto;max-width:42rem;padding:32px 24px 64px;background:${color(palette.background)};color:${color(palette.ink)};font:400 1.125rem/1.65 Figtree,sans-serif;overflow-wrap:break-word}
h1,h2,h3,h4{font-weight:600;line-height:1.25;letter-spacing:-.02em;margin:2em 0 .6em}
body>h1{font-size:1.9rem;letter-spacing:-.03em;margin:0 0 12px}h2{font-size:1.4rem}h3,h4{font-size:1.15rem}
b,strong,th{font-weight:600}
.details{margin:0 0 32px;color:${color(palette.muted)};font-size:.875rem}
p{margin:0 0 1.2em}
a{color:inherit;text-decoration-color:${color(palette.orange)};text-underline-offset:.2em}
img,picture,video{height:auto;border-radius:14px}figure{margin:1.6em 0}figcaption{margin-top:8px;color:${color(palette.muted)};font-size:.875rem;line-height:1.5}
blockquote{margin:1.6em 0;padding:16px 20px;border-radius:16px;background:${color(palette.surface)}}blockquote>:last-child{margin-bottom:0}
pre{padding:16px;border-radius:16px;background:${color(palette.surface)};font-size:.85rem;overflow-x:auto}
table{display:block;overflow-x:auto;border-collapse:collapse;font-size:.95rem}td,th{padding:8px 12px 8px 0;border-bottom:1px solid ${color(palette.line)};text-align:start}
hr{border:0;border-top:1px solid ${color(palette.line)};margin:2em 0}
iframe,object,embed,form,button,input{display:none}
</style></head><body><h1>${safe(article.title)}</h1><p class="details">${safe(details)}</p>${article.content}</body></html>"""
}

// Text size

internal const val TEXT_SIZE_MIN = 70
internal const val TEXT_SIZE_MAX = 200

/** Percentage chosen by the user, on top of the text size of Android itself. */
internal val BrowserActivity.pageTextSize get() = prefs.getInt("text_size", 100).coerceIn(TEXT_SIZE_MIN, TEXT_SIZE_MAX)

internal fun BrowserActivity.applyTextSize(page: WebView) {
    page.settings.textZoom = (pageTextSize * resources.configuration.fontScale).toInt()
}

internal fun BrowserActivity.textSheet() = sheet("Tamaño de texto") { panel, _ ->
    panel.addView(label("Se aplica a todas las páginas y al modo lectura.", 14f, palette.muted).apply { setPadding(dp(8), 0, dp(8), dp(16)) })
    val value = label("$pageTextSize %", 20f, weight = 600).apply {
        gravity = android.view.Gravity.CENTER
        accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    fun change(size: Int) {
        prefs.edit().putInt("text_size", size.coerceIn(TEXT_SIZE_MIN, TEXT_SIZE_MAX)).apply()
        value.text = "$pageTextSize %"
        tabs.mapNotNull { it.view }.forEach(::applyTextSize)
        reader?.let(::applyTextSize)
    }
    panel.addView(row().apply {
        background = shape(palette.surface, 16)
        fun step(name: String, size: Float, by: Int) = addView(label("A", size, weight = 600).apply {
            gravity = android.view.Gravity.CENTER
            contentDescription = name
            background = pressable(null, 16)
            isFocusable = true
            setOnClickListener { change(pageTextSize + by) }
        }, android.widget.LinearLayout.LayoutParams(dp(72), dp(60)))
        step("Reducir texto", 15f, -10)
        addView(value, android.widget.LinearLayout.LayoutParams(0, WRAP, 1f))
        step("Ampliar texto", 24f, 10)
    })
    panel.addView(button("Volver a 100 %") { change(100) }, android.widget.LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
}
