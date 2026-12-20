package com.esdy.hqmediaplayer

import android.content.Context
import android.graphics.*
import android.view.View

class DeckView(c: Context) : View(c) {
  companion object { val DESIGNS = listOf("Classic", "Glass", "Retro stripes", "Chrome", "Neon", "Mixtape"); val NAMES = listOf("Classic black", "Ocean blue", "Gold rush", "Forest", "Ruby", "Violet", "Ivory", "Teal", "Sunset", "Rose", "Chrome", "Vintage cream", "Midnight gold", "Neon", "Rose gold", "Mint") }
  var mode = 0; var finish = 0; var design = 0; var art: Bitmap? = null; var spinning = false; var artist = ""; var title = ""; var skin = 0; var progress = 0f
  private var angle = 0f; private var angL = 0f; private var angR = 0f; private var arm = -14f; private val p = Paint(Paint.ANTI_ALIAS_FLAG)
  // 8 cassette skins: shell, label, stripe, label text
  private val SH = intArrayOf(0xFF1F2126.toInt(), 0xFF1B2A4A.toInt(), 0xFF3B2F1B.toInt(), 0xFF16301F.toInt(), 0xFF4A1414.toInt(), 0xFF2B1B45.toInt(), 0xFFE6E8EC.toInt(), 0xFF10373A.toInt()) + intArrayOf(0xFF4A2410.toInt(), 0xFF4A1A2E.toInt(), 0xFFB9BEC7.toInt(), 0xFFE8DDBF.toInt(), 0xFF0E0F14.toInt(), 0xFF101418.toInt(), 0xFF5A3A3A.toInt(), 0xFF1E3B33.toInt())
  private val LB = intArrayOf(0xFFD9D4C4.toInt(), 0xFFEAF0FA.toInt(), 0xFFF2E3B0.toInt(), 0xFFE3F0DE.toInt(), 0xFFF6E0DC.toInt(), 0xFFEBE3F7.toInt(), 0xFF2B2F38.toInt(), 0xFFDDF3F2.toInt()) + intArrayOf(0xFFFFE3C8.toInt(), 0xFFFBE3EE.toInt(), 0xFFF2F4F7.toInt(), 0xFFFFF6DC.toInt(), 0xFF1B1D26.toInt(), 0xFF0B1F14.toInt(), 0xFFF7E1D7.toInt(), 0xFFE6F8F1.toInt())
  private val ST = intArrayOf(0xFFE0402B.toInt(), 0xFF2F80ED.toInt(), 0xFFC8922A.toInt(), 0xFF2E9E57.toInt(), 0xFFFF5A47.toInt(), 0xFF8E5CF0.toInt(), 0xFFFFC107.toInt(), 0xFF1FB5AD.toInt()) + intArrayOf(0xFFF28C28.toInt(), 0xFFE0449B.toInt(), 0xFF5B6575.toInt(), 0xFFB5651D.toInt(), 0xFFD4A017.toInt(), 0xFF2BFF88.toInt(), 0xFFB76E79.toInt(), 0xFF3DDC97.toInt())
  private val TX = intArrayOf(0xFF23262B.toInt(), 0xFF14213D.toInt(), 0xFF3A2C0A.toInt(), 0xFF12301C.toInt(), 0xFF4A1414.toInt(), 0xFF2B1B45.toInt(), 0xFFF5F5F5.toInt(), 0xFF0E2E30.toInt()) + intArrayOf(0xFF4A2410.toInt(), 0xFF4A1A2E.toInt(), 0xFF222831.toInt(), 0xFF4A3216.toInt(), 0xFFF0D98A.toInt(), 0xFF9CFFC8.toInt(), 0xFF4A2A2F.toInt(), 0xFF14352B.toInt())
  private fun rl() = 0.07f + 0.055f * (1 - progress.coerceIn(0f, 1f))   // left roll shrinks as the song plays
  private fun rr() = 0.07f + 0.055f * progress.coerceIn(0f, 1f)         // right roll grows
  private val loop = object : Runnable { override fun run() { if (spinning) { angle = (angle + 1.3f) % 360f
      angL = (angL - 0.4f / rl()) % 360f; angR = (angR - 0.4f / rr()) % 360f }   // smaller roll spins faster, like a real tape
    arm += ((if (spinning) 12f else -14f) - arm) * 0.08f; invalidate(); postOnAnimation(this) } }
  override fun onAttachedToWindow() { super.onAttachedToWindow(); postOnAnimation(loop) }
  override fun onDetachedFromWindow() { super.onDetachedFromWindow(); removeCallbacks(loop) }
  override fun onDraw(cv: Canvas) { if (mode == 0) vinyl(cv) else cassette(cv) }
  private fun vinyl(cv: Canvas) {
    val w = width.toFloat(); val h = height.toFloat(); val cx = w / 2; val cy = h * 0.56f; val r = minOf(w * 0.46f, h * 0.44f)
    p.style = Paint.Style.FILL; p.color = 0xFF6B4A44.toInt(); cv.drawCircle(cx, cy, r, p); p.color = 0xFF0B0B0B.toInt(); cv.drawCircle(cx, cy, r * 0.95f, p)
    p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f; p.color = 0x33FFFFFF; var g = r * 0.58f; while (g < r * 0.93f) { cv.drawCircle(cx, cy, g, p); g += r * 0.035f }
    val ar = r * 0.5f; cv.save(); cv.rotate(angle, cx, cy); val path = Path(); path.addCircle(cx, cy, ar, Path.Direction.CW); cv.clipPath(path)
    val a = art; p.style = Paint.Style.FILL
    if (a != null) cv.drawBitmap(a, null, RectF(cx - ar, cy - ar, cx + ar, cy + ar), p) else { p.color = 0xFFC23B22.toInt(); cv.drawCircle(cx, cy, ar, p); p.color = -1; p.textSize = ar; p.textAlign = Paint.Align.CENTER; cv.drawText("♪", cx, cy + ar * 0.35f, p) }
    cv.restore(); p.color = 0xFF000000.toInt(); cv.drawCircle(cx, cy, r * 0.05f, p)
    val px = cx + r * 0.82f; val py = cy - r * 1.02f; cv.save(); cv.rotate(arm, px, py)
    p.color = 0xFFE6E6E6.toInt(); p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.035f; p.strokeCap = Paint.Cap.ROUND; cv.drawLine(px, py, px, py + r * 1.2f, p)
    p.style = Paint.Style.FILL; cv.drawCircle(px, py, r * 0.09f, p); p.color = 0xFFB0B0B0.toInt(); cv.drawRoundRect(RectF(px - r * 0.05f, py + r * 1.15f, px + r * 0.05f, py + r * 1.3f), 6f, 6f, p); cv.restore()
  }
  private fun lighten(c: Int, f: Float): Int { val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
    return (0xFF shl 24) or ((r + ((255 - r) * f).toInt()) shl 16) or ((g + ((255 - g) * f).toInt()) shl 8) or (b + ((255 - b) * f).toInt()) }
  private fun dim(c: Int): Int { val r = ((c shr 16) and 0xFF) * 7 / 10; val g = ((c shr 8) and 0xFF) * 7 / 10; val b = (c and 0xFF) * 7 / 10; return (0xFF shl 24) or (r shl 16) or (g shl 8) or b }
  private fun fit(s: String, maxW: Float): String { var t = s; while (t.length > 1 && p.measureText(t) > maxW) t = t.dropLast(1); return if (t.length < s.length) t.trimEnd() + "…" else t }
  private fun classic(cv: Canvas) {
    val w = width.toFloat(); val h = height.toFloat(); val cx = w / 2; val bw = w * 0.92f; val bh = bw * 0.64f; val l = cx - bw / 2; val t = (h - bh) / 2; val k = ((skin % 16) + 16) % 16
    fun X(f: Float) = l + bw * f
    fun Y(f: Float) = t + bw * f
    p.shader = null; p.style = Paint.Style.FILL; p.color = SH[k]
    if (finish == 2) p.shader = LinearGradient(l, t, l + bw, t + bh, intArrayOf(lighten(SH[k], .35f), SH[k], lighten(SH[k], .15f), dim(SH[k])), null, Shader.TileMode.CLAMP)
    cv.drawRoundRect(RectF(l, t, l + bw, t + bh), bw * 0.035f, bw * 0.035f, p); p.shader = null
    if (finish == 1) { p.color = 0x22FFFFFF; cv.drawRoundRect(RectF(l, t, l + bw, t + bh * 0.42f), bw * 0.035f, bw * 0.035f, p) }
    p.style = Paint.Style.STROKE; p.strokeWidth = bw * 0.006f; p.color = 0x66000000; cv.drawRoundRect(RectF(l, t, l + bw, t + bh), bw * 0.035f, bw * 0.035f, p)
    // label
    p.style = Paint.Style.FILL; p.color = LB[k]; cv.drawRoundRect(RectF(X(.05f), Y(.04f), X(.95f), Y(.43f)), bw * 0.012f, bw * 0.012f, p)
    p.color = ST[k]; cv.drawRect(X(.05f), Y(.04f), X(.95f), Y(.095f), p)
    p.color = -1; p.typeface = Typeface.DEFAULT_BOLD; p.textSize = bw * 0.032f; p.textAlign = Paint.Align.LEFT; cv.drawText("ESDY HQ", X(.07f), Y(.082f), p)
    p.textAlign = Paint.Align.RIGHT; cv.drawText("C-90 · SIDE A", X(.93f), Y(.082f), p)
    p.color = TX[k]; p.textAlign = Paint.Align.CENTER; p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); p.textSize = bw * 0.05f; cv.drawText(fit(title, bw * 0.84f), cx, Y(.16f), p)
    p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC); p.textSize = bw * 0.038f; cv.drawText(fit(artist, bw * 0.84f), cx, Y(.205f), p)
    // bottom trapezoid with tape path, pins and head opening
    val tz = Path(); tz.moveTo(X(.11f), Y(.45f)); tz.lineTo(X(.89f), Y(.45f)); tz.lineTo(X(.81f), t + bh); tz.lineTo(X(.19f), t + bh); tz.close()
    p.style = Paint.Style.FILL; p.color = 0xFF14151A.toInt(); cv.drawPath(tz, p)
    val xL = cx - bw * 0.215f; val xR = cx + bw * 0.215f; val wy = Y(.315f); val hh = bw * 0.095f
    p.style = Paint.Style.STROKE; p.strokeWidth = bw * 0.008f; p.color = 0xFF5A4030.toInt(); p.strokeCap = Paint.Cap.ROUND
    cv.drawLine(xL, Y(.45f), X(.25f), Y(.585f), p); cv.drawLine(xR, Y(.45f), X(.75f), Y(.585f), p); cv.drawLine(X(.25f), Y(.585f), X(.75f), Y(.585f), p)
    p.style = Paint.Style.FILL; p.color = 0xFFAEB0B8.toInt(); cv.drawCircle(X(.25f), Y(.585f), bw * 0.014f, p); cv.drawCircle(X(.75f), Y(.585f), bw * 0.014f, p)
    p.color = 0xFF050506.toInt(); cv.drawRect(X(.40f), Y(.598f), X(.60f), t + bh, p)
    cv.drawRoundRect(RectF(X(.29f), Y(.60f), X(.35f), t + bh), 5f, 5f, p); cv.drawRoundRect(RectF(X(.65f), Y(.60f), X(.71f), t + bh), 5f, 5f, p)
    // window with tape rolls and hubs
    val win = RectF(X(.12f), wy - hh, X(.88f), wy + hh)
    p.color = 0xFF0D0F12.toInt(); cv.drawRoundRect(win, bw * 0.09f, bw * 0.09f, p)
    cv.save(); val wp = Path(); wp.addRoundRect(win, bw * 0.09f, bw * 0.09f, Path.Direction.CW); cv.clipPath(wp)
    p.color = 0xFF2B1E15.toInt(); cv.drawCircle(xL, wy, rl() * bw, p); cv.drawCircle(xR, wy, rr() * bw, p)
    p.style = Paint.Style.STROKE; p.strokeWidth = 2f; p.color = 0x22FFFFFF; cv.drawCircle(xL, wy, rl() * bw, p); cv.drawCircle(xR, wy, rr() * bw, p)
    hub(cv, xL, wy, bw * 0.055f, angL); hub(cv, xR, wy, bw * 0.055f, angR); cv.restore()
    // screws
    for (sx in floatArrayOf(0.035f, 0.965f)) for (sy in floatArrayOf(0.035f, 0.605f)) { p.style = Paint.Style.FILL; p.color = 0xFF8A8D94.toInt(); cv.drawCircle(X(sx), Y(sy), bw * 0.014f, p)
      p.style = Paint.Style.STROKE; p.strokeWidth = bw * 0.003f; p.color = 0xFF3A3C40.toInt(); cv.drawLine(X(sx) - bw * 0.009f, Y(sy), X(sx) + bw * 0.009f, Y(sy), p) }
  }
  private fun hub(cv: Canvas, x: Float, y: Float, r: Float, ang: Float) {
    p.style = Paint.Style.FILL; p.color = 0xFFE8E8EC.toInt(); cv.drawCircle(x, y, r, p); p.color = 0xFF0D0F12.toInt(); cv.drawCircle(x, y, r * 0.68f, p)
    p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.2f; p.color = 0xFFE8E8EC.toInt(); p.strokeCap = Paint.Cap.BUTT
    for (i in 0 until 6) { val a = Math.toRadians((ang + i * 60).toDouble()); val c = Math.cos(a).toFloat(); val s = Math.sin(a).toFloat(); cv.drawLine(x + r * 0.7f * c, y + r * 0.7f * s, x + r * 0.34f * c, y + r * 0.34f * s, p) }
  }

  private fun cassette(cv: Canvas) { when (design) { 1 -> glass(cv); 2 -> retro(cv); 3 -> chrome(cv); 4 -> neon(cv); 5 -> mixtape(cv); else -> classic(cv) } }
  private fun text(cv: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, tf: Typeface, maxW: Float = 0f, align: Paint.Align = Paint.Align.CENTER) {
    p.style = Paint.Style.FILL; p.shader = null; p.color = color; p.textSize = size; p.typeface = tf; p.textAlign = align; cv.drawText(if (maxW > 0f) fit(s, maxW) else s, x, y, p) }
  private fun hub2(cv: Canvas, x: Float, y: Float, r: Float, ang: Float, col: Int) {
    p.style = Paint.Style.FILL; p.color = col; cv.drawCircle(x, y, r, p); p.color = 0xFF0D0F12.toInt(); cv.drawCircle(x, y, r * 0.68f, p)
    p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.2f; p.color = col; p.strokeCap = Paint.Cap.BUTT
    for (i in 0 until 6) { val a = Math.toRadians((ang + i * 60).toDouble()); val c = Math.cos(a).toFloat(); val s = Math.sin(a).toFloat(); cv.drawLine(x + r * 0.7f * c, y + r * 0.7f * s, x + r * 0.34f * c, y + r * 0.34f * s, p) } }
  private fun rolls(cv: Canvas, win: RectF, xL: Float, xR: Float, wy: Float, bw: Float, tape: Int, hub: Int) {
    cv.save(); val wp = Path(); wp.addRoundRect(win, win.height() / 2, win.height() / 2, Path.Direction.CW); cv.clipPath(wp)
    p.style = Paint.Style.FILL; p.color = tape; cv.drawCircle(xL, wy, rl() * bw, p); cv.drawCircle(xR, wy, rr() * bw, p)
    p.style = Paint.Style.STROKE; p.strokeWidth = 2f; p.color = 0x22FFFFFF; cv.drawCircle(xL, wy, rl() * bw, p); cv.drawCircle(xR, wy, rr() * bw, p)
    hub2(cv, xL, wy, bw * 0.055f, angL, hub); hub2(cv, xR, wy, bw * 0.055f, angR, hub); cv.restore() }
  private fun bottom(cv: Canvas, l: Float, t: Float, bw: Float, bh: Float, color: Int, xL: Float, topY: Float) {
    val xR = 2 * (l + bw / 2) - xL; val tz = Path(); tz.moveTo(l + bw * .11f, topY); tz.lineTo(l + bw * .89f, topY); tz.lineTo(l + bw * .81f, t + bh); tz.lineTo(l + bw * .19f, t + bh); tz.close()
    p.style = Paint.Style.FILL; p.color = color; cv.drawPath(tz, p)
    val py = t + bw * .585f; p.style = Paint.Style.STROKE; p.strokeWidth = bw * .008f; p.color = 0xFF5A4030.toInt(); p.strokeCap = Paint.Cap.ROUND
    cv.drawLine(xL, topY, l + bw * .25f, py, p); cv.drawLine(xR, topY, l + bw * .75f, py, p); cv.drawLine(l + bw * .25f, py, l + bw * .75f, py, p)
    p.style = Paint.Style.FILL; p.color = 0xFFAEB0B8.toInt(); cv.drawCircle(l + bw * .25f, py, bw * .014f, p); cv.drawCircle(l + bw * .75f, py, bw * .014f, p)
    p.color = 0xFF050506.toInt(); cv.drawRect(l + bw * .40f, t + bw * .598f, l + bw * .60f, t + bh, p) }
  private fun screws(cv: Canvas, l: Float, t: Float, bw: Float, col: Int) { for (sx in floatArrayOf(0.035f, 0.965f)) for (sy in floatArrayOf(0.035f, 0.605f)) { p.style = Paint.Style.FILL; p.color = col; cv.drawCircle(l + bw * sx, t + bw * sy, bw * 0.014f, p) } }

  // ---- design 1: see-through glass cassette
  private fun glass(cv: Canvas) {
    val w = width.toFloat(); val h = height.toFloat(); val cx = w / 2; val bw = w * 0.92f; val bh = bw * 0.64f; val l = cx - bw / 2; val t = (h - bh) / 2; val k = ((skin % 16) + 16) % 16
    val tint = ST[k]; val rgb = tint and 0x00FFFFFF; val r = bw * 0.045f; val body = RectF(l, t, l + bw, t + bh)
    p.shader = null; p.style = Paint.Style.FILL; p.color = rgb or 0x33000000; cv.drawRoundRect(RectF(l - 8, t - 8, l + bw + 8, t + bh + 8), r + 8, r + 8, p)
    p.shader = LinearGradient(l, t, l + bw, t + bh, intArrayOf(0x70FFFFFF, 0x26FFFFFF, 0x55FFFFFF, 0x20FFFFFF), null, Shader.TileMode.CLAMP); cv.drawRoundRect(body, r, r, p); p.shader = null
    p.style = Paint.Style.STROKE; p.strokeWidth = bw * 0.012f; p.color = rgb or 0xCC000000.toInt(); cv.drawRoundRect(body, r, r, p)
    p.strokeWidth = 1.5f; p.color = 0x99FFFFFF.toInt(); cv.drawRoundRect(RectF(l + 6, t + 6, l + bw - 6, t + bh - 6), r, r, p)
    p.style = Paint.Style.FILL; p.color = 0x44FFFFFF; cv.drawRoundRect(RectF(l + bw * .07f, t + bw * .04f, l + bw * .93f, t + bw * .15f), bw * .015f, bw * .015f, p)
    text(cv, (title + "  ·  " + artist).trim(' ', '·'), cx, t + bw * .112f, bw * .04f, 0xFFFFFFFF.toInt(), Typeface.DEFAULT_BOLD, bw * .8f)
    val win = RectF(l + bw * .08f, t + bw * .19f, l + bw * .92f, t + bw * .43f); val xL = cx - bw * .25f; val xR = cx + bw * .25f; val wy = (win.top + win.bottom) / 2
    p.style = Paint.Style.FILL; p.color = 0x33000000; cv.drawRoundRect(win, win.height() / 2, win.height() / 2, p)
    rolls(cv, win, xL, xR, wy, bw, 0xFF3A2A1E.toInt(), 0xFFEFF3F8.toInt())
    p.style = Paint.Style.STROKE; p.strokeWidth = 2f; p.color = 0x88FFFFFF.toInt(); cv.drawRoundRect(win, win.height() / 2, win.height() / 2, p)
    val py = t + bw * .56f; p.strokeWidth = bw * .007f; p.color = 0xFF7A5A40.toInt(); p.strokeCap = Paint.Cap.ROUND
    cv.drawLine(xL, win.bottom, l + bw * .27f, py, p); cv.drawLine(xR, win.bottom, l + bw * .73f, py, p); cv.drawLine(l + bw * .27f, py, l + bw * .73f, py, p)
    p.style = Paint.Style.FILL; p.color = 0xCCEFF3F8.toInt(); cv.drawCircle(l + bw * .27f, py, bw * .016f, p); cv.drawCircle(l + bw * .73f, py, bw * .016f, p); cv.drawCircle(l + bw * .31f, py + bw * .045f, bw * .02f, p); cv.drawCircle(l + bw * .69f, py + bw * .045f, bw * .02f, p)
    p.color = 0x55000000; cv.drawRoundRect(RectF(l + bw * .38f, t + bw * .575f, l + bw * .62f, t + bh - 8), 10f, 10f, p)
    screws(cv, l, t, bw, 0xAAEFF3F8.toInt())
    cv.save(); val bp = Path(); bp.addRoundRect(body, r, r, Path.Direction.CW); cv.clipPath(bp)
    val gp = Path(); gp.moveTo(l + bw * .08f, t); gp.lineTo(l + bw * .40f, t); gp.lineTo(l + bw * .16f, t + bh); gp.lineTo(l - bw * .10f, t + bh); gp.close()
    p.style = Paint.Style.FILL; p.color = 0x22FFFFFF; cv.drawPath(gp, p); cv.restore() }

  // ---- design 2: retro 70s stripes
  private fun retro(cv: Canvas) {
    val w = width.toFloat(); val h = height.toFloat(); val cx = w / 2; val bw = w * 0.92f; val bh = bw * 0.64f; val l = cx - bw / 2; val t = (h - bh) / 2; val k = ((skin % 16) + 16) % 16
    val c1 = ST[k]; val c2 = ST[(k + 5) % 16]; val c3 = ST[(k + 11) % 16]; val r = bw * 0.06f
    p.shader = null; p.style = Paint.Style.FILL; p.color = 0xFFF1E6CE.toInt(); cv.drawRoundRect(RectF(l, t, l + bw, t + bh), r, r, p)
    p.style = Paint.Style.STROKE; p.strokeWidth = bw * .006f; p.color = 0x66000000; cv.drawRoundRect(RectF(l, t, l + bw, t + bh), r, r, p)
    p.style = Paint.Style.FILL; p.color = 0xFFFFF7E3.toInt(); cv.drawRoundRect(RectF(l + bw * .05f, t + bw * .05f, l + bw * .95f, t + bw * .45f), bw * .02f, bw * .02f, p)
    text(cv, title, cx, t + bw * .13f, bw * .052f, 0xFF3A2A1E.toInt(), Typeface.create(Typeface.SERIF, Typeface.BOLD), bw * .84f)
    text(cv, artist, cx, t + bw * .175f, bw * .038f, 0xFF6A5A48.toInt(), Typeface.create(Typeface.SERIF, Typeface.ITALIC), bw * .84f)
    val win = RectF(l + bw * .12f, t + bw * .21f, l + bw * .88f, t + bw * .36f); val xL = cx - bw * .22f; val xR = cx + bw * .22f; val wy = (win.top + win.bottom) / 2
    p.style = Paint.Style.FILL; p.color = 0xFF1B1511.toInt(); cv.drawRoundRect(win, win.height() / 2, win.height() / 2, p)
    rolls(cv, win, xL, xR, wy, bw, 0xFF2B1E15.toInt(), 0xFFEDE3CE.toInt())
    p.style = Paint.Style.FILL; p.color = c1; cv.drawRect(l + bw * .05f, t + bw * .38f, l + bw * .95f, t + bw * .405f, p); p.color = c2; cv.drawRect(l + bw * .05f, t + bw * .405f, l + bw * .95f, t + bw * .43f, p); p.color = c3; cv.drawRect(l + bw * .05f, t + bw * .43f, l + bw * .95f, t + bw * .45f, p)
    bottom(cv, l, t, bw, bh, 0xFF3B2A20.toInt(), xL, t + bw * .47f); screws(cv, l, t, bw, 0xFFB5A890.toInt()) }

  // ---- design 3: chrome metal with gold label
  private fun chrome(cv: Canvas) {
    val w = width.toFloat(); val h = height.toFloat(); val cx = w / 2; val bw = w * 0.92f; val bh = bw * 0.64f; val l = cx - bw / 2; val t = (h - bh) / 2; val k = ((skin % 16) + 16) % 16
    val gold = ST[k]; val body = RectF(l, t, l + bw, t + bh); val r = bw * .03f
    p.style = Paint.Style.FILL; p.shader = LinearGradient(l, t, l, t + bh, intArrayOf(0xFFF5F6F8.toInt(), 0xFFB9BEC7.toInt(), 0xFFE8EAEE.toInt(), 0xFF8F95A0.toInt(), 0xFFC9CDD4.toInt()), null, Shader.TileMode.CLAMP); cv.drawRoundRect(body, r, r, p); p.shader = null
    p.style = Paint.Style.STROKE; p.strokeWidth = 1f; p.color = 0x12000000; var y = t + 4; while (y < t + bh - 4) { cv.drawLine(l + 6, y, l + bw - 6, y, p); y += bh / 36 }
    p.strokeWidth = bw * .008f; p.color = 0xFF4A505C.toInt(); cv.drawRoundRect(body, r, r, p)
    p.style = Paint.Style.FILL; p.color = 0xFF121316.toInt(); cv.drawRoundRect(RectF(l + bw * .07f, t + bw * .05f, l + bw * .93f, t + bw * .44f), bw * .015f, bw * .015f, p)
    p.style = Paint.Style.STROKE; p.strokeWidth = bw * .005f; p.color = gold; cv.drawRoundRect(RectF(l + bw * .085f, t + bw * .065f, l + bw * .915f, t + bw * .425f), bw * .012f, bw * .012f, p)
    text(cv, title, cx, t + bw * .135f, bw * .05f, 0xFFF0D98A.toInt(), Typeface.DEFAULT_BOLD, bw * .78f)
    text(cv, artist, cx, t + bw * .178f, bw * .036f, 0xFFE8E8E8.toInt(), Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC), bw * .78f)
    text(cv, "HIGH BIAS · TYPE II", l + bw * .1f, t + bw * .405f, bw * .026f, gold, Typeface.DEFAULT_BOLD, 0f, Paint.Align.LEFT)
    val win = RectF(l + bw * .16f, t + bw * .21f, l + bw * .84f, t + bw * .36f); val xL = cx - bw * .2f; val xR = cx + bw * .2f; val wy = (win.top + win.bottom) / 2
    p.style = Paint.Style.FILL; p.color = 0xFF0B0C0E.toInt(); cv.drawRoundRect(win, win.height() / 2, win.height() / 2, p)
    rolls(cv, win, xL, xR, wy, bw, 0xFF2B1E15.toInt(), 0xFFD4D7DC.toInt())
    p.style = Paint.Style.STROKE; p.strokeWidth = 2f; p.color = gold; cv.drawRoundRect(win, win.height() / 2, win.height() / 2, p)
    bottom(cv, l, t, bw, bh, 0xFF2A2C31.toInt(), xL, t + bw * .45f); screws(cv, l, t, bw, 0xFFD9DCE2.toInt()) }

  // ---- design 4: neon glow
  private fun neon(cv: Canvas) {
    val w = width.toFloat(); val h = height.toFloat(); val cx = w / 2; val bw = w * 0.92f; val bh = bw * 0.64f; val l = cx - bw / 2; val t = (h - bh) / 2; val k = ((skin % 16) + 16) % 16
    val c = ST[k]; val rgb = c and 0x00FFFFFF; val r = bw * .04f; val body = RectF(l, t, l + bw, t + bh)
    p.style = Paint.Style.FILL; p.shader = LinearGradient(l, t, l, t + bh, intArrayOf(0xFF0A0E1C.toInt(), 0xFF05070F.toInt()), null, Shader.TileMode.CLAMP); cv.drawRoundRect(body, r, r, p); p.shader = null
    p.style = Paint.Style.STROKE; for (i in 4 downTo 1) { p.strokeWidth = bw * (.004f + i * .006f); p.color = (((0x14 * (5 - i)) and 0xFF) shl 24) or rgb; cv.drawRoundRect(body, r, r, p) }
    p.strokeWidth = 3f; p.color = c; cv.drawRoundRect(body, r, r, p)
    val lab = RectF(l + bw * .06f, t + bw * .06f, l + bw * .94f, t + bw * .44f); p.style = Paint.Style.FILL; p.color = 0xFF0F1426.toInt(); cv.drawRoundRect(lab, bw * .015f, bw * .015f, p)
    p.style = Paint.Style.STROKE; p.strokeWidth = 1f; p.color = (0x22 shl 24) or rgb; var gx = lab.left; while (gx < lab.right) { cv.drawLine(gx, lab.top, gx, lab.bottom, p); gx += bw * .05f }
    var gy = lab.top; while (gy < lab.bottom) { cv.drawLine(lab.left, gy, lab.right, gy, p); gy += bw * .04f }
    text(cv, title, cx, t + bw * .14f, bw * .05f, c, Typeface.create(Typeface.MONOSPACE, Typeface.BOLD), bw * .8f)
    text(cv, artist, cx, t + bw * .185f, bw * .036f, 0xFFB8C4E8.toInt(), Typeface.MONOSPACE, bw * .8f)
    val win = RectF(l + bw * .14f, t + bw * .215f, l + bw * .86f, t + bw * .365f); val xL = cx - bw * .21f; val xR = cx + bw * .21f; val wy = (win.top + win.bottom) / 2
    p.style = Paint.Style.FILL; p.color = 0xFF070A14.toInt(); cv.drawRoundRect(win, win.height() / 2, win.height() / 2, p)
    rolls(cv, win, xL, xR, wy, bw, 0xFF1A1424.toInt(), c)
    p.style = Paint.Style.STROKE; p.strokeWidth = 2.5f; p.color = c; cv.drawRoundRect(win, win.height() / 2, win.height() / 2, p)
    bottom(cv, l, t, bw, bh, 0xFF080A12.toInt(), xL, t + bw * .46f); screws(cv, l, t, bw, c) }

  // ---- design 5: handwritten mixtape
  private fun mixtape(cv: Canvas) {
    val w = width.toFloat(); val h = height.toFloat(); val cx = w / 2; val bw = w * 0.92f; val bh = bw * 0.64f; val l = cx - bw / 2; val t = (h - bh) / 2; val k = ((skin % 16) + 16) % 16
    val r = bw * .04f
    p.shader = null; p.style = Paint.Style.FILL; p.color = SH[k]; cv.drawRoundRect(RectF(l, t, l + bw, t + bh), r, r, p)
    p.style = Paint.Style.STROKE; p.strokeWidth = bw * .006f; p.color = 0x66000000; cv.drawRoundRect(RectF(l, t, l + bw, t + bh), r, r, p)
    val lab = RectF(l + bw * .05f, t + bw * .05f, l + bw * .95f, t + bw * .45f); p.style = Paint.Style.FILL; p.color = 0xFFF7F5EE.toInt(); cv.drawRoundRect(lab, bw * .012f, bw * .012f, p)
    p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f; p.color = 0x44336699; var ly = lab.top + bw * .07f; while (ly < lab.bottom - 4) { cv.drawLine(lab.left + 4, ly, lab.right - 4, ly, p); ly += bw * .04f }
    p.color = 0x55D32F2F; cv.drawLine(lab.left + bw * .07f, lab.top, lab.left + bw * .07f, lab.bottom, p)
    cv.save(); cv.rotate(-2f, cx, t + bw * .2f)
    text(cv, title, cx, t + bw * .14f, bw * .062f, 0xFF1E3A8A.toInt(), Typeface.create("cursive", Typeface.ITALIC), bw * .78f)
    text(cv, artist, cx, t + bw * .188f, bw * .044f, 0xFF3B5BB5.toInt(), Typeface.create("cursive", Typeface.NORMAL), bw * .78f); cv.restore()
    val win = RectF(l + bw * .12f, t + bw * .215f, l + bw * .88f, t + bw * .365f); val xL = cx - bw * .22f; val xR = cx + bw * .22f; val wy = (win.top + win.bottom) / 2
    p.style = Paint.Style.FILL; p.color = 0xFF16130F.toInt(); cv.drawRoundRect(win, win.height() / 2, win.height() / 2, p)
    rolls(cv, win, xL, xR, wy, bw, 0xFF2B1E15.toInt(), 0xFFEDEFF2.toInt())
    text(cv, "SIDE A", lab.left + bw * .03f, t + bw * .435f, bw * .028f, 0xFFB71C1C.toInt(), Typeface.DEFAULT_BOLD, 0f, Paint.Align.LEFT)
    text(cv, "C-90", lab.right - bw * .03f, t + bw * .435f, bw * .028f, 0xFF455A64.toInt(), Typeface.DEFAULT_BOLD, 0f, Paint.Align.RIGHT)
    bottom(cv, l, t, bw, bh, 0xFF1A1B1F.toInt(), xL, t + bw * .47f); screws(cv, l, t, bw, 0xFFC9CCD2.toInt()) }
}
