// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.data

import android.content.Context
import android.net.Uri
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.call.RelaySignaling
import com.dpsmpx.dpcall.carrier.CarrierTransport
import com.dpsmpx.dpcall.telephony.ManagedCallUiBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

/** User-selected SAF documents only. No persisted URI, plaintext staging file, or automatic import. */
internal object BackupManager {
    private val operations = Mutex()

    suspend fun export(context: Context, target: Uri, password: CharArray) {
        try {
            require(target.scheme == "content")
            val app = context.applicationContext
            val file = withContext(Dispatchers.IO) {
                operations.withLock {
                    val contacts = ContactsRepository(app).getAllStrict()
                    val secret = IdentityRepository(app).exportSecret()
                    try {
                        BackupCodec.encrypt(secret, contacts, password)
                    } finally {
                        secret.fill(0)
                    }
                }
            }
            withContext(Dispatchers.IO) {
                val resolver = app.contentResolver
                BackupTransfer.writeAndVerify(file,
                    openOutput = { resolver.openOutputStream(target, "wt") ?: throw IOException("Cannot write backup") },
                    openInput = { resolver.openInputStream(target) ?: throw IOException("Cannot read backup") })
            }
        } finally {
            password.fill('\u0000')
        }
    }

    suspend fun read(context: Context, source: Uri): ByteArray = withContext(Dispatchers.IO) {
        require(source.scheme == "content")
        BackupTransfer.read {
            context.applicationContext.contentResolver.openInputStream(source) ?: throw IOException("Cannot read backup")
        }
    }

    suspend fun inspect(context: Context, file: ByteArray, password: CharArray): BackupReview {
        val app = context.applicationContext
        var opened: BackupContent? = null
        try {
            return withContext(Dispatchers.Default) {
                val content = BackupCodec.decrypt(file, password)
                opened = content
                currentCoroutineContext().ensureActive()
                operations.withLock {
                    val code = IdentityRepository(app).codeForReview()
                    BackupReview(content, code, ContactsRepository(app).getAllStrict(),
                        recovery = IdentityRepository.recoveryRequired.value)
                }
            }
        } catch (failure: Throwable) {
            opened?.keys?.secret?.fill(0)
            throw failure
        } finally {
            password.fill('\u0000')
        }
    }

    private fun requireIdle() {
        if (CallManager.uiState.value.state.isActive || ManagedCallUiBridge.occupiesCallSession()) {
            throw BackupCallException()
        }
    }

    private suspend fun reconnect(app: Context) = withContext(Dispatchers.Main.immediate) {
        try {
            CallManager.onIdentityChanged()
            // Disconnect already restarts relay signaling with the new identity.
            if (CarrierTransport.active) CarrierTransport.disconnect(app) else RelaySignaling.restart(app)
        } catch (e: Exception) {
            throw BackupRestartException(e)
        }
    }

    suspend fun retryUnlock(context: Context) = withContext(Dispatchers.IO) {
        operations.withLock {
            if (!IdentityRepository.recoveryRequired.value) return@withLock
            requireIdle()
            val app = context.applicationContext
            withContext(NonCancellable) {
                IdentityRepository(app).retryUnlock()
                reconnect(app)
            }
        }
    }

    suspend fun restore(context: Context, review: BackupReview, replaceCode: Boolean) {
        val app = context.applicationContext
        val keys = if (replaceCode) review.replacement() else null
        try {
            withContext(Dispatchers.IO) {
                operations.withLock {
                    val identity = IdentityRepository(app)
                    val contacts = ContactsRepository(app)
                    suspend fun checkReady() {
                        requireIdle()
                        if (identity.codeForReview() != review.currentCode ||
                            IdentityRepository.recoveryRequired.value != review.recovery) throw BackupChangedException()
                    }
                    val writeKey = keys?.let {
                        checkReady()
                        identity.prepareReplacement(review, it)
                    }
                    currentCoroutineContext().ensureActive()
                    // Finish a confirmed write or its rollback even if the activity rotates.
                    withContext(NonCancellable) {
                        review.commit(
                            checkReady = ::checkReady,
                            writeContacts = contacts::replaceIfUnchanged,
                            writeIdentity = writeKey
                        )
                        if (writeKey != null) reconnect(app)
                    }
                }
            }
        } finally {
            keys?.secret?.fill(0)
        }
    }
}
