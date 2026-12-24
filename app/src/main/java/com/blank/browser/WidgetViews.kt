package com.blank.browser

import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.content.res.ColorStateList
import org.json.JSONArray
import org.json.JSONObject

/** Draws whatever an extension's render() returned into [target]. */
internal fun BlankActivity.renderWidget(target: LinearLayout, value: Any, open: (String) -> Unit, event: (String, Any) -> Unit) {
    target.removeAllViews()
    if (value is JSONArray && value.length() > 0 && value.optJSONObject(0) != null) {
        target.addView(statusList(value, open))
        return
    }
    val components = (value as? JSONObject)?.optJSONArray("components")
    if (components == null) {
        target.addView(label(widgetText(value), 24f, weight = 600).apply { maxLines = 6 })
        return
    }
    for (index in 0 until minOf(components.length(), 20)) {
        val item = components.optJSONObject(index) ?: continue
        val text = item.optString("text").take(300)
        val id = item.optString("id")
        val view: View = when (item.optString("type")) {
            "button" -> button(text) { event(id, true) }.apply { background = pressable(shape(palette.background, 14), 14) }
            "toggle" -> CheckBox(this).apply {
                this.text = text
                textSize = 15f
                setTextColor(palette.ink)
                buttonTintList = ColorStateList.valueOf(palette.orange)
                isChecked = item.optBoolean("value")
                setOnCheckedChangeListener { _, checked -> event(id, checked) }
            }
            "progress" -> column().apply {
                addView(label(text, 13f, palette.muted))
                addView(progressTrack(item.optDouble("value", 0.0)), LinearLayout.LayoutParams(MATCH, dp(6)).apply { topMargin = dp(6) })
            }
            "chart" -> column().apply {
                addView(label(text, 13f, palette.muted))
                addView(chart(item.optJSONArray("values") ?: JSONArray()), LinearLayout.LayoutParams(MATCH, dp(96)).apply { topMargin = dp(8) })
            }
            "list" -> statusList(item.optJSONArray("items") ?: JSONArray(), open)
            else -> label(text, 24f, weight = 600)
        }
        target.addView(view, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = if (index == 0) 0 else dp(10) })
    }
}

/** Compact rows of {title, detail, status, url}. Known statuses become an icon; tapping a row opens its https link. */
private fun BlankActivity.statusList(items: JSONArray, open: (String) -> Unit) = column().apply {
    for (index in 0 until minOf(items.length(), 10)) {
        val item = items.optJSONObject(index) ?: continue
        val url = item.optString("url").takeIf { it.startsWith("https://") }
        addView(statusRow(item.optString("status"), item.optString("title").take(120), item.optString("detail").take(120), null, url?.let { { open(it) } }))
    }
}

/** One result: what happened as an icon, then the title and a quieter second line. */
internal fun BlankActivity.statusRow(state: String, title: String, detail: String, trailing: View?, run: (() -> Unit)?): View {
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
        symbol?.let { addView(icon(it, tint), LinearLayout.LayoutParams(dp(24), dp(24)).apply { rightMargin = dp(12) }) }
        val texts = column()
        texts.addView(oneLine(label(title, 15f)))
        if (second.isNotEmpty()) texts.addView(oneLine(label(second, 12f, palette.muted)))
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

private fun Double.percent() = if (isNaN()) 0f else coerceIn(0.0, 100.0).toFloat()

private fun BlankActivity.progressTrack(value: Double): View {
    val filled = value.percent()
    return LinearLayout(this).apply {
        background = shape(palette.line, 3)
        addView(View(context).apply { background = shape(palette.orange, 3) }, LinearLayout.LayoutParams(0, MATCH, filled))
        addView(View(context), LinearLayout.LayoutParams(0, MATCH, 100f - filled))
    }
}

private fun BlankActivity.chart(values: JSONArray): View {
    val bars = LinearLayout(this).apply { gravity = Gravity.BOTTOM }
    for (index in 0 until minOf(values.length(), 20)) {
        val height = maxOf(2, (96 * values.optDouble(index, 0.0).percent() / 100).toInt())
        val slot = FrameLayout(this)
        slot.addView(View(this).apply { background = shape(palette.ink, 3) }, FrameLayout.LayoutParams(MATCH, dp(height), Gravity.BOTTOM))
        bars.addView(slot, LinearLayout.LayoutParams(0, MATCH, 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
    }
    return bars
}
