package com.blank.browser

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import org.json.JSONObject

/** One entry of assets/widgets/catalog.json, which Windows uses too. */
internal class CatalogItem(data: JSONObject, val source: String) {
    val id: String = data.getString("id")
    val name: String = data.getString("name")
    val detail: String = data.getString("detail")
    val icon: String = data.optString("icon")
    val size: String = data.optString("size", "medium")
    val interval = data.optInt("interval")
    val host: String = data.optString("host")
    val consent: String = data.optString("consent")
    val hidden = data.optBoolean("hidden")
    val preview: Any? = data.opt("preview")

    fun entry(): JSONObject = JSONObject().put("name", name).put("source", source).put("interval", interval).put("host", host)
}

private var catalog: List<CatalogItem>? = null

private fun Context.catalogItems(): List<CatalogItem> = catalog ?: run {
    fun read(name: String) = assets.open("widgets/$name").bufferedReader().use { it.readText() }
    val list = JSONObject(read("catalog.json")).getJSONArray("widgets")
    (0 until list.length()).map { index -> list.getJSONObject(index).let { CatalogItem(it, read(it.getString("id") + ".js")) } }.also { catalog = it }
}

internal fun Context.catalogItem(id: String): CatalogItem? = catalogItems().firstOrNull { it.id == id }

/** Installed catalog items always run the current version of their script. Studio files end in .js, so ids never clash. */
internal fun catalogSource(context: Context, id: String): String? = context.catalogItem(id)?.source

/** Every widget as it will look, one tap away from blank.home. */
internal fun BrowserActivity.catalog() {
    setScreen(Screen.EXTENSIONS, sectionPage("Widgets", "Elige lo que quieres ver al abrir blank.", ::home, plain = true) { page ->
        val installed = widgetLibrary()
        catalogItems().filter { !it.hidden }.forEach { item ->
            page.addView(catalogCard(item, installed.has(item.id)), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(if (page.childCount == 1) 24 else 12) })
        }
        page.section("Más")
        fun more(icon: Int, name: String, detail: String, run: () -> Unit) = page.addView(listRow(icon, name, detail, trailing = icon(R.drawable.ic_chevron_right, palette.muted), run = run).apply { setPadding(0, dp(6), 0, dp(6)) })
        more(R.drawable.ic_activity, "Repositorio privado de GitHub", "Compilaciones, con un token que guardas tú") { addMonitor() }
        more(R.drawable.ic_code, "Crear en blank.studio", "Escribe el tuyo en JavaScript") { studio() }
    })
}

private fun BrowserActivity.catalogCard(item: CatalogItem, installed: Boolean) = card {
    background = shape(palette.surface, 20)
    val small = item.size == "small"
    val sample = WidgetSurface(this@catalogCard, object : WidgetSurface.Actions {}).apply { item.preview?.let(::show) }
    // A picture of the widget: it does not react, and screen readers get the description instead.
    val picture = object : FrameLayout(context) { override fun onInterceptTouchEvent(event: MotionEvent) = true }
    picture.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    picture.addView(sample.view, FrameLayout.LayoutParams(MATCH, WRAP, android.view.Gravity.CENTER_VERTICAL))
    val texts = column().apply {
        addView(label(item.name, 17f, weight = 600))
        addView(label(item.detail, 13f, palette.muted).apply { setPadding(0, dp(2), 0, dp(12)) })
        addView(if (installed) button("Ya está en el inicio") { home() }.apply { background = pressable(shape(palette.background, 14), 14); setTextColor(palette.muted); textSize = 14f }
            else button("Añadir", true) { add(item) }.apply { contentDescription = "Añadir ${item.name}" }, LinearLayout.LayoutParams(MATCH, WRAP))
    }
    if (small && resources.configuration.fontScale < 1.3f) addView(row().apply {
        addView(picture, LinearLayout.LayoutParams(0, WRAP, 1f))
        addView(texts, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(20) })
    }) else {
        addView(picture, LinearLayout.LayoutParams(MATCH, WRAP))
        addView(texts, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(20) })
    }
}

private fun BrowserActivity.add(item: CatalogItem) {
    allow(item) { if (installWidget(item.id, item.entry())) { home(); toast("${item.name} está en tu inicio") } }
}

private fun BrowserActivity.allow(item: CatalogItem, run: () -> Unit) {
    // Without network access there is nothing to authorize.
    if (item.host.isEmpty()) return run()
    confirm("¿Permitir conexión?", item.consent.ifEmpty { "${item.name} consultará ${WidgetNetwork.name(item.host)} mientras veas el inicio." }, "Añadir", run)
}

private fun BrowserActivity.addMonitor() {
    prompt("Monitor de GitHub Actions", listOf("usuario/repositorio" to ""), "Instalar", "Consultará api.github.com cada minuto mientras veas el inicio.") { (repo) ->
        if (!GitHubApi.repository.matches(repo)) return@prompt "Usa el formato usuario/repositorio"
        if (installWidget("github:$repo", JSONObject().put("name", "GitHub Actions").put("repo", repo).put("interval", 60))) home()
        null
    }
}

/** Offers what blank.home can do with the open page: a shortcut, its channel, its news or a warning when it changes. */
internal fun BrowserActivity.followPage(tab: Tab, url: String) {
    fun show(page: JSONObject) {
        val host = Address.displayHost(url)
        val options = mutableListOf(BlankActivity.Option(R.drawable.ic_house, "Acceso directo", host) { addShortcut(tab.name, url) })
        val channel = page.optString("channel")
        if (channel.isNotEmpty()) options += BlankActivity.Option(R.drawable.ic_circle_play, "Vídeos nuevos del canal", channel.removePrefix("channel/")) { follow("youtube", "channels", channel) }
        val feed = page.optString("feed")
        if (feed.isNotEmpty() && channel.isEmpty()) options += BlankActivity.Option(R.drawable.ic_newspaper, "Noticias de este sitio", host) { follow("news", "sites", feed) }
        val price = page.optDouble("price", 0.0)
        if (url.startsWith("https://") && channel.isEmpty()) options += BlankActivity.Option(R.drawable.ic_eye, if (price > 0) "Seguir el precio" else "Seguir los cambios",
            if (price > 0) "Ahora ${java.text.NumberFormat.getInstance(java.util.Locale.forLanguageTag("es-CL")).format(price)} ${page.optString("currency")}".trim() else "Te avisa en el inicio si cambia el texto") { follow("watch", "pages", url.substringBefore('#')) }
        menu("Añadir a blank.home", options)
    }
    val view = tab.view ?: return show(JSONObject())
    view.evaluateJavascript(pageScript()) { answer ->
        if (!isFinishing && tab === current && tab.url == url) show(runCatching { JSONObject(answer) }.getOrElse { JSONObject() })
    }
}

/** Adds one line to a setting of a catalog widget, and the widget itself if it is not there yet. */
private fun BrowserActivity.follow(id: String, setting: String, line: String) {
    val item = catalogItem(id) ?: return
    val installed = widgetLibrary().optJSONObject(id)
    val run = {
        val entry = installed ?: item.entry()
        val settings = entry.optJSONObject("settings") ?: JSONObject()
        val lines = settings.optString(setting).lines().filter { it.isNotBlank() }
        if (line in lines) toast("Ya lo sigues en ${item.name}")
        else {
            entry.put("settings", settings.put(setting, (lines + line).joinToString("\n")))
            if (installWidget(id, entry)) {
                forgetResult(id)
                toast("Lo verás en ${item.name}, en tu inicio")
            }
        }
    }
    if (installed != null) run() else allow(item, run)
}
