package com.blank.browser

import android.app.SearchManager
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.inputmethod.EditorInfo
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.atomic.AtomicLong
import org.json.JSONArray

internal enum class Screen { HOME, PAGE, TABS, LIBRARY, PRIVACY, EXTENSIONS, STUDIO, SETTINGS }

private data class ClosedTab(val url: String, val title: String, val desktop: Boolean, val index: Int)

/** The browser window: address bar, navigation and tabs. Each section lives in its own file. */
class BrowserActivity : BlankActivity() {
    internal val bookmarks by lazy { LinkList(prefs, "bookmarks", 1000) }
    internal val history by lazy { LinkList(getSharedPreferences("blank_history", MODE_PRIVATE), "history", 500) }
    internal val sitePermissions by lazy { SitePermissions(this) }
    internal val shortcuts by lazy { LinkList(prefs, "shortcuts", MAX_SHORTCUTS) }
    internal val shield by lazy { Shield(assets.open("blocklist.txt").bufferedReader().use { it.readLines() }.asSequence()) }
    internal val adSlotsScript by lazy { assets.open("ad-slots.js").bufferedReader().use { it.readText() } }
    @Volatile internal var shieldOn = true
    @Volatile internal var shieldExceptions: Set<String> = emptySet()
    internal val blockedTotal = AtomicLong()
    internal fun protects(host: String): Boolean = shieldOn && Shield.normalizeHost(host) !in shieldExceptions
    internal val selectedEngineId get() = prefs.getString("engine", null)
    internal val engine get() = SearchEngine.of(selectedEngineId)
    internal val blankSearchEndpoint
        get() = Address.blankSearchEndpoint(prefs.getString("blank_search_endpoint", null))
    private val activeBlankSearch get() = blankSearchEndpoint.takeIf { selectedEngineId == Address.BLANK_SEARCH_ID }

    internal val tabs = mutableListOf<Tab>()
    private var closedTab: ClosedTab? = null
    internal val canReopenTab get() = closedTab != null
    internal var current: Tab? = null
    internal var screen = Screen.HOME
    private var returnToPage = false
    /** Runs when the visible screen is replaced: saves the editor, stops widgets. */
    internal var leave: (() -> Unit)? = null

    private lateinit var root: LinearLayout
    private lateinit var body: FrameLayout
    private lateinit var chrome: LinearLayout
    private lateinit var progress: View
    private lateinit var addressRow: LinearLayout
    private lateinit var address: EditText
    private lateinit var siteButton: ImageView
    private lateinit var addressAction: ImageView
    private lateinit var findRow: LinearLayout
    private lateinit var findField: EditText
    private lateinit var navigation: LinearLayout
    private lateinit var backButton: View
    private lateinit var forwardButton: View
    private lateinit var tabCount: TextView
    private var suggestions: View? = null
    private var syncing = false
    private var keyboard = false

    internal var fullscreen: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    internal var fileCallback: ValueCallback<Array<android.net.Uri>>? = null
    internal var documentResult: ((Int, android.net.Uri?) -> Unit)? = null
    internal var transferringGenerated = false

    override fun onCreate(savedInstanceState: Bundle?) {
        loadPalette()
        super.onCreate(savedInstanceState)
        FilterUpdates.start(applicationContext)
        shieldOn = prefs.getBoolean("block", true)
        shieldExceptions = prefs.getStringSet("shield_off", emptySet()).orEmpty().map(Shield::normalizeHost).toSet()
        blockedTotal.set(prefs.getLong("blocked_total", 0))
        seedShortcuts()
        restoreTabs()
        buildWindow()
        if (savedInstanceState?.getBoolean("page") == true && current?.url != null) showPage() else home()
        if (savedInstanceState == null) open(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open(intent)
    }

    private fun open(intent: Intent) {
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString?.let { link -> Address.upgrade(link).takeIf { it.startsWith("https://") }?.let { openInNewTab(it) } }
            Intent.ACTION_WEB_SEARCH -> intent.getStringExtra(SearchManager.QUERY)?.let { query ->
                Address.resolve(query, engine, activeBlankSearch)?.let { openInNewTab(it) }
            }
        }
    }

    // Window

    private fun buildWindow() {
        root = column().apply { setBackgroundColor(palette.background); isFocusableInTouchMode = true }
        body = FrameLayout(this)
        chrome = column()
        root.addView(body, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(chrome, LinearLayout.LayoutParams(MATCH, WRAP))
        buildChrome()
        root.setOnApplyWindowInsetsListener { view, insets -> applyInsets(view, insets); insets }
        setContentView(root)
        window.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(palette.background))
            statusBarColor = Color.TRANSPARENT
            navigationBarColor = Color.TRANSPARENT
            isNavigationBarContrastEnforced = false
            if (Build.VERSION.SDK_INT >= 30) {
                setDecorFitsSystemWindows(false)
                val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                insetsController?.setSystemBarsAppearance(if (palette.dark) 0 else light, light)
            } else {
                @Suppress("DEPRECATION")
                decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    if (palette.dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            }
        }
        root.requestApplyInsets()
    }

    @Suppress("DEPRECATION")
    private fun applyInsets(view: View, insets: WindowInsets) {
        if (Build.VERSION.SDK_INT >= 30) {
            val edges = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            view.setPadding(edges.left, edges.top, edges.right, edges.bottom)
            keyboard = insets.isVisible(WindowInsets.Type.ime())
        } else {
            view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            keyboard = insets.systemWindowInsetBottom > insets.stableInsetBottom
        }
        // Layout may be in progress here, so visibility changes wait for the next frame.
        view.post { refreshChrome() }
    }

    private fun buildChrome() {
        progress = View(this).apply { setBackgroundColor(palette.orange); pivotX = 0f; scaleX = 0f }
        chrome.addView(progress, LinearLayout.LayoutParams(MATCH, dp(2)))

        siteButton = iconButton(R.drawable.ic_shield, "Protección de este sitio") { if (screen == Screen.PAGE) siteSheet() else address.requestFocus() }
        address = EditText(this).apply {
            hint = "Busca o escribe una dirección"
            textSize = 15f
            isSingleLine = true
            setTextColor(palette.ink)
            setHintTextColor(palette.muted)
            background = null
            setPadding(0, 0, 0, 0)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            setSelectAllOnFocus(true)
            setOnEditorActionListener { _, _, _ -> go(text.toString()); true }
            setOnFocusChangeListener { _, focused ->
                if (focused) {
                    setAddress(if (screen == Screen.PAGE) current?.url.orEmpty() else "")
                    selectAll()
                    showSuggestions("")
                } else {
                    hideSuggestions()
                }
                refreshChrome()
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable) { if (!syncing && hasFocus()) showSuggestions(s.toString()) }
            })
        }
        addressAction = iconButton(R.drawable.ic_rotate_cw, "Recargar") {
            val tab = current
            when {
                address.hasFocus() -> address.setText("")
                tab == null -> {}
                tab.progress < 100 -> tab.view?.stopLoading()
                else -> { tab.reload(); showPage() }
            }
        }
        addressRow = row().apply {
            background = shape(palette.surface, 16)
            addView(siteButton, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(address, LinearLayout.LayoutParams(0, MATCH, 1f))
            addView(addressAction, LinearLayout.LayoutParams(dp(48), dp(48)))
        }
        chrome.addView(addressRow, LinearLayout.LayoutParams(MATCH, dp(48)).apply { setMargins(dp(16), dp(6), dp(16), dp(6)) })
        buildFindRow()

        navigation = row().apply { setPadding(dp(8), 0, dp(8), 0) }
        fun item(view: View) = navigation.addView(view, LinearLayout.LayoutParams(0, dp(52), 1f))
        backButton = iconButton(R.drawable.ic_arrow_left, "Atrás") { goBack() }.also(::item)
        forwardButton = iconButton(R.drawable.ic_arrow_right, "Adelante") {
            if (screen == Screen.HOME && current?.url != null) showPage() else current?.let { it.clearError(); it.view?.goForward(); showPage() }
        }.also(::item)
        iconButton(R.drawable.ic_house, "Inicio") { home() }.also(::item)
        tabCount = label("0", 11f, weight = 600).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
            background = shape(0, 6).apply { setStroke(dp(2), palette.ink) }
        }
        FrameLayout(this).apply {
            addView(tabCount, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            background = pressable(null, 24)
            isFocusable = true
            setOnClickListener { showTabs() }
            setOnLongClickListener { newTab(); true }
        }.also(::item)
        iconButton(R.drawable.ic_ellipsis_vertical, "Menú") { mainMenu() }.also(::item)
        chrome.addView(navigation, LinearLayout.LayoutParams(MATCH, WRAP))
    }

    private fun buildFindRow() {
        val matches = label("", 12f, palette.muted)
        findField = EditText(this).apply {
            hint = "Buscar en la página"
            textSize = 15f
            isSingleLine = true
            setTextColor(palette.ink)
            setHintTextColor(palette.muted)
            background = null
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, _, _ -> current?.view?.findNext(true); true }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable) {
                    val page = current?.view ?: return
                    page.setFindListener { active, total, _ -> matches.text = if (findField.text.isEmpty()) "" else if (total == 0) "0" else "${active + 1}/$total" }
                    page.findAllAsync(s.toString())
                }
            })
        }
        findRow = row().apply {
            visibility = View.GONE
            background = shape(palette.surface, 16)
            setPadding(dp(16), 0, 0, 0)
            addView(findField, LinearLayout.LayoutParams(0, MATCH, 1f))
            addView(matches)
            addView(iconButton(R.drawable.ic_chevron_up, "Anterior") { current?.view?.findNext(false) }, LinearLayout.LayoutParams(dp(44), dp(48)))
            addView(iconButton(R.drawable.ic_chevron_down, "Siguiente") { current?.view?.findNext(true) }, LinearLayout.LayoutParams(dp(44), dp(48)))
            addView(iconButton(R.drawable.ic_x, "Cerrar búsqueda") { closeFind() }, LinearLayout.LayoutParams(dp(44), dp(48)))
        }
        chrome.addView(findRow, LinearLayout.LayoutParams(MATCH, dp(48)).apply { setMargins(dp(16), dp(6), dp(16), dp(6)) })
    }

    internal fun openFind() {
        findRow.visibility = View.VISIBLE
        refreshChrome()
        findField.requestFocus()
        getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.showSoftInput(findField, 0)
    }

    private fun closeFind() {
        if (findRow.visibility != View.VISIBLE) return
        hideKeyboard()
        findField.setText("")
        current?.view?.clearMatches()
        findRow.visibility = View.GONE
        root.requestFocus()
        refreshChrome()
    }

    private fun setAddress(value: String) {
        syncing = true
        address.setText(value)
        syncing = false
    }

    internal fun refreshChrome() {
        val page = screen == Screen.PAGE
        val typing = address.hasFocus()
        val finding = findRow.visibility == View.VISIBLE
        val typingInPage = page && keyboard && !typing && !finding
        val tab = current
        addressRow.visibility = if ((page || screen == Screen.HOME) && !finding && !typingInPage) View.VISIBLE else View.GONE
        navigation.visibility = if (screen == Screen.TABS || keyboard) View.GONE else View.VISIBLE
        if (!typing) setAddress(if (page) Address.displayHost(tab?.url) else "")
        val protected = protects(Address.host(tab?.url))
        siteButton.setImageResource(if (typing || !page) R.drawable.ic_search else if (protected) R.drawable.ic_shield else R.drawable.ic_shield_off)
        siteButton.contentDescription = if (page) "Protección de este sitio" else "Buscar"
        val loading = page && tab != null && tab.progress < 100
        addressAction.visibility = if (typing || page) View.VISIBLE else View.INVISIBLE
        addressAction.setImageResource(if (typing || loading) R.drawable.ic_x else R.drawable.ic_rotate_cw)
        addressAction.contentDescription = if (typing) "Borrar texto" else if (loading) "Detener" else "Recargar"
        progress.scaleX = if (loading) maxOf(5, tab!!.progress) / 100f else 0f
        val canGoForward = if (page) tab?.view?.canGoForward() == true else screen == Screen.HOME && tab?.url != null
        backButton.alpha = if (screen == Screen.HOME) .3f else 1f
        backButton.isEnabled = screen != Screen.HOME
        forwardButton.alpha = if (canGoForward) 1f else .3f
        forwardButton.isEnabled = canGoForward
        tabCount.text = if (tabs.size > 99) "∞" else tabs.size.toString()
        (tabCount.parent as View).contentDescription = "Pestañas: ${tabs.size}"
    }

    // Suggestions

    private fun showSuggestions(query: String) {
        hideSuggestions()
        val text = query.trim()
        val list = column().apply { setPadding(dp(16), dp(16), dp(16), dp(8)) }
        val saved = bookmarks.all().map { it to R.drawable.ic_star } + history.all().map { it to R.drawable.ic_history }
        saved.filter { (link, _) -> text.isEmpty() || link.title.contains(text, true) || link.url.substringAfter("://").contains(text, true) }
            .distinctBy { it.first.url }.take(5).reversed()
            .forEach { (link, icon) -> list.addView(listRow(icon, link.title.ifBlank { Address.displayHost(link.url) }, Address.displayHost(link.url)) { openUrl(link.url) }) }
        if (text.isNotEmpty()) {
            val endpoint = activeBlankSearch
            val label = if (endpoint != null) Address.BLANK_SEARCH_ID else engine.label
            list.addView(listRow(R.drawable.ic_search, text, "Buscar en $label") { openUrl(Address.search(text, engine, endpoint)) })
            Address.toUrl(text)?.let { url -> list.addView(listRow(R.drawable.ic_globe, url.removePrefix("https://"), "Ir a esta dirección") { openUrl(url) }) }
        }
        val panel = android.widget.ScrollView(this).apply {
            setBackgroundColor(palette.background)
            isFillViewport = true
            // Results sit next to the address bar, within reach of the thumb.
            addView(list.apply { gravity = Gravity.BOTTOM })
            isClickable = true
            post { scrollTo(0, list.height) }
        }
        suggestions = panel
        body.addView(panel, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun hideSuggestions() {
        suggestions?.let { body.removeView(it) }
        suggestions = null
    }

    private fun stopTyping() {
        if (!address.hasFocus()) return
        hideKeyboard()
        root.requestFocus()
    }

    // Navigation

    private fun go(input: String) { Address.resolve(input, engine, activeBlankSearch)?.let { openUrl(it) } }

    internal fun openUrl(url: String) {
        stopTyping()
        val tab = current ?: Tab().also { tabs.add(it); current = it }
        val existed = tab.view != null
        tab.load(url)
        if (!existed) createPage(tab)
        showPage()
    }

    internal fun openInNewTab(url: String) = openInNewTab(url, false)

    internal fun openInNewTab(url: String, background: Boolean) {
        stopTyping()
        val tab = Tab(url)
        tabs.add(tabs.indexOf(current) + 1, tab)
        if (background) { refreshChrome(); toast("Abierta en otra pestaña"); return }
        select(tab)
    }

    internal fun newTab() {
        val tab = tabs.firstOrNull { it.url == null } ?: Tab().also { tabs.add(it) }
        captureCurrent()
        current = tab
        home()
    }

    internal fun select(tab: Tab) {
        if (tab !== current) { captureCurrent(); if (screen == Screen.PAGE) current?.view?.onPause() }
        current = tab
        if (tab.url == null) home() else showPage()
    }

    internal fun closeTab(tab: Tab, canReopen: Boolean = false) {
        val index = tabs.indexOf(tab)
        if (index < 0) return
        if (canReopen) {
            tab.url?.takeIf { it.startsWith("https://") }?.let { url ->
                closedTab = ClosedTab(url, tab.title, tab.desktop, index)
            }
        }
        tabs.removeAt(index)
        if (current === tab) current = tabs.getOrNull(index) ?: tabs.lastOrNull()
        tab.destroy()
        refreshChrome()
    }

    internal fun reopenTab() {
        val closed = closedTab ?: return
        closedTab = null
        val tab = Tab(closed.url, closed.title).apply { desktop = closed.desktop }
        tabs.add(closed.index.coerceAtMost(tabs.size), tab)
        select(tab)
        saveTabs()
    }

    internal fun forgetClosedTab() { closedTab = null }

    private fun captureCurrent() { if (screen == Screen.PAGE && suggestions == null) current?.capture() }

    /** Swaps the visible screen. Every section goes through here so that leaving one always cleans up. */
    internal fun setScreen(next: Screen, view: View) {
        if (next != Screen.PAGE || view.parent !== body) sitePermissions.cancel(notify = true)
        captureCurrent()
        if (screen == Screen.PAGE && next != Screen.PAGE) current?.view?.onPause()
        if (next != screen) returnToPage = when {
            next == Screen.HOME || next == Screen.PAGE -> false
            else -> screen == Screen.PAGE || returnToPage
        }
        leave?.invoke()
        leave = null
        closeFind()
        stopTyping()
        screen = next
        body.removeAllViews()
        suggestions = null
        (view.parent as? ViewGroup)?.removeView(view)
        body.addView(view, FrameLayout.LayoutParams(MATCH, MATCH))
        refreshChrome()
    }

    internal fun showPage() {
        val tab = current ?: return home()
        if (tab.url == null) return home()
        val page = tab.view ?: createPage(tab)
        page.onResume()
        if (screen != Screen.PAGE || page.parent !== body) setScreen(Screen.PAGE, page)
        refreshError()
        refreshChrome()
    }

    /** Covers the WebView with a branded message while the current tab has an error. */
    internal fun refreshError() {
        if (screen != Screen.PAGE) return
        body.findViewWithTag<View>("error")?.let { body.removeView(it) }
        val tab = current ?: return
        val message = tab.error ?: return
        val panel = column().apply {
            tag = "error"
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            setBackgroundColor(palette.background)
            setPadding(dp(32), dp(32), dp(32), dp(32))
            addView(label("Aquí no hay nada", 28f, weight = 600))
            addView(label(message, 15f, palette.muted).apply { setPadding(0, dp(12), 0, dp(24)) })
            addView(button("Reintentar", true) { tab.reload(); refreshError(); refreshChrome() }, LinearLayout.LayoutParams(WRAP, WRAP))
        }
        body.addView(panel, FrameLayout.LayoutParams(MATCH, MATCH))
        suggestions?.bringToFront()
    }

    /** Leaves a section for wherever it was opened from. */
    internal fun closeSection() { if (returnToPage) showPage() else home() }

    private fun goBack() {
        val tab = current
        when {
            fullscreen != null -> exitFullscreen()
            address.hasFocus() -> stopTyping()
            findRow.visibility == View.VISIBLE -> closeFind()
            screen == Screen.HOME -> moveTaskToBack(true)
            screen != Screen.PAGE -> closeSection()
            tab?.view?.canGoBack() == true -> { tab.clearError(); refreshError(); tab.view?.goBack() }
            else -> home()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = goBack()

    // Fullscreen video

    internal fun enterFullscreen(view: View, callback: WebChromeClient.CustomViewCallback) {
        if (fullscreen != null) return callback.onCustomViewHidden()
        fullscreen = view
        fullscreenCallback = callback
        view.setBackgroundColor(Color.BLACK)
        (window.decorView as FrameLayout).addView(view, FrameLayout.LayoutParams(MATCH, MATCH))
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        systemBars(false)
    }

    internal fun exitFullscreen() {
        val view = fullscreen ?: return
        fullscreen = null
        (window.decorView as FrameLayout).removeView(view)
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        systemBars(true)
        fullscreenCallback?.onCustomViewHidden()
        fullscreenCallback = null
    }

    @Suppress("DEPRECATION")
    private fun systemBars(visible: Boolean) {
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.apply {
                systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (visible) show(WindowInsets.Type.systemBars()) else hide(WindowInsets.Type.systemBars())
            }
        } else {
            val hidden = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            window.decorView.apply { systemUiVisibility = if (visible) systemUiVisibility and hidden.inv() else systemUiVisibility or hidden }
        }
    }

    // State

    private fun seedShortcuts() {
        if (prefs.contains("shortcuts")) return
        val links = mutableListOf(Link("Google", "https://google.com"), Link("YouTube", "https://youtube.com"), Link("GitHub", "https://github.com"))
        // Before 0.16 there was a single custom shortcut.
        prefs.getString("shortcut", null)?.let { Address.toUrl(it) }?.let { links += Link(Address.displayHost(it), it) }
        shortcuts.save(links.distinctBy { it.url })
    }

    private fun restoreTabs() {
        try {
            val urls = JSONArray(prefs.getString("session_urls", "[]"))
            val titles = JSONArray(prefs.getString("session_titles", "[]"))
            val selected = prefs.getInt("session_selected", -1)
            for (index in 0 until urls.length()) {
                val url = Address.upgrade(urls.optString(index))
                if (!url.startsWith("https://")) continue
                val tab = Tab(url, titles.optString(index))
                tabs.add(tab)
                if (index == selected) current = tab
            }
            if (current == null) current = tabs.lastOrNull()
        } catch (_: org.json.JSONException) {}
    }

    private fun saveTabs() {
        val saved = tabs.filter { it.url?.startsWith("https://") == true }
        prefs.edit()
            .putString("session_urls", JSONArray(saved.map { it.url }).toString())
            .putString("session_titles", JSONArray(saved.map { it.title }).toString())
            .putInt("session_selected", saved.indexOf(current))
            .putLong("blocked_total", blockedTotal.get())
            .apply()
    }

    internal fun applyTheme() {
        val active = screen
        captureCurrent()
        leave?.invoke()
        leave = null
        body.removeAllViews()
        loadPalette()
        buildWindow()
        when (active) {
            Screen.PAGE -> showPage()
            Screen.TABS -> showTabs()
            Screen.LIBRARY -> library()
            Screen.PRIVACY -> privacy()
            Screen.EXTENSIONS -> extensions()
            Screen.STUDIO -> studio()
            Screen.SETTINGS -> settings()
            Screen.HOME -> home()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val night = newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        if (themeMode == "system" && night != palette.dark && fullscreen == null) applyTheme()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQUEST_UPLOAD -> {
                fileCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data))
                fileCallback = null
            }
            REQUEST_OPEN, REQUEST_CREATE -> {
                val handler = documentResult
                documentResult = null
                handler?.invoke(requestCode, data?.data?.takeIf { resultCode == RESULT_OK })
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == SitePermissions.REQUEST) sitePermissions.onResult()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("page", screen == Screen.PAGE)
    }

    override fun onResume() {
        super.onResume()
        if (screen == Screen.PAGE) current?.view?.onResume()
    }

    override fun onPause() {
        if (screen == Screen.PAGE) current?.view?.onPause()
        saveTabs()
        super.onPause()
    }

    override fun onStop() {
        saveDraft?.invoke()
        super.onStop()
    }

    /** Set by Studio so that code survives the app being closed from the recents screen. */
    internal var saveDraft: (() -> Unit)? = null

    override fun onDestroy() {
        leave?.invoke()
        leave = null
        exitFullscreen()
        tabs.forEach { it.destroy() }
        super.onDestroy()
    }

    internal companion object {
        const val REQUEST_OPEN = 701
        const val REQUEST_CREATE = 702
        const val REQUEST_UPLOAD = 703
    }
}
