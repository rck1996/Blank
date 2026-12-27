package com.blank.browser

import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.ScrollView
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONArray

internal const val MAX_WIDGETS = 8
internal const val MAX_SHORTCUTS = 12

internal fun BlankActivity.widgetLibrary(): JSONObject = try { JSONObject(prefs.getString("widgets_v2", "{}") ?: "{}") } catch (_: JSONException) { JSONObject() }
internal fun BlankActivity.saveWidgets(library: JSONObject) = prefs.edit().putString("widgets_v2", library.toString()).apply()

internal fun BlankActivity.widgetOrder(library: JSONObject): List<String> {
    val saved = runCatching { JSONArray(prefs.getString("widgets_order", "[]")) }.getOrElse { JSONArray() }
    return ((0 until saved.length()).map(saved::optString) + library.keys().asSequence().toList())
        .distinct().filter(library::has)
}

/** Installs or updates a widget. Returns false when the home screen is full. */
internal fun BlankActivity.installWidget(id: String, entry: JSONObject): Boolean {
    val library = widgetLibrary()
    if (library.length() >= MAX_WIDGETS && !library.has(id)) {
        toast("Máximo de $MAX_WIDGETS widgets")
        return false
    }
    saveWidgets(library.put(id, entry))
    return true
}

/** blank.home: shortcuts, protection summary and the user's widgets. */
internal fun BrowserActivity.home() {
    val page = column().apply { setPadding(dp(24), dp(56), dp(24), dp(32)) }
    page.addView(wordmark("", 56f))
    page.addView(label("Your browser. Your rules.", 15f, palette.muted).apply { setPadding(0, dp(8), 0, 0) })
    current?.takeIf { it.url != null }?.let { tab ->
        page.addView(listRow(R.drawable.ic_globe, tab.name, "Seguir navegando", trailing = icon(R.drawable.ic_chevron_right, palette.muted)) { showPage() }.apply {
            background = pressable(shape(palette.surface))
            setPadding(dp(16), dp(8), dp(12), dp(8))
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(28) })
    }
    page.addView(shortcutGrid(), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(32) })
    page.addView(listRow(
        R.drawable.ic_search,
        "blank.search",
        "Web, Wikipedia y enlaces guardados",
        trailing = icon(R.drawable.ic_chevron_right, palette.muted)
    ) {
        startActivity(android.content.Intent(this, BlankSearchActivity::class.java))
    }.apply {
        background = pressable(shape(palette.surface, 18), 18)
        setPadding(dp(16), dp(8), dp(12), dp(8))
    }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(16) })
    page.addView(row().apply {
        background = pressable(shape(palette.surface))
        setPadding(dp(16), dp(14), dp(16), dp(14))
        isFocusable = true
        isScreenReaderFocusable = true
        setOnClickListener { privacy() }
        addView(icon(if (shieldOn) R.drawable.ic_shield else R.drawable.ic_shield_off), LinearLayout.LayoutParams(dp(24), dp(24)).apply { rightMargin = dp(16) })
        val texts = column()
        texts.addView(label(if (shieldOn) "Protección activa" else "Protección desactivada", 15f))
        texts.addView(label("Anuncios y rastreadores bloqueados", 12f, palette.muted))
        addView(texts, LinearLayout.LayoutParams(0, WRAP, 1f))
        addView(label(java.text.NumberFormat.getIntegerInstance().format(blockedTotal.get()), 24f, weight = 600)
            .apply { gravity = Gravity.END }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(12) })
    }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(24) })

    val header = row()
    header.addView(label("Tus widgets", 13f, palette.muted, 500).apply { isAccessibilityHeading = true }, LinearLayout.LayoutParams(0, WRAP, 1f))
    header.addView(iconButton(R.drawable.ic_plus, "Añadir widget") { addWidget() }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { rightMargin = -dp(12) })
    page.addView(header, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(20) })

    val runtimes = mutableListOf<WidgetRuntime>()
    val library = widgetLibrary()
    val cards = mutableListOf<View>()
    widgetOrder(library).forEach { id -> library.optJSONObject(id)?.let { cards += widgetCard(id, it, runtimes) } }
    legacyWidget()?.let { cards += it }
    if (prefs.getBoolean("show_note", false)) cards += noteCard()
    if (cards.isEmpty()) cards += card {
        addView(label("Este espacio está en blanco", 17f, weight = 600))
        addView(label("Elige un widget del catálogo o escribe el tuyo en blank.studio.", 14f, palette.muted).apply { setPadding(0, dp(4), 0, dp(16)) })
        addView(button("Añadir widget", true) { addWidget() })
    }
    cards.forEach { page.addView(it, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(12) }) }

    setScreen(Screen.HOME, ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; addView(page) })
    leave = { runtimes.forEach { it.destroy() } }
}

private fun BrowserActivity.shortcutGrid(): View {
    val links = shortcuts.all()
    val cells = links.map { link ->
        val name = shortcutName(link)
        val symbol = label(name.firstOrNull()?.uppercase() ?: "·", 20f, weight = 600).apply { gravity = Gravity.CENTER }
        shortcutCell(symbol, name) { openUrl(link.url) }.apply {
            setOnLongClickListener { shortcutMenu(link); true }
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.addAction(AccessibilityNodeInfo.AccessibilityAction(
                        AccessibilityNodeInfo.ACTION_LONG_CLICK, "Opciones del acceso"
                    ))
                }
            }
        }
    }.toMutableList()
    if (links.size < MAX_SHORTCUTS) {
        cells += shortcutCell(icon(R.drawable.ic_plus, palette.muted), "Añadir acceso", "Añadir") { editShortcut(null) }
    }

    val labelWidth = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 64f, resources.displayMetrics).toInt()
    val minimumCell = maxOf(dp(72), labelWidth)
    return object : LinearLayout(this) {
        private var columns = 0

        init { orientation = VERTICAL }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            val next = (width / minimumCell).coerceIn(1, 4)
            if (next != columns) {
                cells.forEach { (it.parent as? ViewGroup)?.removeView(it) }
                removeAllViews()
                cells.chunked(next).forEach { group ->
                    val line = LinearLayout(context).apply { gravity = Gravity.TOP }
                    group.forEach { line.addView(it, LayoutParams(0, WRAP, 1f)) }
                    repeat(next - group.size) { line.addView(View(context), LayoutParams(0, 1, 1f)) }
                    addView(line, LayoutParams(MATCH, WRAP))
                }
                columns = next
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }
}

private fun shortcutName(link: Link) = link.title.ifBlank { Address.displayHost(link.url).ifBlank { link.url } }

private fun BrowserActivity.shortcutCell(symbol: View, name: String, visibleName: String = name, run: () -> Unit) = column().apply {
    gravity = Gravity.CENTER_HORIZONTAL
    background = pressable(null)
    setPadding(0, dp(8), 0, dp(8))
    contentDescription = name
    tooltipText = name
    isFocusable = true
    setOnClickListener { run() }
    addView(symbol.apply {
        background = shape(palette.surface)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }, LinearLayout.LayoutParams(dp(56), dp(56)))
    addView(label(visibleName, 12f, palette.muted).apply {
        gravity = Gravity.CENTER
        maxLines = 2
        ellipsize = android.text.TextUtils.TruncateAt.END
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        setPadding(dp(4), dp(8), dp(4), 0)
    }, LinearLayout.LayoutParams(MATCH, WRAP))
}

internal fun BrowserActivity.manageShortcuts() {
    val links = shortcuts.all()
    val options = links.map { link ->
        BlankActivity.Option(R.drawable.ic_globe, shortcutName(link), Address.displayHost(link.url)) { shortcutMenu(link) }
    }.toMutableList()
    if (links.size < MAX_SHORTCUTS) {
        options += BlankActivity.Option(R.drawable.ic_plus, "Añadir acceso") { editShortcut(null) }
    }
    menu("Gestionar accesos", options)
}

private fun BrowserActivity.shortcutMenu(link: Link) {
    val links = shortcuts.all()
    val position = links.indexOfFirst { it.url == link.url }
    if (position < 0) return
    fun move(to: Int) {
        shortcuts.save(links.toMutableList().apply { add(to, removeAt(position)) })
        home()
    }
    val options = mutableListOf(
        BlankActivity.Option(R.drawable.ic_plus, "Abrir en otra pestaña") { openInNewTab(link.url) },
        BlankActivity.Option(R.drawable.ic_settings, "Editar") { editShortcut(link) }
    )
    if (position > 0) options += BlankActivity.Option(R.drawable.ic_arrow_left, "Mover antes") { move(position - 1) }
    if (position < links.lastIndex) options += BlankActivity.Option(R.drawable.ic_arrow_right, "Mover después") { move(position + 1) }
    options += BlankActivity.Option(R.drawable.ic_trash_2, "Quitar", danger = true) { shortcuts.remove(link.url); home() }
    menu(shortcutName(link), options)
}

private fun BrowserActivity.editShortcut(link: Link?) {
    if (link == null && shortcuts.all().size >= MAX_SHORTCUTS) return toast("Máximo de $MAX_SHORTCUTS accesos")
    prompt(if (link == null) "Nuevo acceso" else "Editar acceso", listOf("Nombre" to link?.title.orEmpty(), "Dirección" to link?.url.orEmpty())) { (name, address) ->
        val url = Address.toUrl(address) ?: return@prompt "Escribe una dirección válida"
        if (url != link?.url && shortcuts.contains(url)) return@prompt "Ya hay un acceso con esta dirección"
        val item = Link(name.ifEmpty { Address.displayHost(url) }, url)
        if (link == null) shortcuts.append(item) else shortcuts.replace(link.url, item)
        home()
        null
    }
}

private fun BrowserActivity.addWidget() {
    val note = prefs.getBoolean("show_note", false)
    menu("Añadir widget", listOf(
        BlankActivity.Option(R.drawable.ic_puzzle, "Explorar el catálogo", "Reloj, progreso, contador y más") { catalog() },
        BlankActivity.Option(R.drawable.ic_code, "Crear en blank.studio", "Escribe el tuyo en JavaScript") { studio() },
        BlankActivity.Option(R.drawable.ic_sticky_note, if (note) "Quitar notas" else "Notas rápidas", if (note) "El texto se conserva" else "Un lugar para escribir") {
            prefs.edit().putBoolean("show_note", !note).apply()
            home()
        }
    ))
}

private fun BrowserActivity.widgetCard(id: String, entry: JSONObject, runtimes: MutableList<WidgetRuntime>): View {
    val name = entry.optString("name", id)
    val repo = entry.optString("repo")
    return card {
        setPadding(dp(16), dp(8), dp(16), dp(16))
        val header = row()
        header.addView(oneLine(label(name, 13f, palette.muted, 500)), LinearLayout.LayoutParams(0, WRAP, 1f))
        header.addView(iconButton(R.drawable.ic_ellipsis, "Opciones de $name", palette.muted) { widgetMenu(id, name) }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = -dp(10) })
        addView(header)
        if (entry.optBoolean("restoredPaused")) {
            addView(label("Widget restaurado, pendiente de activar", 14f, palette.muted))
            return@card
        }
        if (repo.isNotEmpty()) {
            if (entry.optBoolean("networkRevoked")) addView(label("Permiso de red revocado", 14f, palette.muted)) else attachGitHub(this, repo)
            return@card
        }
        val content = column()
        addView(content)
        renderWidget(content, entry.optString("value").ifEmpty { "…" }, ::openInNewTab) { _, _ -> }
        val source = catalogSource(id) ?: entry.optString("source")
        if (source.isNotEmpty() && source.length <= 32000) runtimes += runWidget(content, source, SavedStorage(prefs, id), entry.optString("host"), entry.optInt("interval"))
    }
}

/** Runs [source] and keeps [content] up to date every [interval] seconds, or only on events when it is 0. */
private fun BrowserActivity.runWidget(content: LinearLayout, source: String, storage: WidgetStorage, network: String, interval: Int): WidgetRuntime {
    lateinit var runtime: WidgetRuntime
    val tick = object : Runnable {
        override fun run() {
            if (!content.isAttachedToWindow) return
            if (content.windowVisibility == View.VISIBLE) runtime.render()
            if (interval > 0) content.postDelayed(this, interval.coerceIn(1, 3600) * 1000L)
        }
    }
    runtime = WidgetRuntime(this, source, storage, network, object : WidgetRuntime.Listener {
        override fun onReady(hasWidget: Boolean, name: String, interval: Int) { content.post(tick) }
        override fun onRender(value: Any) = renderWidget(content, value, ::openInNewTab) { event, data -> runtime.event(event, data) }
        override fun onError(message: String) { content.removeAllViews(); content.addView(label(message, 14f, palette.muted)) }
    })
    return runtime
}

internal fun BrowserActivity.widgetMenu(id: String, name: String) {
    val entry = widgetLibrary().optJSONObject(id) ?: return
    fun refresh() { if (screen == Screen.EXTENSIONS) extensions() else home() }
    fun change(edit: (JSONObject) -> Unit) {
        val library = widgetLibrary()
        library.optJSONObject(id)?.let(edit)
        saveWidgets(library)
        refresh()
    }
    val options = mutableListOf<BlankActivity.Option>()
    val order = widgetOrder(widgetLibrary())
    val position = order.indexOf(id)
    fun move(destination: Int) {
        val next = order.toMutableList().apply { add(destination, removeAt(position)) }
        prefs.edit().putString("widgets_order", JSONArray(next).toString()).apply()
        refresh()
    }
    if (position > 0) options += BlankActivity.Option(R.drawable.ic_chevron_up, "Mover arriba") { move(position - 1) }
    if (position >= 0 && position < order.lastIndex) options += BlankActivity.Option(R.drawable.ic_chevron_down, "Mover abajo") { move(position + 1) }
    if (entry.optBoolean("restoredPaused")) {
        options += BlankActivity.Option(R.drawable.ic_check, "Activar widget restaurado") {
            confirm("¿Activar este widget?", "Se ejecutará el código guardado en la copia.", "Activar") { change { it.remove("restoredPaused") } }
        }
    }
    val repo = entry.optString("repo")
    if (repo.isNotEmpty()) {
        options += githubOptions(repo)
        val revoked = entry.optBoolean("networkRevoked")
        options += BlankActivity.Option(R.drawable.ic_globe, if (revoked) "Permitir red" else "Revocar red", "api.github.com") { change { it.put("networkRevoked", !revoked) } }
    } else {
        options += BlankActivity.Option(R.drawable.ic_timer, "Cambiar intervalo", if (entry.optInt("interval") > 0) "Cada ${entry.optInt("interval")} s" else "Solo al interactuar") {
            prompt("Intervalo de actualización", listOf("Segundos" to entry.optInt("interval").toString()), message = "Con 0 solo se actualiza cuando lo tocas.") { (raw) ->
                val seconds = raw.toIntOrNull()?.takeIf { it in 0..3600 } ?: return@prompt "Escribe un número entre 0 y 3600"
                change { it.put("interval", seconds) }
                null
            }
        }
        options += BlankActivity.Option(R.drawable.ic_globe, "Permiso de red", entry.optString("host").ifEmpty { "Sin acceso" }) {
            val choices = WidgetNetwork.hosts.map { host ->
                BlankActivity.Option(R.drawable.ic_globe, host, selected = host == entry.optString("host")) {
                    confirm("¿Permitir conexión?", "Este widget podrá consultar las rutas públicas autorizadas de $host.", "Permitir") {
                        change { it.put("host", host) }
                    }
                }
            } + BlankActivity.Option(R.drawable.ic_shield_off, "Sin acceso de red") { change { it.remove("host") } }
            menu("Red de $name", choices)
        }
        options += BlankActivity.Option(R.drawable.ic_file_code, "Abrir copia en blank.studio") { openInStudio(name, catalogSource(id) ?: entry.optString("source")) }
        options += BlankActivity.Option(R.drawable.ic_rotate_cw, "Borrar datos guardados") {
            confirm("¿Borrar los datos?", "Se eliminará todo lo que $name ha guardado en este dispositivo.", "Borrar") { clearWidgetData(id); refresh() }
        }
    }
    options += BlankActivity.Option(R.drawable.ic_trash_2, "Quitar", danger = true) {
        confirm("¿Quitar $name?", "También se borrarán sus datos y credenciales.", "Quitar") {
            val library = widgetLibrary()
            library.remove(id)
            saveWidgets(library)
            clearWidgetData(id)
            if (repo.isNotEmpty()) prefs.edit().remove("github_secret:$repo").apply()
            refresh()
        }
    }
    menu(name, options)
}

private fun BrowserActivity.clearWidgetData(id: String) {
    val edit = prefs.edit()
    prefs.all.keys.filter { it.startsWith("ext:$id:") }.forEach { edit.remove(it) }
    edit.apply()
}

/** A single static value saved by the first Studio versions. */
private fun BrowserActivity.legacyWidget(): View? {
    val value = prefs.getString("studio_widget", null)?.takeIf { widgetLibrary().length() == 0 } ?: return null
    return card {
        addView(label(value, 20f, weight = 600))
        setOnLongClickListener { prefs.edit().remove("studio_widget").remove("studio_clock").apply(); home(); true }
    }
}

private fun BrowserActivity.noteCard() = field("Notas rápidas", prefs.getString("note", "") ?: "").apply {
    minLines = 3
    gravity = Gravity.TOP
    inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable) { prefs.edit().putString("note", s.toString()).apply() }
    })
}
