package com.esdy.hqmediaplayer

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaMuxer
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Surround converter. Decodes a song from this phone, re-renders it as binaural (headphone) audio and stores it as a WAV in the app cache.
 *  5.1 = virtual 5.1 (front, centre and rear speakers placed around your head; real 5.1 files are virtualised too)
 *  4D / 8D / 12D / 16D = the sound travels around your head, faster and wider with each step, with room reverb (4D adds bass).
 * "nD" is a popular name, not a standard: here it simply means a stronger preset. Best on headphones.
 */
object Fx {
  val MODES = listOf("off", "5.1", "4D", "8D", "12D", "16D")
  private const val VER = "v1"
  fun short(m: String): String = if (m == "off") "FX" else m

  fun cacheFile(c: Context, uri: String, mode: String): File {
    val dir = File(c.cacheDir, "fx"); dir.mkdirs()
    val h = MessageDigest.getInstance("MD5").digest(uri.toByteArray()).joinToString("") { "%02x".format(it) }
    return File(dir, h + "_" + VER + "_" + mode.replace('.', '_') + ".wav")
  }
  /** Video audio is stored as AAC (about 1.2 MB per minute) because a WAV of a long movie would be over a gigabyte. */
  fun cacheFileAac(c: Context, uri: String, mode: String): File {
    val dir = File(c.cacheDir, "fx"); dir.mkdirs()
    val h = MessageDigest.getInstance("MD5").digest(uri.toByteArray()).joinToString("") { "%02x".format(it) }
    return File(dir, h + "_" + VER + "_" + mode.replace('.', '_') + "_a.m4a")
  }
  fun clear(c: Context) { File(c.cacheDir, "fx").listFiles()?.forEach { it.delete() } }
  fun cacheSize(c: Context): Long = File(c.cacheDir, "fx").listFiles()?.sumOf { it.length() } ?: 0L
  private fun trim(c: Context, cap: Long, keep: File) {
    val fs = File(c.cacheDir, "fx").listFiles()?.filter {
      (it.name.endsWith(".wav") || it.name.endsWith(".m4a")) && it.absoluteFile != keep.absoluteFile
    }?.sortedBy { it.lastModified() } ?: return
    var total = fs.sumOf { it.length() } + (if (keep.exists()) keep.length() else 0L)
    for (f in fs) {
      if (total <= cap) break
      val size = f.length()
      if (f.delete()) total -= size
    }
  }

  // ---------------------------------------------------------------- presets
  /** period = seconds per turn around the head (0 = fixed), wet = reverb, bass = low boost, side = stereo ambience kept, depth = quieter when behind, wob = uneven orbit. */
  private class P(val period: Double, val wet: Float, val bass: Float, val side: Float, val depth: Float, val wob: Double, val gain: Float)
  private fun preset(m: String): P = when (m) {
    "4D" -> P(12.0, 0.22f, 0.55f, 0.6f, 0.0f, 0.0, 1.27f)
    "8D" -> P(8.0, 0.28f, 0.0f, 0.6f, 0.0f, 0.0, 1.4f)
    "12D" -> P(5.0, 0.34f, 0.0f, 0.8f, 0.25f, 0.5, 1.5f)
    "16D" -> P(3.2, 0.40f, 0.25f, 1.0f, 0.4f, 0.9, 1.5f)
    else -> P(0.0, 0.22f, 0.0f, 1.0f, 0.0f, 0.0, 1.0f)
  }

  // ---------------------------------------------------------------- DSP building blocks
  /** Places one mono source at an angle around the head (0 = front, +PI/2 = right, PI = behind): level difference, tiny time delay, head shadow. */
  private class Voice(val sr: Int) {
    private val buf = FloatArray((sr * 0.0009).toInt() * 2 + 16)
    private var w = 0
    private var lpL = 0f; private var lpR = 0f; private var rearLp = 0f
    private val a = exp(-2.0 * PI * 2500.0 / sr).toFloat()
    private val ar = exp(-2.0 * PI * 5500.0 / sr).toFloat()
    private fun read(d: Double): Float {
      val pos = w - d; var i0 = floor(pos).toInt(); val fr = (pos - i0).toFloat(); val n = buf.size
      i0 = ((i0 % n) + n) % n; val i1 = (i0 + 1) % n
      return buf[i0] * (1f - fr) + buf[i1] * fr
    }
    fun tick(x: Float, az: Double, o: FloatArray) {
      val s = sin(az).toFloat(); val cs = cos(az).toFloat()
      val behind = if (cs < 0f) -cs else 0f
      rearLp = rearLp * ar + x * (1f - ar)
      buf[w] = x * (1f - 0.6f * behind) + rearLp * (0.6f * behind)
      val itd = 0.00066 * sr * abs(s)
      val xl = read(if (s > 0f) itd else 0.0); val xr = read(if (s < 0f) itd else 0.0)
      lpL = lpL * a + xl * (1f - a); lpR = lpR * a + xr * (1f - a)
      val shL = 0.7f * (if (s > 0f) s else 0f); val shR = 0.7f * (if (s < 0f) -s else 0f)
      val gL = sqrt(0.5f * (1f - 0.85f * s)); val gR = sqrt(0.5f * (1f + 0.85f * s))
      o[0] = (xl * (1f - shL) + lpL * shL) * gL
      o[1] = (xr * (1f - shR) + lpR * shR) * gR
      w = (w + 1) % buf.size
    }
  }

  private class Comb(n: Int, val fb: Float, val damp: Float) {
    val b = FloatArray(maxOf(1, n)); var i = 0; var st = 0f
    fun p(x: Float): Float { val o = b[i]; st = o * (1f - damp) + st * damp; b[i] = x + st * fb; i++; if (i == b.size) i = 0; return o }
  }
  private class AllP(n: Int) {
    val b = FloatArray(maxOf(1, n)); var i = 0
    fun p(x: Float): Float { val o = b[i]; val y = o - x; b[i] = x + o * 0.5f; i++; if (i == b.size) i = 0; return y }
  }
  private class Reverb(sr: Int, spread: Int) {
    private val k = sr / 44100.0
    private val c = intArrayOf(1116, 1188, 1277, 1356).map { Comb(((it + spread) * k).toInt(), 0.84f, 0.25f) }
    private val a = intArrayOf(556, 441).map { AllP(((it + spread) * k).toInt()) }
    fun p(x: Float): Float { var o = 0f; for (cb in c) o += cb.p(x); for (ap in a) o = ap.p(o); return o * 0.25f }
  }

  private class Engine(val mode: String, val sr: Int) {
    private val p = preset(mode)
    private val is51 = mode == "5.1"
    private val o = FloatArray(2)
    private val vA = Voice(sr); private val vB = Voice(sr); private val vC = Voice(sr); private val vD = Voice(sr); private val vE = Voice(sr)
    private val rvL = Reverb(sr, 0); private val rvR = Reverb(sr, 23)
    private val kLow = (1.0 - exp(-2.0 * PI * 160.0 / sr)).toFloat()
    private var low = 0f
    private var n = 0L
    private val dlyS = FloatArray((sr * 0.015).toInt() + 2); private val dlyM = FloatArray(dlyS.size); private var di = 0

    /** [s] holds one frame of [ch] channels (-1..1). Writes the stereo result into [out]. */
    fun process(s: FloatArray, ch: Int, out: FloatArray) {
      val l: Float; val r: Float
      if (ch == 1) { l = s[0]; r = s[0] }
      else if (ch >= 6) { l = s[0] + 0.707f * s[2] + 0.707f * s[4]; r = s[1] + 0.707f * s[2] + 0.707f * s[5] }
      else { l = s[0]; r = s[1] }
      var oL: Float; var oR: Float
      if (is51) {
        val fl: Float; val fr: Float; val c: Float; val lfe: Float; val bl: Float; val br: Float
        if (ch >= 6) { fl = s[0]; fr = s[1]; c = s[2]; lfe = s[3]; bl = s[4] * 1.1f; br = s[5] * 1.1f }
        else {
          fl = l; fr = r; c = 0f; lfe = 0f
          dlyS[di] = (l - r) * 0.5f; dlyM[di] = (l + r) * 0.5f; di = (di + 1) % dlyS.size
          val dS = dlyS[di]; val dM = dlyM[di]
          bl = (dS + 0.12f * dM) * 2.0f; br = (-dS + 0.12f * dM) * 2.0f
        }
        vA.tick(fl, -0.5236, o); oL = o[0]; oR = o[1]
        vB.tick(fr, 0.5236, o); oL += o[0]; oR += o[1]
        vC.tick(c, 0.0, o); oL += o[0]; oR += o[1]
        vD.tick(bl, -1.9199, o); oL += o[0]; oR += o[1]
        vE.tick(br, 1.9199, o); oL += o[0]; oR += o[1]
        oL = (oL + lfe * 0.5f) * 0.95f; oR = (oR + lfe * 0.5f) * 0.95f
      } else {
        val t = n.toDouble() / sr
        var az = 2.0 * PI * t / p.period
        if (p.wob > 0.0) az += p.wob * sin(2.0 * PI * t / (p.period * 2.7))
        val lvl = 1f - p.depth * 0.5f * (1f - cos(az).toFloat())
        val m = (l + r) * 0.5f; val sd = (l - r) * 0.5f
        low += kLow * (m - low)
        vA.tick((m + p.bass * low) * lvl, az, o)
        oL = o[0] * 1.2f + sd * p.side; oR = o[1] * 1.2f - sd * p.side
      }
      val rin = (oL + oR) * 0.5f * p.wet
      oL += rvL.p(rin); oR += rvR.p(rin)
      out[0] = clip(oL * 0.85f * p.gain); out[1] = clip(oR * 0.85f * p.gain)
      n++
    }
    /** Soft limiter: untouched below 0.8, smoothly squeezed above, so loud passages never hard-clip. */
    private fun clip(x: Float): Float {
      val a = abs(x)
      if (a < 0.8f) return x
      val y = 0.8f + 0.2f * tanh((a - 0.8f) / 0.2f)
      return if (x < 0f) -y else y
    }
  }

  // ---------------------------------------------------------------- converter
  /** Blocking. Decodes [src], applies [mode] and writes a 16-bit stereo WAV to [out]. Throws if it fails or [cancelled] turns true. */
  fun convert(c: Context, src: Uri, mode: String, out: File, cancelled: () -> Boolean, onProgress: (Int) -> Unit) {
    val tmp = File(out.parentFile, out.name + ".tmp")
    val ex = MediaExtractor()
    var codec: MediaCodec? = null
    var raf: RandomAccessFile? = null
    var ok = false
    try {
      ex.setDataSource(c, src, null)
      var track = -1
      for (i in 0 until ex.trackCount) { if (ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; break } }
      if (track < 0) throw IOException("No audio track")
      ex.selectTrack(track)
      val fmt = ex.getTrackFormat(track)
      val mime = fmt.getString(MediaFormat.KEY_MIME) ?: throw IOException("Unknown format")
      val durUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
      var sr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE); var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
      val dec = try { MediaCodec.createDecoderByType(mime) } catch (e: Throwable) { throw IOException("this phone cannot decode " + mime.removePrefix("audio/") + " audio") }
      codec = dec
      dec.configure(fmt, null, null, 0); dec.start()
      val file = RandomAccessFile(tmp, "rw"); raf = file
      file.setLength(0); file.write(ByteArray(44))
      var eng = Engine(mode, sr)
      val info = MediaCodec.BufferInfo(); var inDone = false; var outDone = false
      val wr = ByteBuffer.allocate(1 shl 16).order(ByteOrder.LITTLE_ENDIAN)
      val s = FloatArray(16); val o2 = FloatArray(2); var lastPct = -1
      while (!outDone) {
        if (cancelled()) throw IOException("cancelled")
        if (!inDone) {
          val ii = dec.dequeueInputBuffer(10000)
          if (ii >= 0) {
            val ib = dec.getInputBuffer(ii) ?: throw IOException("Decoder error")
            val sz = ex.readSampleData(ib, 0)
            if (sz < 0) { dec.queueInputBuffer(ii, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
            else { dec.queueInputBuffer(ii, 0, sz, ex.sampleTime, 0); ex.advance() }
          }
        }
        val oi = dec.dequeueOutputBuffer(info, 10000)
        if (oi >= 0) {
          val ob = dec.getOutputBuffer(oi)
          if (ob != null && info.size > 0 && ch in 1..16) {
            ob.position(info.offset); ob.limit(info.offset + info.size); ob.order(ByteOrder.nativeOrder())
            val sb = ob.asShortBuffer(); val frames = sb.remaining() / ch
            for (f in 0 until frames) {
              for (k in 0 until ch) s[k] = sb.get() / 32768f
              eng.process(s, ch, o2)
              if (wr.remaining() < 4) { file.write(wr.array(), 0, wr.position()); wr.clear() }
              wr.putShort((o2[0] * 32767f).toInt().toShort()); wr.putShort((o2[1] * 32767f).toInt().toShort())
            }
            if (durUs > 0) { val pct = (info.presentationTimeUs * 100 / durUs).toInt().coerceIn(0, 99); if (pct != lastPct) { lastPct = pct; onProgress(pct) } }
          }
          dec.releaseOutputBuffer(oi, false)
          if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
        } else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
          val nf = dec.outputFormat
          ch = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
          val nsr = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE)
          if (nsr != sr) { sr = nsr; eng = Engine(mode, sr) }
        }
      }
      if (wr.position() > 0) file.write(wr.array(), 0, wr.position())
      val dataLen = (file.length() - 44).toInt()
      val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
      h.put("RIFF".toByteArray()); h.putInt(36 + dataLen); h.put("WAVE".toByteArray()); h.put("fmt ".toByteArray())
      h.putInt(16); h.putShort(1); h.putShort(2); h.putInt(sr); h.putInt(sr * 4); h.putShort(4); h.putShort(16)
      h.put("data".toByteArray()); h.putInt(dataLen)
      file.seek(0); file.write(h.array())
      ok = true
    } finally {
      try { codec?.stop() } catch (_: Throwable) {}
      try { codec?.release() } catch (_: Throwable) {}
      try { ex.release() } catch (_: Throwable) {}
      try { raf?.close() } catch (_: Throwable) {}
      if (ok) {
        if (!tmp.renameTo(out)) throw IOException("Could not finalize converted audio")
        trim(c, 800L * 1024 * 1024, out)
      } else tmp.delete()
    }
  }

  /** Takes stereo float frames, encodes them to AAC and writes an .m4a file. */
  private class AacSink(val file: File) {
    private var enc: MediaCodec? = null
    private var mux: MediaMuxer? = null
    private var track = -1; private var started = false; private var frames = 0L; private var sr = 44100
    private val bi = MediaCodec.BufferInfo()
    private val stage = ByteBuffer.allocate(1 shl 15).order(ByteOrder.LITTLE_ENDIAN)
    val begun: Boolean get() = enc != null

    fun begin(rate: Int) {
      sr = rate
      val f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 2)
      f.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
      f.setInteger(MediaFormat.KEY_BIT_RATE, 160000); f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1 shl 16)
      val e = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
      e.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); e.start(); enc = e
      mux = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    }
    fun put(l: Float, r: Float) {
      if (stage.remaining() < 4) flush()
      stage.putShort((l * 32767f).toInt().toShort()); stage.putShort((r * 32767f).toInt().toShort())
    }
    private fun flush() {
      val e = enc ?: return; val bytes = stage.array(); val len = stage.position(); var off = 0
      while (off < len) {
        val ii = e.dequeueInputBuffer(10000)
        if (ii < 0) { drain(false); continue }
        val ib = e.getInputBuffer(ii) ?: throw IOException("Encoder error")
        ib.clear(); val n = minOf(ib.remaining(), len - off); ib.put(bytes, off, n)
        val pts = frames * 1000000L / sr; frames += (n / 4).toLong()
        e.queueInputBuffer(ii, 0, n, pts, 0); off += n
        drain(false)
      }
      stage.clear()
    }
    fun finish() {
      flush(); val e = enc ?: return
      while (true) {
        val ii = e.dequeueInputBuffer(10000)
        if (ii >= 0) { e.queueInputBuffer(ii, 0, 0, frames * 1000000L / sr, MediaCodec.BUFFER_FLAG_END_OF_STREAM); break }
        drain(false)
      }
      drain(true)
      val m = mux; if (started && m != null) m.stop()
    }
    private fun drain(end: Boolean) {
      val e = enc ?: return; val m = mux ?: return
      while (true) {
        val oi = e.dequeueOutputBuffer(bi, if (end) 10000L else 0L)
        if (oi == MediaCodec.INFO_TRY_AGAIN_LATER) { if (!end) return else continue }
        if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = m.addTrack(e.outputFormat); m.start(); started = true; continue }
        if (oi >= 0) {
          val ob = e.getOutputBuffer(oi)
          if (bi.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) bi.size = 0
          if (ob != null && bi.size > 0 && started) { ob.position(bi.offset); ob.limit(bi.offset + bi.size); m.writeSampleData(track, ob, bi) }
          e.releaseOutputBuffer(oi, false)
          if (bi.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
        }
      }
    }
    fun release() {
      try { enc?.stop() } catch (_: Throwable) {}
      try { enc?.release() } catch (_: Throwable) {}
      try { mux?.release() } catch (_: Throwable) {}
    }
  }

  /** Blocking. Like [convert] but writes a compact AAC (.m4a) file; used for the audio track of videos. */
  fun convertAac(c: Context, src: Uri, mode: String, out: File, cancelled: () -> Boolean, onProgress: (Int) -> Unit) {
    val tmp = File(out.parentFile, out.name + ".tmp"); tmp.delete()
    val ex = MediaExtractor()
    var dec: MediaCodec? = null
    var sink: AacSink? = null
    var ok = false
    try {
      ex.setDataSource(c, src, null)
      var track = -1
      for (i in 0 until ex.trackCount) { if (ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; break } }
      if (track < 0) throw IOException("No audio track")
      ex.selectTrack(track)
      val fmt = ex.getTrackFormat(track)
      val mime = fmt.getString(MediaFormat.KEY_MIME) ?: throw IOException("Unknown format")
      val durUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
      var sr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE); var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
      val d = try { MediaCodec.createDecoderByType(mime) } catch (e: Throwable) { throw IOException("this phone cannot decode " + mime.removePrefix("audio/") + " audio (common for AC3 / DTS movie sound)") }
      dec = d
      d.configure(fmt, null, null, 0); d.start()
      val sk = AacSink(tmp); sink = sk
      var eng = Engine(mode, sr)
      val info = MediaCodec.BufferInfo(); var inDone = false; var outDone = false
      val s = FloatArray(16); val o2 = FloatArray(2); var lastPct = -1
      while (!outDone) {
        if (cancelled()) throw IOException("cancelled")
        if (!inDone) {
          val ii = d.dequeueInputBuffer(10000)
          if (ii >= 0) {
            val ib = d.getInputBuffer(ii) ?: throw IOException("Decoder error")
            val sz = ex.readSampleData(ib, 0)
            if (sz < 0) { d.queueInputBuffer(ii, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
            else { d.queueInputBuffer(ii, 0, sz, ex.sampleTime, 0); ex.advance() }
          }
        }
        val oi = d.dequeueOutputBuffer(info, 10000)
        if (oi >= 0) {
          val ob = d.getOutputBuffer(oi)
          if (ob != null && info.size > 0 && ch in 1..16) {
            if (!sk.begun) { if (sr > 48000 || sr < 8000) throw IOException("Unsupported sample rate"); sk.begin(sr) }
            ob.position(info.offset); ob.limit(info.offset + info.size); ob.order(ByteOrder.nativeOrder())
            val sb = ob.asShortBuffer(); val frames = sb.remaining() / ch
            for (f in 0 until frames) {
              for (k in 0 until ch) s[k] = sb.get() / 32768f
              eng.process(s, ch, o2)
              sk.put(o2[0], o2[1])
            }
            if (durUs > 0) { val pct = (info.presentationTimeUs * 100 / durUs).toInt().coerceIn(0, 99); if (pct != lastPct) { lastPct = pct; onProgress(pct) } }
          }
          d.releaseOutputBuffer(oi, false)
          if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
        } else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
          val nf = d.outputFormat
          ch = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
          val nsr = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE)
          if (nsr != sr) { if (sk.begun) throw IOException("Sample rate changed mid-stream"); sr = nsr; eng = Engine(mode, sr) }
        }
      }
      if (!sk.begun) throw IOException("No audio decoded")
      sk.finish()
      ok = true
    } finally {
      try { dec?.stop() } catch (_: Throwable) {}
      try { dec?.release() } catch (_: Throwable) {}
      try { ex.release() } catch (_: Throwable) {}
      sink?.release()
      if (ok) {
        if (!tmp.renameTo(out)) throw IOException("Could not finalize converted audio")
        trim(c, 800L * 1024 * 1024, out)
      } else tmp.delete()
    }
  }
}
