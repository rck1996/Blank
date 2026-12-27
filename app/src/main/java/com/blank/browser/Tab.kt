package com.blank.browser

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.WebView
import java.util.concurrent.atomic.AtomicInteger

/** One tab. Its WebView is only created when the tab is first opened, so restored tabs cost nothing. */
internal class Tab(var url: String? = null, var title: String = "") {
    var view: WebView? = null
    @Volatile var cleaner: PageCleaner? = null
    var preview: Bitmap? = null
    var progress = 100
    var desktop = false
    var error: String? = null
    var failedUrl: String? = null
    var upgraded: String? = null

    /** Host of the page being loaded. Read from WebView's network thread. */
    @Volatile var host = ""
    val blocked = AtomicInteger()

    val name: String get() = title.ifBlank { Address.displayHost(url).ifEmpty { "Nueva pestaña" } }

    /** Pages visited in this tab, kept while its WebView is released. */
    var state: Bundle? = null
    var usedAt = 0L

    fun clearError() { error = null; failedUrl = null }

    fun load(target: String) {
        clearError()
        state = null
        url = target
        view?.loadUrl(target)
    }

    fun reload() {
        val failed = failedUrl
        clearError()
        if (failed != null) view?.loadUrl(failed) else view?.reload()
    }

    fun capture() {
        val page = view ?: return
        if (page.width <= 0 || page.height <= 0 || page.parent == null || error != null) return
        val scale = minOf(1f, 360f / page.width)
        val bitmap = Bitmap.createBitmap(maxOf(1, (page.width * scale).toInt()), maxOf(1, (page.height * scale).toInt()), Bitmap.Config.RGB_565)
        val canvas = Canvas(bitmap)
        canvas.scale(scale, scale)
        canvas.translate(-page.scrollX.toFloat(), -page.scrollY.toFloat())
        page.draw(canvas)
        preview = bitmap
    }

    /** Frees the page's memory. It loads again, with its back history, when the tab is next opened. */
    fun release() {
        val page = view ?: return
        val picture = preview
        state = Bundle().also { page.saveState(it) }
        destroy()
        preview = picture
    }

    fun destroy() {
        cleaner?.close()
        cleaner = null
        view?.let { (it.parent as? ViewGroup)?.removeView(it); it.destroy() }
        view = null
        preview = null
    }
}
