package com.esdy.hqmediaplayer

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.webkit.*
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/** Built-in browser that offers downloads only for clearly exposed direct media files. */
class SmartBrowserActivity : AppCompatActivity() {
  private lateinit var web: WebView
  private lateinit var address: EditText
  private lateinit var status: TextView
  private lateinit var downloadChip: TextView
  private var pendingMediaUrl = ""
  private val offered = LinkedHashSet<String>()
  private var lastOffered = ""
  private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

  @SuppressLint("SetJavaScriptEnabled")
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(24), dp(8), dp(8)); setBackgroundColor(T.bg(this@SmartBrowserActivity)) }
    val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    bar.addView(Button(this).apply { text = "‹"; setOnClickListener { if (web.canGoBack()) web.goBack() else finish() } })
    address = EditText(this).apply { hint = "Search or enter website"; isSingleLine = true; textSize = 14f; setTextColor(T.text(this@SmartBrowserActivity)); setHintTextColor(T.sub(this@SmartBrowserActivity)); setOnEditorActionListener { _, _, _ -> navigate(); true } }
    bar.addView(address, LinearLayout.LayoutParams(0, dp(48), 1f))
    bar.addView(Button(this).apply { text = "Go"; setOnClickListener { navigate() } })
    root.addView(bar)
    status = TextView(this).apply { text = "ESDY Smart Browser · downloads offered for direct media files only"; textSize = 11f; setTextColor(T.sub(this@SmartBrowserActivity)); setPadding(dp(6), dp(5), dp(6), dp(5)) }
    root.addView(status)
    web = WebView(this).apply {
      settings.javaScriptEnabled = true
      settings.domStorageEnabled = true
      settings.javaScriptCanOpenWindowsAutomatically = false
      settings.setSupportMultipleWindows(false)
      webViewClient = object : WebViewClient() {
        override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) { address.setText(url ?: ""); status.text = "Loading…" }
        override fun onPageFinished(view: WebView?, url: String?) {
          status.text = "Looking for direct downloadable media…"
          // Inspect only URLs exposed by the page itself; no stream decryption or protected-source extraction.
          view?.evaluateJavascript("(function(){return performance.getEntriesByType('resource').map(x=>x.name).filter(Boolean).join('\\n')})()") { result ->
            val decoded = result?.trim('"')?.replace("\\n", "\n") ?: ""
            decoded.lines().take(100).forEach { candidate -> if (isDirectMedia(candidate)) offer(candidate) }
            if (lastOffered.isBlank()) status.text = "Page loaded · direct media detection active"
          }
        }
        override fun onLoadResource(view: WebView?, url: String?) { if (url != null && isDirectMedia(url)) offer(url) }
        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
          val u = request?.url ?: return false
          if (u.scheme !in listOf("http", "https")) return true
          return false
        }
      }
      setDownloadListener { url, _, contentDisposition, mimeType, _ ->
        if (url != null && isDirectMedia(url, mimeType)) offer(url, contentDisposition, mimeType)
        else Toast.makeText(this@SmartBrowserActivity, "This download type is not supported here", Toast.LENGTH_SHORT).show()
      }
    }
    val browserFrame = FrameLayout(this)
    browserFrame.addView(web, FrameLayout.LayoutParams(-1, -1))
    downloadChip = TextView(this).apply {
      text = "⬇ Download"
      textSize = 12f
      setTextColor(Color.WHITE)
      setPadding(dp(12), dp(7), dp(12), dp(7))
      setBackgroundColor(Color.rgb(22, 132, 76))
      elevation = dp(8).toFloat()
      visibility = View.GONE
      setOnClickListener {
        val target = pendingMediaUrl
        if (target.isNotBlank()) startActivity(Intent(this@SmartBrowserActivity, DownloadActivity::class.java).putExtra("download_url", target))
      }
    }
    val chipParams = FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply {
      topMargin = dp(12); marginEnd = dp(12)
    }
    browserFrame.addView(downloadChip, chipParams)
    root.addView(browserFrame, LinearLayout.LayoutParams(-1, 0, 1f))
    val bottom = LinearLayout(this).apply { gravity = Gravity.CENTER; orientation = LinearLayout.HORIZONTAL }
    bottom.addView(Button(this).apply { text = "Home"; setOnClickListener { web.loadUrl("https://www.google.com") } })
    bottom.addView(Button(this).apply { text = "Downloads"; setOnClickListener { startActivity(Intent(this@SmartBrowserActivity, DownloadActivity::class.java)) } })
    bottom.addView(Button(this).apply { text = "Share page"; setOnClickListener { val u = web.url ?: return@setOnClickListener; startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, u), "Share page")) } })
    root.addView(bottom)
    setContentView(root)
    val shared = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
    val initial = intent.dataString ?: shared.lines().firstOrNull { it.startsWith("http://") || it.startsWith("https://") }.orEmpty()
    if (initial.isNotBlank()) load(initial) else web.loadUrl("https://www.google.com")
  }

  private fun navigate() {
    var value = address.text.toString().trim()
    if (value.isBlank()) return
    if (!value.contains("://")) value = if (value.contains(".") && !value.contains(" ")) "https://$value" else "https://www.google.com/search?q=" + Uri.encode(value)
    load(value)
  }
  private fun load(value: String) {
    val u = Uri.parse(value)
    if (u.scheme !in listOf("http", "https") || u.host.isNullOrBlank()) { Toast.makeText(this, "Enter a valid website address", Toast.LENGTH_SHORT).show(); return }
    web.loadUrl(value)
  }
  private fun isDirectMedia(raw: String, mime: String? = null): Boolean {
    val u = try { Uri.parse(raw) } catch (_: Exception) { return false }
    if (u.scheme !in listOf("http", "https") || u.host.isNullOrBlank()) return false
    val path = (u.path ?: "").lowercase()
    if (path.endsWith(".m3u8") || path.endsWith(".mpd") || path.endsWith(".mp4.m3u8")) return false
    val ext = listOf(".mp4", ".m4v", ".webm", ".mov", ".mkv", ".3gp", ".mp3", ".m4a", ".aac", ".ogg", ".flac", ".wav")
    return ext.any { path.endsWith(it) } || mime?.lowercase()?.let { it.startsWith("video/") || it.startsWith("audio/") } == true
  }
  private fun offer(url: String, disposition: String? = null, mimeType: String? = null) {
    if (!isDirectMedia(url, mimeType) || isFinishing) return
    runOnUiThread {
      pendingMediaUrl = url
      downloadChip.visibility = View.VISIBLE
      status.text = "Direct media found · tap the small Download button"
    }
  }
  override fun onBackPressed() { if (::web.isInitialized && web.canGoBack()) web.goBack() else super.onBackPressed() }
  override fun onDestroy() { if (::web.isInitialized) { web.stopLoading(); web.destroy() }; super.onDestroy() }
}
