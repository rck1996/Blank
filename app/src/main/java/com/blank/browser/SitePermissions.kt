package com.blank.browser

import android.Manifest
import android.app.Dialog
import android.content.pm.PackageManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.widget.LinearLayout
import java.net.URI

internal class SitePermissions(private val activity: BrowserActivity) {
    private data class Capability(val label: String, val permission: String)
    private class Prompt(val token: Any, val deny: () -> Unit) {
        var dialog: Dialog? = null
        var finish: (() -> Unit)? = null
        var canceled = false
    }
    private var pending: Prompt? = null

    fun request(tab: Tab, request: PermissionRequest) {
        val resources = request.resources.mapNotNull { resource ->
            val capability = when (resource) {
                PermissionRequest.RESOURCE_AUDIO_CAPTURE -> Capability("tu micrófono", Manifest.permission.RECORD_AUDIO)
                PermissionRequest.RESOURCE_VIDEO_CAPTURE -> Capability("tu cámara", Manifest.permission.CAMERA)
                else -> null
            }
            capability?.let { resource to it }
        }
        request(tab, request.origin.toString(), request, resources.map { it.second }, request::deny) { granted ->
            request.grant(resources.filter { it.second in granted }.map { it.first }.toTypedArray())
        }
    }

    fun geolocation(tab: Tab, rawOrigin: String, callback: GeolocationPermissions.Callback) {
        val capability = Capability("tu ubicación aproximada", Manifest.permission.ACCESS_COARSE_LOCATION)
        request(tab, rawOrigin, callback, listOf(capability), { callback.invoke(rawOrigin, false, false) }) {
            callback.invoke(rawOrigin, capability in it, false)
        }
    }

    private fun request(tab: Tab, rawOrigin: String, token: Any, capabilities: List<Capability>,
                        deny: () -> Unit, allow: (List<Capability>) -> Unit) {
        val origin = origin(rawOrigin)
        fun isCurrent() = origin != null && origin == origin(tab.url) &&
            activity.current === tab && activity.screen == Screen.PAGE && !activity.isFinishing
        if (!isCurrent() || capabilities.isEmpty() || pending != null) { deny(); return }
        val prompt = Prompt(token, deny)
        pending = prompt
        fun proceed(remember: Boolean) {
            prompt.finish = {
                pending = null
                val granted = capabilities.filter { activity.checkSelfPermission(it.permission) == PackageManager.PERMISSION_GRANTED }
                if (!isCurrent() || granted.isEmpty()) deny()
                else {
                    if (remember) {
                        val edit = activity.prefs.edit()
                        granted.forEach { edit.putBoolean("site-permission:$origin:${it.permission}", true) }
                        edit.apply()
                    }
                    allow(granted)
                }
            }
            val missing = capabilities.map { it.permission }.distinct()
                .filter { activity.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            if (missing.isEmpty()) prompt.finish?.invoke()
            else activity.requestPermissions(missing.toTypedArray(), REQUEST)
        }
        if (capabilities.all { activity.prefs.getBoolean("site-permission:$origin:${it.permission}", false) }) {
            proceed(false)
            return
        }
        prompt.dialog = activity.sheet("Permiso del sitio") { panel, dialog ->
            val message = "${origin!!.removePrefix("https://")} quiere usar ${capabilities.joinToString(" y ") { it.label }}."
            fun add(view: android.view.View, top: Int) =
                panel.addView(view, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = activity.dp(top) })
            add(activity.label(message, 14f, activity.palette.muted).apply { setPadding(activity.dp(8), 0, activity.dp(8), 0) }, 0)
            add(activity.button("Permitir una vez", true) { dialog.dismiss(); proceed(false) }, 16)
            add(activity.button("Permitir siempre en este sitio") { dialog.dismiss(); proceed(true) }, 8)
            add(activity.button("Denegar") { dialog.cancel() }, 8)
        }.apply { setOnCancelListener { cancel(token, notify = true) } }
    }

    fun cancel(token: Any? = null, notify: Boolean = false) {
        val previous = pending ?: return
        if (token != null && previous.token !== token) return
        if (previous.canceled) return
        previous.canceled = true
        // Keep the pending Android permission slot until the platform callback arrives.
        if (previous.finish != null) {
            previous.finish = {}
            if (notify) previous.deny()
            return
        }
        pending = null
        previous.dialog?.dismiss()
        if (notify) previous.deny()
    }

    fun onResult() {
        val finish = pending?.finish
        pending = null
        finish?.invoke()
    }

    fun reopenControls(tab: Tab) {
        val origin = origin(tab.url) ?: return
        val prefix = "site-permission:$origin:"
        val saved = activity.prefs.all.keys.filter { it.startsWith(prefix) }
        val labels = mapOf(Manifest.permission.CAMERA to "Cámara", Manifest.permission.RECORD_AUDIO to "Micrófono",
            Manifest.permission.ACCESS_COARSE_LOCATION to "Ubicación aproximada")
        val choices = saved.map { key ->
            BlankActivity.Option(R.drawable.ic_x, "Revocar ${labels[key.removePrefix(prefix)].orEmpty().lowercase()}") {
                activity.prefs.edit().remove(key).apply()
                tab.reload()
            }
        }.ifEmpty { listOf(BlankActivity.Option(R.drawable.ic_shield, "No hay permisos recordados") {}) }
        activity.menu("Permisos de $origin", choices)
    }

    companion object {
        const val REQUEST = 705
        private fun origin(raw: String?): String? = runCatching {
            val url = URI(raw.orEmpty())
            val host = url.host ?: return null
            if (url.scheme != "https" || url.userInfo != null || url.port !in -1..65535 || url.port == 0) return null
            "https://${host.lowercase()}" + if (url.port in listOf(-1, 443)) "" else ":${url.port}"
        }.getOrNull()
    }
}
