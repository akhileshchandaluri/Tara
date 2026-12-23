package dev.tara.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Holds the one secret Tara may be given: a model provider's key. It is sealed with a key that never leaves the
 * phone's secure hardware, it is left out of backups, and nothing ever writes it to a log.
 */
class Vault(context: Context) {
    private val box = context.getSharedPreferences("vault", Context.MODE_PRIVATE)

    val filled get() = box.contains("k2")
    /** Opened once per start. Unsealing takes the secure hardware a moment that would otherwise be added to every request. */
    @Volatile private var opened: String? = null

    fun put(secret: String?) {
        opened = null
        if (secret.isNullOrBlank()) { box.edit().remove("k2").remove("k").apply(); return }
        val c = Cipher.getInstance(MODE).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = c.doFinal(secret.trim().toByteArray())
        box.edit().putString("k2", b64(c.iv) + "." + b64(sealed)).remove("k").apply()
    }

    fun get(): String? = opened ?: open("k2")?.also { opened = it }

    /** The FreeAI key a 0.4 owner may have saved, under the same hardware key. */
    fun old(): String? = open("k")

    private fun open(name: String): String? = try {
        box.getString(name, null)?.split('.')?.takeIf { it.size == 2 }?.let { (iv, body) ->
            Cipher.getInstance(MODE).run { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP))); String(doFinal(Base64.decode(body, Base64.NO_WRAP))) }
        }
    } catch (e: Exception) { Log.w("Tara", "The saved key could not be opened: ${e.javaClass.simpleName}"); null }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)

    private companion object { const val ALIAS = "tara"; const val MODE = "AES/GCM/NoPadding" }
}
