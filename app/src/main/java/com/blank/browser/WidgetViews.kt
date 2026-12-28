package com.blank.browser

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Paint
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

/** Icons that a widget can ask for by their Lucide name. */
private val widgetIcons = mapOf(
    "sun" to R.drawable.ic_sun, "moon" to R.drawable.ic_moon, "cloud" to R.drawable.ic_cloud, "cloud-sun" to R.drawable.ic_cloud_sun,
    "cloud-rain" to R.drawable.ic_cloud_rain, "cloud-snow" to R.drawable.ic_cloud_snow, "cloud-lightning" to R.drawable.ic_cloud_lightning,
    "cloud-fog" to R.drawable.ic_cloud_fog, "clock" to R.drawable.ic_clock, "timer" to R.drawable.ic_timer, "check" to R.drawable.ic_check,
    "star" to R.drawable.ic_star, "activity" to R.drawable.ic_activity, "code" to R.drawable.ic_code, "plus" to R.drawable.ic_plus,
    "circle-play" to R.drawable.ic_circle_play, "newspaper" to R.drawable.ic_newspaper, "eye" to R.drawable.ic_eye,
    "git-pull-request" to R.drawable.ic_git_pull_request, "trending-up" to R.drawable.ic_trending_up,
    "mail" to R.drawable.ic_mail, "globe" to R.drawable.ic_globe, "bookmark" to R.drawable.ic_bookmark
)

internal fun widgetIcon(name: String): Int? = widgetIcons[name]

/**
 * Draws what a widget's render() returned, as described in docs/widgets.md. A component keeps its view while its type and
 * id stay in place, so that values can animate and typing is not interrupted.
 */
internal class WidgetSurface(private val activity: BlankActivity, private val actions: Actions) {
    interface Actions {
        fun open(url: String) {}
        fun event(id: String, value: Any) {}
        fun configure() {}
    }

    private class Part(val key: String, val view: View, val update: (JSONObject) -> Unit) { var last = "" }

    val view = activity.column()
    private var parts = emptyList<Part>()
    private val palette get() = activity.palette
    val isEmpty get() = parts.isEmpty()

    fun show(value: Any) {
        val items = components(value)
        if (parts.isEmpty()) view.removeAllViews()
        parts = arrange(view, parts, items)
    }

    fun clear() {
        parts = emptyList()
        view.removeAllViews()
    }

    /** Two quiet bars where the content will be. */
    fun placeholder() {
        if (parts.isNotEmpty() || view.childCount > 0) return
        listOf(0.45f to 28, 0.75f to 12).forEach { (width, height) ->
            val line = LinearLayout(activity)
            line.addView(View(activity).apply { background = activity.shape(palette.line, 8) }, LinearLayout.LayoutParams(0, MATCH, width))
            line.addView(View(activity), LinearLayout.LayoutParams(0, MATCH, 1f - width))
            view.addView(line, LinearLayout.LayoutParams(MATCH, activity.dp(height)).apply { bottomMargin = activity.dp(12) })
        }
    }

    private fun components(value: Any): List<JSONObject> {
        val list = when {
            value is JSONArray && value.optJSONObject(0) != null -> JSONArray().put(JSONObject().put("type", "list").put("items", value))
            value is JSONObject && value.optJSONArray("components") != null -> value.getJSONArray("components")
            else -> JSONArray().put(JSONObject().put("type", "text").put("text", widgetText(value)))
        }
        return objects(list, 20)
    }

    private fun objects(list: JSONArray?, limit: Int) = (0 until minOf(list?.length() ?: 0, limit)).mapNotNull { list!!.optJSONObject(it) }

    /** Matches [items] with the parts that are already in [target], and only adds or removes the difference. */
    private fun arrange(target: LinearLayout, previous: List<Part>, items: List<JSONObject>, across: Boolean = false): List<Part> {
        val known = previous.associateBy { it.key }.toMutableMap()
        val seen = mutableMapOf<String, Int>()
        val next = items.mapNotNull { item ->
            val base = item.optString("type") + ":" + item.optString("id").take(100)
            val count = seen.merge(base, 1, Int::plus)
            val key = "$base#$count"
            (known.remove(key) ?: build(key, item, across))?.also { part ->
                val text = item.toString()
                if (part.last != text) { part.last = text; part.update(item) }
            }
        }
        known.values.forEach { target.removeView(it.view) }
        next.forEachIndexed { index, part ->
            if (target.getChildAt(index) !== part.view) {
                val isNew = part.view.parent == null
                if (!isNew) target.removeView(part.view)
                target.addView(part.view, index)
                if (isNew && previous.isNotEmpty()) { part.view.alpha = 0f; part.view.animate().alpha(1f).setDuration(300).start() }
            }
            (part.view.layoutParams as LinearLayout.LayoutParams).apply {
                topMargin = if (index == 0 || across) 0 else activity.dp(12)
                marginStart = if (index > 0 && across) activity.dp(8) else 0
            }
        }
        return next
    }

    private fun JSONObject.string(name: String, limit: Int = 300) = optString(name).take(limit)

    private fun part(key: String, view: View, width: Int = MATCH, weight: Float = 0f, update: (JSONObject) -> Unit) =
        Part(key, view.apply { layoutParams = LinearLayout.LayoutParams(width, WRAP, weight) }, update)

    private fun build(key: String, item: JSONObject, across: Boolean): Part? = with(activity) {
        val id = item.string("id", 100)
        // Side by side, everything but icons shares the width.
        fun stretched(view: View, update: (JSONObject) -> Unit) = if (across) part(key, view, 0, 1f, update) else part(key, view, update = update)
        when (item.optString("type")) {
            "value" -> {
                val figure = FittedText(this).apply { typeface = semibold; setTextColor(palette.ink); textSize = 40f; letterSpacing = -.03f }
                val unit = label("", 15f, palette.muted)
                val caption = oneLine(label("", 13f, palette.muted))
                stretched(column().apply {
                    addView(row().apply {
                        gravity = Gravity.BOTTOM
                        addView(figure)
                        addView(unit, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(6); bottomMargin = dp(6) })
                    })
                    addView(caption)
                }) {
                    figure.text = it.string("text", 40)
                    unit.setOrHide(it.string("unit", 20))
                    caption.setOrHide(it.string("caption", 80))
                }
            }
            "caption" -> label("", 13f, palette.muted).apply { maxLines = 3; ellipsize = TextUtils.TruncateAt.END }.let { view -> stretched(view) { view.text = it.string("text") } }
            "icon" -> {
                val size = dp(if (item.optString("size") == "large") 48 else 24)
                val picture = icon(R.drawable.ic_globe).apply { scaleType = android.widget.ImageView.ScaleType.FIT_CENTER }
                Part(key, picture.apply { layoutParams = LinearLayout.LayoutParams(size, size) }) {
                    widgetIcon(it.optString("name"))?.let(picture::setImageResource) ?: picture.setImageDrawable(null)
                }
            }
            "button" -> {
                val view = button("") { actions.event(id, true) }.apply { oneLine(this); setPadding(dp(8), 0, dp(8), 0); minimumHeight = dp(44); gravity = Gravity.CENTER }
                stretched(view) {
                    val primary = it.optBoolean("primary")
                    view.text = it.string("text", 60)
                    view.contentDescription = it.string("label", 60).ifEmpty { null }
                    view.setTextColor(if (primary) palette.background else palette.ink)
                    view.background = pressable(shape(if (primary) palette.ink else palette.background, 14), 14)
                }
            }
            "input" -> {
                val input = field("").apply {
                    background = null
                    isSingleLine = true
                    imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
                    inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                }
                fun send() {
                    val text = input.text.toString().trim().take(1000)
                    if (text.isEmpty()) return
                    input.setText("")
                    actions.event(id, text)
                }
                // Stays open, to add several in a row.
                input.setOnEditorActionListener { _, _, _ -> send(); true }
                stretched(row().apply {
                    background = shape(palette.background, 14)
                    addView(input, LinearLayout.LayoutParams(0, dp(48), 1f))
                    addView(iconButton(R.drawable.ic_plus, "Añadir") { send() }, LinearLayout.LayoutParams(dp(48), dp(48)))
                }) { input.hint = it.string("text", 80) }
            }
            "note" -> {
                val editor = field("").apply {
                    background = null
                    gravity = Gravity.TOP
                    minLines = 3
                    setPadding(0, 0, 0, 0)
                    inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                }
                var saved = ""
                val save = Runnable {
                    val text = editor.text.toString()
                    if (text != saved) { saved = text; actions.event(id, text) }
                }
                editor.addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                    override fun afterTextChanged(s: android.text.Editable) { editor.removeCallbacks(save); if (editor.hasFocus()) editor.postDelayed(save, 500) }
                })
                editor.setOnFocusChangeListener { _, focused -> if (!focused) { editor.removeCallbacks(save); save.run() } }
                stretched(editor) {
                    editor.hint = it.string("placeholder", 80)
                    if (!editor.hasFocus()) { saved = it.string("text", 32_000); if (editor.text.toString() != saved) editor.setText(saved) }
                }
            }
            "toggle" -> {
                var updating = false
                val box = checkBox().apply { setOnCheckedChangeListener { _, checked -> if (!updating) actions.event(id, checked) } }
                stretched(box) { updating = true; box.text = it.string("text"); box.isChecked = it.optBoolean("value"); updating = false }
            }
            "progress" -> {
                val text = label("", 13f, palette.muted)
                val track = TrackView(this, palette.line, palette.orange)
                stretched(column().apply {
                    addView(text)
                    addView(track, LinearLayout.LayoutParams(MATCH, dp(6)).apply { topMargin = dp(8) })
                }) { text.text = it.string("text"); track.set(it.optDouble("value", 0.0).percent()) }
            }
            "ring" -> {
                val ring = RingView(this, palette.line, palette.orange)
                val text = FittedText(this).apply { typeface = semibold; setTextColor(palette.ink); textSize = 22f; gravity = Gravity.CENTER }
                val caption = oneLine(label("", 11f, palette.muted)).apply { gravity = Gravity.CENTER }
                val detail = oneLine(label("", 13f, palette.muted)).apply { gravity = Gravity.CENTER }
                stretched(column().apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    addView(FrameLayout(context).apply {
                        addView(ring, FrameLayout.LayoutParams(MATCH, MATCH))
                        addView(column().apply { gravity = Gravity.CENTER; setPadding(dp(14), 0, dp(14), 0); addView(text); addView(caption) },
                            FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))
                    }, LinearLayout.LayoutParams(dp(112), dp(112)))
                    addView(detail, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
                    if (id.isNotEmpty()) {
                        background = pressable(null, 14)
                        isFocusable = true
                        setOnClickListener { actions.event(id, true) }
                    }
                }) {
                    ring.set(it.optDouble("value", 0.0).percent())
                    text.text = it.string("text", 20)
                    caption.setOrHide(it.string("caption", 40))
                    detail.setOrHide(it.string("detail", 60))
                }
            }
            "chart" -> {
                val text = oneLine(label("", 13f, palette.muted))
                val reading = label("", 13f, palette.ink, 500)
                val chart = ChartView(this, palette, resources.getFont(R.font.figtree_regular)) { reading.text = it }
                stretched(column().apply {
                    addView(row().apply { addView(text, LinearLayout.LayoutParams(0, WRAP, 1f)); addView(reading) })
                    addView(chart, LinearLayout.LayoutParams(MATCH, dp(100)).apply { topMargin = dp(8) })
                }) { data ->
                    text.text = data.string("text")
                    val values = data.optJSONArray("values") ?: JSONArray()
                    val labels = data.optJSONArray("labels") ?: JSONArray()
                    val size = minOf(values.length(), 48)
                    chart.set(data.optString("style") == "line", FloatArray(size) { values.optDouble(it, 0.0).toFloat().takeIf(Float::isFinite) ?: 0f },
                        List(minOf(size, labels.length())) { labels.optString(it).take(12) }, data.string("unit", 8), data.optInt("current", size - 1))
                }
            }
            "list" -> column().let { list ->
                stretched(list) { data ->
                    list.removeAllViews()
                    objects(data.optJSONArray("items"), 10).forEach { row ->
                        val url = row.optString("url").takeIf { it.startsWith("https://") }
                        val amount = row.string("value", 24).takeIf { it.isNotEmpty() }?.let { label(it, 14f, weight = 500).apply { setPadding(dp(12), 0, 0, 0) } }
                        list.addView(statusRow(row.optString("status"), row.string("title", 120), row.string("detail", 120), amount, widgetIcon(row.optString("icon")),
                            row.optString("image").takeIf { it.startsWith("https://i.ytimg.com/") }, row.optBoolean("fresh"), url?.let { { actions.open(it) } }))
                    }
                }
            }
            "checklist" -> column().let { list ->
                stretched(list) { data ->
                    list.removeAllViews()
                    objects(data.optJSONArray("items"), 30).forEach { row ->
                        val done = row.optBoolean("done")
                        list.addView(checkBox().apply {
                            text = row.string("text", 200)
                            isChecked = done
                            if (done) { setTextColor(palette.muted); paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG }
                            setOnCheckedChangeListener { _, checked -> actions.event(id, JSONObject().put("id", row.optString("id")).put("value", checked)) }
                        }, LinearLayout.LayoutParams(MATCH, WRAP))
                    }
                }
            }
            "row" -> if (across) null else row().let { line ->
                var inside = emptyList<Part>()
                stretched(line) { inside = arrange(line, inside, objects(it.optJSONArray("items"), 4), across = true) }
            }
            "empty" -> {
                val title = label("", 17f, weight = 600)
                val detail = label("", 14f, palette.muted).apply { setPadding(0, dp(4), 0, 0) }
                val setup = button("Configurar", true) { actions.configure() }
                stretched(column().apply {
                    addView(title)
                    addView(detail)
                    addView(setup, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })
                }) {
                    title.text = it.string("text")
                    detail.setOrHide(it.string("detail"))
                    setup.visibility = if (it.optBoolean("settings")) View.VISIBLE else View.GONE
                }
            }
            else -> label("", 24f, weight = 600).apply { maxLines = 6; ellipsize = TextUtils.TruncateAt.END }.let { view -> stretched(view) { view.text = it.string("text", 1000) } }
        }
    }

    private fun checkBox() = CheckBox(activity).apply {
        textSize = 15f
        minHeight = activity.dp(48)
        typeface = resources.getFont(R.font.figtree_regular)
        setTextColor(palette.ink)
        setPadding(activity.dp(8), 0, 0, 0)
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        buttonTintList = ColorStateList(states, intArrayOf(palette.orange, palette.muted))
    }

    private fun TextView.setOrHide(value: String) {
        text = value
        visibility = if (value.isEmpty()) View.GONE else View.VISIBLE
    }
}

/** One line that gets smaller instead of being cut, with digits of equal width so that it does not jump as it changes. */
private class FittedText(context: Context) : TextView(context) {
    private var wanted = 0f
    init { maxLines = 1; includeFontPadding = false; fontFeatureSettings = "tnum" }

    override fun setTextSize(unit: Int, size: Float) { super.setTextSize(unit, size); wanted = textSize }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val room = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        paint.textSize = wanted
        val width = paint.measureText(text.toString())
        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED && width > room && room > 0) paint.textSize = wanted * room / width * .98f
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

/** One result: what happened as an icon, then the title and a quieter second line. */
internal fun BlankActivity.statusRow(state: String, title: String, detail: String, trailing: View?, picture: Int? = null, image: String? = null, fresh: Boolean = false, run: (() -> Unit)?): View {
    val (symbol, tint, words) = when (state) {
        "success" -> Triple(R.drawable.ic_check, palette.ink, "correcta")
        "failure", "timed_out", "startup_failure" -> Triple(R.drawable.ic_x, palette.orange, "fallida")
        "cancelled", "skipped" -> Triple(R.drawable.ic_x, palette.muted, "cancelada")
        "queued", "in_progress", "waiting", "pending", "requested" -> Triple(R.drawable.ic_clock, palette.muted, "en curso")
        else -> Triple(null, palette.ink, state)
    }
    val second = listOf(words, detail).filter { it.isNotEmpty() }.joinToString(" · ")
    return row().apply {
        minimumHeight = dp(52)
        setPadding(0, dp(6), 0, dp(6))
        (symbol ?: picture)?.let { addView(icon(it, tint), LinearLayout.LayoutParams(dp(24), dp(24)).apply { rightMargin = dp(12) }) }
        image?.let { addView(thumbnail(it), LinearLayout.LayoutParams(dp(104), WRAP).apply { rightMargin = dp(12) }) }
        val texts = column()
        texts.addView(label(title, 15f).apply { maxLines = if (symbol == null) 2 else 1; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 1.05f) })
        if (second.isNotEmpty()) texts.addView(row().apply {
            setPadding(0, dp(2), 0, 0)
            if (fresh) addView(dot().apply { contentDescription = "Nuevo" }, LinearLayout.LayoutParams(dp(6), dp(6)).apply { rightMargin = dp(6) })
            addView(oneLine(label(second, 12f, palette.muted)), LinearLayout.LayoutParams(0, WRAP, 1f))
        })
        addView(texts, LinearLayout.LayoutParams(0, WRAP, 1f))
        trailing?.let { addView(it) }
        run?.let { action ->
            background = pressable(null, 14)
            isFocusable = true
            setOnClickListener { action() }
        }
    }
}

/** Plain-text form of a render() result: a value, or a list of {title, status} rows. */
internal fun widgetText(value: Any): String = when (value) {
    is JSONArray -> (0 until minOf(value.length(), 5)).joinToString("\n") { index ->
        value.optJSONObject(index)?.let { it.optString("title") + " · " + it.optString("status") } ?: value.optString(index)
    }
    is JSONObject -> value.optJSONArray("components")?.let { items ->
        (0 until minOf(items.length(), 20)).mapNotNull { items.optJSONObject(it)?.optString("text") }.joinToString("\n")
    } ?: value.toString()
    else -> value.toString()
}.take(1000)

internal fun Double.percent() = if (isNaN()) 0f else coerceIn(0.0, 100.0).toFloat()
