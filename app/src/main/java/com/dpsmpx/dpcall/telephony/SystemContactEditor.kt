// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import com.dpsmpx.dpcall.archive.SystemContactEditorPolicy
import com.dpsmpx.dpcall.archive.SystemContactEditorPolicy.Draft

/** Use Android's contact editor for account selection, read-only and conflict handling.
 * The app does not directly write Contacts Provider, forward P2P keys, or assume save success. */
internal object SystemContactEditor {
    fun create(draft: Draft? = null): Intent? {
        val checked = if (draft != null) SystemContactEditorPolicy.draft(draft.name,draft.number) ?: return null else null
        return Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI).apply {
            checked?.let {
                if (it.name.isNotEmpty()) putExtra(ContactsContract.Intents.Insert.NAME,it.name)
                putExtra(ContactsContract.Intents.Insert.PHONE,it.number)
            }
        }
    }
    fun validSelection(uri: Uri): Boolean =
        uri.isHierarchical && SystemContactEditorPolicy.contactUri(uri.scheme,uri.authority,uri.pathSegments,
            uri.encodedQuery != null || uri.encodedFragment != null)
    fun edit(uri: Uri): Intent? {
        if (!validSelection(uri)) return null
        return Intent(Intent.ACTION_EDIT).setDataAndType(uri,ContactsContract.Contacts.CONTENT_ITEM_TYPE)
    }
}
