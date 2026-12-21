package com.esdy.hqmediaplayer

import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.VpnService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/** ESDY VPN: import a WireGuard config once, then one tap connects the whole phone. */
class VpnActivity : AppCompatActivity() {
  private lateinit var big: TextView
  private lateinit var status: TextView
  private lateinit var info: TextView
  private var busy = false
  private val handler = Handler(Looper.getMainLooper())
  private val tick = object : Runnable { override fun run() { refresh(); handler.postDelayed(this, 1000) } }

  private val consent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
    if (r.resultCode == RESULT_OK) connectNow() else toast("Android needs your OK to start a VPN")
  }
  private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) {
      val text = try { contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: "" } catch (_: Exception) { "" }
      importText(text)
    }
  }

  private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
  private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val c = this
    val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(28), dp(16), dp(16)); setBackgroundColor(T.bg(c)) }
    root.addView(TextView(this).apply { text = "←   ESDY VPN"; textSize = 22f; setTextColor(T.text(c)); setPadding(dp(4), dp(10), dp(4), dp(10)); setOnClickListener { finish() } })
    big = TextView(this).apply {
      gravity = Gravity.CENTER; textSize = 18f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE)
      background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF8E93A3.toInt()) }
      setOnClickListener { toggle() }
    }
    root.addView(big, LinearLayout.LayoutParams(dp(190), dp(190)).apply { gravity = Gravity.CENTER_HORIZONTAL; setMargins(0, dp(20), 0, dp(16)) })
    status = TextView(this).apply { textSize = 15f; gravity = Gravity.CENTER; setTextColor(T.text(c)) }
    info = TextView(this).apply { textSize = 12f; gravity = Gravity.CENTER; setTextColor(T.sub(c)); setPadding(0, dp(6), 0, dp(16)) }
    root.addView(status); root.addView(info)
    fun row(label: String, f: () -> Unit): TextView = TextView(c).apply {
      text = label; textSize = 14f; setTextColor(T.text(c)); setPadding(dp(16), dp(14), dp(16), dp(14))
      background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(T.card(c)) }
      layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(8)) }
      setOnClickListener { f() }
    }
    root.addView(row("Import a .conf file") { picker.launch(arrayOf("*/*")) })
    root.addView(row("Paste config text") { pasteDialog() })
    root.addView(row("Remove saved config") { removeDialog() })
    root.addView(row("Where do I get a config?") { helpDialog() })
    root.addView(TextView(this).apply {
      textSize = 12f; setTextColor(T.sub(c)); setPadding(dp(4), dp(10), dp(4), 0)
      text = "ESDY does not provide VPN servers. You bring a WireGuard config (from your VPN provider or your own server), import it once, and from then on this button connects the whole phone with one tap.\n\n" +
        "The config contains a private key, so it is stored privately inside ESDY only. Android allows one VPN at a time: turning this on turns the Shield off."
    })
    setContentView(ScrollView(this).apply { setBackgroundColor(T.bg(c)); addView(root) })
  }

  override fun onResume() { super.onResume(); handler.post(tick) }
  override fun onPause() { handler.removeCallbacks(tick); super.onPause() }

  private fun toggle() {
    if (busy) return
    if (!Wg.hasConfig(this)) { toast("Import or paste a WireGuard config first"); helpDialog(); return }
    if (Wg.isUp(this)) {
      busy = true; refresh()
      Wg.disconnect(this) { err -> busy = false; if (err != null) toast("Couldn't disconnect: $err"); refresh() }
      return
    }
    if (Shield.running) toast("The Shield will switch off while the VPN is on")
    val i = VpnService.prepare(this)
    if (i != null) consent.launch(i) else connectNow()
  }

  private fun connectNow() {
    busy = true; refresh()
    Wg.connect(this) { err -> busy = false; if (err != null) toast("Couldn't connect: $err"); refresh() }
  }

  private fun importText(text: String) {
    val err = Wg.saveConfig(this, text)
    if (err == null) { toast("Config saved. Tap the big button to connect."); refresh() } else toast("Not imported: $err")
  }

  private fun pasteDialog() {
    val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
    val clip = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString() ?: ""
    val f = EditText(this).apply { hint = "[Interface]\nPrivateKey = …\nAddress = …\n\n[Peer]\n…"; minLines = 8; gravity = Gravity.TOP; if (clip.contains("[Interface]")) setText(clip) }
    AlertDialog.Builder(this).setTitle("Paste WireGuard config")
      .setView(FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(f) })
      .setPositiveButton("Save") { _, _ -> importText(f.text.toString()) }.setNegativeButton("Cancel", null).show()
  }

  private fun removeDialog() {
    if (!Wg.hasConfig(this)) { toast("No config saved"); return }
    AlertDialog.Builder(this).setTitle("Remove saved config?").setMessage("The VPN will disconnect and the private key is deleted from ESDY.")
      .setPositiveButton("Remove") { _, _ -> if (Wg.isUp(this)) Wg.disconnect(this) { refresh() }; Wg.removeConfig(this); refresh() }.setNegativeButton("Cancel", null).show()
  }

  private fun helpDialog() {
    AlertDialog.Builder(this).setTitle("Getting a WireGuard config")
      .setMessage("A WireGuard config is a small .conf file (or text) that starts with [Interface].\n\n" +
        "• Your own server: tools like PiVPN or wg-easy create one per device in a few minutes.\n\n" +
        "• A VPN provider that supports WireGuard: many let you download a .conf from your account page. Some free plans include it, so check your provider's current terms.\n\n" +
        "Then tap \"Import a .conf file\" (or paste the text). You only do this once.")
      .setPositiveButton("OK", null).show()
  }

  private fun refresh() {
    val has = Wg.hasConfig(this); val up = Wg.isUp(this)
    big.text = when { busy -> "Please wait…"; !has -> "ADD A\nCONFIG"; up -> "CONNECTED\nTap to disconnect"; else -> "CONNECT\nTap once" }
    (big.background as? GradientDrawable)?.setColor(if (up) T.accent(this) else 0xFF8E93A3.toInt())
    status.text = when { up -> "Your whole phone is going through the VPN"; has -> "VPN is off"; else -> "No config yet" }
    info.text = if (up) "Server ${Wg.endpoint(this)}\n${Wg.traffic(this)}" else if (has) "Server ${Wg.endpoint(this)}" else ""
  }
}
