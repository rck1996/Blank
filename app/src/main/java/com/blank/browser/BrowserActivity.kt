package com.blank.browser

import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.content.res.ColorStateList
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
 private val cream = 0xfff8f7f4.toInt()
 private val ink = 0xff252522.toInt()
 private val muted = 0xff73736b.toInt()
 private val surface = 0xffeeede8.toInt()
 private fun dp(n:Int) = (n * resources.displayMetrics.density + 0.5f).toInt()
 private fun shape(color:Int, radius:Int=12) = GradientDrawable().apply { setColor(color); cornerRadius=dp(radius).toFloat() }
 private fun title(t:CharSequence, size:Float, color:Int=ink) = TextView(this).apply { text=t; textSize=size; setTextColor(color); includeFontPadding=false }
 private fun action(t:String, description:String, run:()->Unit) = title(t,24f).apply { gravity=Gravity.CENTER; contentDescription=description; isClickable=true; isFocusable=true; setOnClickListener { run() } }
 private val orange = 0xffe45d32.toInt()
 private val prefs by lazy { getSharedPreferences("blank", MODE_PRIVATE) }
 override fun onCreate(savedInstanceState: Bundle?) {
  super.onCreate(savedInstanceState)
  root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(cream) }
  root.setOnApplyWindowInsetsListener { v, i -> v.setPadding(i.systemWindowInsetLeft,i.systemWindowInsetTop,i.systemWindowInsetRight,i.systemWindowInsetBottom); i }
  setContentView(root)
  window.statusBarColor=cream
  window.navigationBarColor=cream
  window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
  root.isFocusableInTouchMode=true
  body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
  root.addView(body, LinearLayout.LayoutParams(-1,0,1f))
  address = EditText(this).apply {
   isSingleLine=true; hint="Buscar o introducir URL"; textSize=14f; setTextColor(ink); setHintTextColor(muted)
   background=shape(surface); setPadding(dp(16),0,dp(16),0); imeOptions=EditorInfo.IME_ACTION_GO
   setOnEditorActionListener { _, _, _ -> navigate(text.toString()); (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(windowToken,0); clearFocus(); true }
  }
  root.addView(address,LinearLayout.LayoutParams(-1,dp(46)).apply { setMargins(dp(16),dp(6),dp(16),dp(4)) })
  val bar=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL; setPadding(dp(8),0,dp(8),0) }
  root.addView(bar,LinearLayout.LayoutParams(-1,dp(54)))
  fun nav(t:String,d:String,a:()->Unit) { bar.addView(action(t,d,a),LinearLayout.LayoutParams(0,-1,1f)) }
  nav("‹","Atrás") { if(web?.canGoBack()==true) web?.goBack() else home() }
  nav("›","Adelante") { web?.goForward() }
  nav("⌂","Inicio") { home() }
  nav("▢","Pestañas") { choose() }
  nav("⋮","Más") { AlertDialog.Builder(this).setItems(arrayOf("Privacidad","blank.studio","Nueva pestaña")) { _,i -> when(i) { 0->privacy(); 1->studio(); 2->{newTab();home()} } }.show() }
  home()
 }
 private fun button(parent: LinearLayout, title: String, action: () -> Unit) {
  parent.addView(this.action(title,title,action),LinearLayout.LayoutParams(0,dp(48),1f))
 }
 private fun label(title: String,size: Float) { body.addView(TextView(this).apply { text=title; textSize=size; setTextColor(0xff252522.toInt()); setPadding(20,20,20,20) }) }
 private fun home() {
  body.removeAllViews(); address.setText(""); root.requestFocus()
  val scroll=ScrollView(this).apply { isFillViewport=true }
  val page=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(24),dp(42),dp(24),dp(24)) }
  body.addView(scroll,LinearLayout.LayoutParams(-1,-1)); scroll.addView(page)
  fun add(v:View,top:Int=0,height:Int=-2) { page.addView(v,LinearLayout.LayoutParams(-1,if(height<0) height else dp(height)).apply { topMargin=dp(top) }) }
  val brand=android.text.SpannableString("blank.").apply { setSpan(android.text.style.ForegroundColorSpan(orange),5,6,0) }
  add(title(brand,52f).apply { typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL); letterSpacing=-0.06f })
  add(title("Internet, sin distracciones.",14f,muted),8)
  add(title("Buscar en la web",15f,muted).apply { background=shape(surface); gravity=Gravity.CENTER_VERTICAL; setPadding(dp(16),0,dp(16),0); setOnClickListener { address.requestFocus(); (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(address,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT) } },28,48)
  add(title("ACCESOS RÁPIDOS",11f,muted).apply { letterSpacing=0.12f },30)
  val shortcuts=LinearLayout(this)
  add(shortcuts,14)
  val names=listOf("Google","YouTube","GitHub","Añadir")
  val urls=listOf("https://google.com","https://youtube.com","https://github.com")
  names.forEachIndexed { i,n ->
   val item=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; gravity=Gravity.CENTER }
   val custom=prefs.getString("shortcut","") ?: ""
   val symbol=if(i==3 && custom.isNotEmpty()) "↗" else listOf("G","▷","⌘","+")[i]
   item.addView(action(symbol,n) { if(i<3) navigate(urls[i]) else if(custom.isNotEmpty()) navigate(custom) else {
    val field=EditText(this).apply { hint="URL" }
    AlertDialog.Builder(this).setTitle("Añadir acceso").setView(field).setPositiveButton("Guardar") { _,_-> prefs.edit().putString("shortcut",field.text.toString()).apply(); home() }.setNegativeButton("Cancelar",null).show()
   } }.apply { background=shape(surface,14) },LinearLayout.LayoutParams(dp(48),dp(48)))
   item.addView(title(if(i==3 && custom.isNotEmpty()) "Mi sitio" else n,11f).apply { gravity=Gravity.CENTER; setPadding(0,dp(8),0,0) })
   shortcuts.addView(item,LinearLayout.LayoutParams(0,-2,1f))
  }
  val shield=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; background=shape(surface,16); setPadding(dp(16),dp(16),dp(16),dp(16)); setOnClickListener { privacy() } }
  shield.addView(title(if(block) "Protección activa" else "Protección desactivada",13f,muted))
  shield.addView(title(blocked.get().toString(),30f).apply { setPadding(0,dp(6),0,0) })
  shield.addView(title("Anuncios bloqueados",12f,muted))
  add(shield,28)
  add(title("MIS WIDGETS",11f,muted).apply { letterSpacing=0.12f },28)
  if(prefs.getBoolean("show_note",false)) {
   add(EditText(this).apply { hint="Notas rápidas"; textSize=14f; background=shape(surface); setPadding(dp(12),dp(12),dp(12),dp(12)); setText(prefs.getString("note","")); addTextChangedListener(object:TextWatcher {
    override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
    override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) { prefs.edit().putString("note",s.toString()).apply() }
    override fun afterTextChanged(s:Editable?) {}
   }) },12)
  }
  add(title(if(prefs.getBoolean("show_note",false)) "− Quitar notas" else "+ Añadir widget",14f,muted).apply { gravity=Gravity.CENTER; background=shape(surface); setOnClickListener { prefs.edit().putBoolean("show_note",!prefs.getBoolean("show_note",false)).apply(); home() } },12,44)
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
