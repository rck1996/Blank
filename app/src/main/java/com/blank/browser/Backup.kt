package com.blank.browser

import android.content.Intent
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import org.json.JSONArray
import org.json.JSONObject

private const val BACKUP_LIMIT = 4 * 1024 * 1024
private val objectKeys = setOf("studio_files", "widgets_v2")
private val arrayKeys = setOf("bookmarks", "shortcuts", "widgets_order")
private val stringKeys = setOf("theme", "engine", "blank_search_endpoint", "note")
private val flagKeys = setOf("block", "show_note")

internal fun InputStream.readLimited(limit: Int): ByteArray {
    val result = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) return result.toByteArray()
        if (result.size() + count > limit) throw IOException("El archivo excede el límite permitido")
        result.write(buffer, 0, count)
    }
}

internal fun BrowserActivity.backupMenu() {
    val entries = mutableListOf(
        BlankActivity.Option(R.drawable.ic_download, "Exportar copia", "Favoritos, accesos, widgets, scripts y ajustes") { exportBackup() },
        BlankActivity.Option(R.drawable.ic_file_code, "Restaurar copia") { importBackup() }
    )
    if (prefs.contains("backup_site_scripts")) {
        entries += BlankActivity.Option(R.drawable.ic_code, "Activar reglas restauradas") {
            confirm("¿Activar los scripts de sitios?", "Revísalos en el archivo de copia antes de ejecutarlos en las páginas.", "Activar") {
                val pending = JSONObject(prefs.getString("backup_site_scripts", "{}") ?: "{}")
                val active = siteRules()
                pending.keys().forEach { host -> active.put(host, pending.getString(host)) }
                prefs.edit().putString("site_rules", active.toString()).remove("backup_site_scripts").apply()
                toast("Reglas activadas")
            }
        }
    }
    menu("Copia de seguridad", entries)
}

private fun BrowserActivity.exportBackup() {
    pick(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json")
        .putExtra(Intent.EXTRA_TITLE, "blank-backup.json"), BrowserActivity.REQUEST_CREATE) { target ->
        val data = JSONObject()
        for (key in objectKeys + arrayKeys + stringKeys + flagKeys) {
            prefs.all[key]?.let { data.put(key, it) }
        }
        val rules = siteRules()
        val pending = JSONObject(prefs.getString("backup_site_scripts", "{}") ?: "{}")
        pending.keys().forEach { if (!rules.has(it)) rules.put(it, pending.getString(it)) }
        data.put("site_rules", rules.toString())
        val bytes = JSONObject().put("format", "blank-android").put("version", 1).put("data", data)
            .toString().toByteArray(Charsets.UTF_8)
        if (bytes.size > BACKUP_LIMIT) throw IOException("La copia supera los 4 MB")
        contentResolver.openOutputStream(target, "wt")?.use { it.write(bytes) } ?: throw IOException("Archivo no disponible")
        toast("Copia exportada")
    }
}

private fun BrowserActivity.importBackup() {
    pick(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/json"), BrowserActivity.REQUEST_OPEN) { source ->
        val bytes = contentResolver.openInputStream(source)?.use { it.readLimited(BACKUP_LIMIT) }
            ?: throw IOException("Archivo no disponible")
        val backup = JSONObject(bytes.toString(Charsets.UTF_8))
        require(backup.optString("format") == "blank-android" && backup.optInt("version") == 1) { "Formato de copia no compatible" }
        val data = backup.getJSONObject("data")
        val restored = mutableMapOf<String, String>()
        for (key in objectKeys + arrayKeys + stringKeys) {
            if (!data.has(key)) continue
            val value = data.getString(key)
            restored[key] = when (key) {
                "widgets_v2" -> sanitizeWidgets(JSONObject(value)).toString()
                "studio_files" -> sanitizeScripts(JSONObject(value), 300).toString()
                "bookmarks", "shortcuts" -> sanitizeLinks(JSONArray(value), if (key == "shortcuts") MAX_SHORTCUTS else 1000).toString()
                "widgets_order" -> JSONArray(value).let { order ->
                    JSONArray((0 until order.length().coerceAtMost(MAX_WIDGETS)).map { order.getString(it).take(200) }).toString()
                }
                "theme" -> value.takeIf { it in listOf("system", "light", "dark") } ?: "system"
                "blank_search_endpoint" -> Address.blankSearchEndpoint(value) ?: ""
                else -> value.take(32_000)
            }
        }
        val rules = sanitizeScripts(JSONObject(data.optString("site_rules", "{}")), 300)
        val flags = flagKeys.filter(data::has).associateWith(data::getBoolean)
        confirm("¿Restaurar copia de blank.?",
            "Se reemplazarán los elementos incluidos. Al restaurar widgets se borran sus datos y credenciales anteriores. Los widgets y scripts de sitios restaurados requerirán activación.",
            "Restaurar") {
            val edit = prefs.edit()
            restored.forEach { (key, value) -> edit.putString(key, value) }
            flags.forEach { (key, value) -> edit.putBoolean(key, value) }
            if (rules.length() > 0) edit.putString("backup_site_scripts", rules.toString())
            if ("widgets_v2" in restored) prefs.all.keys.filter { it.startsWith("ext:") || it.startsWith("widget_last:") || it.startsWith("github_secret:") }.forEach(edit::remove)
            if (!edit.commit()) { toast("No se pudo guardar la copia"); return@confirm }
            bookmarks.reload()
            shortcuts.reload()
            shieldOn = prefs.getBoolean("block", true)
            shieldChanged()
            applyTheme()
            toast("Copia restaurada")
        }
    }
}

private fun sanitizeWidgets(data: JSONObject): JSONObject = JSONObject().apply {
    data.keys().asSequence().filter { it.length in 1..200 }.take(MAX_WIDGETS).forEach { id ->
        val value = data.getJSONObject(id)
        val entry = JSONObject().put("name", value.optString("name", id).take(80))
            .put("source", value.optString("source").take(32_000))
            .put("interval", value.optInt("interval").coerceIn(0, 3600))
            .put("restoredPaused", true)
        value.optString("size").takeIf(WIDGET_SIZES::containsKey)?.let { entry.put("size", it) }
        value.optJSONObject("settings")?.let { saved ->
            val settings = JSONObject()
            saved.keys().asSequence().filter { it.length <= 60 }.take(12).forEach { settings.put(it, saved.optString(it).take(MAX_SETTING)) }
            entry.put("settings", settings)
        }
        value.optString("host").takeIf { it in WidgetNetwork.hosts }?.let { entry.put("host", it) }
        value.optString("repo").takeIf(GitHubApi.repository::matches)?.let { entry.put("repo", it).put("networkRevoked", true) }
        put(id, entry)
    }
}

private fun sanitizeScripts(data: JSONObject, limit: Int): JSONObject = JSONObject().apply {
    data.keys().asSequence().filter { it.length in 1..253 }.take(limit).forEach { key ->
        val script = data.getString(key)
        if (script.length <= 32_000) put(key, script)
    }
}

private fun sanitizeLinks(data: JSONArray, limit: Int): JSONArray {
    val seen = mutableSetOf<String>()
    return JSONArray().apply {
        for (index in 0 until data.length()) {
            if (length() == limit) break
            val link = data.optJSONObject(index) ?: continue
            val url = link.optString("url")
            if (!url.startsWith("https://") || Address.host(url).isEmpty() || url.length > 4096 || !seen.add(url)) continue
            put(JSONObject().put("url", url).put("title", link.optString("title").take(256)).put("time", link.optLong("time")))
        }
    }
}
