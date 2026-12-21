package com.esdy.hqmediaplayer

/** Tidies song titles/artists for display: removes download-site tags such as " - oruTamilsong.com" or "- MassTamilan". Files are never renamed. */
object Clean {
  private const val TLD = "com|net|org|in|dev|co|info|me|fm|cc|tv|xyz|lk|pk|us|io|biz"
  private const val BRANDS = "masstamilan|starmusiq|isaimini|tamilwire|naasongs|songspk|pagalworld|djmaza|mp3mad|wapking|tamilmp3|kuttyweb|tamilfreemp3"
  private val tail = Regex("(?i)[\\s\\-–—|_:\\[(]*(?:www\\.)?(?:[a-z0-9-]+\\.(?:$TLD)|$BRANDS)\\b[\\])]*\\s*$")
  private val head = Regex("(?i)^\\s*(?:www\\.)?(?:[a-z0-9-]+\\.(?:$TLD)|$BRANDS)\\b\\s*[\\-–—|:_]\\s*")

  fun text(s: String?): String {
    val orig = (s ?: "").trim()
    var t = orig
    repeat(3) { t = tail.replace(t, "").trim(); t = head.replace(t, "").trim() }
    t = t.trimEnd('-', '–', '—', '|', '_', ':', ' ')
    return if (t.isBlank()) orig else t
  }
}
