package com.esdy.hqmediaplayer

import android.app.DownloadManager
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.net.URLDecoder

/**
 * ESDY's first-party direct-download module.
 * Android DownloadManager owns transfer execution and recovery; this screen owns
 * the ESDY queue/history view. It intentionally does not bypass DRM or site controls.
 */
class DownloadActivity : AppCompatActivity() {
  private data class Entry(val id: Long, val title: String, val status: Int, val soFar: Long, val total: Long, val reason: Int)
  private lateinit var manager: DownloadManager
  private lateinit var list: LinearLayout
  private lateinit var summary: TextView
  private val prefs by lazy { getSharedPreferences("esdy_downloads", 0) }
  private val handler = Handler(Looper.getMainLooper())
  private val poll = object : Runnable { override fun run() { refresh(); handler.postDelayed(this, 1500) } }
  private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
    val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(28), dp(12), dp(12)); setBackgroundColor(T.bg(this@DownloadActivity)) }
    root.addView(TextView(this).apply {
      text = "←   ESDY Downloads"; textSize = 22f; setTextColor(T.text(this@DownloadActivity))
      setPadding(dp(6), dp(10), dp(6), dp(14)); setOnClickListener { finish() }
    })
    root.addView(TextView(this).apply {
      text = "Direct downloads for files you are authorized to save. Streaming sites, DRM and protected content are not bypassed."
      textSize = 12f; setTextColor(T.sub(this@DownloadActivity)); setPadding(dp(6), 0, dp(6), dp(10))
    })
    val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    actions.addView(Button(this).apply { text = "＋ Add link"; setOnClickListener { addLink() } }, LinearLayout.LayoutParams(0, -2, 1f))
    actions.addView(Button(this).apply { text = "Refresh"; setOnClickListener { refresh() } }, LinearLayout.LayoutParams(0, -2, 1f))
    actions.addView(Button(this).apply { text = "Browser"; setOnClickListener { startActivity(Intent(this@DownloadActivity, SmartBrowserActivity::class.java)) } }, LinearLayout.LayoutParams(0, -2, 1f))
    root.addView(actions)
    summary = TextView(this).apply { textSize = 12f; setTextColor(T.sub(this@DownloadActivity)); setPadding(dp(6), dp(10), dp(6), dp(8)) }
    root.addView(summary)
    val scroll = ScrollView(this)
    list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    scroll.addView(list)
    root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
    setContentView(root)
    refresh()
    val incoming = intent.getStringExtra("download_url") ?: if (intent.action == Intent.ACTION_SEND) intent.getStringExtra(Intent.EXTRA_TEXT) else null
    if (!incoming.isNullOrBlank()) { enqueue(incoming.trim()); intent.removeExtra("download_url") }
  }

  override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); val incoming = intent.getStringExtra("download_url") ?: intent.getStringExtra(Intent.EXTRA_TEXT); if (!incoming.isNullOrBlank()) enqueue(incoming.trim()) }

  override fun onResume() { super.onResume(); handler.post(poll) }
  override fun onPause() { super.onPause(); handler.removeCallbacks(poll) }

  private fun addLink() {
    val field = EditText(this).apply { hint = "https://example.com/video.mp4"; isSingleLine = true }
    AlertDialog.Builder(this).setTitle("Add a direct download link")
      .setMessage("Use a direct HTTP or HTTPS file URL. Some servers may not support resumable or multi-part downloads.")
      .setView(field).setPositiveButton("Download") { _, _ -> enqueue(field.text.toString().trim()) }
      .setNegativeButton("Cancel", null).show()
  }

  private fun enqueue(raw: String) {
    try {
      val uri = Uri.parse(raw)
      if (uri.scheme !in listOf("http", "https") || uri.host.isNullOrBlank()) throw IllegalArgumentException()
      var name = uri.lastPathSegment?.let { URLDecoder.decode(it, "UTF-8") }?.substringAfterLast('/') ?: ""
      name = name.substringBefore('?').replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_").take(120)
      if (name.isBlank() || !name.contains('.')) name = "esdy_download_${System.currentTimeMillis()}.bin"
      val req = DownloadManager.Request(uri).setTitle(name)
        .setDescription("ESDY HQ Media Player")
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        .setAllowedOverMetered(true).setAllowedOverRoaming(false)
        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "ESDY/$name")
      val id = manager.enqueue(req)
      prefs.edit().putStringSet("ids", (prefs.getStringSet("ids", emptySet()) ?: emptySet()).toMutableSet().apply { add(id.toString()) }).putString("url_$id", raw).apply()
      Toast.makeText(this, "Added to ESDY download queue", Toast.LENGTH_SHORT).show()
      refresh()
    } catch (_: Exception) {
      Toast.makeText(this, "Please enter a valid direct HTTP or HTTPS file link", Toast.LENGTH_LONG).show()
    }
  }

  private fun entries(): List<Entry> {
    val ids = (prefs.getStringSet("ids", emptySet()) ?: emptySet()).mapNotNull { it.toLongOrNull() }
    if (ids.isEmpty()) return emptyList()
    val c = manager.query(DownloadManager.Query().setFilterById(*ids.toLongArray()))
    val out = ArrayList<Entry>()
    c.use {
      val iId = it.getColumnIndex(DownloadManager.COLUMN_ID)
      val iTitle = it.getColumnIndex(DownloadManager.COLUMN_TITLE)
      val iStatus = it.getColumnIndex(DownloadManager.COLUMN_STATUS)
      val iSo = it.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
      val iTotal = it.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
      val iReason = it.getColumnIndex(DownloadManager.COLUMN_REASON)
      while (it.moveToNext()) out.add(Entry(it.getLong(iId), it.getString(iTitle) ?: "Download", it.getInt(iStatus), it.getLong(iSo), it.getLong(iTotal), it.getInt(iReason)))
    }
    return out.sortedByDescending { it.id }
  }

  private fun refresh() {
    if (!::list.isInitialized) return
    val rows = entries()
    list.removeAllViews()
    val active = rows.count { it.status == DownloadManager.STATUS_RUNNING || it.status == DownloadManager.STATUS_PENDING }
    summary.text = "${rows.size} saved download(s)  ·  $active active"
    if (rows.isEmpty()) {
      list.addView(TextView(this).apply { text = "No downloads yet. Tap Add link to start a direct file download."; textSize = 14f; setTextColor(T.sub(this@DownloadActivity)); setPadding(dp(12), dp(28), dp(12), dp(28)) })
      return
    }
    rows.forEach { e ->
      val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(12)); background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(T.card(this@DownloadActivity)) } }
      card.addView(TextView(this).apply { text = e.title; textSize = 15f; setTextColor(T.text(this@DownloadActivity)); maxLines = 2 })
      val label = when (e.status) {
        DownloadManager.STATUS_PENDING -> "Waiting"
        DownloadManager.STATUS_RUNNING -> "Downloading"
        DownloadManager.STATUS_PAUSED -> "Paused by Android"
        DownloadManager.STATUS_SUCCESSFUL -> "Completed"
        DownloadManager.STATUS_FAILED -> "Failed (code ${e.reason})"
        else -> "Status unavailable"
      }
      val progress = if (e.total > 0) (e.soFar * 100 / e.total).toInt().coerceIn(0, 100) else 0
      card.addView(TextView(this).apply {
        text = if (e.total > 0) "$label  ·  $progress%  ·  ${human(e.soFar)} / ${human(e.total)}" else "$label  ·  ${human(e.soFar)}"
        textSize = 12f; setTextColor(T.sub(this@DownloadActivity)); setPadding(0, dp(5), 0, dp(5))
      })
      if (e.status == DownloadManager.STATUS_RUNNING || e.status == DownloadManager.STATUS_PENDING) {
        card.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; this.progress = progress })
      }
      card.setOnClickListener { options(e) }
      val wrap = FrameLayout(this).apply { setPadding(0, dp(4), 0, dp(4)); addView(card) }
      list.addView(wrap)
    }
  }

  private fun options(e: Entry) {
    val items = if (e.status == DownloadManager.STATUS_SUCCESSFUL) arrayOf("Open file", "Remove from ESDY list and delete download")
      else if (e.status == DownloadManager.STATUS_FAILED) arrayOf("Retry download", "Remove from ESDY list")
      else arrayOf("Cancel download", "Remove from ESDY list")
    AlertDialog.Builder(this).setTitle(e.title).setItems(items) { _, which ->
      when {
        e.status == DownloadManager.STATUS_SUCCESSFUL && which == 0 -> open(e.id)
        e.status == DownloadManager.STATUS_FAILED && which == 0 -> prefs.getString("url_${e.id}", null)?.let { enqueue(it) }
        e.status != DownloadManager.STATUS_SUCCESSFUL && which == 0 -> manager.remove(e.id)
        else -> {
          // Removing an active row must also stop the underlying Android transfer.
          manager.remove(e.id)
          val ids = (prefs.getStringSet("ids", emptySet()) ?: emptySet()).toMutableSet()
          ids.remove(e.id.toString()); prefs.edit().putStringSet("ids", ids).remove("url_${e.id}").apply()
        }
      }
      refresh()
    }.show()
  }

  private fun open(id: Long) {
    val uri = manager.getUriForDownloadedFile(id) ?: return Toast.makeText(this, "Downloaded file is not available", Toast.LENGTH_SHORT).show()
    val mime = manager.getMimeTypeForDownloadedFile(id) ?: "*/*"
    try { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
    catch (_: Exception) { Toast.makeText(this, "No app can open this file", Toast.LENGTH_SHORT).show() }
  }

  private fun human(n: Long): String = if (n < 0) "—" else if (n >= 1_073_741_824L) "%.2f GB".format(n / 1_073_741_824.0) else "%.1f MB".format(n / 1_048_576.0)
}
