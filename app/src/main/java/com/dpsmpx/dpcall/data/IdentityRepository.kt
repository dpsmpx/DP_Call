package com.dpsmpx.dpcall.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.dpsmpx.dpcall.domain.Identity
import com.dpsmpx.dpcall.domain.IdentityGenerator
import com.dpsmpx.dpcall.domain.IdentityKeys
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@get:androidx.annotation.VisibleForTesting
internal val Context.identityDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "identity_prefs"
)

internal class IdentityUnavailableException(cause: Throwable? = null) : Exception("Identity is unavailable", cause)

/**
 * Хранит ключи пользователя.
 *
 * Секретный ключ лежит в DataStore зашифрованным ключом из Android Keystore,
 * то есть прочитать его можно только на этом устройстве и только этому приложению.
 * При первом запуске (или после обновления со старого формата кода) создаётся
 * новая пара ключей.
 */
class IdentityRepository internal constructor(
    context: Context,
    private val keyProvider: (create: Boolean) -> SecretKey
) {
    constructor(context: Context) : this(context, ::androidWrappingKey)

    private val context = context.applicationContext
    private val keyIdentity = stringPreferencesKey("user_identity")
    private val keySecret = stringPreferencesKey("identity_secret")

    /** Код пользователя; null, пока ключи не созданы. */
    val identityFlow: Flow<Identity?> = this.context.identityDataStore.data.map { prefs ->
        val code = prefs[keyIdentity]
        if (prefs[keySecret] != null && !code.isNullOrBlank() && code.length == IdentityGenerator.CODE_LENGTH) {
            Identity(code)
        } else {
            null
        }
    }

    suspend fun getOrCreate(): Identity = loadKeys().identity

    /** Never treat a locked Keystore or a missing modern key as a new installation. */
    suspend fun loadKeys(): IdentityKeys = load(retry = false)

    internal suspend fun retryUnlock(): IdentityKeys = load(retry = true)

    private suspend fun load(retry: Boolean): IdentityKeys = mutex.withLock {
        cached?.let { return it }
        if (recovery.value && !retry) throw IdentityUnavailableException()

        try {
            val prefs = context.identityDataStore.data.first()
            val code = prefs[keyIdentity]
            val stored = prefs[keySecret]
            val keys = if (stored != null) {
                val secret = unwrap(Base64.decode(stored, Base64.NO_WRAP))
                try {
                    val existing = checkNotNull(IdentityGenerator.fromSecret(secret))
                    if (code?.length == IdentityGenerator.CODE_LENGTH) check(code == existing.code)
                    existing
                } catch (failure: Throwable) {
                    secret.fill(0)
                    throw failure
                }
            } else {
                check(code?.length != IdentityGenerator.CODE_LENGTH)
                IdentityGenerator.generate()
            }
            if (stored == null || code != keys.code) {
                val wrapped = stored ?: Base64.encodeToString(wrap(keys.secret), Base64.NO_WRAP)
                context.identityDataStore.edit {
                    it[keySecret] = wrapped
                    it[keyIdentity] = keys.code
                }
            }
            cached = keys
            recovery.value = false
            keys
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recovery.value = true
            throw IdentityUnavailableException(e)
        }
    }

    /** Keep the public code visible for comparison even if its secret cannot be opened. */
    internal suspend fun codeForReview(): String = mutex.withLock {
        val prefs = context.identityDataStore.data.first()
        val code = prefs[keyIdentity].orEmpty()
        if (!recovery.value && (code.length != IdentityGenerator.CODE_LENGTH || prefs[keySecret] == null)) {
            throw BackupChangedException()
        }
        code
    }

    /** A backup must never generate a new identity on a failed read. */
    internal suspend fun exportSecret(): ByteArray = mutex.withLock {
        val prefs = context.identityDataStore.data.first()
        val wrapped = requireNotNull(prefs[keySecret])
        val expected = requireNotNull(prefs[keyIdentity])
        val secret = unwrap(Base64.decode(wrapped, Base64.NO_WRAP))
        try {
            check(IdentityGenerator.fromSecret(secret)?.code == expected) { "Stored identity does not match" }
            secret
        } catch (failure: Throwable) {
            secret.fill(0)
            throw failure
        }
    }

    /** Exercise Android Keystore before changing any contacts. The cache owns its own copy. */
    internal fun prepareReplacement(review: BackupReview, keys: IdentityKeys): suspend () -> Unit {
        val encrypted = wrap(keys.secret)
        val checked = unwrap(encrypted)
        try {
            check(checked.contentEquals(keys.secret)) { "Cannot read back the replacement key" }
        } finally {
            checked.fill(0)
        }
        val wrapped = Base64.encodeToString(encrypted, Base64.NO_WRAP)
        return {
            mutex.withLock {
                context.identityDataStore.edit { prefs ->
                    if (prefs[keyIdentity].orEmpty() != review.currentCode || recovery.value != review.recovery ||
                        (prefs[keySecret] == null && !review.recovery)) throw BackupChangedException()
                    prefs[keySecret] = wrapped
                    prefs[keyIdentity] = keys.code
                }
                cached = IdentityKeys(keys.secret.copyOf(), keys.public.copyOf())
                recovery.value = false
            }
        }
    }

    private fun wrap(secret: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider(true))
        return cipher.iv + cipher.doFinal(secret)
    }

    private fun unwrap(blob: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, keyProvider(false), GCMParameterSpec(128, blob, 0, 12))
        return cipher.doFinal(blob, 12, blob.size - 12)
    }

    companion object {
        private const val KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "dpcall_identity_wrap"
        private fun androidWrappingKey(create: Boolean): SecretKey {
            val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
            (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
            check(create) { "Missing identity wrapping key" }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
            generator.init(
                KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            return generator.generateKey()
        }

        private val mutex = Mutex()
        private val recovery = MutableStateFlow(false)
        internal val recoveryRequired = recovery.asStateFlow()

        @Volatile
        private var cached: IdentityKeys? = null

        @androidx.annotation.VisibleForTesting
        internal suspend fun resetCacheForTest() = mutex.withLock {
            cached = null
            recovery.value = false
        }
    }
}
