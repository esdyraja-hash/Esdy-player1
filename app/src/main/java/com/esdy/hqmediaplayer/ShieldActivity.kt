package com.esdy.hqmediaplayer

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.provider.Settings
import android.os.Looper
import android.view.Gravity
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/** One-tap ESDY Shield: phone-wide ad / tracker blocking with encrypted DNS. */
class ShieldActivity : AppCompatActivity() {
  private lateinit var big: TextView
  private lateinit var status: TextView
  private lateinit var stats: TextView
  private lateinit var dohRow: TextView
  private lateinit var provRow: TextView
  private lateinit var browserRow: TextView
  private val handler = Handler(Looper.getMainLooper())
  private val tick = object : Runnable { override fun run() { refresh(); handler.postDelayed(this, 1000) } }
  private val consent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
    if (r.resultCode == RESULT_OK) begin() else toast("Android needs your OK to turn the Shield on")
  }
  private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
  private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
  private fun begin() { startService(Intent(this, ShieldService::class.java)) }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val c = this
    val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(28), dp(16), dp(16)); setBackgroundColor(T.bg(c)) }
    root.addView(TextView(this).apply { text = "←   ESDY Shield"; textSize = 22f; setTextColor(T.text(c)); setPadding(dp(4), dp(10), dp(4), dp(10)); setOnClickListener { finish() } })
    big = TextView(this).apply {
      gravity = Gravity.CENTER; textSize = 18f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE)
      background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF8E93A3.toInt()) }
      setOnClickListener { toggle() }
    }
    root.addView(big, LinearLayout.LayoutParams(dp(190), dp(190)).apply { gravity = Gravity.CENTER_HORIZONTAL; setMargins(0, dp(20), 0, dp(16)) })
    status = TextView(this).apply { textSize = 15f; gravity = Gravity.CENTER; setTextColor(T.text(c)) }
    stats = TextView(this).apply { textSize = 12f; gravity = Gravity.CENTER; setTextColor(T.sub(c)); setPadding(0, dp(6), 0, dp(16)) }
    root.addView(status); root.addView(stats)
    fun row(f: () -> Unit): TextView = TextView(c).apply {
      textSize = 14f; setTextColor(T.text(c)); setPadding(dp(16), dp(14), dp(16), dp(14))
      background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(T.card(c)) }
      layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(8)) }
      setOnClickListener { f() }
    }
    dohRow = row { Shield.setDoh(c, !Shield.doh(c)); refresh(); toast("Applies to new lookups right away") }
    provRow = row { chooseProvider() }
    browserRow = row { Shield.setBrowserBlock(c, !Shield.browserBlock(c)); refresh() }
    val listRow = row { toast("Updating filter lists…"); Shield.updateLists(c) { n -> toast(if (n > 0) "Filter updated: $n domains" else "Couldn't download the list. Check your connection."); refresh() } }
    listRow.text = "Update filter lists (adds ~80,000 ad, tracker and malware domains)"
    for (v in listOf(dohRow, provRow, browserRow, listRow)) root.addView(v)
    root.addView(TextView(this).apply {
      textSize = 12f; setTextColor(T.sub(c)); setPadding(dp(4), dp(10), dp(4), 0)
      text = "The Shield filters supported IPv4 UDP DNS lookups from apps on this phone. TCP DNS and IPv6 DNS are not handled yet. With Encrypted DNS enabled, failed DoH requests are not downgraded to plaintext DNS. " +
        "It does not hide your IP address or change your country: for that you need a VPN server (see Smart Browser ▸ Proxy / VPN, or your VPN provider's app).\n\n" +
        "Android asks for permission once. For always-on protection use Android Settings ▸ VPN ▸ ESDY Shield ▸ Always-on."
    })
    setContentView(ScrollView(this).apply { setBackgroundColor(T.bg(c)); addView(root) })
    Thread { Shield.ensureLoaded(applicationContext) }.start()
  }

  override fun onResume() { super.onResume(); handler.post(tick) }
  override fun onPause() { handler.removeCallbacks(tick); super.onPause() }

  private fun toggle() {
    if (Shield.running) { startService(Intent(this, ShieldService::class.java).setAction(ShieldService.ACTION_STOP)); big.text = "Turning off…"; return }
    val pd = Shield.strictPrivateDnsName(this)
    if (pd != null) {
      big.text = "OFF\nTap to turn on"
      AlertDialog.Builder(this).setTitle("Private DNS is blocking the Shield")
        .setMessage("Your phone's Private DNS is set to \"$pd\". With that setting Android cuts the internet as soon as a DNS-filter VPN starts.\n\n" +
          "Set Private DNS to Off or Automatic first (Settings ▸ Connection & sharing ▸ Private DNS), then tap the button again.")
        .setPositiveButton("Open settings") { _, _ -> try { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) } catch (_: Exception) { toast("Open Settings ▸ Connection & sharing ▸ Private DNS") } }
        .setNegativeButton("Cancel", null).show()
      return
    }
    val i = VpnService.prepare(this)
    if (i != null) consent.launch(i) else begin()
    big.text = "Starting…"
  }

  /** The hostname if Android's Private DNS is in "hostname" (strict) mode, otherwise null. */
  private fun strictPrivateDnsName(): String? {
    if (Build.VERSION.SDK_INT < 28) return null
    return try {
      val cm = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
      val net = cm.activeNetwork ?: return null
      cm.getLinkProperties(net)?.privateDnsServerName?.takeIf { it.isNotBlank() }
    } catch (_: Exception) { null }
  }

  private fun chooseProvider() {
    val names = Shield.PROVIDERS.map { it.first }.toTypedArray()
    val cur = Shield.PROVIDERS.indexOfFirst { it.second == Shield.upstream(this) }
    AlertDialog.Builder(this).setTitle("DNS provider").setSingleChoiceItems(names, cur) { d, w -> Shield.setUpstream(this, Shield.PROVIDERS[w].second); d.dismiss(); refresh() }.show()
  }

  private fun refresh() {
    val on = Shield.running
    big.text = if (on) "ON\nTap to turn off" else "OFF\nTap to turn on"
    (big.background as? GradientDrawable)?.setColor(if (on) T.accent(this) else 0xFF8E93A3.toInt())
    status.text = if (on) "Filtering supported DNS lookups on this phone" else "Shield is off"
    stats.text = "Blocked ${Shield.blocked.get()} of ${Shield.total.get()} lookups this session · ${Shield.size()} domains in the filter"
    dohRow.text = "Encrypted DNS (DoH; no plaintext fallback): " + (if (Shield.doh(this)) "On" else "Off")
    provRow.text = "DNS provider: " + (Shield.PROVIDERS.firstOrNull { it.second == Shield.upstream(this) }?.first ?: "Cloudflare (1.1.1.1)")
    browserRow.text = "Block ads inside the ESDY browser: " + (if (Shield.browserBlock(this)) "On" else "Off")
  }
}
