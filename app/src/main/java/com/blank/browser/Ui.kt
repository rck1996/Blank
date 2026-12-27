package com.blank.browser

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.SpannableString
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.WebChromeClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

internal const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
internal const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/** Brand palette. The dark values are the same neutrals, inverted; orange never changes. */
internal class Palette(val dark: Boolean) {
    val background = if (dark) 0xff1a1a18.toInt() else 0xfff8f7f4.toInt()
    val surface = if (dark) 0xff2a2a27.toInt() else 0xffeeede8.toInt()
    val ink = if (dark) 0xfff8f7f4.toInt() else 0xff252522.toInt()
    val muted = if (dark) 0xffb0afa8.toInt() else 0xff66665f.toInt()
    val line = if (dark) 0xff353531.toInt() else 0xffe2e0d9.toInt()
    val ripple = if (dark) 0x22f8f7f4 else 0x16252522
    val orange = 0xffe45d32.toInt()
}

/** "light", "dark" or "system". Versions before 0.16 stored a boolean. */
internal fun themeMode(prefs: SharedPreferences): String = prefs.getString("theme", null) ?: when {
    !prefs.contains("dark") -> "system"
    prefs.getBoolean("dark", false) -> "dark"
    else -> "light"
}

internal fun Context.usesDarkTheme(prefs: SharedPreferences) = when (themeMode(prefs)) {
    "dark" -> true
    "light" -> false
    else -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
}

/** Shared design system: type, surfaces, icons and sheets for every blank. screen. */
abstract class BlankActivity : Activity() {
    internal val prefs: SharedPreferences by lazy { getSharedPreferences("blank", MODE_PRIVATE) }
    internal lateinit var palette: Palette
    private val regular: Typeface by lazy { resources.getFont(R.font.figtree_regular) }
    private val medium: Typeface by lazy { resources.getFont(R.font.figtree_medium) }
    internal val semibold: Typeface by lazy { resources.getFont(R.font.figtree_semibold) }

    internal val themeMode: String get() = themeMode(prefs)

    internal fun loadPalette() {
        val dark = usesDarkTheme(prefs)
        palette = Palette(dark)
        setTheme(if (dark) R.style.Blank_Dark else R.style.Blank_Light)
    }

    /** Draws behind the system bars and keeps [root] clear of them. [changed] tells whether the keyboard is open. */
    @Suppress("DEPRECATION")
    internal fun edgeToEdge(root: View, changed: (Boolean) -> Unit) {
        root.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val edges = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                view.setPadding(edges.left, edges.top, edges.right, edges.bottom)
                changed(insets.isVisible(WindowInsets.Type.ime()))
            } else {
                view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                changed(insets.systemWindowInsetBottom > insets.stableInsetBottom)
            }
            insets
        }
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
                decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    if (palette.dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            }
        }
        root.requestApplyInsets()
    }

    /** The page's fullscreen video, if there is one. */
    internal var fullscreen: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null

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

    internal fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    internal fun shape(color: Int, radius: Int = 16) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    internal fun pressable(content: Drawable?, radius: Int = 16) =
        RippleDrawable(ColorStateList.valueOf(palette.ripple), content, shape(0xff000000.toInt(), radius))

    internal fun label(value: CharSequence, size: Float = 15f, color: Int = palette.ink, weight: Int = 400) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        typeface = when (weight) { 600 -> semibold; 500 -> medium; else -> regular }
    }

    internal fun oneLine(view: TextView) = view.apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END }

    /** "blank." or "blank.studio": lowercase, tight, with the dot always in orange. */
    internal fun wordmark(suffix: String = "", size: Float) = label(
        SpannableString("blank.$suffix").apply { setSpan(ForegroundColorSpan(palette.orange), 5, 6, 0) }, size, weight = 600
    ).apply { letterSpacing = -0.04f; includeFontPadding = false }

    internal fun icon(resource: Int, tint: Int = palette.ink) = ImageView(this).apply {
        setImageResource(resource)
        imageTintList = ColorStateList.valueOf(tint)
        scaleType = ImageView.ScaleType.CENTER
    }

    internal fun iconButton(resource: Int, description: String, tint: Int = palette.ink, run: () -> Unit) = icon(resource, tint).apply {
        contentDescription = description
        background = pressable(null, 24)
        isFocusable = true
        setOnClickListener { run() }
    }

    internal fun button(name: String, primary: Boolean = false, run: () -> Unit) =
        label(name, 15f, if (primary) palette.background else palette.ink, 500).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), 0, dp(16), 0)
            minHeight = dp(48)
            background = pressable(shape(if (primary) palette.ink else palette.surface, 14), 14)
            isFocusable = true
            setOnClickListener { run() }
        }

    internal fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    internal fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }

    internal fun field(hintText: String, value: String = "") = EditText(this).apply {
        hint = hintText
        setText(value)
        textSize = 15f
        typeface = regular
        setTextColor(palette.ink)
        setHintTextColor(palette.muted)
        background = shape(palette.surface, 14)
        setPadding(dp(16), dp(12), dp(16), dp(12))
    }

    internal fun number(value: Long): String = java.text.NumberFormat.getIntegerInstance(java.util.Locale.forLanguageTag("es-CL")).format(value)

    internal fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    internal fun hideKeyboard() {
        val target = currentFocus ?: window.decorView
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(target.windowToken, 0)
    }

    /** A list row with an icon, a title, an optional second line and an optional trailing view. */
    internal fun listRow(iconRes: Int?, name: String, detail: String? = null, tint: Int = palette.ink, trailing: View? = null, run: (() -> Unit)?) = row().apply {
        minimumHeight = dp(52)
        setPadding(dp(8), dp(6), dp(8), dp(6))
        iconRes?.let { addView(icon(it, tint), LinearLayout.LayoutParams(dp(24), dp(24)).apply { rightMargin = dp(16) }) }
        val texts = column()
        texts.addView(oneLine(label(name, 15f, tint)))
        detail?.let { texts.addView(label(it, 12f, palette.muted).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }) }
        addView(texts, LinearLayout.LayoutParams(0, WRAP, 1f))
        trailing?.let { addView(it) }
        run?.let { action ->
            background = pressable(null, 14)
            isFocusable = true
            setOnClickListener { action() }
        }
    }

    /** The brand mark for "this one is on": a single orange dot. */
    internal fun dot(on: Boolean = true) = View(this).apply {
        background = shape(if (on) palette.orange else 0, 5)
        layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply { leftMargin = dp(12); rightMargin = dp(8) }
    }

    internal fun sheet(heading: CharSequence?, content: (LinearLayout, Dialog) -> Unit): Dialog {
        val dialog = Dialog(this)
        val panel = column().apply {
            background = shape(palette.background, 24)
            setPadding(dp(16), dp(20), dp(16), dp(16))
        }
        heading?.let { panel.addView(label(it, 20f, weight = 600).apply { setPadding(dp(8), 0, dp(8), dp(12)) }) }
        val items = column()
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(items) }
        panel.addView(scroll, LinearLayout.LayoutParams(MATCH, WRAP, 1f))
        content(items, dialog)
        dialog.setContentView(panel)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setGravity(Gravity.BOTTOM)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            setDimAmount(0.32f)
            attributes = attributes.apply { y = dp(12) }
            setLayout(minOf(resources.displayMetrics.widthPixels - dp(24), dp(520)), WRAP)
        }
        dialog.show()
        return dialog
    }

    internal class Option(val icon: Int?, val name: String, val detail: String? = null, val selected: Boolean = false, val danger: Boolean = false, val run: () -> Unit)

    internal fun menu(heading: CharSequence?, options: List<Option>) = sheet(heading) { panel, dialog ->
        options.forEach { option ->
            panel.addView(listRow(option.icon, option.name, option.detail, if (option.danger) palette.orange else palette.ink, if (option.selected) dot() else null) {
                dialog.dismiss()
                option.run()
            })
        }
    }

    private fun LinearLayout.sheetButtons(dialog: Dialog, positive: String, run: () -> Unit) {
        val buttons = row()
        buttons.addView(button("Cancelar") { dialog.dismiss() }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = dp(8) })
        buttons.addView(button(positive, true, run), LinearLayout.LayoutParams(0, WRAP, 1f))
        addView(buttons, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(16) })
    }

    internal fun confirm(heading: String, message: String, positive: String, run: () -> Unit) = sheet(heading) { panel, dialog ->
        panel.addView(label(message, 14f, palette.muted).apply { setPadding(dp(8), 0, dp(8), 0) })
        panel.sheetButtons(dialog, positive) { dialog.dismiss(); run() }
    }

    /** Asks for one or more values. [run] returns an error to show, or null to accept and close. */
    internal fun prompt(heading: String, fields: List<Pair<String, String>>, positive: String = "Guardar", message: String? = null, secret: Boolean = false, run: (List<String>) -> String?) = sheet(heading) { panel, dialog ->
        message?.let { panel.addView(label(it, 14f, palette.muted).apply { setPadding(dp(8), 0, dp(8), dp(12)) }) }
        val inputs = fields.map { (hintText, value) ->
            field(hintText, value).apply {
                isSingleLine = true
                if (secret) inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                panel.addView(this, LinearLayout.LayoutParams(MATCH, dp(48)).apply { bottomMargin = dp(8) })
            }
        }
        fun submit() {
            val error = run(inputs.map { it.text.toString().trim() })
            if (error == null) dialog.dismiss() else inputs.last().error = error
        }
        inputs.last().apply {
            imeOptions = EditorInfo.IME_ACTION_DONE
            setOnEditorActionListener { _, _, _ -> submit(); true }
        }
        panel.sheetButtons(dialog, positive) { submit() }
        inputs.first().requestFocus()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    }

    /** Scrolling page used by every section. Only the names in the brand ecosystem use the wordmark; others are [plain]. */
    internal fun sectionPage(suffix: String, subtitle: String, back: () -> Unit, plain: Boolean = false, content: (LinearLayout) -> Unit): View {
        val page = column().apply { setPadding(dp(24), dp(12), dp(24), dp(32)) }
        page.addView(sectionHeader(suffix, subtitle, back, plain))
        content(page)
        return ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; addView(page) }
    }

    internal fun sectionHeader(suffix: String, subtitle: String, back: () -> Unit, plain: Boolean = false) = column().apply {
        val bar = row()
        bar.addView(iconButton(R.drawable.ic_arrow_left, "Volver", run = back), LinearLayout.LayoutParams(dp(48), dp(48)).apply { leftMargin = -dp(12) })
        val name = if (plain) label(suffix, 26f, weight = 600).apply { letterSpacing = -0.03f; includeFontPadding = false } else wordmark(suffix, 26f)
        bar.addView(name, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(4) })
        addView(bar)
        if (subtitle.isNotEmpty()) addView(label(subtitle, 14f, palette.muted).apply { setPadding(0, dp(4), 0, 0) })
    }

    internal fun LinearLayout.section(name: String, top: Int = 32) =
        addView(label(name, 13f, palette.muted, 500), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(top); bottomMargin = dp(8) })

    internal fun card(content: LinearLayout.() -> Unit) = column().apply {
        background = shape(palette.surface)
        setPadding(dp(16), dp(16), dp(16), dp(16))
        content()
    }

    /** A row that turns something on or off. */
    internal fun switchRow(name: String, detail: String, on: Boolean, change: (Boolean) -> Unit) = row().apply {
        minimumHeight = dp(56)
        val texts = column()
        texts.addView(label(name, 15f))
        texts.addView(label(detail, 12f, palette.muted))
        addView(texts, LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = dp(16) })
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        val toggle = android.widget.Switch(this@BlankActivity).apply {
            contentDescription = name
            isChecked = on
            thumbTintList = ColorStateList(states, intArrayOf(palette.orange, palette.muted))
            trackTintList = ColorStateList(states, intArrayOf(palette.orange, palette.muted))
            setOnCheckedChangeListener { _, checked -> change(checked) }
        }
        addView(toggle)
        setOnClickListener { toggle.toggle() }
    }
}
