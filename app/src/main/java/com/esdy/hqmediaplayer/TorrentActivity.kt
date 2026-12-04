package com.esdy.hqmediaplayer

import android.content.ContentValues
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.frostwire.jlibtorrent.TorrentHandle
import java.io.File

class TorrentActivity : AppCompatActivity() {
  class Row(val hd: TorrentHandle, val name: String, val prog: Int, val sub: String, val done: Boolean)
  private val h = Handler(Looper.getMainLooper()); private val pending = ArrayList<(TorrentService) -> Unit>()
  private lateinit var lv: ListView; private lateinit var info: TextView; private var rows = listOf<Row>()
  private val AUD = listOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "wma"); private val VID = listOf("mp4", "mkv", "avi", "mov", "webm", "flv", "wmv", "3gp", "ts", "m4v")
  private fun dp(x: Int) = (x * resources.displayMetrics.density).toInt()
  private fun size(b: Long) = if (b >= 1073741824L) "%.2f GB".format(b / 1073741824.0) else "%.1f MB".format(b / 1048576.0)

  private val adapter = object : BaseAdapter() {
    override fun getCount() = rows.size; override fun getItem(i: Int) = rows[i]; override fun getItemId(i: Int) = i.toLong()
    override fun getView(i: Int, v: View?, p: ViewGroup): View { val r = rows[i]; val me = this@TorrentActivity
      val card = LinearLayout(me).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(12)); background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(T.card(me)) } }
      card.addView(TextView(me).apply { text = r.name; textSize = 15f; setTextColor(T.text(me)); maxLines = 2 })
      card.addView(ProgressBar(me, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000; progress = r.prog; progressTintList = ColorStateList.valueOf(T.accent(me)) })
      card.addView(TextView(me).apply { text = r.sub; textSize = 12f; setTextColor(T.sub(me)) })
      return FrameLayout(me).apply { setPadding(dp(12), dp(5), dp(12), dp(5)); addView(card) } } }
  private val poll = object : Runnable { override fun run() { refresh(); h.postDelayed(this, 1000) } }

  override fun onCreate(b: Bundle?) { super.onCreate(b); val me = this
    val root = LinearLayout(me).apply { orientation = LinearLayout.VERTICAL; background = T.bgDrawable(me); setPadding(0, dp(30), 0, 0) }
    root.addView(TextView(me).apply { text = "←   Torrents"; textSize = 22f; setTextColor(T.text(me)); setPadding(dp(18), dp(12), dp(18), dp(6)); setOnClickListener { finish() } })
    val bar = LinearLayout(me).apply { setPadding(dp(12), 0, dp(12), 0) }
    bar.addView(Button(me).apply { text = "＋ Magnet link"; setOnClickListener { magnetDlg() } }, LinearLayout.LayoutParams(0, -2, 1f))
    bar.addView(Button(me).apply { text = ".torrent file"; setOnClickListener { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE), 31) } }, LinearLayout.LayoutParams(0, -2, 1f))
    root.addView(bar)
    info = TextView(me).apply { textSize = 12f; setTextColor(T.sub(me)); setPadding(dp(18), dp(6), dp(18), dp(6)) }; root.addView(info)
    lv = ListView(me).apply { divider = null; this.adapter = this@TorrentActivity.adapter }; root.addView(lv, LinearLayout.LayoutParams(-1, -1)); setContentView(root)
    lv.setOnItemClickListener { _, _, i, _ -> val r = rows[i]
      AlertDialog.Builder(me).setTitle(r.name).setItems(arrayOf("Files", "Pause", "Resume", "Remove (keep files)", "Remove and delete files")) { _, w ->
        when (w) { 0 -> filesDlg(r); 1 -> try { r.hd.pause() } catch (_: Throwable) {}; 2 -> try { r.hd.resume() } catch (_: Throwable) {}; 3 -> TorrentService.instance?.remove(r.hd, false); else -> TorrentService.instance?.remove(r.hd, true) } }.show() }
    handleIntent(intent)
  }
  override fun onNewIntent(i: Intent?) { super.onNewIntent(i); setIntent(i); handleIntent(i) }
  override fun onResume() { super.onResume(); h.post(poll) }
  override fun onPause() { super.onPause(); h.removeCallbacks(poll) }
  private fun withService(f: (TorrentService) -> Unit) { val s = TorrentService.instance; if (s != null && s.ready) f(s) else { pending.add(f); TorrentService.start(this) } }
  private fun handleIntent(i: Intent?) { val it0 = i ?: return; val d = it0.data ?: return
    if (d.scheme == "magnet") { withService { it.addMagnet(d.toString()) }; Toast.makeText(this, "Magnet link added", Toast.LENGTH_SHORT).show() }
    else if ((it0.type ?: "").contains("torrent") || (d.path ?: "").endsWith(".torrent")) importTorrent(d) }
  private fun importTorrent(u: Uri) { try { val f = File(cacheDir, "t_" + System.currentTimeMillis() + ".torrent"); contentResolver.openInputStream(u)!!.use { inp -> f.outputStream().use { inp.copyTo(it) } }
    withService { it.addFile(f) }; Toast.makeText(this, "Torrent added", Toast.LENGTH_SHORT).show() } catch (e: Exception) { Toast.makeText(this, "Cannot read this .torrent file", Toast.LENGTH_LONG).show() } }
  override fun onActivityResult(r: Int, c: Int, d: Intent?) { val u = d?.data ?: return; if (r == 31) importTorrent(u) }
  private fun magnetDlg() { val et = EditText(this); et.hint = "magnet link or link to a .torrent file"
    AlertDialog.Builder(this).setTitle("Add a magnet link").setMessage("Only download files you have the right to.").setView(et)
      .setPositiveButton("Download") { _, _ -> val m = et.text.toString().trim(); if (m.startsWith("magnet:")) { withService { it.addMagnet(m) }; Toast.makeText(this, "Link added", Toast.LENGTH_SHORT).show() } else if (m.startsWith("http")) fetchTorrent(m) else Toast.makeText(this, "Paste a magnet link or a link to a .torrent file", Toast.LENGTH_LONG).show() }.setNegativeButton("Cancel", null).show() }

  private fun fetchTorrent(url: String) { Toast.makeText(this, "Fetching the .torrent file…", Toast.LENGTH_SHORT).show()
    Thread { try { val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection; c.connectTimeout = 15000; c.readTimeout = 30000; c.instanceFollowRedirects = true
      val f = File(cacheDir, "t_" + System.currentTimeMillis() + ".torrent"); c.inputStream.use { inp -> f.outputStream().use { inp.copyTo(it) } }
      runOnUiThread { withService { it.addFile(f) }; Toast.makeText(this, "Torrent added", Toast.LENGTH_SHORT).show() } } catch (e: Exception) { runOnUiThread { Toast.makeText(this, "Could not download that link", Toast.LENGTH_LONG).show() } } }.start() }
  private fun refresh() { val s = TorrentService.instance
    if (s != null && s.ready && pending.isNotEmpty()) { val l = pending.toList(); pending.clear(); l.forEach { it(s) } }
    val list = ArrayList<Row>()
    if (s != null) synchronized(s.handles) { for (x in s.handles) { try { val st = x.status(); val nm = st.name().ifEmpty { "Fetching metadata…" }; val pct = (st.progress() * 1000).toInt()
      val state = if (st.isFinished) "finished" else st.state().toString().lowercase().replace('_', ' ')
      list.add(Row(x, nm, pct, "${pct / 10}%  ·  ↓ ${st.downloadRate() / 1024} KB/s  ·  ${st.numPeers()} peers  ·  $state", st.isFinished)) } catch (_: Throwable) {} } }
    rows = list; adapter.notifyDataSetChanged()
    info.text = (if (s == null) "Engine: starting…\n" else if (s.ready) "Engine: running\n" else "Engine: starting…\n") + if (list.isEmpty()) "No torrents yet. Add a magnet link or a .torrent file. Files are saved inside the app. When one finishes, open Files to play it or save it to your Movies or Music folder." else "${list.size} torrent(s). Tap one for options."; s?.lastError?.takeIf { it.isNotEmpty() }?.let { info.text = it } }
  private fun filesDlg(r: Row) { val s = TorrentService.instance ?: return; val ti = try { r.hd.torrentFile() } catch (_: Throwable) { null }
    if (ti == null) { Toast.makeText(this, "Still fetching the file list…", Toast.LENGTH_SHORT).show(); return }
    val fs = ti.files(); val n = fs.numFiles(); val labels = (0 until n).map { fs.filePath(it).substringAfterLast('/') + "  (" + size(fs.fileSize(it)) + ")" }
    AlertDialog.Builder(this).setTitle("Files").setItems(labels.toTypedArray()) { _, i -> fileDlg(File(s.saveDir, fs.filePath(i)), r.done) }.show() }
  private fun fileDlg(f: File, done: Boolean) { if (!f.exists()) { Toast.makeText(this, "This file has not been downloaded yet", Toast.LENGTH_LONG).show(); return }
    AlertDialog.Builder(this).setTitle(f.name).setMessage(if (done) "" else "Still downloading. The file may be incomplete.").setItems(arrayOf("Play", "Save to Movies / Music folder")) { _, w -> if (w == 0) play(f) else save(f) }.show() }
  private fun play(f: File) { val u = Uri.fromFile(f)
    if (f.extension.lowercase() in AUD) { MusicService.start(this, listOf(u.toString()), listOf(f.name), listOf(""), 0); startActivity(Intent(this, MusicActivity::class.java)) }
    else startActivity(Intent(this, PlayerActivity::class.java).setData(u)) }
  private fun save(f: File) { if (Build.VERSION.SDK_INT < 29) { Toast.makeText(this, "Saving to the library needs Android 10 or newer. Use Play instead.", Toast.LENGTH_LONG).show(); return }
    val ext = f.extension.lowercase(); val audio = ext in AUD; val video = ext in VID
    Toast.makeText(this, "Saving…", Toast.LENGTH_SHORT).show()
    Thread { try { val v = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, f.name); put(MediaStore.MediaColumns.MIME_TYPE, MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream")
        put(MediaStore.MediaColumns.RELATIVE_PATH, if (audio) "Music/ESDY" else if (video) "Movies/ESDY" else "Download/ESDY") }
      val col = if (audio) MediaStore.Audio.Media.EXTERNAL_CONTENT_URI else if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Downloads.EXTERNAL_CONTENT_URI
      val out = contentResolver.insert(col, v)!!; contentResolver.openOutputStream(out)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
      runOnUiThread { Toast.makeText(this, "Saved. It now appears in your folders.", Toast.LENGTH_LONG).show() } } catch (e: Exception) { runOnUiThread { Toast.makeText(this, "Could not save the file", Toast.LENGTH_LONG).show() } } }.start() }
}
