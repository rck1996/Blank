package com.blank.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.IOException
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject
import org.json.JSONTokener

/** Per-extension key/value storage behind blank.storage. */
internal interface WidgetStorage {
    fun read(key: String): String
    fun write(key: String, value: String): Boolean
}

internal class SavedStorage(private val prefs: SharedPreferences, id: String) : WidgetStorage {
    private val prefix = "ext:$id:"
    override fun read(key: String) = if (key.length > 100) "" else prefs.getString(prefix + key, "") ?: ""
    override fun write(key: String, value: String): Boolean {
        if (key.length > 100 || value.length > 8192) return false
        if (!prefs.contains(prefix + key) && prefs.all.keys.count { it.startsWith(prefix) } >= 32) return false
        prefs.edit().putString(prefix + key, value).apply()
        return true
    }
}

/** Used by the Studio preview, so trying a script never touches the data of an installed one. */
internal class TemporaryStorage : WidgetStorage {
    private val values = java.util.concurrent.ConcurrentHashMap<String, String>()
    override fun read(key: String) = values[key] ?: ""
    override fun write(key: String, value: String): Boolean {
        if (key.length > 100 || value.length > 8192 || (values.size >= 32 && !values.containsKey(key))) return false
        values[key] = value
        return true
    }
}

/**
 * Runs one extension in its own offscreen WebView with no network, files or DOM storage.
 * Home and Studio share it, so a preview behaves exactly like the installed widget.
 */
@SuppressLint("SetJavaScriptEnabled")
internal class WidgetRuntime(context: Context, source: String, private val storage: WidgetStorage, private val network: String, private val listener: Listener) {
    interface Listener {
        fun onReady(hasWidget: Boolean, name: String, interval: Int) {}
        fun onRender(value: Any)
        fun onError(message: String)
        fun onLog(message: String) {}
    }

    private val main = Handler(Looper.getMainLooper())
    private val requests = java.util.concurrent.Semaphore(2)
    private var view: WebView? = WebView(context)
    private var ready = false
    private val timeout = Runnable { if (view != null) listener.onError("Tiempo agotado") }

    init {
        view!!.apply {
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = false
                allowFileAccess = false
                allowContentAccess = false
                blockNetworkLoads = true
                javaScriptCanOpenWindowsAutomatically = false
            }
            addJavascriptInterface(Host(), "BlankHost")
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                override fun onPageFinished(view: WebView, url: String) {
                    if (ready || this@WidgetRuntime.view == null) return
                    ready = true
                    main.postDelayed(timeout, TIMEOUT)
                    view.evaluateJavascript(SETUP.replace("__SOURCE__", JSONObject.quote(source)), null)
                }
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    if (this@WidgetRuntime.view != null) { destroy(); listener.onError("El script se detuvo") }
                    return true
                }
            }
            loadDataWithBaseURL(null, PAGE, "text/html", "UTF-8", null)
        }
    }

    fun render() {
        if (!ready) return
        main.removeCallbacks(timeout)
        main.postDelayed(timeout, TIMEOUT)
        view?.evaluateJavascript("window.blankRender&&window.blankRender()", null)
    }

    fun event(id: String, value: Any) {
        if (id.length > 100) return
        val encoded = if (value is String) JSONObject.quote(value) else value.toString()
        view?.evaluateJavascript("window.blankEvent&&window.blankEvent(${JSONObject.quote(id)},$encoded)", null)
    }

    fun destroy() {
        main.removeCallbacksAndMessages(null)
        view?.destroy()
        view = null
    }

    private fun receive(type: String, payload: String) {
        if (view == null) return
        if (type == "log") return listener.onLog(payload.take(2000))
        main.removeCallbacks(timeout)
        try {
            when (type) {
                "ready" -> JSONTokener(payload).nextValue().let { it as JSONObject }.let {
                    listener.onReady(it.optBoolean("widget"), it.optString("name").take(60), it.optInt("interval").coerceIn(0, 3600))
                }
                "render" -> listener.onRender(JSONObject(payload).get("value"))
                "error" -> listener.onError(payload.take(500))
            }
        } catch (_: Exception) {
            listener.onError("Respuesta no válida")
        }
    }

    /** Called from the WebView's JavaScript thread. */
    private inner class Host {
        @JavascriptInterface fun read(key: String): String = storage.read(key)
        @JavascriptInterface fun write(key: String, value: String): Boolean = storage.write(key, value)
        @JavascriptInterface fun post(type: String, payload: String) {
            if (payload.length <= 200_000) main.post { receive(type, payload) }
            else main.post { receive("error", "Resultado demasiado grande") }
        }
        @JavascriptInterface fun fetch(id: String, url: String) {
            if (id.length > 30 || url.length > 4096) return
            if (network.isEmpty()) return answer(id, false, "Sin permiso de red")
            if (!requests.tryAcquire()) return answer(id, false, "Hay demasiadas solicitudes")
            Thread {
                try { answer(id, true, WidgetNetwork.get(url, network)) }
                catch (e: Exception) { answer(id, false, e.message ?: "Error de red") }
                finally { requests.release() }
            }.start()
        }
        private fun answer(id: String, ok: Boolean, body: String) {
            main.post { view?.evaluateJavascript("window.blankFetched(${JSONObject.quote(id)},$ok,${JSONObject.quote(body)})", null) }
        }
    }

    private companion object {
        const val TIMEOUT = 20_000L
        const val PAGE = "<html><head><meta http-equiv='Content-Security-Policy' content=\"default-src 'none'; script-src 'unsafe-eval'\"></head><body></body></html>"
        val SETUP = """
(function(){
  var widget=null,pending={},sequence=0;
  function show(x){if(typeof x==='string')return x;try{var s=JSON.stringify(x);return s===undefined?String(x):s;}catch(e){return String(x);}}
  function log(){BlankHost.post('log',Array.prototype.map.call(arguments,show).join(' '));}
  function fail(e){BlankHost.post('error',String(e));}
  var blank={
    ui:{
      text:function(t){return {type:'text',text:String(t)};},
      button:function(t,id){return {type:'button',text:String(t),id:id};},
      progress:function(t,v){return {type:'progress',text:String(t),value:v};},
      toggle:function(t,id,v){return {type:'toggle',text:String(t),id:id,value:!!v};},
      chart:function(t,v){return {type:'chart',text:String(t),values:v};},
      list:function(items){return {type:'list',items:items};}
    },
    widget:function(w){widget=w;},
    storage:{
      get:function(k){return BlankHost.read(String(k));},
      set:function(k,v){return BlankHost.write(String(k),String(v));}
    },
    fetch:function(url){return new Promise(function(ok,no){var id=String(++sequence);pending[id]={ok:ok,no:no};BlankHost.fetch(id,String(url));});}
  };
  window.blankFetched=function(id,ok,body){
    var p=pending[id];delete pending[id];if(!p)return;
    if(!ok)return p.no(new Error(body));
    try{p.ok(JSON.parse(body));}catch(e){p.no(e);}
  };
  window.blankRender=function(){
    if(!widget||typeof widget.render!=='function')return fail('blank.widget necesita una función render');
    return Promise.resolve().then(function(){return widget.render();}).then(function(v){BlankHost.post('render',JSON.stringify({value:v===undefined||v===null?'':v}));}).catch(fail);
  };
  window.blankEvent=function(id,value){
    return Promise.resolve().then(function(){if(widget&&widget.onEvent)return widget.onEvent(id,value);}).then(window.blankRender,fail);
  };
  try{
    new Function('blank','console',__SOURCE__)(blank,{log:log,info:log,warn:log,error:log});
    BlankHost.post('ready',JSON.stringify({widget:!!widget,name:widget&&widget.name?String(widget.name):'',interval:widget?Number(widget.interval)||0:0}));
  }catch(e){fail(e);}
})()
""".trim()
    }
}

internal object WidgetNetwork {
    private val publicPaths = mapOf("api.open-meteo.com" to "/v1/forecast", "en.wikipedia.org" to "/w/api.php")
    val hosts = listOf("api.github.com") + publicPaths.keys

    fun get(raw: String, allowed: String): String {
        if (allowed == "api.github.com") return GitHubApi.get(raw, null)
        val path = publicPaths[allowed] ?: throw IOException("Sin permiso de red")
        val uri = URI(raw)
        if (uri.scheme != "https" || uri.host != allowed || uri.port != -1 || uri.userInfo != null ||
            uri.rawPath != path || uri.rawFragment != null) throw IOException("URL no autorizada")
        return readPublicJson(uri, "application/json", null)
    }
}

/** The only endpoint extensions and the native monitor may read: a repository's Actions runs. */
internal object GitHubApi {
    private val path = Regex("/repos/[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+/actions/runs")
    val repository = Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")

    fun get(url: String, token: String?): String {
        val uri = URI(url)
        if (uri.scheme != "https" || uri.host != "api.github.com" || uri.port != -1 || uri.userInfo != null || !path.matches(uri.path)) throw IOException("URL no autorizada")
        return readPublicJson(uri, "application/vnd.github+json", token)
    }
}

private fun readPublicJson(uri: URI, accept: String, token: String?): String {
        val connection = uri.toURL().openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8000
            connection.readTimeout = 8000
            connection.setRequestProperty("User-Agent", "blank-browser")
            connection.setRequestProperty("Accept", accept)
            token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
            return connection.inputStream.bufferedReader().use { reader ->
                val buffer = CharArray(4096)
                val out = StringBuilder()
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    if (out.length + count > 500_000) throw IOException("Respuesta demasiado grande")
                    out.append(buffer, 0, count)
                }
                out.toString()
            }
        } finally {
            connection.disconnect()
        }
}
