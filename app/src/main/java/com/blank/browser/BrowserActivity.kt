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
 private val prefs by lazy { getSharedPreferences("blank", MODE_PRIVATE) }
 override fun onCreate(savedInstanceState: Bundle?) {
  super.onCreate(savedInstanceState)
  root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(cream) }
  root.setOnApplyWindowInsetsListener { v, i -> v.setPadding(i.systemWindowInsetLeft,i.systemWindowInsetTop,i.systemWindowInsetRight,i.systemWindowInsetBottom); i }
  setContentView(root)
  address = EditText(this).apply { isSingleLine = true; hint = "Buscar o introducir URL"; imeOptions = EditorInfo.IME_ACTION_GO; setOnEditorActionListener { _, _, _ -> navigate(text.toString()); true } }
  root.addView(address)
  body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
  root.addView(body, LinearLayout.LayoutParams(-1,0,1f))
  val bar = LinearLayout(this)
  root.addView(bar)
  button(bar,"‹") { if(web?.canGoBack()==true) web?.goBack() else home() }
  button(bar,"Inicio") { home() }
  button(bar,"Tabs") { choose() }
  button(bar,"Escudo") { privacy() }
  button(bar,"Studio") { studio() }
  home()
 }
 private fun button(parent: LinearLayout, title: String, action: () -> Unit) {
  parent.addView(Button(this).apply { text=title; isAllCaps=false; setTextColor(orange); setOnClickListener { action() } },LinearLayout.LayoutParams(0,-2,1f))
 }
 private fun label(title: String,size: Float) { body.addView(TextView(this).apply { text=title; textSize=size; setTextColor(0xff252522.toInt()); setPadding(20,20,20,20) }) }
 private fun home() {
  body.removeAllViews(); address.setText(""); label("blank.",52f); label("Internet, sin distracciones.",16f); label("Anuncios bloqueados: "+blocked.get(),20f)
  body.addView(EditText(this).apply { hint="Notas rápidas"; setText(prefs.getString("note","")); addTextChangedListener(object:TextWatcher {
   override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
   override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) { prefs.edit().putString("note",s.toString()).apply() }
   override fun afterTextChanged(s:Editable?) {}
  }) })
 }
 private fun navigate(input:String) {
  val s=input.trim(); if(s.isEmpty()) return
  val url=when { s.startsWith("https://",true) -> s; Regex("[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}(/.*)?").matches(s) -> "https://"+s; else -> "https://duckduckgo.com/?q="+android.net.Uri.encode(s) }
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
   override fun onPageFinished(view:WebView,url:String) { if(view===web) address.setText(url) }
  }
  tabs.add(w); web=w
 }
 private fun show() { body.removeAllViews(); web?.let { (it.parent as? ViewGroup)?.removeView(it); body.addView(it,LinearLayout.LayoutParams(-1,-1)) } }
 private fun choose() {
  val names=tabs.map { it.title ?: "Nueva pestaña" } + "+ Nueva pestaña"
  AlertDialog.Builder(this).setItems(names.toTypedArray()) { _, i -> if(i==tabs.size) newTab() else web=tabs[i]; show() }.show()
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
