package com.esdy.hqmediaplayer

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import java.net.URLDecoder

/** Shared helper that queues a file with Android's DownloadManager. Used by the Downloads screen, Smart Browser and the video player. */
object Dl {
  /** Queues [raw] and returns the DownloadManager id. Throws if the link is not a valid HTTP/HTTPS URL. */
  fun enqueue(c: Context, raw: String, name: String? = null, ua: String? = null, cookie: String? = null, referer: String? = null): Long {
    val uri = Uri.parse(raw)
    if (uri.scheme !in listOf("http", "https") || uri.host.isNullOrBlank()) throw IllegalArgumentException("Not a valid HTTP/HTTPS link")
    var n = name?.takeIf { it.isNotBlank() } ?: (uri.lastPathSegment?.let { URLDecoder.decode(it, "UTF-8") }?.substringAfterLast('/') ?: "")
    n = n.substringBefore('?').replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_").take(120)
    if (n.isBlank() || !n.contains('.')) n = "esdy_download_${System.currentTimeMillis()}.bin"
    val req = DownloadManager.Request(uri).setTitle(n)
      .setDescription("ESDY HQ Media Player")
      .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
      .setAllowedOverMetered(true).setAllowedOverRoaming(false)
      .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "ESDY/$n")
    // Same headers a normal browser would send, so links that need the page's own session or referer keep working.
    ua?.takeIf { it.isNotBlank() }?.let { req.addRequestHeader("User-Agent", it) }
    cookie?.takeIf { it.isNotBlank() }?.let { req.addRequestHeader("Cookie", it) }
    referer?.takeIf { it.isNotBlank() }?.let { req.addRequestHeader("Referer", it) }
    val dm = c.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    val id = dm.enqueue(req)
    val p = c.getSharedPreferences("esdy_downloads", 0)
    p.edit().putStringSet("ids", (p.getStringSet("ids", emptySet()) ?: emptySet()).toMutableSet().apply { add(id.toString()) }).putString("url_$id", raw).apply()
    return id
  }
}
