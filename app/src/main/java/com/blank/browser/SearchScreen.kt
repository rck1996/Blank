package com.blank.browser

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

internal abstract class SearchScreen : Activity() {
    protected val prefs: SharedPreferences by lazy { getSharedPreferences("blank", MODE_PRIVATE) }
    /** Follows the theme chosen in blank.'s settings, like every other screen. */
    private val dark by lazy { usesDarkTheme(prefs) }
    protected val paper by lazy { if (dark) 0xff1a1a18.toInt() else 0xfff8f7f4.toInt() }
    protected val surface by lazy { if (dark) 0xff2a2a27.toInt() else 0xffeeede8.toInt() }
    protected val ink by lazy { if (dark) 0xfff8f7f4.toInt() else 0xff252522.toInt() }
    protected val muted by lazy { if (dark) 0xffb0afa8.toInt() else 0xff66665f.toInt() }
    protected val accent = 0xffe45d32.toInt()
    private val regular by lazy { resources.getFont(R.font.figtree_regular) }
    private val semibold by lazy { resources.getFont(R.font.figtree_semibold) }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(if (dark) R.style.Blank_Dark else R.style.Blank_Light)
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(ColorDrawable(paper))
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 30) {
            val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.decorView.windowInsetsController?.setSystemBarsAppearance(if (dark) 0 else light, light)
        } else if (!dark) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
    }

    protected fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
    protected fun cell(width: Int = MATCH, height: Int = WRAP, top: Int = 0) =
        LinearLayout.LayoutParams(width, height).apply { topMargin = dp(top) }
    protected fun flex() = LinearLayout.LayoutParams(0, WRAP, 1f)
    protected fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    protected fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    protected fun shape(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    protected fun View.action(color: Int = 0, radius: Int = 16, perform: () -> Unit) {
        background = RippleDrawable(ColorStateList.valueOf(0x307f7f7f), shape(color, radius), shape(ink, radius))
        isFocusable = true
        setOnClickListener { perform() }
    }

    protected fun label(value: CharSequence, size: Float = 15f, color: Int = ink, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            typeface = if (bold) semibold else regular
        }

    protected fun logo() = label(SpannableString("blank.search").apply {
        setSpan(ForegroundColorSpan(accent), 5, 6, 0)
    }, 48f, bold = true).apply {
        letterSpacing = -.045f
        includeFontPadding = false
        maxLines = 1
        setAutoSizeTextTypeUniformWithConfiguration(20, 48, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        contentDescription = "blank.search"
    }

    protected fun field(placeholder: String, limit: Int, value: String = "") = EditText(this).apply {
        hint = placeholder
        contentDescription = placeholder
        textSize = 16f
        typeface = regular
        setSingleLine()
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        setTextColor(ink)
        setHintTextColor(muted)
        background = shape(surface, 16)
        minHeight = dp(52)
        setPadding(dp(14), dp(10), dp(14), dp(10))
        filters = arrayOf(InputFilter.LengthFilter(limit))
        setText(value)
    }

    protected fun icon(resource: Int, color: Int = ink) = ImageView(this).apply {
        setImageResource(resource)
        imageTintList = ColorStateList.valueOf(color)
        scaleType = ImageView.ScaleType.CENTER
    }

    protected fun iconButton(resource: Int, name: String, run: () -> Unit) = icon(resource).apply {
        contentDescription = name
        action(radius = 24, perform = run)
        layoutParams = cell(dp(48), dp(48))
    }

    protected fun button(title: String, primary: Boolean = false, run: () -> Unit) =
        label(title, 15f, if (primary) paper else ink, true).apply {
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            action(if (primary) ink else surface, 16, run)
        }

    protected fun sheet(heading: String, build: LinearLayout.(Dialog) -> Unit) {
        val dialog = Dialog(this)
        val body = column().apply {
            setPadding(dp(20), dp(22), dp(20), dp(20))
            addView(label(heading, 23f, bold = true), cell().apply { bottomMargin = dp(12) })
            build(dialog)
        }
        dialog.setContentView(ScrollView(this).apply {
            background = shape(paper, 24)
            addView(body)
        })
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setGravity(Gravity.BOTTOM)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            setDimAmount(.36f)
            attributes = attributes.apply { y = dp(12) }
            setLayout(minOf(resources.displayMetrics.widthPixels - dp(24), dp(540)), WRAP)
        }
        dialog.show()
    }

    protected fun LinearLayout.buttons(dialog: Dialog, title: String, confirm: () -> Unit) {
        val buttons = row()
        buttons.addView(button("Cancelar") { dialog.dismiss() }, flex().apply { rightMargin = dp(10) })
        buttons.addView(button(title, true, confirm), flex())
        addView(buttons, cell(top = 18))
    }

    protected fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    protected fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(window.decorView.windowToken, 0)
        currentFocus?.clearFocus()
    }
}
