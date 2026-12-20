package com.esdy.hqmediaplayer

object M3u {
  class Ch(val name: String, val url: String, val group: String, val logo: String, val ua: String = "", val ref: String = "")
  fun isPlaylistUrl(u: String) = u.substringBefore('?').lowercase().endsWith(".m3u")
  fun fixUrl(u: String): String { var s = u.trim(); if (s.contains("github.com/") && s.contains("/blob/")) s = s.replace("github.com/", "raw.githubusercontent.com/").replace("/blob/", "/"); return s }
  private fun attr(l: String, k: String): String = Regex(k + "=\"([^\"]*)\"").find(l)?.groupValues?.get(1) ?: ""
  fun parse(text: String): List<Ch> {
    val out = ArrayList<Ch>(); var name = ""; var group = ""; var logo = ""; var ua = ""; var ref = ""
    for (raw in text.lineSequence()) { val l = raw.trim()
      if (l.startsWith("#EXTINF")) { name = l.substringAfterLast(",", "").trim(); group = attr(l, "group-title"); logo = attr(l, "tvg-logo"); if (name.isEmpty()) name = attr(l, "tvg-name") }
      else if (l.startsWith("#EXTVLCOPT:")) { val kv = l.removePrefix("#EXTVLCOPT:")
        if (kv.startsWith("http-user-agent=")) ua = kv.substringAfter("=") else if (kv.startsWith("http-referrer=") || kv.startsWith("http-referer=")) ref = kv.substringAfter("=") }
      else if (l.isNotEmpty() && !l.startsWith("#")) { if (l.startsWith("http") || l.startsWith("rtmp") || l.startsWith("rtsp")) { if (out.size < 20000) out.add(Ch(name.ifEmpty { l }, l, group.ifEmpty { "Other" }, logo, ua, ref)) }
        name = ""; group = ""; logo = ""; ua = ""; ref = "" } }
    return out
  }
}
