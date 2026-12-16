package com.esdy.hqmediaplayer

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.OpenableColumns

/** Lets this app open audio files that other apps hand over ("Open with"), so it can be the only player on the phone. */
class OpenAudioActivity : Activity() {
  override fun onCreate(b: Bundle?) { super.onCreate(b); val u = intent.data
    if (u == null) { finish(); return }
    var name = u.lastPathSegment?.substringAfterLast('/') ?: "Song"
    if (u.scheme == "content") try { contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0)?.let { n -> name = n } } } catch (_: Exception) {}
    MusicService.start(this, listOf(u.toString()), listOf(name), listOf(""), 0); startActivity(Intent(this, MusicActivity::class.java)); finish() }
}
