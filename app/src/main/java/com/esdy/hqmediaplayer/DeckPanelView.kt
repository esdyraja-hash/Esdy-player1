package com.esdy.hqmediaplayer

import android.content.Context
import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View

/** A realistic tape-deck faceplate: brushed metal, mechanical counter, lamps, volume knob and piano keys that stay pressed like the real thing. */
class DeckPanelView(c: Context) : View(c) {
  var playing = false; var stopped = true; var counter = 0; var volume = 0.5f; var shuffleOn = false; var repeatMode = 0
  var onPlay: () -> Unit = {}; var onPause: () -> Unit = {}; var onStop: () -> Unit = {}; var onSkip: (Int) -> Unit = {}; var onWind: (Int) -> Unit = {}
  var onVolume: (Float) -> Unit = {}; var onShuffle: () -> Unit = {}; var onRepeat: () -> Unit = {}
  private val d = resources.displayMetrics.density
  private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val h = Handler(Looper.getMainLooper())
  private val keyRects = Array(5) { RectF() }; private val pillShuf = RectF(); private val pillRep = RectF()
  private var kcx = 0f; private var kcy = 0f
  private var down = -1; private var winding = 0; private var knobDrag = false; private var lastX = 0f; private var lastY = 0f
  private val windStart = Runnable { if (down == 0 || down == 2) { winding = if (down == 0) -1 else 1; onWind(winding); invalidate() } }
  private fun dp(x: Float) = x * d
  private fun latched(i: Int) = when (i) { 1 -> playing; 4 -> !playing && !stopped; 0 -> winding == -1; 2 -> winding == 1; else -> false }
  private fun keyAt(x: Float, y: Float): Int { for (i in 0 until 5) if (keyRects[i].contains(x, y)) return i; return -1 }

  private fun text(cv: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean = true, mono: Boolean = false) {
    p.shader = null; p.style = Paint.Style.FILL; p.color = color; p.textSize = dp(size); p.textAlign = Paint.Align.CENTER
    p.typeface = if (mono) Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) else if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    cv.drawText(s, x, y, p) }
  private fun tri(cv: Canvas, cx: Float, cy: Float, s: Float, dir: Int) { val path = Path()
    if (dir > 0) { path.moveTo(cx - s / 2, cy - s * .6f); path.lineTo(cx + s / 2, cy); path.lineTo(cx - s / 2, cy + s * .6f) } else { path.moveTo(cx + s / 2, cy - s * .6f); path.lineTo(cx - s / 2, cy); path.lineTo(cx + s / 2, cy + s * .6f) }
    path.close(); cv.drawPath(path, p) }
  private fun lamp(cv: Canvas, cx: Float, cy: Float, on: Boolean, lit: Int, dark: Int) { p.shader = null; p.style = Paint.Style.FILL
    if (on) { p.shader = RadialGradient(cx, cy, dp(13f), (lit and 0x00FFFFFF) or 0x66000000, Color.TRANSPARENT, Shader.TileMode.CLAMP); cv.drawCircle(cx, cy, dp(13f), p); p.shader = null }
    p.color = if (on) lit else dark; cv.drawCircle(cx, cy, dp(5f), p); p.style = Paint.Style.STROKE; p.strokeWidth = dp(1f); p.color = 0xFF16171A.toInt(); cv.drawCircle(cx, cy, dp(5f), p); p.style = Paint.Style.FILL }

  override fun onDraw(cv: Canvas) { val w = width.toFloat(); val hh = height.toFloat(); if (w <= 0f) return
    // ---- metal faceplate
    val plate = RectF(dp(1f), dp(1f), w - dp(1f), hh - dp(1f)); p.style = Paint.Style.FILL
    p.shader = LinearGradient(0f, 0f, 0f, hh, intArrayOf(0xFFA3A9B1.toInt(), 0xFF6F747B.toInt(), 0xFF4C5056.toInt(), 0xFF36393E.toInt()), floatArrayOf(0f, .35f, .75f, 1f), Shader.TileMode.CLAMP)
    cv.drawRoundRect(plate, dp(16f), dp(16f), p); p.shader = null
    p.color = 0x14FFFFFF; p.strokeWidth = 1f; var yy = dp(6f); while (yy < hh - dp(6f)) { cv.drawLine(dp(8f), yy, w - dp(8f), yy, p); yy += dp(3f) }
    p.style = Paint.Style.STROKE; p.strokeWidth = dp(2f); p.color = 0xFF16171A.toInt(); cv.drawRoundRect(plate, dp(16f), dp(16f), p)
    p.strokeWidth = dp(1f); p.color = 0x66FFFFFF; cv.drawRoundRect(RectF(plate.left + dp(2f), plate.top + dp(2f), plate.right - dp(2f), plate.bottom - dp(2f)), dp(14f), dp(14f), p)
    p.style = Paint.Style.FILL
    for ((sx, sy) in listOf(dp(14f) to dp(14f), (w - dp(14f)) to dp(14f), dp(14f) to (hh - dp(14f)), (w - dp(14f)) to (hh - dp(14f)))) {
      p.shader = RadialGradient(sx - dp(1.5f), sy - dp(1.5f), dp(6f), 0xFFE8EAED.toInt(), 0xFF777B82.toInt(), Shader.TileMode.CLAMP); cv.drawCircle(sx, sy, dp(5f), p); p.shader = null
      p.style = Paint.Style.STROKE; p.strokeWidth = dp(1.2f); p.color = 0xFF2A2C30.toInt(); cv.drawLine(sx - dp(3f), sy - dp(1.5f), sx + dp(3f), sy + dp(1.5f), p); p.style = Paint.Style.FILL }
    // ---- mechanical tape counter
    val cl = dp(26f); val ct = dp(22f); val win = RectF(cl, ct, cl + dp(104f), ct + dp(38f)); p.color = 0xFF0B0B0D.toInt(); cv.drawRoundRect(win, dp(5f), dp(5f), p)
    val digits = "%04d".format(counter % 10000)
    for (i in 0 until 4) { val cell = RectF(cl + dp(5f) + i * dp(24f), ct + dp(5f), cl + dp(5f) + i * dp(24f) + dp(22f), ct + dp(33f))
      p.shader = LinearGradient(0f, cell.top, 0f, cell.bottom, intArrayOf(0xFF2A2A2E.toInt(), 0xFF151518.toInt(), 0xFF2A2A2E.toInt()), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP); cv.drawRoundRect(cell, dp(2f), dp(2f), p); p.shader = null
      text(cv, digits[i].toString(), cell.centerX(), cell.centerY() + dp(8f), 23f, 0xFFF4F4F4.toInt(), mono = true) }
    text(cv, "TAPE COUNTER", win.centerX(), win.bottom + dp(13f), 8f, 0xFFE3E5E8.toInt())
    // ---- lamps
    val cx = w / 2 + dp(4f); val ly = dp(32f)
    lamp(cv, cx - dp(44f), ly, playing, 0xFF35E06F.toInt(), 0xFF1C3A25.toInt()); lamp(cv, cx, ly, !playing && !stopped, 0xFFFFB300.toInt(), 0xFF3F3010.toInt()); lamp(cv, cx + dp(44f), ly, false, 0xFFFF3B30.toInt(), 0xFF4A1414.toInt())
    text(cv, "PLAY", cx - dp(44f), ly + dp(19f), 7.5f, 0xFFE3E5E8.toInt()); text(cv, "PAUSE", cx, ly + dp(19f), 7.5f, 0xFFE3E5E8.toInt()); text(cv, "REC", cx + dp(44f), ly + dp(19f), 7.5f, 0xFFE3E5E8.toInt())
    // ---- shuffle and repeat push buttons
    pillShuf.set(cx - dp(66f), dp(62f), cx - dp(3f), dp(82f)); pillRep.set(cx + dp(3f), dp(62f), cx + dp(66f), dp(82f))
    for ((r, on, label) in listOf(Triple(pillShuf, shuffleOn, "SHUFFLE"), Triple(pillRep, repeatMode > 0, if (repeatMode == 1) "REPEAT 1" else if (repeatMode == 2) "REPEAT ALL" else "REPEAT"))) {
      p.style = Paint.Style.FILL; p.color = if (on) 0xFFE8604F.toInt() else 0xFF26282C.toInt(); cv.drawRoundRect(r, dp(5f), dp(5f), p)
      p.style = Paint.Style.STROKE; p.strokeWidth = dp(1f); p.color = 0xFF0E0F11.toInt(); cv.drawRoundRect(r, dp(5f), dp(5f), p); p.style = Paint.Style.FILL
      text(cv, label, r.centerX(), r.centerY() + dp(3f), 8f, if (on) 0xFFFFFFFF.toInt() else 0xFFC9CCD1.toInt()) }
    // ---- volume knob
    kcx = w - dp(62f); kcy = dp(46f); val kr = dp(26f)
    for (i in 0..10) { val a = Math.toRadians((-135.0 + 27.0 * i)); val sx = kcx + Math.sin(a).toFloat(); val sy = kcy - Math.cos(a).toFloat()
      p.style = Paint.Style.STROKE; p.strokeWidth = dp(1.4f); p.color = if (i / 10f <= volume + .01f) 0xFFFFE9A8.toInt() else 0xFFD4D7DB.toInt(); cv.drawLine(sx * 0 + kcx + (sx - kcx) * (kr + dp(5f)), kcy + (sy - kcy) * (kr + dp(5f)), kcx + (sx - kcx) * (kr + dp(10f)), kcy + (sy - kcy) * (kr + dp(10f)), p) }
    p.style = Paint.Style.FILL; p.shader = LinearGradient(0f, kcy - kr, 0f, kcy + kr, 0xFF1D1E21.toInt(), 0xFF5B5F66.toInt(), Shader.TileMode.CLAMP); cv.drawCircle(kcx, kcy, kr + dp(2f), p)
    p.shader = RadialGradient(kcx - dp(7f), kcy - dp(8f), kr, 0xFFE9EBEE.toInt(), 0xFF81858C.toInt(), Shader.TileMode.CLAMP); cv.drawCircle(kcx, kcy, kr - dp(2f), p); p.shader = null
    val ang = Math.toRadians(-135.0 + 270.0 * volume); p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = dp(3f); p.color = 0xFF2A2C30.toInt()
    cv.drawLine(kcx + Math.sin(ang).toFloat() * dp(8f), kcy - Math.cos(ang).toFloat() * dp(8f), kcx + Math.sin(ang).toFloat() * dp(21f), kcy - Math.cos(ang).toFloat() * dp(21f), p); p.strokeCap = Paint.Cap.BUTT; p.style = Paint.Style.FILL
    text(cv, "VOLUME", kcx, kcy + kr + dp(24f), 8f, 0xFFE3E5E8.toInt())
    // ---- piano keys
    val well = RectF(dp(10f), dp(100f), w - dp(10f), hh - dp(10f)); p.color = 0xFF131417.toInt(); cv.drawRoundRect(well, dp(9f), dp(9f), p)
    val gap = dp(5f); val kw = (w - dp(32f) - gap * 4) / 5f; val labels = listOf("REW", "PLAY", "F.FWD", "STOP/EJECT", "PAUSE")
    for (i in 0 until 5) { val x0 = dp(16f) + i * (kw + gap); val pressed = latched(i) || down == i; val top = dp(106f) + (if (pressed) dp(5f) else 0f); val kh = dp(60f)
      keyRects[i].set(x0, dp(106f), x0 + kw, dp(106f) + kh + dp(5f)); val face = RectF(x0, top, x0 + kw, top + kh)
      p.shader = null; p.color = 0xFF3C4046.toInt(); cv.drawRoundRect(RectF(x0, top + dp(2f), x0 + kw, top + kh + (if (pressed) dp(1.5f) else dp(5f))), dp(6f), dp(6f), p)
      p.shader = LinearGradient(0f, face.top, 0f, face.bottom, if (pressed) intArrayOf(0xFFB5BAC0.toInt(), 0xFF868B92.toInt()) else intArrayOf(0xFFEDEFF1.toInt(), 0xFFA6ABB2.toInt()), null, Shader.TileMode.CLAMP); cv.drawRoundRect(face, dp(6f), dp(6f), p); p.shader = null
      p.style = Paint.Style.STROKE; p.strokeWidth = dp(1f); p.color = 0xFF202226.toInt(); cv.drawRoundRect(face, dp(6f), dp(6f), p); p.style = Paint.Style.FILL
      p.color = 0xFF1E2024.toInt(); val sx = face.centerX(); val sy = face.centerY(); val s = dp(15f)
      when (i) { 0 -> { tri(cv, sx - s * .48f, sy, s, -1); tri(cv, sx + s * .48f, sy, s, -1) }
        1 -> { p.color = if (playing) 0xFF127A3A.toInt() else 0xFF1E2024.toInt(); tri(cv, sx, sy, s * 1.15f, 1) }
        2 -> { tri(cv, sx - s * .48f, sy, s, 1); tri(cv, sx + s * .48f, sy, s, 1) }
        3 -> cv.drawRect(sx - s * .5f, sy - s * .5f, sx + s * .5f, sy + s * .5f, p)
        else -> { cv.drawRect(sx - s * .5f, sy - s * .55f, sx - s * .12f, sy + s * .55f, p); cv.drawRect(sx + s * .12f, sy - s * .55f, sx + s * .5f, sy + s * .55f, p) } }
      text(cv, labels[i], x0 + kw / 2, hh - dp(15f), if (i == 3) 6.5f else 7.5f, 0xFFC9CCD1.toInt()) } }

  override fun onTouchEvent(e: MotionEvent): Boolean { when (e.actionMasked) {
      MotionEvent.ACTION_DOWN -> { parent?.requestDisallowInterceptTouchEvent(true); lastX = e.x; lastY = e.y
        val k = keyAt(e.x, e.y); if (k >= 0) { down = k; performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); if (k == 0 || k == 2) h.postDelayed(windStart, 350); invalidate(); return true }
        if (pillShuf.contains(e.x, e.y)) { onShuffle(); return true }
        if (pillRep.contains(e.x, e.y)) { onRepeat(); return true }
        val dx = e.x - kcx; val dy = e.y - kcy; if (dx * dx + dy * dy <= dp(42f) * dp(42f)) { knobDrag = true; return true }
        return false }
      MotionEvent.ACTION_MOVE -> { if (knobDrag) { val dv = ((e.x - lastX) - (e.y - lastY)) / dp(170f); lastX = e.x; lastY = e.y; volume = (volume + dv).coerceIn(0f, 1f); onVolume(volume); invalidate() } }
      MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { h.removeCallbacks(windStart); val k = down; down = -1; knobDrag = false
        if (winding != 0) { winding = 0; onWind(0) }
        else if (k >= 0 && e.actionMasked == MotionEvent.ACTION_UP && keyAt(e.x, e.y) == k) { when (k) { 0 -> onSkip(-1); 1 -> onPlay(); 2 -> onSkip(1); 3 -> onStop(); else -> onPause() } }
        invalidate() } }
    return true }
}
