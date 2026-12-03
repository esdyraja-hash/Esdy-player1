package com.esdy.hqmediaplayer

import android.app.Application
import java.io.File

class EsdyApp : Application() {
  override fun onCreate() { super.onCreate()
    val old = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { t, e -> try { File(filesDir, "crash.txt").writeText(e.stackTraceToString()) } catch (_: Throwable) {}; old?.uncaughtException(t, e) } }
}
