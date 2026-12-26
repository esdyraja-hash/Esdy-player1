package com.esdy.hqmediaplayer

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.format.Formatter
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import java.io.ByteArrayInputStream
import java.io.File

/** One saved WireGuard config and the on/off switch for it (uses the official WireGuard tunnel library). */
object Wg {
  @Volatile private var backend: GoBackend? = null
  val tunnel: Tunnel = object : Tunnel {
    override fun getName(): String = "esdy"
    override fun onStateChange(newState: Tunnel.State) {}
  }

  fun backend(c: Context): GoBackend = backend ?: synchronized(this) { backend ?: GoBackend(c.applicationContext).also { backend = it } }
  private fun file(c: Context) = File(c.filesDir, "wg.conf")
  private fun prefs(c: Context) = c.getSharedPreferences("esdy_wireguard", Context.MODE_PRIVATE)
  fun hasConfig(c: Context): Boolean = configText(c).isNotBlank()
  fun configText(c: Context): String {
    val stored = Secrets.get(prefs(c), "config")
    if (stored.isNotBlank()) return stored
    val legacy = try { file(c).takeIf { it.exists() }?.readText().orEmpty() } catch (_: Exception) { "" }
    if (legacy.isBlank()) return ""
    if (Secrets.put(prefs(c), "config", legacy)) file(c).delete()
    return if (prefs(c).getString("config", "")?.startsWith("enc:") == true) Secrets.get(prefs(c), "config") else ""
  }
  fun removeConfig(c: Context) { file(c).delete(); prefs(c).edit().remove("config").apply() }
  fun endpoint(c: Context): String = Regex("(?im)^\\s*Endpoint\\s*=\\s*(\\S+)").find(configText(c))?.groupValues?.get(1) ?: ""

  /** Checks the text with the WireGuard parser and stores it privately. Returns an error message, or null when it was saved. */
  fun saveConfig(c: Context, text: String): String? {
    val t = text.trim()
    if (t.isEmpty()) return "Nothing to import"
    if (t.length > 20000) return "That is too large to be a WireGuard config"
    return try {
      Config.parse(ByteArrayInputStream(t.toByteArray()))
      if (!Secrets.put(prefs(c), "config", t + "\n")) "Could not encrypt the WireGuard configuration on this device"
      else { file(c).delete(); null }
    } catch (e: Exception) { e.message ?: "Not a valid WireGuard config" }
  }

  fun isUp(c: Context): Boolean { if (!hasConfig(c)) return false; return try { backend(c).getState(tunnel) == Tunnel.State.UP } catch (_: Throwable) { false } }

  fun traffic(c: Context): String = try {
    val s = backend(c).getStatistics(tunnel)
    "↓ " + Formatter.formatShortFileSize(c, s.totalRx()) + "    ↑ " + Formatter.formatShortFileSize(c, s.totalTx())
  } catch (_: Throwable) { "" }

  /** Brings the tunnel up on a background thread. [done] runs on the main thread with an error message, or null on success. */
  fun connect(c: Context, done: (String?) -> Unit) = switchTo(c, true, done)
  fun disconnect(c: Context, done: (String?) -> Unit) = switchTo(c, false, done)

  private fun switchTo(c: Context, up: Boolean, done: (String?) -> Unit) {
    val app = c.applicationContext
    Thread {
      var err: String? = null
      try {
        if (up) backend(app).setState(tunnel, Tunnel.State.UP, Config.parse(ByteArrayInputStream(configText(app).toByteArray())))
        else backend(app).setState(tunnel, Tunnel.State.DOWN, null)
      } catch (e: Throwable) { err = e.message ?: e.javaClass.simpleName }
      val msg = err
      Handler(Looper.getMainLooper()).post { done(msg) }
    }.start()
  }
}
