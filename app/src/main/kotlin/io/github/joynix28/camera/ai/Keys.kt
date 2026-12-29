// SPDX-License-Identifier: GPL-3.0-or-later
// From Téléphone (yet-another-dialer), by the same author.
package io.github.joynix28.camera.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Gemini keys typed by the user, ten at most. Encrypted with a key that never leaves the phone's secure hardware, sent to nobody but Google. */
class Keys(ctx: Context) {
    private val sp = ctx.getSharedPreferences("keys", Context.MODE_PRIVATE)
    private val _count = MutableStateFlow(count()); val count: StateFlow<Int> = _count
    private fun slot(i: Int) = "GEMINI.$i"
    private fun count() = (0 until MOST).takeWhile { sp.contains(slot(it)) }.size

    private val secret: SecretKey by lazy {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply { init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()) }.generateKey()
    }

    fun get(i: Int): String? = runCatching { val raw = Base64.decode(sp.getString(slot(i), null) ?: return null, Base64.NO_WRAP); String(Cipher.getInstance(MODE).apply { init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(128, raw, 0, IV)) }.doFinal(raw, IV, raw.size - IV), Charsets.UTF_8) }.getOrNull()
    /** The four last characters, to tell them apart. */
    fun tail(i: Int) = get(i)?.takeLast(4) ?: "?"

    enum class Added { YES, FULL, TWICE, REFUSED }
    fun add(value: String): Added {
        val v = value.trim(); val n = count()
        if (v.length < 20 || v.any { it.isWhitespace() }) return Added.REFUSED; if ((0 until n).any { get(it) == v }) return Added.TWICE; if (n >= MOST) return Added.FULL
        return runCatching { val c = Cipher.getInstance(MODE).apply { init(Cipher.ENCRYPT_MODE, secret) }; sp.edit().putString(slot(n), Base64.encodeToString(c.iv + c.doFinal(v.toByteArray()), Base64.NO_WRAP)).apply(); _count.value = n + 1; Added.YES }.getOrDefault(Added.REFUSED)
    }
    fun remove(i: Int) { val n = count(); if (i !in 0 until n) return; val e = sp.edit(); for (k in i until n - 1) e.putString(slot(k), sp.getString(slot(k + 1), null)); e.remove(slot(n - 1)).apply(); _count.value = n - 1 }

    companion object { const val MOST = 10; private const val ALIAS = "camera-keys"; private const val MODE = "AES/GCM/NoPadding"; private const val IV = 12 }
}
