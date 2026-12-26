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

/** Encrypts app secrets with an Android Keystore AES-GCM key. Encryption failures never fall back to plaintext. */
object Secrets {
  private const val ALIAS = "esdy_secrets"

  private fun key(): SecretKey {
    val ks = KeyStore.getInstance("AndroidKeyStore")
    ks.load(null)
    (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
    val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
    g.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
      .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
      .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
      .setKeySize(256)
      .build())
    return g.generateKey()
  }

  fun enc(plain: String): String {
    if (plain.isEmpty()) return ""
    val c = Cipher.getInstance("AES/GCM/NoPadding")
    c.init(Cipher.ENCRYPT_MODE, key())
    return "enc:" + Base64.encodeToString(c.iv + c.doFinal(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
  }

  fun dec(value: String): String {
    if (value.isEmpty()) return ""
    if (!value.startsWith("enc:")) return value
    return try {
      val b = Base64.decode(value.substring(4), Base64.NO_WRAP)
      require(b.size > 12) { "Invalid encrypted secret" }
      val c = Cipher.getInstance("AES/GCM/NoPadding")
      c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12))
      String(c.doFinal(b, 12, b.size - 12), Charsets.UTF_8)
    } catch (_: Exception) { "" }
  }

  /** Reads legacy plaintext once, encrypts it in place, and fails closed if migration cannot be completed. */
  fun get(p: SharedPreferences, k: String): String {
    val raw = p.getString(k, "") ?: ""
    if (raw.isEmpty() || raw.startsWith("enc:")) return dec(raw)
    return try {
      val encrypted = enc(raw)
      if (p.edit().putString(k, encrypted).commit()) raw else ""
    } catch (_: Exception) { "" }
  }

  /** Returns false instead of ever persisting plaintext when Keystore encryption fails. */
  fun put(p: SharedPreferences, k: String, value: String): Boolean {
    return try {
      val encrypted = enc(value)
      p.edit().putString(k, encrypted).commit()
    } catch (_: Exception) { false }
  }
}
