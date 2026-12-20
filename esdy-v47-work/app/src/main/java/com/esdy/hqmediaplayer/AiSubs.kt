package com.esdy.hqmediaplayer

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer

/** Creates subtitles from a movie's sound by sending short audio parts to a Whisper-compatible speech service chosen by the user. */
object AiSubs {
  class Cfg(val url: String, val key: String, val model: String, val lang: String)

  fun cacheFile(ctx: Context, uri: String) = File(ctx.filesDir, "ai_" + Math.abs(uri.hashCode().toLong()) + ".srt")

  private fun clock(ms: Long): String { val m = Math.max(0L, ms); return "%02d:%02d:%02d,%03d".format(m / 3600000, m / 60000 % 60, m / 1000 % 60, m % 1000) }

  /** Copies the audio between two times into a small .m4a file without re-encoding. Returns false when nothing was in that range. */
  private fun cut(ctx: Context, src: Uri, track: Int, fromUs: Long, toUs: Long, out: File): Boolean {
    val ex = MediaExtractor(); ex.setDataSource(ctx, src, null); ex.selectTrack(track)
    if (out.exists()) out.delete()
    val mux = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); val ti = mux.addTrack(ex.getTrackFormat(track)); mux.start()
    ex.seekTo(fromUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
    val buf = ByteBuffer.allocate(1 shl 20); val info = MediaCodec.BufferInfo(); var any = false; var first = -1L
    while (true) { val n = ex.readSampleData(buf, 0); if (n < 0) break; val t = ex.sampleTime; if (t >= toUs) break
      if (t >= fromUs) { if (first < 0) first = t; info.set(0, n, t - first, MediaCodec.BUFFER_FLAG_KEY_FRAME); mux.writeSampleData(ti, buf, info); any = true }
      ex.advance() }
    try { if (any) mux.stop() } catch (_: Exception) {}
    try { mux.release() } catch (_: Exception) {}; ex.release(); return any
  }

  private fun post(cfg: Cfg, f: File): String {
    val boundary = "----esdy" + System.currentTimeMillis(); val c = URL(cfg.url).openConnection() as HttpURLConnection
    c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 20000; c.readTimeout = 300000; c.setChunkedStreamingMode(65536)
    c.setRequestProperty("Authorization", "Bearer " + cfg.key); c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
    c.outputStream.use { o ->
      fun field(n: String, v: String) { o.write(("--$boundary\r\nContent-Disposition: form-data; name=\"$n\"\r\n\r\n$v\r\n").toByteArray()) }
      field("model", cfg.model); field("response_format", "srt"); if (cfg.lang.isNotEmpty()) field("language", cfg.lang)
      o.write(("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"audio.m4a\"\r\nContent-Type: audio/mp4\r\n\r\n").toByteArray())
      f.inputStream().use { it.copyTo(o) }; o.write("\r\n--$boundary--\r\n".toByteArray()) }
    val code = c.responseCode; val body = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: ""
    c.disconnect()
    if (code !in 200..299) throw Exception(when (code) { 401 -> "The API key was not accepted (401). Check the key."; 429 -> "Too many requests or no credit left (429)."; 413 -> "The audio part was too large for this service (413)."; else -> "The service answered $code: ${body.take(160)}" })
    return body
  }

  fun run(ctx: Context, src: Uri, startMs: Long, durationMs: Long, cfg: Cfg, progress: (Int, Int, String) -> Unit, partial: (String) -> Unit, cancelled: () -> Boolean): String {
    val ex = MediaExtractor(); ex.setDataSource(ctx, src, null)
    var track = -1; var dur = durationMs; var bitrate = 192000
    for (i in 0 until ex.trackCount) { val f = ex.getTrackFormat(i); if ((f.getString(MediaFormat.KEY_MIME) ?: "") == "audio/mp4a-latm") { track = i
      if (f.containsKey(MediaFormat.KEY_BIT_RATE)) bitrate = Math.max(32000, f.getInteger(MediaFormat.KEY_BIT_RATE)); if (dur <= 0L && f.containsKey(MediaFormat.KEY_DURATION)) dur = f.getLong(MediaFormat.KEY_DURATION) / 1000; break } }
    ex.release()
    if (track < 0) throw Exception("This video has no AAC audio track. Dolby (AC3) only audio cannot be used.")
    if (dur <= 0L) throw Exception("Could not find the length of this video.")
    val partMs = Math.min(600000L, Math.max(120000L, 18_000_000L * 8 / bitrate * 1000)); val parts = (((dur - startMs) + partMs - 1) / partMs).toInt().coerceAtLeast(1)
    val all = StringBuilder(); var n = 1; val tmp = File(ctx.cacheDir, "ai_part.m4a")
    for (p in 0 until parts) { if (cancelled()) break
      val from = startMs + p * partMs; val to = Math.min(dur, from + partMs); progress(p + 1, parts, "sending audio")
      if (!cut(ctx, src, track, from * 1000, to * 1000, tmp)) continue
      progress(p + 1, parts, "listening")
      val srt = post(cfg, tmp)
      for (cue in Subs.parse(srt, "x.srt")) { all.append(n++).append('\n').append(clock(cue.s + from)).append(" --> ").append(clock(cue.e + from)).append('\n').append(cue.t).append("\n\n") }
      partial(all.toString()) }
    try { tmp.delete() } catch (_: Exception) {}
    if (all.isEmpty()) throw Exception(if (cancelled()) "Stopped before any subtitles were made." else "The service returned no text. The movie may have no clear speech.")
    return all.toString()
  }
}
