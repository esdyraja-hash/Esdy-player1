package com.esdy.hqmediaplayer

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.*
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import kotlin.random.Random
import android.widget.Toast
import java.io.File
import java.util.concurrent.Executors

class MusicService : Service() {
  companion object {
    var instance: MusicService? = null
    private const val CH = "esdy_music"
    @Volatile private var pendingQ: Triple<List<String>, List<String>, List<String>>? = null
    fun start(c: Context, uris: List<String>, names: List<String>, artists: List<String>, index: Int) {
      pendingQ = Triple(uris.take(5000), names.take(5000), artists.take(5000))   // handed over in memory: a huge list would not fit through an Intent
      val i = Intent(c, MusicService::class.java).setAction("start").putExtra("index", index)
      if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
    }
  }
  private lateinit var lib: LibVLC; private lateinit var mp: MediaPlayer; private var pfd: ParcelFileDescriptor? = null; private val h = Handler(Looper.getMainLooper())
  var uris = listOf<String>(); var names = listOf<String>(); var artists = listOf<String>(); var idx = 0
  var eqIdx = -1; var shuffle = false; var loop = 0; var abA = -1L; private var abB = -1L; private var eq: MediaPlayer.Equalizer? = null
  private var session: MediaSession? = null
  val hasMedia: Boolean get() = uris.isNotEmpty()
  val title: String get() = names.getOrElse(idx) { "" }
  val artist: String get() = artists.getOrElse(idx) { "" }
  val uri: String get() = uris.getOrElse(idx) { "" }
  val playing: Boolean get() = mp.isPlaying
  val time: Long get() = mp.time
  val length: Long get() = mp.length
  var rate: Float get() = mp.rate; set(v) { mp.rate = v }
  override fun onBind(i: Intent?): IBinder? = null
  private val abLoop = object : Runnable { override fun run() { if (abA >= 0 && abB >= 0 && mp.time >= abB) mp.time = abA; h.postDelayed(this, 300) } }
  /** Lock-screen card and headphone / Bluetooth buttons. */
  private fun initSession() { try { val s = MediaSession(this, "ESDY")
      @Suppress("DEPRECATION") s.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
      s.setCallback(object : MediaSession.Callback() {
        override fun onPlay() { if (!mp.isPlaying) toggle() }
        override fun onPause() { if (mp.isPlaying) toggle() }
        override fun onSkipToNext() { next() }
        override fun onSkipToPrevious() { prev() }
        override fun onSeekTo(pos: Long) { seekTo(pos); refresh() }
        override fun onStop() { stopAll() } })
      s.isActive = true; session = s } catch (_: Throwable) {} }
  private fun updateSession() { val s = session ?: return; try {
      val st = if (mp.isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
      s.setPlaybackState(PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP)
        .setState(st, mp.time, if (mp.isPlaying) mp.rate else 0f, SystemClock.elapsedRealtime()).build())
      s.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title).putString(MediaMetadata.METADATA_KEY_ARTIST, artist).putLong(MediaMetadata.METADATA_KEY_DURATION, mp.length).build()) } catch (_: Throwable) {} }
  override fun onCreate() { super.onCreate(); instance = this; fxMode = getSharedPreferences("esdy_fx", MODE_PRIVATE).getString("mode", "off") ?: "off"; lib = LibVLC(this, arrayListOf("--no-video")); mp = MediaPlayer(lib)
    initSession(); mp.setEventListener { e -> if (e.type == MediaPlayer.Event.EndReached) h.post { onEnd() } }; h.postDelayed(abLoop, 300)
    if (Build.VERSION.SDK_INT >= 26) (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(NotificationChannel(CH, "Music playback", NotificationManager.IMPORTANCE_LOW)) }
  override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
    val it2 = i ?: return START_NOT_STICKY
    when (it2.action) {
      "start" -> { val q = pendingQ; if (q != null) { uris = ArrayList(q.first); names = ArrayList(q.second); artists = ArrayList(q.third); pendingQ = null }; abA = -1; abB = -1; load(it2.getIntExtra("index", 0)) }
      "toggle" -> { if (mp.isPlaying) mp.pause() else mp.play() }
      "next" -> next(); "prev" -> prev()
      "stop" -> { stopAll(); return START_NOT_STICKY }
    }
    val n = notif(); if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(1, n)
    return START_NOT_STICKY
  }
  private fun load(i: Int) { if (uris.isEmpty()) return; idx = i.coerceIn(0, uris.size - 1)
    val cached = fxCached(uris[idx])
    openMedia(if (cached != null) Uri.fromFile(cached) else Uri.parse(uris[idx])); mp.play()
    if (cached == null) fxStart(idx)
    fxPrefetch(idx + 1) }
  private fun openMedia(u: Uri) { try { pfd?.close() } catch (_: Exception) {}; pfd = null
    val m = if (u.scheme == "content") { pfd = contentResolver.openFileDescriptor(u, "r"); Media(lib, pfd!!.fileDescriptor) } else Media(lib, u)
    mp.media = m; m.release() }
  private fun onEnd() { when { loop == 1 -> load(idx); shuffle && uris.size > 1 -> load(rnd()); idx < uris.size - 1 -> load(idx + 1); loop == 2 -> load(0) }; refresh() }
  fun refresh() { (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(1, notif()) }
  fun toggle() { if (mp.isPlaying) mp.pause() else mp.play(); refresh() }
  fun pause() { if (::mp.isInitialized) mp.pause(); refresh() }
  fun next() { if (uris.isEmpty()) return; load(if (shuffle) rnd() else if (idx < uris.size - 1) idx + 1 else 0); refresh() }
  fun prev() { if (mp.time > 4000) mp.time = 0 else load(if (idx > 0) idx - 1 else 0); refresh() }
  fun jump(i: Int) { load(i); refresh() }
  fun seekTo(ms: Long) { mp.time = ms }
  fun abTap() { if (abA < 0) abA = mp.time else if (abB < 0) abB = mp.time else { abA = -1; abB = -1 } }
  var boost = 100

  // ---- Surround (5.1 / 4D / 8D / 12D / 16D): songs are converted in the background, cached, and swapped in at the same position
  @Volatile var fxMode = "off"
  var fx: String
    get() = fxMode
    set(v) { fxMode = v; getSharedPreferences("esdy_fx", MODE_PRIVATE).edit().putString("mode", v).apply() }
  @Volatile var fxProgress = -1
  @Volatile var fxBusy = false
  private val fxPool = Executors.newSingleThreadExecutor()
  private val fxJobs = HashSet<String>()
  val fxLabel: String get() = if (fxMode == "off") "FX" else if (fxBusy && fxProgress >= 0) Fx.short(fxMode) + " " + fxProgress + "%" else Fx.short(fxMode)
  private fun fxToast(m: String) { try { Toast.makeText(this, m, Toast.LENGTH_SHORT).show() } catch (_: Throwable) {} }
  private fun fxCached(us: String): File? { if (fxMode == "off") return null; val f = Fx.cacheFile(this, us, fxMode); return if (f.exists() && f.length() > 1000) f else null }
  private fun fxSwapTo(u: Uri) { val pos = mp.time; val was = mp.isPlaying; openMedia(u); mp.play()
    h.postDelayed({ try { mp.time = pos; if (!was) mp.pause() } catch (_: Throwable) {}; refresh() }, 300) }
  fun chooseFx(mode: String) { fx = mode; fxBusy = false; fxProgress = -1
    if (uris.isEmpty()) return
    if (mode == "off") { fxSwapTo(Uri.parse(uris[idx])); fxToast("Surround off"); return }
    val c = fxCached(uris[idx])
    if (c != null) { fxSwapTo(Uri.fromFile(c)); fxToast(mode + " on") } else fxStart(idx)
    fxPrefetch(idx + 1) }
  private fun fxPrefetch(i: Int) { if (fxMode != "off" && !shuffle && i in uris.indices) fxStart(i) }
  private fun fxStart(i: Int) {
    val mode = fxMode; if (mode == "off" || i !in uris.indices) return
    val us = uris[i]; val u = Uri.parse(us)
    if (u.scheme != "content" && u.scheme != "file") { if (i == idx) fxToast("Surround works on songs stored on this phone"); return }
    val out = Fx.cacheFile(this, us, mode); if (out.exists()) return
    val key = us + "|" + mode; if (!fxJobs.add(key)) return
    if (i == idx) { fxBusy = true; fxProgress = 0; fxToast("Converting to " + mode + " in the background. The normal version plays meanwhile.") }
    fxPool.execute {
      var err: String? = null
      try { Fx.convert(this, u, mode, out, { fxMode != mode || (uris.getOrNull(idx) != us && uris.getOrNull(idx + 1) != us) }) { pct -> if (uris.getOrNull(idx) == us) fxProgress = pct } }
      catch (e: Throwable) { err = e.message ?: e.javaClass.simpleName; out.delete() }
      h.post {
        fxJobs.remove(key)
        if (uris.getOrNull(idx) == us && fxMode == mode) {
          fxBusy = false; fxProgress = -1
          if (err == null) { fxSwapTo(Uri.fromFile(out)); fxToast(mode + " on") } else if (err != "cancelled") fxToast("Couldn't convert: " + (err ?: "").take(80))
        }
      }
    }
  }
  /** A random song that is never the one that just played. */
  private fun rnd(): Int { if (uris.size < 2) return 0; var r = Random.nextInt(uris.size); while (r == idx) r = Random.nextInt(uris.size); return r }
  fun applyBoost(v: Int) { boost = v; try { mp.volume = v } catch (_: Throwable) {} }
  fun setCustomEq(on: Boolean, pre: Float, b: FloatArray) { try { if (!on) { eqIdx = -1; mp.setEqualizer(null) } else { eqIdx = -2; val e = MediaPlayer.Equalizer.create(); e.preAmp = pre
        for (i in 0 until minOf(10, MediaPlayer.Equalizer.getBandCount())) e.setAmp(i, b.getOrElse(i) { 0f }); eq = e; mp.setEqualizer(e) } } catch (_: Throwable) {} }
  fun setEq(preset: Int) { eqIdx = preset; try { if (preset < 0) mp.setEqualizer(null) else { eq = MediaPlayer.Equalizer.createFromPreset(preset); mp.setEqualizer(eq) } } catch (_: Throwable) {} }
  fun sleep(min: Int) { h.removeCallbacks(sleepRun); if (min > 0) h.postDelayed(sleepRun, min * 60000L) }
  private val sleepRun = Runnable { mp.pause(); refresh() }
  override fun onTaskRemoved(rootIntent: Intent?) { super.onTaskRemoved(rootIntent); if (!getSharedPreferences("esdy", 0).getBoolean("music_bg", false)) stopAll() }
  fun stopTape() { mp.pause(); mp.time = 0; refresh() }
  fun stopAll() { @Suppress("DEPRECATION") stopForeground(true); stopSelf() }
  private fun pi(a: String) = PendingIntent.getService(this, a.hashCode(), Intent(this, MusicService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
  private fun act(res: Int, t: String, a: String) = Notification.Action.Builder(Icon.createWithResource(this, res), t, pi(a)).build()
  private fun notif(): Notification { updateSession()
    val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CH) else Notification.Builder(this)
    return b.setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(title).setContentText(artist.ifEmpty { "ESDY HQ Player" }).setOngoing(mp.isPlaying)
      .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MusicActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
      .addAction(act(android.R.drawable.ic_media_previous, "Previous", "prev"))
      .addAction(act(if (mp.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play, "Play/Pause", "toggle"))
      .addAction(act(android.R.drawable.ic_media_next, "Next", "next")).addAction(act(android.R.drawable.ic_menu_close_clear_cancel, "Stop", "stop"))
      .setStyle(Notification.MediaStyle().setShowActionsInCompactView(0, 1, 2).also { st -> session?.let { st.setMediaSession(it.sessionToken) } }).build()
  }
  override fun onDestroy() { super.onDestroy(); instance = null; try { session?.release() } catch (_: Throwable) {}; h.removeCallbacksAndMessages(null); try { pfd?.close() } catch (_: Exception) {}; mp.stop(); mp.release(); lib.release() }
}
