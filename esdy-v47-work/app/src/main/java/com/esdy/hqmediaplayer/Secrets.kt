package com.esdy.hqmediaplayer

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Keeps API keys and server passwords encrypted with a key that never leaves the phone's secure keystore. Old plain values are encrypted the next time they are read. */
object Secrets {
  private const val ALIAS = "esdy_secrets"
  private fun key(): SecretKey { val ks = KeyStore.getInstance("AndroidKeyStore"); ks.load(null); (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
    val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
    g.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
    return g.generateKey() }
  fun enc(plain: String): String { if (plain.isEmpty()) return ""
    return try { val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key()); "enc:" + Base64.encodeToString(c.iv + c.doFinal(plain.toByteArray()), Base64.NO_WRAP) } catch (e: Throwable) { plain } }
  fun dec(s: String): String { if (!s.startsWith("enc:")) return s
    return try { val b = Base64.decode(s.substring(4), Base64.NO_WRAP); val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12)); String(c.doFinal(b, 12, b.size - 12)) } catch (e: Throwable) { "" } }
  fun get(p: SharedPreferences, k: String): String { val raw = p.getString(k, "") ?: ""
    if (raw.isNotEmpty() && !raw.startsWith("enc:")) { val e = enc(raw); if (e.startsWith("enc:")) p.edit().putString(k, e).apply() }
    return dec(raw) }
  fun put(p: SharedPreferences, k: String, v: String) { p.edit().putString(k, enc(v)).apply() }
}
