package com.esdy.hqmediaplayer

import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class DiagActivity : AppCompatActivity() {
  private lateinit var box: LinearLayout
  private fun dp(x: Int) = (x * resources.displayMetrics.density).toInt()
  private fun line(ok: Boolean?, t: String) { runOnUiThread { box.addView(TextView(this).apply { text = (if (ok == null) "•  " else if (ok) "✔  " else "✘  ") + t; textSize = 15f; setPadding(dp(18), dp(8), dp(18), dp(8))
    setTextColor(if (ok == null) T.sub(this@DiagActivity) else if (ok) 0xFF2E9E57.toInt() else 0xFFE0402B.toInt()) }) } }
  override fun onCreate(b: Bundle?) { super.onCreate(b); val me = this
    val sv = ScrollView(me).apply { background = T.bgDrawable(me) }
    box = LinearLayout(me).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(30), 0, dp(24)) }; sv.addView(box); setContentView(sv)
    box.addView(TextView(me).apply { text = "←   Check online features"; textSize = 22f; setTextColor(T.text(me)); setPadding(dp(18), dp(12), dp(18), dp(10)); setOnClickListener { finish() } })
    Thread { runTests() }.start() }
  private fun get(u: String, method: String): Int { val c = URL(u).openConnection() as HttpURLConnection; c.connectTimeout = 8000; c.readTimeout = 8000; c.requestMethod = method; c.setRequestProperty("User-Agent", "ESDY-Player")
    return try { c.responseCode } finally { c.disconnect() } }
  private fun exitReasons() { if (android.os.Build.VERSION.SDK_INT < 30) return
    try { val am = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
      for (x in am.getHistoricalProcessExitReasons(packageName, 0, 6)) { val why = when (x.reason) { 1 -> "exited itself"; 2 -> "killed by a signal"; 3 -> "low memory"; 4 -> "JAVA CRASH"; 5 -> "NATIVE CRASH"; 6 -> "not responding"; 7 -> "failed to start"; 10 -> "user request"; 11 -> "user stopped"; else -> "code ${x.reason}" }
        line(null, "Last exit: ${x.processName?.substringAfterLast(':') ?: "main"} · $why · ${x.description ?: ""}") } } catch (e: Throwable) {} }
  private fun runTests() {
    line(null, "Testing… this takes about 15 seconds")
    try { val c = get("https://connectivitycheck.gstatic.com/generate_204", "GET"); line(c in 200..299, "Internet access (code $c)") } catch (e: Exception) { line(false, "No internet access (${e.javaClass.simpleName}). Turn on Wi-Fi or mobile data.") }
    try { val c = get("https://iptv-org.github.io/iptv/countries/in.m3u", "HEAD"); line(c == 200, "TV playlist server reachable (code $c)") } catch (e: Exception) { line(false, "Cannot reach the TV playlist server (${e.javaClass.simpleName})") }
    try { val st = packageManager.getApplicationEnabledSetting("com.android.providers.downloads"); line(st != PackageManager.COMPONENT_ENABLED_STATE_DISABLED && st != PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER, "Android download manager is enabled") } catch (e: Exception) { line(null, "Download manager status unknown") }
    try { val f = File(getExternalFilesDir(null), "diag.tmp"); f.writeText("ok"); f.delete(); line(true, "App storage is writable") } catch (e: Exception) { line(false, "Cannot write to app storage: $e") }
    try { packageManager.getPackageInfo("com.utorrent.client", 0); line(true, "uTorrent app is installed") } catch (e: Exception) { line(null, "uTorrent app not installed (optional). The built-in torrent downloader does not need it.") }
    TorrentBridge.start(this); var waited = 0; var ok = false; var err = ""
    while (waited < 15000) { val q = TorrentBridge.read(this); if (q.alive && q.ready) { ok = true; break }; if (q.alive && q.error.isNotEmpty()) { err = q.error; break }; Thread.sleep(500); waited += 500 }
    if (ok) line(true, "Built-in torrent engine started") else line(false, "Torrent engine problem: " + err.ifEmpty { "it did not start. It may have crashed, see the exit report below." })
    exitReasons()
    line(null, "Done. If something shows a red mark, take a screenshot of this screen and send it to the developer.") }
}
