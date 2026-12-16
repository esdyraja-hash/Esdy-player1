package com.esdy.hqmediaplayer

import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Searches and downloads subtitles from OpenSubtitles with the user's own free account and API key. */
object OpenSubs {
  class Hit(val name: String, val lang: String, val downloads: Int, val fileId: Long)
  private const val BASE = "https://api.opensubtitles.com/api/v1"
  private fun call(url: String, method: String, key: String, token: String?, body: String?): String {
    val c = URL(url).openConnection() as HttpURLConnection; c.requestMethod = method; c.connectTimeout = 15000; c.readTimeout = 30000
    c.setRequestProperty("Api-Key", key); c.setRequestProperty("User-Agent", "ESDYPlayer v1.0"); c.setRequestProperty("Accept", "application/json"); if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
    if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body.toByteArray()) } }
    val code = c.responseCode; val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: ""; c.disconnect()
    if (code !in 200..299) throw Exception(when (code) { 401 -> "The login or API key was not accepted (401)."; 403 -> "Not allowed (403). Check the API key."; 406 -> "The download limit for today is used up (406)."; 429 -> "Too many requests. Try again in a minute (429)."; else -> "The server answered $code: ${text.take(150)}" })
    return text }
  fun search(key: String, query: String, lang: String): List<Hit> {
    val r = JSONObject(call("$BASE/subtitles?query=" + URLEncoder.encode(query, "UTF-8") + "&languages=$lang", "GET", key, null, null)); val d = r.optJSONArray("data") ?: return emptyList(); val out = ArrayList<Hit>()
    for (i in 0 until d.length()) { val a = d.getJSONObject(i).optJSONObject("attributes") ?: continue; val fs = a.optJSONArray("files") ?: continue; if (fs.length() == 0) continue
      out.add(Hit(a.optString("release", "").ifEmpty { fs.getJSONObject(0).optString("file_name", "subtitle") }, a.optString("language", lang), a.optInt("download_count", 0), fs.getJSONObject(0).getLong("file_id"))) }
    return out.take(25) }
  fun download(key: String, user: String, pass: String, fileId: Long, out: File) {
    val login = JSONObject(call("$BASE/login", "POST", key, null, JSONObject().put("username", user).put("password", pass).toString())); val token = login.getString("token")
    val base = login.optString("base_url", "").let { if (it.isNotEmpty()) "https://$it/api/v1" else BASE }
    val r = JSONObject(call("$base/download", "POST", key, token, JSONObject().put("file_id", fileId).toString())); val link = r.getString("link")
    val c = URL(link).openConnection() as HttpURLConnection; c.connectTimeout = 15000; c.readTimeout = 30000; c.inputStream.use { i -> out.outputStream().use { i.copyTo(it) } } }
}
