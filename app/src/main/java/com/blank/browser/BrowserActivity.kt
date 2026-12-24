package com.blank.browser

import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.app.Dialog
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
 private lateinit var navBar: LinearLayout
 private lateinit var tabIcon: View
 private lateinit var backIcon: View
 private lateinit var forwardIcon: View
 private var showingHome=true
 private var overview=false
 private var studioRunner:WebView?=null
 private val widgetRunners=mutableListOf<WebView>()
 private fun stopWidgets() { widgetRunners.toList().forEach { it.destroy() }; widgetRunners.clear() }
 private fun widgetLibrary() = try { org.json.JSONObject(prefs.getString("widgets_v2","{}") ?: "{}") } catch(_:Exception) { org.json.JSONObject() }
 private var studioGeneration=0
 private fun stopStudio() { studioGeneration++; studioRunner?.destroy(); studioRunner=null }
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
  block=prefs.getBoolean("block",true)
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
  navBar=bar; root.addView(bar,LinearLayout.LayoutParams(-1,dp(54)))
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
  nav("more","Más") { options("blank.",listOf("Privacidad","blank.studio","Nueva pestaña","Cerrar pestaña",if(dark) "Modo claro" else "Modo oscuro")) { i -> when(i) { 0->privacy(); 1->studio(); 2->{newTab();home()}; 3->closeTab(); 4->{prefs.edit().putBoolean("dark",!dark).apply(); recreate()} } } }
  home()
  try { val saved=org.json.JSONArray(prefs.getString("session_urls","[]") ?: "[]"); for(i in 0 until saved.length()) { val url=saved.optString(i); if(url.startsWith("https://") || url.startsWith("http://")) { newTab(); web?.loadUrl(url) } }; val selected=prefs.getInt("session_selected",-1); if(selected in tabs.indices) web=tabs[selected]; refreshNav() } catch(_:Exception) {}
 }
 private fun sheet(heading:String, content:(LinearLayout,Dialog)->Unit) {
  val dialog=Dialog(this)
  val panel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; background=shape(cream,24); setPadding(dp(24),dp(24),dp(24),dp(16)) }
  panel.addView(title(heading,22f).apply { setPadding(0,0,0,dp(16)) })
  val scroll=ScrollView(this); val items=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
  scroll.addView(items); panel.addView(scroll,LinearLayout.LayoutParams(-1,-2))
  content(items,dialog)
  dialog.setContentView(panel); dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
  dialog.show(); dialog.window?.setLayout((resources.displayMetrics.widthPixels-dp(32)).coerceAtLeast(dp(200)),-2)
 }
 private fun sheetAction(panel:LinearLayout,name:String,accent:Boolean=false,run:()->Unit) {
  panel.addView(title(name,15f,if(accent) orange else ink).apply { gravity=Gravity.CENTER_VERTICAL; setPadding(dp(12),0,dp(12),0); background=shape(surface); setOnClickListener { run() } },LinearLayout.LayoutParams(-1,dp(48)).apply { bottomMargin=dp(6) })
 }
 private fun options(heading:String,names:List<String>,run:(Int)->Unit) { sheet(heading) { panel,d -> names.forEachIndexed { i,n -> sheetAction(panel,n) { d.dismiss(); run(i) } }; sheetAction(panel,"Cancelar") { d.dismiss() } } }
 private fun confirm(heading:String,positive:String,run:()->Unit) { sheet(heading) { panel,d -> sheetAction(panel,positive,true) { d.dismiss(); run() }; sheetAction(panel,"Cancelar") { d.dismiss() } } }
 private fun prompt(heading:String,hintText:String,run:(String)->Unit) { sheet(heading) { panel,d ->
  val field=EditText(this).apply { hint=hintText; setSingleLine(); textSize=15f; setTextColor(ink); setHintTextColor(muted); background=shape(surface); setPadding(dp(12),0,dp(12),0) }
  panel.addView(field,LinearLayout.LayoutParams(-1,dp(48)).apply { bottomMargin=dp(12) })
  sheetAction(panel,"Guardar",true) { val value=field.text.toString(); d.dismiss(); run(value) }; sheetAction(panel,"Cancelar") { d.dismiss() }
 } }
 private fun home() {
  stopWidgets(); stopStudio()
  if(!overview && !showingHome) capture(web); overview=false; navBar.visibility=View.VISIBLE; address.visibility=View.VISIBLE; showingHome=true; body.removeAllViews(); address.setText(""); root.requestFocus(); refreshNav()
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
    prompt("Añadir acceso","URL") { value -> prefs.edit().putString("shortcut",value).apply(); home() }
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
  add(title("+ Monitor GitHub Actions",14f,orange).apply { gravity=Gravity.CENTER; background=shape(surface); setOnClickListener { prompt("Repositorio público (usuario/repo)","rck1996/Blank") { repo -> if(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+").matches(repo)) { confirm("Permitir consultas HTTPS a api.github.com","Instalar") { val lib=widgetLibrary(); if(lib.length()<4 || lib.has("github:"+repo)) { lib.put("github:"+repo,org.json.JSONObject().put("name","GitHub Actions").put("repo",repo).put("interval",60)); prefs.edit().putString("widgets_v2",lib.toString()).apply(); home() } else android.widget.Toast.makeText(this@BrowserActivity,"Máximo de cuatro widgets",0).show() } } } } },12,44)
  add(title("Extensiones  ·  Gestionar",13f,muted).apply { gravity=Gravity.CENTER; setOnClickListener { options("Extensiones",listOf("Catálogo","Reglas por sitio")) { n -> if(n==0) extensionCatalog() else siteRules() } } },8,32)
  val library=widgetLibrary()
  library.keys().asSequence().toList().forEach { id ->
   val entry=library.optJSONObject(id) ?: return@forEach
   val card=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; background=shape(surface,16); setPadding(dp(16),dp(12),dp(16),dp(12)) }
   val header=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }
   header.addView(title(entry.optString("name",id),13f,muted),LinearLayout.LayoutParams(0,-2,1f))
   header.addView(action("⋯","Configurar extensión") { options("Configurar "+entry.optString("name",id),listOf("Cambiar intervalo","Revocar red","Borrar datos")) { choice ->
    val updated=widgetLibrary(); val item=updated.optJSONObject(id)
    if(item!=null) when(choice) {
     0 -> prompt("Intervalo en segundos","60") { raw -> raw.toIntOrNull()?.let { n -> item.put("interval",n.coerceIn(5,3600)); prefs.edit().putString("widgets_v2",updated.toString()).apply(); home() } }
     1 -> { item.remove("host"); if(item.has("repo")) item.put("networkRevoked",true); prefs.edit().putString("widgets_v2",updated.toString()).apply(); home() }
     2 -> confirm("¿Borrar datos de la extensión?","Borrar") { val edit=prefs.edit(); prefs.all.keys.filter { it.startsWith("ext:"+id+":") }.forEach { edit.remove(it) }; edit.apply(); home() }
    }
   } },LinearLayout.LayoutParams(dp(36),dp(36)))
   header.addView(action("×","Quitar widget") { confirm("¿Quitar widget?","Quitar") { val updated=widgetLibrary(); val removed=updated.optJSONObject(id); updated.remove(id); val edit=prefs.edit().putString("widgets_v2",updated.toString()); if(removed?.has("repo")==true) edit.remove("github_secret:"+removed.optString("repo")); prefs.all.keys.filter { it.startsWith("ext:"+id+":") }.forEach { edit.remove(it) }; edit.apply(); home() } },LinearLayout.LayoutParams(dp(36),dp(36)))
   card.addView(header)
   val value=title(entry.optString("value",""),22f).apply { maxLines=6 }
   card.addView(value); add(card,12)
   val interval=entry.optInt("interval",0)
   if(entry.has("repo")) { if(entry.optBoolean("networkRevoked")) value.text="Permiso de red revocado" else { card.removeView(value); attachGitHub(card,entry.optString("repo")) } } else if(interval>0) attachWidget(value,entry.optString("source"),interval.coerceIn(5,3600),entry.optString("host"),id)
  }
  if(library.length()==0) prefs.getString("studio_widget",null)?.let { value -> add(title(value,20f).apply { background=shape(surface); setPadding(dp(16),dp(16),dp(16),dp(16)); setOnLongClickListener { prefs.edit().remove("studio_widget").remove("studio_clock").apply(); home(); true } },12) }
  if(prefs.getBoolean("show_note",false)) {
   add(EditText(this).apply { hint="Notas rápidas"; textSize=14f; setTextColor(ink); setHintTextColor(muted); background=shape(surface); setPadding(dp(12),dp(12),dp(12),dp(12)); setText(prefs.getString("note","")); addTextChangedListener(object:TextWatcher {
    override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
    override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) { prefs.edit().putString("note",s.toString()).apply() }
    override fun afterTextChanged(s:Editable?) {}
   }) },12)
  }
  add(title(if(prefs.getBoolean("show_note",false)) "− Quitar notas" else "+ Añadir widget",14f,muted).apply { gravity=Gravity.CENTER; background=shape(surface); setOnClickListener { prefs.edit().putBoolean("show_note",!prefs.getBoolean("show_note",false)).apply(); home() } },12,44)
 }
 private fun siteRules() {
  val rules=org.json.JSONObject(prefs.getString("site_rules","{}") ?: "{}")
  val names=rules.keys().asSequence().toList()
  options("Scripts por dominio",listOf("+ Nueva regla")+names) { choice ->
   if(choice==0) prompt("Dominio exacto","example.com") { host ->
    val h=host.trim().lowercase()
    if(Regex("[a-z0-9.-]+").matches(h) && h.contains(".")) {
     val files=org.json.JSONObject(prefs.getString("studio_files","{}") ?: "{}"); val scripts=files.keys().asSequence().toList()
     options("Seleccionar script",scripts) { n -> confirm("Ejecutar JavaScript en "+h+". Puede leer y modificar la página y sus datos.","Autorizar") { rules.put(h,files.optString(scripts[n])); prefs.edit().putString("site_rules",rules.toString()).apply() } }
    }
   } else confirm("¿Desactivar regla para "+names[choice-1]+"?","Desactivar") { rules.remove(names[choice-1]); prefs.edit().putString("site_rules",rules.toString()).apply() }
  }
 }
 private fun extensionCatalog() {
  options("Catálogo local",listOf("Reloj digital","Progreso del día","GitHub Actions · API JavaScript","Contador interactivo")) { choice ->
   val id=listOf("clock","progress","github-js","counter")[choice]
   val name=listOf("Reloj digital","Progreso del día","GitHub Actions","Contador interactivo")[choice]
   val source=when(choice) {
    0 -> "blank.widget({render:()=>new Date().toLocaleTimeString()});"
    1 -> "blank.widget({render:()=>{const d=new Date();return ((d.getHours()*60+d.getMinutes())/1440*100).toFixed(1)+'%';}});"
    3 -> "let n=0;blank.widget({render:()=>({components:[blank.ui.text(String(n)),blank.ui.button(\"Sumar\",\"plus\"),blank.ui.button(\"Restar\",\"minus\"),blank.ui.progress(\"Progreso\",n)]}),onEvent:(id)=>{n+=id===\"plus\"?1:-1;}});"
    else -> "blank.widget({render:async()=>{const d=await blank.fetch('https://api.github.com/repos/rck1996/Blank/actions/runs?per_page=5');return d.workflow_runs.map(r=>({title:r.name,status:r.conclusion||r.status}));}});"
   }
   confirm(if(choice==2) "Permitir lectura de ejecuciones públicas en api.github.com" else "Instalar "+name,"Instalar") {
    val lib=widgetLibrary()
    if(lib.length()>=4 && !lib.has(id)) android.widget.Toast.makeText(this,"Máximo de cuatro widgets",0).show()
    else { lib.put(id,org.json.JSONObject().put("name",name).put("source",source).put("interval",if(choice==0) 5 else 60).put("host",if(choice==2) "api.github.com" else "")); prefs.edit().putString("widgets_v2",lib.toString()).apply(); home() }
   }
  }
 }
 private fun githubKey():javax.crypto.SecretKey {
  val store=java.security.KeyStore.getInstance("AndroidKeyStore"); store.load(null)
  val existing=store.getKey("blank.github",null) as? javax.crypto.SecretKey
  if(existing!=null) return existing
  val generator=javax.crypto.KeyGenerator.getInstance("AES","AndroidKeyStore")
  generator.init(android.security.keystore.KeyGenParameterSpec.Builder("blank.github",android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT).setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE).build())
  return generator.generateKey()
 }
 private fun githubToken(repo:String):String? {
  return try {
   val stored=prefs.getString("github_secret:"+repo,null) ?: return null
   val parts=stored.split(":"); val cipher=javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
   cipher.init(javax.crypto.Cipher.DECRYPT_MODE,githubKey(),javax.crypto.spec.GCMParameterSpec(128,android.util.Base64.decode(parts[0],2)))
   String(cipher.doFinal(android.util.Base64.decode(parts[1],2)),Charsets.UTF_8)
  } catch(_:Exception) { null }
 }
 private fun configureGitHub(repo:String) {
  sheet("Credencial GitHub · "+repo) { panel,d ->
   val field=EditText(this).apply { hint="Token de acceso"; inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD; setTextColor(ink); setHintTextColor(muted) }
   panel.addView(field)
   sheetAction(panel,"Guardar token",true) {
    try {
     val token=field.text.toString().trim()
     require(token.isNotEmpty() && token.length<=512 && token.none { it.isWhitespace() })
     val cipher=javax.crypto.Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(javax.crypto.Cipher.ENCRYPT_MODE,githubKey())
     val encrypted=android.util.Base64.encodeToString(cipher.iv,2)+":"+android.util.Base64.encodeToString(cipher.doFinal(token.toByteArray(Charsets.UTF_8)),2)
     prefs.edit().putString("github_secret:"+repo,encrypted).apply(); field.text.clear(); d.dismiss(); home()
    } catch(_:Exception) { field.error="No se pudo guardar la credencial" }
   }
   sheetAction(panel,"Eliminar token") { prefs.edit().remove("github_secret:"+repo).apply(); field.text.clear(); d.dismiss(); home() }
   sheetAction(panel,"Cancelar") { field.text.clear(); d.dismiss() }
  }
 }
 private fun attachGitHub(card:LinearLayout,repo:String) {
  if(!Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+").matches(repo)) return
  val rows=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
  val repoRow=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }; repoRow.addView(title(repo,13f,muted),LinearLayout.LayoutParams(0,-2,1f)); repoRow.addView(action("⋯","Opciones GitHub") { options("GitHub Actions",listOf("Configurar acceso privado","Ver historial","Mostrar 3 ejecuciones","Mostrar 5 ejecuciones")) { n -> when(n) { 0 -> configureGitHub(repo); 1 -> { newTab(); web?.loadUrl("https://github.com/"+repo+"/actions"); show() }; else -> { prefs.edit().putInt("github_count:"+repo,if(n==2) 3 else 5).apply(); home() } } } },LinearLayout.LayoutParams(dp(36),dp(32))); card.addView(repoRow); card.addView(rows)
  val status=title("Consultando…",12f,muted); card.addView(status)
  var busy=false
  var initialized=false
  val previous=mutableMapOf<Long,String>()
  val refresh=object:Runnable { override fun run() {
   if(!card.isAttachedToWindow) return
   if(busy) return
   if(!card.isShown) { card.postDelayed(this,2000); return }
   busy=true; status.text="Consultando…"
   Thread {
    var connection:javax.net.ssl.HttpsURLConnection?=null
    try {
     val c=java.net.URL("https://api.github.com/repos/"+repo+"/actions/runs?per_page=5").openConnection() as javax.net.ssl.HttpsURLConnection
     connection=c; c.instanceFollowRedirects=false; c.connectTimeout=8000; c.readTimeout=8000
     c.setRequestProperty("Accept","application/vnd.github+json"); c.setRequestProperty("User-Agent","blank-browser"); githubToken(repo)?.let { c.setRequestProperty("Authorization","Bearer "+it) }
     if(c.responseCode!=200) throw java.io.IOException("HTTP "+c.responseCode)
     val data=c.inputStream.bufferedReader().use { reader -> val buf=CharArray(4096); val out=StringBuilder(); while(true) { val n=reader.read(buf); if(n<0) break; if(out.length+n>500000) throw java.io.IOException("Respuesta demasiado grande"); out.append(buf,0,n) }; out.toString() }
     val runs=org.json.JSONObject(data).getJSONArray("workflow_runs")
     runOnUiThread {
      if(card.isAttachedToWindow) {
       rows.removeAllViews()
       for(j in 0 until minOf(runs.length(),prefs.getInt("github_count:"+repo,3))) {
        val run=runs.getJSONObject(j); val state=run.optString("conclusion").takeUnless { it=="null" || it.isEmpty() } ?: run.optString("status")
        val color=when(state) { "success" -> 0xff54865b.toInt(); "failure","cancelled" -> 0xffc64e43.toInt(); else -> orange }
        val line=LinearLayout(this@BrowserActivity).apply { gravity=Gravity.CENTER_VERTICAL; setPadding(0,dp(6),0,dp(6)) }
        val id=run.optLong("id")
        if(initialized && previous[id]!=null && previous[id]!=state && state in listOf("success","failure","cancelled","timed_out")) Toast.makeText(this@BrowserActivity,repo+" · "+run.optString("name")+" · "+state,Toast.LENGTH_LONG).show()
        previous[id]=state
        line.addView(title(when(state) { "success" -> "✓"; "failure","cancelled" -> "×"; else -> "◷" },20f,color).apply { gravity=Gravity.CENTER },LinearLayout.LayoutParams(dp(28),dp(40)))
        val details=LinearLayout(this@BrowserActivity).apply { orientation=LinearLayout.VERTICAL }
        details.addView(title(run.optString("name")+" #"+run.optString("run_number"),14f))
        val date=run.optString("created_at").replace("T"," ").take(16)
        details.addView(title(run.optString("head_branch")+" · "+date,11f,muted))
        line.addView(details,LinearLayout.LayoutParams(0,-2,1f))
        if(state=="success") line.addView(action("↓","Ver APK y artefactos") { newTab(); web?.loadUrl("https://github.com/"+repo+"/actions/runs/"+id+"#artifacts"); show() },LinearLayout.LayoutParams(dp(36),dp(40)))
        details.setOnClickListener { if(id>0) { newTab(); web?.loadUrl("https://github.com/"+repo+"/actions/runs/"+id); show() } }
        rows.addView(line)
       }
       initialized=true; previous.keys.retainAll((0 until runs.length()).map { runs.getJSONObject(it).optLong("id") }.toSet())
       status.text=if(runs.length()==0) "Sin ejecuciones" else "Actualizado "+java.text.DateFormat.getTimeInstance().format(java.util.Date())
      }
     }
    } catch(e:Exception) { runOnUiThread { if(card.isAttachedToWindow) status.text="No disponible: "+(e.message ?: "Error")+" · Toca para reintentar" } }
    finally { connection?.disconnect(); runOnUiThread { busy=false; if(card.isAttachedToWindow) card.postDelayed(this,60000) } }
   }.start()
  } }
  status.setOnClickListener { card.removeCallbacks(refresh); card.post(refresh) }
  status.contentDescription="Estado del monitor. Toca para actualizar"
  card.addOnAttachStateChangeListener(object:View.OnAttachStateChangeListener { override fun onViewAttachedToWindow(v:View) { card.removeCallbacks(refresh); card.post(refresh) }; override fun onViewDetachedFromWindow(v:View) { card.removeCallbacks(refresh) } })
  if(card.isAttachedToWindow) card.post(refresh)
 }
 private fun renderComponents(target:TextView,model:org.json.JSONObject,runner:WebView) {
  val parent=target.parent as? LinearLayout ?: return
  val key="blank_components"
  val panel=parent.findViewWithTag<LinearLayout>(key) ?: LinearLayout(this).apply { tag=key; orientation=LinearLayout.VERTICAL; parent.addView(this) }
  target.text=""; panel.removeAllViews()
  val components=model.optJSONArray("components") ?: return
  fun event(id:String,value:Any) {
   if(!widgetRunners.contains(runner) || id.length>100) return
   val payload=org.json.JSONObject.quote(id)+","+org.json.JSONObject.wrap(value).let { if(it is String) org.json.JSONObject.quote(it) else it.toString() }
   runner.evaluateJavascript("window.blankEvent("+payload+")",null)
  }
  for(i in 0 until minOf(components.length(),20)) {
   val item=components.optJSONObject(i) ?: continue
   val label=item.optString("text").take(300); val id=item.optString("id")
   when(item.optString("type")) {
    "button" -> panel.addView(title(label,15f,orange).apply { gravity=Gravity.CENTER; background=shape(cream); setPadding(dp(12),dp(12),dp(12),dp(12)); setOnClickListener { event(id,true) } })
    "toggle" -> panel.addView(CheckBox(this).apply { text=label; setTextColor(ink); isChecked=item.optBoolean("value"); setOnCheckedChangeListener { _,checked -> event(id,checked) } })
    "progress" -> { panel.addView(title(label,13f)); panel.addView(ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply { max=100; progress=item.optInt("value").coerceIn(0,100) }) }
    "chart" -> {
     panel.addView(title(label,13f))
     val values=item.optJSONArray("values") ?: continue
     val bars=LinearLayout(this).apply { gravity=Gravity.BOTTOM; orientation=LinearLayout.HORIZONTAL }
     for(j in 0 until minOf(values.length(),20)) {
      val n=values.optDouble(j,0.0).coerceIn(0.0,100.0)
      bars.addView(View(this).apply { background=shape(orange,3) },LinearLayout.LayoutParams(0,dp(maxOf(2,n.toInt())),1f).apply { setMargins(dp(2),0,dp(2),0) })
     }
     panel.addView(bars,LinearLayout.LayoutParams(-1,dp(104)))
    }
    else -> panel.addView(title(label,15f))
   }
  }
 }
 private fun attachWidget(target:TextView,source:String,seconds:Int,host:String="",extensionId:String="") {
  if(widgetRunners.size>=4 || source.length>32000) return
  val runner=WebView(this); widgetRunners.add(runner)
  runner.settings.apply { javaScriptEnabled=true; domStorageEnabled=false; allowFileAccess=false; allowContentAccess=false; blockNetworkLoads=true; javaScriptCanOpenWindowsAutomatically=false }
  val code=org.json.JSONObject.quote(source)
  runner.addJavascriptInterface(object {
   @android.webkit.JavascriptInterface fun read(key:String):String { if(key.length>100) return ""; return prefs.getString("ext:"+extensionId+":"+key,"") ?: "" }
   @android.webkit.JavascriptInterface fun write(key:String,value:String):Boolean { if(key.length>100 || value.length>8192 || extensionId.isEmpty()) return false; val prefix="ext:"+extensionId+":"; if(!prefs.contains(prefix+key) && prefs.all.keys.count { it.startsWith(prefix) }>=32) return false; prefs.edit().putString(prefix+key,value).apply(); return true }
  },"BlankStorage")
  if(host=="api.github.com") runner.addJavascriptInterface(object {
   @android.webkit.JavascriptInterface fun get(url:String):String {
    var c:javax.net.ssl.HttpsURLConnection?=null
    try {
     val u=java.net.URI(url)
     if(u.scheme!="https" || u.host!="api.github.com" || u.port!=-1 || u.userInfo!=null || !Regex("/repos/[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+/actions/runs").matches(u.path)) throw java.io.IOException("URL no autorizada")
     c=u.toURL().openConnection() as javax.net.ssl.HttpsURLConnection
     c.instanceFollowRedirects=false; c.connectTimeout=8000; c.readTimeout=8000; c.setRequestProperty("User-Agent","blank-browser"); c.setRequestProperty("Accept","application/vnd.github+json")
     if(c.responseCode!=200) throw java.io.IOException("HTTP "+c.responseCode)
     val result=c.inputStream.bufferedReader().use { reader -> val buf=CharArray(4096); val out=StringBuilder(); while(true) { val n=reader.read(buf); if(n<0) break; if(out.length+n>500000) throw java.io.IOException("Respuesta demasiado grande"); out.append(buf,0,n) }; out.toString() }
     return org.json.JSONObject().put("ok",true).put("body",result).toString()
    } catch(e:Exception) { return org.json.JSONObject().put("ok",false).put("error",e.message ?: "Error").toString() } finally { c?.disconnect() }
   }
  },"BlankNetwork")
  val setup="(function(){try{var w=null;var blank={ui:{text:function(t){return {type:'text',text:t};},button:function(t,id){return {type:'button',text:t,id:id};},progress:function(t,v){return {type:'progress',text:t,value:v};},toggle:function(t,id,v){return {type:'toggle',text:t,id:id,value:v};},chart:function(t,v){return {type:'chart',text:t,values:v};}},widget:function(x){w=x;},storage:{get:function(k){return BlankStorage.read(String(k));},set:function(k,v){return BlankStorage.write(String(k),String(v));}},fetch:async function(url){if(typeof BlankNetwork===\'undefined\')throw Error(\'Sin permiso de red\');var r=JSON.parse(BlankNetwork.get(String(url)));if(!r.ok)throw Error(r.error);return JSON.parse(r.body);}};new Function('blank',"+code+")(blank);window.blankEvent=function(id,value){return Promise.resolve().then(function(){if(w.onEvent)return w.onEvent(id,value);}).catch(function(){});};window.blankResult=null;window.blankRender=function(){window.blankResult=null;Promise.resolve().then(function(){return w.render();}).then(function(v){window.blankResult=JSON.stringify(v);},function(e){window.blankResult=JSON.stringify('Error: '+String(e));});};return !!w;}catch(e){return false;}})()"
  val tick=object:Runnable { override fun run() {
   if(!widgetRunners.contains(runner) || !target.isAttachedToWindow) return
   if(!target.isShown) { target.postDelayed(this,seconds*1000L); return }
   val next=this
   runner.evaluateJavascript("window.blankRender()") {
    var attempts=0
    val poll=object:Runnable { override fun run() {
     if(!widgetRunners.contains(runner) || !target.isAttachedToWindow) return
     runner.evaluateJavascript("window.blankResult") { raw ->
      if(widgetRunners.contains(runner)) {
       if(raw=="null" && attempts++<40) target.postDelayed(this,250)
       else { try { val decoded=org.json.JSONTokener(raw).nextValue() as? String ?: throw java.io.IOException("Tiempo agotado"); val value=org.json.JSONTokener(decoded).nextValue(); if(value is org.json.JSONObject && value.has("components")) renderComponents(target,value,runner) else target.text=if(value is org.json.JSONArray) (0 until minOf(value.length(),5)).joinToString("\n") { j -> val item=value.optJSONObject(j); if(item!=null) item.optString("title")+" · "+item.optString("status") else value.optString(j) } else value.toString().take(1000) } catch(_:Exception) { target.text="Error o tiempo agotado" }; target.postDelayed(next,seconds*1000L) }
      }
     }
    } }; target.post(poll)
   }
  } }
  runner.webViewClient=object:WebViewClient() {
   override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest)=true
   override fun onPageFinished(view:WebView,url:String) { if(widgetRunners.contains(runner)) view.evaluateJavascript(setup) { result -> if(widgetRunners.contains(runner)) { if(result=="true") target.post(tick) else target.text="Error de inicialización" } } }
  }
  runner.loadDataWithBaseURL(null,"<html><head><meta http-equiv='Content-Security-Policy' content=\"default-src 'none'; script-src 'unsafe-eval'\"></head><body></body></html>","text/html","UTF-8",null)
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
   override fun onPageFinished(view:WebView,url:String) { if(url.startsWith("https://") && view.url==url) { val rules=org.json.JSONObject(prefs.getString("site_rules","{}") ?: "{}"); val script=rules.optString(domain(url).lowercase()); if(script.isNotEmpty()) view.evaluateJavascript("(function(){"+script+"\\n})()",null) }; if(view===web && !showingHome && !overview) { syncAddress(); refreshNav() }
    if(block && (domain(url)=="duckduckgo.com" || domain(url)=="www.duckduckgo.com")) view.evaluateJavascript("(function(){function clean(){document.querySelectorAll(\u0027a,button\u0027).forEach(function(e){var t=(e.innerText||\u0027\u0027).trim();if(/^(Prueba el navegador DuckDuckGo|Try the DuckDuckGo Browser)$/i.test(t)){e.style.display=\u0027none\u0027;}});}clean();new MutationObserver(clean).observe(document.body,{childList:true,subtree:true});})()",null) }
  }
  tabs.add(w); web=w; refreshNav()
 }
 private fun show() { stopWidgets(); stopStudio(); overview=false; navBar.visibility=View.VISIBLE; address.visibility=View.VISIBLE; showingHome=false; body.removeAllViews(); web?.let { (it.parent as? ViewGroup)?.removeView(it); body.addView(it,LinearLayout.LayoutParams(-1,-1)); syncAddress() }; refreshNav() }
 private fun choose() {
  stopWidgets(); stopStudio()
  if(!overview && !showingHome) capture(web)
  overview=true; navBar.visibility=View.GONE; showingHome=true; root.requestFocus(); address.visibility=View.GONE; body.removeAllViews(); refreshNav()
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
    w.favicon?.let { icon -> top.addView(ImageView(this).apply { setImageBitmap(icon); contentDescription="Icono del sitio" },LinearLayout.LayoutParams(dp(18),dp(18)).apply { rightMargin=dp(6) }) }
    top.addView(title(w.title ?: "Nueva pestaña",12f).apply { maxLines=1; ellipsize=android.text.TextUtils.TruncateAt.END },LinearLayout.LayoutParams(0,-2,1f))
    top.addView(action("×","Cerrar pestaña") { removeTab(w); choose() },LinearLayout.LayoutParams(dp(36),dp(40)))
    tile.addView(top)
    val preview=ImageView(this).apply { setBackgroundColor(cream); scaleType=ImageView.ScaleType.CENTER_CROP; setImageBitmap(previews[w]); contentDescription="Vista previa"; setOnClickListener { web=w; if(w.url==null) home() else show() } }
    var startX=0f; var startY=0f
    preview.setOnTouchListener { v,event -> when(event.actionMasked) { android.view.MotionEvent.ACTION_DOWN -> { startX=event.x; startY=event.y; true }; android.view.MotionEvent.ACTION_UP -> { val dx=event.x-startX; val dy=event.y-startY; if(kotlin.math.abs(dx)>dp(65) && kotlin.math.abs(dx)>kotlin.math.abs(dy)) { removeTab(w); choose() } else if(kotlin.math.abs(dx)<dp(12) && kotlin.math.abs(dy)<dp(12)) v.performClick(); true }; else -> true } }
    tile.addView(preview,LinearLayout.LayoutParams(-1,dp(190)))
    tile.addView(title(domain(w.url).ifEmpty { "blank." },11f,muted).apply { setPadding(dp(8),dp(10),dp(8),dp(10)); maxLines=1; setOnClickListener { web=w; if(w.url==null) home() else show() } })
    row.addView(tile,LinearLayout.LayoutParams(0,-2,1f).apply { setMargins(dp(4),0,dp(4),dp(12)) })
   }
   if(pair.size==1) row.addView(View(this),LinearLayout.LayoutParams(0,1,1f))
   grid.addView(row)
  }
  if(tabs.isEmpty()) grid.addView(title("No hay pestañas abiertas",16f,muted))
  val controls=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }
  controls.addView(action("×","Cerrar todas") { confirm("¿Cerrar todas las pestañas?","Cerrar todas") { tabs.toList().forEach { removeTab(it) }; choose() } },LinearLayout.LayoutParams(0,dp(52),1f))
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
  stopWidgets(); stopStudio(); overview=false; navBar.visibility=View.VISIBLE; showingHome=true; address.visibility=View.GONE; body.removeAllViews(); refreshNav()
  val page=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(24),dp(24),dp(24),dp(24)) }
  body.addView(page,LinearLayout.LayoutParams(-1,-1))
  page.addView(title("Privacidad",30f))
  page.addView(title("Control de protección",14f,muted).apply { setPadding(0,dp(8),0,dp(24)) })
  val card=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; background=shape(surface,16); setPadding(dp(16),dp(16),dp(16),dp(16)) }
  card.addView(title(blocked.get().toString(),38f)); card.addView(title("Anuncios bloqueados",13f,muted))
  page.addView(card,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(16) })
  sheetAction(page,if(block) "● Protección activa" else "○ Protección desactivada",block) { block=!block; prefs.edit().putBoolean("block",block).apply(); privacy() }
  sheetAction(page,"Volver") { home() }
 }
 private var exportScript=""
 private var importPending=false
 override fun onActivityResult(requestCode:Int,resultCode:Int,data:android.content.Intent?) {
  super.onActivityResult(requestCode,resultCode,data)
  if(requestCode!=701 && requestCode!=702) return
  val uri=data?.data
  if(resultCode!=RESULT_OK || uri==null) { exportScript=""; importPending=false; return }
  try {
   if(requestCode==702) { contentResolver.openOutputStream(uri,"wt")?.use { it.write(exportScript.toByteArray(Charsets.UTF_8)) } ?: throw java.io.IOException("No se pudo abrir el archivo") }
   else if(importPending) {
    val bytes=contentResolver.openInputStream(uri)?.use { input -> val out=java.io.ByteArrayOutputStream(); val buf=ByteArray(4096); while(true) { val n=input.read(buf); if(n<0) break; if(out.size()+n>32000) throw java.io.IOException("Máximo 32 KB"); out.write(buf,0,n) }; out.toByteArray() } ?: throw java.io.IOException("Archivo no disponible")
    val source=bytes.toString(Charsets.UTF_8)
    val files=org.json.JSONObject(prefs.getString("studio_files","{}") ?: "{}")
    var name="importado.js"; var index=2; while(files.has(name)) { name="importado-"+index+".js"; index++ }
    files.put(name,source); prefs.edit().putString("studio_files",files.toString()).putString("studio_current",name).apply(); studio()
   }
   android.widget.Toast.makeText(this,if(requestCode==701) "Script importado; revisa antes de ejecutar" else "Script exportado",0).show()
  } catch(e:Exception) { android.widget.Toast.makeText(this,e.message ?: "Error de archivo",1).show() }
  finally { exportScript=""; importPending=false }
 }
 private fun studio() {
  stopWidgets(); stopStudio(); overview=false; navBar.visibility=View.VISIBLE; showingHome=true; address.visibility=View.GONE; body.removeAllViews(); refreshNav()
  val page=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(20),dp(16),dp(20),dp(12)) }
  body.addView(page,LinearLayout.LayoutParams(-1,-1))
  val heading=android.text.SpannableString("blank.studio.").apply { setSpan(android.text.style.ForegroundColorSpan(orange),12,13,0) }
  page.addView(title(heading,30f).apply { typeface=Typeface.create("sans-serif-medium",0) })
  page.addView(title("JavaScript · ejecución local aislada",12f,muted).apply { setPadding(0,dp(8),0,dp(16)) })
  val files=org.json.JSONObject(prefs.getString("studio_files","{}") ?: "{}")
  if(files.length()==0) files.put("mi-widget.js",prefs.getString("script","// Mi script")?.takeUnless { it=="// Mi script" } ?: "blank.widget({\n  name: 'Reloj',\n  render: () => new Date()\n    .toLocaleTimeString()\n});")
  var current=prefs.getString("studio_current","mi-widget.js") ?: "mi-widget.js"
  if(!files.has(current)) current=files.keys().next()
  val toolbar=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }
  val filename=title(current,14f).apply { gravity=Gravity.CENTER_VERTICAL }
  toolbar.addView(filename,LinearLayout.LayoutParams(0,dp(44),1f))
  page.addView(toolbar)
  val editor=EditText(this).apply {
   gravity=Gravity.TOP or Gravity.START; setTextColor(ink); setHintTextColor(muted); textSize=13f; typeface=Typeface.MONOSPACE
   background=shape(surface); setPadding(dp(12),dp(12),dp(12),dp(12)); inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
   setText(files.optString(current)); setHorizontallyScrolling(false)
  }
  val output=title("Sin ejecutar",13f,muted).apply { setPadding(dp(12),dp(12),dp(12),dp(12)); background=shape(surface); maxLines=5 }
  fun save() { files.put(current,editor.text.toString()); prefs.edit().putString("studio_files",files.toString()).putString("studio_current",current).apply() }
  fun selectFile(name:String) { save(); current=name; filename.text=name; editor.setText(files.optString(name)); save() }
  toolbar.addView(action("⋯","Opciones de archivo") {
   save(); options("Archivo",listOf("Importar JavaScript","Exportar JavaScript","Ejemplo: reloj dinámico","Ejemplo: progreso del día")) { choice ->
    when(choice) {
     0 -> { importPending=true; startActivityForResult(android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(android.content.Intent.CATEGORY_OPENABLE); type="*/*" },701) }
     1 -> { exportScript=editor.text.toString(); startActivityForResult(android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT).apply { addCategory(android.content.Intent.CATEGORY_OPENABLE); type="text/javascript"; putExtra(android.content.Intent.EXTRA_TITLE,current) },702) }
     2,3 -> { val name=if(choice==2) "reloj.js" else "progreso.js"; if(!files.has(name)) files.put(name,if(choice==2) "blank.widget({ name: 'Reloj', interval: 5, render: () => new Date().toLocaleTimeString() });" else "blank.widget({ name: 'Progreso', interval: 60, render: () => { const d = new Date(); return ((d.getHours()*60+d.getMinutes())/1440*100).toFixed(1)+'%'; } });"); selectFile(name) }
    }
   }
  },LinearLayout.LayoutParams(dp(44),dp(44)))
  filename.setOnClickListener { save(); val names=files.keys().asSequence().toList(); options("Scripts",names) { i->selectFile(names[i]) } }
  toolbar.addView(action("+","Nuevo script") {
   prompt("Nuevo script","nombre.js") { value -> val name=value.trim(); if(name.isNotEmpty() && !files.has(name)) { files.put(name,"// Nuevo script"); selectFile(name) } }
  },LinearLayout.LayoutParams(dp(44),dp(44)))
  toolbar.addView(action("×","Eliminar script") {
   if(files.length()>1) { confirm("¿Eliminar "+current+"?","Eliminar") { files.remove(current); current=files.keys().next(); filename.text=current; editor.setText(files.optString(current)); save() } }
  },LinearLayout.LayoutParams(dp(44),dp(44)))
  val codeRow=LinearLayout(this).apply { background=shape(surface); gravity=Gravity.TOP }
  val numbers=object:View(this) {
   override fun onDraw(canvas:android.graphics.Canvas) {
    val layout=editor.layout ?: return
    val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color=muted; textSize=editor.textSize; typeface=Typeface.MONOSPACE; textAlign=android.graphics.Paint.Align.RIGHT }
    var logical=1
    for(i in 0 until layout.lineCount) {
     val start=layout.getLineStart(i)
     if(start==0 || editor.text[start-1]=='\n') {
      val y=editor.totalPaddingTop+layout.getLineBaseline(i)-editor.scrollY
      if(y>=0 && y<=height+editor.lineHeight) canvas.drawText(logical.toString(),width-dp(5).toFloat(),y.toFloat(),paint)
      logical++
     }
    }
   }
  }
  codeRow.addView(numbers,LinearLayout.LayoutParams(dp(34),-1))
  codeRow.addView(editor,LinearLayout.LayoutParams(0,-1,1f))
  page.addView(codeRow,LinearLayout.LayoutParams(-1,0,1f))
  fun highlight() {
   val e=editor.text
   numbers.postInvalidate()
   e.getSpans(0,e.length,android.text.style.ForegroundColorSpan::class.java).forEach { e.removeSpan(it) }
   val rules=listOf(Regex("\\b(const|let|var|return|function|new|if|else|true|false|null)\\b") to orange,Regex("//[^\\n]*") to muted,Regex("'[^'\\n]*'|\"[^\"\\n]*\"") to (if(dark) 0xffa9c88c.toInt() else 0xff53743d.toInt()))
   rules.forEach { (pattern,color) -> pattern.findAll(e).forEach { m -> e.setSpan(android.text.style.ForegroundColorSpan(color),m.range.first,m.range.last+1,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) } }
  }
  var indentAt=-1
  var editingIndent=false
  editor.addTextChangedListener(object:TextWatcher {
   override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
   override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) { indentAt=if(!editingIndent && count==1 && before==0 && s?.getOrNull(start)=='\n') start else -1 }
   override fun afterTextChanged(s:Editable?) {
    val at=indentAt; indentAt=-1
    if(!editingIndent && s!=null && at>=0) {
     val previous=s.subSequence(0,at).toString().substringAfterLast('\n')
     val indent=previous.takeWhile { it==' ' || it=='\t' }+if(previous.trimEnd().endsWith("{")) "  " else ""
     if(indent.isNotEmpty()) { editingIndent=true; s.insert(at+1,indent); editor.setSelection(at+1+indent.length); editingIndent=false }
    }
    highlight()
   }
  })
  editor.setOnScrollChangeListener { _,_,_,_,_ -> numbers.invalidate() }
  editor.addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_ -> numbers.invalidate() }
  highlight()
  val symbols=LinearLayout(this)
  listOf("Tab","{","}","(",")",";","=").forEach { symbol -> symbols.addView(action(symbol,"Insertar "+symbol) { val start=editor.selectionStart.coerceAtLeast(0); val end=editor.selectionEnd.coerceAtLeast(0); editor.text.replace(minOf(start,end),maxOf(start,end),if(symbol=="Tab") "  " else symbol) }.apply { textSize=14f },LinearLayout.LayoutParams(0,dp(38),1f)) }
  page.addView(symbols)
  val controls=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }
  fun control(name:String,color:Int,fg:Int,run:()->Unit) { controls.addView(title(name,14f,fg).apply { gravity=Gravity.CENTER; background=shape(color); setOnClickListener { run() } },LinearLayout.LayoutParams(0,dp(44),1f).apply { setMargins(dp(3),dp(10),dp(3),dp(10)) }) }
  control("Guardar",surface,ink) { save(); output.text="Guardado localmente" }
  var lastWidget=""
  var lastSource=""
  var lastName=""
  var lastInterval=0
  control("Ejecutar",orange,0xffffffff.toInt()) {
   save(); stopStudio(); lastWidget=""; lastSource=""; output.text="Ejecutando…"
   val token=studioGeneration
   val sourceAtRun=editor.text.toString()
   val runner=WebView(this); studioRunner=runner
   runner.settings.apply { javaScriptEnabled=true; domStorageEnabled=false; allowFileAccess=false; allowContentAccess=false; blockNetworkLoads=true; javaScriptCanOpenWindowsAutomatically=false }
   runner.webViewClient=object:WebViewClient() {
    override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest)=true
    override fun onPageFinished(view:WebView,url:String) {
     if(token!=studioGeneration) return
     val code=org.json.JSONObject.quote(sourceAtRun)
     val js="(function(){var logs=[],widget=null;var blank={widget:function(w){widget=w;}};var console={log:function(){logs.push(Array.from(arguments).join(' '));}};try{(new Function('blank','console',"+code+"))(blank,console);return JSON.stringify({ok:true,logs:logs.join('\\\\n'),widget:widget?String(widget.render()):'',name:widget?String(widget.name||'Widget'):'',interval:widget?Number(widget.interval||0):0});}catch(e){return JSON.stringify({ok:false,logs:String(e)});}})()"
     view.evaluateJavascript(js) { raw ->
      if(token==studioGeneration) {
       try { val decoded=org.json.JSONTokener(raw).nextValue() as String; val result=org.json.JSONObject(decoded); lastWidget=if(result.optBoolean("ok")) result.optString("widget").take(1000) else ""; lastSource=if(lastWidget.isNotEmpty()) sourceAtRun else ""; lastName=result.optString("name","Widget"); lastInterval=result.optInt("interval",0).coerceIn(0,3600); output.text=if(result.optBoolean("ok")) listOf(result.optString("name"),lastWidget,result.optString("logs")).filter { it.isNotEmpty() }.joinToString("\n").ifEmpty { "Ejecución correcta" } else result.optString("logs") } catch(e:Exception) { output.text="No se pudo interpretar el resultado" }
       stopStudio()
      }
     }
    }
   }
   runner.loadDataWithBaseURL(null,"<html><head><meta http-equiv='Content-Security-Policy' content=\"default-src 'none'; script-src 'unsafe-eval'\"></head><body></body></html>","text/html","UTF-8",null)
  }
  page.addView(controls)
  page.addView(title("CONSOLA / VISTA PREVIA",11f,muted).apply { letterSpacing=.1f; setPadding(0,0,0,dp(8)) })
  page.addView(output)
  page.addView(title("Instalar widget",13f,orange).apply { gravity=Gravity.CENTER; setPadding(0,dp(12),0,dp(12)); setOnClickListener {
   if(lastWidget.isEmpty() || lastSource.isEmpty()) { output.text="Ejecuta un widget primero" } else {
    confirm("Instalar "+lastName+" · ejecución local sin red","Instalar") {
     val library=widgetLibrary()
     if(library.length()>=4 && !library.has(current)) { output.text="Máximo de cuatro widgets"; return@confirm }
     library.put(current,org.json.JSONObject().put("name",lastName).put("value",lastWidget).put("source",lastSource).put("interval",lastInterval))
     prefs.edit().putString("widgets_v2",library.toString()).apply(); output.text="Widget instalado"
    }
   }
  } })
 }
 override fun onBackPressed() { if(address.visibility==View.GONE && !overview) { home(); return }; if(overview) { if(web?.url==null) home() else show(); return }; if(!showingHome && web?.canGoBack()==true) web?.goBack() else if(!showingHome) home() else super.onBackPressed() }
 override fun onPause() { val urls=org.json.JSONArray(); val valid=tabs.filter { it.url?.startsWith("http")==true }; valid.forEach { urls.put(it.url) }; prefs.edit().putString("session_urls",urls.toString()).putInt("session_selected",valid.indexOf(web)).apply(); super.onPause() }
 override fun onDestroy() { stopWidgets(); stopStudio(); tabs.forEach { (it.parent as? ViewGroup)?.removeView(it); it.destroy() }; super.onDestroy() }
}
