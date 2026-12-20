package com.esdy.hqmediaplayer

import android.content.Context

object T {
  val ACCENTS = intArrayOf(0xFF2F6BEB.toInt(), 0xFF1FB5AD.toInt(), 0xFF2E9E57.toInt(), 0xFFF28C28.toInt(), 0xFFE0402B.toInt(), 0xFFE0449B.toInt(), 0xFF8E5CF0.toInt(), 0xFFE8B923.toInt(), 0xFF00B8D4.toInt(), 0xFF8BC34A.toInt(), 0xFFD32F2F.toInt(), 0xFF3F51B5.toInt())
  val ACCENT_N = listOf("Blue", "Teal", "Green", "Orange", "Red", "Pink", "Purple", "Yellow", "Cyan", "Lime", "Crimson", "Indigo")
  val THEME_N = listOf("Light", "Dark", "AMOLED black")
  private fun p(c: Context) = c.getSharedPreferences("esdy", 0)
  fun mode(c: Context) = p(c).getInt("theme", 0).coerceIn(0, 2)
  fun accent(c: Context) = ACCENTS[p(c).getInt("accent", 0).coerceIn(0, ACCENTS.size - 1)]
  private fun pick(c: Context, l: Long, d: Long, a: Long): Int = when (mode(c)) { 0 -> l; 1 -> d; else -> a }.toInt()
  fun bg(c: Context) = pick(c, 0xFFF4F7FC, 0xFF14161B, 0xFF000000)
  fun nav(c: Context) = pick(c, 0xFFFFFFFF, 0xFF1A1D23, 0xFF000000)
  fun card(c: Context) = pick(c, 0xFFFFFFFF, 0xFF1E2128, 0xFF121212)
  fun chip(c: Context) = pick(c, 0xFFE3EAF8, 0xFF262B35, 0xFF1C1C1C)
  fun text(c: Context) = pick(c, 0xFF1B1F3B, 0xFFF1F3F8, 0xFFF1F3F8)
  fun sub(c: Context) = pick(c, 0xFF7A8094, 0xFF9AA0B2, 0xFF8E93A3)
  val LICENSES = "This app uses open-source software and services:\n\n• LibVLC (audio and video engine), under the GNU LGPL v2.1 or later. Source code: https://code.videolan.org/videolan/vlc and https://code.videolan.org/videolan/vlc-android. The library is a separate file inside the app, so it can be replaced with another build of the same library.\n\n• jlibtorrent and libtorrent (torrent engine), under the MIT and BSD licences. https://github.com/frostwire/frostwire-jlibtorrent\n\n• Google ML Kit translation, under Google's ML Kit terms.\n\n• AndroidX libraries, under the Apache 2.0 licence.\n\n• Icon shapes based on Material icons, under the Apache 2.0 licence.\n\nServices you choose yourself, such as the speech service for AI subtitles or playlist links you add, are covered by their own terms."
  val PRIVACY = "ESDY HQ Media Player does not have accounts, ads or analytics, and it does not sell or share personal data.\n\n• Your videos and music are read on your phone only.\n• Settings, favourites, playlists and the optional PIN stay on your phone.\n• When you use online features, your phone connects to the address you enter: TV playlists, network streams, download links, torrent peers and trackers. Torrent peers can see your IP address, as with any torrent app.\n• Translation downloads a small language model from Google.\n• AI subtitles send the movie's audio to the speech service and key that you set up. Do not use it for audio you are not allowed to share.\n\nYou can delete everything by clearing the app's data in Android settings."
  val BG_N = listOf("Soft gradient", "Plain", "Vivid gradient"); val PSTYLE_N = listOf("Gradient bars", "Glass", "Solid dark"); val MBG_N = listOf("Accent gradient", "Album colours", "Sunset", "Ocean", "Dark", "AMOLED black")
  val TIPS = "• Swipe left or right on a video to seek. Swipe the left side for brightness and the right side for volume.\n\n• Double-tap the left or right side to skip. Double-tap the middle to pause.\n\n• Press and hold for 2x speed. Pinch to zoom.\n\n• No picture? Tap HW at the top and try SW.\n\n• CC, then Learning mode: load subtitles and tap words to translate.\n\n• Tap the cast icon to play on a TV.\n\n• Long-press a video or song to share it.\n\n• Music: tap the ⋮ menu to change the cassette skin or add to a playlist.\n\n• Settings: themes, gestures, PIN lock and hidden folders."
  fun mix(a: Int, b: Int, f: Float): Int { val r = (((a shr 16) and 0xFF) * f + ((b shr 16) and 0xFF) * (1 - f)).toInt(); val g = (((a shr 8) and 0xFF) * f + ((b shr 8) and 0xFF) * (1 - f)).toInt(); val bl = ((a and 0xFF) * f + (b and 0xFF) * (1 - f)).toInt(); return (0xFF shl 24) or (r shl 16) or (g shl 8) or bl }
  fun bgDrawable(c: Context): android.graphics.drawable.Drawable { val st = p(c).getInt("bgstyle", 0); val b = bg(c); val a = accent(c)
    return when (st) { 1 -> android.graphics.drawable.ColorDrawable(b)
      2 -> android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR, intArrayOf(mix(a, b, .5f), mix(a, b, .18f), b))
      else -> android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(mix(a, b, if (mode(c) == 0) .16f else .22f), b, b)) } }
  fun iconFor(e: String): Int = when (e) { "📁", "📂" -> R.drawable.ic_folder; "▶", "🎬" -> R.drawable.ic_play; "🎵" -> R.drawable.ic_music; "♥" -> R.drawable.ic_fav_on; "📋", "☰▶" -> R.drawable.ic_queue; "⇅" -> R.drawable.ic_sort
    "＋" -> R.drawable.ic_add; "🔍" -> R.drawable.ic_search; "🖧" -> R.drawable.ic_lan; "★" -> R.drawable.ic_star; "🗑" -> R.drawable.ic_delete; "⚙" -> R.drawable.ic_settings; "🎓" -> R.drawable.ic_cc; "🔖" -> R.drawable.ic_bookmark
    "☰" -> R.drawable.ic_info; "➦" -> R.drawable.ic_share; "⟲" -> R.drawable.ic_rotate; "✎" -> R.drawable.ic_edit; "▣" -> R.drawable.ic_aspect; "📱" -> R.drawable.ic_home; "✨" -> R.drawable.ic_wave; "🌐" -> R.drawable.ic_globe; "📺" -> R.drawable.ic_tv; else -> 0 }
  fun dark(c: Int, f: Float): Int { val r = (((c shr 16) and 0xFF) * f).toInt(); val g = (((c shr 8) and 0xFF) * f).toInt(); val b = ((c and 0xFF) * f).toInt(); return (0xFF shl 24) or (r shl 16) or (g shl 8) or b }
}
