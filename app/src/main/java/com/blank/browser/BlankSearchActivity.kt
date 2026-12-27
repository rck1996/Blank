
package com.blank.browser

import android.content.ActivityNotFoundException
import android.content.Intent
import android.app.SearchManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors
import java.util.concurrent.Future

private enum class Mode(val title: String) {
    WEB("Web"), WIKI("Wikipedia"), SAVED("Guardados")
}

internal class BlankSearchActivity : SearchScreen() {
    private val server get() = prefs.getString("blank_search_endpoint", "").orEmpty()
    private val index by lazy { LocalIndex(applicationContext) }
    private val database = Executors.newSingleThreadExecutor()
    private val network = Executors.newFixedThreadPool(2)
    private var request: Future<*>? = null
    private var version = 0
    private var mode = Mode.WEB
    private var showingResults = false
    /** Opened from Android's share menu: saves the link and goes back to where the user was. */
    private var shared = false
    private lateinit var search: EditText
    private lateinit var tabs: LinearLayout
    private lateinit var provider: TextView
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var back: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mode = Mode.entries.firstOrNull { it.name == savedInstanceState?.getString("mode") } ?: Mode.WEB
        val page = column().apply {
            isFocusableInTouchMode = true
            setPadding(dp(22), dp(18), dp(22), dp(28))
        }
        val header = row()
        back = iconButton(R.drawable.ic_arrow_left, "Volver al inicio") { home(clear = true) }
        header.addView(back)
        header.addView(logo(), flex())
        header.addView(iconButton(R.drawable.ic_settings, "Ajustes de búsqueda") { settings() })
        page.addView(header, cell(top = 24))
        page.addView(label("Busca a tu manera.", 16f, muted), cell(top = 6))
        page.addView(searchBar(savedInstanceState?.getString("draft").orEmpty()), cell(top = 32))
        tabs = row()
        page.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            addView(tabs)
        }, cell(top = 10))
        provider = label("", 13f, muted).apply {
            setPadding(dp(2), dp(10), 0, dp(6))
        }
        page.addView(provider)
        content = column().apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        page.addView(content, cell(top = 24))
        scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(page)
        }
        val frame = FrameLayout(this).apply {
            setBackgroundColor(paper)
            addView(scroll, FrameLayout.LayoutParams(minOf(resources.displayMetrics.widthPixels, dp(660)), MATCH, Gravity.CENTER_HORIZONTAL))
            if (Build.VERSION.SDK_INT >= 30) {
                window.setDecorFitsSystemWindows(false)
                setOnApplyWindowInsetsListener { view, insets ->
                    val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                    view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                    insets
                }
            }
        }
        setContentView(frame)
        page.requestFocus()
        home()
        if (savedInstanceState == null && intent.action == Intent.ACTION_SEND) {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty().take(8192)
            val address = Regex("https?://\\S+", RegexOption.IGNORE_CASE).find(text)?.value.orEmpty()
            if (address.isEmpty()) search.setText(text.trim().take(300))
            else {
                shared = true
                addLink(address, intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty().take(300))
            }
        }
    }

    private fun submit() {
        val query = search.text.toString().trim()
        if (query.isEmpty()) { search.error = "Escribe algo para buscar"; return }
        hideKeyboard()
        reset(true)
        selectMode()
        content.addView(label("Buscando…", 15f, muted))
        val current = version
        when (mode) {
            Mode.SAVED -> local({ index.list(query) }) { renderPage(current, it) }
            Mode.WIKI -> fetch(current) { SearchApi.wikipedia(query) }
            Mode.WEB -> if (server.isBlank()) {
                startActivity(Intent(this, BrowserActivity::class.java).apply {
                    action = Intent.ACTION_WEB_SEARCH
                    putExtra(SearchManager.QUERY, query)
                })
                finish()
            } else fetch(current) { SearchApi.search(server, query) }
        }
    }

    private fun fetch(current: Int, query: () -> List<Hit>) {
        request = network.submit {
            try {
                val hits = query()
                runOnUiThread { renderPage(current, hits) }
            } catch (error: Exception) {
                runOnUiThread {
                    if (current != version) return@runOnUiThread
                    content.removeAllViews()
                    content.addView(label(error.message ?: "No se pudo completar la búsqueda.", 15f, muted))
                    content.addView(button("Reintentar") { submit() }, cell(WRAP, top = 14))
                }
            }
        }
    }

    private fun <T> local(query: () -> T, done: (T) -> Unit) {
        database.execute {
            val value = try { query() } catch (error: Exception) {
                runOnUiThread { if (showingResults) toast(error.message ?: "No se pudo leer el índice.") }
                return@execute
            }
            runOnUiThread { done(value) }
        }
    }

    private fun renderPage(current: Int, hits: List<Hit>) {
        if (current != version) return
        content.removeAllViews()
        content.addView(label(hits.size.toString() + " resultado" + if (hits.size == 1) "" else "s", 20f, bold = true))
        if (hits.isEmpty()) {
            val message = when (mode) {
                Mode.SAVED -> "No hay coincidencias guardadas."
                Mode.WIKI -> "No encontramos artículos con ese término."
                Mode.WEB -> "No encontramos resultados."
            }
            content.addView(label(message, 15f, muted), cell(top = 10))
        } else renderHits(hits, saved = mode == Mode.SAVED)
        content.addView(label("Las búsquedas web se envían al servicio seleccionado.", 12f, muted), cell(top = 18))
    }

    private fun renderHits(hits: List<Hit>, saved: Boolean) {
        for (hit in hits) {
            val card = column().apply {
                background = shape(surface, 18)
                setPadding(dp(16), dp(14), dp(12), dp(14))
            }
            val top = row()
            val texts = column()
            texts.addView(TextView(this).apply {
                text = hit.title
                textSize = 17f
                setTextColor(ink)
                typeface = resources.getFont(R.font.figtree_semibold)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                isFocusable = true
                setOnClickListener { openHit(hit.url) }
            })
            val host = Uri.parse(hit.url).host.orEmpty().removePrefix("www.")
            val attribution = hit.source.ifBlank { host } + if (host.isBlank()) "" else " · " + host
            texts.addView(label(attribution, 12f, muted), cell(top = 3))
            top.addView(texts, flex())
            top.addView(iconButton(
                if (saved) R.drawable.ic_trash_2 else R.drawable.ic_bookmark,
                if (saved) "Quitar de guardados" else "Guardar enlace"
            ) {
                database.execute {
                    if (saved) index.remove(hit.url) else index.save(hit)
                    runOnUiThread {
                        toast(if (saved) "Enlace quitado" else "Enlace guardado")
                        if (showingResults) submit() else home()
                    }
                }
            })
            card.addView(top)
            if (hit.snippet.isNotBlank()) card.addView(
                label(hit.snippet, 14f, muted).apply { maxLines = 4; ellipsize = TextUtils.TruncateAt.END },
                cell(top = 9)
            )
            card.action(0, 18) { openHit(hit.url) }
            content.addView(card, cell(top = 10))
        }
    }

    private fun openHit(address: String) {
        runCatching {
            startActivity(Intent(this, BrowserActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = Uri.parse(address)
            })
        }
            .onFailure { toast("No hay una app disponible para abrir este enlace.") }
    }

    private fun addLink(address: String = "", title: String = "") {
        sheet("Guardar enlace") { dialog ->
            dialog.setOnDismissListener { if (shared) finish() }
            addView(label("El enlace queda guardado solo en este teléfono.", 14f, muted))
            val url = field("https://ejemplo.com", 4096, address).apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            }
            addView(url, cell(top = 12))
            val name = field("Nombre (opcional)", 300, title).apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            }
            addView(name, cell(top = 8))
            buttons(dialog, "Guardar") {
                val valid = localIndexUrl(url.text.toString().trim())
                if (valid == null) {
                    url.error = "Introduce un enlace HTTP o HTTPS válido"
                    return@buttons
                }
                val display = name.text.toString().trim().ifBlank {
                    Uri.parse(valid).host?.removePrefix("www.").orEmpty()
                }
                database.execute {
                    index.save(Hit(display, valid, source = "Guardado"))
                    runOnUiThread {
                        toast("Enlace guardado")
                        dialog.dismiss()
                        if (shared) return@runOnUiThread
                        mode = Mode.SAVED
                        search.setText("")
                        home()
                    }
                }
            }
        }
    }

    private fun settings() {
        sheet("Ajustes de búsqueda") { dialog ->
            addView(label("Instancia blank.search", 15f, bold = true))
            addView(label(
                if (server.isBlank()) "Aún no configurada. Usa una dirección HTTPS accesible desde el teléfono."
                else "Conectada a " + Uri.parse(server).host + ". La instancia recibe las consultas.",
                14f, muted
            ), cell(top = 5))
            val endpoint = field("https://tu-servidor", 2048, server).apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            }
            addView(endpoint, cell(top = 12))
            addView(label(
                "Solo HTTPS. Tu instancia también envía las consultas a sus motores de búsqueda configurados.",
                13f, muted
            ), cell(top = 8))
            buttons(dialog, "Guardar") {
                val raw = endpoint.text.toString().trim()
                if (raw.isBlank()) {
                    prefs.edit().remove("blank_search_endpoint").apply()
                    dialog.dismiss()
                    if (prefs.getString("engine", null) == Address.BLANK_SEARCH_ID) {
                        prefs.edit().putString("engine", SearchEngine.DUCKDUCKGO.id).apply()
                    }
                    selectMode()
                    toast("Buscador blank.search desconectado")
                    return@buttons
                }
                val value = try { SearchApi.endpoint(raw) } catch (error: IllegalArgumentException) {
                    endpoint.error = error.message ?: "Usa una dirección HTTPS válida"
                    return@buttons
                }
                prefs.edit().putString("blank_search_endpoint", value).putString("engine", Address.BLANK_SEARCH_ID).apply()
                dialog.dismiss()
                selectMode()
                toast("Servidor de búsqueda guardado")
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("mode", mode.name)
        outState.putString("draft", search.text.toString())
        super.onSaveInstanceState(outState)
    }

    @Deprecated("Use the back dispatcher")
    override fun onBackPressed() {
        if (showingResults) home(clear = true) else super.onBackPressed()
    }

    override fun onDestroy() {
        request?.cancel(true)
        database.shutdownNow()
        network.shutdownNow()
        index.close()
        super.onDestroy()
    }

    private fun searchBar(draft: String) = row().apply {
        background = shape(surface, 20)
        setPadding(dp(14), dp(6), dp(6), dp(6))
        addView(icon(R.drawable.ic_search, muted), cell(dp(26), dp(26)))
        val clear = iconButton(R.drawable.ic_x, "Borrar búsqueda") { home(clear = true) }
        clear.visibility = if (draft.isEmpty()) View.GONE else View.VISIBLE
        search = field("Buscar en la web", 300, draft).apply {
            background = null
            setPadding(dp(10), dp(10), 0, dp(10))
            minHeight = dp(48)
            imeOptions = imeOptions or EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, action, key ->
                if (action == EditorInfo.IME_ACTION_SEARCH ||
                    (key?.keyCode == KeyEvent.KEYCODE_ENTER && key.action == KeyEvent.ACTION_DOWN)) {
                    submit()
                    true
                } else false
            }
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) {
                    clear.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                    if (showingResults) home()
                }
            })
        }
        addView(search, flex())
        addView(clear)
        addView(icon(R.drawable.ic_arrow_right, paper).apply {
            contentDescription = "Buscar"
            action(ink, 16) { submit() }
        }, cell(dp(48), dp(48)))
    }

    private fun selectMode() {
        tabs.removeAllViews()
        for (item in Mode.entries) {
            val selected = item == mode
            val tab = column().apply {
                addView(label(item.title, 15f, if (selected) ink else muted, selected).apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(10), 0, dp(10), 0)
                    minHeight = dp(46)
                })
                addView(View(this@BlankSearchActivity).apply {
                    background = shape(if (selected) accent else surface, 2)
                }, cell(height = dp(2)))
                isSelected = selected
                action { if (item != mode) { mode = item; home() } }
            }
            tabs.addView(tab, LinearLayout.LayoutParams(WRAP, WRAP, 1f))
        }
        val hint = when (mode) {
            Mode.WEB -> "Buscar en la web"
            Mode.WIKI -> "Buscar en Wikipedia"
            Mode.SAVED -> "Buscar en guardados"
        }
        search.hint = hint
        search.contentDescription = hint
        provider.text = when (mode) {
            Mode.WEB -> if (server.isEmpty()) SearchEngine.of(prefs.getString("engine", null)).label + " · Se abre en blank." else "blank.search · " + Uri.parse(server).host
            Mode.WIKI -> "Wikipedia en español · Resultados en la app"
            Mode.SAVED -> "Solo en este teléfono · Sin conexión"
        }
    }

    private fun reset(results: Boolean) {
        request?.cancel(true)
        version++
        showingResults = results
        back.visibility = if (results) View.VISIBLE else View.GONE
        content.removeAllViews()
    }

    private fun home(clear: Boolean = false) {
        reset(false)
        if (clear) {
            search.setText("")
            hideKeyboard()
        }
        selectMode()
        val all = mode == Mode.SAVED
        val current = version
        local({ index.list() }) { hits ->
            if (current != version) return@local
            val header = row()
            header.addView(label("Guardados", 20f, bold = true), flex())
            header.addView(iconButton(R.drawable.ic_plus, "Añadir enlace") { addLink() })
            content.addView(header)
            if (hits.isEmpty()) {
                val panel = column().apply {
                    background = shape(surface, 20)
                    setPadding(dp(20), dp(20), dp(20), dp(20))
                    addView(icon(R.drawable.ic_bookmark), cell(dp(26), dp(26)))
                    addView(label("Tus enlaces, a mano", 18f, bold = true), cell(top = 16))
                    addView(label("Guarda una página desde aquí o compártela desde tu navegador.", 15f, muted), cell(top = 6))
                    addView(button("Guardar enlace", true) { addLink() }, cell(WRAP, top = 18))
                }
                content.addView(panel, cell(top = 8))
            } else {
                renderHits(if (all) hits else hits.take(3), saved = true)
                if (!all && hits.size > 3) {
                    content.addView(button("Ver todos (" + hits.size + ")") { mode = Mode.SAVED; home(clear = true) }, cell(top = 10))
                }
            }
        }
    }

}
