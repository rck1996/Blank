package com.blank.browser

import android.app.role.RoleManager
import android.content.Intent
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlin.math.abs
import org.json.JSONException
import org.json.JSONObject

// Tabs

internal fun BrowserActivity.showTabs() {
    val page = column().apply { setPadding(dp(16), dp(16), dp(16), dp(8)) }
    val header = row().apply { setPadding(dp(8), 0, dp(8), dp(16)) }
    header.addView(label("Pestañas", 28f, weight = 600).apply { isAccessibilityHeading = true }, LinearLayout.LayoutParams(0, WRAP, 1f))
    header.addView(label(if (tabs.size == 1) "1 abierta" else "${tabs.size} abiertas", 13f, palette.muted))
    page.addView(header)
    val grid = column()
    // Capture before the page is detached, so the current tab shows what was on screen.
    if (screen == Screen.PAGE) current?.capture()
    val columns = if (resources.configuration.screenWidthDp >= 600) 4 else 2
    tabs.toList().chunked(columns).forEach { group ->
        val line = LinearLayout(this)
        group.forEach { line.addView(tabTile(it), LinearLayout.LayoutParams(0, WRAP, 1f).apply { setMargins(dp(4), 0, dp(4), dp(8)) }) }
        repeat(columns - group.size) { line.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { setMargins(dp(4), 0, dp(4), 0) }) }
        grid.addView(line)
    }
    if (tabs.isEmpty()) grid.addView(label("No hay pestañas abiertas.", 15f, palette.muted).apply { setPadding(dp(8), dp(8), dp(8), 0) })
    page.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(grid) }, LinearLayout.LayoutParams(MATCH, 0, 1f))

    if (canReopenTab) {
        page.addView(button("Reabrir última pestaña") { reopenTab() },
            LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(4), dp(8), dp(4), 0) })
    }

    val controls = FrameLayout(this)
    if (tabs.isNotEmpty()) {
        controls.addView(iconButton(R.drawable.ic_trash_2, "Cerrar todas") {
            confirm("¿Cerrar todas las pestañas?", "Se cerrarán ${tabs.size}. Seguirán en tu historial.", "Cerrar") {
                forgetClosedTab()
                tabs.toList().forEach { closeTab(it) }
                home()
            }
        }, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.START))
    }
    controls.addView(iconButton(R.drawable.ic_plus, "Nueva pestaña", palette.background) { newTab() }.apply { background = pressable(shape(palette.ink, 28), 28) }, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER))
    controls.addView(iconButton(R.drawable.ic_check, "Listo") { closeSection() }, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.END))
    page.addView(controls, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
    setScreen(Screen.TABS, page)
}

private fun BrowserActivity.tabTile(tab: Tab): View = column().apply {
    val tile = this
    val selected = tab === current
    background = shape(palette.surface).apply { if (selected) setStroke(dp(2), palette.orange) }
    setPadding(dp(4), 0, dp(4), dp(4))
    val top = row().apply { setPadding(dp(8), 0, 0, 0) }
    tab.view?.favicon?.let { top.addView(ImageView(context).apply { setImageBitmap(it) }, LinearLayout.LayoutParams(dp(16), dp(16)).apply { rightMargin = dp(8) }) }
    top.addView(oneLine(label(tab.name, 13f, weight = 500)), LinearLayout.LayoutParams(0, WRAP, 1f))
    top.addView(iconButton(R.drawable.ic_x, "Cerrar ${tab.name}", palette.muted) {
        closeTab(tab, canReopen = true)
        showTabs()
    }, LinearLayout.LayoutParams(dp(44), dp(44)))
    addView(top)
    val preview = FrameLayout(context).apply {
        background = shape(palette.background, 12)
        clipToOutline = true
        contentDescription = "Abrir ${tab.name}" + if (selected) ", pestaña actual" else ""
        isFocusable = true
        setOnClickListener { select(tab) }
        val picture = tab.preview
        if (picture != null) addView(ImageView(context).apply {
            setImageBitmap(picture)
            scaleType = ImageView.ScaleType.MATRIX
            addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
                val scale = (right - left).toFloat() / picture.width
                imageMatrix = android.graphics.Matrix().apply { setScale(scale, scale) }
            }
        }, FrameLayout.LayoutParams(MATCH, MATCH))
        else addView(label(Address.displayHost(tab.url).ifEmpty { "blank." }, 13f, palette.muted).apply { gravity = Gravity.CENTER; maxLines = 2; ellipsize = TextUtils.TruncateAt.END }, FrameLayout.LayoutParams(MATCH, MATCH))
        closeOnSwipe(this, tile) { closeTab(tab, canReopen = true); showTabs() }
    }
    addView(preview, LinearLayout.LayoutParams(MATCH, dp(184)))
}

/** Lets [tile] follow a sideways drag on [handle] and closes it past a third of its width. */
private fun BrowserActivity.closeOnSwipe(handle: View, tile: View, close: () -> Unit) {
    var startX = 0f
    var startY = 0f
    var dragging = false
    @Suppress("ClickableViewAccessibility")
    handle.setOnTouchListener { view, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tile.animate().cancel()
                tile.translationX = 0f
                tile.alpha = 1f
                startX = event.rawX
                startY = event.rawY
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val distance = event.rawX - startX
                if (!dragging && abs(distance) > dp(16) && abs(distance) > abs(event.rawY - startY)) {
                    dragging = true
                    view.parent.requestDisallowInterceptTouchEvent(true)
                }
                if (dragging) { tile.translationX = distance; tile.alpha = 1f - (abs(distance) / tile.width).coerceIn(0f, .8f) }
            }
            MotionEvent.ACTION_UP -> when {
                !dragging -> view.performClick()
                abs(tile.translationX) > tile.width / 3f -> close()
                else -> tile.animate().translationX(0f).alpha(1f).start()
            }
            MotionEvent.ACTION_CANCEL -> tile.animate().translationX(0f).alpha(1f).start()
        }
        true
    }
}

// Bookmarks and history

internal fun BrowserActivity.library(showHistory: Boolean = prefs.getBoolean("library_history", false)) {
    prefs.edit().putBoolean("library_history", showHistory).apply()
    val list = if (showHistory) history else bookmarks
    val links = list.all()
    val rows = column()
    fun fill(query: String) {
        rows.removeAllViews()
        val found = links.filter { query.isEmpty() || it.title.contains(query, true) || it.url.contains(query, true) }
        var day = ""
        found.take(200).forEach { link ->
            if (showHistory) {
                val date = android.text.format.DateUtils.getRelativeTimeSpanString(link.time, System.currentTimeMillis(), android.text.format.DateUtils.DAY_IN_MILLIS).toString()
                if (date != day) { day = date; rows.section(date.replaceFirstChar { it.uppercase() }, 16) }
            }
            val remove = iconButton(R.drawable.ic_x, "Quitar ${link.title}", palette.muted) { list.remove(link.url); library(showHistory) }
            remove.layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            rows.addView(listRow(null, link.title.ifBlank { Address.displayHost(link.url) }, Address.displayHost(link.url), trailing = remove) { openUrl(link.url) }.apply {
                setPadding(0, dp(6), 0, dp(6))
                setOnLongClickListener {
                    menu(link.title, listOf(
                        BlankActivity.Option(R.drawable.ic_plus, "Abrir en otra pestaña") { openInNewTab(link.url, background = true) },
                        BlankActivity.Option(R.drawable.ic_copy, "Copiar enlace") { copy(link.url) },
                        BlankActivity.Option(R.drawable.ic_share_2, "Compartir") { share(link.url, link.title) }
                    ))
                    true
                }
            })
        }
        if (found.isEmpty()) rows.addView(label(when {
            query.isNotEmpty() -> "Nada coincide con «$query»."
            showHistory -> "Las páginas que visites aparecerán aquí."
            else -> "Guarda una página con la estrella del menú."
        }, 15f, palette.muted).apply { setPadding(0, dp(24), 0, 0) })
    }
    setScreen(Screen.LIBRARY, sectionPage("Biblioteca", "Favoritos e historial, solo en este dispositivo", ::closeSection, plain = true) { page ->
        val switch = row().apply { background = shape(palette.surface, 14); setPadding(dp(4), dp(4), dp(4), dp(4)) }
        fun choice(name: String, on: Boolean, run: () -> Unit) = switch.addView(label(name, 14f, if (on) palette.ink else palette.muted, 500).apply {
            gravity = Gravity.CENTER
            isSelected = on
            background = pressable(if (on) shape(palette.background, 11) else null, 11)
            setOnClickListener { run() }
        }, LinearLayout.LayoutParams(0, dp(44), 1f))
        choice("Favoritos", !showHistory) { library(false) }
        choice("Historial", showHistory) { library(true) }
        page.addView(switch, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(20) })
        if (links.size > 5) page.addView(field("Filtrar").apply {
            isSingleLine = true
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: android.text.Editable) = fill(s.toString().trim())
            })
        }, LinearLayout.LayoutParams(MATCH, dp(48)).apply { topMargin = dp(12) })
        page.addView(rows, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
        fill("")
    })
}

// blank.privacy

internal fun BrowserActivity.privacy() {
    setScreen(Screen.PRIVACY, sectionPage("privacy", "Lo que blank. bloquea y lo que recuerda", ::closeSection) { page ->
        page.addView(card {
            addView(label(number(blockedTotal.get()), 48f, weight = 600).apply { includeFontPadding = false })
            addView(label("anuncios y rastreadores bloqueados", 14f, palette.muted).apply { setPadding(0, dp(4), 0, 0) })
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(24); bottomMargin = dp(12) })
        page.addView(switchRow("Protección", "Bloquea anuncios y rastreo, y quita los huecos que dejan", shieldOn) { on ->
            shieldOn = on
            prefs.edit().putBoolean("block", on).apply()
            shieldChanged()
        })
        page.addView(listRow(R.drawable.ic_rotate_cw, "Listas públicas", filterStatus(), run = null).apply { setPadding(0, dp(6), 0, dp(6)) })
        page.addView(switchRow("Inicio rápido en YouTube", "En prueba. Pide los vídeos sin anuncios para evitar la espera. Desactívalo si alguno no carga", fastVideo) { on ->
            prefs.edit().putBoolean("youtube_fast", on).apply()
            shieldChanged()
        })
        if (shieldExceptions.isNotEmpty()) {
            page.section("Sitios sin protección")
            shieldExceptions.sorted().forEach { host ->
                val remove = iconButton(R.drawable.ic_x, "Volver a proteger $host", palette.muted) {
                    shieldExceptions = shieldExceptions - host
                    prefs.edit().putStringSet("shield_off", shieldExceptions).apply()
                    shieldChanged()
                    privacy()
                }
                remove.layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
                page.addView(listRow(R.drawable.ic_shield_off, host, trailing = remove, run = null).apply { setPadding(0, dp(4), 0, dp(4)) })
            }
        }
        page.section("Siempre")
        listOf(
            "Solo conexiones cifradas" to "Los enlaces http se abren como https",
            "Sin cookies de terceros" to "Los sitios no te siguen de uno a otro con ellas",
            "Permisos por sitio" to "Cámara, micrófono y ubicación requieren tu permiso",
            "Sin ventanas emergentes" to "Solo se abren las que tocas"
        ).forEach { (name, detail) -> page.addView(listRow(R.drawable.ic_check, name, detail, run = null).apply { setPadding(0, dp(6), 0, dp(6)) }) }
        page.section("Tus datos")
        page.addView(button("Borrar historial") {
            confirm("¿Borrar el historial?", "Tus favoritos y pestañas se conservan.", "Borrar") {
                history.clear()
                forgetClosedTab()
                toast("Historial borrado")
            }
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })
        page.addView(button("Borrar cookies, caché y datos de sitios") {
            confirm("¿Borrar los datos de los sitios?", "Se cerrará tu sesión en todas las páginas.", "Borrar") {
                CookieManager.getInstance().apply { removeAllCookies(null); flush() }
                WebStorage.getInstance().deleteAllData()
                WebView(this@privacy).apply { clearCache(true); destroy() }
                toast("Datos borrados")
            }
        })
    })
}

private fun filterStatus(): String {
    val dates = listOf("Anuncios" to FilterUpdates.domainsUpdatedAt, "EasyList" to FilterUpdates.hidingUpdatedAt)
    if (dates.all { it.second == 0L }) return "Se usan las incluidas hasta poder descargarlas"
    val format = java.text.SimpleDateFormat("d MMM", java.util.Locale.forLanguageTag("es"))
    return dates.joinToString(" · ") { (name, time) -> if (time == 0L) "$name pendiente" else "$name ${format.format(time)}" }
}

// blank.extensions

internal fun BrowserActivity.extensions() {
    setScreen(Screen.EXTENSIONS, sectionPage("extensions", "Pequeñas piezas que hacen tuyo el navegador", ::closeSection) { page ->
        page.section("Instaladas", 24)
        val library = widgetLibrary()
        widgetOrder(library).forEach { id ->
            val entry = library.optJSONObject(id) ?: return@forEach
            val name = entry.optString("name", id)
            val online = entry.has("repo") && !entry.optBoolean("networkRevoked") || entry.optString("host").isNotEmpty()
            page.addView(listRow(if (entry.has("repo")) R.drawable.ic_activity else R.drawable.ic_puzzle, name, if (online) "Lee api.github.com" else "Sin acceso a la red", trailing = icon(R.drawable.ic_ellipsis, palette.muted)) { widgetMenu(id, name) }.apply { setPadding(0, dp(6), 0, dp(6)) })
        }
        if (library.length() == 0) page.addView(label("Aún no has instalado ninguna.", 15f, palette.muted))
        page.addView(button("Explorar el catálogo", true) { catalog() }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })

        page.section("Scripts por sitio")
        page.addView(label("Ejecuta uno de tus scripts cada vez que abras un dominio.", 14f, palette.muted).apply { setPadding(0, 0, 0, dp(8)) })
        siteRules().keys().asSequence().sorted().toList().forEach { host ->
            val remove = iconButton(R.drawable.ic_x, "Quitar regla de $host", palette.muted) {
                confirm("¿Quitar la regla?", "El script dejará de ejecutarse en $host.", "Quitar") {
                    val rules = siteRules()
                    rules.remove(host)
                    prefs.edit().putString("site_rules", rules.toString()).apply()
                    extensions()
                }
            }
            remove.layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            page.addView(listRow(R.drawable.ic_globe, host, trailing = remove, run = null).apply { setPadding(0, dp(4), 0, dp(4)) })
        }
        page.addView(button("Nueva regla") { addSiteRule() }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
    })
}

private fun BrowserActivity.addSiteRule() {
    val files = studioFiles()
    val names = files.keys().asSequence().toList()
    if (names.isEmpty()) return toast("Primero crea un script en blank.studio")
    prompt("Nueva regla", listOf("Dominio, por ejemplo www.example.com" to Address.host(current?.url)), "Continuar") { (raw) ->
        val host = Address.host(Address.toUrl(raw)).ifEmpty { return@prompt "Escribe un dominio válido" }
        menu("Script para $host", names.map { name ->
            BlankActivity.Option(R.drawable.ic_file_code, name) {
                confirm("¿Autorizar $name?", "Podrá leer y modificar todo lo que veas en $host, incluidos tus datos. Autoriza solo código que entiendas.", "Autorizar") {
                    prefs.edit().putString("site_rules", siteRules().put(host, files.optString(name)).toString()).apply()
                    extensions()
                }
            }
        })
        null
    }
}

private class CatalogItem(val id: String, val icon: Int, val name: String, val detail: String, val interval: Int, val host: String, val source: String)

private val catalogItems = listOf(
    CatalogItem("clock", R.drawable.ic_clock, "Reloj digital", "La hora, con segundos", 1, "", "blank.widget({\n  name: 'Reloj digital',\n  interval: 1,\n  render: () => new Date().toLocaleTimeString()\n});"),
    CatalogItem("progress", R.drawable.ic_timer, "Progreso del día", "Cuánto queda de hoy", 60, "", "blank.widget({\n  name: 'Progreso del día',\n  interval: 60,\n  render: () => {\n    const d = new Date();\n    const p = (d.getHours() * 60 + d.getMinutes()) / 14.4;\n    return { components: [\n      blank.ui.text(p.toFixed(0) + ' %'),\n      blank.ui.progress('del día', p)\n    ] };\n  }\n});"),
    CatalogItem("counter", R.drawable.ic_plus, "Contador", "Suma, resta y recuerda", 0, "", "let n = Number(blank.storage.get('n')) || 0;\n\nblank.widget({\n  name: 'Contador',\n  render: () => ({ components: [\n    blank.ui.text(n),\n    blank.ui.button('Sumar', 'plus'),\n    blank.ui.button('Restar', 'minus')\n  ] }),\n  onEvent: (id) => {\n    n += id === 'plus' ? 1 : -1;\n    blank.storage.set('n', n);\n  }\n});"),
    CatalogItem("github-js", R.drawable.ic_code, "GitHub Actions con JavaScript", "Ejemplo de blank.fetch", 60, "api.github.com", "blank.widget({\n  name: 'GitHub Actions',\n  interval: 60,\n  render: async () => {\n    const d = await blank.fetch('https://api.github.com/repos/rck1996/Blank/actions/runs?per_page=5');\n    const ago = (t) => {\n      const m = Math.max(0, Math.round((Date.now() - new Date(t)) / 60000));\n      return m < 60 ? 'hace ' + m + ' min' : m < 1440 ? 'hace ' + Math.round(m / 60) + ' h' : 'hace ' + Math.round(m / 1440) + ' d';\n    };\n    return d.workflow_runs.map((r) => ({\n      title: r.display_title || r.name,\n      detail: '#' + r.run_number + ' · ' + ago(r.created_at) + ' · ' + r.head_branch,\n      status: r.conclusion || r.status,\n      url: r.html_url\n    }));\n  }\n});")
)

/** Installed catalog items always run the current version of their script. Studio files end in .js, so ids never clash. */
internal fun catalogSource(id: String): String? = catalogItems.firstOrNull { it.id == id }?.source

internal fun BrowserActivity.catalog() {
    val installed = widgetLibrary()
    menu("Catálogo", listOf(BlankActivity.Option(R.drawable.ic_activity, "Monitor de GitHub Actions", "Estado de los builds de un repositorio") { addMonitor() }) + catalogItems.filter { it.id != "github-js" || installed.has(it.id) }.map { item ->
        BlankActivity.Option(item.icon, item.name, item.detail, selected = installed.has(item.id)) {
            confirm("¿Instalar ${item.name}?", if (item.host.isEmpty()) "Se ejecuta en este dispositivo, sin acceso a la red." else "Podrá leer ejecuciones públicas en ${item.host}. Nada más.", "Instalar") {
                if (installWidget(item.id, JSONObject().put("name", item.name).put("source", item.source).put("interval", item.interval).put("host", item.host))) home()
            }
        }
    })
}

private fun BrowserActivity.addMonitor() {
    prompt("Monitor de GitHub Actions", listOf("usuario/repositorio" to ""), "Instalar", "Consultará api.github.com cada minuto mientras veas el inicio.") { (repo) ->
        if (!GitHubApi.repository.matches(repo)) return@prompt "Usa el formato usuario/repositorio"
        if (installWidget("github:$repo", JSONObject().put("name", "GitHub Actions").put("repo", repo).put("interval", 60))) home()
        null
    }
}

// Settings

internal fun BrowserActivity.settings() {
    setScreen(Screen.SETTINGS, sectionPage("Ajustes", "El navegador se adapta a ti", ::closeSection, plain = true) { page ->
        page.section("Buscador", 24)
        val endpoint = blankSearchEndpoint
        val blankSelected = selectedEngineId == Address.BLANK_SEARCH_ID && endpoint != null
        SearchEngine.entries.forEach { option ->
            val selected = !blankSelected && option == engine
            page.addView(listRow(null, option.label, trailing = if (selected) dot() else null) {
                prefs.edit().putString("engine", option.id).apply()
                settings()
            }.apply { setPadding(0, 0, 0, 0); isSelected = selected })
        }
        page.addView(listRow(null, Address.BLANK_SEARCH_ID, endpoint ?: "Configurar servidor HTTPS", trailing = if (blankSelected) dot() else null) {
            prompt(Address.BLANK_SEARCH_ID, listOf("Dirección HTTPS" to endpoint.orEmpty()), "Guardar y usar",
                "Usa la dirección de la página de inicio de tu instancia, accesible desde Android.") { (input) ->
                val url = Address.blankSearchEndpoint(input) ?: return@prompt "Escribe una dirección HTTPS válida sin el parámetro q"
                prefs.edit().putString("blank_search_endpoint", url).putString("engine", Address.BLANK_SEARCH_ID).apply()
                settings()
                null
            }
        }.apply { setPadding(0, 0, 0, 0); isSelected = blankSelected })
        page.section("Apariencia")
        listOf("system" to "Como el sistema", "light" to "Claro", "dark" to "Oscuro").forEach { (id, name) ->
            page.addView(listRow(null, name, trailing = if (id == themeMode) dot() else null) {
                prefs.edit().putString("theme", id).apply()
                applyTheme()
            }.apply { setPadding(0, 0, 0, 0); isSelected = id == themeMode })
        }
        page.section("Sistema")
        page.addView(button("Copia de seguridad") { backupMenu() })
        page.addView(button("Usar blank. como navegador predeterminado") { requestDefault() })
        val version = packageManager.getPackageInfo(packageName, 0).versionName
        page.addView(label("blank. $version", 13f, palette.muted).apply { setPadding(0, dp(32), 0, 0) })
    })
}

private fun BrowserActivity.requestDefault() {
    val roles = getSystemService(RoleManager::class.java) ?: return
    if (roles.isRoleHeld(RoleManager.ROLE_BROWSER)) return toast("blank. ya es tu navegador predeterminado")
    try {
        @Suppress("DEPRECATION")
        if (roles.isRoleAvailable(RoleManager.ROLE_BROWSER)) startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_BROWSER), 704)
        else startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
    } catch (_: android.content.ActivityNotFoundException) { toast("Cámbialo en los ajustes de Android") }
}

internal fun BlankActivity.studioFiles(): JSONObject = try { JSONObject(prefs.getString("studio_files", "{}") ?: "{}") } catch (_: JSONException) { JSONObject() }
