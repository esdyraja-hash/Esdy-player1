package com.esdy.hqmediaplayer

import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.View
import android.os.*
import android.util.Size
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import org.videolan.libvlc.MediaPlayer
import java.util.concurrent.Executors

class MusicActivity : AppCompatActivity() {
  private val h = Handler(Looper.getMainLooper()); private val ex = Executors.newSingleThreadExecutor(); private val prefs by lazy { getSharedPreferences("esdy", 0) }
  private lateinit var deck: DeckView; private lateinit var seek: SeekBar; private var lrc: List<Lrc.L> = emptyList(); private var lrcFor = ""; private var lastIdx = -1; private var skinBase = -1; private val born = SystemClock.uptimeMillis()
  private fun t(id: Int) = findViewById<TextView>(id)
  private fun im(id: Int) = findViewById<ImageView>(id)
  private fun fmt(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)
  private fun svc() = MusicService.instance

  override fun onCreate(b: Bundle?) {
    super.onCreate(b); setContentView(R.layout.activity_music); requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    deck = DeckView(this).also { findViewById<FrameLayout>(R.id.deckHost).addView(it, FrameLayout.LayoutParams(-1, -1)) }; deck.mode = prefs.getInt("skin", 0)
    applyMusicBg(null)
    seek = findViewById(R.id.mSeek); t(R.id.mTitle).isSelected = true
    im(R.id.mClose).setOnClickListener { finish() }; im(R.id.mPlay).setOnClickListener { svc()?.toggle() }; im(R.id.mNext).setOnClickListener { svc()?.next() }; im(R.id.mPrev).setOnClickListener { svc()?.prev() }
    im(R.id.mShuf).setOnClickListener { toggleShuffle() }; im(R.id.mRep).setOnClickListener { cycleRepeat() }; im(R.id.mShuf2).setOnClickListener { toggleShuffle() }; im(R.id.mRep2).setOnClickListener { cycleRepeat() }
    t(R.id.mAb).setOnClickListener { svc()?.abTap() }; im(R.id.mEq).setOnClickListener { soundDlg() }; t(R.id.mSpd).setOnClickListener { spdDlg() }; t(R.id.mFx).setOnClickListener { fxDlg() }
    im(R.id.mFav).setOnClickListener { val s = svc() ?: return@setOnClickListener; val f = (prefs.getStringSet("favs", emptySet()) ?: emptySet()).toMutableSet(); if (!f.add(s.uri)) f.remove(s.uri); prefs.edit().putStringSet("favs", HashSet(f)).apply() }
    im(R.id.mMore).setOnClickListener { moreDlg() }; t(R.id.mLyr).setOnClickListener { lyrics() }
    t(R.id.mQ).setOnClickListener { val s = svc() ?: return@setOnClickListener; AlertDialog.Builder(this).setTitle("Playing Queue").setItems(s.names.toTypedArray()) { _, i -> s.jump(i) }.show() }
    im(R.id.mShare).setOnClickListener { val s = svc() ?: return@setOnClickListener; try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("audio/*").putExtra(Intent.EXTRA_STREAM, Uri.parse(s.uri)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share")) } catch (_: Exception) {} }
    seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener { private var pend = -1
      override fun onProgressChanged(sb: SeekBar, p: Int, u: Boolean) { if (u) pend = p }
      override fun onStartTrackingTouch(sb: SeekBar) { dragging = true }
      override fun onStopTrackingTouch(sb: SeekBar) { if (pend >= 0) { svc()?.let { it.seekTo(it.length * pend / 1000) }; pend = -1 }; dragging = false } })
    deckInit(); tick()
  }
  private var windDir = 0; private var dragging = false
  private val wind = object : Runnable { override fun run() { val s = svc(); if (s != null && windDir != 0) { s.seekTo((s.time + windDir * 5000L).coerceIn(0L, maxOf(0L, s.length))); h.postDelayed(this, 120) } } }
  private lateinit var panel: DeckPanelView
  private fun deckInit() { val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
    panel = DeckPanelView(this); findViewById<FrameLayout>(R.id.deckPanelHost).addView(panel, FrameLayout.LayoutParams(-1, -1))
    val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1); panel.volume = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC).toFloat() / max
    panel.onVolume = { v -> am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, (v * max).toInt().coerceIn(0, max), 0) }
    panel.onPlay = { svc()?.let { if (!it.playing) it.toggle() } }; panel.onPause = { svc()?.toggle() }
    panel.onStop = { svc()?.let { if (!it.playing && it.time < 1000) { it.stopAll(); finish() } else it.stopTape() } }
    panel.onSkip = { dir -> svc()?.let { if (dir > 0) it.next() else it.prev() } }
    panel.onWind = { dir -> windDir = dir; h.removeCallbacks(wind); if (dir != 0) h.post(wind) }
    panel.onShuffle = { toggleShuffle() }; panel.onRepeat = { cycleRepeat() } }
  private fun tick() {
    val s = svc()
    if (s == null || !s.hasMedia) { if (SystemClock.uptimeMillis() - born > 3000) { finish(); return } }
    else {
      t(R.id.mTitle).text = s.title; t(R.id.mArtist).text = s.artist; if (skinBase < 0) skinBase = kotlin.math.abs(s.uris.firstOrNull().hashCode()) % 16; deck.artist = s.artist; deck.title = s.title; deck.skin = prefs.getInt("cskin", -1).let { c -> if (c < 0) (s.idx * 5 + skinBase) % 16 else c }; deck.design = prefs.getInt("cdesign", -1).let { d -> if (d < 0) (s.idx + skinBase) % 6 else d }; deck.finish = prefs.getInt("cfinish", 0); if (!eqSynced) { eqSynced = true; applySavedEq(s) }; deck.spinning = s.playing; syncLyrics(s)
      if (s.length > 0) { deck.progress = s.time.toFloat() / s.length; if (!dragging) seek.progress = (s.time * 1000 / s.length).toInt(); t(R.id.mCur).text = fmt(s.time); t(R.id.mDur).text = fmt(s.length) }
      im(R.id.mPlay).setImageResource(if (s.playing) R.drawable.ic_pause else R.drawable.ic_play)
      val cas = deck.mode == 1; findViewById<View>(R.id.deckPanelHost).visibility = if (cas) View.VISIBLE else View.GONE; findViewById<View>(R.id.mainCtl).visibility = if (cas) View.GONE else View.VISIBLE
      panel.playing = s.playing; panel.stopped = !s.playing && s.time < 1000; panel.counter = (s.time / 1000).toInt(); panel.shuffleOn = s.shuffle; panel.repeatMode = s.loop; panel.invalidate()
      val on = 0xFFFF6B5A.toInt()
      im(R.id.mShuf).setColorFilter(if (s.shuffle) on else -1); im(R.id.mRep).setColorFilter(if (s.loop > 0) on else -1); im(R.id.mRep).setImageResource(if (s.loop == 1) R.drawable.ic_repeat_one else R.drawable.ic_repeat)
      im(R.id.mShuf2).visibility = View.GONE; im(R.id.mRep2).visibility = View.GONE; im(R.id.mShuf2).setColorFilter(if (s.shuffle) on else -1); im(R.id.mRep2).setColorFilter(if (s.loop > 0) on else -1); im(R.id.mRep2).setImageResource(if (s.loop == 1) R.drawable.ic_repeat_one else R.drawable.ic_repeat)
      t(R.id.mAb).setTextColor(if (s.abA >= 0) on else -1); t(R.id.mSpd).text = "${s.rate}".removeSuffix(".0") + "x"; t(R.id.mFx).text = s.fxLabel; t(R.id.mFx).setTextColor(if (s.fx != "off") on else -1)
      val fav = (prefs.getStringSet("favs", emptySet()) ?: emptySet()).contains(s.uri); im(R.id.mFav).setImageResource(if (fav) R.drawable.ic_fav_on else R.drawable.ic_fav); im(R.id.mFav).setColorFilter(if (fav) on else -1)
      if (s.idx != lastIdx) { lastIdx = s.idx; deck.art = null; val u = Uri.parse(s.uri)
        ex.execute { val bmp = try { if (Build.VERSION.SDK_INT >= 29) contentResolver.loadThumbnail(u, Size(600, 600), null) else null } catch (_: Throwable) { null }; runOnUiThread { deck.art = bmp; if (bmp != null && prefs.getInt("mbg", 0) == 1) applyMusicBg(android.graphics.Bitmap.createScaledBitmap(bmp, 1, 1, true).getPixel(0, 0)) } } }
    }
    h.postDelayed({ tick() }, 300)
  }
  private var eqSynced = false
  private fun dpx(x: Int) = (x * resources.displayMetrics.density).toInt()
  private fun toggleShuffle() { val s = svc() ?: return; s.shuffle = !s.shuffle; Toast.makeText(this, if (s.shuffle) "Shuffle on: songs play in random order" else "Shuffle off", Toast.LENGTH_SHORT).show() }
  private fun cycleRepeat() { val s = svc() ?: return; s.loop = (s.loop + 1) % 3; Toast.makeText(this, when (s.loop) { 1 -> "Repeat: this song again and again"; 2 -> "Repeat: the whole list again and again"; else -> "Repeat off" }, Toast.LENGTH_SHORT).show() }
  private fun applySavedEq(s: MusicService) { if (prefs.getBoolean("meq_on", false)) { val sv = (prefs.getString("meq_b", "") ?: "").split(",").mapNotNull { it.toFloatOrNull() }; s.setCustomEq(true, prefs.getFloat("meq_pre", 0f), FloatArray(10) { sv.getOrElse(it) { 0f } }) }
    val bo = prefs.getInt("m_boost", 100); if (bo != 100) s.applyBoost(bo) }
  /** Full sound control: on/off, presets, preamp, ten frequency bands and a volume boost. */
  private fun soundDlg() { val s = svc() ?: return
    var on = prefs.getBoolean("meq_on", false); var pre = prefs.getFloat("meq_pre", 0f)
    val sv = (prefs.getString("meq_b", "") ?: "").split(",").mapNotNull { it.toFloatOrNull() }; val b = FloatArray(10) { sv.getOrElse(it) { 0f } }
    val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dpx(22), dpx(10), dpx(22), dpx(6)) }
    val bars = ArrayList<SeekBar>(); val vals = ArrayList<TextView>(); var preBar: SeekBar? = null; var preTv: TextView? = null
    fun db(v: Float) = (if (v > 0) "+" else "") + v.toInt() + " dB"
    fun commit() { prefs.edit().putBoolean("meq_on", on).putFloat("meq_pre", pre).putString("meq_b", b.joinToString(",")).apply(); s.setCustomEq(on, pre, b) }
    val sw = androidx.appcompat.widget.SwitchCompat(this).apply { text = "Sound effects"; textSize = 17f; isChecked = on; setPadding(0, 0, 0, dpx(8)); setOnCheckedChangeListener { _, c -> on = c; commit() } }
    root.addView(sw)
    fun line(name: String, start: Float, change: (Float) -> Unit): Pair<SeekBar, TextView> { val row = LinearLayout(this).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
      val n = TextView(this).apply { text = name; textSize = 13f; layoutParams = LinearLayout.LayoutParams(dpx(62), -2) }
      val sb = SeekBar(this).apply { max = 40; progress = (start + 20).toInt(); layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
      val vt = TextView(this).apply { text = db(start); textSize = 12f; gravity = android.view.Gravity.END; layoutParams = LinearLayout.LayoutParams(dpx(58), -2) }
      sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener { override fun onProgressChanged(x: SeekBar, p: Int, u: Boolean) { if (u) { val v = p - 20f; vt.text = db(v); change(v); if (!on) { on = true; sw.isChecked = true } } }
        override fun onStartTrackingTouch(x: SeekBar) {}; override fun onStopTrackingTouch(x: SeekBar) {} })
      row.addView(n); row.addView(sb); row.addView(vt); root.addView(row); return sb to vt }
    fun setAll(a: FloatArray) { for (i in 0 until 10) { b[i] = a[i]; bars[i].progress = (a[i] + 20).toInt(); vals[i].text = db(a[i]) }; pre = 0f; preBar?.progress = 20; preTv?.text = db(0f); on = true; sw.isChecked = true; commit() }
    val pb = Button(this).apply { text = "Choose a preset…"; setOnClickListener { AlertDialog.Builder(this@MusicActivity).setTitle("Preset").setItems(EQ_PRE.keys.toTypedArray()) { _, i -> setAll(EQ_PRE.values.elementAt(i)) }.show() } }
    root.addView(pb)
    val p1 = line("Preamp", pre) { v -> pre = v; commit() }; preBar = p1.first; preTv = p1.second
    for (i in 0 until 10) { val l = line(EQ_HZ[i], b[i]) { v -> b[i] = v; commit() }; bars.add(l.first); vals.add(l.second) }
    val bt = TextView(this).apply { text = "Volume boost  ${prefs.getInt("m_boost", 100)}%"; textSize = 14f; setPadding(0, dpx(12), 0, 0) }
    val bb = SeekBar(this).apply { max = 100; progress = prefs.getInt("m_boost", 100) - 100 }
    bb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener { override fun onProgressChanged(x: SeekBar, p: Int, u: Boolean) { if (u) { bt.text = "Volume boost  ${100 + p}%"; prefs.edit().putInt("m_boost", 100 + p).apply(); s.applyBoost(100 + p) } }
      override fun onStartTrackingTouch(x: SeekBar) {}; override fun onStopTrackingTouch(x: SeekBar) {} })
    root.addView(bt); root.addView(bb)
    root.addView(TextView(this).apply { text = "Above 100% the sound can become distorted."; textSize = 11f; alpha = .7f })
    AlertDialog.Builder(this).setTitle("Sound").setView(ScrollView(this).apply { addView(root) }).setNeutralButton("Reset") { _, _ -> on = false; pre = 0f; for (i in 0 until 10) b[i] = 0f; commit(); prefs.edit().putInt("m_boost", 100).apply(); s.applyBoost(100) }.setPositiveButton("Done", null).show() }
  private fun eqDlg() { val s = svc() ?: return; val n = (0 until MediaPlayer.Equalizer.getPresetCount()).map { MediaPlayer.Equalizer.getPresetName(it) }
    AlertDialog.Builder(this).setTitle("Equalizer").setSingleChoiceItems((listOf("Off") + n).toTypedArray(), s.eqIdx + 1) { d, i -> s.setEq(i - 1); d.dismiss() }.show() }
  private fun fxDlg() { val s = svc() ?: return
    val names = arrayOf("Off", "5.1 Surround (virtual)", "4D  slow circle + bass", "8D  circle around your head", "12D  faster, wider, deeper", "16D  fastest, widest")
    AlertDialog.Builder(this).setTitle("Surround effect · use headphones")
      .setSingleChoiceItems(names, Fx.MODES.indexOf(s.fx).coerceAtLeast(0)) { d, w -> s.chooseFx(Fx.MODES[w]); d.dismiss() }
      .setNeutralButton("Clear converted (" + Fx.cacheSize(this) / (1024 * 1024) + " MB)") { _, _ -> Fx.clear(this); Toast.makeText(this, "Converted songs deleted", Toast.LENGTH_SHORT).show() }
      .setNegativeButton("Close", null).show() }
  private fun spdDlg() { val s = svc() ?: return; val v = floatArrayOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f)
    AlertDialog.Builder(this).setTitle("Speed").setItems(v.map { "${it}x" }.toTypedArray()) { _, i -> s.rate = v[i] }.show() }
  private fun applyMusicBg(art: Int?) { val root = findViewById<View>(R.id.musicRoot); val acc = T.accent(this)
    root.background = when (prefs.getInt("mbg", 0)) {
      1 -> GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(T.dark(art ?: acc, .6f), 0xFF18181A.toInt()))
      2 -> GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF3A1C71.toInt(), 0xFFB5557A.toInt(), 0xFFE08A4F.toInt()))
      3 -> GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF0F2027.toInt(), 0xFF203A43.toInt(), 0xFF2C5364.toInt()))
      4 -> GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF2A2A2E.toInt(), 0xFF0E0E10.toInt()))
      5 -> ColorDrawable(0xFF000000.toInt())
      else -> if (T.mode(this) == 2) ColorDrawable(0xFF000000.toInt()) else GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(T.dark(acc, .42f), 0xFF202022.toInt())) } }
  private fun moreDlg() { val s = svc() ?: return
    AlertDialog.Builder(this).setItems(arrayOf("Style: " + (if (deck.mode == 0) "Vinyl, switch to Cassette" else "Cassette, switch to Vinyl"), "Cassette design…", "Cassette colour…", "Cassette finish…", "Player background…", "Add to playlist", "Sleep timer", "Remove this song from my lists", "Delete this song from phone", "Stop playback")) { _, i ->
      when (i) { 0 -> { deck.mode = 1 - deck.mode; prefs.edit().putInt("skin", deck.mode).apply() }
        1 -> { val n = listOf("Auto (different every song)") + DeckView.DESIGNS
          AlertDialog.Builder(this).setTitle("Cassette design").setSingleChoiceItems(n.toTypedArray(), prefs.getInt("cdesign", -1) + 1) { d, w -> prefs.edit().putInt("cdesign", w - 1).putInt("skin", 1).apply(); deck.mode = 1; d.dismiss() }.show() }
        2 -> { val n = listOf("Auto (new colour every song)") + DeckView.NAMES
          AlertDialog.Builder(this).setTitle("Cassette colour").setSingleChoiceItems(n.toTypedArray(), prefs.getInt("cskin", -1) + 1) { d, w -> prefs.edit().putInt("cskin", w - 1).putInt("skin", 1).apply(); deck.mode = 1; d.dismiss() }.show() }
        3 -> AlertDialog.Builder(this).setTitle("Cassette finish (classic design)").setSingleChoiceItems(arrayOf("Solid", "Glossy", "Metallic"), prefs.getInt("cfinish", 0)) { d, w -> prefs.edit().putInt("cfinish", w).apply(); d.dismiss() }.show()
        4 -> AlertDialog.Builder(this).setTitle("Player background").setSingleChoiceItems(T.MBG_N.toTypedArray(), prefs.getInt("mbg", 0)) { d, w -> prefs.edit().putInt("mbg", w).apply(); applyMusicBg(null); d.dismiss() }.show()
        5 -> addToPl(s)
        6 -> AlertDialog.Builder(this).setTitle("Sleep timer").setItems(arrayOf("Off", "15 min", "30 min", "60 min")) { _, w -> s.sleep(intArrayOf(0, 15, 30, 60)[w]) }.show()
        7 -> { MediaOps.hide(this, s.uri); Toast.makeText(this, "Removed from your lists", Toast.LENGTH_SHORT).show(); s.next() }
        8 -> AlertDialog.Builder(this).setTitle("Delete from phone?").setMessage(s.title + "\n\nThis removes the file from your phone for good.").setPositiveButton("Delete") { _, _ ->
          try { val si = MediaOps.delete(this, listOf(Uri.parse(s.uri))); if (si != null) startIntentSenderForResult(si, 78, null, 0, 0, 0) else { Toast.makeText(this, "Deleted", Toast.LENGTH_SHORT).show(); s.next() } }
          catch (_: Exception) { Toast.makeText(this, "Could not delete this file", Toast.LENGTH_SHORT).show() } }.setNegativeButton("Cancel", null).show()
        else -> { s.stopAll(); finish() } } }.show() }
  private fun syncLyrics(s: MusicService) {
    if (s.uri != lrcFor) { lrcFor = s.uri; lrc = Lrc.parse(prefs.getString("lrc:" + s.uri, "") ?: "") }
    val i = Lrc.current(lrc, s.time); t(R.id.mLine).text = if (lrc.isEmpty()) "" else if (i >= 0) lrc[i].text else "♪" }
  private fun addToPl(s: MusicService) { val n = Playlists.names(this)
    AlertDialog.Builder(this).setTitle("Add to playlist").setItems((listOf("＋ New playlist") + n).toTypedArray()) { _, i ->
      if (i == 0) { val et = EditText(this); AlertDialog.Builder(this).setTitle("New playlist").setView(et).setPositiveButton("Create") { _, _ -> val nm = et.text.toString().trim()
        if (nm.isNotEmpty()) { Playlists.create(this, nm); Playlists.add(this, nm, s.uri, s.title, s.artist); Toast.makeText(this, "Added to $nm", Toast.LENGTH_SHORT).show() } }.show() }
      else { Playlists.add(this, n[i - 1], s.uri, s.title, s.artist); Toast.makeText(this, "Added to ${n[i - 1]}", Toast.LENGTH_SHORT).show() } }.show() }
  private fun lyrics() { val s = svc() ?: return; val k = "lrc:" + s.uri; val txt = prefs.getString(k, null)
    if (txt == null) { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE), 9); return }
    val tv = TextView(this).apply { text = Lrc.parse(txt).map { it.text }.takeIf { it.isNotEmpty() }?.joinToString("\n") ?: txt; textSize = 16f; setPadding(40, 20, 40, 20) }
    AlertDialog.Builder(this).setTitle("Lyrics").setView(ScrollView(this).apply { addView(tv) }).setNeutralButton("Replace") { _, _ -> prefs.edit().remove(k).apply(); lyrics() }.setPositiveButton("Close", null).show() }
  override fun onActivityResult(r: Int, c: Int, d: Intent?) { if (r == 78) { if (c == RESULT_OK) { Toast.makeText(this, "Deleted", Toast.LENGTH_SHORT).show(); svc()?.next() }; return }; val u = d?.data ?: return; val s = svc() ?: return
    if (r == 9) try { val raw = contentResolver.openInputStream(u)!!.bufferedReader().readText(); prefs.edit().putString("lrc:" + s.uri, raw).apply(); lyrics() } catch (_: Exception) { Toast.makeText(this, "Cannot read file", Toast.LENGTH_SHORT).show() } }
  override fun onDestroy() { super.onDestroy(); h.removeCallbacksAndMessages(null) }
}

private val EQ_HZ = listOf("31 Hz", "62 Hz", "125 Hz", "250 Hz", "500 Hz", "1 kHz", "2 kHz", "4 kHz", "8 kHz", "16 kHz")
private val EQ_PRE = linkedMapOf("Flat" to floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f), "Bass boost" to floatArrayOf(8f, 7f, 5f, 2f, 0f, 0f, 0f, 0f, 0f, 0f), "Treble boost" to floatArrayOf(0f, 0f, 0f, 0f, 0f, 1f, 3f, 5f, 7f, 8f),
  "Vocal" to floatArrayOf(-3f, -2f, 0f, 2f, 4f, 5f, 4f, 2f, 0f, -2f), "Rock" to floatArrayOf(5f, 4f, 2f, -1f, -2f, 0f, 2f, 4f, 5f, 5f), "Pop" to floatArrayOf(-1f, 2f, 4f, 5f, 3f, 0f, -1f, -1f, 1f, 2f),
  "Jazz" to floatArrayOf(3f, 2f, 0f, 2f, -2f, -2f, 0f, 1f, 3f, 4f), "Classical" to floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, -3f, -3f, -3f, -5f), "Dance" to floatArrayOf(6f, 5f, 3f, 0f, 0f, -2f, -3f, -3f, 0f, 0f), "Loud" to floatArrayOf(6f, 4f, 0f, 0f, -1f, 0f, -1f, 0f, 4f, 5f))
