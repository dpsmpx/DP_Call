// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import android.media.MediaDataSource
import com.dpsmpx.dpcall.archive.SeekableAudio
import java.io.IOException

/** Media framework sees only authenticated bytes; never creates a decrypted file. */
internal class ArchiveMediaSource(private val audio: SeekableAudio) : MediaDataSource() {
    override fun getSize(): Long = audio.size
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int =
        try { audio.readAt(position,buffer,offset,size) }
        catch (e: Exception) { throw IOException("Protected audio unavailable",e) }
    override fun close() = audio.close()
}
