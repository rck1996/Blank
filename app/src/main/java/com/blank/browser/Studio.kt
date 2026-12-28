package com.blank.browser

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.text.Editable
import android.text.InputType
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import java.io.ByteArrayOutputStream
import java.io.IOException
import org.json.JSONObject

private const val STARTER = "blank.widget({\n  name: 'Hola',\n  render: () => ({ components: [\n    blank.ui.text('Hola, blank.'),\n    blank.ui.button('Saludar', 'hi')\n  ] }),\n  onEvent: (id) => console.log('Tocaste ' + id)\n});"
private const val CLOCK = "blank.widget({\n  name: 'Reloj',\n  interval: 1,\n  render: () => new Date().toLocaleTimeString()\n});"
private const val CHART = "const days = [40, 65, 30, 80, 55, 90, 20];\n\nblank.widget({\n  name: 'Semana',\n  render: () => ({ components: [\n    blank.ui.text('Mi semana'),\n    blank.ui.chart('Actividad', days)\n  ] })\n});"
private const val MAX_SOURCE = 32000

private val tokens = Regex("(//[^\\n]*|/\\*[\\s\\S]*?\\*/)|('(?:[^'\\\\\\n]|\\\\.)*'|\"(?:[^\"\\\\\\n]|\\\\.)*\"|`(?:[^`\\\\]|\\\\.)*`)|\\b(const|let|var|return|function|new|if|else|for|while|of|in|async|await|class|try|catch|throw|true|false|null|undefined)\\b")

internal fun BrowserActivity.openInStudio(name: String, source: String) {
    val files = studioFiles()
    val base = name.lowercase().replace(Regex("[^\\p{L}0-9]+"), "-").trim('-').ifEmpty { "script" }
    val file = freeName(files, base)
    prefs.edit().putString("studio_files", files.put(file, source).toString()).putString("studio_current", file).apply()
    studio()
}

private fun freeName(files: JSONObject, base: String): String {
    var name = "$base.js"
    var index = 2
    while (files.has(name)) name = "$base-${index++}.js"
    return name
}

/** blank.studio: write, try and install extensions without leaving the phone. */
internal fun BrowserActivity.studio() {
    val files = studioFiles()
    if (files.length() == 0) files.put("mi-widget.js", prefs.getString("script", null)?.takeUnless { it == "// Mi script" } ?: STARTER)
    var file = prefs.getString("studio_current", null)?.takeIf { files.has(it) } ?: files.keys().next()
    var runtime: WidgetRuntime? = null
    /** What the last successful run produced; only that exact source can be installed. */
    var ready: JSONObject? = null

    val page = column().apply { setPadding(dp(24), dp(12), dp(24), dp(12)) }
    page.addView(sectionHeader("studio", "", ::closeSection))

    val fileName = oneLine(label(file, 15f, weight = 500))
    val editor = codeEditor(files.optString(file))
    val surface = WidgetSurface(this, object : WidgetSurface.Actions {
        override fun open(url: String) = openInNewTab(url)
        override fun event(id: String, value: Any) { runtime?.event(id, value) }
        override fun configure() = toast("Podrás configurarlo cuando lo instales")
    })
    val preview = surface.view
    val console = label("", 12f, palette.muted).apply { typeface = Typeface.MONOSPACE; setTextIsSelectable(true) }
    val results = card { }
    val resultScroll = ScrollView(this).apply { visibility = View.GONE }
    val lines = ArrayDeque<String>()

    fun save() {
        files.put(file, editor.text.toString())
        prefs.edit().putString("studio_files", files.toString()).putString("studio_current", file).apply()
    }
    fun stop() { runtime?.destroy(); runtime = null; ready = null; resultScroll.visibility = View.GONE }
    fun select(name: String) {
        stop()
        file = name
        fileName.text = name
        editor.setText(files.optString(name))
        save()
    }
    fun log(message: String) {
        lines.addLast(message)
        while (lines.size > 50) lines.removeFirst()
        console.text = lines.joinToString("\n")
        console.visibility = View.VISIBLE
    }
    fun run() {
        save()
        stop()
        hideKeyboard()
        lines.clear()
        console.visibility = View.GONE
        preview.removeAllViews()
        preview.addView(label("Ejecutando…", 14f, palette.muted))
        resultScroll.visibility = View.VISIBLE
        val source = editor.text.toString()
        if (source.length > MAX_SOURCE) { preview.removeAllViews(); return log("El script supera los 32 KB") }
        val tick = object : Runnable {
            override fun run() {
                val seconds = ready?.optInt("interval") ?: return
                if (seconds <= 0 || !preview.isAttachedToWindow) return
                runtime?.render()
                preview.postDelayed(this, seconds * 1000L)
            }
        }
        runtime = WidgetRuntime(this, source, TemporaryStorage(), "", object : WidgetRuntime.Listener {
            private var entry: JSONObject? = null
            override fun onReady(hasWidget: Boolean, name: String, interval: Int, settings: org.json.JSONArray) {
                if (!hasWidget) {
                    surface.clear()
                    preview.addView(label("Ejecución correcta. Este script no define un widget.", 14f, palette.muted))
                    return
                }
                entry = JSONObject().put("name", name.ifEmpty { file.removeSuffix(".js") }).put("source", source).put("interval", interval)
                runtime?.render()
            }
            override fun onRender(value: Any) {
                surface.show(value)
                val first = ready == null
                ready = entry?.put("value", widgetText(value))
                if (first) { preview.removeCallbacks(tick); preview.postDelayed(tick, maxOf(1, entry?.optInt("interval") ?: 1) * 1000L) }
            }
            override fun onError(message: String) { if (ready == null) surface.clear(); log(message) }
            override fun onLog(message: String) = log(message)
        })
    }

    val toolbar = row()
    toolbar.addView(row().apply {
        background = pressable(null, 14)
        contentDescription = "Cambiar de script"
        isFocusable = true
        addView(icon(R.drawable.ic_file_code), LinearLayout.LayoutParams(dp(24), dp(24)).apply { rightMargin = dp(12) })
        addView(fileName, LinearLayout.LayoutParams(WRAP, WRAP, 1f))
        addView(icon(R.drawable.ic_chevron_down, palette.muted), LinearLayout.LayoutParams(dp(24), dp(24)).apply { leftMargin = dp(4) })
        setOnClickListener {
            save()
            menu("Tus scripts", files.keys().asSequence().toList().map { name -> BlankActivity.Option(R.drawable.ic_file_code, name, selected = name == file) { select(name) } })
        }
    }, LinearLayout.LayoutParams(0, dp(48), 1f))
    toolbar.addView(iconButton(R.drawable.ic_plus, "Nuevo script") {
        save()
        prompt("Nuevo script", listOf("nombre.js" to ""), "Crear") { (raw) ->
            val name = raw.removeSuffix(".js").trim()
            when {
                name.isEmpty() -> "Escribe un nombre"
                files.has("$name.js") -> "Ya existe un script con ese nombre"
                else -> { files.put("$name.js", STARTER); select("$name.js"); null }
            }
        }
    }, LinearLayout.LayoutParams(dp(48), dp(48)))
    toolbar.addView(iconButton(R.drawable.ic_ellipsis_vertical, "Opciones del script") {
        save()
        menu(file, listOf(
            BlankActivity.Option(R.drawable.ic_external_link, "Importar archivo") { importScript(files) { select(it) } },
            BlankActivity.Option(R.drawable.ic_download, "Exportar archivo") { exportScript(file, editor.text.toString()) },
            BlankActivity.Option(R.drawable.ic_clock, "Ejemplo: reloj") { val name = freeName(files, "reloj"); files.put(name, CLOCK); select(name) },
            BlankActivity.Option(R.drawable.ic_activity, "Ejemplo: gráfico") { val name = freeName(files, "grafico"); files.put(name, CHART); select(name) },
            BlankActivity.Option(R.drawable.ic_trash_2, "Eliminar script", danger = true) {
                confirm("¿Eliminar $file?", "No se puede deshacer. Los widgets ya instalados se conservan.", "Eliminar") {
                    files.remove(file)
                    if (files.length() == 0) files.put("mi-widget.js", STARTER)
                    select(files.keys().next())
                }
            }
        ))
    }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { rightMargin = -dp(12) })
    page.addView(toolbar)

    val code = LinearLayout(this).apply { background = shape(palette.surface); clipToOutline = true }
    code.addView(lineNumbers(editor), LinearLayout.LayoutParams(dp(36), MATCH))
    code.addView(editor, LinearLayout.LayoutParams(0, MATCH, 1f))
    page.addView(code, LinearLayout.LayoutParams(MATCH, 0, 3f).apply { topMargin = dp(4) })

    val symbols = LinearLayout(this)
    listOf("⇥", "{", "}", "(", ")", "[", "]", ";", "=", "'", "=>").forEach { symbol ->
        symbols.addView(label(symbol, 15f).apply {
            gravity = Gravity.CENTER
            typeface = Typeface.MONOSPACE
            contentDescription = if (symbol == "⇥") "Insertar sangría" else "Insertar $symbol"
            background = pressable(null, 12)
            setOnClickListener {
                val start = editor.selectionStart.coerceAtLeast(0)
                val end = editor.selectionEnd.coerceAtLeast(0)
                editor.text.replace(minOf(start, end), maxOf(start, end), if (symbol == "⇥") "  " else symbol)
            }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
    }
    page.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(symbols) })

    results.addView(preview)
    results.addView(console, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
    resultScroll.addView(results)
    page.addView(resultScroll, LinearLayout.LayoutParams(MATCH, 0, 2f).apply { bottomMargin = dp(8) })

    val actions = row()
    actions.addView(button("Instalar") {
        val entry = ready?.takeIf { it.optString("source") == editor.text.toString() } ?: return@button toast("Ejecuta el widget antes de instalarlo")
        val name = entry.optString("name")
        confirm("¿Instalar $name?", "Aparecerá en tu inicio. Se ejecuta en este dispositivo, sin acceso a la red.", "Instalar") {
            // An update keeps the size, settings and permissions that were chosen before.
            val kept = widgetLibrary().optJSONObject(file) ?: JSONObject()
            entry.keys().forEach { kept.put(it, entry.get(it)) }
            if (installWidget(file, kept)) home()
        }
    }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = dp(8) })
    actions.addView(button("Ejecutar", true) { run() }, LinearLayout.LayoutParams(0, WRAP, 1f))
    page.addView(actions)

    setScreen(Screen.STUDIO, page)
    saveDraft = ::save
    leave = { save(); saveDraft = null; stop() }
}

private fun BrowserActivity.codeEditor(source: String): EditText {
    val editor = field("// Escribe tu script", source).apply {
        gravity = Gravity.TOP
        textSize = 13f
        typeface = Typeface.MONOSPACE
        background = null
        setPadding(dp(8), dp(12), dp(12), dp(12))
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    }
    val stringColor = if (palette.dark) 0xffe9a88f.toInt() else 0xff8a4b32.toInt()
    val highlight = Runnable {
        val text = editor.text
        text.getSpans(0, text.length, ForegroundColorSpan::class.java).forEach { text.removeSpan(it) }
        // One pass, so that a keyword inside a string or comment is not coloured.
        tokens.findAll(text.toString()).forEach { match ->
            val color = if (match.groups[1] != null) palette.muted else if (match.groups[2] != null) stringColor else palette.orange
            text.setSpan(ForegroundColorSpan(color), match.range.first, match.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
    var newline = -1
    var indenting = false
    editor.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
            newline = if (!indenting && count == 1 && before == 0 && s.getOrNull(start) == '\n') start else -1
        }
        override fun afterTextChanged(s: Editable) {
            val at = newline
            newline = -1
            if (at >= 0) {
                val previous = s.substring(0, at).substringAfterLast('\n')
                val indent = previous.takeWhile { it == ' ' || it == '\t' } + if (previous.trimEnd().lastOrNull() in setOf('{', '(', '[')) "  " else ""
                if (indent.isNotEmpty()) {
                    indenting = true
                    s.insert(at + 1, indent)
                    indenting = false
                }
            }
            editor.removeCallbacks(highlight)
            editor.postDelayed(highlight, 120)
        }
    })
    highlight.run()
    return editor
}

private fun BrowserActivity.lineNumbers(editor: EditText): View {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.muted; textSize = editor.textSize * .85f; typeface = Typeface.MONOSPACE; textAlign = Paint.Align.RIGHT }
    val numbers = object : View(this) {
        override fun onDraw(canvas: Canvas) {
            val layout = editor.layout ?: return
            val text = editor.text
            var number = 1
            for (line in 0 until layout.lineCount) {
                val start = layout.getLineStart(line)
                if (start != 0 && text[start - 1] != '\n') continue
                val y = editor.totalPaddingTop + layout.getLineBaseline(line) - editor.scrollY
                if (y > height + editor.lineHeight) break
                if (y >= 0) canvas.drawText(number.toString(), width - dp(4).toFloat(), y.toFloat(), paint)
                number++
            }
        }
    }
    numbers.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    editor.setOnScrollChangeListener { _, _, _, _, _ -> numbers.invalidate() }
    editor.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> numbers.invalidate() }
    editor.viewTreeObserver.addOnPreDrawListener { numbers.invalidateIfNeeded(editor); true }
    return numbers
}

/** Redraws the gutter only when the number of lines changed. */
private fun View.invalidateIfNeeded(editor: EditText) {
    if (tag != editor.lineCount) { tag = editor.lineCount; invalidate() }
}

private fun BrowserActivity.importScript(files: JSONObject, done: (String) -> Unit) {
    pick(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*"), BrowserActivity.REQUEST_OPEN) { uri ->
        val source = contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (out.size() + count > MAX_SOURCE) throw IOException("El archivo supera los 32 KB")
                out.write(buffer, 0, count)
            }
            out.toString("UTF-8")
        } ?: throw IOException("Archivo no disponible")
        val name = freeName(files, "importado")
        files.put(name, source)
        done(name)
        toast("Importado. Revísalo antes de ejecutarlo")
    }
}

private fun BrowserActivity.exportScript(name: String, source: String) {
    pick(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/javascript").putExtra(Intent.EXTRA_TITLE, name), BrowserActivity.REQUEST_CREATE) { uri ->
        contentResolver.openOutputStream(uri, "wt")?.use { it.write(source.toByteArray()) } ?: throw IOException("No se pudo abrir el archivo")
        toast("Exportado")
    }
}

@Suppress("DEPRECATION")
internal fun BrowserActivity.pick(intent: Intent, request: Int, use: (Uri) -> Unit) {
    documentResult = { _, uri -> if (uri != null) try { use(uri) } catch (e: Exception) { toast(e.message ?: "Error de archivo") } }
    try { startActivityForResult(intent.addCategory(Intent.CATEGORY_OPENABLE), request) } catch (_: ActivityNotFoundException) { documentResult = null; toast("No hay una app para elegir archivos") }
}
