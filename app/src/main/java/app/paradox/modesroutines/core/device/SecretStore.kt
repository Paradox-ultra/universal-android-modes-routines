package app.paradox.modesroutines.core.device

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores API tokens for HTTP actions encrypted with an Android Keystore AES-GCM key.
 * Values never appear in routine JSON; routines reference them as {{secret:name}} and they are never exported.
 */
class SecretStore(context: Context) {
    private val prefs = context.getSharedPreferences("secrets", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build())
        return gen.generateKey()
    }

    /** Names of HTTP secrets (secret variables are listed separately). */
    fun names(): List<String> = prefs.all.keys.filter { !it.startsWith(VAR_PREFIX) && !it.startsWith(ACTION_PREFIX) }.sorted()

    fun actionSecretNames(): List<String> = prefs.all.keys.filter { it.startsWith(ACTION_PREFIX) }

    fun secretVariableNames(): List<String> = prefs.all.keys.filter { it.startsWith(VAR_PREFIX) }.map { it.removePrefix(VAR_PREFIX) }.sorted()

    /** Decrypted values, used only to mask them in history; never logged. */
    fun allValues(): List<String> = prefs.all.keys.mapNotNull { get(it) }

    fun put(name: String, value: String) {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val data = c.iv + c.doFinal(value.toByteArray())
        prefs.edit().putString(name, Base64.encodeToString(data, Base64.NO_WRAP)).apply()
    }

    fun get(name: String): String? = runCatching {
        val data = Base64.decode(prefs.getString(name, null) ?: return null, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, 12)) }
        String(c.doFinal(data, 12, data.size - 12))
    }.getOrNull()

    fun delete(name: String) = prefs.edit().remove(name).apply()

    /** Replaces {{secret:name}} placeholders. Returns null + missing name if a secret is unknown. */
    fun resolve(text: String): Pair<String?, String?> {
        var missing: String? = null
        val out = PLACEHOLDER.replace(text) { m ->
            get(m.groupValues[1]) ?: run { missing = m.groupValues[1]; "" }
        }
        return if (missing != null) null to missing else out to null
    }

    companion object {
        private const val ALIAS = "uamr_secret_key"
        const val VAR_PREFIX = "var."
        /** Values typed into "Set secret variable" actions. */
        const val ACTION_PREFIX = "act-"
        val PLACEHOLDER = Regex("""\{\{secret:([A-Za-z0-9_.-]+)\}\}""")
    }
}
