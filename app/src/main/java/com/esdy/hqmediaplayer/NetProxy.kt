package com.esdy.hqmediaplayer

import android.content.Context
import androidx.core.content.ContextCompat
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import java.net.Authenticator
import java.net.InetSocketAddress
import java.net.PasswordAuthentication
import java.net.Proxy

/**
 * Optional proxy for the Smart Browser and the download engine. You supply the server (a SOCKS5 or HTTP proxy from a VPN
 * provider, or your own). This is not a phone-wide VPN: the video player and other apps are not routed through it.
 */
object NetProxy {
  private fun p(c: Context) = c.getSharedPreferences("esdy_proxy", Context.MODE_PRIVATE)
  fun host(c: Context): String = p(c).getString("host", "") ?: ""
  fun port(c: Context): Int = p(c).getInt("port", 0)
  fun type(c: Context): String = p(c).getString("type", "SOCKS5") ?: "SOCKS5"
  fun user(c: Context): String = Secrets.get(p(c), "user")
  fun pass(c: Context): String = Secrets.get(p(c), "pass")
  fun enabled(c: Context): Boolean = p(c).getBoolean("on", false) && host(c).isNotBlank() && port(c) in 1..65535
  fun label(c: Context): String = if (enabled(c)) "On · ${type(c)} ${host(c)}:${port(c)}" else "Off"

  fun save(c: Context, type: String, host: String, port: Int, user: String, pass: String, on: Boolean): Boolean {
    val prefs = p(c)
    return try {
      val encryptedUser = Secrets.enc(user)
      val encryptedPass = Secrets.enc(pass)
      prefs.edit().putString("user", encryptedUser).putString("pass", encryptedPass)
        .putString("type", type).putString("host", host.trim()).putInt("port", port).putBoolean("on", on).commit()
    } catch (_: Exception) { false }
  }
  fun setEnabled(c: Context, on: Boolean) { p(c).edit().putBoolean("on", on).apply() }

  /** Proxy object for HttpURLConnection (used by the download engine), or null when the proxy is off. */
  fun javaProxy(c: Context): Proxy? {
    if (!enabled(c)) return null
    return Proxy(if (type(c) == "HTTP") Proxy.Type.HTTP else Proxy.Type.SOCKS, InetSocketAddress.createUnresolved(host(c), port(c)))
  }

  /** Lets HttpURLConnection answer the proxy's username/password request. */
  fun installAuth(c: Context) {
    val app = c.applicationContext
    Authenticator.setDefault(object : Authenticator() {
      override fun getPasswordAuthentication(): PasswordAuthentication? {
        if (requestorType == Authenticator.RequestorType.PROXY && enabled(app) && user(app).isNotBlank()) return PasswordAuthentication(user(app), pass(app).toCharArray())
        return null
      }
    })
  }

  /** Pushes the current setting into every WebView in the app. [done] runs on the main thread with false if WebView can't do it. */
  fun apply(c: Context, done: ((Boolean) -> Unit)? = null) {
    installAuth(c)
    if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) { done?.invoke(!enabled(c)); return }
    val exec = ContextCompat.getMainExecutor(c)
    if (enabled(c)) {
      val rule = (if (type(c) == "HTTP") "http://" else "socks5://") + host(c) + ":" + port(c)
      ProxyController.getInstance().setProxyOverride(ProxyConfig.Builder().addProxyRule(rule).build(), exec, Runnable { done?.invoke(true) })
    } else {
      ProxyController.getInstance().clearProxyOverride(exec, Runnable { done?.invoke(true) })
    }
  }
}
