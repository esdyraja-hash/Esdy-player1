package com.esdy.hqmediaplayer

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

object DlState { const val QUEUED = "queued"; const val RUNNING = "running"; const val PAUSED = "paused"; const val DONE = "done"; const val FAILED = "failed" }

/** One byte range of a download. [end] is inclusive; [done] is how many bytes of it are already on disk. */
class Seg(val start: Long, val end: Long) { @Volatile var done = 0L; val len: Long get() = end - start + 1 }

class DlTask(val id: Long) {
  @Volatile var url = ""; @Volatile var name = ""; var nameFixed = false; var category = "Other"
  @Volatile var total = -1L; @Volatile var resumable = false; @Volatile var probed = false
  @Volatile var state = DlState.QUEUED; @Volatile var error = ""
  var ua = ""; var cookie = ""; var referer = ""; var etag = ""; var mime = ""; var outUri = ""
  var created = 0L; var finished = 0L
  var segs: MutableList<Seg> = ArrayList()
  @Volatile var singleDone = 0L
  @Volatile var stop = false; @Volatile var removed = false
  @Volatile var speed = 0L; @Volatile var conns = 0
  val busy = AtomicBoolean(false)
  val downloaded: Long get() = if (segs.isEmpty()) singleDone else segs.sumOf { it.done }

  fun mimeType(): String {
    if (mime.isNotBlank() && mime != "application/octet-stream") return mime
    val ext = name.substringAfterLast('.', "").lowercase()
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
  }

  fun toJson(): JSONObject = JSONObject().apply {
    put("id", id); put("url", url); put("name", name); put("nameFixed", nameFixed); put("cat", category)
    put("total", total); put("resumable", resumable); put("probed", probed); put("state", state); put("error", error)
    put("ua", ua); put("cookie", if (cookie.isEmpty()) "" else Secrets.enc(cookie)); put("referer", referer); put("etag", etag); put("mime", mime); put("out", outUri)
    put("created", created); put("finished", finished); put("single", singleDone)
    put("segs", JSONArray().apply { segs.forEach { put(JSONArray().put(it.start).put(it.end).put(it.done)) } })
  }

  companion object {
    fun fromJson(o: JSONObject): DlTask = DlTask(o.getLong("id")).apply {
      url = o.optString("url"); name = o.optString("name"); nameFixed = o.optBoolean("nameFixed"); category = o.optString("cat", "Other")
      total = o.optLong("total", -1); resumable = o.optBoolean("resumable"); probed = o.optBoolean("probed")
      state = o.optString("state", DlState.PAUSED); error = o.optString("error")
      ua = o.optString("ua"); cookie = Secrets.dec(o.optString("cookie")); referer = o.optString("referer"); etag = o.optString("etag")
      mime = o.optString("mime"); outUri = o.optString("out"); created = o.optLong("created"); finished = o.optLong("finished")
      singleDone = o.optLong("single")
      val a = o.optJSONArray("segs")
      if (a != null) for (i in 0 until a.length()) { val s = a.getJSONArray(i); segs.add(Seg(s.getLong(0), s.getLong(1)).also { it.done = s.getLong(2) }) }
    }
  }
}

/** Global speed limiter shared by every connection. 0 = unlimited. */
object Throttle {
  @Volatile var bps = 0L
  private var windowStart = 0L; private var used = 0L
  @Synchronized private fun reserve(n: Int): Long {
    val now = System.currentTimeMillis()
    if (now - windowStart >= 1000) { windowStart = now; used = 0 }
    used += n
    return if (used > bps) windowStart + 1000 - now else 0
  }
  fun take(n: Int) { if (bps <= 0) return; val s = reserve(n); if (s > 0) try { Thread.sleep(s) } catch (_: InterruptedException) {} }
}

private class HttpFatal(msg: String) : IOException(msg)

class DlManager private constructor(val app: Context) {
  companion object {
    @Volatile private var inst: DlManager? = null
    fun get(c: Context): DlManager = inst ?: synchronized(this) { inst ?: DlManager(c.applicationContext).also { inst = it } }
    private const val DEFAULT_UA = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
    private const val MAX_RETRY = 10
    val EXT = mapOf(
      "Video" to listOf("mp4", "mkv", "webm", "mov", "avi", "3gp", "m4v", "ts", "flv", "wmv"),
      "Music" to listOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "wma"),
      "Images" to listOf("jpg", "jpeg", "png", "gif", "webp", "bmp"),
      "Documents" to listOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "epub", "csv"),
      "Compressed" to listOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz"),
      "Programs" to listOf("apk", "apks", "xapk", "exe", "msi", "dmg", "iso"))
    /** Expands IDM-style wildcards: http://x/pic[01-20].jpg becomes 20 links. */
    fun expand(line: String): List<String> {
      val m = Regex("\\[(\\d+)-(\\d+)\\]").find(line) ?: return listOf(line)
      val a = m.groupValues[1]; val b = m.groupValues[2]
      val lo = a.toLong(); val hi = b.toLong()
      if (hi < lo || hi - lo > 999) return listOf(line)
      val pad = if (a.startsWith("0")) a.length else 0
      return (lo..hi).flatMap { n -> expand(line.replaceFirst(m.value, n.toString().padStart(pad, '0'))) }
    }
  }

  val tasks = CopyOnWriteArrayList<DlTask>()
  private val pool = Executors.newCachedThreadPool()
  private val file = File(app.filesDir, "dl_tasks.json")
  private val prefs = app.getSharedPreferences("esdy_dl_settings", 0)
  private var idSeq = 0L

  var connections: Int
    get() = prefs.getInt("conns", 8)
    set(v) { prefs.edit().putInt("conns", v).apply() }
  var maxParallel: Int
    get() = prefs.getInt("parallel", 3)
    set(v) { prefs.edit().putInt("parallel", v).apply() }
  var speedLimitKb: Int
    get() = prefs.getInt("limit", 0)
    set(v) { prefs.edit().putInt("limit", v).apply(); Throttle.bps = v * 1024L }
  var wifiOnly: Boolean
    get() = prefs.getBoolean("wifi", false)
    set(v) { prefs.edit().putBoolean("wifi", v).apply() }
  var scheduleAt: Long
    get() = prefs.getLong("sched", 0L)
    set(v) { prefs.edit().putLong("sched", v).apply() }

  init {
    Throttle.bps = speedLimitKb * 1024L
    NetProxy.installAuth(app)
    try {
      if (file.exists()) {
        val a = JSONArray(file.readText())
        for (i in 0 until a.length()) {
          val t = DlTask.fromJson(a.getJSONObject(i))
          if (t.state == DlState.RUNNING || t.state == DlState.QUEUED) t.state = DlState.PAUSED   // app was closed: wait for the user
          tasks.add(t)
        }
      }
    } catch (_: Exception) {}
  }

  @Synchronized fun save() {
    try {
      val a = JSONArray(); tasks.forEach { a.put(it.toJson()) }
      val tmp = File(app.filesDir, "dl_tasks.tmp"); tmp.writeText(a.toString()); tmp.renameTo(file)
    } catch (_: Exception) {}
  }

  private fun partFile(t: DlTask): File {
    val dir = File(app.getExternalFilesDir(null) ?: app.filesDir, "parts"); dir.mkdirs(); return File(dir, "${t.id}.part")
  }

  // ---------------- public API
  /** Adds a download and starts it when a slot is free. Returns the existing id if the same link is already active. */
  @Synchronized fun add(raw: String, name: String? = null, ua: String? = null, cookie: String? = null, referer: String? = null): Long {
    val clean = raw.trim()
    val uri = Uri.parse(clean)
    if (uri.scheme !in listOf("http", "https") || uri.host.isNullOrBlank()) throw IllegalArgumentException("Not a valid HTTP/HTTPS link")
    tasks.firstOrNull { it.url == clean && it.state != DlState.DONE && it.state != DlState.FAILED }?.let { return it.id }
    val t = DlTask(System.currentTimeMillis() * 10 + (idSeq++ % 10))
    t.url = clean; t.created = System.currentTimeMillis()
    t.ua = ua ?: ""; t.cookie = cookie ?: ""; t.referer = referer ?: ""
    val fromUrl = uri.lastPathSegment?.let { try { java.net.URLDecoder.decode(it, "UTF-8") } catch (_: Exception) { it } } ?: ""
    t.nameFixed = !name.isNullOrBlank()
    t.name = sanitize(if (t.nameFixed) name!! else fromUrl).ifBlank { "download_${t.id % 100000}" }
    t.category = categoryOf(t.name, "")
    tasks.add(t); save(); pump()
    return t.id
  }
  fun pause(t: DlTask) { if (t.state == DlState.RUNNING || t.state == DlState.QUEUED) { t.stop = true; t.state = DlState.PAUSED; save() } }
  fun resume(t: DlTask) { if (t.state == DlState.PAUSED || t.state == DlState.FAILED) { t.error = ""; t.state = DlState.QUEUED; save(); pump() } }
  fun pauseAll() { tasks.forEach { pause(it) } }
  fun resumeAll() { tasks.forEach { if (it.state == DlState.PAUSED) { it.error = ""; it.state = DlState.QUEUED } }; save(); pump() }
  fun setUrl(t: DlTask, url: String) { t.url = url.trim(); t.etag = ""; t.error = ""; if (t.state == DlState.FAILED) t.state = DlState.PAUSED; save() }
  fun remove(t: DlTask, deleteFile: Boolean) {
    t.removed = true; t.stop = true; tasks.remove(t)
    if (!t.busy.get()) partFile(t).delete()
    if (deleteFile && t.outUri.isNotBlank()) try { app.contentResolver.delete(Uri.parse(t.outUri), null, null) } catch (_: Exception) {}
    save()
  }
  fun clearFinished() { tasks.filter { it.state == DlState.DONE }.forEach { tasks.remove(it) }; save() }
  fun activeCount() = tasks.count { it.state == DlState.RUNNING }
  fun queuedCount() = tasks.count { it.state == DlState.QUEUED }
  fun totalSpeed() = tasks.filter { it.state == DlState.RUNNING }.sumOf { it.speed }
  fun blockedByWifi(): Boolean = wifiOnly && (app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered

  fun schedule(hour: Int, minute: Int) {
    require(hour in 0..23 && minute in 0..59) { "Invalid schedule time" }
    val c = java.util.Calendar.getInstance().apply {
      set(java.util.Calendar.HOUR_OF_DAY, hour); set(java.util.Calendar.MINUTE, minute); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
      if (timeInMillis <= System.currentTimeMillis()) add(java.util.Calendar.DAY_OF_YEAR, 1)
    }
    scheduleAt = c.timeInMillis
    armSchedule(c.timeInMillis)
  }

  /** Re-arms the persisted one-shot schedule after reboot or package replacement. */
  fun restoreSchedule() {
    val saved = scheduleAt
    if (saved <= 0L) return
    armSchedule(if (saved <= System.currentTimeMillis()) System.currentTimeMillis() + 1000L else saved)
  }

  private fun armSchedule(triggerAt: Long) {
    val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    val pi = schedulePi()
    try {
      if (Build.VERSION.SDK_INT >= 31 && am.canScheduleExactAlarms()) {
        val show = PendingIntent.getActivity(app, 7, Intent(app, DownloadActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, show), pi)
      } else if (Build.VERSION.SDK_INT >= 19) {
        // A 10-minute inexact window avoids crashing when Android exact-alarm access is unavailable.
        am.setWindow(AlarmManager.RTC_WAKEUP, triggerAt, 10L * 60L * 1000L, pi)
      } else {
        @Suppress("DEPRECATION") am.set(AlarmManager.RTC_WAKEUP, triggerAt, pi)
      }
    } catch (_: SecurityException) {
      if (Build.VERSION.SDK_INT >= 19) am.setWindow(AlarmManager.RTC_WAKEUP, triggerAt, 10L * 60L * 1000L, pi)
      else @Suppress("DEPRECATION") am.set(AlarmManager.RTC_WAKEUP, triggerAt, pi)
    }
  }

  fun cancelSchedule() { (app.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(schedulePi()); scheduleAt = 0 }
  private fun schedulePi() = PendingIntent.getBroadcast(app, 8, Intent(app, DlScheduleReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

  // ---------------- queue
  @Synchronized fun pump() {
    if (blockedByWifi()) return
    var running = tasks.count { it.state == DlState.RUNNING }
    for (t in tasks.sortedBy { it.created }) {
      if (running >= maxParallel) break
      if (t.state == DlState.QUEUED && t.busy.compareAndSet(false, true)) {
        t.stop = false; t.state = DlState.RUNNING; running++
        pool.execute { try { runTask(t) } finally { t.busy.set(false); if (t.removed) partFile(t).delete(); pump() } }
      }
    }
    if (tasks.any { it.state == DlState.RUNNING || it.state == DlState.QUEUED }) DlService.start(app)
  }

  // ---------------- engine
  private fun runTask(t: DlTask) {
    try {
      if (!t.probed) probe(t)
      if (t.stop) return
      val part = partFile(t)
      if (t.resumable && t.total > 0) runSegmented(t, part) else runSingle(t, part)
      if (t.stop) return
      finish(t, part)
    } catch (e: Exception) {
      if (!t.stop) { t.state = DlState.FAILED; t.error = (e.message ?: e.javaClass.simpleName).take(140) }
    } finally { t.speed = 0; t.conns = 0; save() }
  }

  private fun probe(t: DlTask) {
    val c = connect(t, 0, 0)
    try {
      val code = c.responseCode
      when (code) {
        206 -> { t.total = c.getHeaderField("Content-Range")?.substringAfterLast('/')?.trim()?.toLongOrNull() ?: -1L; t.resumable = t.total > 0 }
        200 -> { t.total = c.contentLengthLong; t.resumable = false }
        401, 403 -> throw HttpFatal("Access denied ($code) - the site may need a login or a fresh link")
        404, 410 -> throw HttpFatal("File not found ($code)")
        else -> throw HttpFatal("Server returned $code")
      }
      val tag = c.getHeaderField("ETag") ?: c.getHeaderField("Last-Modified") ?: ""
      t.etag = if (tag.startsWith("W/")) "" else tag
      t.mime = c.contentType?.substringBefore(';')?.trim() ?: ""
      if (!t.nameFixed) t.name = sanitize(URLUtil.guessFileName(c.url.toString(), c.getHeaderField("Content-Disposition"), t.mime))
      t.category = categoryOf(t.name, t.mime)
      if (t.resumable && t.segs.isEmpty()) {
        val n = if (t.total < 1_000_000L) 1 else minOf(connections, maxOf(1, (t.total / 512_000L).toInt()))
        val size = t.total / n
        for (i in 0 until n) t.segs.add(Seg(i * size, if (i == n - 1) t.total - 1 else (i + 1) * size - 1))
      }
      t.probed = true
    } finally { c.disconnect() }
  }

  private fun runSegmented(t: DlTask, part: File) {
    RandomAccessFile(part, "rw").use { if (it.length() != t.total) it.setLength(t.total) }
    val todo = t.segs.filter { it.done < it.len }
    t.conns = todo.size
    val futures = todo.map { s -> pool.submit(Callable<Unit> { downloadSeg(t, s, part) }) }
    var lastBytes = t.downloaded; var lastTime = System.currentTimeMillis(); var lastSave = lastTime
    var failure: Throwable? = null
    while (futures.any { !it.isDone }) {
      try { Thread.sleep(500) } catch (_: InterruptedException) {}
      val now = System.currentTimeMillis(); val b = t.downloaded
      val inst = (b - lastBytes) * 1000 / maxOf(1, now - lastTime)
      t.speed = if (t.speed == 0L) inst else (t.speed * 6 + inst * 4) / 10
      lastBytes = b; lastTime = now
      if (now - lastSave > 2000) { save(); lastSave = now }
      if (failure == null) for (f in futures) if (f.isDone) try { f.get() } catch (e: Exception) { failure = e.cause ?: e; t.stop = true }
    }
    for (f in futures) try { f.get() } catch (e: Exception) { if (failure == null) failure = e.cause ?: e }
    if (failure != null && !t.removed) { t.stop = false; throw (failure as? Exception ?: IOException(failure.toString())) }
  }

  private fun downloadSeg(t: DlTask, s: Seg, part: File) {
    var attempt = 0
    while (!t.stop && s.done < s.len) {
      var conn: HttpURLConnection? = null
      try {
        val from = s.start + s.done
        conn = connect(t, from, s.end)
        val code = conn.responseCode
        if (code == 200) throw HttpFatal("The file changed on the server - remove it and download again")
        if (code in 400..499 && code != 408 && code != 429) throw HttpFatal("Server returned $code")
        if (code != 206) throw IOException("Server returned $code")
        RandomAccessFile(part, "rw").use { raf ->
          raf.seek(from)
          val ins = conn.inputStream; val buf = ByteArray(32 * 1024)
          while (!t.stop) {
            val n = ins.read(buf); if (n < 0) break
            val w = minOf(n.toLong(), s.len - s.done).toInt()
            raf.write(buf, 0, w); s.done += w; Throttle.take(w)
            if (w < n) break
          }
        }
        if (s.done >= s.len || t.stop) return
        attempt++; if (attempt > MAX_RETRY) throw IOException("Connection closed early")
      } catch (e: IOException) {
        if (t.stop) return
        if (e is HttpFatal) throw e
        attempt++; if (attempt > MAX_RETRY) throw e
        try { Thread.sleep(minOf(20000L, 1000L shl minOf(attempt, 5))) } catch (_: InterruptedException) {}
      } finally { conn?.disconnect() }
    }
  }

  /** Server without range support (or unknown size): one connection, restarts from zero if interrupted. */
  private fun runSingle(t: DlTask, part: File) {
    t.singleDone = 0; t.conns = 1
    val c = connect(t, -1, -1)
    try {
      if (c.responseCode != 200) throw HttpFatal("Server returned ${c.responseCode}")
      var lastBytes = 0L; var lastTime = System.currentTimeMillis(); var lastSave = lastTime
      FileOutputStream(part, false).use { out ->
        val ins = c.inputStream; val buf = ByteArray(32 * 1024)
        while (!t.stop) {
          val n = ins.read(buf); if (n < 0) break
          out.write(buf, 0, n); t.singleDone += n; Throttle.take(n)
          val now = System.currentTimeMillis()
          if (now - lastTime >= 500) {
            val inst = (t.singleDone - lastBytes) * 1000 / (now - lastTime)
            t.speed = if (t.speed == 0L) inst else (t.speed * 6 + inst * 4) / 10; lastBytes = t.singleDone; lastTime = now
            if (now - lastSave > 2000) { save(); lastSave = now }
          }
        }
      }
      if (!t.stop && t.total > 0 && t.singleDone != t.total) throw IOException("Download ended early")
    } finally { c.disconnect() }
    if (t.stop) t.singleDone = 0
  }

  /** Opens the connection, following redirects by hand so cookies, referer and range headers survive every hop. */
  private fun connect(t: DlTask, from: Long, to: Long): HttpURLConnection {
    val origin = URL(t.url); var cur = t.url; var hops = 0
    while (true) {
      val u = URL(cur)
      val target = URL(u.protocol, u.host, u.port, u.file)
      val px = NetProxy.javaProxy(app)
      val c = (if (px != null) target.openConnection(px) else target.openConnection()) as HttpURLConnection
      c.instanceFollowRedirects = false; c.connectTimeout = 15000; c.readTimeout = 25000
      c.setRequestProperty("User-Agent", t.ua.ifBlank { DEFAULT_UA })
      c.setRequestProperty("Accept-Encoding", "identity")
      if (t.referer.isNotBlank()) c.setRequestProperty("Referer", t.referer)
      if (u.host == origin.host) {
        if (t.cookie.isNotBlank()) c.setRequestProperty("Cookie", t.cookie)
        origin.userInfo?.let { c.setRequestProperty("Authorization", "Basic " + Base64.encodeToString(it.toByteArray(), Base64.NO_WRAP)) }
      }
      if (from >= 0) {
        c.setRequestProperty("Range", "bytes=$from-" + (if (to >= 0) to.toString() else ""))
        if (from > 0 && t.etag.isNotBlank()) c.setRequestProperty("If-Range", t.etag)
      }
      val code = c.responseCode
      if (code in 301..308 && code != 304) {
        val loc = c.getHeaderField("Location") ?: throw HttpFatal("Redirect without a target")
        cur = URL(u, loc).toString(); c.disconnect()
        if (++hops > 8) throw HttpFatal("Too many redirects")
        continue
      }
      return c
    }
  }

  // ---------------- finishing
  private fun finish(t: DlTask, part: File) {
    if (t.segs.isNotEmpty() && t.segs.any { it.done < it.len }) throw IOException("Download incomplete")
    t.outUri = export(t, part)
    part.delete()
    t.state = DlState.DONE; t.finished = System.currentTimeMillis(); t.error = ""
    DlService.notifyDone(app, t)
  }

  /** Moves the finished file to Downloads/ESDY/<category>. Android 10+ uses MediaStore (no storage permission needed). */
  private fun export(t: DlTask, part: File): String {
    val mime = t.mimeType()
    if (Build.VERSION.SDK_INT >= 29) {
      val cv = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, t.name); put(MediaStore.MediaColumns.MIME_TYPE, mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/ESDY/${t.category}"); put(MediaStore.MediaColumns.IS_PENDING, 1)
      }
      val res = app.contentResolver
      val uri = res.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: throw IOException("Couldn't create the file in Downloads")
      res.openOutputStream(uri)!!.use { out -> part.inputStream().use { it.copyTo(out, 256 * 1024) } }
      cv.clear(); cv.put(MediaStore.MediaColumns.IS_PENDING, 0); res.update(uri, cv, null, null)
      return uri.toString()
    }
    val granted = app.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED
    val base = if (granted) File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "ESDY/${t.category}") else File(app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: app.filesDir, t.category)
    base.mkdirs()
    var dest = File(base, t.name); var i = 1
    while (dest.exists()) { dest = File(base, t.name.substringBeforeLast('.', t.name) + " ($i)" + (if (t.name.contains('.')) "." + t.name.substringAfterLast('.') else "")); i++ }
    if (!part.renameTo(dest)) { part.copyTo(dest); }
    return FileProvider.getUriForFile(app, "${app.packageName}.files", dest).toString()
  }

  private fun sanitize(s: String) = s.substringBefore('?').replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_").trim().take(120)
  private fun categoryOf(name: String, mime: String): String {
    val ext = name.substringAfterLast('.', "").lowercase()
    EXT.forEach { (k, v) -> if (ext in v) return k }
    return when { mime.startsWith("video/") -> "Video"; mime.startsWith("audio/") -> "Music"; mime.startsWith("image/") -> "Images"; else -> "Other" }
  }
}
