package com.blank.browser

import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.ScrollView

internal const val MAX_SHORTCUTS = 12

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
        addView(label(number(blockedTotal.get()), 24f, weight = 600)
            .apply { gravity = Gravity.END }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(12) })
    }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(24) })

    val header = row()
    header.addView(label("Tus widgets", 13f, palette.muted, 500).apply { isAccessibilityHeading = true }, LinearLayout.LayoutParams(0, WRAP, 1f))
    header.addView(iconButton(R.drawable.ic_plus, "Añadir widget") { catalog() }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { rightMargin = -dp(12) })
    page.addView(header, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(20) })

    val scroll = ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; addView(page) }
    val widgets = widgetGrid(scroll)
    if (widgets == null) page.addView(card {
        addView(label("Este espacio está en blanco", 17f, weight = 600))
        addView(label("Los vídeos de tus canales, titulares, un precio que sigues o tus repositorios. También puedes escribir el tuyo en blank.studio.", 14f, palette.muted).apply { setPadding(0, dp(4), 0, dp(16)) })
        addView(button("Añadir widget", true) { catalog() })
    }) else page.addView(widgets.view, LinearLayout.LayoutParams(MATCH, WRAP))

    setScreen(Screen.HOME, scroll)
    leave = { widgets?.stop() }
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
