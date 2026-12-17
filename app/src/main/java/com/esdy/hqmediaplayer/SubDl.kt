package com.esdy.hqmediaplayer

import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.zip.ZipInputStream

/** Searches and downloads subtitles from Podnapisi (no key at all) and SubDL (only a key, no name or password). */
object SubDl {
  class Hit(val name: String, val lang: String, val url: String, val source: String = "")
  /** Asks every available service and joins the answers. Fails only if all of them fail. */
  fun searchAll(key: String, query: String, lang: String): List<Hit> { val all = ArrayList<Hit>(); val errors = ArrayList<String>()
    try { all.addAll(podnapisi(query, lang)) } catch (e: Throwable) { val msg = e.message ?: e.javaClass.simpleName; errors.add("Podnapisi: " + (if (msg.contains("resolve host")) "this network cannot reach the site. Turn on Private DNS (dns.google) in Android settings, or add a SubDL key." else msg)) }
    if (key.isNotEmpty()) { try { all.addAll(search(key, query, lang)) } catch (e: Throwable) { errors.add("SubDL: " + (e.message ?: e.javaClass.simpleName)) } }
    if (all.isEmpty() && errors.isNotEmpty()) throw Exception(errors.joinToString("\n"))
    return all }
  private fun podnapisi(query: String, lang: String): List<Hit> {
    val u = "https://www.podnapisi.net/subtitles/search/advanced?keywords=" + URLEncoder.encode(query, "UTF-8") + "&language=" + lang.lowercase()
    val c = URL(u).openConnection() as HttpURLConnection; c.connectTimeout = 15000; c.readTimeout = 30000; c.setRequestProperty("Accept", "application/json"); c.setRequestProperty("X-Requested-With", "XMLHttpRequest"); c.setRequestProperty("User-Agent", "ESDYPlayer/1.0")
    val code = c.responseCode; val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: ""; c.disconnect()
    if (code !in 200..299) throw Exception("the server answered $code")
    val d = JSONObject(text).optJSONArray("data") ?: return emptyList(); val out = ArrayList<Hit>()
    for (i in 0 until d.length()) { val o = d.getJSONObject(i); val id = o.optString("id", ""); if (id.isEmpty()) continue
      val title = o.optJSONObject("movie")?.optString("title", "") ?: o.optString("title", ""); val rel = (o.optJSONArray("custom_releases") ?: o.optJSONArray("releases"))?.optString(0, "") ?: ""
      out.add(Hit((title + (if (rel.isNotEmpty()) "  " + rel else "")).trim().ifEmpty { id }, o.optString("language", lang), "https://www.podnapisi.net/subtitles/$id/download?container=zip", "Podnapisi")) }
    return out.take(30) }
  fun search(key: String, query: String, lang: String): List<Hit> {
    val u = "https://api.subdl.com/api/v1/subtitles?api_key=" + URLEncoder.encode(key, "UTF-8") + "&film_name=" + URLEncoder.encode(query, "UTF-8") + "&languages=" + lang.uppercase()
    val c = URL(u).openConnection() as HttpURLConnection; c.connectTimeout = 15000; c.readTimeout = 30000; c.setRequestProperty("Accept", "application/json"); c.setRequestProperty("User-Agent", "ESDYPlayer v1.0")
    val code = c.responseCode; val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: ""; c.disconnect()
    if (code == 401 || code == 403) throw Exception("The subtitle key was not accepted ($code).")
    if (code == 429) throw Exception("Too many searches. Try again later.")
    if (code !in 200..299) throw Exception("The server answered $code.")
    val r = JSONObject(text); if (!r.optBoolean("status", true)) throw Exception(r.optString("error", "The search was refused."))
    val a = r.optJSONArray("subtitles") ?: return emptyList(); val out = ArrayList<Hit>()
    for (i in 0 until a.length()) { val s = a.getJSONObject(i); val url = s.optString("url", ""); if (url.isEmpty()) continue
      out.add(Hit(s.optString("release_name", "").ifEmpty { s.optString("name", "subtitle") }, s.optString("lang", lang), url, "SubDL")) }
    return out.take(30) }
  /** Downloads the zip and saves the subtitle file inside it. Returns the saved file. */
  fun download(path: String, dir: File, base: String): File {
    val full = if (path.startsWith("http")) path else "https://dl.subdl.com$path"
    val c = URL(full).openConnection() as HttpURLConnection; c.connectTimeout = 15000; c.readTimeout = 30000
    var result: File? = null
    c.inputStream.use { ins -> ZipInputStream(ins).use { z -> var e = z.nextEntry
      while (e != null && result == null) { val n = e.name.lowercase(); val ext = listOf(".srt", ".ass", ".vtt").firstOrNull { n.endsWith(it) }
        if (!e.isDirectory && ext != null) { val f = File(dir, base + ext); f.outputStream().use { z.copyTo(it) }; result = f } else e = z.nextEntry } } }
    return result ?: throw Exception("No subtitle file was found inside the download.") }
}
