package com.esdy.hqmediaplayer

import android.app.*
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.*
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import com.frostwire.jlibtorrent.AlertListener
import com.frostwire.jlibtorrent.SessionHandle
import com.frostwire.jlibtorrent.SessionManager
import com.frostwire.jlibtorrent.Sha1Hash
import com.frostwire.jlibtorrent.TorrentFlags
import com.frostwire.jlibtorrent.TorrentHandle
import com.frostwire.jlibtorrent.TorrentInfo
import com.frostwire.jlibtorrent.alerts.AddTorrentAlert
import com.frostwire.jlibtorrent.alerts.Alert
import com.frostwire.jlibtorrent.alerts.AlertType
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Runs in its own process (":torrent") so that a problem in the torrent engine can never close the main app. */
class TorrentService : Service() {
  companion object {
    private const val CH = "esdy_torrent"
    fun cmd(c: Context, action: String, put: (Intent) -> Unit = {}) { try { val i = Intent(c, TorrentService::class.java).setAction(action); put(i)
      if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i) } catch (e: Throwable) {} }
  }
  // Only the torrent's hash is kept. Handles that come from alerts point into memory that is freed afterwards, which crashed the engine.
  private class Item(val id: Int, val ih: Sha1Hash, val hex: String) { var files: JSONArray? = null; var name = ""; var imported = false; var tries = 0; var retryAt = 0L; var got = 0 }
  private class Ghost(val name: String, val note: String)
  private val items = ArrayList<Item>(); private val ghosts = ArrayList<Ghost>(); private var nextId = 1; private var session: SessionManager? = null
  @Volatile private var ready = false; @Volatile private var error = ""
  private lateinit var saveDir: File; private val h = Handler(Looper.getMainLooper()); private val queue = ArrayList<() -> Unit>(); private val qLock = Any()
  private val AUD = listOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "wma"); private val VID = listOf("mp4", "mkv", "avi", "mov", "webm", "flv", "wmv", "3gp", "ts", "m4v")
  private val trackers = "&tr=udp%3A%2F%2Ftracker.opentrackr.org%3A1337%2Fannounce&tr=udp%3A%2F%2Fopen.stealth.si%3A80%2Fannounce&tr=udp%3A%2F%2Ftracker.torrent.eu.org%3A451%2Fannounce&tr=udp%3A%2F%2Fexodus.desync.com%3A6969%2Fannounce&tr=udp%3A%2F%2Ftracker.openbittorrent.com%3A6969%2Fannounce&tr=udp%3A%2F%2Fopen.demonii.com%3A1337%2Fannounce&tr=udp%3A%2F%2Ftracker.dler.org%3A6969%2Fannounce"
  override fun onBind(i: Intent?): IBinder? = null

  // Downloads are remembered, so they continue after the engine or the phone restarts.
  private fun qRead(): List<String> = synchronized(qLock) { try { File(filesDir, "torrent_queue.txt").readLines().filter { it.isNotBlank() } } catch (e: Exception) { emptyList() } }
  private fun qAdd(hex: String) { synchronized(qLock) { val l = qRead().toMutableList(); if (hex !in l) { l.add(hex); try { File(filesDir, "torrent_queue.txt").writeText(l.joinToString("\n")) } catch (_: Exception) {} } } }
  private fun srcDir() = File(filesDir, "torrents").apply { mkdirs() }
  private fun saveMagnet(m: String) { try { val hex = Regex("btih:([0-9a-fA-F]{40})").find(m)?.groupValues?.get(1)?.lowercase() ?: return; File(srcDir(), "$hex.magnet").writeText(m) } catch (_: Throwable) {} }
  private fun qDel(hex: String) { try { File(srcDir(), "$hex.magnet").delete(); File(srcDir(), "$hex.torrent").delete() } catch (_: Throwable) {}; synchronized(qLock) { try { File(filesDir, "torrent_queue.txt").writeText(qRead().filter { it != hex }.joinToString("\n")) } catch (_: Exception) {} } }

  override fun onCreate() { super.onCreate(); saveDir = File(getExternalFilesDir(null) ?: filesDir, "Torrents").apply { mkdirs() }
    if (Build.VERSION.SDK_INT >= 26) (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(NotificationChannel(CH, "Torrent downloads", NotificationManager.IMPORTANCE_LOW))
    startFg("Starting…")
    Thread { try { val ss = SessionManager(); session = ss
      ss.addListener(object : AlertListener { override fun types(): IntArray? = null
        override fun alert(alert: Alert<*>) { if (alert.type() == AlertType.ADD_TORRENT) { val ih = (alert as AddTorrentAlert).handle().infoHash(); val hex = ih.toHex()
          synchronized(items) { if (items.none { it.hex == hex }) { items.add(Item(nextId++, ih, hex)); qAdd(hex) } } } } })
      ss.start()
      try { val sp = ss.settings(); sp.connectionsLimit(400); sp.downloadRateLimit(0); sp.uploadRateLimit(0); sp.activeDownloads(5); sp.activeLimit(10); ss.applySettings(sp) } catch (e: Throwable) {}
      for (hex in qRead()) { try { val tf = File(srcDir(), "$hex.torrent"); val mf = File(srcDir(), "$hex.magnet")
          if (tf.exists()) ss.download(TorrentInfo(tf), saveDir) else if (mf.exists()) ss.download(mf.readText(), saveDir, TorrentFlags.AUTO_MANAGED) else ss.download("magnet:?xt=urn:btih:$hex$trackers", saveDir, TorrentFlags.AUTO_MANAGED) } catch (e: Throwable) {} }
      synchronized(queue) { ready = true; val q = ArrayList(queue); queue.clear(); for (f in q) { try { f() } catch (e: Throwable) { error = "Command failed: $e" } } }
    } catch (e: Throwable) { ready = false; error = "Torrent engine failed to start: $e" } }.start()
    h.postDelayed(tick, 1000) }
  private fun post(f: () -> Unit) { synchronized(queue) { if (ready) { Thread { try { f() } catch (e: Throwable) { error = "Command failed: $e" } }.start() } else queue.add(f) } }
  private fun find(id: Int): Item? = synchronized(items) { items.firstOrNull { it.id == id } }
  private fun handle(x: Item): TorrentHandle? { val th = try { session?.find(x.ih) } catch (e: Throwable) { null }; return if (th != null && th.isValid) th else null }
  override fun onStartCommand(i: Intent?, f: Int, sid: Int): Int { startFg("Running"); val a = i?.action ?: return START_NOT_STICKY
    when (a) {
      "stop" -> { stopSelf(); return START_NOT_STICKY }
      "magnet" -> { val m = i.getStringExtra("m") ?: ""; saveMagnet(m); val mm = if (m.contains("tr=")) m else m + trackers; post { session?.download(mm, saveDir, TorrentFlags.AUTO_MANAGED) } }
      "file" -> { val p = i.getStringExtra("path") ?: ""; post { val ti = TorrentInfo(File(p)); try { File(srcDir(), ti.infoHash().toHex() + ".torrent").writeBytes(File(p).readBytes()) } catch (_: Throwable) {}; session?.download(ti, saveDir) } }
      "pause" -> { val id = i.getIntExtra("id", -1); post { find(id)?.let { x -> handle(x)?.pause() } } }
      "resume" -> { val id = i.getIntExtra("id", -1); post { find(id)?.let { x -> handle(x)?.resume() } } }
      "remove" -> { val id = i.getIntExtra("id", -1); val files = i.getBooleanExtra("files", false)
        if (id < 0) synchronized(items) { val k = -id - 1; if (k in ghosts.indices) ghosts.removeAt(k) }
        else post { val x = find(id); if (x != null) { qDel(x.hex); val th = handle(x); if (th != null) { if (files) session?.remove(th, SessionHandle.DELETE_FILES) else session?.remove(th) }; synchronized(items) { items.remove(x) } } } }
    }
    return START_NOT_STICKY }

  /** Copies finished music and videos into the phone's library (Music / Movies folders) so they show up in the player, then frees the extra copy. */
  private fun importFiles(files: JSONArray): Pair<Int, Int> { if (Build.VERSION.SDK_INT < 29) return importLegacy(files); var n = 0; var bad = 0
    for (i in 0 until files.length()) { val f = File(saveDir, files.getJSONObject(i).getString("p")); if (!f.exists()) continue
      val ext = f.extension.lowercase(); val audio = ext in AUD; val video = ext in VID; if (!audio && !video) continue
      try { val v = ContentValues(); v.put(MediaStore.MediaColumns.DISPLAY_NAME, f.name)
        v.put(MediaStore.MediaColumns.MIME_TYPE, MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: (if (audio) "audio/mpeg" else "video/mp4"))
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, if (audio) "Music/ESDY" else "Movies/ESDY")
        val uri = contentResolver.insert(if (audio) MediaStore.Audio.Media.EXTERNAL_CONTENT_URI else MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v)
        if (uri == null) { bad++; continue }
        contentResolver.openOutputStream(uri)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
        val len = contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
        if (len == f.length()) { f.delete(); n++ } else { contentResolver.delete(uri, null, null); bad++; error = "Could not check ${f.name} after copying" }
      } catch (e: Exception) { bad++; error = "Could not add ${f.name} to your library: $e" } }
    return Pair(n, bad) }
  /** Android 7 to 9: copy into the public Music / Movies folders with the older file method (needs the storage permission). */
  private fun importLegacy(files: JSONArray): Pair<Int, Int> {
    if (checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != 0) { error = "Allow storage access in Android settings (Apps, ESDY, Permissions) so finished downloads can be added to your library."; return Pair(0, 1) }
    var n = 0; var bad = 0
    for (i in 0 until files.length()) { val f = File(saveDir, files.getJSONObject(i).getString("p")); if (!f.exists()) continue
      val ext = f.extension.lowercase(); val audio = ext in AUD; val video = ext in VID; if (!audio && !video) continue
      try { val dir = File(Environment.getExternalStoragePublicDirectory(if (audio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES), "ESDY"); dir.mkdirs()
        var out = File(dir, f.name); var k = 1; while (out.exists()) { out = File(dir, f.nameWithoutExtension + " (" + k + ")." + f.extension); k++ }
        f.inputStream().use { src -> out.outputStream().use { src.copyTo(it) } }
        if (out.length() == f.length()) { f.delete(); n++; android.media.MediaScannerConnection.scanFile(this, arrayOf(out.absolutePath), null, null) } else { out.delete(); bad++; error = "Could not check ${f.name} after copying" }
      } catch (e: Exception) { bad++; error = "Could not add ${f.name} to your library: $e" } }
    return Pair(n, bad) }
  private fun startImport(x: Item) { val fl = x.files ?: return; x.imported = true
    Thread { val (n, bad) = importFiles(fl); x.got += n
      if (bad > 0 && x.tries < 3) { x.tries++; x.retryAt = System.currentTimeMillis() + 30000; x.imported = false }
      else if (bad > 0) error = "Some files could not be added to your library. They stay in the torrent's own folder."
      else if (x.got > 0) { qDel(x.hex); try { handle(x)?.let { session?.remove(it) } } catch (_: Throwable) {}
        synchronized(items) { items.remove(x); ghosts.add(Ghost(x.name.ifEmpty { "Download" }, "added to your library (Music / Movies)")) } } }.start() }

  private val tick = object : Runnable { override fun run() { writeState(); h.postDelayed(this, 2000) } }
  private fun writeState() { val arr = JSONArray(); var rate = 0; var n = 0; val toImport = ArrayList<Item>()
    synchronized(items) { for (x in items) { try { val hd = handle(x) ?: continue; val st = hd.status(); val o = JSONObject()
      if (x.files == null && st.state().toString() != "DOWNLOADING_METADATA") { val ti = hd.torrentFile(); if (ti != null) { x.name = ti.name(); val fs = ti.files(); val fa = JSONArray(); for (k in 0 until fs.numFiles()) fa.put(JSONObject().put("p", fs.filePath(k)).put("s", fs.fileSize(k))); x.files = fa } }
      o.put("id", x.id); o.put("name", st.name().ifEmpty { x.name }); o.put("prog", (st.progress() * 1000).toInt()); o.put("rate", st.downloadRate() / 1024); o.put("peers", st.numPeers()); o.put("done", st.isFinished)
      o.put("state", if (st.isFinished) "finished" else st.state().toString().lowercase().replace('_', ' ')); rate += st.downloadRate(); if (!st.isFinished) n++
      o.put("files", x.files ?: JSONArray()); arr.put(o)
      if (st.isFinished && !x.imported && x.files != null && System.currentTimeMillis() >= x.retryAt) toImport.add(x) } catch (_: Throwable) {} }
      for ((gi, g) in ghosts.withIndex()) { val o = JSONObject(); o.put("id", -(gi + 1)); o.put("name", g.name); o.put("prog", 1000); o.put("rate", 0); o.put("peers", 0); o.put("done", true); o.put("state", g.note); o.put("files", JSONArray()); arr.put(o) } }
    for (x in toImport) startImport(x)
    val root = JSONObject(); root.put("ts", System.currentTimeMillis()); root.put("ready", ready); root.put("error", error); root.put("saveDir", saveDir.absolutePath); root.put("items", arr)
    try { val t = File(filesDir, "torrent_state.tmp"); t.writeText(root.toString()); t.renameTo(File(filesDir, "torrent_state.json")) } catch (_: Throwable) {}
    try { (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(3, notif("$n active  ·  ${rate / 1024} KB/s")) } catch (_: Throwable) {} }
  private fun startFg(t: String) { try { val n = notif(t); if (Build.VERSION.SDK_INT >= 29) startForeground(3, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(3, n) } catch (e: Throwable) { error = "Could not start the download service: $e" } }
  private fun notif(t: String): Notification {
    val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CH) else Notification.Builder(this)
    return b.setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("ESDY torrents").setContentText(t).setOngoing(true)
      .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, TorrentActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
      .addAction(Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel), "Stop", PendingIntent.getService(this, 1, Intent(this, TorrentService::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE)).build()).build() }
  override fun onDestroy() { super.onDestroy(); h.removeCallbacksAndMessages(null); ready = false; try { File(filesDir, "torrent_state.json").delete() } catch (_: Throwable) {}; Thread { try { session?.stop() } catch (_: Throwable) {} }.start() }
}
