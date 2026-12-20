package com.esdy.hqmediaplayer

import android.content.SharedPreferences
import android.os.Build
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** App-lock PIN: slow salted hash (PBKDF2), never plain text, with growing waiting times after wrong tries. Older formats upgrade on first use. */
object Pin {
  private const val ITER = 60000
  private fun alg() = if (Build.VERSION.SDK_INT >= 26) "PBKDF2WithHmacSHA256" else "PBKDF2WithHmacSHA1"
  private fun pbkdf2(a: String, salt: String, pin: String): String = SecretKeyFactory.getInstance(a).generateSecret(PBEKeySpec(pin.toCharArray(), salt.toByteArray(), ITER, 256)).encoded.joinToString("") { "%02x".format(it) }
  private fun sha(salt: String, pin: String): String = MessageDigest.getInstance("SHA-256").digest((salt + pin).toByteArray()).joinToString("") { "%02x".format(it) }
  fun isSet(p: SharedPreferences) = p.getString("pin_h", null) != null || p.getString("pin", null) != null
  fun set(p: SharedPreferences, pin: String) { val salt = UUID.randomUUID().toString(); val a = alg(); p.edit().remove("pin").putString("pin_h", "v2:$a:$salt:" + pbkdf2(a, salt, pin)).putInt("pin_fail", 0).putLong("pin_until", 0L).apply() }
  fun clear(p: SharedPreferences) { p.edit().remove("pin").remove("pin_h").putInt("pin_fail", 0).putLong("pin_until", 0L).apply() }
  fun lockedMs(p: SharedPreferences): Long = maxOf(0L, p.getLong("pin_until", 0L) - System.currentTimeMillis())
  fun failText(p: SharedPreferences): String { val ms = lockedMs(p); return if (ms > 0) "Too many wrong tries. Wait ${ms / 1000 + 1} seconds." else "Wrong PIN" }
  private fun verify(p: SharedPreferences, pin: String): Boolean { val h = p.getString("pin_h", null)
    if (h != null) { if (h.startsWith("v2:")) { val parts = h.split(":"); return parts.size == 4 && try { pbkdf2(parts[1], parts[2], pin) == parts[3] } catch (e: Exception) { false } }
      val i = h.indexOf(':'); if (i > 0 && sha(h.substring(0, i), pin) == h.substring(i + 1)) { set(p, pin); return true }; return false }
    val old = p.getString("pin", null) ?: return true
    if (old == pin) { set(p, pin); return true }
    return false }
  fun check(p: SharedPreferences, pin: String): Boolean { if (lockedMs(p) > 0) return false
    if (verify(p, pin)) { p.edit().putInt("pin_fail", 0).putLong("pin_until", 0L).apply(); return true }
    val f = p.getInt("pin_fail", 0) + 1; val e = p.edit().putInt("pin_fail", f)
    if (f >= 5) e.putLong("pin_until", System.currentTimeMillis() + minOf(30000L shl minOf(f - 5, 5), 900000L))
    e.apply(); return false }
}
