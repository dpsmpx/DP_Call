// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.data

import com.dpsmpx.dpcall.domain.Contact
import com.dpsmpx.dpcall.domain.IdentityKeys
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class BackupReviewTest {
    private val saved = Contact("Alpha", "Current", 1, favorite = true)
    private val added = Contact("Beta", "New", 4)
    private val keys = IdentityKeys(ByteArray(32) { 4 }, ByteArray(32) { 3 })
    private val existing = listOf(saved)
    private val content = BackupContent(keys, listOf(saved.copy(code = "ALPHA", name = "Old", favorite = false), added))
    private fun review() = BackupReview(content, "current-code", existing)

    @Test fun checkingAndClosingDoNotAlterDirectoryAndDiscardThePendingSecret() {
        val preview = review()
        assertTrue(preview.differs)
        assertEquals(1, preview.alreadyPresent)
        assertEquals(listOf(added), preview.additions(false))
        val confirmed = preview.replacement()
        preview.close()
        assertArrayEquals(ByteArray(32), keys.secret)
        assertArrayEquals(ByteArray(32) { 4 }, confirmed.secret)
        assertThrows(IllegalStateException::class.java) { preview.replacement() }
    }

    @Test fun sameCodeHasNoReplacementAndRepeatedRestoreIsANoOp() {
        val preview = BackupReview(content, keys.code, listOf(saved, added))
        assertFalse(preview.differs)
        assertFalse(preview.canApply(true))
        assertFalse(preview.canApply(false))
        assertThrows(IllegalStateException::class.java) { preview.replacement() }
    }

    @Test fun countsFollowTheChosenIdentityAndNeverAddSelf() {
        val old = Contact("current-code", "old code", 5)
        val new = Contact(keys.code, "file code", 6)
        val preview = BackupReview(BackupContent(keys, listOf(old, new), skipped = 2), old.code, existing)
        assertEquals(listOf(new), preview.additions(false))
        assertEquals(listOf(old), preview.additions(true))
        assertEquals(3, preview.skipped(false))
        assertEquals(3, preview.skipped(true))
    }

    @Test fun contactsOnlyPreservesLocalNamesAndFavorites() = runBlocking {
        var current = existing
        review().commit({}, { expected, next -> assertEquals(expected, current); current = next }, null)
        assertEquals(listOf(saved, added), current)
    }

    @Test fun identityIsAlwaysLastEvenForEmptyContactSet() = runBlocking {
        val preview = BackupReview(BackupContent(keys, emptyList()), "current-code", existing)
        assertFalse(preview.canApply(false))
        assertTrue(preview.canApply(true))
        val events = mutableListOf<String>()
        preview.commit({ events += "guard" }, { from, to ->
            assertEquals(existing, from)
            assertEquals(existing, to)
            events += "contacts"
        }, { events += "identity" })
        assertEquals(listOf("guard", "contacts", "guard", "identity"), events)
    }

    @Test fun failedDirectoryWriteLeavesTheCodeAlone() {
        var replaced = false
        assertThrows(IOException::class.java) {
            runBlocking { review().commit({}, { _, _ -> throw IOException("full") }, { replaced = true }) }
        }
        assertFalse(replaced)
    }

    @Test fun failedIdentityWriteCompensatesOnlyTheReviewedAdditions() {
        var current = existing
        assertThrows(IOException::class.java) {
            runBlocking {
                review().commit({}, { expected, next ->
                    assertEquals(current, expected)
                    current = next
                }, {
                    assertEquals(listOf(saved, added), current)
                    throw IOException("identity write failed")
                })
            }
        }
        assertEquals(existing, current)
    }

    @Test fun incomingCallBetweenWritesDoesNotChangeTheCode() {
        var current = existing
        var checks = 0
        assertThrows(BackupCallException::class.java) {
            runBlocking {
                review().commit({ if (++checks > 1) throw BackupCallException() },
                    { _, next -> current = next }, { fail("Unexpected identity replacement") })
            }
        }
        assertEquals(existing, current)
    }

    @Test fun concurrentEditDuringRollbackIsPreservedAndReported() {
        val edited = added.copy(name = "Changed locally")
        var current = existing
        assertThrows(BackupPartialException::class.java) {
            runBlocking {
                review().commit({}, { expected, next ->
                    if (current != expected) throw BackupChangedException()
                    current = next
                }, {
                    current = listOf(saved, edited)
                    throw IOException("identity write failed")
                })
            }
        }
        assertEquals(listOf(saved, edited), current)
    }
}
