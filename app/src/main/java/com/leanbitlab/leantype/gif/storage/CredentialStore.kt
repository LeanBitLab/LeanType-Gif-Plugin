package com.leanbitlab.leantype.gif.storage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.KeyStore
import java.security.KeyStoreException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class CredentialStore(private val context: Context) {
    companion object {
        private const val TAG = "CredentialStore"
        private const val KEY_ALIAS = "leantype_gif_creds"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private val MAGIC = byteArrayOf('L'.code.toByte(), 'T'.code.toByte(), 'G'.code.toByte(), '1'.code.toByte())
        private const val IV_LENGTH = 12
        private const val GCM_TAG_LENGTH = 128
    }

    private val file = File(context.noBackupFilesDir, "credentials.enc")
    private val lock = Any()
    private val memoryCache = mutableMapOf<String, String>()
    private var loaded = false // guarded by lock
    private val warmDeferred = CompletableDeferred<Boolean>()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    init {
        scope.launch {
            warmUp()
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        if (ks.containsAlias(KEY_ALIAS)) {
            val entry = ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
            if (entry != null) return entry.secretKey
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(false)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun resetStorage() {
        try {
            file.delete()
            memoryCache.clear()
            KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }.deleteEntry(KEY_ALIAS)
            Log.w(TAG, "Credential storage reset")
        } catch (e: Exception) {
            Log.e(TAG, "Error resetting storage", e)
        }
    }

    private fun warmUp() {
        try {
            synchronized(lock) { loadIfNeeded() }
        } finally {
            warmDeferred.complete(true)
        }
    }

    /** Call with [lock] held. False if the saved keys can't be read now, the next call tries again. */
    private fun loadIfNeeded(): Boolean {
        if (!loaded) loaded = load()
        return loaded
    }

    /** Only deletes a file that can never be read again: the Keystore also fails for a moment, e.g. after an update. */
    private fun load(): Boolean {
        if (!file.exists() || file.length() < MAGIC.size + IV_LENGTH) return true
        try {
            val bytes = file.readBytes()
            if (!bytes.copyOf(MAGIC.size).contentEquals(MAGIC)) {
                resetStorage()
                return true
            }
            val iv = bytes.copyOfRange(MAGIC.size, MAGIC.size + IV_LENGTH)
            val ciphertext = bytes.copyOfRange(MAGIC.size + IV_LENGTH, bytes.size)

            // a new key could not read the file, so none is created here
            val key = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }.getKey(KEY_ALIAS, null) as? SecretKey
                ?: throw KeyStoreException("Key not available")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH, iv))
            val json = JSONObject(String(cipher.doFinal(ciphertext), Charsets.UTF_8))
            memoryCache.clear()
            for (k in json.keys()) memoryCache[k] = json.getString(k)
            return true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read credentials", e)
            val broken = e is AEADBadTagException || e is KeyPermanentlyInvalidatedException || e is JSONException
            if (broken) resetStorage()
            return broken
        }
    }

    suspend fun awaitWarm(timeoutMs: Long = 2000L): Boolean {
        withTimeoutOrNull(timeoutMs) { warmDeferred.await() } ?: return false
        return synchronized(lock) { loadIfNeeded() }
    }

    fun get(providerId: String, field: String): String? {
        synchronized(lock) {
            return memoryCache["$providerId:$field"]
        }
    }

    fun has(providerId: String): Boolean {
        synchronized(lock) {
            return memoryCache.keys.any { it.startsWith("$providerId:") }
        }
    }

    fun set(providerId: String, field: String, value: String): Boolean {
        synchronized(lock) {
            val readable = loadIfNeeded()
            val updated = HashMap(memoryCache)
            updated["$providerId:$field"] = value
            var ok = persist(updated)
            if (!ok && !readable) {
                // neither reading nor writing works with the old key: start over, or no key could ever be saved again
                resetStorage()
                ok = persist(updated)
            }
            if (ok) {
                loaded = true
                memoryCache["$providerId:$field"] = value
            }
            return ok
        }
    }

    fun clear(providerId: String): Boolean {
        synchronized(lock) {
            if (!loadIfNeeded()) {
                resetStorage()
                return loadIfNeeded()
            }
            val updated = HashMap(memoryCache)
            val toRemove = updated.keys.filter { it.startsWith("$providerId:") }
            toRemove.forEach { updated.remove(it) }
            val ok = persist(updated)
            if (ok) {
                toRemove.forEach { memoryCache.remove(it) }
            }
            return ok
        }
    }

    private fun persist(map: Map<String, String>): Boolean {
        return try {
            val json = JSONObject(map).toString()
            val key = getOrCreateKey()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(json.toByteArray(Charsets.UTF_8))

            val tmpFile = File.createTempFile("creds", ".tmp", context.noBackupFilesDir)
            FileOutputStream(tmpFile).use { fos ->
                fos.write(MAGIC)
                fos.write(iv)
                fos.write(ciphertext)
                fos.fd.sync()
            }
            if (file.exists()) {
                file.delete()
            }
            val renamed = tmpFile.renameTo(file)
            if (!renamed) {
                tmpFile.copyTo(file, overwrite = true)
                tmpFile.delete()
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to persist credentials", e)
            false
        }
    }
}
