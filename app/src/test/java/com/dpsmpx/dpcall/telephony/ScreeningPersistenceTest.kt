// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.app.Application
import android.content.Context
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import com.dpsmpx.dpcall.archive.LocalScreeningPolicy
import com.dpsmpx.dpcall.archive.ScreeningDataset
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application=Application::class,sdk=[30])
class ScreeningPersistenceTest {
    private val context=RuntimeEnvironment.getApplication()
    @Test fun manualLegacyMigrationDoesNotResurrectOnEdit(){
        val prefs=context.getSharedPreferences("local_call_screening",Context.MODE_PRIVATE)
        assertTrue(prefs.edit().putStringSet("rules",setOf("B:+15550102030")).commit())
        val store=LocalScreeningStore(context)
        assertEquals(LocalScreeningPolicy.Action.BLOCK,store.read()!!.entries["+15550102030"])
        store.update{LocalScreeningPolicy.edit(it,"+15550102030",null)}
        assertTrue(LocalScreeningStore(context).read()!!.entries.isEmpty())
        assertEquals(setOf("B:+15550102030"),prefs.getStringSet("rules",emptySet()))
    }
    @Test fun corruptManualFileDoesNotFallBackOrOverwrite(){
        context.getSharedPreferences("local_call_screening",Context.MODE_PRIVATE).edit()
            .putStringSet("rules",setOf("B:+15550102030")).commit()
        val file=File(context.noBackupFilesDir,"screening-rules.v1")
        val bytes=byteArrayOf(1,2,3)
        file.writeBytes(bytes)
        val store=LocalScreeningStore(context)
        assertNull(store.read())
        assertTrue(runCatching{store.update{it.copy(enabled=false)}}.isFailure)
        assertArrayEquals(bytes,file.readBytes())
    }
    @Test fun explicitDatasetRemovalMasksLegacyAndPreservesManual(){
        val payload="+15550102030\n"
        val legacy="DPCALL-SPAM-1\nsource: Test\nurl: https://example.org/data\nlicense: CC0-1.0\nversion: 1\ncoverage: Test\nattribution: Test\nsha256: "+ScreeningDataset.sha256(payload.toByteArray())+"\n\n"+payload
        context.getSharedPreferences("screening_dataset_v1",Context.MODE_PRIVATE).edit().putString("active",legacy).commit()
        val manual=LocalScreeningStore(context)
        manual.update{LocalScreeningPolicy.edit(it,"+15550102030",LocalScreeningPolicy.Action.BLOCK)}
        val store=ScreeningDatasetStore(context)
        assertNotNull(store.read()!!.active)
        assertEquals(ScreeningDataset.State(),store.remove())
        assertEquals(ScreeningDataset.State(),ScreeningDatasetStore(context).read())
        assertTrue(context.getSharedPreferences("screening_dataset_v1",Context.MODE_PRIVATE).all.isEmpty())
        assertEquals(LocalScreeningPolicy.Action.BLOCK,manual.read()!!.entries["+15550102030"])
    }
    @Test fun corruptDatasetExplicitRemovalCanRecover(){
        File(context.noBackupFilesDir,"screening-dataset.v1").writeBytes(byteArrayOf(1,2,3))
        val store=ScreeningDatasetStore(context)
        assertNull(store.read())
        assertEquals(ScreeningDataset.State(),store.remove())
        assertEquals(ScreeningDataset.State(),store.read())
    }
}
