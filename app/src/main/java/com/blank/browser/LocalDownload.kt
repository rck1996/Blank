package com.blank.browser

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.util.Base64
import android.webkit.URLUtil
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import org.json.JSONObject
import org.json.JSONTokener

private const val FILE_LIMIT = 16 * 1024 * 1024
private const val CHUNK_BYTES = 48 * 1024

internal fun BrowserActivity.downloadGenerated(url: String, disposition: String?, mime: String?) {
    val tab = current ?: return
    val view = tab.view ?: return
    val document = view.url ?: return
    if (!document.startsWith("https://") || url.length > 250_000 || documentResult != null || transferringGenerated) {
        toast("No se puede leer esta descarga")
        return
    }
    transferringGenerated = true
    val slot = JSONObject.quote("blankFile_" + UUID.randomUUID().toString().replace("-", ""))
    val name = URLUtil.guessFileName("https://blank.invalid/archivo", disposition, mime)
    var temp: File? = null
    var output: FileOutputStream? = null
    var size = 0
    var offset = 0
    var finished = false
    fun attached() = current === tab && tab.view === view && view.url == document && !isFinishing
    fun end(message: String?) {
        if (finished) return
        finished = true
        transferringGenerated = false
        runCatching { output?.close() }
        temp?.delete()
        if (attached()) view.evaluateJavascript("delete window[$slot]", null)
        if (message != null && !isFinishing) toast(message)
    }
    fun save() {
        if (runCatching { output?.close() }.isFailure) { end("No se pudo preparar el archivo"); return }
        view.evaluateJavascript("delete window[$slot]", null)
        documentResult = { result, target ->
            val stored = result == Activity.RESULT_OK && target != null && runCatching {
                val file = checkNotNull(temp)
                val stream = contentResolver.openOutputStream(target, "wt") ?: error("Sin salida")
                stream.use { destination -> file.inputStream().use { it.copyTo(destination) } }
            }.isSuccess
            end(if (stored) "Archivo guardado" else if (target != null) "No se pudo guardar el archivo" else null)
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(mime?.substringBefore(';')?.takeIf { it.contains('/') } ?: "application/octet-stream")
                .putExtra(Intent.EXTRA_TITLE, name), BrowserActivity.REQUEST_CREATE)
        } catch (_: android.content.ActivityNotFoundException) {
            documentResult = null
            end("No hay un selector de archivos disponible")
        }
    }
    fun readChunk() {
        if (!attached()) { end("La página cambió durante la descarga"); return }
        if (offset == size) { save(); return }
        val expected = (size - offset).coerceAtMost(CHUNK_BYTES)
        view.evaluateJavascript("""
            (() => {
              const file = window[$slot];
              if (!file || !file.blob) return;
              file.chunk = null;
              const reader = new FileReader();
              reader.onload = () => file.chunk = String(reader.result).split(',')[1];
              reader.onerror = () => file.chunk = false;
              reader.readAsDataURL(file.blob.slice($offset, ${offset + expected}));
            })()
        """.trimIndent(), null)
        fun awaitChunk(attempt: Int) {
            if (!attached() || attempt > 100) { end("No se pudo leer el archivo"); return }
            view.evaluateJavascript("window[$slot]?.chunk ?? null") { raw ->
                val value = runCatching { JSONTokener(raw ?: "null").nextValue() }.getOrNull()
                when (value) {
                    is String -> {
                        val bytes = runCatching { Base64.decode(value, Base64.DEFAULT) }.getOrNull()
                        if (bytes == null || bytes.size != expected || runCatching { checkNotNull(output).write(bytes) }.isFailure) {
                            end("Archivo incompleto")
                        } else { offset += expected; readChunk() }
                    }
                    false -> end("No se pudo leer el archivo")
                    else -> view.postDelayed({ awaitChunk(attempt + 1) }, 30)
                }
            }
        }
        awaitChunk(0)
    }
    fun awaitFile(attempt: Int) {
        if (!attached() || attempt > 100) { end("El archivo ya no está disponible"); return }
        view.evaluateJavascript("window[$slot]?.state === 'ready' ? window[$slot].size : window[$slot]?.state ?? null") { raw ->
            val value = runCatching { JSONTokener(raw ?: "null").nextValue() }.getOrNull()
            when {
                value is Number && value.toLong() in 0L..FILE_LIMIT.toLong() -> {
                    size = value.toInt()
                    if (runCatching {
                        temp = File.createTempFile("blank-download-", ".tmp", cacheDir)
                        output = FileOutputStream(checkNotNull(temp))
                    }.isFailure) end("No se pudo preparar el archivo") else readChunk()
                }
                value == "large" -> end("El archivo generado supera los 16 MB")
                value == "error" -> end("La página no entregó el archivo")
                else -> view.postDelayed({ awaitFile(attempt + 1) }, 40)
            }
        }
    }
    val source = JSONObject.quote(url)
    view.evaluateJavascript("""
        (() => {
          const file = window[$slot] = {state: 'pending'};
          const u = new URL($source);
          if (u.protocol !== 'data:' && !(u.protocol === 'blob:' && u.origin === location.origin)) {
            file.state = 'error'; return;
          }
          fetch(u.href).then(r => r.blob()).then(blob => {
            if (blob.size > $FILE_LIMIT) { file.state = 'large'; return; }
            file.blob = blob; file.size = blob.size; file.state = 'ready';
          }).catch(() => file.state = 'error');
        })();
    """.trimIndent(), null)
    AlertDialog.Builder(this).setTitle("¿Guardar archivo generado?")
        .setMessage("$name · ${Address.displayHost(document)}")
        .setPositiveButton("Guardar") { _, _ -> awaitFile(0) }
        .setNegativeButton("Cancelar") { _, _ -> end(null) }
        .setOnCancelListener { end(null) }
        .show()
}
