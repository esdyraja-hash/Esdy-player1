package com.esdy.hqmediaplayer

import android.app.RecoverableSecurityException
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.MediaStore

/** Removing songs and videos: hide from the app's lists, or delete the file from the phone. */
object MediaOps {
  private fun prefs(c: Context) = c.getSharedPreferences("esdy", 0)
  fun hidden(c: Context): MutableSet<String> = HashSet(prefs(c).getStringSet("hidden_items", emptySet()) ?: emptySet<String>())
  fun hide(c: Context, uri: String) { val s = hidden(c); s.add(uri); prefs(c).edit().putStringSet("hidden_items", s).apply() }
  fun restoreAll(c: Context) { prefs(c).edit().putStringSet("hidden_items", HashSet<String>()).apply() }
  /** Returns a system confirmation to show (Android asks the person before deleting), or null when the files are already gone. */
  fun delete(c: Context, uris: List<Uri>): IntentSender? {
    if (Build.VERSION.SDK_INT >= 30) return MediaStore.createDeleteRequest(c.contentResolver, uris).intentSender
    for (u in uris) { try { c.contentResolver.delete(u, null, null) } catch (e: SecurityException) { if (Build.VERSION.SDK_INT >= 29 && e is RecoverableSecurityException) return e.userAction.actionIntent.intentSender } }
    return null }
}
