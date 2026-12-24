package com.blank.browser

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.view.View
import android.widget.LinearLayout
import java.security.KeyStore
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

private fun githubKey(): SecretKey {
    val store = KeyStore.getInstance("AndroidKeyStore")
    store.load(null)
    (store.getKey("blank.github", null) as? SecretKey)?.let { return it }
    val generator = KeyGenerator.getInstance("AES", "AndroidKeyStore")
    generator.init(
        KeyGenParameterSpec.Builder("blank.github", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
    )
    return generator.generateKey()
}

private fun BrowserActivity.githubToken(repo: String): String? = try {
    prefs.getString("github_secret:$repo", null)?.split(":")?.let { parts ->
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, githubKey(), GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
        String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), Charsets.UTF_8)
    }
} catch (_: Exception) { null }

private fun BrowserActivity.configureGitHub(repo: String) {
    prompt("Acceso privado", listOf("Token de acceso" to ""), "Guardar", "Se cifra en este dispositivo y solo se usa para leer $repo en api.github.com.", secret = true) { (token) ->
        if (token.isEmpty() || token.length > 512 || token.any { it.isWhitespace() }) return@prompt "Token no válido"
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, githubKey())
            val encrypted = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(cipher.doFinal(token.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
            prefs.edit().putString("github_secret:$repo", encrypted).apply()
            home()
            null
        } catch (_: Exception) { "No se pudo guardar la credencial" }
    }
}

internal fun BrowserActivity.githubOptions(repo: String): List<BlankActivity.Option> {
    val count = prefs.getInt("github_count:$repo", 3)
    val options = mutableListOf(
        BlankActivity.Option(R.drawable.ic_history, "Ver historial en GitHub") { openInNewTab("https://github.com/$repo/actions") },
        BlankActivity.Option(R.drawable.ic_activity, if (count == 3) "Mostrar 5 ejecuciones" else "Mostrar 3 ejecuciones") {
            prefs.edit().putInt("github_count:$repo", if (count == 3) 5 else 3).apply()
            home()
        },
        BlankActivity.Option(R.drawable.ic_shield, "Configurar acceso privado") { configureGitHub(repo) }
    )
    if (prefs.contains("github_secret:$repo")) options += BlankActivity.Option(R.drawable.ic_x, "Eliminar token guardado") {
        prefs.edit().remove("github_secret:$repo").apply()
        home()
    }
    return options
}

private val finished = setOf("success", "failure", "cancelled", "timed_out")

internal fun BrowserActivity.attachGitHub(card: LinearLayout, repo: String) {
    if (!GitHubApi.repository.matches(repo)) return
    val rows = column()
    val status = label("Consultando…", 12f, palette.muted).apply { setPadding(0, dp(8), 0, 0); contentDescription = "Estado del monitor. Toca para actualizar" }
    card.addView(oneLine(label(repo, 13f, palette.muted)))
    card.addView(rows)
    card.addView(status)
    val previous = mutableMapOf<Long, String>()
    var busy = false

    fun draw(data: JSONObject) {
        val runs = data.getJSONArray("workflow_runs")
        rows.removeAllViews()
        for (index in 0 until minOf(runs.length(), prefs.getInt("github_count:$repo", 3))) {
            val run = runs.getJSONObject(index)
            val id = run.optLong("id")
            val state = run.optString("conclusion").takeUnless { it == "null" || it.isEmpty() } ?: run.optString("status")
            val before = previous.put(id, state)
            if (before != null && before != state && state in finished) toast("$repo · ${run.optString("name")} · $state")
            val (symbol, tint, words) = when (state) {
                "success" -> Triple(R.drawable.ic_check, palette.ink, "correcta")
                "failure", "timed_out" -> Triple(R.drawable.ic_x, palette.orange, "fallida")
                "cancelled" -> Triple(R.drawable.ic_x, palette.muted, "cancelada")
                else -> Triple(R.drawable.ic_clock, palette.muted, "en curso")
            }
            val date = try {
                DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault()).format(Instant.parse(run.optString("created_at")))
            } catch (_: Exception) { "" }
            val page = "https://github.com/$repo/actions/runs/$id"
            val artifacts = if (state == "success") iconButton(R.drawable.ic_download, "Ver APK y artefactos") { openInNewTab("$page#artifacts") }.apply { layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)) } else null
            rows.addView(listRow(symbol, "${run.optString("name")} #${run.optString("run_number")}", "$words · ${run.optString("head_branch")} · $date", tint, artifacts) { openInNewTab(page) }.apply { setPadding(0, dp(6), 0, dp(6)) })
        }
        status.text = if (runs.length() == 0) "Sin ejecuciones" else "Actualizado " + java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date())
    }

    val refresh = object : Runnable {
        override fun run() {
            card.removeCallbacks(this)
            if (!card.isAttachedToWindow || busy) return
            if (card.windowVisibility != View.VISIBLE) { card.postDelayed(this, 5000); return }
            busy = true
            status.text = "Consultando…"
            val again = this
            Thread {
                val result = runCatching { JSONObject(GitHubApi.get("https://api.github.com/repos/$repo/actions/runs?per_page=5", githubToken(repo))) }
                runOnUiThread {
                    busy = false
                    if (!card.isAttachedToWindow) return@runOnUiThread
                    result.mapCatching { draw(it) }.onFailure { status.text = "No disponible: ${it.message ?: "error"} · Toca para reintentar" }
                    card.postDelayed(again, 60_000)
                }
            }.start()
        }
    }
    status.setOnClickListener { refresh.run() }
    card.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { card.post(refresh) }
        override fun onViewDetachedFromWindow(v: View) { card.removeCallbacks(refresh) }
    })
}
