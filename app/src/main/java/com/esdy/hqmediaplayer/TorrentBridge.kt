package com.esdy.hqmediaplayer

import android.content.Context
import org.json.JSONObject
import java.io.File

/** The torrent engine runs in its own process. The app talks to it with commands and reads its state from a file. */
object TorrentBridge {
  class F(val path: String, val size: Long)
  class It(val id: Int, val name: String, val prog: Int, val rate: Int, val peers: Int, val state: String, val done: Boolean, val files: List<F>)
  class St(val alive: Boolean, val ready: Boolean, val error: String, val saveDir: String, val items: List<It>)
  val EMPTY = St(false, false, "", "", emptyList())
  fun read(c: Context): St { val f = File(c.filesDir, "torrent_state.json"); if (!f.exists()) return EMPTY
    return try { val o = JSONObject(f.readText()); val arr = o.getJSONArray("items"); val items = ArrayList<It>()
      for (i in 0 until arr.length()) { val x = arr.getJSONObject(i); val fa = x.optJSONArray("files"); val fl = ArrayList<F>()
        if (fa != null) for (k in 0 until fa.length()) { val y = fa.getJSONObject(k); fl.add(F(y.getString("p"), y.getLong("s"))) }
        items.add(It(x.getInt("id"), x.getString("name"), x.getInt("prog"), x.getInt("rate"), x.getInt("peers"), x.getString("state"), x.getBoolean("done"), fl)) }
      St(System.currentTimeMillis() - o.getLong("ts") < 6000, o.getBoolean("ready"), o.optString("error", ""), o.optString("saveDir", ""), items) } catch (e: Exception) { EMPTY } }
  fun start(c: Context) = TorrentService.cmd(c, "ping")
  fun addMagnet(c: Context, m: String) = TorrentService.cmd(c, "magnet") { it.putExtra("m", m) }
  fun addFile(c: Context, f: File) = TorrentService.cmd(c, "file") { it.putExtra("path", f.absolutePath) }
  fun pause(c: Context, id: Int) = TorrentService.cmd(c, "pause") { it.putExtra("id", id) }
  fun resume(c: Context, id: Int) = TorrentService.cmd(c, "resume") { it.putExtra("id", id) }
  fun remove(c: Context, id: Int, files: Boolean) = TorrentService.cmd(c, "remove") { it.putExtra("id", id); it.putExtra("files", files) }
}
