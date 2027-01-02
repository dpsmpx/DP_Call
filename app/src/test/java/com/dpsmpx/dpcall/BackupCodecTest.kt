package com.dpsmpx.dpcall

import com.dpsmpx.dpcall.data.BackupCodec
import com.dpsmpx.dpcall.data.BackupFormatException
import com.dpsmpx.dpcall.data.BackupLimitException
import com.dpsmpx.dpcall.data.BackupPasswordException
import com.dpsmpx.dpcall.domain.Contact
import com.dpsmpx.dpcall.domain.IdentityGenerator
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupCodecTest {
    // Мало итераций — только чтобы тесты шли быстро; рабочее значение задано в BackupCodec.
    private val fast = 1_000
    private val password = "correct horse".toCharArray()
    private val keys = IdentityGenerator.generate()
    private val contacts = listOf(
        Contact(code = IdentityGenerator.generate().code, name = "Анна", createdAt = 1L),
        Contact(code = IdentityGenerator.generate().code, name = "Boris", createdAt = 2L)
    )

    @Test
    fun roundTripRestoresKeyAndContacts() {
        val file = BackupCodec.encrypt(keys.secret, contacts, password, fast)
        val restored = BackupCodec.decrypt(file, password)
        assertArrayEquals(keys.secret, restored.keys.secret)
        assertEquals(keys.code, restored.keys.code)
        assertEquals(contacts, restored.contacts)
    }

    @Test
    fun favoriteRoundTripAndLegacyDefault(){
        val marked=contacts.mapIndexed{i,row->row.copy(favorite=i==0)}
        assertEquals(marked,BackupCodec.decrypt(BackupCodec.encrypt(keys.secret,marked,password,fast),password).contacts)
        // False is omitted by the existing default JSON encoding, as in old backups.
        assertEquals(contacts,BackupCodec.decrypt(BackupCodec.encrypt(keys.secret,contacts,password,fast),password).contacts)
    }

    @Test
    fun defaultParametersRoundTrip() {
        val restored = BackupCodec.decrypt(BackupCodec.encrypt(keys.secret, emptyList(), password), password)
        assertEquals(keys.code, restored.keys.code)
    }

    @Test
    fun wrongPasswordIsRejected() {
        val file = BackupCodec.encrypt(keys.secret, contacts, password, fast)
        assertThrows(BackupPasswordException::class.java) { BackupCodec.decrypt(file, "wrong password".toCharArray()) }
    }

    @Test
    fun tamperedFileIsRejected() {
        val text = String(BackupCodec.encrypt(keys.secret, contacts, password, fast))
        // Меняем один символ внутри зашифрованных данных.
        val at = text.indexOf("\"data\":\"") + 20
        val tampered = text.substring(0, at) + (if (text[at] == 'A') 'B' else 'A') + text.substring(at + 1)
        assertThrows(BackupPasswordException::class.java) { BackupCodec.decrypt(tampered.toByteArray(), password) }
    }

    @Test
    fun fileHoldsNoPlaintext() {
        val text = String(BackupCodec.encrypt(keys.secret, contacts, password, fast))
        assertFalse(text.contains(contacts[0].code))
        assertFalse(text.contains("Boris"))
    }

    @Test
    fun shortPasswordIsRefused() {
        assertThrows(IllegalArgumentException::class.java) {
            BackupCodec.encrypt(keys.secret, contacts, "short".toCharArray(), fast)
        }
    }

    @Test
    fun foreignFilesAreRejected() {
        for (junk in listOf("", "hello", "{}", "{\"format\":\"other\",\"v\":1,\"iterations\":1,\"salt\":\"\",\"data\":\"\"}")) {
            assertThrows(BackupFormatException::class.java) { BackupCodec.decrypt(junk.toByteArray(), password) }
        }
        assertThrows(BackupFormatException::class.java) {
            BackupCodec.decrypt(ByteArray(BackupCodec.MAX_FILE_BYTES + 1), password)
        }
    }

    @Test
    fun absurdIterationCountIsRejectedBeforeAnyWork() {
        val text = String(BackupCodec.encrypt(keys.secret, contacts, password, fast))
            .replace("\"iterations\":$fast", "\"iterations\":2000000000")
        assertThrows(BackupFormatException::class.java) { BackupCodec.decrypt(text.toByteArray(), password) }
    }

    @Test fun readsFrozenRc6ExportWithFavoritesAndReportsLosses() {
        // Written by the RC6 BackupCodec with disposable test data and its production defaults.
        val file = checkNotNull(javaClass.getResourceAsStream("/rc6-synthetic.json")).use { it.readBytes() }
        val content = BackupCodec.decrypt(file, "rc6-test-only".toCharArray())
        assertEquals("JWVP47TKRZWF0XQPJKFYWV2GPXE8CV5DNPSS3QXVWH4CDJY4EDDG", content.keys.code)
        assertEquals(listOf(
            Contact("19376WWZXG4X1PWRTXA2CXB6WQXTJBP6H5KT8MZJEW5JZ4Z17CDG", "Лена", 8525L, true),
            Contact("LEGACY", "Z".repeat(100), 8527L, false)
        ), content.contacts)
        assertEquals(1, content.skipped)
        assertEquals(1, content.shortenedNames)
    }

    @Test fun rejectsExportsThatWouldLoseContactsOrNames() {
        val first = contacts.first()
        for (unsupported in listOf(
            listOf(first.copy(name = "a".repeat(BackupCodec.MAX_NAME + 1))),
            listOf(first, first.copy(code = first.code.lowercase())),
            List(BackupCodec.MAX_CONTACTS + 1) { first.copy(code = "C$it") },
            List(BackupCodec.MAX_CONTACTS) { first.copy(code = "C$it", name = "я".repeat(100)) }
        )) {
            assertThrows(BackupLimitException::class.java) {
                BackupCodec.encrypt(keys.secret, unsupported, password, fast)
            }
        }
    }
}
