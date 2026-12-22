package com.esdy.hqmediaplayer

import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicLong

/** ESDY Shield: ad / tracker domain filter shared by the phone-wide DNS shield (ShieldService) and the Smart Browser. */
object Shield {
  @Volatile var running = false
  val blocked = AtomicLong(0)
  val total = AtomicLong(0)
  @Volatile private var set: Set<String> = emptySet()
  @Volatile private var loaded = false
  private const val LIST_URL = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts"
  val PROVIDERS = listOf("Cloudflare (1.1.1.1)" to "1.1.1.1", "Google (8.8.8.8)" to "8.8.8.8", "Quad9 (9.9.9.9)" to "9.9.9.9", "AdGuard (94.140.14.14)" to "94.140.14.14")

  private fun p(c: Context) = c.getSharedPreferences("esdy_shield", Context.MODE_PRIVATE)
  fun doh(c: Context): Boolean = p(c).getBoolean("doh", true)
  fun setDoh(c: Context, v: Boolean) { p(c).edit().putBoolean("doh", v).apply() }
  fun upstream(c: Context): String = p(c).getString("upstream", "1.1.1.1") ?: "1.1.1.1"
  fun setUpstream(c: Context, v: String) { p(c).edit().putString("upstream", v).apply() }
  fun browserBlock(c: Context): Boolean = p(c).getBoolean("browser", true)
  fun setBrowserBlock(c: Context, v: Boolean) { p(c).edit().putBoolean("browser", v).apply() }
  fun size(): Int = set.size

  /** The hostname if Android's Private DNS is in "hostname" (strict) mode, otherwise null. In that mode Android cuts the internet while the Shield runs. */
  fun strictPrivateDnsName(c: Context): String? {
    if (Build.VERSION.SDK_INT < 28) return null
    return try {
      val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
      val net = cm.activeNetwork ?: return null
      cm.getLinkProperties(net)?.privateDnsServerName?.takeIf { it.isNotBlank() }
    } catch (_: Exception) { null }
  }

  @Synchronized fun ensureLoaded(c: Context) { if (!loaded) reload(c.applicationContext) }

  @Synchronized fun reload(c: Context) {
    val s = HashSet<String>()
    try { c.resources.openRawResource(R.raw.adhosts).bufferedReader().useLines { it.forEach { l -> add(s, l) } } } catch (_: Exception) {}
    try { val f = File(c.filesDir, "adhosts_ext.txt"); if (f.exists()) f.bufferedReader().useLines { it.forEach { l -> add(s, l) } } } catch (_: Exception) {}
    set = s; loaded = true
  }

  private fun add(s: HashSet<String>, line: String) {
    val l = line.substringBefore('#').trim(); if (l.isEmpty()) return
    val parts = l.split(Regex("\\s+"))
    val d = (if (parts.size >= 2) parts[1] else parts[0]).lowercase()
    if (d.contains('.') && d.any { it.isLetter() } && !d.contains('/') && !d.contains(':') && d != "localhost") s.add(d)
  }

  /** True if [host] or any parent domain (down to two labels) is in the filter. */
  fun isBlocked(host: String?): Boolean {
    if (host == null) return false
    var h = host.lowercase().trimEnd('.')
    val s = set
    while (true) {
      if (s.contains(h)) return true
      val i = h.indexOf('.'); if (i < 0) return false
      h = h.substring(i + 1)
      if (!h.contains('.')) return false
    }
  }

  /** Downloads the public StevenBlack hosts list (ads, trackers, malware) and merges it with the built-in list. [done] gets the new size, or -1. */
  fun updateLists(c: Context, done: (Int) -> Unit) {
    val app = c.applicationContext
    Thread {
      var n = -1
      try {
        val url = URL(LIST_URL); val px = NetProxy.javaProxy(app)
        val con = (if (px != null) url.openConnection(px) else url.openConnection()) as HttpURLConnection
        con.connectTimeout = 15000; con.readTimeout = 30000
        if (con.responseCode == 200) {
          val tmp = File(app.filesDir, "adhosts_ext.tmp")
          con.inputStream.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
          tmp.renameTo(File(app.filesDir, "adhosts_ext.txt")); reload(app); n = set.size
        }
        con.disconnect()
      } catch (_: Exception) {}
      Handler(Looper.getMainLooper()).post { done(n) }
    }.start()
  }
}
