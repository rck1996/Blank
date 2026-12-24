package com.blank.browser

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.*
import android.widget.*
import android.text.TextWatcher
import android.text.Editable
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicInteger

class BrowserActivity : Activity() {
 private lateinit var root: LinearLayout
 private lateinit var body: LinearLayout
 private lateinit var address: EditText
 private val tabs = mutableListOf<WebView>()
 private var web: WebView? = null
 @Volatile private var block = true
 private val blocked = AtomicInteger()
 private val cream = 0xfff5f3ed.toInt()
 private val orange = 0xffe45d32.toInt()
 private val engines = linkedMapOf("DuckDuckGo" to "https://duckduckgo.com/?q=", "Brave Search" to "https://search.brave.com/search?q=", "Google" to "https://www.google.com/search?q=", "Startpage" to "https://www.startpage.com/sp/search?query=", "Bing" to "https://www.bing.com/search?q=")
 private fun dp(n:Int) = (n * resources.displayMetrics.density).toInt()
 private fun rounded(color:Int,radius:Int)=android.graphics.drawable.GradientDrawable().apply { setColor(color); cornerRadius=dp(radius).toFloat() }
 private val prefs by lazy { getSharedPreferences("blank", MODE_PRIVATE) }
 override fun onCreate(savedInstanceState: Bundle?) {
  super.onCreate(savedInstanceState)
  root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(cream) }
  root.setOnApplyWindowInsetsListener { v, i -> v.setPadding(i.systemWindowInsetLeft,i.systemWindowInsetTop,i.systemWindowInsetRight,i.systemWindowInsetBottom); i }
  setContentView(root)
  address = EditText(this).apply { isSingleLine = true; hint = "Buscar o introducir URL"; imeOptions = EditorInfo.IME_ACTION_GO; setOnEditorActionListener { _, _, _ -> navigate(text.toString()); true } }
  address.apply { textSize=15f; setPadding(dp(16),dp(12),dp(16),dp(12)); background=rounded(0xffffffff.toInt(),24) }
  root.addView(address,LinearLayout.LayoutParams(-1,dp(48)).apply { setMargins(dp(12),dp(8),dp(12),dp(8)) })
  body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
  root.addView(body, LinearLayout.LayoutParams(-1,0,1f))
  val bar = LinearLayout(this).apply { gravity=Gravity.CENTER; setPadding(dp(6),dp(4),dp(6),dp(4)); setBackgroundColor(0xffffffff.toInt()) }
  root.addView(bar)
  button(bar,"‹") { if(web?.canGoBack()==true) web?.goBack() else home() }
  button(bar,"Inicio") { home() }
  button(bar,"Pestañas") { choose() }
  button(bar,"Escudo") { privacy() }
  button(bar,"Más") { menu() }
  home()
 }
 private fun button(parent: LinearLayout, title: String, action: () -> Unit) {
  parent.addView(Button(this).apply { text=title; isAllCaps=false; setTextColor(0xff252522.toInt()); textSize=12f; minWidth=0; minimumWidth=0; setPadding(0,0,0,0); background=rounded(0xfff5f3ed.toInt(),16); setOnClickListener { action() } },LinearLayout.LayoutParams(0,dp(44),1f).apply { setMargins(dp(2),0,dp(2),0) })
 }
 private fun label(title: String,size: Float) { body.addView(TextView(this).apply { text=title; textSize=size; setTextColor(0xff252522.toInt()); setPadding(20,20,20,20) }) }
 private fun home() {
  body.removeAllViews(); address.setText(""); label("blank.",52f); label("Internet, sin distracciones.",16f); label("Buscar con "+prefs.getString("engine","DuckDuckGo"),14f); val shortcuts=LinearLayout(this); body.addView(shortcuts); button(shortcuts,"Favoritos") { library("bookmarks","Favoritos") }; button(shortcuts,"Historial") { library("history","Historial") }; button(shortcuts,"Ajustes") { settings() }; label("Anuncios bloqueados: "+blocked.get(),20f)
  body.addView(EditText(this).apply { hint="Notas rápidas"; setText(prefs.getString("note","")); addTextChangedListener(object:TextWatcher {
   override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
   override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) { prefs.edit().putString("note",s.toString()).apply() }
   override fun afterTextChanged(s:Editable?) {}
  }) })
 }
 private fun navigate(input:String) {
  val s=input.trim(); if(s.isEmpty()) return
  val url=when { s.startsWith("https://",true) -> s; Regex("[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}(/.*)?").matches(s) -> "https://"+s; else -> (engines[prefs.getString("engine","DuckDuckGo")] ?: engines.values.first())+android.net.Uri.encode(s) }
  if(web==null) newTab()
  show(); web?.loadUrl(url)
 }
 private fun newTab() {
  val w=WebView(this)
  w.settings.apply { javaScriptEnabled=true; domStorageEnabled=true; allowFileAccess=false; allowContentAccess=false }
  w.webViewClient=object:WebViewClient() {
   override fun shouldInterceptRequest(view:WebView,request:WebResourceRequest):WebResourceResponse? {
    val host=request.url.host ?: return null
    if(block && !request.isForMainFrame && listOf("doubleclick.net","googlesyndication.com","googleadservices.com","adnxs.com").any { host==it || host.endsWith("."+it) }) {
     blocked.incrementAndGet(); return WebResourceResponse("text/plain","UTF-8",ByteArrayInputStream(byteArrayOf()))
    }
    return null
   }
   override fun onPageFinished(view:WebView,url:String) { if(view===web) address.setText(url); if(url.startsWith("https://")) remember("history",url) }
  }
  tabs.add(w); web=w
 }
 private fun show() { body.removeAllViews(); web?.let { address.setText(it.url ?: ""); (it.parent as? ViewGroup)?.removeView(it); body.addView(it,LinearLayout.LayoutParams(-1,-1)) } }
 private fun choose() {
  val names=tabs.map { it.title ?: "Nueva pestaña" } + "+ Nueva pestaña"
  AlertDialog.Builder(this).setItems(names.toTypedArray()) { _, i -> if(i==tabs.size) newTab() else web=tabs[i]; show() }.show()
 }
 private fun entries(key:String):List<String> {
  val a=org.json.JSONArray(prefs.getString(key,"[]") ?: "[]")
  return (0 until a.length()).map { a.getString(it) }
 }
 private fun remember(key:String,url:String) {
  val items=(listOf(url)+entries(key).filter { it!=url }).take(200)
  prefs.edit().putString(key,org.json.JSONArray(items).toString()).apply()
 }
 private fun library(key:String,title:String) {
  val items=entries(key)
  AlertDialog.Builder(this).setTitle(title).setItems(items.toTypedArray()) { _,i -> navigate(items[i]) }.setNegativeButton("Cerrar",null).setNeutralButton("Limpiar") { _,_ -> prefs.edit().remove(key).apply() }.show()
 }
 private fun closeTab() {
  val w=web ?: return
  val index=tabs.indexOf(w)
  (w.parent as? ViewGroup)?.removeView(w); tabs.remove(w); w.destroy()
  web=tabs.getOrNull(index.coerceAtMost(tabs.lastIndex))
  if(web==null) home() else show()
 }
 private fun menu() {
  val items=arrayOf("Recargar","Avanzar","Cerrar pestaña","Guardar favorito","Favoritos","Historial","Compartir URL","Studio","Ajustes")
  AlertDialog.Builder(this).setItems(items) { _,i -> when(i) {
   0 -> web?.reload()
   1 -> web?.goForward()
   2 -> closeTab()
   3 -> web?.url?.let { remember("bookmarks",it); Toast.makeText(this,"Favorito guardado",Toast.LENGTH_SHORT).show() }
   4 -> library("bookmarks","Favoritos")
   5 -> library("history","Historial")
   6 -> web?.url?.let { startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).apply { type="text/plain"; putExtra(android.content.Intent.EXTRA_TEXT,it) },"Compartir")) }
   7 -> studio()
   8 -> settings()
  } }.show()
 }
 private fun settings() {
  body.removeAllViews(); label("Ajustes",30f); label("Motor de búsqueda",18f)
  val names=engines.keys.toList()
  val group=RadioGroup(this)
  names.forEach { name -> group.addView(RadioButton(this).apply { id=android.view.View.generateViewId(); text=name; isChecked=name==prefs.getString("engine","DuckDuckGo"); setOnClickListener { prefs.edit().putString("engine",name).apply() } }) }
  body.addView(group)
  val done=Button(this).apply { text="Volver al inicio"; setOnClickListener { home() } }; body.addView(done)
 }
 private fun privacy() {
  body.removeAllViews(); label("Privacidad",30f); label("Bloqueados: "+blocked.get(),20f)
  body.addView(Switch(this).apply { text="Bloquear dominios publicitarios"; isChecked=block; setOnCheckedChangeListener { _, checked -> block=checked } })
 }
 private fun studio() {
  body.removeAllViews(); label("blank.studio",30f); label("Editor local. Ejecución deshabilitada en alpha.",14f)
  val editor=EditText(this).apply { gravity=Gravity.TOP; setText(prefs.getString("script","// Mi script")) }
  body.addView(editor,LinearLayout.LayoutParams(-1,0,1f))
  body.addView(Button(this).apply { text="Guardar script"; setOnClickListener { prefs.edit().putString("script",editor.text.toString()).apply(); Toast.makeText(this@BrowserActivity,"Guardado",Toast.LENGTH_SHORT).show() } })
 }
 override fun onDestroy() { tabs.forEach { (it.parent as? ViewGroup)?.removeView(it); it.destroy() }; super.onDestroy() }
}
