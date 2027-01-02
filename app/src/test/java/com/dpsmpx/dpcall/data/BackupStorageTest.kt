// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.data

import android.app.Application
import android.net.Uri
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.call.CallUiState
import com.dpsmpx.dpcall.domain.Contact
import com.dpsmpx.dpcall.domain.IdentityGenerator
import com.dpsmpx.dpcall.webrtc.CallState
import javax.crypto.KeyGenerator
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30, 35])
class BackupStorageTest {
    private val app = RuntimeEnvironment.getApplication()
    private val password = "test backup"
    private val incoming = IdentityGenerator.generate()
    private val local = IdentityGenerator.generate()

    // Robolectric reuses the process-wide preferences delegates across test applications.
    @Before @After fun resetStores() = runBlocking {
        app.identityDataStore.edit { it.clear() }
        app.contactsDataStore.edit { it.clear() }
        IdentityRepository.resetCacheForTest()
    }

    private suspend fun seedIdentity(code: String, wrapped: String? = "fixture") {
        app.identityDataStore.edit {
            it[stringPreferencesKey("user_identity")] = code
            if (wrapped != null) it[stringPreferencesKey("identity_secret")] = wrapped
        }
    }

    private suspend fun seedDirectory(json: String) {
        app.contactsDataStore.edit { it[stringPreferencesKey("contacts_list")] = json }
    }

    @Test fun previewLegacyDirectoryWithoutChangesAndAddOnlyMissingContacts() = runBlocking {
        seedIdentity(local.code)
        seedDirectory("""[{"code":"ALPHA","name":"Local","createdAt":1,"favorite":true}]""")
        val dir = ContactsRepository(app)
        val before = listOf(Contact("ALPHA", "Local", 1, true))
        val added = Contact(IdentityGenerator.generate().code, "Added", 2, true)
        val file = BackupCodec.encrypt(incoming.secret,
            listOf(Contact("alpha", "Older", 3), added, Contact(local.code, "Self", 4)), password.toCharArray(), 1000)
        val chars = password.toCharArray()
        BackupManager.inspect(app, file, chars).use { review ->
            assertTrue(chars.all { it.code == 0 })
            assertEquals(before, dir.getAllStrict())
            assertEquals(local.code, review.currentCode)
            assertEquals(incoming.code, review.backupCode)
            assertEquals(1, review.alreadyPresent)
            assertEquals(listOf(added), review.additions(false))
            assertEquals(1, review.skipped(false))
            val idle = CallManager.uiState.value
            try {
                CallManager._uiState.value = CallUiState(state = CallState.RINGING)
                try {
                    BackupManager.restore(app, review, false)
                    fail("Incoming call should prevent changes")
                } catch (_: BackupCallException) { }
                assertEquals(before, dir.getAllStrict())
            } finally {
                CallManager._uiState.value = idle
            }
            BackupManager.restore(app, review, false)
            assertEquals(before + added, dir.getAllStrict())
            assertEquals(local.code, IdentityRepository(app).identityFlow.first()?.value)
            try {
                BackupManager.restore(app, review, false)
                fail("A stale preview should be rejected")
            } catch (_: BackupChangedException) { }
            assertEquals(before + added, dir.getAllStrict())
        }
        BackupManager.inspect(app, file, password.toCharArray()).use { second ->
            assertFalse(second.canApply(false))
            assertEquals(2, second.alreadyPresent)
        }
    }

    @Test fun corruptStoredContactsCannotSilentlyBecomeAnEmptyBackup() = runBlocking {
        seedDirectory("broken")
        val dir = ContactsRepository(app)
        assertTrue(dir.contactsFlow.first().isEmpty())
        val chars = password.toCharArray()
        try {
            BackupManager.export(app, Uri.parse("content://fixture/backup.json"), chars)
            fail("Expected strict directory read")
        } catch (_: kotlinx.serialization.SerializationException) { }
        assertTrue(chars.all { it.code == 0 })
        try {
            dir.replaceIfUnchanged(emptyList(), listOf(Contact("B", "Beta")))
            fail("Corrupt directory was overwritten")
        } catch (_: kotlinx.serialization.SerializationException) { }
        try {
            dir.getAllStrict()
            fail("Original corrupt directory should be retained")
        } catch (_: kotlinx.serialization.SerializationException) { }
    }

    @Test fun wrongPasswordIsClearedAndNoNewIdentityIsGenerated() = runBlocking {
        val file = BackupCodec.encrypt(incoming.secret, emptyList(), password.toCharArray(), 1000)
        val wrong = "incorrect".toCharArray()
        try {
            BackupManager.inspect(app, file, wrong)
            fail("Expected password rejection")
        } catch (_: BackupPasswordException) { }
        assertTrue(wrong.all { it.code == 0 })
        assertNull(IdentityRepository(app).identityFlow.first())
        try {
            IdentityRepository(app).exportSecret()
            fail("Export must not synthesize an account")
        } catch (_: IllegalArgumentException) { }
        assertNull(IdentityRepository(app).identityFlow.first())
    }

    @Test fun unreadableStoredIdentitySurvivesStartupAndSameCodeCanBeRepaired() = runBlocking {
        seedIdentity(local.code)
        val before = app.identityDataStore.data.first()
        val repo = IdentityRepository(app)
        repeat(2) {
            try {
                repo.loadKeys()
                fail("Unreadable identity should require user action")
            } catch (_: IdentityUnavailableException) { }
            assertTrue(IdentityRepository.recoveryRequired.value)
            assertEquals(before, app.identityDataStore.data.first())
        }
        val file = BackupCodec.encrypt(local.secret, emptyList(), password.toCharArray(), 1000)
        BackupManager.inspect(app, file, password.toCharArray()).use { preview ->
            assertFalse(preview.differs)
            assertFalse(preview.canApply(false))
            assertTrue(preview.canApply(true))
            assertEquals(local.code, preview.replacement().code)
        }
        assertEquals(before, app.identityDataStore.data.first())
    }

    @Test fun missingSecretDoesNotTurnAnExistingAccountIntoANewInstall() = runBlocking {
        seedIdentity(local.code, wrapped = null)
        val before = app.identityDataStore.data.first()
        try {
            IdentityRepository(app).getOrCreate()
            fail("Missing key must not generate a different code")
        } catch (_: IdentityUnavailableException) { }
        assertEquals(before, app.identityDataStore.data.first())
        val file = BackupCodec.encrypt(incoming.secret, emptyList(), password.toCharArray(), 1000)
        BackupManager.inspect(app, file, password.toCharArray()).use { preview ->
            assertEquals(local.code, preview.currentCode)
            assertTrue(preview.canApply(true))
            assertTrue(preview.differs)
        }
    }

    // Use the real cipher and preferences with a disposable JVM key instead of AndroidKeyStore.
    @Test fun unlockRetryRecoversTheOriginalCodeWithoutRegeneratingKeys() = runBlocking {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        var locked = false
        var creations = 0
        val repo = IdentityRepository(app) { create ->
            if (create) creations++
            check(!locked)
            key
        }
        val original = repo.loadKeys()
        val before = app.identityDataStore.data.first()
        IdentityRepository.resetCacheForTest()
        locked = true
        try {
            repo.loadKeys()
            fail("Expected a transient key failure")
        } catch (_: IdentityUnavailableException) { }
        assertTrue(IdentityRepository.recoveryRequired.value)
        assertEquals(before, app.identityDataStore.data.first())
        locked = false
        assertEquals(original.code, repo.retryUnlock().code)
        assertFalse(IdentityRepository.recoveryRequired.value)
        assertEquals(before, app.identityDataStore.data.first())
        assertArrayEquals(original.secret, repo.exportSecret())
        assertEquals(1, creations)
    }

    @Test fun confirmedRepairAndReplacementSurviveClearingTheProcessCache() = runBlocking {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val repo = IdentityRepository(app) { key }
        val dir = ContactsRepository(app)
        seedIdentity(local.code, wrapped = null)
        try {
            repo.loadKeys()
            fail("Expected recovery mode")
        } catch (_: IdentityUnavailableException) { }
        val added = Contact("BETA", "Local name", 3, true)
        for (next in listOf(local, incoming)) {
            val file = BackupCodec.encrypt(next.secret, listOf(added), password.toCharArray(), 1000)
            BackupManager.inspect(app, file, password.toCharArray()).use { review ->
                val copy = review.replacement()
                val write = repo.prepareReplacement(review, copy)
                review.commit({}, dir::replaceIfUnchanged, write)
                copy.secret.fill(0)
            }
            assertFalse(IdentityRepository.recoveryRequired.value)
            assertArrayEquals(next.secret, repo.loadKeys().secret)
            IdentityRepository.resetCacheForTest()
            assertEquals(next.code, repo.loadKeys().code)
            assertArrayEquals(next.secret, repo.exportSecret())
            assertEquals(listOf(added), dir.getAllStrict())
        }
    }

    @Test fun failedKeystoreReadbackPreservesStoredIdentityAndContacts() = runBlocking {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val repo = IdentityRepository(app) { create ->
            check(create) { "Keystore became unavailable" }
            key
        }
        seedIdentity(local.code)
        val before = app.identityDataStore.data.first()
        val file = BackupCodec.encrypt(incoming.secret, listOf(Contact("B", "Beta")), password.toCharArray(), 1000)
        BackupManager.inspect(app, file, password.toCharArray()).use { review ->
            assertThrows(IllegalStateException::class.java) { repo.prepareReplacement(review, review.replacement()) }
        }
        assertEquals(before, app.identityDataStore.data.first())
        assertTrue(ContactsRepository(app).getAllStrict().isEmpty())
    }
}
