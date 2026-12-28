package com.blank.browser

import android.view.Gravity
import android.widget.LinearLayout

internal fun BrowserActivity.mainMenu() {
    val tab = current?.takeIf { screen == Screen.PAGE }
    sheet(null) { panel, dialog ->
        fun item(icon: Int, name: String, run: () -> Unit) = panel.addView(listRow(icon, name) { dialog.dismiss(); run() })
        val url = tab?.url
        if (tab != null && url != null) {
            var quick = LinearLayout(this)
            fun action(icon: Int, name: String, on: Boolean, run: () -> Unit) {
                val cell = column().apply {
                    gravity = Gravity.CENTER
                    background = pressable(shape(palette.surface, 14), 14)
                    setPadding(dp(4), dp(12), dp(4), dp(10))
                    isFocusable = true
                    addView(icon(icon, if (on) palette.orange else palette.ink), LinearLayout.LayoutParams(dp(24), dp(24)))
                    addView(oneLine(label(name, 12f)), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(6) })
                    setOnClickListener { dialog.dismiss(); run() }
                }
                quick.addView(cell, LinearLayout.LayoutParams(0, WRAP, 1f).apply { setMargins(dp(3), 0, dp(3), dp(12)) })
            }
            val saved = bookmarks.contains(url)
            action(R.drawable.ic_star, if (saved) "Guardada" else "Guardar", saved) {
                if (saved) bookmarks.remove(url) else bookmarks.add(Link(tab.name, url, System.currentTimeMillis()))
                toast(if (saved) "Eliminada de favoritos" else "Guardada en favoritos")
            }
            action(R.drawable.ic_share_2, "Compartir", false) { share(url, tab.title) }
            action(R.drawable.ic_search, "Buscar", false) { openFind() }
            panel.addView(quick)
            quick = LinearLayout(this)
            action(R.drawable.ic_book_open, "Lectura", reader != null) { if (reader != null) closeReader() else openReader() }
            action(R.drawable.ic_a_large_small, "Texto", pageTextSize != 100) { textSheet() }
            action(R.drawable.ic_monitor, "Escritorio", tab.desktop) {
                tab.desktop = !tab.desktop
                tab.view?.let { applyAgent(it, tab.desktop) }
                tab.reload()
            }
            panel.addView(quick)
            item(R.drawable.ic_house, "Añadir a blank.home") { followPage(tab, url) }
        }
        item(R.drawable.ic_plus, "Nueva pestaña") { newTab() }
        item(R.drawable.ic_search, "blank.search") {
            startActivity(android.content.Intent(this, BlankSearchActivity::class.java))
        }
        item(R.drawable.ic_shield, "Navegación privada") {
            startActivity(android.content.Intent(this, PrivateActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        if (screen == Screen.HOME) item(R.drawable.ic_house, "Gestionar accesos") { manageShortcuts() }
        item(R.drawable.ic_bookmark, "Favoritos e historial") { library() }
        item(R.drawable.ic_code, "blank.studio") { studio() }
        item(R.drawable.ic_puzzle, "blank.extensions") { extensions() }
        item(R.drawable.ic_shield, "blank.privacy") { privacy() }
        item(R.drawable.ic_settings, "Ajustes") { settings() }
    }
}

internal fun BrowserActivity.addShortcut(name: String, url: String) {
    if (shortcuts.contains(url)) return toast("Ya está en tus accesos")
    if (shortcuts.all().size >= MAX_SHORTCUTS) return toast("Máximo de $MAX_SHORTCUTS accesos")
    shortcuts.append(Link(name, url))
    toast("Añadida a tus accesos")
}

/** What the shield is doing on the current page. */
internal fun BrowserActivity.siteSheet() {
    val tab = current ?: return
    val host = Shield.normalizeHost(Address.host(tab.url))
    sheet(Address.displayHost(tab.url)) { panel, dialog ->
        val count = tab.blocked.get()
        panel.addView(label(if (count == 1) "1 petición de anuncios o rastreo bloqueada" else "$count peticiones de anuncios o rastreo bloqueadas", 14f, palette.muted).apply { setPadding(dp(8), 0, dp(8), dp(12)) })
        if (shieldOn) {
            panel.addView(switchRow("Protección en este sitio", "Desactívala si la página no funciona bien", host !in shieldExceptions) { on ->
                shieldExceptions = if (on) shieldExceptions - host else shieldExceptions + host
                prefs.edit().putStringSet("shield_off", shieldExceptions).apply()
                shieldChanged()
                refreshChrome()
                tab.reload()
            }.apply { setPadding(dp(8), 0, dp(8), 0) })
        } else {
            panel.addView(label("La protección está desactivada en todo el navegador.", 14f).apply { setPadding(dp(8), 0, dp(8), dp(12)) })
        }
        panel.addView(listRow(R.drawable.ic_shield, "blank.privacy") { dialog.dismiss(); privacy() })
        panel.addView(listRow(R.drawable.ic_settings, "Permisos del sitio") { dialog.dismiss(); sitePermissions.reopenControls(tab) })
        panel.addView(listRow(R.drawable.ic_copy, "Copiar enlace") { dialog.dismiss(); tab.url?.let { copy(it) } })
    }
}
