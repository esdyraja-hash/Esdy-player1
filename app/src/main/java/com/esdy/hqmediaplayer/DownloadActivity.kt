package com.esdy.hqmediaplayer

import android.Manifest
import android.app.AlarmManager
import android.app.TimePickerDialog
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.text.format.DateFormat
import android.text.format.Formatter
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.util.Calendar
import java.util.Date

/**
 * ESDY Downloads: a download manager screen for direct file links - multi-connection downloads, pause/resume,
 * queue, speed limit, batch links with [1-20] wildcards, schedule and clipboard capture.
 * It does not extract streaming or protected media.
 */
class DownloadActivity : AppCompatActivity() {
  private class Row(val root: LinearLayout, val title: TextView, val info: TextView, val bar: ProgressBar, val btn: TextView)

  private lateinit var m: DlManager
  private lateinit var list: LinearLayout
  private lateinit var summary: TextView
  private lateinit var empty: TextView
  private val rows = HashMap<Long, Row>()
  private var shown = "?"
  private val handler = Handler(Looper.getMainLooper())
  private val tick = object : Runnable { override fun run() { refresh(); handler.postDelayed(this, 700) } }
  private val prefs by lazy { getSharedPreferences("esdy_dl_settings", 0) }
  private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
  private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
  private fun fmt(b: Long) = Formatter.formatShortFileSize(this, maxOf(0L, b))

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    m = DlManager.get(this)
    val c = this
    val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(28), dp(12), dp(12)); setBackgroundColor(T.bg(c)) }
    root.addView(TextView(this).apply {
      text = "←   ESDY Downloads"; textSize = 22f; setTextColor(T.text(c)); setPadding(dp(6), dp(10), dp(6), dp(10)); setOnClickListener { finish() }
    })
    val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    fun add(label: String, f: () -> Unit) = actions.addView(Button(this).apply { text = label; isAllCaps = false; setOnClickListener { f() } })
    add("＋ Add link") { addDialog() }; add("Batch") { batchDialog() }; add("Pause all") { m.pauseAll(); refresh() }
    add("Resume all") { m.resumeAll(); refresh() }; add("Settings") { settings() }
    add("Browser") { startActivity(Intent(this, SmartBrowserActivity::class.java)) }; add("Clear done") { m.clearFinished(); refresh() }
    root.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(actions) })
    summary = TextView(this).apply { textSize = 12f; setTextColor(T.sub(c)); setPadding(dp(6), dp(10), dp(6), dp(8)) }
    root.addView(summary)
    list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    empty = TextView(this).apply { text = "No downloads yet.\nTap Add link, paste a direct file link, or open the Browser."; textSize = 14f; setTextColor(T.sub(c)); setPadding(dp(8), dp(30), dp(8), 0) }
    root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
    setContentView(root)
    handleIntent(intent)
    if (!prefs.getBoolean("asked_perm", false)) {
      prefs.edit().putBoolean("asked_perm", true).apply()
      if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 11)
      else if (Build.VERSION.SDK_INT < 29 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 12)
    }
  }

  override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); handleIntent(intent) }
  private fun handleIntent(i: Intent?) {
    if (i == null) return
    val u = i.getStringExtra("download_url") ?: return
    i.removeExtra("download_url")
    addUrls(listOf(u))
  }
  override fun onResume() { super.onResume(); m.pump(); handler.post(tick) }
  override fun onPause() { handler.removeCallbacks(tick); super.onPause() }
  override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) checkClipboard() }

  // ---------- adding
  private fun clipUrl(): String {
    val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
    val t = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.trim() ?: return ""
    return if ((t.startsWith("http://") || t.startsWith("https://")) && !t.contains(' ') && !t.contains('\n')) t else ""
  }
  private fun checkClipboard() {
    val t = clipUrl(); if (t.isEmpty() || t == prefs.getString("last_clip", "")) return
    prefs.edit().putString("last_clip", t).apply()
    AlertDialog.Builder(this).setTitle("Download copied link?").setMessage(t)
      .setPositiveButton("Download") { _, _ -> addUrls(listOf(t)) }
      .setNeutralButton("Open in browser") { _, _ -> startActivity(Intent(this, SmartBrowserActivity::class.java).setData(Uri.parse(t))) }
      .setNegativeButton("Ignore", null).show()
  }
  private fun field(hint: String, lines: Int, prefill: String = ""): EditText = EditText(this).apply {
    this.hint = hint; setText(prefill); if (lines > 1) { minLines = lines; gravity = Gravity.TOP; isSingleLine = false } else { maxLines = 3 }
  }
  private fun padded(v: View): View = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(v) }
  private fun addDialog() {
    val f = field("https://example.com/file.zip", 1, clipUrl())
    AlertDialog.Builder(this).setTitle("Add download").setView(padded(f))
      .setPositiveButton("Download") { _, _ -> addUrls(listOf(f.text.toString())) }.setNegativeButton("Cancel", null).show()
  }
  private fun batchDialog() {
    val f = field("One link per line.\nWildcard: https://site/img[01-20].jpg", 6)
    AlertDialog.Builder(this).setTitle("Batch download").setView(padded(f))
      .setPositiveButton("Add all") { _, _ -> addUrls(f.text.toString().lines()) }.setNegativeButton("Cancel", null).show()
  }
  private fun addUrls(lines: List<String>) {
    var ok = 0; var bad = 0
    lines.map { it.trim() }.filter { it.isNotEmpty() }.flatMap { DlManager.expand(it) }.forEach { try { m.add(it); ok++ } catch (_: Exception) { bad++ } }
    toast(if (bad == 0) "$ok download(s) added" else "$ok added, $bad invalid link(s) skipped"); refresh()
  }

  // ---------- settings
  private fun settings() {
    val lim = if (m.speedLimitKb == 0) "Unlimited" else limitLabel(m.speedLimitKb)
    val sched = if (m.scheduleAt > 0) DateFormat.getTimeFormat(this).format(Date(m.scheduleAt)) else "Off"
    val items = arrayOf("Connections per download: ${m.connections}", "Simultaneous downloads: ${m.maxParallel}", "Speed limit: $lim", "Wi-Fi only: ${if (m.wifiOnly) "On" else "Off"}", "Schedule start: $sched")
    AlertDialog.Builder(this).setTitle("Download settings").setItems(items) { _, i ->
      when (i) {
        0 -> choose("Connections per download", listOf("1" to 1, "2" to 2, "4" to 4, "8 (recommended)" to 8, "16" to 16), m.connections) { m.connections = it }
        1 -> choose("Simultaneous downloads", listOf("1" to 1, "2" to 2, "3" to 3, "5" to 5), m.maxParallel) { m.maxParallel = it; m.pump() }
        2 -> choose("Speed limit", listOf("Unlimited" to 0, "256 KB/s" to 256, "512 KB/s" to 512, "1 MB/s" to 1024, "2 MB/s" to 2048, "5 MB/s" to 5120, "10 MB/s" to 10240), m.speedLimitKb) { m.speedLimitKb = it }
        3 -> { m.wifiOnly = !m.wifiOnly; toast("Wi-Fi only " + (if (m.wifiOnly) "on" else "off")); m.pump(); settings() }
        else -> if (m.scheduleAt > 0) AlertDialog.Builder(this).setTitle("Scheduled start").setMessage("Paused downloads start at $sched. Android Alarms & reminders access is required for reliable background scheduling.")
          .setPositiveButton("Change") { _, _ -> pickTime() }.setNeutralButton("Cancel schedule") { _, _ -> m.cancelSchedule(); toast("Schedule cancelled") }.setNegativeButton("Close", null).show()
        else pickTime()
      }
    }.setNegativeButton("Close", null).show()
  }
  private fun limitLabel(kb: Int) = if (kb >= 1024) "${kb / 1024} MB/s" else "$kb KB/s"
  private fun choose(title: String, opts: List<Pair<String, Int>>, current: Int, set: (Int) -> Unit) {
    AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(opts.map { it.first }.toTypedArray(), opts.indexOfFirst { it.second == current }) { d, w -> set(opts[w].second); d.dismiss(); settings() }.show()
  }
  private fun pickTime() {
    if (Build.VERSION.SDK_INT >= 31) {
      val alarms = getSystemService(ALARM_SERVICE) as AlarmManager
      if (!alarms.canScheduleExactAlarms()) {
        AlertDialog.Builder(this).setTitle("Allow scheduled downloads")
          .setMessage("Android requires ESDY to have Alarms & reminders access so scheduled downloads can reliably start in the background.")
          .setPositiveButton("Open settings") { _, _ ->
            try { startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))) }
            catch (_: Exception) { toast("Open Android Settings ▸ Apps ▸ ESDY HQ Media Player ▸ Alarms & reminders") }
          }
          .setNegativeButton("Cancel", null).show()
        return
      }
    }
    toast("Tip: pause downloads first. ESDY will start them at the scheduled time.")
    val cal = Calendar.getInstance()
    TimePickerDialog(this, { _, h, mi -> m.schedule(h, mi); toast("Scheduled downloads") }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), DateFormat.is24HourFormat(this)).show()
  }

  // ---------- list
  private fun refresh() {
    val ts = m.tasks.sortedByDescending { it.created }
    val ids = ts.joinToString(",") { it.id.toString() }
    if (ids != shown) { rebuild(ts); shown = ids }
    ts.forEach { t -> rows[t.id]?.let { bind(it, t) } }
    val active = m.activeCount()
    summary.text = "${ts.size} download(s) · $active active" + (if (active > 0) " · ${fmt(m.totalSpeed())}/s" else "") +
      (if (m.speedLimitKb > 0) " · limit ${limitLabel(m.speedLimitKb)}" else "") + (if (m.wifiOnly) " · Wi-Fi only" else "") + (if (NetProxy.enabled(this)) " · proxy on" else "") + (if (m.scheduleAt > 0) " · scheduled" else "")
  }
  private fun rebuild(ts: List<DlTask>) {
    list.removeAllViews(); rows.clear()
    if (ts.isEmpty()) { list.addView(empty); return }
    ts.forEach { t -> val r = makeRow(t); rows[t.id] = r; list.addView(r.root) }
  }
  private fun makeRow(t: DlTask): Row {
    val c = this
    val root = LinearLayout(c).apply {
      orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(12))
      background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(T.card(c)) }
      layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(10)) }
    }
    val top = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    val title = TextView(c).apply { textSize = 15f; setTextColor(T.text(c)); maxLines = 2; ellipsize = TextUtils.TruncateAt.MIDDLE }
    val info = TextView(c).apply { textSize = 12f; setTextColor(T.sub(c)); setPadding(0, dp(3), 0, dp(7)) }
    col.addView(title); col.addView(info)
    val btn = TextView(c).apply { textSize = 24f; gravity = Gravity.CENTER; setTextColor(T.accent(c)) }
    top.addView(col, LinearLayout.LayoutParams(0, -2, 1f)); top.addView(btn, LinearLayout.LayoutParams(dp(52), dp(52)))
    val bar = ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000; progressTintList = ColorStateList.valueOf(T.accent(c)) }
    root.addView(top); root.addView(bar, LinearLayout.LayoutParams(-1, dp(4)))
    root.setOnClickListener { options(t) }
    btn.setOnClickListener { primary(t) }
    return Row(root, title, info, bar, btn)
  }
  private fun clock(sec: Long): String { val h = sec / 3600; val mi = (sec % 3600) / 60; val s = sec % 60; return if (h > 0) "%d:%02d:%02d".format(h, mi, s) else "%d:%02d".format(mi, s) }
  private fun bind(r: Row, t: DlTask) {
    r.title.text = t.name
    val dl = t.downloaded; val tot = t.total
    val pct = if (tot > 0) (dl * 100 / tot).toInt() else 0
    r.bar.progress = if (tot > 0) (dl * 1000 / tot).toInt() else 0
    r.bar.isIndeterminate = t.state == DlState.RUNNING && tot <= 0
    val sizes = if (tot > 0) "${fmt(dl)} / ${fmt(tot)}" else fmt(dl)
    r.info.text = when (t.state) {
      DlState.RUNNING -> if (!t.probed) "Connecting…" else "$pct% · $sizes · ${fmt(t.speed)}/s" + (if (t.speed > 0 && tot > 0) " · ${clock((tot - dl) / t.speed)} left" else "") + " · ${t.conns}x"
      DlState.QUEUED -> if (m.blockedByWifi()) "Waiting for Wi-Fi" else "Queued"
      DlState.PAUSED -> "Paused · $pct% · $sizes" + (if (!t.resumable && t.probed) " · restarts from 0" else "")
      DlState.FAILED -> "Failed: ${t.error} · tap ↻ to retry"
      else -> "Completed · ${fmt(if (tot > 0) tot else dl)} · ${t.category}"
    }
    r.btn.text = when (t.state) { DlState.RUNNING, DlState.QUEUED -> "⏸"; DlState.PAUSED -> "▶"; DlState.FAILED -> "↻"; else -> "▶" }
  }
  private fun primary(t: DlTask) {
    when (t.state) {
      DlState.RUNNING, DlState.QUEUED -> m.pause(t)
      DlState.PAUSED, DlState.FAILED -> m.resume(t)
      else -> openFile(t)
    }
    refresh()
  }
  private fun options(t: DlTask) {
    val acts = ArrayList<Pair<String, () -> Unit>>()
    fun act(label: String, f: () -> Unit) { acts.add(label to f) }
    if (t.state == DlState.DONE) { act("Open") { openFile(t) }; act("Share file") { share(t) } }
    else { act(if (t.state == DlState.RUNNING || t.state == DlState.QUEUED) "Pause" else if (t.state == DlState.FAILED) "Retry" else "Resume") { primary(t) }; act("Edit link") { editLink(t) } }
    act("Copy link") { (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("link", t.url)); toast("Link copied") }
    act("Remove from list") { m.remove(t, false); refresh() }
    if (t.state == DlState.DONE) act("Delete file too") {
      AlertDialog.Builder(this).setTitle("Delete file?").setMessage(t.name).setPositiveButton("Delete") { _, _ -> m.remove(t, true); refresh() }.setNegativeButton("Cancel", null).show()
    }
    AlertDialog.Builder(this).setTitle(t.name).setItems(acts.map { it.first }.toTypedArray()) { _, i -> acts[i].second() }.show()
  }
  private fun editLink(t: DlTask) {
    val f = field("https://", 1, t.url)
    AlertDialog.Builder(this).setTitle("Edit link").setMessage("Use this when a link expired. Progress is kept.").setView(padded(f))
      .setPositiveButton("Save & resume") { _, _ ->
        val u = f.text.toString().trim()
        if (u.startsWith("http://") || u.startsWith("https://")) { m.setUrl(t, u); m.resume(t); refresh() } else toast("Enter a valid HTTP/HTTPS link")
      }.setNegativeButton("Cancel", null).show()
  }
  private fun openFile(t: DlTask) {
    if (t.outUri.isBlank()) { toast("File not available"); return }
    val uri = Uri.parse(t.outUri); val mime = t.mimeType()
    try {
      if (mime.startsWith("video/") || mime.startsWith("audio/")) startActivity(Intent(this, PlayerActivity::class.java).setData(uri))
      else startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    } catch (_: Exception) { toast("No app can open this file") }
  }
  private fun share(t: DlTask) {
    if (t.outUri.isBlank()) return
    try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(t.mimeType()).putExtra(Intent.EXTRA_STREAM, Uri.parse(t.outUri)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share file")) } catch (_: Exception) { toast("Couldn't share this file") }
  }
}
