package com.esdy.hqmediaplayer

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.VpnService
import android.os.Bundle
import android.os.Message
import android.text.InputType
import android.text.TextUtils
import android.text.format.Formatter
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.*
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/**
 * ESDY Smart Browser: a normal tabbed mobile browser (address bar, search, back/forward, reload, progress,
 * tabs, new-window handling, fullscreen video, file upload, desktop site, regular file downloads).
 * Media found on a page shows a quiet "Media" button instead of a pop-up; HLS/DASH playlists, DRM and
 * protected streams are never extracted.
 */
class SmartBrowserActivity : AppCompatActivity() {
  private class Tab(val web: WebView) { val media = LinkedHashSet<String>(); var title = ""; var progress = 100 }

  private val tabs = ArrayList<Tab>()
  private var cur: Tab? = null
  private lateinit var address: EditText
  private lateinit var progressBar: ProgressBar
  private lateinit var holder: FrameLayout
  private lateinit var chip: TextView
  private lateinit var reloadB: TextView
  private lateinit var backB: TextView
  private lateinit var fwdB: TextView
  private lateinit var tabsB: TextView
  private lateinit var fsHost: FrameLayout
  private lateinit var findBar: LinearLayout
  private lateinit var findField: EditText
  private lateinit var findCount: TextView
  private var afterConsent: (() -> Unit)? = null
  private val bprefs by lazy { getSharedPreferences("esdy_browser", MODE_PRIVATE) }
  private val vpnConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
    val f = afterConsent; afterConsent = null
    if (r.resultCode == RESULT_OK) f?.invoke() else toast("Android needs your OK to start a VPN")
  }
  private var customView: View? = null
  private var customCb: WebChromeClient.CustomViewCallback? = null
  private var desktop = false
  private var fileCb: ValueCallback<Array<Uri>>? = null
  private val chooser = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
    fileCb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data)); fileCb = null
  }

  private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
  private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
  private fun tabOf(v: WebView?) = tabs.firstOrNull { it.web === v }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val c = this
    val frame = FrameLayout(this)
    val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(T.bg(c)); setPadding(0, dp(24), 0, 0) }

    // ---- top bar: address + reload/stop
    val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), dp(4), dp(4), dp(4)) }
    address = EditText(this).apply {
      hint = "Search or enter address"; textSize = 14f; maxLines = 1
      inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
      imeOptions = EditorInfo.IME_ACTION_GO; setSelectAllOnFocus(true)
      setTextColor(T.text(c)); setHintTextColor(T.sub(c)); setPadding(dp(16), 0, dp(16), 0)
      background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(T.chip(c)) }
      setOnEditorActionListener { v, _, _ -> navigate(); hideKeyboard(); v.clearFocus(); true }
    }
    top.addView(address, LinearLayout.LayoutParams(0, dp(44), 1f))
    reloadB = tb("⟳") { cur?.web?.let { w -> if ((cur?.progress ?: 100) < 100) w.stopLoading() else w.reload() } }
    top.addView(reloadB, LinearLayout.LayoutParams(dp(44), dp(44)))
    root.addView(top)

    progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
      max = 100; progressTintList = ColorStateList.valueOf(T.accent(c)); visibility = View.INVISIBLE
    }
    root.addView(progressBar, LinearLayout.LayoutParams(-1, dp(3)))

    // ---- page area + floating media button
    holder = FrameLayout(this)
    chip = TextView(this).apply {
      textSize = 13f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setPadding(dp(16), dp(10), dp(16), dp(10)); elevation = dp(6).toFloat()
      background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(T.accent(c)) }
      visibility = View.GONE; setOnClickListener { showMedia() }
    }
    holder.addView(chip, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(14), dp(14)) })
    findField = EditText(this).apply {
      hint = "Find in page"; textSize = 14f; maxLines = 1; inputType = InputType.TYPE_CLASS_TEXT; imeOptions = EditorInfo.IME_ACTION_SEARCH
      setTextColor(T.text(c)); setHintTextColor(T.sub(c)); setBackgroundColor(Color.TRANSPARENT); setPadding(dp(14), 0, dp(8), 0)
      addTextChangedListener(object : android.text.TextWatcher {
        override fun afterTextChanged(s: android.text.Editable?) {
          val q = s?.toString() ?: ""
          if (q.isEmpty()) { cur?.web?.clearMatches(); findCount.text = "" } else cur?.web?.findAllAsync(q)
        }
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
      })
      setOnEditorActionListener { _, _, _ -> cur?.web?.findNext(true); true }
    }
    findCount = TextView(this).apply { textSize = 12f; setTextColor(T.sub(c)); setPadding(dp(6), 0, dp(6), 0) }
    findBar = LinearLayout(this).apply {
      orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE; elevation = dp(8).toFloat(); setBackgroundColor(T.nav(c))
      addView(findField, LinearLayout.LayoutParams(0, -1, 1f)); addView(findCount)
      addView(tb("▲", 16f) { cur?.web?.findNext(false) }, LinearLayout.LayoutParams(dp(40), dp(40)))
      addView(tb("▼", 16f) { cur?.web?.findNext(true) }, LinearLayout.LayoutParams(dp(40), dp(40)))
      addView(tb("✕", 16f) { closeFind() }, LinearLayout.LayoutParams(dp(40), dp(40)))
    }
    holder.addView(findBar, FrameLayout.LayoutParams(-1, dp(46), Gravity.TOP))
    root.addView(holder, LinearLayout.LayoutParams(-1, 0, 1f))

    // ---- bottom bar: back, forward, home, tabs, menu
    val bottom = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setBackgroundColor(T.nav(c)) }
    backB = tb("‹", 28f) { cur?.web?.let { if (it.canGoBack()) it.goBack() } }
    fwdB = tb("›", 28f) { cur?.web?.let { if (it.canGoForward()) it.goForward() } }
    tabsB = tb("[1]", 16f) { showTabs() }
    for (v in listOf(backB, fwdB, tb("⌂", 24f) { cur?.web?.loadUrl(HOME) }, tabsB, tb("⋮", 24f) { showMenu() })) bottom.addView(v, LinearLayout.LayoutParams(0, dp(48), 1f))
    root.addView(bottom)

    fsHost = FrameLayout(this).apply { setBackgroundColor(Color.BLACK); visibility = View.GONE }
    frame.addView(root, FrameLayout.LayoutParams(-1, -1))
    frame.addView(fsHost, FrameLayout.LayoutParams(-1, -1))
    setContentView(frame)

    NetProxy.apply(this); refreshStatusHint()
    Thread { Shield.ensureLoaded(applicationContext) }.start()
    val start = urlFrom(intent)
    openTab(if (start.isNotBlank()) start else HOME)
  }

  // ---------- small UI helpers
  private fun tb(label: String, size: Float = 22f, onClick: () -> Unit): TextView = TextView(this).apply {
    text = label; textSize = size; gravity = Gravity.CENTER; setTextColor(T.text(this@SmartBrowserActivity))
    val tv = TypedValue(); this@SmartBrowserActivity.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
    if (tv.resourceId != 0) setBackgroundResource(tv.resourceId)
    setOnClickListener { onClick() }
  }
  private fun hideKeyboard() { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(address.windowToken, 0) }
  private fun updateNav() { val w = cur?.web; backB.alpha = if (w?.canGoBack() == true) 1f else 0.35f; fwdB.alpha = if (w?.canGoForward() == true) 1f else 0.35f }
  private fun updateTabsBtn() { tabsB.text = "[${tabs.size}]" }
  private fun updateChip() {
    val t = cur
    val ready = t?.web?.url?.startsWith("http") == true
    val n = t?.media?.size ?: 0
    chip.visibility = if (ready && customView == null) View.VISIBLE else View.GONE
    chip.text = if (n > 0) "⬇  Media ($n)" else "⬇  Grab"
  }
  private fun applyProgress(p: Int) { progressBar.progress = p; progressBar.visibility = if (p in 1..99) View.VISIBLE else View.INVISIBLE; reloadB.text = if (p < 100) "✕" else "⟳" }

  // ---------- tabs
  private fun openTab(url: String?): Tab {
    val t = Tab(newWeb()); tabs.add(t); show(t)
    if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) t.web.loadUrl(url)
    return t
  }
  private fun show(t: Tab) {
    cur?.let { it.web.onPause(); holder.removeView(it.web) }
    cur = t
    holder.addView(t.web, 0, FrameLayout.LayoutParams(-1, -1))
    t.web.onResume()
    address.setText(t.web.url ?: ""); applyProgress(t.progress); updateNav(); updateChip(); updateTabsBtn()
  }
  private fun closeTab(t: Tab) {
    val i = tabs.indexOf(t); if (i < 0) return
    tabs.removeAt(i)
    holder.removeView(t.web)
    if (cur === t) { cur = null; if (tabs.isEmpty()) openTab(HOME) else show(tabs[minOf(i, tabs.size - 1)]) }
    t.web.stopLoading(); window.decorView.post { t.web.destroy() }; updateTabsBtn()
  }
  private fun showTabs() {
    val names = tabs.map { t -> (if (t === cur) "● " else "    ") + (t.title.ifBlank { t.web.url ?: "New tab" }).take(60) }.toTypedArray()
    AlertDialog.Builder(this).setTitle("Tabs (${tabs.size})")
      .setItems(names) { _, i -> show(tabs[i]) }
      .setPositiveButton("New tab") { _, _ -> openTab(HOME); address.requestFocus() }
      .setNeutralButton("Close current") { _, _ -> cur?.let { closeTab(it) } }
      .setNegativeButton("Cancel", null).show()
  }

  // ---------- menu
  private fun showMenu() {
    val acts = ArrayList<Pair<String, () -> Unit>>()
    fun act(label: String, f: () -> Unit) { acts.add(label to f) }
    val u = cur?.web?.url
    act("New tab") { openTab(HOME); address.requestFocus() }
    act("Bookmarks") { bookmarksDialog() }
    act("Add bookmark") { addBookmark() }
    act("History") { historyDialog() }
    act("Find in page") { openFind() }
    act("Share page") { if (u != null) startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, u), "Share page")) }
    act("Copy link") { if (u != null) { (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("link", u)); toast("Link copied") } }
    act("Open in another browser") { if (u != null) { try { startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW, Uri.parse(u)), "Open with")) } catch (_: Exception) { toast("No other browser found") } } }
    act(if (desktop) "✓ Desktop site" else "Desktop site") { desktop = !desktop; tabs.forEach { it.web.settings.userAgentString = if (desktop) DESKTOP_UA else null }; cur?.web?.reload() }
    act("Downloads") { startActivity(Intent(this, DownloadActivity::class.java)) }
    act("Ad blocker: " + (if (Shield.browserBlock(this)) "On" else "Off")) { Shield.setBrowserBlock(this, !Shield.browserBlock(this)); toast("Ad blocker " + (if (Shield.browserBlock(this)) "on" else "off")); cur?.web?.reload() }
    act("ESDY Shield (all apps): " + (if (Shield.running) "On" else "Off")) { toggleShield() }
    act("ESDY VPN: " + (if (Wg.isUp(this)) "Connected" else if (Wg.hasConfig(this)) "Off" else "Add a config")) { toggleVpn() }
    act("Proxy server: " + NetProxy.label(this)) { proxyDialog() }
    act("Clear browsing data") {
      AlertDialog.Builder(this).setTitle("Clear browsing data?").setMessage("Removes cookies, site data, cache and history for all tabs. Bookmarks are kept.")
        .setPositiveButton("Clear") { _, _ ->
          CookieManager.getInstance().removeAllCookies(null); WebStorage.getInstance().deleteAllData(); bprefs.edit().remove("hist").apply()
          tabs.forEach { it.web.clearCache(true); it.web.clearHistory() }; updateNav(); toast("Browsing data cleared")
        }.setNegativeButton("Cancel", null).show()
    }
    AlertDialog.Builder(this).setItems(acts.map { it.first }.toTypedArray()) { _, i -> acts[i].second() }.show()
  }

  // ---------- Shield and VPN controls inside the browser
  private fun withVpnPermission(go: () -> Unit) {
    val i = VpnService.prepare(this)
    if (i != null) { afterConsent = go; vpnConsent.launch(i) } else go()
  }
  private fun toggleShield() {
    if (Shield.running) { startService(Intent(this, ShieldService::class.java).setAction(ShieldService.ACTION_STOP)); toast("Shield off"); window.decorView.postDelayed({ refreshStatusHint() }, 600); return }
    val pd = Shield.strictPrivateDnsName(this)
    if (pd != null) {
      AlertDialog.Builder(this).setTitle("Private DNS is blocking the Shield")
        .setMessage("Your phone's Private DNS is set to \"$pd\". Set it to Off or Automatic first (Settings ▸ Connection & sharing ▸ Private DNS), then try again.")
        .setPositiveButton("Open settings") { _, _ -> try { startActivity(Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS)) } catch (_: Exception) { toast("Open Settings ▸ Connection & sharing ▸ Private DNS") } }
        .setNegativeButton("Cancel", null).show()
      return
    }
    withVpnPermission { startService(Intent(this, ShieldService::class.java)); toast("Shield on"); window.decorView.postDelayed({ refreshStatusHint() }, 600) }
  }
  private fun toggleVpn() {
    if (!Wg.hasConfig(this)) { startActivity(Intent(this, VpnActivity::class.java)); return }
    if (Wg.isUp(this)) { Wg.disconnect(this) { err -> toast(if (err == null) "VPN off" else "Couldn't disconnect: $err"); refreshStatusHint() }; return }
    withVpnPermission { Wg.connect(this) { err -> toast(if (err == null) "VPN connected" else "Couldn't connect: $err"); refreshStatusHint(); if (err == null) cur?.web?.reload() } }
  }

  // ---------- bookmarks, history, find in page
  private fun loadList(key: String): MutableList<Pair<String, String>> {
    val out = ArrayList<Pair<String, String>>()
    try { val a = org.json.JSONArray(bprefs.getString(key, "[]") ?: "[]"); for (i in 0 until a.length()) { val o = a.getJSONObject(i); out.add(o.optString("t") to o.optString("u")) } } catch (_: Exception) {}
    return out
  }
  private fun saveList(key: String, l: List<Pair<String, String>>) {
    val a = org.json.JSONArray(); l.forEach { a.put(org.json.JSONObject().put("t", it.first).put("u", it.second)) }
    bprefs.edit().putString(key, a.toString()).apply()
  }
  private fun recordHistory(title: String?, url: String?) {
    if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) return
    val l = loadList("hist"); if (l.isNotEmpty() && l[0].second == url) return
    l.add(0, (title?.takeIf { it.isNotBlank() } ?: url) to url)
    while (l.size > 150) l.removeAt(l.size - 1)
    saveList("hist", l)
  }
  private fun addBookmark() {
    val t = cur ?: return; val u = t.web.url
    if (u == null || !u.startsWith("http")) { toast("Open a web page first"); return }
    val l = loadList("bm"); if (l.any { it.second == u }) { toast("Already bookmarked"); return }
    l.add(0, (t.title.ifBlank { u }) to u); saveList("bm", l); toast("Bookmark added")
  }
  private fun bookmarksDialog() {
    val l = loadList("bm")
    if (l.isEmpty()) { AlertDialog.Builder(this).setTitle("Bookmarks").setMessage("No bookmarks yet. Use Menu ▸ Add bookmark on any page.").setPositiveButton("OK", null).show(); return }
    AlertDialog.Builder(this).setTitle("Bookmarks").setItems(l.map { it.first.take(60) }.toTypedArray()) { _, i -> bookmarkOptions(l[i]) }.setNegativeButton("Close", null).show()
  }
  private fun bookmarkOptions(b: Pair<String, String>) {
    AlertDialog.Builder(this).setTitle(b.first.take(60)).setItems(arrayOf("Open", "Open in new tab", "Delete")) { _, i ->
      when (i) {
        0 -> cur?.web?.loadUrl(b.second)
        1 -> openTab(b.second)
        else -> { saveList("bm", loadList("bm").filter { it.second != b.second }); toast("Bookmark deleted") }
      }
    }.show()
  }
  private fun historyDialog() {
    val l = loadList("hist")
    if (l.isEmpty()) { toast("No history yet"); return }
    AlertDialog.Builder(this).setTitle("History").setItems(l.map { it.first.take(60) }.toTypedArray()) { _, i -> cur?.web?.loadUrl(l[i].second) }
      .setNeutralButton("Clear history") { _, _ -> bprefs.edit().remove("hist").apply(); toast("History cleared") }.setNegativeButton("Close", null).show()
  }
  private fun openFind() { findBar.visibility = View.VISIBLE; findField.requestFocus(); (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(findField, 0) }
  private fun closeFind() { cur?.web?.clearMatches(); findBar.visibility = View.GONE; findField.setText(""); findCount.text = ""; hideKeyboard() }

  // ---------- proxy / VPN-provider server
  private fun refreshStatusHint() {
    val on = ArrayList<String>()
    if (Wg.isUp(this)) on.add("VPN"); if (Shield.running) on.add("Shield"); if (NetProxy.enabled(this)) on.add("proxy")
    address.hint = if (on.isEmpty()) "Search or enter address" else "Search or enter address · " + on.joinToString(" + ") + " on"
  }
  private fun proxyDialog() {
    val c = this
    val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
    col.addView(TextView(this).apply {
      textSize = 12f; setTextColor(T.sub(c)); setPadding(0, 0, 0, dp(8))
      text = "Sends this browser and ESDY downloads through a SOCKS5 or HTTP proxy server that you provide (from your VPN provider or your own server). " +
        "It is not a phone-wide VPN, and the video player is not routed through it.\n\nStatus: " + NetProxy.label(c)
    })
    val type = Spinner(this).apply { adapter = ArrayAdapter(c, android.R.layout.simple_spinner_dropdown_item, arrayOf("SOCKS5", "HTTP")); setSelection(if (NetProxy.type(c) == "HTTP") 1 else 0) }
    val host = EditText(this).apply { hint = "Server, e.g. proxy.example.com"; setText(NetProxy.host(c)); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI; maxLines = 1 }
    val port = EditText(this).apply { hint = "Port, e.g. 1080"; if (NetProxy.port(c) > 0) setText(NetProxy.port(c).toString()); inputType = InputType.TYPE_CLASS_NUMBER; maxLines = 1 }
    val user = EditText(this).apply { hint = "Username (optional)"; setText(NetProxy.user(c)); maxLines = 1 }
    val pass = EditText(this).apply { hint = "Password (optional)"; setText(NetProxy.pass(c)); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD; maxLines = 1 }
    for (v in listOf<View>(type, host, port, user, pass)) col.addView(v)
    AlertDialog.Builder(this).setTitle("Proxy server").setView(ScrollView(this).apply { addView(col) })
      .setPositiveButton("Save & turn on") { _, _ ->
        val pn = port.text.toString().trim().toIntOrNull() ?: 0
        if (host.text.toString().isBlank() || pn !in 1..65535) { toast("Enter a server and a port from 1 to 65535"); return@setPositiveButton }
        if (!NetProxy.save(c, type.selectedItem.toString(), host.text.toString(), pn, user.text.toString(), pass.text.toString(), true)) {
          toast("Could not encrypt proxy credentials on this device. Proxy settings were not changed.")
          return@setPositiveButton
        }
        NetProxy.apply(c) { ok ->
          refreshStatusHint()
          if (ok) { toast("Proxy on · checking your IP"); openTab("https://api.ipify.org") } else toast("This phone's WebView can't use a proxy. Update Android System WebView.")
        }
      }
      .setNeutralButton("Turn off") { _, _ -> NetProxy.setEnabled(c, false); NetProxy.apply(c) { refreshStatusHint(); toast("Proxy off"); cur?.web?.reload() } }
      .setNegativeButton("Phone VPN settings") { _, _ -> try { startActivity(Intent(android.provider.Settings.ACTION_VPN_SETTINGS)) } catch (_: Exception) { toast("Couldn't open VPN settings") } }
      .show()
  }


  // ---------- navigation
  private fun navigate() {
    val t = address.text.toString().trim(); if (t.isEmpty()) return
    cur?.web?.loadUrl(toUrl(t))
  }
  private fun toUrl(s: String): String {
    val search = "https://www.google.com/search?q=" + Uri.encode(s)
    if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://.*").matches(s)) return if (s.startsWith("http://", true) || s.startsWith("https://", true)) s else search
    val hostLike = !s.contains(' ') && (s.contains('.') || s.startsWith("localhost"))
    if (!hostLike) return search
    val local = s.startsWith("localhost") || Regex("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?(/.*)?$").matches(s)
    return (if (local) "http://" else "https://") + s
  }
  private fun urlFrom(i: Intent?): String {
    if (i == null) return ""
    i.dataString?.takeIf { it.startsWith("http://") || it.startsWith("https://") }?.let { return it }
    return Regex("https?://\\S+").find(i.getStringExtra(Intent.EXTRA_TEXT) ?: "")?.value ?: ""
  }
  override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); val u = urlFrom(intent); if (u.isNotBlank()) openTab(u) }

  // ---------- media detection (quiet button, not a pop-up)
  private fun isDirectMedia(raw: String, mime: String? = null): Boolean {
    val u = try { Uri.parse(raw) } catch (_: Exception) { return false }
    if (u.scheme !in listOf("http", "https") || u.host.isNullOrBlank()) return false
    val path = (u.path ?: "").lowercase()
    val type = mime?.substringBefore(';')?.trim()?.lowercase().orEmpty()
    // Playlists and protected/opaque sources are deliberately not treated as downloadable files.
    if (path.endsWith(".m3u8") || path.endsWith(".mpd") || type.contains("mpegurl") || type == "application/dash+xml") return false
    if (type.isNotEmpty() && !(type.startsWith("video/") || type.startsWith("audio/"))) return false
    val ext = listOf(".mp4", ".m4v", ".webm", ".mov", ".mkv", ".3gp", ".mp3", ".m4a", ".aac", ".ogg", ".flac", ".wav")
    return ext.any { path.endsWith(it) } || type.startsWith("video/") || type.startsWith("audio/")
  }
  private fun addMedia(t: Tab?, url: String, mime: String? = null) {
    if (t == null || t.media.size >= 40 || !isDirectMedia(url, mime)) return
    if (t.media.add(url) && t === cur) updateChip()
  }
  private fun collectDomMedia(view: WebView?, tab: Tab?, done: (() -> Unit)? = null) {
    if (view == null || tab == null || !tabs.contains(tab)) { done?.invoke(); return }
    view.evaluateJavascript(DOM_MEDIA_SCAN) { result ->
      try {
        val encoded = if (result == null) null else org.json.JSONTokener(result).nextValue() as? String
        if (encoded != null) {
          val arr = org.json.JSONArray(encoded)
          for (i in 0 until minOf(arr.length(), 80)) {
            val item = arr.optJSONObject(i) ?: continue
            addMedia(tab, item.optString("url"), item.optString("type").takeIf { it.isNotBlank() })
          }
        }
      } catch (_: Exception) { /* Ignore malformed or page-controlled values. */ }
      if (tab === cur) updateChip()
      done?.invoke()
    }
  }
  private fun showMedia() {
    val t = cur ?: return
    collectDomMedia(t.web, t) {
      val list = t.media.toList()
      if (list.isEmpty()) {
        AlertDialog.Builder(this).setTitle("No direct media found")
          .setMessage("This page has not exposed a downloadable MP4, audio file, or other direct media URL. Some embedded players use inaccessible cross-origin frames, segmented streams, or protected playback. ESDY will not bypass those restrictions.")
          .setPositiveButton("OK", null).show()
      } else if (list.size == 1) mediaDialog(list[0])
      else AlertDialog.Builder(this).setTitle("Media on this page")
        .setItems(list.map { Uri.parse(it).lastPathSegment ?: it }.toTypedArray()) { _, i -> mediaDialog(list[i]) }
        .setNegativeButton("Cancel", null).show()
    }
  }
  private fun mediaDialog(url: String) {
    val name = Uri.parse(url).lastPathSegment ?: "Media file"
    AlertDialog.Builder(this).setTitle(name).setMessage("Download only if you have permission to save this file.")
      .setPositiveButton("Download") { _, _ -> startDl(url, name, null) }
      .setNeutralButton("Play") { _, _ -> startActivity(Intent(this, PlayerActivity::class.java).setData(Uri.parse(url))) }
      .setNegativeButton("Cancel", null).show()
  }

  // ---------- downloads (any normal file, like a regular browser)
  private fun askDownload(url: String, ua: String?, cd: String?, mime: String?, len: Long) {
    if (!(url.startsWith("http://") || url.startsWith("https://"))) { toast("This kind of download can't be saved from here"); return }
    val name = URLUtil.guessFileName(url, cd, mime)
    val size = if (len > 0) "\n" + Formatter.formatShortFileSize(this, len) else ""
    AlertDialog.Builder(this).setTitle("Download file?").setMessage(name + size + "\n\nSave only files you have permission to download.")
      .setPositiveButton("Download") { _, _ -> startDl(url, name, ua) }
      .setNegativeButton("Cancel", null).show()
  }
  private fun startDl(url: String, name: String, ua: String?) {
    try {
      Dl.enqueue(this, url, name, ua ?: cur?.web?.settings?.userAgentString, CookieManager.getInstance().getCookie(url), cur?.web?.url)
      Toast.makeText(this, "Download started · Menu ▸ Downloads", Toast.LENGTH_LONG).show()
    } catch (e: Exception) { toast("Couldn't start this download") }
  }

  // ---------- fullscreen video
  @Suppress("DEPRECATION")
  private fun setFullscreen(on: Boolean) {
    window.decorView.systemUiVisibility = if (on) (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
      View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE) else View.SYSTEM_UI_FLAG_VISIBLE
    requestedOrientation = if (on) ActivityInfo.SCREEN_ORIENTATION_SENSOR else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
  }
  private fun exitCustomView() {
    val v = customView ?: return
    fsHost.removeView(v); fsHost.visibility = View.GONE
    customCb?.onCustomViewHidden(); customView = null; customCb = null
    setFullscreen(false); updateChip()
  }

  // ---------- web clients
  private val client = object : WebViewClient() {
    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
      val t = tabOf(view) ?: return
      t.media.clear()
      if (t === cur) { if (!address.hasFocus()) address.setText(url ?: ""); updateChip(); updateNav() }
    }
    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
      val r = request ?: return null
      if (!r.isForMainFrame && Shield.browserBlock(this@SmartBrowserActivity) && Shield.isBlocked(r.url.host)) {
        Shield.blocked.incrementAndGet()
        return WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
      }
      return null
    }
    override fun onPageFinished(view: WebView?, url: String?) {
      if (Shield.browserBlock(this@SmartBrowserActivity)) view?.evaluateJavascript(HIDE_ADS_JS, null)
      val t = tabOf(view) ?: return
      recordHistory(view?.title, url)
      if (t === cur) updateNav()
      // Only URLs the page itself requested; nothing is decrypted or extracted.
      val w = view ?: return
      w.evaluateJavascript("JSON.stringify(performance.getEntriesByType('resource').map(function(x){return x.name}))") { r ->
        try {
          val s = if (r == null) null else org.json.JSONTokener(r).nextValue() as? String
          if (s != null) { val a = org.json.JSONArray(s); for (i in 0 until minOf(a.length(), 300)) addMedia(t, a.getString(i)) }
        } catch (_: Exception) {}
        // Many players attach the actual source after the document's load event.
        collectDomMedia(w, t)
        w.postDelayed({ if (w.url == url) collectDomMedia(w, t) }, 1200)
        w.postDelayed({ if (w.url == url) collectDomMedia(w, t) }, 3500)
        w.postDelayed({ if (w.url == url) collectDomMedia(w, t) }, 7000)
      }
    }
    override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
      if (view != null && view === cur?.web) { if (!address.hasFocus()) address.setText(url ?: ""); updateNav() }
    }
    override fun onLoadResource(view: WebView?, url: String?) { if (url != null) addMedia(tabOf(view), url) }
    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
      val u = request?.url ?: return false
      val s = u.scheme?.lowercase()
      if (s == "http" || s == "https") return false
      if (s == "intent") {
        try {
          val fb = Intent.parseUri(u.toString(), Intent.URI_INTENT_SCHEME).getStringExtra("browser_fallback_url")
          if (fb != null && (fb.startsWith("http://") || fb.startsWith("https://"))) view?.loadUrl(fb)
        } catch (_: Exception) {}
        return true
      }
      if (s in listOf("tel", "mailto", "sms", "geo")) { try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Exception) {} }
      return true
    }
    override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
      if (view == null || request == null || !request.isForMainFrame) return
      val url = request.url.toString()
      val u = TextUtils.htmlEncode(url); val msg = TextUtils.htmlEncode(error?.description?.toString() ?: "The page failed to load")
      view.loadDataWithBaseURL(url, "<html><head><meta name='viewport' content='width=device-width,initial-scale=1'><style>body{font-family:sans-serif;padding:32px;color-scheme:light dark}</style></head>" +
        "<body><h2>Can't open this page</h2><p>$msg</p><p style='word-break:break-all;opacity:.7'>$u</p><p><a href='$u'>Try again</a></p></body></html>", "text/html", "utf-8", url)
    }
    // Answers the proxy's own username/password request (the host reported is the proxy server).
    override fun onReceivedHttpAuthRequest(view: WebView?, handler: HttpAuthHandler?, host: String?, realm: String?) {
      val c = this@SmartBrowserActivity
      if (handler != null && NetProxy.enabled(c) && host == NetProxy.host(c) && NetProxy.user(c).isNotBlank()) handler.proceed(NetProxy.user(c), NetProxy.pass(c)) else handler?.cancel()
    }
    override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: android.net.http.SslError?) {
      handler?.cancel()
      val url = error?.url ?: ""
      view?.loadDataWithBaseURL(url, "<html><head><meta name='viewport' content='width=device-width,initial-scale=1'><style>body{font-family:sans-serif;padding:32px;color-scheme:light dark}</style></head>" +
        "<body><h2>Connection not secure</h2><p>This site's security certificate isn't valid, so ESDY blocked it.</p><p style='word-break:break-all;opacity:.7'>" + TextUtils.htmlEncode(url) + "</p></body></html>", "text/html", "utf-8", url)
    }
    // A crashed or killed page process would otherwise close the whole app.
    override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
      val t = tabOf(view) ?: return true
      val u = view?.url; val only = tabs.size == 1
      toast("This tab ran out of memory and was reloaded")
      closeTab(t)
      if (u != null && u.startsWith("http")) { if (only) tabs.lastOrNull()?.web?.loadUrl(u) else openTab(u) }
      return true
    }
  }

  private val chrome = object : WebChromeClient() {
    override fun onProgressChanged(view: WebView?, newProgress: Int) {
      val t = tabOf(view) ?: return
      t.progress = newProgress; if (t === cur) applyProgress(newProgress)
    }
    override fun onReceivedTitle(view: WebView?, title: String?) { tabOf(view)?.title = title ?: "" }
    override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean {
      if (!isUserGesture || resultMsg == null) return false   // blocks pop-up spam; real link taps open a new tab
      val t = openTab(null)
      (resultMsg.obj as WebView.WebViewTransport).webView = t.web; resultMsg.sendToTarget(); return true
    }
    override fun onCloseWindow(window: WebView?) { tabOf(window)?.let { closeTab(it) } }
    override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
      if (view == null) return
      if (customView != null) { callback?.onCustomViewHidden(); return }
      customView = view; customCb = callback
      fsHost.addView(view, FrameLayout.LayoutParams(-1, -1)); fsHost.visibility = View.VISIBLE
      setFullscreen(true); updateChip()
    }
    override fun onHideCustomView() { exitCustomView() }
    override fun onShowFileChooser(webView: WebView?, filePathCallback: ValueCallback<Array<Uri>>?, fileChooserParams: WebChromeClient.FileChooserParams?): Boolean {
      val p = fileChooserParams ?: return false
      fileCb?.onReceiveValue(null); fileCb = filePathCallback
      return try { chooser.launch(p.createIntent()); true } catch (_: Exception) { fileCb = null; false }
    }
  }

  @SuppressLint("SetJavaScriptEnabled")
  private fun newWeb(): WebView = WebView(this).apply {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.setSupportMultipleWindows(true)
    settings.javaScriptCanOpenWindowsAutomatically = false
    settings.setSupportZoom(true); settings.builtInZoomControls = true; settings.displayZoomControls = false
    settings.useWideViewPort = true; settings.loadWithOverviewMode = true
    settings.allowFileAccess = false; settings.allowContentAccess = false
    if (desktop) settings.userAgentString = DESKTOP_UA
    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
    webViewClient = client; webChromeClient = chrome
    setFindListener { active, total, done -> if (done && this === cur?.web) findCount.text = if (total == 0) "0" else "${active + 1}/$total" }
    setDownloadListener { url, ua, cd, mime, len -> if (url != null) askDownload(url, ua, cd, mime, len) }
  }

  // ---------- lifecycle
  override fun onBackPressed() {
    when {
      customView != null -> exitCustomView()
      findBar.visibility == View.VISIBLE -> closeFind()
      cur?.web?.canGoBack() == true -> cur?.web?.goBack()
      tabs.size > 1 -> cur?.let { closeTab(it) }
      else -> super.onBackPressed()
    }
  }
  override fun onPause() { cur?.web?.onPause(); CookieManager.getInstance().flush(); super.onPause() }
  override fun onResume() { super.onResume(); cur?.web?.onResume(); refreshStatusHint() }
  override fun onDestroy() {
    exitCustomView()
    fileCb?.onReceiveValue(null); fileCb = null
    tabs.forEach { it.web.stopLoading(); holder.removeView(it.web); it.web.destroy() }
    tabs.clear()
    super.onDestroy()
  }

  companion object {
    // Reads only media URLs exposed by ordinary HTML5 elements. Same-origin iframes are
    // inspectable; cross-origin frames, blob URLs, manifests and protected streams are not.
    private const val DOM_MEDIA_SCAN = """
      (function(){
        var out=[], seen={};
        function add(u,t){
          if(!u || typeof u!=='string' || seen[u]) return;
          if(u.indexOf('http://')!==0 && u.indexOf('https://')!==0) return;
          var low=u.toLowerCase().split('?')[0];
          if(low.endsWith('.m3u8') || low.endsWith('.mpd')) return;
          if(t && !(t.toLowerCase().indexOf('video/')===0 || t.toLowerCase().indexOf('audio/')===0)) return;
          seen[u]=1; out.push({url:u,type:t||''});
        }
        function scan(d){
          try {
            var els=d.querySelectorAll('video,audio,source');
            for(var i=0;i<els.length && out.length<80;i++){
              var e=els[i], tag=(e.tagName||'').toLowerCase();
              if((tag==='video' || tag==='audio') && (e.mediaKeys || e.webkitKeys)) continue;
              var u=(tag==='video' || tag==='audio') ? (e.currentSrc || e.src || '') : (e.src || '');
              var typ=e.getAttribute('type') || (tag==='video'?'video/*':(tag==='audio'?'audio/*':''));
              add(u,typ);
              if(tag==='video' || tag==='audio'){
                var ss=e.querySelectorAll('source');
                for(var j=0;j<ss.length && out.length<80;j++) add(ss[j].src,ss[j].getAttribute('type')||typ);
              }
            }
            var frames=d.querySelectorAll('iframe');
            for(var k=0;k<frames.length && out.length<80;k++){
              try { var fd=frames[k].contentDocument; if(fd) scan(fd); } catch(ignore) {}
            }
          } catch(ignore) {}
        }
        scan(document); return JSON.stringify(out);
      })();
    """
    private const val HIDE_ADS_JS = "(function(){try{var s=document.createElement('style');s.textContent='ins.adsbygoogle,.adsbygoogle,iframe[src*=\"doubleclick\"],iframe[src*=\"googlesyndication\"],[id^=\"google_ads\"],[id^=\"div-gpt-ad\"]{display:none!important}';document.head.appendChild(s)}catch(e){}})()"
    private const val HOME = "https://www.google.com"
    private const val DESKTOP_UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
  }
}
