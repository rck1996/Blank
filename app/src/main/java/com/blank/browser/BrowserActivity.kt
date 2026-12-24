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
 private lateinit var tabIcon: View
 private lateinit var backIcon: View
 private lateinit var forwardIcon: View
 private var showingHome=true
 private var overview=false
 private val previews=mutableMapOf<WebView,android.graphics.Bitmap>()
 private fun capture(w:WebView?) { if(w==null || w.width<=0 || w.height<=0 || w.parent==null) return; val scale=minOf(1f,320f/w.width,480f/w.height); val b=android.graphics.Bitmap.createBitmap(maxOf(1,(w.width*scale).toInt()),maxOf(1,(w.height*scale).toInt()),android.graphics.Bitmap.Config.RGB_565); val c=android.graphics.Canvas(b); c.scale(scale,scale); w.draw(c); previews.put(w,b) }
 private fun domain(url:String?) = try { android.net.Uri.parse(url ?: "").host ?: "" } catch(e:Exception) { "" }
 private fun syncAddress() { if(!address.hasFocus()) address.setText(if(showingHome || overview) "" else domain(web?.url)) }
 private fun refreshNav() { if(::tabIcon.isInitialized) { tabIcon.invalidate(); backIcon.alpha=if(!showingHome && web?.canGoBack()==true) 1f else .35f; forwardIcon.alpha=if(!showingHome && web?.canGoForward()==true) 1f else .35f } }
 private val tabs = mutableListOf<WebView>()
 private var web: WebView? = null
 @Volatile private var block = true
 private val blocked = AtomicInteger()
 private val dark get() = prefs.getBoolean("dark",false)
 private val cream get() = if(dark) 0xff181818.toInt() else 0xfff8f7f4.toInt()
 private val ink get() = if(dark) 0xfff4f3ee.toInt() else 0xff252522.toInt()
 private val muted get() = if(dark) 0xffb5b5ae.toInt() else 0xff73736b.toInt()
 private val surface get() = if(dark) 0xff292929.toInt() else 0xffeeede8.toInt()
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
  window.decorView.systemUiVisibility=if(dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
  root.isFocusableInTouchMode=true
  body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
  root.addView(body, LinearLayout.LayoutParams(-1,0,1f))
  address = EditText(this).apply {
   isSingleLine=true; hint="Buscar o introducir URL"; textSize=14f; setTextColor(ink); setHintTextColor(muted)
   background=shape(surface); setPadding(dp(16),0,dp(16),0); imeOptions=EditorInfo.IME_ACTION_GO
   setOnEditorActionListener { _, _, _ -> navigate(text.toString()); (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(windowToken,0); clearFocus(); true }
  }
  address.setOnFocusChangeListener { _,focused -> if(focused && !showingHome && !overview) { address.setText(web?.url ?: ""); address.selectAll() } else if(!focused) syncAddress() }
  root.addView(address,LinearLayout.LayoutParams(-1,dp(46)).apply { setMargins(dp(16),dp(6),dp(16),dp(4)) })
  root.addView(View(this).apply { setBackgroundColor(surface) },LinearLayout.LayoutParams(-1,dp(1)))
  val bar=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL; setPadding(dp(8),0,dp(8),0) }
  root.addView(bar,LinearLayout.LayoutParams(-1,dp(54)))
  fun nav(t:String,d:String,a:()->Unit):View {
   val v=object:View(this) {
    override fun onDraw(c:android.graphics.Canvas) {
     super.onDraw(c); c.save(); c.translate(width/2f-dp(12),height/2f-dp(12)); c.scale(dp(24)/24f,dp(24)/24f)
     val p=android.graphics.Paint(3).apply { color=ink; strokeWidth=1.7f; style=android.graphics.Paint.Style.STROKE; strokeCap=android.graphics.Paint.Cap.ROUND; strokeJoin=android.graphics.Paint.Join.ROUND }
     fun line(vararg xy:Float) { val path=android.graphics.Path(); path.moveTo(xy[0],xy[1]); for(i in 2 until xy.size step 2) path.lineTo(xy[i],xy[i+1]); c.drawPath(path,p) }
     when(t) {
      "back"-> { line(14f,5f,7f,12f,14f,19f); line(7f,12f,21f,12f) }
      "forward"-> { line(10f,5f,17f,12f,10f,19f); line(3f,12f,17f,12f) }
      "home"->line(3f,11f,12f,3f,21f,11f,21f,21f,15f,21f,15f,15f,9f,15f,9f,21f,3f,21f,3f,11f)
      "tabs"->{ c.drawRoundRect(3f,3f,21f,21f,4f,4f,p); p.style=android.graphics.Paint.Style.FILL; p.textSize=10f; p.textAlign=android.graphics.Paint.Align.CENTER; c.drawText(tabs.size.toString(),12f,15.5f,p) }
      else->{ p.style=android.graphics.Paint.Style.FILL; for(y in listOf(5f,12f,19f)) c.drawCircle(12f,y,1.5f,p) }
     }; c.restore()
    }
   }.apply { contentDescription=d; isFocusable=true; setOnClickListener { a() } }
   bar.addView(v,LinearLayout.LayoutParams(0,-1,1f)); return v
  }
  backIcon=nav("back","Atrás") { if(!showingHome && web?.canGoBack()==true) web?.goBack() else home() }
  forwardIcon=nav("forward","Adelante") { if(!showingHome) web?.goForward() }
  nav("home","Inicio") { home() }
  tabIcon=nav("tabs","Pestañas") { choose() }
  nav("more","Más") { AlertDialog.Builder(this).setItems(arrayOf("Privacidad","blank.studio","Nueva pestaña","Cerrar pestaña",if(dark) "Modo claro" else "Modo oscuro")) { _,i -> when(i) { 0->privacy(); 1->studio(); 2->{newTab();home()}; 3->closeTab(); 4->{prefs.edit().putBoolean("dark",!dark).apply(); recreate()} } }.show() }
  home()
 }
 private fun button(parent: LinearLayout, title: String, action: () -> Unit) {
  parent.addView(this.action(title,title,action),LinearLayout.LayoutParams(0,dp(48),1f))
 }
 private fun label(title: String,size: Float) { body.addView(TextView(this).apply { text=title; textSize=size; setTextColor(ink); setPadding(20,20,20,20) }) }
 private fun home() {
  if(!overview && !showingHome) capture(web); overview=false; address.visibility=View.VISIBLE; showingHome=true; body.removeAllViews(); address.setText(""); root.requestFocus(); refreshNav()
  val scroll=ScrollView(this).apply { isFillViewport=true }
  val page=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(24),dp(42),dp(24),dp(24)) }
  body.addView(scroll,LinearLayout.LayoutParams(-1,-1)); scroll.addView(page)
  fun add(v:View,top:Int=0,height:Int=-2) { page.addView(v,LinearLayout.LayoutParams(-1,if(height<0) height else dp(height)).apply { topMargin=dp(top) }) }
  val brand=android.text.SpannableString("blank.").apply { setSpan(android.text.style.ForegroundColorSpan(orange),5,6,0) }
  add(title(brand,52f).apply { typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL); letterSpacing=-0.06f })
  add(title("Internet, sin distracciones.",14f,muted),8)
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
  val shield=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL; background=shape(surface,16); setPadding(dp(16),dp(16),dp(16),dp(16)); setOnClickListener { privacy() } }
  val status=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
  status.addView(title(if(block) "● Protección activa" else "○ Protección desactivada",13f,muted))
  status.addView(title("Anuncios bloqueados",12f,muted).apply { setPadding(0,dp(6),0,0) })
  shield.addView(status,LinearLayout.LayoutParams(0,-2,1f))
  shield.addView(title(blocked.get().toString(),28f))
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
   override fun onPageFinished(view:WebView,url:String) { if(view===web && !showingHome && !overview) { syncAddress(); refreshNav() }
    if(block && (domain(url)=="duckduckgo.com" || domain(url)=="www.duckduckgo.com")) view.evaluateJavascript("(function(){function clean(){document.querySelectorAll(\u0027a,button\u0027).forEach(function(e){var t=(e.innerText||\u0027\u0027).trim();if(/^(Prueba el navegador DuckDuckGo|Try the DuckDuckGo Browser)$/i.test(t)){e.style.display=\u0027none\u0027;}});}clean();new MutationObserver(clean).observe(document.body,{childList:true,subtree:true});})()",null) }
  }
  tabs.add(w); web=w; refreshNav()
 }
 private fun show() { overview=false; address.visibility=View.VISIBLE; showingHome=false; body.removeAllViews(); web?.let { (it.parent as? ViewGroup)?.removeView(it); body.addView(it,LinearLayout.LayoutParams(-1,-1)); syncAddress() }; refreshNav() }
 private fun choose() {
  if(!overview && !showingHome) capture(web)
  overview=true; showingHome=true; root.requestFocus(); address.visibility=View.GONE; body.removeAllViews(); refreshNav()
  val panel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(20),dp(20),dp(20),dp(12)) }
  body.addView(panel,LinearLayout.LayoutParams(-1,-1))
  val header=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }
  header.addView(title("Pestañas",28f),LinearLayout.LayoutParams(0,-2,1f))
  header.addView(title(tabs.size.toString()+" abiertas",13f,muted))
  panel.addView(header)
  val scroll=ScrollView(this); val grid=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
  scroll.addView(grid); panel.addView(scroll,LinearLayout.LayoutParams(-1,0,1f).apply { topMargin=dp(20) })
  tabs.toList().chunked(2).forEach { pair ->
   val row=LinearLayout(this)
   pair.forEach { w ->
    val tile=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(2),dp(2),dp(2),dp(2)); background=shape(surface,14).apply { if(w===web) setStroke(dp(2),orange) } }
    val top=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL; setPadding(dp(8),0,dp(4),0) }
    top.addView(title(w.title ?: "Nueva pestaña",12f).apply { maxLines=1; ellipsize=android.text.TextUtils.TruncateAt.END },LinearLayout.LayoutParams(0,-2,1f))
    top.addView(action("×","Cerrar pestaña") { removeTab(w); choose() },LinearLayout.LayoutParams(dp(36),dp(40)))
    tile.addView(top)
    val preview=ImageView(this).apply { setBackgroundColor(cream); scaleType=ImageView.ScaleType.FIT_START; setImageBitmap(previews[w]); contentDescription="Vista previa"; setOnClickListener { web=w; if(w.url==null) home() else show() } }
    tile.addView(preview,LinearLayout.LayoutParams(-1,dp(190)))
    tile.addView(title(domain(w.url).ifEmpty { "blank." },11f,muted).apply { setPadding(dp(8),dp(10),dp(8),dp(10)); maxLines=1; setOnClickListener { web=w; if(w.url==null) home() else show() } })
    row.addView(tile,LinearLayout.LayoutParams(0,-2,1f).apply { setMargins(dp(4),0,dp(4),dp(12)) })
   }
   if(pair.size==1) row.addView(View(this),LinearLayout.LayoutParams(0,1,1f))
   grid.addView(row)
  }
  if(tabs.isEmpty()) grid.addView(title("No hay pestañas abiertas",16f,muted))
  val controls=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }
  controls.addView(action("×","Cerrar todas") { AlertDialog.Builder(this).setTitle("¿Cerrar todas las pestañas?").setPositiveButton("Cerrar") { _,_-> tabs.toList().forEach { removeTab(it) }; choose() }.setNegativeButton("Cancelar",null).show() },LinearLayout.LayoutParams(0,dp(52),1f))
  controls.addView(action("+","Nueva pestaña") { newTab(); home() }.apply { background=shape(ink,26); setTextColor(cream) },LinearLayout.LayoutParams(dp(52),dp(52)))
  controls.addView(action("✓","Volver") { if(web?.url==null) home() else show() },LinearLayout.LayoutParams(0,dp(52),1f))
  panel.addView(controls)
 }
 private fun removeTab(w:WebView) {
  (w.parent as? ViewGroup)?.removeView(w); tabs.remove(w); previews.remove(w); if(web===w) web=tabs.lastOrNull(); w.destroy(); refreshNav()
 }
 private fun closeTab() {
  web?.let { removeTab(it) }; if(web?.url==null) home() else show()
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
 override fun onBackPressed() { if(overview) { if(web?.url==null) home() else show(); return }; if(!showingHome && web?.canGoBack()==true) web?.goBack() else if(!showingHome) home() else super.onBackPressed() }
 override fun onDestroy() { tabs.forEach { (it.parent as? ViewGroup)?.removeView(it); it.destroy() }; super.onDestroy() }
}
