package com.esdy.hqmediaplayer

import android.Manifest
import android.app.DownloadManager
import android.os.Environment
import android.content.ContentUris
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.text.InputType
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.util.concurrent.Executors

class HomeActivity : AppCompatActivity() {
  companion object { var unlocked = false }
  data class V(val uri: Uri, val name: String, val ms: Long, val size: Long, val folder: String, val artist: String = "", val added: Long = 0)
  class Row(val uri: Uri?, val icon: String, val t: String, val s: String)
  private val videos = mutableListOf<V>(); private val songs = mutableListOf<V>(); private var shown = listOf<V>()
  private var tab = 0; private var sortI = 0; private var folder: String? = null; private var flat = false; private var q = ""
  private val ex = Executors.newFixedThreadPool(2); private val cache = HashMap<Uri, Bitmap?>(); private val h = Handler(Looper.getMainLooper())
  private val prefs by lazy { getSharedPreferences("esdy", 0) }
  private lateinit var grid: GridView; private var appliedKey = ""; private lateinit var lv: ListView; private lateinit var title: TextView; private lateinit var mini: View; private lateinit var miniTitle: TextView
  private lateinit var miniPlay: ImageView; private lateinit var navL: TextView; private lateinit var navM: TextView; private lateinit var fab: View

  override fun onCreate(b: Bundle?) {
    super.onCreate(b); setContentView(R.layout.activity_home)
    lv = findViewById(R.id.list); grid = findViewById(R.id.grid); sortI = prefs.getInt("msort", 0); title = findViewById(R.id.title); mini = findViewById(R.id.mini); miniTitle = findViewById(R.id.miniTitle)
    miniPlay = findViewById(R.id.miniPlay); navL = findViewById(R.id.navL); navM = findViewById(R.id.navM); fab = findViewById(R.id.fab); applyTheme()
    navL.setOnClickListener { tab = 0; folder = null; render() }; navM.setOnClickListener { tab = 1; folder = null; render() }
    findViewById<View>(R.id.bAll).setOnClickListener { flat = !flat; folder = null; tab = 0; render() }
    findViewById<View>(R.id.bSearch).setOnClickListener { val et = EditText(this); et.setText(q)
      AlertDialog.Builder(this).setTitle("Search").setView(et).setPositiveButton("OK") { _, _ -> q = et.text.toString().trim(); render() }.setNegativeButton("Clear") { _, _ -> q = ""; render() }.show() }
    findViewById<ImageView>(R.id.bSet).apply { setColorFilter(T.text(this@HomeActivity)); setOnClickListener { startActivity(Intent(this@HomeActivity, SettingsActivity::class.java).putStringArrayListExtra("folders", ArrayList(videos.map { it.folder }.distinct().sorted()))) } }
    fab.setOnClickListener { prefs.getString("last", null)?.let { startActivity(Intent(this, PlayerActivity::class.java).setData(Uri.parse(it))) } }
    miniPlay.setOnClickListener { MusicService.instance?.toggle() }; mini.setOnClickListener { startActivity(Intent(this, MusicActivity::class.java)) }; findViewById<View>(R.id.miniNext).setOnClickListener { MusicService.instance?.let { it.next() } }
    findViewById<View>(R.id.miniQ).setOnClickListener { val s = MusicService.instance ?: return@setOnClickListener
      AlertDialog.Builder(this).setTitle("Playing queue").setItems(s.names.toTypedArray()) { _, i -> s.jump(i) }.show() }
    chip(R.drawable.ic_music, "Music") { tab = 1; folder = null; render() }; chip(R.drawable.ic_folder, "Browse") { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("video/*").addCategory(Intent.CATEGORY_OPENABLE), 1) }
    chip(R.drawable.ic_globe, "Network") { val et = EditText(this); et.hint = "https://…/video.mkv"
      AlertDialog.Builder(this).setTitle("Play network stream").setView(et).setPositiveButton("Play") { _, _ -> openUrl(et.text.toString().trim()) }.show() }
    chip(R.drawable.ic_play, "Resume") { fab.performClick() }; chip(R.drawable.ic_history, "Recent") { recentDlg() }; chip(R.drawable.ic_lan, "LAN") { startActivity(Intent(this, NetworkActivity::class.java)) }; chip(R.drawable.ic_tv, "TV") { startActivity(Intent(this, IptvActivity::class.java)) }; chip(R.drawable.ic_download, "Download") { downloadDlg() }; chip(R.drawable.ic_cloud, "Torrent") { torrentDlg() }
    gate { start() }; maybeWelcome(); showCrash()
  }
  private fun gate(f: () -> Unit) { if (!Pin.isSet(prefs) || unlocked) { f(); return }
    val et = EditText(this).apply { inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD; hint = "PIN" }
    AlertDialog.Builder(this).setTitle("Enter PIN").setView(et).setCancelable(false).setPositiveButton("OK") { _, _ ->
      if (Pin.check(prefs, et.text.toString())) { unlocked = true; f() } else { Toast.makeText(this, Pin.failText(prefs), Toast.LENGTH_SHORT).show(); gate(f) } }.setNegativeButton("Exit") { _, _ -> finish() }.show() }
  private fun start() {
    val perms = if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.POST_NOTIFICATIONS) else if (Build.VERSION.SDK_INT <= 28) arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE) else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    if (perms.all { checkSelfPermission(it) == 0 }) load() else requestPermissions(perms, 2)
  }
  override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) { load() }
  override fun onResume() { super.onResume(); if (themeKey() != appliedKey) { recreate(); return }; load(); tickMini() }
  override fun onPause() { super.onPause(); h.removeCallbacksAndMessages(null) }
  // The lock closes again when the app has been away for two minutes (moving between our own screens does not count).
  private var leftAt = 0L; private var ownNav = false
  override fun startActivity(i: Intent?) { ownNav = true; super.startActivity(i) }
  @Suppress("DEPRECATION") override fun startActivityForResult(i: Intent?, code: Int, o: android.os.Bundle?) { ownNav = true; super.startActivityForResult(i, code, o) }
  override fun onStop() { super.onStop(); leftAt = if (ownNav) 0L else android.os.SystemClock.uptimeMillis() }
  override fun onStart() { super.onStart(); if (leftAt > 0 && Pin.isSet(prefs) && android.os.SystemClock.uptimeMillis() - leftAt > 120000) { unlocked = false; gate { load() } }; ownNav = false; leftAt = 0 }
  override fun onActivityResult(r: Int, c: Int, d: Intent?) { if (r == 77) { if (c == RESULT_OK) { Toast.makeText(this, "Deleted", Toast.LENGTH_SHORT).show(); load() }; return }; val u = d?.data ?: return
    if (r == 21) { sendToTorrent(Intent(Intent.ACTION_VIEW).setDataAndType(u, "application/x-bittorrent").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); return }
    try { contentResolver.takePersistableUriPermission(u, 1) } catch (_: Exception) {}; startActivity(Intent(this, PlayerActivity::class.java).setData(u)) }
  override fun onBackPressed() { if (folder != null) { folder = null; render() } else if (tab == 1 || flat) { tab = 0; flat = false; render() } else super.onBackPressed() }

  private fun share(u: Uri) { try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(contentResolver.getType(u) ?: "*/*").putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share")) } catch (_: Exception) { Toast.makeText(this, "Cannot share this file", Toast.LENGTH_SHORT).show() } }
  private fun destDir(n: String): String { val e = n.substringAfterLast('.', "").lowercase()
    return if (e in listOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "wma")) Environment.DIRECTORY_MUSIC else if (e in listOf("mp4", "mkv", "avi", "mov", "webm", "flv", "wmv", "3gp", "ts", "m4v")) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_DOWNLOADS }
  private fun downloadDlg() { val et = EditText(this); et.hint = "Direct link to a video or music file (.mp4, .mkv, .mp3)"
    AlertDialog.Builder(this).setTitle("Download from link").setMessage("Only download files you have the right to. Links to YouTube and similar sites are not supported.").setView(et)
      .setPositiveButton("Download") { _, _ -> val url = et.text.toString().trim()
        if (!url.startsWith("http")) { Toast.makeText(this, "Enter a link starting with http", Toast.LENGTH_SHORT).show(); return@setPositiveButton }
        val name = Uri.parse(url).lastPathSegment?.takeIf { it.contains('.') } ?: ("video_" + System.currentTimeMillis() + ".mp4")
        try { val r = DownloadManager.Request(Uri.parse(url)).setTitle(name).setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED).setDestinationInExternalPublicDir(destDir(name), "ESDY/$name")
          (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(r); Toast.makeText(this, "Download started. See the notification.", Toast.LENGTH_LONG).show() } catch (e: Exception) { Toast.makeText(this, "Cannot download this link", Toast.LENGTH_LONG).show() } }
      .setNegativeButton("Cancel", null).show() }
  private fun showCrash() { val f = java.io.File(filesDir, "crash.txt"); if (!f.exists()) return
    val t = try { f.readText() } catch (e: Exception) { "" }; f.delete(); if (t.isBlank()) return
    AlertDialog.Builder(this).setTitle("The app closed last time").setMessage("Please send a screenshot of this message:\n\n" + t.take(1400)).setPositiveButton("Close", null).show() }
  private fun maybeWelcome() { if (prefs.getBoolean("welcome", false)) return; prefs.edit().putBoolean("welcome", true).apply()
    AlertDialog.Builder(this).setTitle("Welcome to ESDY HQ Player").setMessage(T.TIPS).setPositiveButton("Got it", null).show() }
  private fun openUrl(u0: String) { val u = M3u.fixUrl(u0); if (M3u.isPlaylistUrl(u)) startActivity(Intent(this, IptvActivity::class.java).putExtra("open_url", u)) else startActivity(Intent(this, PlayerActivity::class.java).setData(Uri.parse(u))) }
  private val UT = "com.utorrent.client"
  private fun torrentDlg() { AlertDialog.Builder(this).setTitle("Torrent download").setItems(arrayOf("Download inside this app", "Send a magnet link to uTorrent", "Open a .torrent file in uTorrent", "Get uTorrent (Play Store)", "My downloads")) { _, i -> when (i) {
      0 -> startActivity(Intent(this, TorrentActivity::class.java)); 1 -> magnetDlg(); 2 -> startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE), 21); 3 -> getUtorrent()
      else -> if (videos.any { it.folder == "Download" }) { tab = 0; flat = false; folder = "Download"; render() } else Toast.makeText(this, "No videos in Download yet. Check Folders.", Toast.LENGTH_LONG).show() } }.show() }
  private fun magnetDlg() { val et = EditText(this); et.hint = "magnet:?xt=urn:btih:..."
    AlertDialog.Builder(this).setTitle("Add a magnet link").setMessage("Opens uTorrent to download. Only download files you have the right to.").setView(et)
      .setPositiveButton("Open in uTorrent") { _, _ -> val m = et.text.toString().trim(); if (!m.startsWith("magnet:")) Toast.makeText(this, "Paste a link that starts with magnet:", Toast.LENGTH_LONG).show() else sendToTorrent(Intent(Intent.ACTION_VIEW, Uri.parse(m))) }
      .setNegativeButton("Cancel", null).show() }
  private fun sendToTorrent(i: Intent) { try { startActivity(Intent(i).setPackage(UT)) } catch (e: Exception) { try { startActivity(i) } catch (x: Exception) {
      AlertDialog.Builder(this).setTitle("No torrent app found").setMessage("Install uTorrent from the Play Store, or use the built-in downloader (Torrent, then Download inside this app).")
        .setPositiveButton("Get uTorrent") { _, _ -> getUtorrent() }.setNegativeButton("Cancel", null).show() } } }
  private fun getUtorrent() { try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + UT))) } catch (e: Exception) { try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + UT))) } catch (x: Exception) { Toast.makeText(this, "Cannot open the store.", Toast.LENGTH_LONG).show() } } }
  private fun recentDlg() { val r = Recent.list(this); if (r.isEmpty()) { Toast.makeText(this, "Nothing played yet", Toast.LENGTH_SHORT).show(); return }
    AlertDialog.Builder(this).setTitle("Recently played").setItems(r.map { it.second }.toTypedArray()) { _, i -> startActivity(Intent(this, PlayerActivity::class.java).setData(Uri.parse(r[i].first))) }.show() }
  private fun hideItem(v: V) { MediaOps.hide(this, v.uri.toString()); Toast.makeText(this, "Removed from your list. You can bring it back in Settings.", Toast.LENGTH_LONG).show(); load() }
  private fun confirmDelete(v: V) { AlertDialog.Builder(this).setTitle("Delete from phone?").setMessage(v.name + "\n\nThis removes the file from your phone for good.").setPositiveButton("Delete") { _, _ ->
      try { val si = MediaOps.delete(this, listOf(v.uri)); if (si != null) startIntentSenderForResult(si, 77, null, 0, 0, 0) else { Toast.makeText(this, "Deleted", Toast.LENGTH_SHORT).show(); load() } }
      catch (_: Exception) { Toast.makeText(this, "Could not delete this file", Toast.LENGTH_SHORT).show() } }.setNegativeButton("Cancel", null).show() }
  private fun videoMenu(v: V) { AlertDialog.Builder(this).setTitle(v.name).setItems(arrayOf("Play", "Share", "Remove from my list", "Delete from phone")) { _, w -> when (w) { 0 -> open(listOf(v), 0); 1 -> share(v.uri); 2 -> hideItem(v); else -> confirmDelete(v) } }.show() }
  private var curSongs = listOf<V>()
  private fun playlistsDlg() { val n = Playlists.names(this)
    AlertDialog.Builder(this).setTitle("Playlists").setItems((listOf("＋ New playlist") + n).toTypedArray()) { _, i -> if (i == 0) newPlaylist { render() } else openPlaylist(n[i - 1]) }.show() }
  private fun newPlaylist(then: (String) -> Unit) { val et = EditText(this)
    AlertDialog.Builder(this).setTitle("New playlist").setView(et).setPositiveButton("Create") { _, _ -> val s = et.text.toString().trim(); if (s.isNotEmpty()) { Playlists.create(this, s); then(s) } }.setNegativeButton("Cancel", null).show() }
  private fun openPlaylist(name: String) { AlertDialog.Builder(this).setTitle(name).setItems(arrayOf("Play", "Songs…", "Start from a random song", "Delete playlist")) { _, w ->
      val (u, nn, ar) = Playlists.items(this, name)
      if (w == 3) { Playlists.delete(this, name); render() }
      else if (u.isEmpty()) Toast.makeText(this, "This playlist is empty. Long-press a song in the Music tab to add it.", Toast.LENGTH_LONG).show()
      else if (w == 1) AlertDialog.Builder(this).setTitle(name).setItems(nn.toTypedArray()) { _, k -> AlertDialog.Builder(this).setTitle(nn[k]).setItems(arrayOf("Play from here", "Remove from playlist")) { _, a ->
          if (a == 0) { MusicService.start(this, u, nn, ar, k); startActivity(Intent(this, MusicActivity::class.java)) } else { Playlists.removeSong(this, name, u[k]); Toast.makeText(this, "Removed", Toast.LENGTH_SHORT).show() } }.show() }.show()
      else { MusicService.start(this, u, nn, ar, if (w == 2) u.indices.random() else 0); startActivity(Intent(this, MusicActivity::class.java)) } }.show() }
  private fun songMenu(s: V) { val key = s.uri.toString(); val fav = (prefs.getStringSet("favs", emptySet()) ?: emptySet<String>()).contains(key)
    AlertDialog.Builder(this).setTitle(s.name).setItems(arrayOf("Add to playlist", if (fav) "Remove from favourites" else "Add to favourites", "Share", "Remove from my list", "Delete from phone")) { _, w -> when (w) {
      0 -> { val n = Playlists.names(this); AlertDialog.Builder(this).setTitle("Add to playlist").setItems((listOf("＋ New playlist") + n).toTypedArray()) { _, i ->
          if (i == 0) newPlaylist { nm -> Playlists.add(this, nm, key, s.name, s.artist); Toast.makeText(this, "Added to $nm", Toast.LENGTH_SHORT).show() } else { Playlists.add(this, n[i - 1], key, s.name, s.artist); Toast.makeText(this, "Added to ${n[i - 1]}", Toast.LENGTH_SHORT).show() } }.show() }
      1 -> { val f = (prefs.getStringSet("favs", emptySet()) ?: emptySet<String>()).toMutableSet(); if (!f.add(key)) f.remove(key); prefs.edit().putStringSet("favs", HashSet(f)).apply(); render() }
      2 -> share(s.uri)
      3 -> hideItem(s)
      else -> confirmDelete(s) } }.show() }
  private fun dp(x: Int) = (x * resources.displayMetrics.density).toInt()
  private fun dur(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)
  private fun chip(icon: Int, label: String, f: () -> Unit) {
    val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(10), dp(4), dp(10), dp(4)); setOnClickListener { f() } }
    c.addView(ImageView(this).apply { setImageResource(icon); setColorFilter(T.accent(this@HomeActivity)); scaleType = ImageView.ScaleType.FIT_CENTER; setPadding(dp(15), dp(15), dp(15), dp(15)); layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
      background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(T.chip(this@HomeActivity)) } })
    c.addView(TextView(this).apply { text = label; textSize = 12f; setTextColor(T.text(this@HomeActivity)); gravity = Gravity.CENTER; setPadding(0, dp(4), 0, 0) })
    findViewById<LinearLayout>(R.id.chips).addView(c)
  }
  private fun tickMini() { val s = MusicService.instance
    mini.visibility = if (s != null && s.hasMedia) View.VISIBLE else View.GONE
    if (s != null && s.hasMedia) { miniTitle.text = s.title; miniPlay.setImageResource(if (s.playing) R.drawable.ic_pause else R.drawable.ic_play) }
    h.postDelayed({ tickMini() }, 500) }

  private fun load() {
    videos.clear(); songs.clear()
    try { contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.DURATION, MediaStore.Video.Media.SIZE, MediaStore.Video.Media.BUCKET_DISPLAY_NAME), null, null, "${MediaStore.Video.Media.DATE_ADDED} DESC")?.use { c ->
      while (c.moveToNext()) videos.add(V(ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, c.getLong(0)), c.getString(1) ?: "video", c.getLong(2), c.getLong(3), c.getString(4) ?: "Internal storage")) } } catch (_: Exception) {}
    try { contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.SIZE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.DATE_ADDED), "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE")?.use { c ->
      while (c.moveToNext()) songs.add(V(ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(0)), c.getString(1) ?: "song", c.getLong(2), c.getLong(3), "", c.getString(4) ?: "", c.getLong(5))) } } catch (_: Exception) {}
    val hid = MediaOps.hidden(this); if (hid.isNotEmpty()) { videos.removeAll { it.uri.toString() in hid }; songs.removeAll { it.uri.toString() in hid } }
    render()
  }
  private fun open(list: List<V>, i: Int) {
    val s = maxOf(0, i - 100); val sub = list.drop(s).take(300)
    startActivity(Intent(this, PlayerActivity::class.java).setData(list[i].uri).putStringArrayListExtra("uris", ArrayList(sub.map { it.uri.toString() }))
      .putStringArrayListExtra("names", ArrayList(sub.map { it.name })).putExtra("index", i - s))
  }
  private var musicHdr: View? = null
  private fun musicHeader(favCount: Int, plCount: Int, favAct: () -> Unit, shuffleAct: () -> Unit): View {
    val me = this; val acc = T.accent(me); val root = LinearLayout(me).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(6), dp(14), dp(6)) }
    val hero = LinearLayout(me).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), dp(18), dp(16), dp(18)); background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(acc, T.dark(acc, .55f))).apply { cornerRadius = dp(22).toFloat() } }
    val tx = LinearLayout(me).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
    tx.addView(TextView(me).apply { text = "Your music"; textSize = 20f; setTextColor(-1); typeface = Typeface.DEFAULT_BOLD }); tx.addView(TextView(me).apply { text = "${songs.size} songs  ·  tap to shuffle all"; textSize = 13f; setTextColor(0xCCFFFFFF.toInt()) })
    hero.addView(tx); hero.addView(ImageView(me).apply { setImageResource(R.drawable.ic_shuffle); setColorFilter(acc); setPadding(dp(14), dp(14), dp(14), dp(14)); layoutParams = LinearLayout.LayoutParams(dp(56), dp(56)); background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(-1) } })
    hero.setOnClickListener { shuffleAct() }; root.addView(hero)
    val row = LinearLayout(me).apply { setPadding(0, dp(12), 0, dp(4)) }
    fun tile(icon: Int, t: String, s: String, f: () -> Unit) {
      val c = LinearLayout(me).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(14), dp(10), dp(14)); background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(T.card(me)) }; setOnClickListener { f() } }
      c.addView(ImageView(me).apply { setImageResource(icon); setColorFilter(acc); layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)) })
      c.addView(TextView(me).apply { text = t; textSize = 14f; setTextColor(T.text(me)); typeface = Typeface.DEFAULT_BOLD; setPadding(0, dp(8), 0, 0) })
      c.addView(TextView(me).apply { text = s; textSize = 11f; setTextColor(T.sub(me)); maxLines = 1 })
      row.addView(c, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(4), 0, dp(4), 0) }) }
    tile(R.drawable.ic_fav_on, "Favourites", "$favCount songs") { favAct() }
    tile(R.drawable.ic_queue, "Playlists", "$plCount playlists") { playlistsDlg() }
    tile(R.drawable.ic_sort, "Sort", listOf("A–Z", "Artist", "Recent")[sortI]) { sortI = (sortI + 1) % 3; prefs.edit().putInt("msort", sortI).apply(); render() }
    root.addView(row)
    root.addView(TextView(me).apply { text = "All songs"; textSize = 13f; setTextColor(T.sub(me)); setPadding(dp(6), dp(10), 0, dp(4)) })
    return root }
  private fun themeKey() = "${T.mode(this)}-${prefs.getInt("accent", 0)}-${prefs.getBoolean("cards", true)}-${prefs.getInt("bgstyle", 0)}"
  private fun applyTheme() { appliedKey = themeKey(); findViewById<View>(R.id.root).background = T.bgDrawable(this); for (id in intArrayOf(R.id.bAll, R.id.bSearch)) findViewById<ImageView>(id).setColorFilter(T.text(this)); title.setTextColor(T.text(this)); findViewById<View>(R.id.nav).setBackgroundColor(T.nav(this))
    fab.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(T.accent(this@HomeActivity)) } }
  private fun cardAdapter(rows: List<Row>) = object : BaseAdapter() {
    override fun getCount() = rows.size; override fun getItem(i: Int) = rows[i]; override fun getItemId(i: Int) = i.toLong()
    override fun getView(i: Int, v: View?, p: ViewGroup): View {
      val r = rows[i]; val ctx = this@HomeActivity; val acc = T.accent(ctx); val isFolder = r.uri == null
      val card = FrameLayout(ctx).apply { layoutParams = AbsListView.LayoutParams(-1, dp(if (isFolder) 104 else 128)); clipToOutline = true; outlineProvider = ViewOutlineProvider.BACKGROUND
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, if (isFolder) intArrayOf(acc, T.dark(acc, .5f)) else intArrayOf(T.card(ctx), T.card(ctx))).apply { cornerRadius = dp(18).toFloat() } }
      if (isFolder) {
        card.addView(ImageView(ctx).apply { setImageResource(R.drawable.ic_folder); setColorFilter(0xFFFFFFFF.toInt()); layoutParams = FrameLayout.LayoutParams(dp(64), dp(64)); setPadding(dp(14), dp(14), dp(10), dp(10)) })
        card.addView(LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, dp(12), dp(12)); layoutParams = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)
          addView(TextView(ctx).apply { text = r.t; textSize = 15f; setTextColor(-1); maxLines = 2; typeface = Typeface.DEFAULT_BOLD }); addView(TextView(ctx).apply { text = r.s; textSize = 12f; setTextColor(0xCCFFFFFF.toInt()) }) })
      } else {
        val ph = ImageView(ctx).apply { setImageResource(T.iconFor(r.icon).let { if (it == 0) R.drawable.ic_play else it }); setColorFilter(T.sub(ctx)); scaleType = ImageView.ScaleType.CENTER; setBackgroundColor(T.chip(ctx)) }
        val img = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP; tag = r.uri; visibility = View.GONE }
        card.addView(ph, FrameLayout.LayoutParams(-1, -1)); card.addView(img, FrameLayout.LayoutParams(-1, -1))
        card.addView(View(ctx).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0xCC000000.toInt())) }, FrameLayout.LayoutParams(-1, dp(70), Gravity.BOTTOM))
        card.addView(LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, dp(10), dp(8)); layoutParams = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)
          addView(TextView(ctx).apply { text = r.t; textSize = 12f; setTextColor(-1); maxLines = 2 }); addView(TextView(ctx).apply { text = r.s; textSize = 10f; setTextColor(0xCCFFFFFF.toInt()) }) })
        r.uri?.let { u -> ex.execute { val bmp = cache.getOrPut(u) { try { if (Build.VERSION.SDK_INT >= 29) contentResolver.loadThumbnail(u, Size(400, 240), null) else null } catch (_: Throwable) { null } }
          runOnUiThread { if (img.tag == u && bmp != null) { img.setImageBitmap(bmp); img.visibility = View.VISIBLE; ph.visibility = View.GONE } } } }
      }
      card.alpha = 0f; card.translationY = dp(16).toFloat(); card.animate().alpha(1f).translationY(0f).setDuration(260).setStartDelay(minOf(i, 8) * 40L).start()
      return card } }
  private fun render() {
    val hidden = prefs.getStringSet("hidden", emptySet()) ?: emptySet<String>(); val ql = q.lowercase(); val on = T.accent(this@HomeActivity); val off = T.sub(this@HomeActivity)
    navL.setTextColor(if (tab == 0) on else off); navM.setTextColor(if (tab == 1) on else off); navL.compoundDrawables[1]?.mutate()?.setTint(if (tab == 0) on else off); navM.compoundDrawables[1]?.mutate()?.setTint(if (tab == 1) on else off)
    title.text = if (tab == 1) "Music" else (folder ?: if (flat) "All videos" else "Folders")
    fab.visibility = if (tab == 0 && prefs.getString("last", null) != null) View.VISIBLE else View.GONE
    var header: View? = null; val rows = mutableListOf<Row>(); val acts = mutableListOf<() -> Unit>()
    if (tab == 1) { val favs = prefs.getStringSet("favs", emptySet()) ?: emptySet<String>(); val favList = songs.filter { it.uri.toString() in favs }
      val favAct = { if (favList.isEmpty()) Toast.makeText(this, "No favourites yet. Tap the heart in the music player.", Toast.LENGTH_SHORT).show() else { MusicService.start(this, favList.map { it.uri.toString() }, favList.map { it.name }, favList.map { it.artist }, 0); startActivity(Intent(this, MusicActivity::class.java)) } }
      val base = when (sortI) { 1 -> songs.sortedBy { it.artist.lowercase() }; 2 -> songs.sortedByDescending { it.added }; else -> songs }
      val list = base.filter { ql.isEmpty() || it.name.lowercase().contains(ql) }
      curSongs = list
      header = musicHeader(favList.size, Playlists.names(this).size, favAct) { val shuf = list.shuffled(); if (shuf.isNotEmpty()) { MusicService.start(this, shuf.map { it.uri.toString() }, shuf.map { it.name }, shuf.map { it.artist }, 0); startActivity(Intent(this, MusicActivity::class.java)) } }
      list.forEachIndexed { i, s -> rows.add(Row(s.uri, "🎵", s.name, "${s.artist}  ·  ${dur(s.ms)}")); acts.add { MusicService.start(this, list.map { it.uri.toString() }, list.map { it.name }, list.map { it.artist }, i); startActivity(Intent(this, MusicActivity::class.java)) } }
    } else if (folder == null && !flat) {
      videos.filter { it.folder !in hidden && (ql.isEmpty() || it.name.lowercase().contains(ql)) }.groupBy { it.folder }.forEach { (f, l) -> rows.add(Row(null, "📁", f, "${l.size} video${if (l.size > 1) "s" else ""}")); acts.add { folder = f; render() } }
    } else { val list = videos.filter { (folder == null || it.folder == folder) && it.folder !in hidden && (ql.isEmpty() || it.name.lowercase().contains(ql)) }; shown = list
      list.forEachIndexed { i, v -> rows.add(Row(v.uri, "▶", v.name, "${dur(v.ms)}  ·  %.1f MB".format(v.size / 1048576.0))); acts.add { open(list, i) } } }
    musicHdr?.let { lv.removeHeaderView(it) }; musicHdr = header; header?.let { lv.addHeaderView(it, null, false) }
    val useCards = tab == 0 && prefs.getBoolean("cards", true); grid.visibility = if (useCards) View.VISIBLE else View.GONE; lv.visibility = if (useCards) View.GONE else View.VISIBLE
    if (useCards) { grid.adapter = cardAdapter(rows); grid.setOnItemClickListener { _, _, i, _ -> acts[i]() }; grid.setOnItemLongClickListener { _, _, i, _ -> rows[i].uri?.let { u -> videos.firstOrNull { it.uri == u }?.let { vv -> videoMenu(vv) } ?: share(u) }; true } }
    lv.adapter = object : BaseAdapter() {
      override fun getCount() = rows.size; override fun getItem(i: Int) = rows[i]; override fun getItemId(i: Int) = i.toLong()
      override fun getView(i: Int, v: View?, p: ViewGroup): View { val r = rows[i]; val row = LinearLayout(this@HomeActivity).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(10), dp(16), dp(10)) }
        val th = ImageView(this@HomeActivity).apply { setImageResource(T.iconFor(r.icon).let { if (it == 0) R.drawable.ic_play else it }); setColorFilter(T.sub(this@HomeActivity)); scaleType = ImageView.ScaleType.CENTER; layoutParams = LinearLayout.LayoutParams(if (r.icon == "🎵") dp(60) else dp(110), if (r.icon == "🎵") dp(60) else dp(62)); setBackgroundColor(T.chip(this@HomeActivity)) }
        val img = ImageView(this@HomeActivity).apply { layoutParams = LinearLayout.LayoutParams(if (r.icon == "🎵") dp(60) else dp(110), if (r.icon == "🎵") dp(60) else dp(62)); scaleType = ImageView.ScaleType.CENTER_CROP; tag = r.uri; visibility = View.GONE }
        val fl = FrameLayout(this@HomeActivity); fl.addView(th); fl.addView(img); fl.background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(T.chip(this@HomeActivity)) }; fl.clipToOutline = true; fl.outlineProvider = ViewOutlineProvider.BACKGROUND
        r.uri?.let { u -> ex.execute { val bmp = cache.getOrPut(u) { try { if (Build.VERSION.SDK_INT >= 29) contentResolver.loadThumbnail(u, Size(240, 136), null) else null } catch (_: Throwable) { null } }
          runOnUiThread { if (img.tag == u && bmp != null) { img.setImageBitmap(bmp); img.visibility = View.VISIBLE } } } }
        val box = LinearLayout(this@HomeActivity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0) }
        box.addView(TextView(this@HomeActivity).apply { text = r.t; textSize = 15f; setTextColor(T.text(this@HomeActivity)); maxLines = 2 })
        box.addView(TextView(this@HomeActivity).apply { text = r.s; textSize = 12f; setTextColor(T.sub(this@HomeActivity)) })
        row.addView(fl); row.addView(box); return row }
    }
    lv.setOnItemClickListener { _, _, i, _ -> val k = i - lv.headerViewsCount; if (k in acts.indices) acts[k]() }
    lv.setOnItemLongClickListener { _, _, i, _ -> val k = i - lv.headerViewsCount; if (tab == 1 && k in curSongs.indices) songMenu(curSongs[k]) else if (k in rows.indices) rows[k].uri?.let { u -> videos.firstOrNull { it.uri == u }?.let { vv -> videoMenu(vv) } ?: share(u) }; true }
  }
}
