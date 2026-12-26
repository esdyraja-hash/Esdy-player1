package com.esdy.hqmediaplayer

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.os.*
import android.provider.MediaStore
import android.view.*
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import org.videolan.libvlc.*
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout
import kotlin.math.abs
import kotlin.random.Random

private val ENC_N = listOf("Auto", "UTF-8", "Windows-1252 (Western)", "Windows-1256 (Arabic)", "Windows-1251 (Cyrillic)", "ISO-8859-1", "GBK (Chinese)", "Big5", "Shift_JIS")
private val ENC_V = listOf("", "UTF-8", "CP1252", "CP1256", "CP1251", "ISO-8859-1", "GBK", "Big5", "Shift_JIS")
private val LANG_N = listOf("Auto", "English", "Tamil", "Hindi", "Telugu", "Malayalam", "Kannada", "Arabic", "French", "Spanish")
private val LANG_V = listOf("", "eng", "tam", "hin", "tel", "mal", "kan", "ara", "fra", "spa")
private val SIZE_N = listOf("Small", "Normal", "Large", "Extra large"); private val SIZE_V = listOf(24, 16, 12, 9)
private val COLOR_N = listOf("White", "Yellow", "Cyan", "Green"); private val COLOR_V = listOf(16777215, 16776960, 65535, 65280)
private val OUT_N = listOf("None", "Thin", "Normal", "Thick"); private val OUT_V = listOf(0, 2, 4, 6)
private val BG_N = listOf("None", "Semi-transparent", "Solid"); private val BG_V = listOf(0, 128, 255)
private val POS_N = listOf("Bottom", "Slightly higher", "Higher"); private val POS_V = listOf(0, 40, 90)
private val TL_N = listOf("English", "Tamil", "Hindi", "Telugu", "Kannada", "Urdu", "Bengali", "Marathi", "Gujarati", "Arabic", "French", "Spanish", "German", "Japanese", "Chinese")
private val TL_V = listOf("en", "ta", "hi", "te", "kn", "ur", "bn", "mr", "gu", "ar", "fr", "es", "de", "ja", "zh")
private const val AI_URL = "https://api.openai.com/v1/audio/transcriptions"
private val AI_LANG_N = listOf("Auto-detect", "Tamil", "Hindi", "English", "Telugu", "Malayalam", "Kannada", "Arabic", "French", "Spanish")
private val AI_LANG_V = listOf("", "ta", "hi", "en", "te", "ml", "kn", "ar", "fr", "es")
private val OS_LANG_N = listOf("English", "Tamil", "Hindi", "Telugu", "Malayalam", "Kannada", "Arabic", "French", "Spanish", "German")
private val OS_LANG_V = listOf("en", "ta", "hi", "te", "ml", "kn", "ar", "fr", "es", "de")
private val FX_N = listOf("Normal", "Cinema surround", "Voice boost", "Bass boost", "Music", "Night", "Karaoke (reduce voice)")
private val FX_EQ = arrayOf<IntArray?>(null, intArrayOf(5, 4, 2, 0, 0, 0, 1, 2, 3, 3), intArrayOf(-3, -2, 0, 2, 4, 5, 4, 2, 0, -1), intArrayOf(9, 8, 6, 3, 1, 0, 0, 0, 0, 0), intArrayOf(4, 3, 1, 0, -1, 0, 2, 3, 4, 4), intArrayOf(-3, -2, 0, 0, 0, 0, 0, 0, 0, 0), null)
private val FX_FILTER = listOf("", "stereo_widen", "normvol", "", "", "compressor:normvol", "karaoke")

private val ICONS = mapOf("night" to R.drawable.ic_moon, "cust" to R.drawable.ic_edit, "shuf" to R.drawable.ic_shuffle, "loop" to R.drawable.ic_repeat, "mute" to R.drawable.ic_mute, "sleep" to R.drawable.ic_timer, "afx" to R.drawable.ic_wave, "eq" to R.drawable.ic_tune, "shot" to R.drawable.ic_camera, "bg" to R.drawable.ic_headset, "rot" to R.drawable.ic_rotate, "mir" to R.drawable.ic_flip, "bright" to R.drawable.ic_brightness)

class PlayerActivity : AppCompatActivity() {
  companion object { var current: PlayerActivity? = null }
  private var picking = false; private var resumeAfterPick = false
  /** Called when a newer player window opens, so two movies can never play at once. */
  fun forceStop() { try { if (::mp.isInitialized) mp.stop() } catch (_: Throwable) {}; finish() }
  private fun checkPipGone() { if (!isDestroyed && !isInPictureInPictureMode && !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) { try { mp.stop() } catch (_: Throwable) {}; finish() } }
  private fun dp(x: Int) = (x * resources.displayMetrics.density).toInt()
  private class QA(val id: String, val icon: String, val label: String, val act: () -> Unit, val on: () -> Boolean = { false })
  private lateinit var lib: LibVLC; private lateinit var mp: MediaPlayer; private lateinit var am: AudioManager
  private lateinit var video: VLCVideoLayout; private lateinit var hud: TextView; private lateinit var seek: SeekBar
  private var downloadAction: TextView? = null; private val queuedDownloads = HashSet<String>()
  private lateinit var top: View; private lateinit var bottom: View; private lateinit var qa: LinearLayout; private lateinit var night: View
  private lateinit var panelHost: View; private lateinit var panel: LinearLayout; private lateinit var bPlay: ImageButton; private lateinit var bDec: Button; private lateinit var bUnlock: View
  private val h = Handler(Looper.getMainLooper()); private val prefs by lazy { getSharedPreferences("esdy", 0) }
  private var uris = listOf<String>(); private var names = listOf<String>(); private var idx = 0; private var pfd: ParcelFileDescriptor? = null
  private var hw = 0; private var locked = false; private var uiOn = true; private var loopMode = 0; private var shuffle = false; private var muted = false
  private var bg = false; private var mirror = false; private var nightOn = false; private var abA = -1L; private var abB = -1L; private var sleepOn = false; private var sleepEnd = false
  private var rotI = 0; private var aspI = 0; private var speed = 1f; private var boost = 100; private var zoom = 1f
  private var subA: List<Subs.Cue> = emptyList(); private var subB: List<Subs.Cue> = emptyList(); private var learn = false; private var tapTr = true; private var autoTr = false; private var subOff = 0L
  private var trFrom = 0; private var trTo = 1; private var translator: com.google.mlkit.nl.translate.Translator? = null; private var trReady = false; private val trCache = HashMap<String, String>(); private var curA = ""; private var prevSpu = -2
  private lateinit var subBox: LinearLayout; private lateinit var subL1: TextView; private lateinit var subL2: TextView
  private var voutSeen = false; private var attached = true; private var vfixAsked = false; private var opts = listOf<String>()
  private var eq: MediaPlayer.Equalizer? = null; private var eqOn = false; private var eqPreset = -1
  private val scales = arrayOf(MediaPlayer.ScaleType.SURFACE_BEST_FIT, MediaPlayer.ScaleType.SURFACE_FIT_SCREEN, MediaPlayer.ScaleType.SURFACE_FILL, MediaPlayer.ScaleType.SURFACE_16_9, MediaPlayer.ScaleType.SURFACE_4_3, MediaPlayer.ScaleType.SURFACE_ORIGINAL)
  private val scaleNames = listOf("Best fit", "Crop", "Stretch", "16:9", "4:3", "Original")
  private val orients = intArrayOf(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT, ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR)
  private val orientNames = listOf("Landscape", "Portrait", "Auto / sensor")
  private var mode = 0; private var sx = 0f; private var sy = 0f; private var startT = 0L; private var startBr = .5f; private var startVol = 0; private var lastTap = 0L; private var fast = false; private var seekTarget = -1L; private var lastSeek = 0L; private var lastPos = -1L; private var stuckSince = 0L; private var recovers = 0; private var recovering = false; private var brMode = 0; private var lightSensor: android.hardware.SensorEventListener? = null
  private val longP = Runnable { if (mode == 0 && !locked && gp("g_long")) { fast = true; mp.rate = 2f; hud("2x") } }
  private val hideHud = Runnable { hud.visibility = View.GONE }; private val hideUi = Runnable { if (mp.isPlaying && panelHost.visibility != View.VISIBLE) showUi(false) }
  private val sgd by lazy { ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
    override fun onScale(d: ScaleGestureDetector): Boolean { zoom = (zoom * d.scaleFactor).coerceIn(1f, 4f); video.scaleX = zoom * (if (mirror) -1 else 1); video.scaleY = zoom; hud("${(zoom * 100).toInt()}%"); return true } }) }

  override fun onCreate(b: Bundle?) {
    super.onCreate(b); current?.takeIf { it !== this }?.forceStop(); current = this
    if (getSharedPreferences("esdy", 0).getBoolean("keep_on", true)) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)   // screen stays awake while playing
    setContentView(R.layout.activity_player); requestedOrientation = orients[0]; immersive()
    am = getSystemService(AUDIO_SERVICE) as AudioManager
    MusicService.instance?.pause()
    video = findViewById(R.id.video); hud = findViewById(R.id.hud); seek = findViewById(R.id.seek); top = findViewById(R.id.top); bottom = findViewById(R.id.bottom)
    setupDownloadAction(); setupFxAction()
    qa = findViewById(R.id.qa); night = findViewById(R.id.night); panelHost = findViewById(R.id.panelHost); panel = findViewById(R.id.panel)
    bPlay = findViewById(R.id.bPlay); bDec = findViewById(R.id.bDec); bUnlock = findViewById(R.id.bUnlock)
    subBox = findViewById(R.id.subBox); subL1 = findViewById(R.id.subL1); subL2 = findViewById(R.id.subL2); subL1.movementMethod = LinkMovementMethod.getInstance(); subL1.highlightColor = 0
    uris = intent.getStringArrayListExtra("uris") ?: listOfNotNull(intent.data?.toString())
    opts = intent.getStringArrayListExtra("opts") ?: listOf()
    names = intent.getStringArrayListExtra("names") ?: uris.map { dname(it) }
    idx = intent.getIntExtra("index", 0); if (uris.isEmpty()) { finish(); return }
    lib = try { LibVLC(this, engineArgs()) } catch (e: Exception) { LibVLC(this, arrayListOf("--http-user-agent=ESDY-Player")) }; mp = MediaPlayer(lib); mp.attachViews(video, null, true, false)
    mp.setEventListener { e -> when (e.type) { MediaPlayer.Event.EndReached -> runOnUiThread { onEnd() }; MediaPlayer.Event.Vout -> if (e.voutCount > 0) voutSeen = true; MediaPlayer.Event.EncounteredError -> runOnUiThread { hud("Cannot play this stream. It may be offline or blocked.") } } }
    fun b(id: Int, f: () -> Unit) = findViewById<View>(id).setOnClickListener { f(); wake() }
    b(R.id.bBack) { finish() }; b(R.id.bPlay) { if (mp.isPlaying) mp.pause() else mp.play() }
    b(R.id.bPrev) { if (mp.time > 5000 || idx == 0) mp.time = 0 else load(idx - 1) }; b(R.id.bNext) { if (idx < uris.size - 1) load(idx + 1) }
    b(R.id.bLock) { locked = true; showUi(false); bUnlock.visibility = View.VISIBLE; refreshDownloadAction() }; b(R.id.bUnlock) { locked = false; bUnlock.visibility = View.GONE; showUi(true); refreshDownloadAction() }
    b(R.id.bAr) { aspI = (aspI + 1) % scales.size; mp.videoScale = scales[aspI]; hud(scaleNames[aspI]) }; b(R.id.bPip) { pip() }
    b(R.id.bCast) { castP() }; b(R.id.bAud) { audioP() }; b(R.id.bSub) { subP() }; b(R.id.bDec) { decoderDlg() }; b(R.id.bMore) { moreP() }
    seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
      override fun onProgressChanged(s: SeekBar, p: Int, u: Boolean) { if (u && mp.length > 0) { seekTarget = mp.length * p / 1000; hud(fmt(seekTarget)) } }
      override fun onStartTrackingTouch(s: SeekBar) {}
      override fun onStopTrackingTouch(s: SeekBar) { if (seekTarget >= 0) { seekNow(seekTarget); seekTarget = -1 } } })
    video.setOnTouchListener { _, e -> gesture(e); true }; applyPlayerStyle(); brMode = prefs.getInt("br_mode", 0); if (brMode != 0) applyBrightness(); renderQA(); load(idx); tick(); subTick()
  }
  // ---------- casting (Chromecast and other renderers found by the media engine)
  private val renderers = ArrayList<RendererItem>(); private val discoverers = ArrayList<RendererDiscoverer>()
  private fun castP() {
    if (discoverers.isEmpty()) { hud("Searching for cast devices…")
      val list = RendererDiscoverer.list(lib) ?: arrayOf()
      for (d in list) { val rd = RendererDiscoverer(lib, d.name)
        rd.setEventListener { e -> when (e.type) { RendererDiscoverer.Event.ItemAdded -> runOnUiThread { renderers.add(e.item) }; RendererDiscoverer.Event.ItemDeleted -> runOnUiThread { renderers.remove(e.item) } } }
        rd.start(); discoverers.add(rd) } }
    h.postDelayed({ showCastList() }, if (renderers.isEmpty()) 3000L else 0L) }
  private fun showCastList() { val names = listOf("📱  This phone") + renderers.map { "📺  " + it.displayName }
    AlertDialog.Builder(this).setTitle(if (renderers.isEmpty()) "No cast devices found (same Wi-Fi?)" else "Cast to").setItems(names.toTypedArray()) { _, i ->
      prefs.edit().putLong("pos:" + uris[idx], mp.time).apply(); mp.setRenderer(if (i == 0) null else renderers[i - 1]); load(idx); hud(if (i == 0) "Playing on this phone" else "Casting to " + renderers[i - 1].displayName) }.show() }
  // ---------- learning mode: dual subtitles + tap to translate
  private fun cs(): java.nio.charset.Charset { val v = ENC_V[prefs.getInt("sub_enc_i", 0)]
    return try { if (v.isEmpty()) Charsets.UTF_8 else java.nio.charset.Charset.forName(when (v) { "CP1252" -> "windows-1252"; "CP1256" -> "windows-1256"; "CP1251" -> "windows-1251"; else -> v }) } catch (e: Exception) { Charsets.UTF_8 } }
  private fun loadOwnSub(u: Uri, first: Boolean) { try { val raw = String(contentResolver.openInputStream(u)!!.readBytes(), cs()); val l = Subs.parse(raw, if (raw.contains("Dialogue:")) "x.ass" else "x.srt")
      if (l.isEmpty()) { hud("No subtitles found in this file"); return }
      if (first) subA = l else subB = l; if (!learn) { learn = true; prevSpu = mp.spuTrack }; mp.spuTrack = -1; curA = ""; hud("${l.size} lines loaded"); learnP() } catch (e: Exception) { hud("Cannot read this file") } }
  private fun subTick() {
    if (learn) { val t = mp.time - subOff; val a = Subs.at(subA, t); val b = Subs.at(subB, t)
      if ((a ?: "") != curA) { curA = a ?: ""; renderLine1(curA) }
      var second = b ?: ""; if (second.isEmpty() && autoTr && curA.isNotEmpty()) { second = trCache[curA] ?: ""; if (!trCache.containsKey(curA)) translateLine(curA) }
      subL2.text = second; subL2.visibility = if (second.isEmpty()) View.GONE else View.VISIBLE
      subBox.visibility = if (curA.isEmpty() && second.isEmpty()) View.GONE else View.VISIBLE
    } else subBox.visibility = View.GONE
    h.postDelayed({ subTick() }, 150) }
  private fun renderLine1(s: String) { if (s.isEmpty()) { subL1.text = ""; return }
    val sp = SpannableString(s)
    if (tapTr) Regex("\\S+").findAll(s).forEach { m -> sp.setSpan(object : ClickableSpan() { override fun onClick(w: View) { wordTap(m.value, s) }; override fun updateDrawState(ds: TextPaint) { ds.isUnderlineText = false } }, m.range.first, m.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
    subL1.text = sp }
  private fun setupTranslator(then: () -> Unit) { translator?.close(); trReady = false; trCache.clear()
    val t = com.google.mlkit.nl.translate.Translation.getClient(com.google.mlkit.nl.translate.TranslatorOptions.Builder().setSourceLanguage(TL_V[trFrom]).setTargetLanguage(TL_V[trTo]).build()); translator = t
    hud("Downloading language model…")
    t.downloadModelIfNeeded(com.google.mlkit.common.model.DownloadConditions.Builder().build()).addOnSuccessListener { trReady = true; hud("Translation ready"); then() }.addOnFailureListener { hud("Model download failed. Check your internet.") } }
  private fun translateLine(s: String) { val t = translator; if (!trReady || t == null) return; trCache[s] = ""
    t.translate(s).addOnSuccessListener { trCache[s] = it }.addOnFailureListener { trCache.remove(s) } }
  private fun wordTap(word: String, line: String) { val clean = word.trim { !it.isLetterOrDigit() }; if (clean.isEmpty()) return
    val was = mp.isPlaying; mp.pause(); val t = translator
    if (!trReady || t == null) { AlertDialog.Builder(this).setTitle(clean).setMessage("Turn on translation first: CC, Learning mode, then Auto-translate.").setPositiveButton("OK", null).setOnDismissListener { if (was) mp.play() }.show(); return }
    fun show(w: String, l: String) { AlertDialog.Builder(this).setTitle(clean).setMessage("$w\n\n$line\n→ $l").setPositiveButton("Close", null).setOnDismissListener { if (was) mp.play() }.show() }
    t.translate(clean).addOnSuccessListener { w -> t.translate(line).addOnSuccessListener { l -> show(w, l) }.addOnFailureListener { show(w, "") } }.addOnFailureListener { hud("Translation failed"); if (was) mp.play() } }
  private fun chooseLang(title: String, cur: Int, cb: (Int) -> Unit) { AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(TL_N.toTypedArray(), cur) { d, w -> d.dismiss(); cb(w) }.show() }
  // ---------- smooth seeking and automatic recovery when a big video gets stuck
  private fun seekNow(t: Long) { mp.time = t.coerceIn(0L, maxOf(0L, mp.length)); lastSeek = SystemClock.uptimeMillis(); stuckSince = 0 }
  private fun watchdog() { val now = SystemClock.uptimeMillis(); val t = mp.time
    if (mp.isPlaying && now - lastSeek > 3000 && mp.length > 0 && !uris[idx].startsWith("http")) { if (t == lastPos) { if (stuckSince == 0L) stuckSince = now else if (now - stuckSince > 5000 && !recovering) recover() } else { stuckSince = 0; lastPos = t } }
    else { stuckSince = 0; lastPos = t } }
  private fun recover() { recovering = true; recovers++; hud("Fixing playback…"); prefs.edit().putLong("pos:" + uris[idx], mp.time).apply()
    if (recovers == 2) { hw = 1; bDec.text = "HW+" } else if (recovers >= 3) { hw = 2; bDec.text = "SW" }
    load(idx); h.postDelayed({ recovering = false; stuckSince = 0; lastSeek = SystemClock.uptimeMillis() }, 8000) }
  // ---------- brightness: manual, the phone's auto brightness, or smart auto from the light sensor
  private fun setBrightness(v: Float) { window.attributes = window.attributes.also { it.screenBrightness = v } }
  private fun stopLight() { lightSensor?.let { (getSystemService(SENSOR_SERVICE) as android.hardware.SensorManager).unregisterListener(it) }; lightSensor = null }
  private fun applyBrightness() { stopLight()
    when (brMode) { 1 -> setBrightness(-1f)
      2 -> { val sm = getSystemService(SENSOR_SERVICE) as android.hardware.SensorManager; val ls = sm.getDefaultSensor(android.hardware.Sensor.TYPE_LIGHT)
        if (ls == null) { hud("This phone has no light sensor"); brMode = 1; setBrightness(-1f) }
        else { val l = object : android.hardware.SensorEventListener { override fun onSensorChanged(e: android.hardware.SensorEvent) { val lux = e.values[0]; setBrightness((0.06f + 0.94f * (Math.log(1.0 + lux) / Math.log(2001.0)).toFloat()).coerceIn(0.05f, 1f)) }
            override fun onAccuracyChanged(s: android.hardware.Sensor?, a: Int) {} }
          lightSensor = l; sm.registerListener(l, ls, android.hardware.SensorManager.SENSOR_DELAY_NORMAL) } } } }
  private fun brightP() { openPanel("Brightness") {
      radios(listOf("Manual (swipe the left side of the screen)", "Same as the phone's auto brightness", "Smart auto: follows the room light"), brMode) { m -> brMode = m; prefs.edit().putInt("br_mode", m).apply(); applyBrightness(); renderQA() }
      slider("Manual level", 5, 100, ((window.attributes.screenBrightness.let { if (it < 0) .5f else it }) * 100).toInt()) { v -> brMode = 0; stopLight(); setBrightness(v / 100f) } } }
  // ---------- online subtitle download (OpenSubtitles)
  private fun cleanTitle(n: String): String = n.substringBeforeLast('.').replace(Regex("[._\\-]+"), " ").replace(Regex("(?i)\\b(480p|720p|1080p|2160p|4k|hdrip|webrip|web dl|bluray|brrip|x264|x265|hevc|aac|esub|hq)\\b.*$"), "").trim()
  private fun onlineSubP() { val q = prefs.getString("os_q", null) ?: cleanTitle(names.getOrElse(idx) { "" })
    openPanel("Download subtitles") {
      item("Searches Podnapisi and SubDL. Nothing to sign in to.", 12f)
      item("Search for  ·  $q") { textDlg("Search for", "os_q", false, q) { onlineSubP() } }
      item("Language  ·  ${OS_LANG_N[prefs.getInt("os_lang_i", 0)]}") { AlertDialog.Builder(this@PlayerActivity).setTitle("Subtitle language").setSingleChoiceItems(OS_LANG_N.toTypedArray(), prefs.getInt("os_lang_i", 0)) { d, w -> prefs.edit().putInt("os_lang_i", w).apply(); d.dismiss(); onlineSubP() }.show() }
      item("Search now") { osSearch(q) } } }
  private fun osKey(): String = Secrets.get(prefs, "os_key").ifEmpty { getString(R.string.subdl_key) }
  private fun osSearch(q: String) { val key = osKey()
    val lang = OS_LANG_V[prefs.getInt("os_lang_i", 0)]; panelHost.visibility = View.GONE; hud("Searching…")
    Thread { try { val hits = SubDl.searchAll(key, q, lang)
        runOnUiThread { if (hits.isEmpty()) hud("No subtitles found. Try a shorter search.") else AlertDialog.Builder(this).setTitle("Choose a subtitle").setItems(hits.map { "${it.name}  ·  ${it.lang}  ·  ${it.source}" }.toTypedArray()) { _, i -> osGet(hits[i]) }.show() } }
      catch (e: Throwable) { runOnUiThread { AlertDialog.Builder(this).setTitle("Search failed").setMessage(e.message ?: e.toString()).setPositiveButton("OK", null).show() } } }.start() }
  private fun osGet(hit: SubDl.Hit) { hud("Downloading…")
    Thread { try { val f = SubDl.download(hit.url, filesDir, "sub_" + Math.abs(hit.url.hashCode())); runOnUiThread { learn = false; mp.addSlave(IMedia.Slave.Type.Subtitle, Uri.fromFile(f), true); hud("Subtitle added") } }
      catch (e: Throwable) { runOnUiThread { AlertDialog.Builder(this).setTitle("Download failed").setMessage(e.message ?: e.toString()).setPositiveButton("OK", null).show() } } }.start() }
  // ---------- AI subtitles (speech to text)
  private fun applyAiSubs(srt: String) { subA = Subs.parse(srt, "x.srt"); if (!learn) { learn = true; prevSpu = mp.spuTrack }; mp.spuTrack = -1; curA = "" }
  private fun textDlg(title: String, key: String, secret: Boolean, def: String, after: () -> Unit = { aiP() }) { val et = EditText(this); et.setText(if (secret) Secrets.get(prefs, key) else prefs.getString(key, def)); if (secret) et.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
    AlertDialog.Builder(this).setTitle(title).setView(et).setPositiveButton("Save") { _, _ -> if (secret) Secrets.put(prefs, key, et.text.toString().trim()) else prefs.edit().putString(key, et.text.toString().trim()).apply(); after() }.setNegativeButton("Cancel", null).show() }
  private fun aiP() { val saved = AiSubs.cacheFile(this, uris[idx])
    openPanel("AI subtitles") {
      item("Makes subtitles from the movie's sound using an online speech service that you choose. The sound of the movie is sent to that service, and it needs your own account key. Only AAC audio is supported.", 12f)
      item("API key  ·  ${if (Secrets.get(prefs, "ai_key").isEmpty()) "not set" else "saved"}") { textDlg("API key", "ai_key", true, "") }
      item("Service address  ·  ${prefs.getString("ai_url", AI_URL)}") { textDlg("Service address", "ai_url", false, AI_URL) }
      item("Model  ·  ${prefs.getString("ai_model", "whisper-1")}") { textDlg("Model name", "ai_model", false, "whisper-1") }
      item("Language  ·  ${AI_LANG_N[prefs.getInt("ai_lang_i", 0)]}") { AlertDialog.Builder(this@PlayerActivity).setTitle("Language of the speech").setSingleChoiceItems(AI_LANG_N.toTypedArray(), prefs.getInt("ai_lang_i", 0)) { d, w -> prefs.edit().putInt("ai_lang_i", w).apply(); d.dismiss(); aiP() }.show() }
      item("Create subtitles from here") { aiRun(mp.time) }
      item("Create subtitles for the whole movie") { aiRun(0L) }
      if (saved.exists()) item("Use the subtitles saved for this video") { applyAiSubs(saved.readText()); hud("Saved subtitles loaded"); panelHost.visibility = View.GONE } } }
  private fun aiRun(fromMs: Long) { val key = Secrets.get(prefs, "ai_key"); if (key.isEmpty()) { hud("Add your API key first"); return }
    val cfg = AiSubs.Cfg(prefs.getString("ai_url", AI_URL) ?: AI_URL, key, prefs.getString("ai_model", "whisper-1") ?: "whisper-1", AI_LANG_V[prefs.getInt("ai_lang_i", 0)])
    val cancel = java.util.concurrent.atomic.AtomicBoolean(false); val src = Uri.parse(uris[idx]); val dur = mp.length; val saved = AiSubs.cacheFile(this, uris[idx]); panelHost.visibility = View.GONE
    val d = AlertDialog.Builder(this).setTitle("Creating subtitles").setMessage("Starting…").setCancelable(false).setNegativeButton("Stop") { _, _ -> cancel.set(true) }.show()
    Thread { try { val srt = AiSubs.run(this, src, fromMs, dur, cfg, { i, n, m -> runOnUiThread { d.setMessage("Part $i of $n  ·  $m\nKeep this screen open. You can already watch with the subtitles made so far.") } }, { part -> runOnUiThread { applyAiSubs(part) } }, { cancel.get() })
        try { saved.writeText(srt) } catch (_: Exception) {}
        runOnUiThread { d.dismiss(); applyAiSubs(srt); hud("Subtitles ready") } }
      catch (e: Throwable) { runOnUiThread { d.dismiss(); AlertDialog.Builder(this).setTitle("Could not create subtitles").setMessage(e.message ?: e.toString()).setPositiveButton("OK", null).show() } } }.start() }
  private fun learnP() { openPanel("Learning mode") {
    check("Dual subtitles / learning mode", learn) { learn = it; if (it) { prevSpu = mp.spuTrack; if (subA.isNotEmpty() || subB.isNotEmpty()) mp.spuTrack = -1 } else if (prevSpu != -2) mp.spuTrack = prevSpu }
    item("📂  First subtitle file  ·  ${if (subA.isEmpty()) "none" else "${subA.size} lines"}") { pick(11) }
    item("📂  Second subtitle file  ·  ${if (subB.isEmpty()) "none" else "${subB.size} lines"}") { pick(12) }
    item("Translate from  ·  ${TL_N[trFrom]}") { chooseLang("Translate from", trFrom) { trFrom = it; if (autoTr || translator != null) setupTranslator { }; learnP() } }
    item("Translate to  ·  ${TL_N[trTo]}") { chooseLang("Translate to", trTo) { trTo = it; if (autoTr || translator != null) setupTranslator { }; learnP() } }
    check("Auto-translate each line (shown below)", autoTr) { autoTr = it; if (it && !trReady) setupTranslator { } }
    check("Tap a word to translate", tapTr) { tapTr = it; renderLine1(curA); if (it && !trReady && translator == null) setupTranslator { } }
    stepper("Subtitle delay", { "$subOff ms" }) { d -> subOff += d * 100L }
    item("Load a subtitle file first. Needs internet once per language pair to download a small model. Subtitles built into the video file cannot be tapped.", 12f) } }
  private fun dname(s: String): String { val u = Uri.parse(s)
    if (u.scheme == "content") try { contentResolver.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0)?.let { n -> return n } } } catch (_: Exception) {}
    return u.lastPathSegment?.substringAfterLast('/') ?: "Video" }
  private fun engineArgs(): ArrayList<String> = arrayListOf("--http-user-agent=ESDY-Player", "--freetype-rel-fontsize=" + SIZE_V[prefs.getInt("sub_size_i", 1)], "--freetype-color=" + COLOR_V[prefs.getInt("sub_color_i", 0)],
    "--freetype-outline-thickness=" + OUT_V[prefs.getInt("sub_out_i", 2)], "--freetype-background-opacity=" + BG_V[prefs.getInt("sub_bg_i", 0)], "--sub-margin=" + POS_V[prefs.getInt("sub_pos_i", 0)]).also { if (prefs.getBoolean("sub_bold", false)) it.add("--freetype-bold") }
  private fun restartPlayer() { prefs.edit().putLong("pos:" + uris[idx], mp.time).apply(); recreate() }
  private fun choice(title: String, names: List<String>, key: String, def: Int, restart: Boolean) { AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(names.toTypedArray(), prefs.getInt(key, def)) { d, w ->
    prefs.edit().putInt(key, w).apply(); d.dismiss(); if (restart) restartPlayer() else { prefs.edit().putLong("pos:" + uris[idx], mp.time).apply(); load(idx) }; subSetP() }.show() }
  private fun subSetP() { openPanel("Subtitle settings") {
    item("Character encoding  ·  ${ENC_N[prefs.getInt("sub_enc_i", 0)]}") { choice("Character encoding", ENC_N, "sub_enc_i", 0, false) }
    item("Preferred subtitle language  ·  ${LANG_N[prefs.getInt("sub_lang_i", 0)]}") { choice("Preferred subtitle language", LANG_N, "sub_lang_i", 0, false) }
    stepper("Default sync", { "${prefs.getInt("sub_sync", 0)} ms" }) { d -> val v = prefs.getInt("sub_sync", 0) + d * 100; prefs.edit().putInt("sub_sync", v).apply(); mp.spuDelay = v * 1000L }
    item("APPEARANCE", 12f)
    item("Text size  ·  ${SIZE_N[prefs.getInt("sub_size_i", 1)]}") { choice("Text size", SIZE_N, "sub_size_i", 1, true) }
    item("Text color  ·  ${COLOR_N[prefs.getInt("sub_color_i", 0)]}") { choice("Text color", COLOR_N, "sub_color_i", 0, true) }
    item("Border  ·  ${OUT_N[prefs.getInt("sub_out_i", 2)]}") { choice("Border", OUT_N, "sub_out_i", 2, true) }
    item("Background  ·  ${BG_N[prefs.getInt("sub_bg_i", 0)]}") { choice("Background", BG_N, "sub_bg_i", 0, true) }
    item("Position  ·  ${POS_N[prefs.getInt("sub_pos_i", 0)]}") { choice("Position", POS_N, "sub_pos_i", 0, true) }
    check("Bold", prefs.getBoolean("sub_bold", false)) { prefs.edit().putBoolean("sub_bold", it).apply(); restartPlayer() }
    item("Size, color, border, background and position restart the video at the same spot.", 12f) } }
  private fun immersive() { @Suppress("DEPRECATION") window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
    if (Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.also { it.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES } }
  private fun onSeek(f: (Int, Boolean) -> Unit) = object : SeekBar.OnSeekBarChangeListener { override fun onProgressChanged(s: SeekBar, p: Int, u: Boolean) = f(p, u); override fun onStartTrackingTouch(s: SeekBar) {}; override fun onStopTrackingTouch(s: SeekBar) {} }
  private fun fmt(ms: Long) = if (ms >= 3600000) "%d:%02d:%02d".format(ms / 3600000, ms / 60000 % 60, ms / 1000 % 60) else "%02d:%02d".format(ms / 60000, ms / 1000 % 60)
  private fun hud(t: String) { hud.text = t; hud.visibility = View.VISIBLE; h.removeCallbacks(hideHud); h.postDelayed(hideHud, 800) }
  private fun showUi(on: Boolean) { if (::subBox.isInitialized) { (subBox.layoutParams as FrameLayout.LayoutParams).bottomMargin = dp(if (on) 124 else 28); subBox.requestLayout() }; uiOn = on; val v = if (on) View.VISIBLE else View.GONE; top.visibility = v; bottom.visibility = v }
  private fun applyPlayerStyle() { when (prefs.getInt("pstyle", 0)) {
    1 -> for (v in listOf(top, bottom)) { v.background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(0x66101216); setStroke(dp(1), 0x55FFFFFF) }
      (v.layoutParams as FrameLayout.LayoutParams).setMargins(dp(10), dp(6), dp(10), dp(6)) }
    2 -> { top.setBackgroundColor(0xE6101216.toInt()); bottom.setBackgroundColor(0xE6101216.toInt()) } } }
  private fun gp(k: String) = prefs.getBoolean(k, true)
  private fun wake() { if (locked) return; showUi(true); h.removeCallbacks(hideUi); h.postDelayed(hideUi, 4000) }

  // ---------- small IDM-style action for supported direct remote media files
  private fun setupDownloadAction() {
    val root = findViewById<FrameLayout>(android.R.id.content).getChildAt(0) as? FrameLayout ?: return
    val action = TextView(this).apply {
      text = "⬇ Download"; textSize = 12f; setTextColor(0xFFFFFFFF.toInt())
      gravity = Gravity.CENTER; setPadding(dp(12), dp(8), dp(12), dp(8))
      background = android.graphics.drawable.GradientDrawable().apply {
        cornerRadius = dp(18).toFloat(); setColor(0xDD202A35.toInt()); setStroke(dp(1), 0x88FFFFFF.toInt())
      }
      elevation = dp(8).toFloat(); visibility = View.GONE
      setOnClickListener {
        val raw = uris.getOrNull(idx) ?: return@setOnClickListener
        if (!isDownloadableRemoteMedia(raw)) { Toast.makeText(this@PlayerActivity, "Only direct media file links can be downloaded", Toast.LENGTH_SHORT).show(); return@setOnClickListener }
        if (!queuedDownloads.add(raw)) { Toast.makeText(this@PlayerActivity, "Already in your download queue", Toast.LENGTH_SHORT).show(); return@setOnClickListener }
        // Download in the background: the video keeps playing and no other screen opens. Same user agent / referer the player uses.
        val o = opts.getOrNull(idx)?.split("\u0001")
        try { Dl.enqueue(this@PlayerActivity, raw, null, o?.getOrNull(0), null, o?.getOrNull(1)); Toast.makeText(this@PlayerActivity, "Download started · see Home ▸ Downloads", Toast.LENGTH_LONG).show() }
        catch (e: Exception) { queuedDownloads.remove(raw); Toast.makeText(this@PlayerActivity, "Couldn't start this download", Toast.LENGTH_SHORT).show() }
      }
    }
    root.addView(action, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply {
      topMargin = dp(96); marginEnd = dp(12)
    })
    downloadAction = action
  }

  private fun refreshDownloadAction() { downloadAction?.visibility = if (!locked && uris.isNotEmpty() && idx in uris.indices && isDownloadableRemoteMedia(uris[idx])) View.VISIBLE else View.GONE; refreshFxAction() }

  // ---------- surround audio (5.1 / 4D / 8D / 12D / 16D) for videos stored on this phone
  private var fxAction: TextView? = null
  private var fxToken = 0
  private fun setupFxAction() {
    val root = findViewById<FrameLayout>(android.R.id.content).getChildAt(0) as? FrameLayout ?: return
    val a = TextView(this).apply {
      text = "🎧 Surround"; textSize = 12f; setTextColor(0xFFFFFFFF.toInt()); gravity = Gravity.CENTER; setPadding(dp(12), dp(8), dp(12), dp(8))
      background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(0xDD202A35.toInt()); setStroke(dp(1), 0x88FFFFFF.toInt()) }
      elevation = dp(8).toFloat(); visibility = View.GONE
      setOnClickListener { fxVideoDialog() }
    }
    root.addView(a, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { topMargin = dp(140); marginEnd = dp(12) })
    fxAction = a
  }
  private fun fxLocal(): Uri? { val sx = uris.getOrNull(idx) ?: return null; val u = Uri.parse(sx); return if (u.scheme == "content" || u.scheme == "file") u else null }
  private fun refreshFxAction() { fxAction?.visibility = if (!locked && fxLocal() != null) View.VISIBLE else View.GONE }
  private fun fxVideoDialog() {
    val u = fxLocal() ?: return
    val names = arrayOf("Original audio", "5.1 Surround (virtual)", "4D", "8D", "12D", "16D")
    androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Surround audio · use headphones")
      .setItems(names) { _, i -> if (i == 0) fxVideoOriginal() else fxVideoApply(u, Fx.MODES[i]) }.setNegativeButton("Close", null).show()
  }
  private fun fxVideoApply(u: Uri, mode: String) {
    val out = Fx.cacheFileAac(this, u.toString(), mode)
    if (out.exists() && out.length() > 1000) { fxAttach(out, mode); return }
    val token = ++fxToken
    fxAction?.text = "🎧 $mode 0%"; hud("Converting the audio to $mode. The video keeps playing.")
    Thread {
      var err: String? = null
      try { Fx.convertAac(this, u, mode, out, { token != fxToken || isDestroyed }) { pct -> runOnUiThread { if (token == fxToken) fxAction?.text = "🎧 $mode $pct%" } } }
      catch (e: Throwable) { err = e.message ?: e.javaClass.simpleName; out.delete() }
      runOnUiThread {
        if (token == fxToken) { if (err == null) fxAttach(out, mode) else { fxAction?.text = "🎧 Surround"; if (err != "cancelled") hud("Couldn't convert: " + (err ?: "").take(80)) } }
      }
    }.start()
  }
  private fun fxAttach(f: java.io.File, mode: String) { mp.addSlave(IMedia.Slave.Type.Audio, Uri.fromFile(f), true); fxAction?.text = "🎧 $mode"; hud("$mode audio on") }
  private fun fxVideoOriginal() {
    fxToken++; fxAction?.text = "🎧 Surround"
    try { val t = mp.audioTracks?.firstOrNull { it.id >= 0 }; if (t != null) mp.setAudioTrack(t.id) } catch (_: Throwable) {}
    hud("Original audio")
  }

  private fun isDownloadableRemoteMedia(raw: String): Boolean {
    val u = try { Uri.parse(raw) } catch (_: Exception) { return false }
    if (u.scheme !in listOf("http", "https") || u.host.isNullOrBlank()) return false
    val path = (u.path ?: "").lowercase()
    if (path.endsWith(".m3u8") || path.endsWith(".mpd")) return false
    return listOf(".mp4", ".m4v", ".webm", ".mov", ".mkv", ".3gp", ".mp3", ".m4a", ".aac", ".ogg", ".flac", ".wav").any { path.endsWith(it) }
  }

  // ---------- loading / decoding
  private fun load(i: Int) {
    if (i != idx) recovers = 0; idx = i; voutSeen = false; prefs.edit().putString("last", uris[i]).apply(); Recent.add(this, uris[i], names.getOrElse(i) { "" }); val u = Uri.parse(uris[i]); findViewById<TextView>(R.id.title).text = names.getOrElse(i) { "" }
    fxToken++; fxAction?.text = "🎧 Surround"
    refreshDownloadAction()
    try { pfd?.close() } catch (_: Exception) {}; pfd = null
    val m = try { if (u.scheme == "content") { pfd = contentResolver.openFileDescriptor(u, "r"); Media(lib, pfd!!.fileDescriptor) } else Media(lib, u) } catch (e: Throwable) { Toast.makeText(this, "Cannot open this file. Try opening it from the folders inside the app.", Toast.LENGTH_LONG).show(); finish(); return }
    when (hw) { 0 -> m.setHWDecoderEnabled(true, false); 1 -> m.setHWDecoderEnabled(true, true); else -> m.setHWDecoderEnabled(false, false) }
    ENC_V[prefs.getInt("sub_enc_i", 0)].takeIf { it.isNotEmpty() }?.let { m.addOption(":subsdec-encoding=$it") }; LANG_V[prefs.getInt("sub_lang_i", 0)].takeIf { it.isNotEmpty() }?.let { m.addOption(":sub-language=$it") }; if (u.scheme == "http" || u.scheme == "https") m.addOption(":network-caching=1500") else { m.addOption(":input-fast-seek"); m.addOption(":file-caching=3000") }; prefs.getString("fx_filters", "")?.takeIf { it.isNotEmpty() }?.let { m.addOption(":audio-filter=$it") }; opts.getOrNull(i)?.split("\u0001")?.let { o -> if (o.size > 1) { if (o[0].isNotEmpty()) m.addOption(":http-user-agent=" + o[0]); if (o[1].isNotEmpty()) m.addOption(":http-referrer=" + o[1]) } }; mp.media = m; m.release(); mp.rate = speed; mp.volume = if (muted) 0 else boost; mp.play(); abA = -1; abB = -1; h.postDelayed({ mp.spuDelay = prefs.getInt("sub_sync", 0) * 1000L }, 1500)
    val p = prefs.getLong("pos:" + uris[i], 0); if (p > 5000 && prefs.getBoolean("resume", true)) h.postDelayed({ mp.time = p; hud("Resumed ${fmt(p)}") }, 900)
    applyEq(); h.postDelayed({ checkVideo(i) }, 4500)
  }
  private fun checkVideo(i: Int) { if (i != idx || voutSeen || vfixAsked || hw == 2 || !attached || !mp.isPlaying || (mp.videoTracks?.size ?: 0) == 0) return
    vfixAsked = true
    AlertDialog.Builder(this).setTitle("No picture?").setMessage("The sound is playing but no video appears. Try the software decoder?").setPositiveButton("Switch") { _, _ ->
      hw = 2; bDec.text = "SW"; prefs.edit().putLong("pos:" + uris[idx], mp.time).apply(); load(idx) }.setNegativeButton("Keep", null).show() }
  private fun decoderDlg() { AlertDialog.Builder(this).setTitle("Select decoder").setSingleChoiceItems(arrayOf("HW decoder", "HW+ decoder", "SW decoder"), hw) { d, w ->
    hw = w; bDec.text = arrayOf("HW", "HW+", "SW")[w]; val t = mp.time; prefs.edit().putLong("pos:" + uris[idx], t).apply(); load(idx); d.dismiss() }.show() }
  private fun onEnd() { if (mp.length <= 0L) { hud("Stream ended or lost"); return }; prefs.edit().remove("pos:" + uris[idx]).apply()
    when { sleepEnd -> finish(); loopMode == 1 -> load(idx); shuffle && uris.size > 1 -> load(Random.nextInt(uris.size)); idx < uris.size - 1 -> load(idx + 1); loopMode == 2 -> load(0); else -> finish() } }
  private fun tick() {
    if (mp.length > 0) { seek.progress = (mp.time * 1000 / mp.length).toInt(); findViewById<TextView>(R.id.tCur).text = fmt(mp.time); findViewById<TextView>(R.id.tDur).text = fmt(mp.length) }
    if (abA >= 0 && abB >= 0 && mp.time >= abB) mp.time = abA
    watchdog(); bPlay.setImageResource(if (mp.isPlaying) R.drawable.ic_pause else R.drawable.ic_play); h.postDelayed({ tick() }, 400)
  }

  // ---------- gestures
  private fun gesture(e: MotionEvent) {
    if (gp("g_zoom")) sgd.onTouchEvent(e); if (e.pointerCount > 1 || (gp("g_zoom") && sgd.isInProgress)) { mode = -1; h.removeCallbacks(longP); return }
    when (e.actionMasked) {
      MotionEvent.ACTION_DOWN -> { sx = e.x; sy = e.y; mode = 0; startT = mp.time; startVol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        startBr = window.attributes.screenBrightness.let { if (it < 0) .5f else it }; h.postDelayed(longP, 500) }
      MotionEvent.ACTION_MOVE -> if (!locked && mode >= 0) { val dx = e.x - sx; val dy = e.y - sy
        if (mode == 0 && (abs(dx) > 40 || abs(dy) > 40)) { mode = if (abs(dx) > abs(dy)) 1 else if (sx < video.width / 2) 2 else 3; h.removeCallbacks(longP); if ((mode == 1 && !gp("g_seek")) || (mode == 2 && !gp("g_br")) || (mode == 3 && !gp("g_vol"))) mode = -1 }
        when (mode) {
          1 -> { val p = (startT + dx * 60).toLong().coerceIn(0, maxOf(0, mp.length)); seekTarget = p; hud("${if (dx > 0) "+" else "−"}${abs(p - startT) / 1000}s   ${fmt(p)}") }
          2 -> { val br = (startBr - dy / video.height).coerceIn(.02f, 1f); brMode = 0; stopLight(); window.attributes = window.attributes.also { it.screenBrightness = br }; hud("☀ ${(br * 100).toInt()}%") }
          3 -> { val mx = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC); val v = (startVol - dy / video.height * mx).toInt().coerceIn(0, mx); am.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0); hud("🔊 ${v * 100 / mx}%") } } }
      MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { h.removeCallbacks(longP); if (seekTarget >= 0) { seekNow(seekTarget); seekTarget = -1 }; if (fast) { mp.rate = speed; fast = false; mode = -1 }
        if (mode == 0 && e.actionMasked == MotionEvent.ACTION_UP) {
          if (panelHost.visibility == View.VISIBLE) { panelHost.visibility = View.GONE; return }
          val n = SystemClock.uptimeMillis()
          if (!locked && gp("g_dbl") && n - lastTap < 300) { val st = prefs.getInt("seek_step", 10) * 1000L; when { e.x < video.width * .35 -> { mp.time -= st; hud("−${st / 1000}s") }; e.x > video.width * .65 -> { mp.time += st; hud("+${st / 1000}s") }; else -> if (mp.isPlaying) mp.pause() else mp.play() }; lastTap = 0 }
          else { lastTap = n; if (locked) bUnlock.visibility = View.VISIBLE else if (uiOn) showUi(false) else wake() } } }
    }
  }

  // ---------- quick actions
  private fun qaList() = listOf(
    QA("night", "🌙", "Night Mode", { nightOn = !nightOn; night.visibility = if (nightOn) View.VISIBLE else View.GONE }, { nightOn }),
    QA("cust", "✎", "Customise Items", { custP() }), QA("shuf", "⤮", "Shuffle", { shuffle = !shuffle }, { shuffle }),
    QA("loop", "🔁", "Loop", { loopMode = (loopMode + 1) % 3; hud(listOf("Loop off", "Loop one", "Loop all")[loopMode]) }, { loopMode > 0 }),
    QA("mute", "🔇", "Mute", { muted = !muted; mp.volume = if (muted) 0 else boost }, { muted }),
    QA("sleep", "⏱", "Sleep Timer", { sleepP() }, { sleepOn || sleepEnd }),
    QA("ab", "A↔B", "A - B Repeat", { if (abA < 0) { abA = mp.time; hud("A set") } else if (abB < 0) { abB = mp.time; hud("B set") } else { abA = -1; abB = -1; hud("A–B cleared") } }, { abA >= 0 }),
    QA("afx", "〰", "Audio Effect", { afxP() }, { boost > 100 || prefs.getInt("fx_i", 0) != 0 }), QA("eq", "🎚", "Equalizer", { eqP() }, { eqOn }),
    QA("spd", "1X", "Speed", { speedP() }, { speed != 1f }), QA("shot", "📷", "Screenshot", { shot() }),
    QA("bg", "🎧", "Background Play", { bg = !bg; hud("Background play " + if (bg) "on" else "off") }, { bg }),
    QA("rot", "⟲", "Screen Rotation", { rotI = (rotI + 1) % orients.size; requestedOrientation = orients[rotI]; hud(orientNames[rotI]) }),
    QA("bright", "☀", "Brightness", { brightP() }, { brMode != 0 }), QA("mir", "⇋", "Mirror Mode", { mirror = !mirror; video.scaleX = zoom * (if (mirror) -1 else 1) }, { mirror }))
  private fun renderQA() { qa.removeAllViews(); val on = prefs.getStringSet("qa", null) ?: qaList().map { it.id }.filter { it != "mir" }.toSet()
    qaList().filter { it.id in on }.forEach { q -> val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(14, 6, 14, 6); minimumWidth = 180 }
      val col = if (q.on()) T.accent(this@PlayerActivity) else -1
      val ic = ICONS[q.id]; if (ic != null) c.addView(ImageView(this).apply { setImageResource(ic); setColorFilter(col); layoutParams = LinearLayout.LayoutParams(dp(30), dp(30)) }) else c.addView(TextView(this).apply { text = if (q.id == "spd") "${speed}X" else q.icon; textSize = 22f; setTextColor(col); gravity = Gravity.CENTER })
      c.addView(TextView(this).apply { text = q.label; textSize = 10f; setTextColor(col); gravity = Gravity.CENTER })
      c.setOnClickListener { q.act(); renderQA(); wake() }; qa.addView(c) } }

  // ---------- side panel helpers
  private fun openPanel(title: String, fill: LinearLayout.() -> Unit) { panel.removeAllViews(); panel.item(title, 22f); panel.fill(); panelHost.visibility = View.VISIBLE; h.removeCallbacks(hideUi) }
  private fun LinearLayout.item(t: String, sp: Float = 16f, cb: (() -> Unit)? = null): TextView { val res = T.iconFor(t.substringBefore("  "))
    val x = TextView(this@PlayerActivity).apply { text = if (res != 0) t.substringAfter("  ") else t; textSize = sp; setTextColor(-1); setPadding(8, 24, 8, 24); cb?.let { c -> setOnClickListener { c() } }
      if (res != 0) { setCompoundDrawablesWithIntrinsicBounds(res, 0, 0, 0); compoundDrawablePadding = 24; compoundDrawables[0]?.mutate()?.setTint(T.accent(this@PlayerActivity)) } }; addView(x); return x }
  private fun LinearLayout.check(t: String, on: Boolean, cb: (Boolean) -> Unit) { addView(CheckBox(this@PlayerActivity).apply { text = t; isChecked = on; textSize = 16f; setTextColor(-1); setOnCheckedChangeListener { _, b -> cb(b) } }) }
  private fun LinearLayout.radios(opts: List<String>, sel: Int, cb: (Int) -> Unit) { val g = RadioGroup(this@PlayerActivity); opts.forEachIndexed { i, t -> g.addView(RadioButton(this@PlayerActivity).apply { id = View.generateViewId(); text = t; textSize = 16f; setTextColor(-1); isChecked = i == sel; setOnClickListener { cb(i) } }) }; addView(g) }
  private fun LinearLayout.stepper(label: String, text: () -> String, d: (Int) -> Unit) { val r = LinearLayout(this@PlayerActivity).apply { gravity = Gravity.CENTER_VERTICAL }
    val v = TextView(this@PlayerActivity).apply { this.text = text(); setTextColor(-1); textSize = 16f; setPadding(20, 0, 20, 0) }
    r.addView(TextView(this@PlayerActivity).apply { this.text = label; setTextColor(-1); textSize = 16f; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) })
    r.addView(Button(this@PlayerActivity).apply { this.text = "−"; setOnClickListener { d(-1); v.text = text() } }); r.addView(v); r.addView(Button(this@PlayerActivity).apply { this.text = "+"; setOnClickListener { d(1); v.text = text() } }); addView(r) }
  private fun LinearLayout.slider(label: String, min: Int, max: Int, cur: Int, cb: (Int) -> Unit) { addView(TextView(this@PlayerActivity).apply { text = label; setTextColor(0xFF9A9A9A.toInt()); textSize = 13f })
    addView(SeekBar(this@PlayerActivity).apply { this.max = max - min; progress = cur - min; setOnSeekBarChangeListener(onSeek { p, u -> if (u) cb(p + min) }) }) }
  private fun pick(code: Int) { picking = true; resumeAfterPick = mp.isPlaying; startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE), code) }
  override fun onActivityResult(r: Int, c: Int, d: Intent?) { val u = d?.data ?: return; try { contentResolver.takePersistableUriPermission(u, 1) } catch (_: Exception) {}
    if (r == 7) { mp.addSlave(IMedia.Slave.Type.Subtitle, u, true); hud("Subtitle loaded") } else if (r == 8) { mp.addSlave(IMedia.Slave.Type.Audio, u, true); hud("Audio loaded") } else if (r == 11 || r == 12) loadOwnSub(u, r == 11) }

  // ---------- panels
  private fun audioP() { val tr = mp.audioTracks?.toList() ?: emptyList()
    openPanel("Audio Track") { radios(tr.map { it.name }, tr.indexOfFirst { it.id == mp.audioTrack }) { mp.audioTrack = tr[it].id }
      item("Open…") { pick(8) }; stepper("Audio delay", { "${mp.audioDelay / 1000} ms" }) { mp.audioDelay += it * 50000L } } }
  private fun subP() { val tr = mp.spuTracks?.toList() ?: emptyList()
    openPanel("Subtitle") { item("📂  Open…") { pick(7) }; item("⚙  Subtitle settings") { subSetP() }; item("🎓  Learning mode: dual subtitles, tap to translate") { learnP() }; item("✨  AI subtitles from the movie's sound") { aiP() }; item("🌐  Download subtitles online") { onlineSubP() }; radios(tr.map { it.name }, tr.indexOfFirst { it.id == mp.spuTrack }) { learn = false; mp.spuTrack = tr[it].id; hud("Subtitle: ${tr[it].name}") }
      stepper("Subtitle delay", { "${mp.spuDelay / 1000} ms" }) { mp.spuDelay += it * 500000L } } }
  private fun applyEq() { try { mp.setEqualizer(if (eqOn) eq else null) } catch (_: Throwable) {} }
  private fun eqP() { if (eq == null) eq = MediaPlayer.Equalizer.create()
    openPanel("Equalizer") { check("Equalizer on", eqOn) { eqOn = it; applyEq(); renderQA() }
      val pn = (0 until MediaPlayer.Equalizer.getPresetCount()).map { MediaPlayer.Equalizer.getPresetName(it) }
      radios(pn, eqPreset) { eqPreset = it; eq = MediaPlayer.Equalizer.createFromPreset(it); eqOn = true; applyEq(); renderQA(); eqP() }
      slider("Preamp", -20, 20, eq!!.preAmp.toInt()) { eq!!.preAmp = it.toFloat(); applyEq() }
      for (b in 0 until MediaPlayer.Equalizer.getBandCount()) slider("${MediaPlayer.Equalizer.getBandFrequency(b).toInt()} Hz", -20, 20, eq!!.getAmp(b).toInt()) { eq!!.setAmp(b, it.toFloat()); applyEq() } } }
  private fun afxP() { openPanel("Sound effects") {
      radios(FX_N, prefs.getInt("fx_i", 0)) { i -> setFx(i) }
      slider("Volume boost ($boost%)", 100, 200, boost) { boost = it; if (!muted) mp.volume = it }
      item("Surround, voice and night modes restart the video at the same spot. Stronger than 100% may distort sound.", 12f) } }
  private fun setFx(i: Int) { prefs.edit().putInt("fx_i", i).putString("fx_filters", FX_FILTER[i]).apply()
    val b = FX_EQ[i]; if (b == null) { eqOn = false; applyEq() } else { if (eq == null) eq = MediaPlayer.Equalizer.create(); for (k in b.indices) if (k < MediaPlayer.Equalizer.getBandCount()) eq!!.setAmp(k, b[k].toFloat()); eqOn = true; applyEq() }
    renderQA(); prefs.edit().putLong("pos:" + uris[idx], mp.time).apply(); load(idx) }
  private fun speedP() { openPanel("Speed") { slider("Playback speed ($speed x)", 25, 400, (speed * 100).toInt()) { speed = it / 100f; mp.rate = speed; renderQA() }
    listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f, 3f).forEach { s -> item("${s}x") { speed = s; mp.rate = s; renderQA(); speedP() } } } }
  private fun sleepP() { AlertDialog.Builder(this).setTitle("Sleep Timer").setItems(arrayOf("Off", "15 minutes", "30 minutes", "60 minutes", "90 minutes", "End of video")) { _, w ->
    h.removeCallbacks(sleepRun); sleepOn = false; sleepEnd = w == 5; if (w in 1..4) { sleepOn = true; h.postDelayed(sleepRun, intArrayOf(0, 15, 30, 60, 90)[w] * 60000L) }; renderQA() }.show() }
  private val sleepRun = Runnable { mp.pause(); sleepOn = false; renderQA() }
  private fun custP() { val all = qaList(); val on = (prefs.getStringSet("qa", null) ?: all.map { it.id }.filter { it != "mir" }.toSet()).toMutableSet()
    openPanel("Shortcuts") { val g = GridLayout(this@PlayerActivity).apply { columnCount = 2 }
      all.forEach { q -> g.addView(CheckBox(this@PlayerActivity).apply { text = q.label; isChecked = q.id in on; textSize = 14f; setTextColor(-1)
        layoutParams = GridLayout.LayoutParams().apply { width = 0; columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f) }
        setOnCheckedChangeListener { _, c -> if (c) on += q.id else on -= q.id; prefs.edit().putStringSet("qa", HashSet(on)).apply(); renderQA() } }) }
      addView(g) } }
  private fun moreP() { openPanel("More") {
    item("☰▶  Playing Queue") { queueP() }; item("▣  Aspect Ratio: ${scaleNames[aspI]}") { aspI = (aspI + 1) % scales.size; mp.videoScale = scales[aspI]; moreP() }
    item("🔖  Bookmark") { bmP() }; item("☰  Information") { infoP() }; item("➦  Share") { share() }
    item("⟲  Screen rotation: ${orientNames[rotI]}") { rotI = (rotI + 1) % orients.size; requestedOrientation = orients[rotI]; moreP() }
    item("⏱  Go to time") { gotoP() }; item("☰  Chapters") { chaptersP() }
    item("▮▮  Next frame (video pauses)") { try { mp.pause(); mp.javaClass.getMethod("nextFrame").invoke(mp) } catch (_: Throwable) { hud("Frame step is not available here") } }
    item("✎  Customise shortcuts") { custP() } } }
  private fun gotoP() { val et = EditText(this); et.hint = "h:mm:ss or mm:ss"; et.inputType = android.text.InputType.TYPE_CLASS_DATETIME or android.text.InputType.TYPE_DATETIME_VARIATION_TIME
    AlertDialog.Builder(this).setTitle("Go to time").setView(et).setPositiveButton("Go") { _, _ -> val parts = et.text.toString().trim().split(":").mapNotNull { it.trim().toLongOrNull() }
      if (parts.isEmpty() || parts.size > 3) hud("Type the time like 1:23:45") else { var sec = 0L; for (x in parts) sec = sec * 60 + x; seekNow(sec * 1000); panelHost.visibility = View.GONE } }.setNegativeButton("Cancel", null).show() }
  private fun chaptersP() { val ch = try { mp.getChapters(-1) } catch (_: Throwable) { null }
    openPanel("Chapters") { if (ch == null || ch.isEmpty()) item("This video has no chapters.") else ch.forEachIndexed { i, c -> val nm = if (c.name.isNullOrEmpty()) "Chapter ${i + 1}" else c.name
        item("${i + 1}.  $nm   ·   ${fmt(c.timeOffset)}") { seekNow(c.timeOffset); panelHost.visibility = View.GONE } } } }
  private fun queueP() { openPanel("Playing Queue") { uris.indices.forEach { i -> item("${i + 1}. ${names.getOrElse(i) { "" }}") { load(i); panelHost.visibility = View.GONE }.also { if (i == idx) it.setTextColor(T.accent(this@PlayerActivity)) } } } }
  private fun bmP() { val k = "bm:" + uris[idx]; val l = (prefs.getString(k, "") ?: "").split(",").filter { it.isNotBlank() }.map { it.toLong() }.toMutableList()
    openPanel("Bookmark") { item("＋  Add at ${fmt(mp.time)}") { l += mp.time; prefs.edit().putString(k, l.joinToString(",")).apply(); bmP() }; l.forEach { t -> item("🔖  ${fmt(t)}") { mp.time = t; panelHost.visibility = View.GONE } } } }
  private fun infoP() { openPanel("Information") { item(names.getOrElse(idx) { "" }, 14f); val t = try { mp.currentVideoTrack } catch (_: Throwable) { null }
    if (t != null) item("${t.width} × ${t.height}"); item("Duration ${fmt(mp.length)}"); item("Decoder: " + listOf("HW", "HW+", "SW")[hw]); item("Speed ${speed}x") } }
  private fun share() { try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/*").putExtra(Intent.EXTRA_STREAM, Uri.parse(uris[idx])).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share")) } catch (_: Exception) { hud("Cannot share") } }
  private fun shot() { val u = Uri.parse(uris[idx]); val t = mp.time * 1000
    Thread { try { val r = MediaMetadataRetriever(); if (u.scheme == "http" || u.scheme == "https") r.setDataSource(u.toString(), HashMap()) else r.setDataSource(this, u)
      val bmp = r.getFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST); r.release()
      @Suppress("DEPRECATION") MediaStore.Images.Media.insertImage(contentResolver, bmp, "ESDY_${System.currentTimeMillis()}", null); runOnUiThread { hud("Screenshot saved") } } catch (_: Throwable) { runOnUiThread { hud("Screenshot failed") } } }.start() }
  private fun pip() { if (Build.VERSION.SDK_INT >= 26) try { enterPictureInPictureMode(PictureInPictureParams.Builder().build()) } catch (_: Exception) {} else hud("PiP needs Android 8+") }
  override fun onUserLeaveHint() { if (mp.isPlaying && prefs.getBoolean("auto_pip", true)) pip() }
  override fun onBackPressed() { if (panelHost.visibility == View.VISIBLE) panelHost.visibility = View.GONE else super.onBackPressed() }
  override fun onStop() { super.onStop(); stopLight(); prefs.edit().putLong("pos:" + uris[idx], mp.time).apply(); val inPip = Build.VERSION.SDK_INT >= 24 && isInPictureInPictureMode; if (!bg && !inPip) mp.pause(); if (!inPip && !picking && attached) { try { mp.detachViews() } catch (_: Throwable) {}; attached = false }
    if (inPip) { h.postDelayed({ checkPipGone() }, 900); h.postDelayed({ checkPipGone() }, 2500) } }
  override fun onStart() { super.onStart(); if (brMode == 2) applyBrightness(); if (picking) { picking = false; if (resumeAfterPick) { resumeAfterPick = false; try { mp.play() } catch (_: Throwable) {} } }; if (!attached && ::mp.isInitialized) { mp.attachViews(video, null, true, false); attached = true; voutSeen = false; h.postDelayed({ checkVideo(idx) }, 4500) } }
  override fun onDestroy() { super.onDestroy(); if (current === this) current = null; translator?.close(); discoverers.forEach { try { it.stop(); it.release() } catch (_: Throwable) {} }; h.removeCallbacksAndMessages(null); try { pfd?.close() } catch (_: Exception) {}; if (::mp.isInitialized) { try { mp.stop() } catch (_: Throwable) {}; if (attached) { try { mp.detachViews() } catch (_: Throwable) {} }; try { mp.release() } catch (_: Throwable) {} }; if (::lib.isInitialized) { try { lib.release() } catch (_: Throwable) {} } }
}
