package com.esdy.hqmediaplayer

import android.content.Context

/** Entry point used by the browser and the player: queues a file in the ESDY download engine. */
object Dl {
  fun enqueue(c: Context, raw: String, name: String? = null, ua: String? = null, cookie: String? = null, referer: String? = null): Long =
    DlManager.get(c).add(raw, name, ua, cookie, referer)
}
