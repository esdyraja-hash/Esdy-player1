package com.esdy.hqmediaplayer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.text.format.Formatter

/** Keeps the download engine alive in the background and shows live progress in the notification shade. */
class DlService : Service() {
  private val handler = Handler(Looper.getMainLooper())
  private lateinit var m: DlManager
  private val tick = object : Runnable {
    override fun run() {
      m.pump()
      if (m.activeCount() == 0 && m.queuedCount() == 0) { alive = false; stopForeground(true); stopSelf(); return }
      (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(ID, build())
      handler.postDelayed(this, 1000)
    }
  }

  override fun onBind(i: Intent?): IBinder? = null
  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    m = DlManager.get(this); channel(this); alive = true
    if (intent?.action == "pause_all") m.pauseAll()
    val n = build()
    if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(ID, n)
    handler.removeCallbacks(tick); handler.post(tick)
    return START_NOT_STICKY
  }
  override fun onDestroy() { alive = false; handler.removeCallbacks(tick); super.onDestroy() }

  private fun build(): Notification {
    val running = m.tasks.filter { it.state == DlState.RUNNING }
    val total = running.sumOf { maxOf(0L, it.total) }; val done = running.sumOf { it.downloaded }
    val text = when {
      running.isNotEmpty() -> "${running.size} downloading · ${Formatter.formatShortFileSize(this, m.totalSpeed())}/s"
      m.blockedByWifi() -> "Waiting for Wi-Fi"
      else -> "Starting…"
    }
    val open = PendingIntent.getActivity(this, 1, Intent(this, DownloadActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val pause = PendingIntent.getService(this, 2, Intent(this, DlService::class.java).setAction("pause_all"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CH) else @Suppress("DEPRECATION") Notification.Builder(this)
    b.setSmallIcon(R.drawable.ic_download).setContentTitle("ESDY Downloads").setContentText(text).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open)
      .addAction(Notification.Action.Builder(null, "Pause all", pause).build())
    if (total > 0) b.setProgress(1000, (done * 1000 / total).toInt(), false) else b.setProgress(0, 0, running.isNotEmpty())
    return b.build()
  }

  companion object {
    private const val ID = 4401; private const val CH = "esdy_dl"
    @Volatile private var alive = false
    fun channel(c: Context) {
      if (Build.VERSION.SDK_INT >= 26) (c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(NotificationChannel(CH, "ESDY downloads", NotificationManager.IMPORTANCE_LOW))
    }
    fun start(c: Context) { if (alive) return; try { val i = Intent(c, DlService::class.java); if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i) } catch (_: Exception) {} }
    fun notifyDone(c: Context, t: DlTask) {
      try {
        channel(c)
        val open = PendingIntent.getActivity(c, 3, Intent(c, DownloadActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, CH) else @Suppress("DEPRECATION") Notification.Builder(c)
        b.setSmallIcon(R.drawable.ic_download).setContentTitle("Download complete").setContentText(t.name).setAutoCancel(true).setContentIntent(open)
        (c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify((t.id % 1_000_000_000L).toInt(), b.build())
      } catch (_: Exception) {}
    }
  }
}

/** Fires at the time chosen in Downloads ▸ Settings ▸ Schedule and starts every paused download. */
class DlScheduleReceiver : BroadcastReceiver() {
  override fun onReceive(c: Context, i: Intent?) {
    val m = DlManager.get(c)
    if (i?.action == Intent.ACTION_BOOT_COMPLETED || i?.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
      m.restoreSchedule()
      return
    }
    m.scheduleAt = 0
    m.resumeAll()
    DlService.start(c)
  }
}
