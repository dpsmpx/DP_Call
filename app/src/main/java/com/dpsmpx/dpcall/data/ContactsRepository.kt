package com.dpsmpx.dpcall.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.dpsmpx.dpcall.domain.Contact
import com.dpsmpx.dpcall.archive.DirectoryPeer
import com.dpsmpx.dpcall.archive.PhonePeerLink
import com.dpsmpx.dpcall.archive.DirectoryFavorites
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@get:androidx.annotation.VisibleForTesting
internal val Context.contactsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "contacts_prefs"
)

/** Контакт с таким кодом уже существует. */
class DuplicateContactException : IllegalStateException("Duplicate contact")

/**
 * Локальное хранилище контактов.
 * Список сериализуется в JSON и сохраняется в DataStore.
 */
class ContactsRepository(private val context: Context) {

    private val keyContacts = stringPreferencesKey("contacts_list")
    private val json = Json { ignoreUnknownKeys = true }

    val contactsFlow: Flow<List<Contact>> = context.contactsDataStore.data.map { prefs ->
        try {
            decode(prefs[keyContacts])
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** @throws Exception если сохранённый список не читается */
    private fun decode(raw: String?): List<Contact> =
        raw?.let { json.decodeFromString<List<Contact>>(it) } ?: emptyList()

    /**
     * Меняет список. Если сохранённые данные не читаются, правка отменяется:
     * иначе одна запись затёрла бы все контакты, которые ещё можно спасти.
     */
    private suspend fun update(transform: (List<Contact>) -> List<Contact>): Result<Unit> = try {
        context.contactsDataStore.edit { prefs ->
            val current = decode(prefs[keyContacts])
            val updated = transform(current)
            if (updated != current) prefs[keyContacts] = json.encodeToString(updated)
        }
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun getAll(): List<Contact> = contactsFlow.first()

    /** Route authorization must distinguish a corrupt directory from an empty directory. */
    internal suspend fun getAllStrict(): List<Contact> = decode(context.contactsDataStore.data.first()[keyContacts])

    suspend fun add(contact: Contact): Result<Unit> = update { current ->
        if (current.any { it.code.equals(contact.code, ignoreCase = true) }) throw DuplicateContactException()
        current + contact
    }

    /** Check and write in the same DataStore edit, including on compensating writes. */
    internal suspend fun replaceIfUnchanged(expected: List<Contact>, replacement: List<Contact>) {
        update { current ->
            if (current != expected) throw BackupChangedException()
            replacement
        }.getOrThrow()
    }

    suspend fun updateFavorite(expected:DirectoryPeer,favorite:Boolean):Result<Unit> = update{current->
        val snapshots=current.map{DirectoryPeer(PhonePeerLink(it.code,it.createdAt),it.name,it.favorite)}
        val index=DirectoryFavorites.exactPeerIndex(snapshots,expected)
        current.mapIndexed{i,contact->if(i==index)contact.copy(favorite=favorite)else contact}
    }

    suspend fun remove(code: String): Result<Unit> = update { current ->
        current.filterNot { it.code.equals(code, ignoreCase = true) }
    }

    suspend fun updateName(code: String, newName: String): Result<Unit> = update { current ->
        current.map { if (it.code.equals(code, ignoreCase = true)) it.copy(name = newName) else it }
    }
}
