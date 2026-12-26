package com.esdy.hqmediaplayer

import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.Executors

/**
 * Phone-wide ad / tracker blocker. It is a local VPN that carries only DNS lookups (route 10.77.0.1/32): blocked domains get
 * an empty answer, everything else is forwarded to the chosen DNS provider (encrypted with DNS-over-HTTPS by default).
 * All other traffic keeps using the normal connection. It does not hide your IP address or change your location.
 */
class ShieldService : VpnService() {
  private var tun: ParcelFileDescriptor? = null
  private var out: FileOutputStream? = null
  private val lock = Any()
  @Volatile private var runFlag = false
  private val pool = Executors.newFixedThreadPool(8)

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP) { stopShield(); return START_NOT_STICKY }
    startShield()
    return START_STICKY
  }
  override fun onRevoke() { stopShield() }
  override fun onDestroy() { stopShield(); pool.shutdownNow(); super.onDestroy() }

  private fun startShield() {
    if (runFlag) return
    Shield.ensureLoaded(this)
    val t = Builder().setSession("ESDY Shield").setMtu(1500).addAddress(CLIENT, 32).addDnsServer(DNS).addRoute(DNS, 32).establish()
    if (t == null) { stopSelf(); return }
    tun = t; out = FileOutputStream(t.fileDescriptor)
    runFlag = true; Shield.running = true; Shield.blocked.set(0); Shield.total.set(0)
    val input = FileInputStream(t.fileDescriptor)
    Thread { readLoop(input) }.start()
  }

  private fun stopShield() {
    runFlag = false; Shield.running = false
    try { tun?.close() } catch (_: Exception) {}
    tun = null; out = null
    stopSelf()
  }

  private fun readLoop(input: FileInputStream) {
    val buf = ByteArray(32767)
    try {
      while (runFlag) {
        val n = input.read(buf)
        if (n < 0) break
        if (n > 0) handle(buf.copyOf(n))
      }
    } catch (_: IOException) {}
    if (runFlag) stopShield()
  }

  private fun handle(p: ByteArray) {
    if (p.size < 28 || (p[0].toInt() ushr 4) != 4 || p[9].toInt() != 17) return
    val ihl = (p[0].toInt() and 0x0F) * 4
    if (p.size < ihl + 8) return
    if ((p[16].toInt() and 0xFF) != 10 || (p[17].toInt() and 0xFF) != 77 || p[18].toInt() != 0 || p[19].toInt() != 1) return
    val srcPort = ((p[ihl].toInt() and 0xFF) shl 8) or (p[ihl + 1].toInt() and 0xFF)
    val dstPort = ((p[ihl + 2].toInt() and 0xFF) shl 8) or (p[ihl + 3].toInt() and 0xFF)
    if (dstPort != 53) return
    val udpLen = ((p[ihl + 4].toInt() and 0xFF) shl 8) or (p[ihl + 5].toInt() and 0xFF)
    val dnsLen = minOf(udpLen - 8, p.size - ihl - 8)
    if (dnsLen < 12) return
    val dns = p.copyOfRange(ihl + 8, ihl + 8 + dnsLen)
    try { pool.execute { try { answer(p, srcPort, dns) } catch (_: Exception) {} } } catch (_: Exception) {}
  }

  private fun answer(req: ByteArray, srcPort: Int, q: ByteArray) {
    Shield.total.incrementAndGet()
    val parsed = parseQuestion(q)
    val resp: ByteArray? = if (parsed != null && Shield.isBlocked(parsed.first)) {
      Shield.blocked.incrementAndGet(); blockedReply(q, parsed.second, parsed.third)
    } else forward(q)
    if (resp != null) writePacket(buildPacket(req, srcPort, resp))
  }

  /** Returns (domain, query type, end offset of the question) or null if the message can't be parsed. */
  private fun parseQuestion(q: ByteArray): Triple<String, Int, Int>? {
    var i = 12; val sb = StringBuilder()
    while (i < q.size) {
      val len = q[i].toInt() and 0xFF
      if (len == 0) { i++; break }
      if (len >= 0xC0 || i + len + 1 > q.size) return null
      if (sb.isNotEmpty()) sb.append('.')
      sb.append(String(q, i + 1, len, Charsets.ISO_8859_1)); i += len + 1
    }
    if (sb.isEmpty() || i + 4 > q.size) return null
    return Triple(sb.toString(), ((q[i].toInt() and 0xFF) shl 8) or (q[i + 1].toInt() and 0xFF), i + 4)
  }

  /** A/AAAA queries get 0.0.0.0 / ::, every other type gets "no such domain". */
  private fun blockedReply(q: ByteArray, qtype: Int, qEnd: Int): ByteArray {
    val ip = qtype == 1 || qtype == 28
    val h = q.copyOf(qEnd)
    h[2] = (0x80 or (q[2].toInt() and 0x01)).toByte()
    h[3] = (if (ip) 0x80 else 0x83).toByte()
    h[4] = 0; h[5] = 1; h[6] = 0; h[7] = (if (ip) 1 else 0).toByte(); h[8] = 0; h[9] = 0; h[10] = 0; h[11] = 0
    val o = ByteArrayOutputStream(); o.write(h)
    if (ip) {
      val rl = if (qtype == 1) 4 else 16
      o.write(byteArrayOf(0xC0.toByte(), 0x0C)); o.write(byteArrayOf(0, qtype.toByte())); o.write(byteArrayOf(0, 1))
      o.write(byteArrayOf(0, 0, 0, 60)); o.write(byteArrayOf(0, rl.toByte())); o.write(ByteArray(rl))
    }
    return o.toByteArray()
  }

  private fun forward(q: ByteArray): ByteArray? {
    val up = Shield.upstream(this)
    if (Shield.doh(this)) {
      // Never downgrade an enabled encrypted-DNS setting to plaintext UDP on failure.
      return try { queryDoh(q, up) } catch (_: Exception) { null }
    }
    return try { queryUdp(q, up) } catch (_: Exception) { null }
  }

  private fun queryDoh(q: ByteArray, up: String): ByteArray {
    val c = URL("https://$up/dns-query").openConnection() as HttpURLConnection
    try {
      c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 4000; c.readTimeout = 5000
      c.setRequestProperty("Content-Type", "application/dns-message"); c.setRequestProperty("Accept", "application/dns-message")
      c.outputStream.use { it.write(q) }
      if (c.responseCode != 200) throw IOException("DoH ${c.responseCode}")
      return c.inputStream.use { it.readBytes() }
    } finally { c.disconnect() }
  }

  private fun queryUdp(q: ByteArray, up: String): ByteArray = DatagramSocket().use { s ->
    protect(s); s.soTimeout = 4000
    s.send(DatagramPacket(q, q.size, InetAddress.getByName(up), 53))
    val buf = ByteArray(4096); val r = DatagramPacket(buf, buf.size); s.receive(r)
    buf.copyOf(r.length)
  }

  /** Wraps a DNS answer in an IPv4/UDP packet addressed back to the app that asked. */
  private fun buildPacket(req: ByteArray, reqSrcPort: Int, dns: ByteArray): ByteArray {
    val udpLen = 8 + dns.size; val total = 20 + udpLen
    val p = ByteArray(total)
    p[0] = 0x45; p[2] = (total ushr 8).toByte(); p[3] = total.toByte(); p[8] = 64; p[9] = 17
    System.arraycopy(req, 16, p, 12, 4); System.arraycopy(req, 12, p, 16, 4)
    val ck = checksum(p, 20); p[10] = (ck ushr 8).toByte(); p[11] = ck.toByte()
    p[20] = 0; p[21] = 53; p[22] = (reqSrcPort ushr 8).toByte(); p[23] = reqSrcPort.toByte()
    p[24] = (udpLen ushr 8).toByte(); p[25] = udpLen.toByte()
    System.arraycopy(dns, 0, p, 28, dns.size)
    return p
  }

  private fun checksum(b: ByteArray, len: Int): Int {
    var sum = 0L; var i = 0
    while (i < len) { sum += ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF); i += 2 }
    while ((sum ushr 16) != 0L) sum = (sum and 0xFFFF) + (sum ushr 16)
    return (sum.inv() and 0xFFFF).toInt()
  }

  private fun writePacket(p: ByteArray) { synchronized(lock) { try { out?.write(p) } catch (_: IOException) {} } }

  companion object {
    const val ACTION_STOP = "com.esdy.hqmediaplayer.SHIELD_STOP"
    private const val DNS = "10.77.0.1"
    private const val CLIENT = "10.77.0.2"
  }
}
