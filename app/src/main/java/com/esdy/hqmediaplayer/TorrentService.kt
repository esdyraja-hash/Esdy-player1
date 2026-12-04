package com.esdy.hqmediaplayer

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.*
import com.frostwire.jlibtorrent.AlertListener
import com.frostwire.jlibtorrent.SessionHandle
import com.frostwire.jlibtorrent.SessionManager
import com.frostwire.jlibtorrent.TorrentFlags
import com.frostwire.jlibtorrent.TorrentHandle
import com.frostwire.jlibtorrent.TorrentInfo
import com.frostwire.jlibtorrent.alerts.AddTorrentAlert
import com.frostwire.jlibtorrent.alerts.Alert
import com.frostwire.jlibtorrent.alerts.AlertType
import java.io.File

class TorrentService : Service() {
  companion object {
    var instance: TorrentService? = null
    private const val CH = "esdy_torrent"
    fun start(c: Context) { try { val i = Intent(c, TorrentService::class.java); if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i) } catch (e: Throwable) {} }
  }
  val handles = ArrayList<TorrentHandle>(); lateinit var saveDir: File; @Volatile var ready = false; @Volatile var lastError = ""
  private var session: SessionManager? = null; private val h = Handler(Looper.getMainLooper())
  override fun onBind(i: Intent?): IBinder? = null
  override fun onCreate() { super.onCreate(); instance = this; saveDir = File(getExternalFilesDir(null) ?: filesDir, "Torrents").apply { mkdirs() }
    if (Build.VERSION.SDK_INT >= 26) (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(NotificationChannel(CH, "Torrent downloads", NotificationManager.IMPORTANCE_LOW))
    try { val n = notif("Starting…"); if (Build.VERSION.SDK_INT >= 29) startForeground(3, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(3, n) } catch (e: Throwable) { lastError = "Could not start the download service: $e" }
    Thread { try {
      val ss = SessionManager(); session = ss
      ss.addListener(object : AlertListener {
        override fun types(): IntArray? = null
        override fun alert(alert: Alert<*>) { if (alert.type() == AlertType.ADD_TORRENT) { val hd = (alert as AddTorrentAlert).handle(); synchronized(handles) { handles.add(hd) }; hd.resume() } } })
      ss.start(); ready = true } catch (e: Throwable) { ready = false; lastError = "Torrent engine failed to start: $e" } }.start()
    h.postDelayed(tick, 2000) }
  override fun onStartCommand(i: Intent?, f: Int, id: Int): Int { if (i?.action == "stop") stopSelf(); return START_NOT_STICKY }
  private val trackers = "&tr=udp%3A%2F%2Ftracker.opentrackr.org%3A1337%2Fannounce&tr=udp%3A%2F%2Fopen.stealth.si%3A80%2Fannounce&tr=udp%3A%2F%2Ftracker.torrent.eu.org%3A451%2Fannounce&tr=udp%3A%2F%2Fexodus.desync.com%3A6969%2Fannounce"
  fun addMagnet(m: String) { val mm = if (m.contains("tr=")) m else m + trackers; Thread { try { session?.download(mm, saveDir, TorrentFlags.AUTO_MANAGED) } catch (e: Throwable) { lastError = "Could not add the link: $e" } }.start() }
  fun addFile(f: File) { Thread { try { session?.download(TorrentInfo(f), saveDir) } catch (e: Throwable) { lastError = "Could not add the file: $e" } }.start() }
  fun remove(hd: TorrentHandle, files: Boolean) { Thread { try { if (files) session?.remove(hd, SessionHandle.DELETE_FILES) else session?.remove(hd) } catch (e: Throwable) {}; synchronized(handles) { handles.remove(hd) } }.start() }
  private val tick = object : Runnable { override fun run() { var rate = 0; var n = 0
    synchronized(handles) { for (x in handles) { try { val s = x.status(); rate += s.downloadRate(); if (!s.isFinished) n++ } catch (_: Throwable) {} } }
    (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(3, notif("$n active  ·  ${rate / 1024} KB/s")); h.postDelayed(this, 2000) } }
  private fun notif(t: String): Notification {
    val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CH) else Notification.Builder(this)
    return b.setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("ESDY torrents").setContentText(t).setOngoing(true)
      .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, TorrentActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
      .addAction(Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel), "Stop", PendingIntent.getService(this, 1, Intent(this, TorrentService::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE)).build()).build() }
  override fun onDestroy() { super.onDestroy(); instance = null; h.removeCallbacksAndMessages(null); Thread { try { session?.stop() } catch (_: Throwable) {} }.start() }
}
