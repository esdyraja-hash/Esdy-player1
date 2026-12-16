package com.esdy.hqmediaplayer

import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat

class SettingsActivity : AppCompatActivity() {
  private val prefs by lazy { getSharedPreferences("esdy", 0) }
  private lateinit var box: LinearLayout
  private fun dp(x: Int) = (x * resources.displayMetrics.density).toInt()
  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    val sv = ScrollView(this).apply { background = T.bgDrawable(this@SettingsActivity) }
    box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(30), 0, dp(24)) }; sv.addView(box); setContentView(sv); build()
  }
  private fun build() { box.removeAllViews()
    val head = TextView(this).apply { text = "←   Settings"; textSize = 22f; setTextColor(T.text(this@SettingsActivity)); setPadding(dp(18), dp(12), dp(18), dp(12)); setOnClickListener { finish() } }; box.addView(head)
    sec("Appearance")
    row("Theme", T.THEME_N[T.mode(this)]) { AlertDialog.Builder(this).setTitle("Theme").setSingleChoiceItems(T.THEME_N.toTypedArray(), T.mode(this)) { d, w -> prefs.edit().putInt("theme", w).apply(); d.dismiss(); recreate() }.show() }
    row("Accent colour", T.ACCENT_N[prefs.getInt("accent", 0).coerceIn(0, T.ACCENT_N.size - 1)]) { AlertDialog.Builder(this).setTitle("Accent colour").setSingleChoiceItems(T.ACCENT_N.toTypedArray(), prefs.getInt("accent", 0)) { d, w -> prefs.edit().putInt("accent", w).apply(); d.dismiss(); recreate() }.show() }
    sw("Big cards on home", "Show folders and videos as large cards", "cards")
    row("Background style", T.BG_N[prefs.getInt("bgstyle", 0).coerceIn(0, 2)]) { pickPref("Background style", T.BG_N, "bgstyle") }
    row("Video controls style", T.PSTYLE_N[prefs.getInt("pstyle", 0).coerceIn(0, 2)]) { pickPref("Video controls style", T.PSTYLE_N, "pstyle") }
    row("Music player background", T.MBG_N[prefs.getInt("mbg", 0).coerceIn(0, 5)]) { pickPref("Music player background", T.MBG_N, "mbg") }
    sec("General"); sw("Resume where you left off", "Continue a video from its last position", "resume"); sw("Keep screen on while playing", "Stops the screen from sleeping", "keep_on"); sw("Picture-in-picture when leaving a video", "A small window keeps playing when you press Home", "auto_pip"); sw("Keep music playing when app is closed", "Off: music stops when you swipe the app away", "music_bg", false)
    sec("Gestures"); sw("Swipe to seek", "Swipe left or right on the video", "g_seek"); sw("Brightness swipe", "Swipe up or down on the left side", "g_br"); sw("Volume swipe", "Swipe up or down on the right side", "g_vol")
    sw("Double-tap to skip", "Double-tap the left or right side", "g_dbl"); sw("Pinch to zoom", "Pinch with two fingers", "g_zoom"); sw("Press and hold for 2x speed", "Hold your finger on the video", "g_long")
    row("Skip step", "${prefs.getInt("seek_step", 10)} seconds") { AlertDialog.Builder(this).setTitle("Skip step").setItems(arrayOf("5 seconds", "10 seconds", "20 seconds", "30 seconds")) { _, w -> prefs.edit().putInt("seek_step", intArrayOf(5, 10, 20, 30)[w]).apply(); build() }.show() }
    sec("Online services")
    row("AI subtitles: API key", if ((prefs.getString("ai_key", "") ?: "").isEmpty()) "Not set. Tap to paste your key" else "Saved") { textPref("AI speech API key", "ai_key", true, "") }
    row("AI subtitles: service address", prefs.getString("ai_url", "https://api.openai.com/v1/audio/transcriptions") ?: "") { textPref("Service address", "ai_url", false, "https://api.openai.com/v1/audio/transcriptions") }
    row("AI subtitles: model", prefs.getString("ai_model", "whisper-1") ?: "") { textPref("Model name", "ai_model", false, "whisper-1") }
    row("Subtitle download: API key", if ((prefs.getString("os_key", "") ?: "").isEmpty()) "Not set (free at opensubtitles.com)" else "Saved") { textPref("OpenSubtitles API key", "os_key", true, "") }
    row("Subtitle download: username", prefs.getString("os_user", "")?.ifEmpty { "Not set" } ?: "Not set") { textPref("OpenSubtitles username", "os_user", false, "") }
    row("Subtitle download: password", if ((prefs.getString("os_pass", "") ?: "").isEmpty()) "Not set" else "Saved") { textPref("OpenSubtitles password", "os_pass", true, "") }
    sec("Privacy"); row("App lock PIN", if (prefs.getString("pin", null) == null) "Off" else "On") { pinDlg() }
    val hid = prefs.getStringSet("hidden", emptySet()) ?: emptySet<String>(); row("Hidden folders", "${hid.size} hidden") { hideDlg() }
    sec("Help"); row("Use as my only player", "Opens Android's default apps settings. Choose ESDY for videos and music.") { try { startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) } catch (e: Exception) {} }; row("Check online features", "Test internet, downloads and the torrent engine") { startActivity(android.content.Intent(this, DiagActivity::class.java)) }; row("Help and tips", "How to use the player") { AlertDialog.Builder(this).setTitle("Tips").setMessage(T.TIPS).setPositiveButton("Close", null).show() }
    sec("About"); row("ESDY HQ Media Player", "Version 3.0") {}
    row("Privacy", "What the app does with your data") { AlertDialog.Builder(this).setTitle("Privacy").setMessage(T.PRIVACY).setPositiveButton("Close", null).show() }
    row("Open-source licences", "Libraries used in this app") { AlertDialog.Builder(this).setTitle("Open-source licences").setMessage(T.LICENSES).setPositiveButton("Close", null).show() }
  }
  private fun cardBg() = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(T.card(this@SettingsActivity)) }
  private fun lp() = LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(12), dp(3), dp(12), dp(3)) }
  private fun textPref(title: String, key: String, secret: Boolean, def: String) { val et = EditText(this); et.setText(prefs.getString(key, def)); if (secret) et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    AlertDialog.Builder(this).setTitle(title).setView(et).setPositiveButton("Save") { _, _ -> prefs.edit().putString(key, et.text.toString().trim()).apply(); build() }.setNegativeButton("Cancel", null).show() }
  private fun pickPref(title: String, names: List<String>, key: String) { AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(names.toTypedArray(), prefs.getInt(key, 0)) { d, w -> prefs.edit().putInt(key, w).apply(); d.dismiss(); recreate() }.show() }
  private fun sec(t: String) { box.addView(TextView(this).apply { text = t; textSize = 13f; setTextColor(T.accent(this@SettingsActivity)); setPadding(dp(18), dp(20), dp(18), dp(4)) }) }
  private fun row(t: String, s: String, f: () -> Unit) {
    val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(12), dp(18), dp(12)); background = cardBg(); setOnClickListener { f() } }
    c.addView(TextView(this).apply { text = t; textSize = 16f; setTextColor(T.text(this@SettingsActivity)) }); c.addView(TextView(this).apply { text = s; textSize = 12f; setTextColor(T.sub(this@SettingsActivity)) }); box.addView(c, lp()) }
  private fun sw(t: String, s: String, key: String, def: Boolean = true) {
    val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(18), dp(10), dp(18), dp(10)); background = cardBg() }
    val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
    c.addView(TextView(this).apply { text = t; textSize = 16f; setTextColor(T.text(this@SettingsActivity)) }); c.addView(TextView(this).apply { text = s; textSize = 12f; setTextColor(T.sub(this@SettingsActivity)) })
    r.addView(c); r.addView(SwitchCompat(this).apply { isChecked = prefs.getBoolean(key, def); setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean(key, on).apply() } }); box.addView(r, lp()) }
  private fun ask(title: String, cb: (String) -> Unit) { val et = EditText(this).apply { inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD }
    AlertDialog.Builder(this).setTitle(title).setView(et).setPositiveButton("OK") { _, _ -> cb(et.text.toString()) }.setNegativeButton("Cancel", null).show() }
  private fun setPin() { ask("New PIN (4 to 8 digits)") { p -> if (p.length in 4..8) { prefs.edit().putString("pin", p).apply(); build() } else Toast.makeText(this, "PIN must be 4 to 8 digits", Toast.LENGTH_SHORT).show() } }
  private fun pinDlg() { val cur = prefs.getString("pin", null)
    if (cur == null) { setPin(); return }
    AlertDialog.Builder(this).setItems(arrayOf("Change PIN", "Remove PIN")) { _, w -> ask("Enter current PIN") { c ->
      if (c != cur) Toast.makeText(this, "Wrong PIN", Toast.LENGTH_SHORT).show() else if (w == 0) setPin() else { prefs.edit().remove("pin").apply(); build() } } }.show() }
  private fun hideDlg() { val names = intent.getStringArrayListExtra("folders") ?: arrayListOf(); val hid = (prefs.getStringSet("hidden", emptySet()) ?: emptySet<String>()).toMutableSet()
    if (names.isEmpty()) { Toast.makeText(this, "No folders found yet", Toast.LENGTH_SHORT).show(); return }
    AlertDialog.Builder(this).setTitle("Hide folders").setMultiChoiceItems(names.toTypedArray(), BooleanArray(names.size) { names[it] in hid }) { _, i, c -> if (c) hid.add(names[i]) else hid.remove(names[i]) }
      .setPositiveButton("Save") { _, _ -> prefs.edit().putStringSet("hidden", HashSet(hid)).apply(); build() }.setNegativeButton("Cancel", null).show() }
}
