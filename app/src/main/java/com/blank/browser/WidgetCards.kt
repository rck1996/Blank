package com.blank.browser

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import java.text.DateFormat
import java.util.Date
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal const val MAX_WIDGETS = 12
internal const val MAX_SETTING = 4000
internal val WIDGET_SIZES = linkedMapOf("small" to "Pequeño", "medium" to "Mediano", "large" to "Grande")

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
    // Without this, the place of a new widget would depend on how the library is stored.
    val order = widgetOrder(library)
    saveWidgets(library.put(id, entry))
    if (id !in order) prefs.edit().putString("widgets_order", JSONArray(order + id).toString()).apply()
    return true
}

internal fun BlankActivity.widgetSize(id: String, entry: JSONObject) =
    entry.optString("size").takeIf(WIDGET_SIZES::containsKey) ?: catalogItem(id)?.size ?: "medium"

/** Results that must not reach the disk, kept only while the app is open. */
internal val privateResults = HashMap<String, JSONObject>()

/** What each running widget said it can be asked to configure. */
internal val widgetSettings = HashMap<String, JSONArray>()

internal class HomeWidgets(val view: View, private val running: List<RunningWidget>, private val pages: PageReader) {
    fun stop() {
        running.forEach { it.stop() }
        pages.destroy()
    }
}

/** The user's widgets, or null when there are none. */
internal fun BrowserActivity.widgetGrid(scroll: ScrollView): HomeWidgets? {
    adoptNote()
    val library = widgetLibrary()
    val ids = widgetOrder(library)
    val legacy = legacyWidget()
    if (ids.isEmpty() && legacy == null) return null
    val running = mutableListOf<RunningWidget>()
    val pages = PageReader(this)
    val minimum = (dp(120) * resources.configuration.fontScale).toInt()
    val grid = WidgetGrid(this, dp(12), minimum, scroll) { cards ->
        prefs.edit().putString("widgets_order", JSONArray(cards.mapNotNull { it.tag as? String }).toString()).apply()
    }
    ids.forEach { id ->
        val entry = library.optJSONObject(id) ?: return@forEach
        grid.add(widgetCard(id, entry, running, pages), widgetSize(id, entry) == "small")
    }
    legacy?.let { grid.add(it, false) }
    grid.held = { card ->
        val id = card.tag as? String
        if (id != null) widgetMenu(id, library.optJSONObject(id)?.optString("name", id) ?: id)
        else confirm("¿Quitar este widget?", "Es un valor guardado por una versión anterior.", "Quitar") { prefs.edit().remove("studio_widget").remove("studio_clock").apply(); home() }
    }
    // Coming back to the app should not show what was true hours ago.
    grid.shown = { running.forEach { it.refreshIfOld() } }
    return HomeWidgets(grid, running, pages)
}

/** Notes were a separate field before they became a widget. The text stays where it was. */
private fun BrowserActivity.adoptNote() {
    if (!prefs.getBoolean("show_note", false)) return
    val item = catalogItem("notes") ?: return
    if (widgetLibrary().has("notes") || installWidget("notes", item.entry())) prefs.edit().putBoolean("show_note", false).apply()
}

private fun BrowserActivity.widgetCard(id: String, entry: JSONObject, running: MutableList<RunningWidget>, pages: PageReader): View {
    val name = entry.optString("name", id)
    val repo = entry.optString("repo")
    return card {
        tag = id
        background = pressable(shape(palette.surface, 20), 20)
        setPadding(dp(16), dp(6), dp(16), dp(16))
        minimumHeight = dp(168)
        val header = row()
        header.addView(oneLine(label(name, 13f, palette.muted, 500)).apply { isAccessibilityHeading = true }, LinearLayout.LayoutParams(0, WRAP, 1f))
        header.addView(iconButton(R.drawable.ic_ellipsis, "Opciones de $name", palette.muted) { widgetMenu(id, name) }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = -dp(12) })
        addView(header)
        when {
            entry.optBoolean("restoredPaused") -> {
                addView(label("Viene de una copia y espera tu permiso para ejecutarse.", 14f, palette.muted))
                addView(button("Activar", true) { activate(id) }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })
            }
            repo.isNotEmpty() -> if (entry.optBoolean("networkRevoked")) addView(label("Sin permiso de red. Actívalo en las opciones.", 14f, palette.muted)) else attachGitHub(this, repo)
            else -> {
                val source = catalogSource(this@widgetCard, id) ?: entry.optString("source")
                if (source.isNotEmpty() && source.length <= 32000) running += RunningWidget(this@widgetCard, id, entry, source, this, pages)
                else addView(label("Este widget no tiene código. Quítalo o vuelve a instalarlo.", 14f, palette.muted))
            }
        }
    }
}

/** Keeps one card alive: its script, its states and its last result. */
internal class RunningWidget(private val activity: BrowserActivity, private val id: String, private val entry: JSONObject, private val source: String, private val card: LinearLayout, private val pages: PageReader) : WidgetRuntime.Listener {
    private val interval = entry.optInt("interval").coerceIn(0, 3600)
    // Mail is only for the widget that comes with the app, never for a script that somebody wrote.
    private val host = entry.optString("host").takeIf { it != WidgetNetwork.MAIL || activity.catalogItem(id)?.host == it }.orEmpty()
    private val isPrivate = host == WidgetNetwork.MAIL
    private val online = host.isNotEmpty()
    private val surface = WidgetSurface(activity, object : WidgetSurface.Actions {
        override fun open(url: String) = activity.openInNewTab(url)
        override fun event(id: String, value: Any) { runtime?.event(id, value) }
        override fun configure() = activity.configureWidget(this@RunningWidget.id)
    })
    private val content = FrameLayout(activity)
    private val footer = activity.label("", 12f, activity.palette.muted)
    private var runtime: WidgetRuntime? = null
    private var ready = false
    private var last: Any? = null
    private var lastAt = 0L
    private var failed = false
    private val waiting = Runnable { surface.placeholder() }
    private val tick = object : Runnable {
        override fun run() {
            if (card.isAttachedToWindow && card.windowVisibility == View.VISIBLE) runtime?.render()
            if (interval > 0) card.postDelayed(this, interval * 1000L)
        }
    }

    init {
        // Whatever the height of its neighbour, the content sits in the middle and the footer at the end.
        content.addView(surface.view, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER_VERTICAL))
        card.addView(content, LinearLayout.LayoutParams(MATCH, WRAP, 1f))
        footer.visibility = View.GONE
        footer.minHeight = activity.dp(32)
        footer.gravity = Gravity.BOTTOM
        footer.setOnClickListener { retry() }
        card.addView(footer, LinearLayout.LayoutParams(MATCH, WRAP))
        // A clock or timer from earlier would only show a wrong time for a moment.
        if (online || interval == 0) restore()
        card.postDelayed(waiting, 400)
        start()
    }

    private fun start() {
        ready = false
        runtime = WidgetRuntime(activity, source, SavedStorage(activity.prefs, id), host, this, activity.widgetSize(id, entry), entry.optJSONObject("settings") ?: JSONObject(), pages)
    }

    private fun restore() {
        val saved = if (isPrivate) privateResults[id] ?: return else try { JSONObject(activity.prefs.getString("widget_last:$id", null) ?: return) } catch (_: JSONException) { return }
        val value = saved.opt("value") ?: return
        last = value
        lastAt = saved.optLong("at")
        surface.show(value)
        updated()
    }

    override fun onReady(hasWidget: Boolean, name: String, interval: Int, settings: JSONArray) {
        ready = true
        widgetSettings[id] = settings
        card.removeCallbacks(tick)
        // Coming home often should not ask the same service again each time.
        val age = System.currentTimeMillis() - lastAt
        val wait = if (online && last != null && !failed && age in 0 until next() * 1000L) next() * 1000L - age else 0
        card.postDelayed(tick, wait)
    }

    override fun onRender(value: Any) {
        card.removeCallbacks(waiting)
        failed = false
        last = value
        lastAt = System.currentTimeMillis()
        surface.show(value)
        updated()
        if (next() < interval) {
            card.removeCallbacks(tick)
            card.postDelayed(tick, next() * 1000L)
        }
    }

    override fun onError(message: String) {
        card.removeCallbacks(waiting)
        failed = true
        val text = message.removePrefix("Error: ").ifBlank { "No se pudo actualizar" }
        if (surface.isEmpty) surface.clear()
        footer.text = "$text\nToca para reintentar"
        footer.setTextColor(activity.palette.ink)
        footer.visibility = View.VISIBLE
    }

    /** Seconds until the next draw. An answer with a part missing asks to try again sooner. */
    private fun next(): Int {
        val retry = (last as? JSONObject)?.optInt("retry") ?: 0
        return if (retry > 0 && interval > 0) minOf(maxOf(retry, 30), interval) else interval
    }

    private fun updated() {
        footer.setTextColor(activity.palette.muted)
        footer.visibility = if (online) View.VISIBLE else View.GONE
        if (online) footer.text = "Actualizado " + (if (System.currentTimeMillis() - lastAt < 12 * 3600_000L) DateFormat.getTimeInstance(DateFormat.SHORT) else DateFormat.getDateInstance(DateFormat.SHORT)).format(Date(lastAt))
        footer.contentDescription = if (online) "${footer.text}. Toca para actualizar" else null
    }

    private fun retry() {
        footer.text = "Actualizando…"
        // After a failure the script itself may have stopped, so it starts from the beginning.
        if (failed || !ready) { runtime?.destroy(); start() } else runtime?.render()
    }

    fun refreshIfOld() { if (ready && System.currentTimeMillis() - lastAt > maxOf(next(), 60) * 1000L) runtime?.render() }

    fun stop() {
        card.removeCallbacks(tick)
        card.removeCallbacks(waiting)
        // A note typed in the last moment is still on its way to the script.
        card.findFocus()?.clearFocus()
        runtime?.let { active -> card.handler?.postDelayed({ active.destroy() }, 300) ?: active.destroy() }
        runtime = null
        val value = last ?: return
        // A cleared or removed widget must not come back from here.
        if (activity.widgetLibrary().has(id)) {
            val result = JSONObject().put("at", lastAt).put("value", value)
            if (isPrivate) { privateResults[id] = result; return }
            val text = result.toString()
            if (text.length <= 40_000) activity.prefs.edit().putString("widget_last:$id", text).apply()
        }
    }
}

private fun BrowserActivity.refreshWidgets() { if (screen == Screen.EXTENSIONS) extensions() else home() }

internal fun BlankActivity.forgetResult(id: String) {
    privateResults.remove(id)
    prefs.edit().remove("widget_last:$id").apply()
}

/** Stops the scripts, which save their last result on the way out. */
private fun BrowserActivity.forgetRunning() {
    leave?.invoke()
    leave = null
}

private fun BrowserActivity.changeWidget(id: String, edit: (JSONObject) -> Unit) {
    val library = widgetLibrary()
    library.optJSONObject(id)?.let(edit)
    saveWidgets(library)
    refreshWidgets()
}

private fun BrowserActivity.activate(id: String) =
    confirm("¿Activar este widget?", "Se ejecutará el código guardado en la copia.", "Activar") { changeWidget(id) { it.remove("restoredPaused") } }

/** Asks for the values that the widget declared in `settings`. */
internal fun BrowserActivity.configureWidget(id: String) {
    val entry = widgetLibrary().optJSONObject(id) ?: return
    val fields = widgetSettings[id]?.let { list -> (0 until minOf(list.length(), 12)).mapNotNull(list::optJSONObject) }.orEmpty()
    if (fields.isEmpty()) return toast("Este widget no tiene ajustes")
    val saved = entry.optJSONObject("settings") ?: JSONObject()
    sheet(entry.optString("name", id)) { panel, dialog ->
        val read = LinkedHashMap<String, () -> String>()
        fields.forEach { field ->
            val key = field.optString("id").take(60)
            val value = if (saved.has(key)) saved.optString(key) else field.optString("value")
            panel.addView(label(field.optString("label", key).take(80), 13f, palette.muted, 500).apply { setPadding(dp(8), dp(4), dp(8), dp(6)) })
            if (field.optString("type") == "choice") {
                val options = field.optJSONArray("options") ?: JSONArray()
                var chosen = value
                val list = column()
                fun draw() {
                    list.removeAllViews()
                    for (index in 0 until minOf(options.length(), 30)) options.optString(index).take(60).let { option ->
                        list.addView(listRow(null, option, trailing = if (option == chosen) dot() else null) { chosen = option; draw() }.apply { isSelected = option == chosen })
                    }
                }
                draw()
                panel.addView(list)
                read[key] = { chosen }
            } else {
                val lines = field.optString("type") == "lines"
                val input = field(field.optString("placeholder").take(80), value).apply {
                    if (lines) {
                        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_VARIATION_URI
                        minLines = 2
                        maxLines = 6
                        gravity = Gravity.TOP
                        setPadding(dp(16), dp(13), dp(16), dp(13))
                        setHorizontallyScrolling(false)
                    } else isSingleLine = true
                    if (field.optString("type") == "number") inputType = android.text.InputType.TYPE_CLASS_NUMBER
                    if (field.optString("type") == "date") {
                        hint = "Elige un día"
                        isFocusable = false
                        setOnClickListener { pickDate(text.toString()) { setText(it) } }
                    }
                }
                panel.addView(input, LinearLayout.LayoutParams(MATCH, if (lines) WRAP else dp(48)).apply { bottomMargin = dp(12) })
                val suggestions = field.optJSONArray("suggestions")
                if (suggestions != null) panel.addView(android.widget.HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(row().apply {
                        for (index in 0 until minOf(suggestions.length(), 10)) suggestions.optJSONObject(index)?.let { item ->
                            addView(button("+ " + item.optString("text").take(30)) {
                                val text = input.text.toString().trim()
                                if (item.optString("value") !in text.lines()) input.setText(listOf(text, item.optString("value")).filter { it.isNotEmpty() }.joinToString("\n"))
                            }.apply { textSize = 14f }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(8) })
                        }
                    })
                }, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(12) })
                read[key] = { input.text.toString().trim().take(MAX_SETTING) }
            }
        }
        panel.addView(button("Guardar", true) {
            dialog.dismiss()
            val next = JSONObject()
            read.forEach { (key, value) -> next.put(key, value()) }
            // The last result belongs to the earlier settings.
            forgetRunning()
            forgetResult(id)
            changeWidget(id) { it.put("settings", next) }
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
    }
}

private fun BrowserActivity.pickDate(current: String, done: (String) -> Unit) {
    val start = try { java.time.LocalDate.parse(current) } catch (_: java.time.DateTimeException) { java.time.LocalDate.now() }
    android.app.DatePickerDialog(this, { _, year, month, day -> done("%04d-%02d-%02d".format(java.util.Locale.ROOT, year, month + 1, day)) }, start.year, start.monthValue - 1, start.dayOfMonth).show()
}

internal fun BrowserActivity.widgetMenu(id: String, name: String) {
    val entry = widgetLibrary().optJSONObject(id) ?: return
    val options = mutableListOf<BlankActivity.Option>()
    val paused = entry.optBoolean("restoredPaused")
    val repo = entry.optString("repo")
    if (paused) options += BlankActivity.Option(R.drawable.ic_check, "Activar") { activate(id) }
    if ((widgetSettings[id]?.length() ?: 0) > 0) options += BlankActivity.Option(R.drawable.ic_sliders_horizontal, "Configurar") { configureWidget(id) }
    if (repo.isEmpty()) {
        val size = widgetSize(id, entry)
        options += BlankActivity.Option(R.drawable.ic_a_large_small, "Tamaño", WIDGET_SIZES[size]) {
            menu("Tamaño de $name", WIDGET_SIZES.map { (key, title) ->
                BlankActivity.Option(null, title, selected = key == size) { forgetRunning(); forgetResult(id); changeWidget(id) { it.put("size", key) } }
            })
        }
    }
    val order = widgetOrder(widgetLibrary())
    val position = order.indexOf(id)
    fun move(destination: Int) {
        val next = order.toMutableList().apply { add(destination, removeAt(position)) }
        prefs.edit().putString("widgets_order", JSONArray(next).toString()).apply()
        refreshWidgets()
    }
    if (position > 0) options += BlankActivity.Option(R.drawable.ic_chevron_up, "Mover antes", "También puedes mantenerlo pulsado y arrastrar") { move(position - 1) }
    if (position >= 0 && position < order.lastIndex) options += BlankActivity.Option(R.drawable.ic_chevron_down, "Mover después") { move(position + 1) }
    if (repo.isNotEmpty()) {
        options += githubOptions(repo)
        val revoked = entry.optBoolean("networkRevoked")
        options += BlankActivity.Option(R.drawable.ic_globe, if (revoked) "Permitir red" else "Revocar red", "api.github.com") { changeWidget(id) { it.put("networkRevoked", !revoked) } }
    } else {
        if (catalogItem(id) == null) {
            options += BlankActivity.Option(R.drawable.ic_timer, "Cambiar intervalo", if (entry.optInt("interval") > 0) "Cada ${entry.optInt("interval")} s" else "Solo al interactuar") {
                prompt("Intervalo de actualización", listOf("Segundos" to entry.optInt("interval").toString()), message = "Con 0 solo se actualiza cuando lo tocas.") { (raw) ->
                    val seconds = raw.toIntOrNull()?.takeIf { it in 0..3600 } ?: return@prompt "Escribe un número entre 0 y 3600"
                    changeWidget(id) { it.put("interval", seconds) }
                    null
                }
            }
        }
        if (catalogItem(id)?.host != "") options += BlankActivity.Option(R.drawable.ic_globe, "Permiso de red", entry.optString("host").let { if (it.isEmpty()) "Sin acceso" else WidgetNetwork.name(it) }) {
            val hosts = catalogItem(id)?.let { listOf(it.host) } ?: WidgetNetwork.hosts.toList()
            menu("Red de $name", hosts.map { host ->
                BlankActivity.Option(R.drawable.ic_globe, WidgetNetwork.name(host), selected = host == entry.optString("host")) {
                    confirm("¿Permitir conexión?", if (host == WidgetNetwork.CHOSEN) "Este widget podrá abrir ${WidgetNetwork.name(host)}." else "Este widget podrá consultar datos públicos de $host.", "Permitir") { changeWidget(id) { it.put("host", host) } }
                }
            } + BlankActivity.Option(R.drawable.ic_shield_off, "Sin acceso de red") { changeWidget(id) { it.remove("host") } })
        }
        options += BlankActivity.Option(R.drawable.ic_file_code, "Abrir copia en blank.studio") { openInStudio(name, catalogSource(this, id) ?: entry.optString("source")) }
        options += BlankActivity.Option(R.drawable.ic_rotate_cw, "Borrar datos guardados") {
            confirm("¿Borrar los datos?", "Se eliminará todo lo que $name ha guardado en este dispositivo.", "Borrar") { clearWidgetData(id); refreshWidgets() }
        }
    }
    options += BlankActivity.Option(R.drawable.ic_trash_2, "Quitar", danger = true) {
        confirm("¿Quitar $name?", if (id == "notes") "El texto se conserva por si lo vuelves a añadir." else "También se borrarán sus datos y credenciales.", "Quitar") {
            val library = widgetLibrary()
            library.remove(id)
            saveWidgets(library)
            clearWidgetData(id, removing = true)
            if (repo.isNotEmpty()) prefs.edit().remove("github_secret:$repo").apply()
            refreshWidgets()
        }
    }
    menu(name, options)
}

private fun BrowserActivity.clearWidgetData(id: String, removing: Boolean = false) {
    // Stops the scripts first, because they could save again what is being cleared.
    forgetRunning()
    val edit = prefs.edit()
    prefs.all.keys.filter { it.startsWith("ext:$id:") }.forEach { edit.remove(it) }
    edit.remove("widget_last:$id")
    privateResults.remove(id)
    if (id == "notes" && !removing) edit.remove("note")
    edit.apply()
}

/** A single static value saved by the first Studio versions. */
private fun BrowserActivity.legacyWidget(): View? {
    val value = prefs.getString("studio_widget", null)?.takeIf { widgetLibrary().length() == 0 } ?: return null
    return card { addView(label(value, 20f, weight = 600)) }
}
