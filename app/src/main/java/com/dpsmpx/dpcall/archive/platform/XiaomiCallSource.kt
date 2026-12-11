// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import com.dpsmpx.dpcall.archive.AudioSource
import com.dpsmpx.dpcall.archive.ImportPolicy
import java.io.IOException
import java.util.concurrent.CancellationException

/** User selects the call_rec folder via ACTION_OPEN_DOCUMENT_TREE.
 * No raw /storage access, broad storage permission or automatic deletion.
 * Enumeration is read-only and must run off the UI thread after authorization. */
class XiaomiCallSource(private val resolver: ContentResolver) {
    companion object {
        const val EXPECTED_FOLDER = "/storage/emulated/0/MIUI/sound_recorder/call_rec"
        const val PROFILE = "Redmi Note 13 4G / HyperOS 2.0.213.0 Global / MP3"
    }

    fun persistReadGrant(tree: Uri, returnedFlags: Int) {
        require(DocumentsContract.isTreeUri(tree))
        require(returnedFlags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    fun scan(tree: Uri,cancelled:()->Boolean={false}): List<AudioSource> {
        fun checkCancelled(){if(cancelled())throw CancellationException("Scan cancelled")}
        checkCancelled()
        require(DocumentsContract.isTreeUri(tree))
        val parent = DocumentsContract.getTreeDocumentId(tree)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
        val fields = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_FLAGS
        )
        return resolver.query(children, fields, null, null, null)?.use { rows ->
            buildList {
                val seen=HashSet<String>()
                var visited=0
                while (rows.moveToNext()) {
                    checkCancelled()
                    if(++visited>20_000)throw IOException("Source directory exceeds scan limit")
                    val id = rows.getString(0) ?: continue
                    if(!seen.add(id))continue
                    val name = rows.getString(1) ?: continue
                    val mime = rows.getString(2)
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR ||
                        rows.getInt(5) and DocumentsContract.Document.FLAG_VIRTUAL_DOCUMENT != 0 ||
                        ImportPolicy.rejection(name) != null) continue
                    val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                    val size = if (rows.isNull(3)) null else rows.getLong(3).takeIf { it >= 0 }
                    val modified = if (rows.isNull(4)) null else rows.getLong(4).takeIf { it > 0 }
                    add(AudioSource(name, size, modified) {
                        resolver.openInputStream(uri) ?: throw IOException("Audio document unavailable")
                    })
                }
                checkCancelled()
            }
        } ?: throw IOException("Selected source unavailable")
    }
}
