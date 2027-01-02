// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.data

import com.dpsmpx.dpcall.domain.Contact
import com.dpsmpx.dpcall.domain.IdentityKeys
import java.io.Closeable

internal class BackupChangedException : Exception("The local account or directory changed")
internal class BackupCallException : Exception("Call in progress")
internal class BackupPartialException(cause: Throwable) : Exception("Check imported contacts", cause)
internal class BackupRestartException(cause: Throwable) : Exception("Identity saved, reconnect failed", cause)

/** An in-memory view of one authenticated file and the exact local directory the user reviewed. */
internal class BackupReview(
    content: BackupContent,
    val currentCode: String,
    localContacts: List<Contact>,
    val recovery: Boolean = false
) : Closeable {
    private var keys: IdentityKeys? = content.keys
    val backupCode = content.keys.code
    val differs = !currentCode.equals(backupCode, ignoreCase = true)
    val canReplace = differs || recovery
    val existing = localContacts.toList()
    val shortenedNames = content.shortenedNames
    private val known = existing.mapTo(HashSet()) { it.code.uppercase() }
    private val candidates = content.contacts.filterNot { it.code.uppercase() in known }
    private val contactsOnly = candidates.filterNot { it.code.equals(currentCode, ignoreCase = true) }
    private val switching = candidates.filterNot { it.code.equals(backupCode, ignoreCase = true) }
    private val skippedInFile = content.skipped
    val alreadyPresent = content.contacts.size - candidates.size

    fun additions(replaceCode: Boolean): List<Contact> = if (replaceCode) switching else contactsOnly
    fun skipped(replaceCode: Boolean): Int = skippedInFile + candidates.size - additions(replaceCode).size
    fun canApply(replaceCode: Boolean): Boolean = if (replaceCode) canReplace else contactsOnly.isNotEmpty()

    /** The dialog may be disposed while a confirmed write completes. Never share its secret buffer. */
    @Synchronized fun replacement(): IdentityKeys {
        check(canReplace)
        val current = checkNotNull(keys)
        return IdentityKeys(current.secret.copyOf(), current.public.copyOf())
    }

    @Synchronized override fun close() {
        keys?.secret?.fill(0)
        keys = null
    }
}

/**
 * RC6 keeps contacts and identity in separate DataStores. Only add contacts, then switch the
 * identity last. If the second write fails, never roll back over a newer directory edit.
 */
internal suspend fun BackupReview.commit(
    checkReady: suspend () -> Unit,
    writeContacts: suspend (List<Contact>, List<Contact>) -> Unit,
    writeIdentity: (suspend () -> Unit)?
) {
    val replace = writeIdentity != null
    require(canApply(replace))
    val updated = existing + additions(replace)
    checkReady()
    writeContacts(existing, updated)
    if (writeIdentity == null) return
    try {
        checkReady()
        writeIdentity()
    } catch (e: Exception) {
        if (updated != existing) {
            try {
                writeContacts(updated, existing)
            } catch (rollback: Exception) {
                e.addSuppressed(rollback)
                throw BackupPartialException(e)
            }
        }
        throw e
    }
}
