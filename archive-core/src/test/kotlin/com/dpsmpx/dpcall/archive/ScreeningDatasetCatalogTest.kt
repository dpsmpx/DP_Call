// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import com.dpsmpx.dpcall.archive.ScreeningDatasetCatalog.Entry

class ScreeningDatasetCatalogTest {
    private val payload="+15550102030\n"
    private val file=("DPCALL-SPAM-1\nsource: Synthetic test\nurl: https://example.org/data\nlicense: CC0-1.0\nversion: 1\ncoverage: Test\nattribution: Test\nsha256: "+ScreeningDataset.sha256(payload.toByteArray())+"\n\n"+payload).toByteArray()
    private val entry=Entry("a".repeat(40),"test.txt",ScreeningDataset.sha256(file),file.size,"Synthetic test","CC0-1.0","1")
    private fun rejected(action:()->Any?)=assertTrue(runCatching(action).isFailure)
    @Test fun exactPinAccepted(){assertEquals(setOf("+15550102030"),ScreeningDatasetCatalog.verify(entry,file).numbers)}
    @Test fun urlIsImmutableProjectPath(){assertEquals("https://raw.githubusercontent.com/dpsmpx/DP_Call/"+"a".repeat(40)+"/datasets/screening/test.txt",entry.url)}
    @Test fun branchAndTagRefsRejected(){for(ref in listOf("main","v1","a".repeat(39)))rejected{entry.copy(revision=ref)}}
    @Test fun pathTraversalAndArbitraryHostRejected(){for(name in listOf("../x.txt","a/b.txt","https://example.org/x.txt","%2e%2e.txt","a.txt?x"))rejected{entry.copy(filename=name)}}
    @Test fun badDigestRejected(){rejected{entry.copy(sha256="0".repeat(63))}}
    @Test fun sizeBoundRejected(){for(size in listOf(0,ScreeningDataset.MAX_BYTES+1))rejected{entry.copy(bytes=size)}}
    @Test fun wrongSizeRejected(){rejected{ScreeningDatasetCatalog.verify(entry.copy(bytes=file.size+1),file)}}
    @Test fun wrongFullFileHashRejected(){rejected{ScreeningDatasetCatalog.verify(entry.copy(sha256="0".repeat(64)),file)}}
    @Test fun metadataTamperRejectedEvenIfPayloadUnchanged(){
        val changed=file.toString(Charsets.UTF_8).replace("CC0-1.0","CC-BY-4.0").toByteArray()
        rejected{ScreeningDatasetCatalog.verify(entry.copy(bytes=changed.size),changed)}
    }
    @Test fun independentlyPinnedMetadataMustMatch(){
        for(candidate in listOf(entry.copy(source="Other"),entry.copy(license="Other"),entry.copy(version="2")))
            rejected{ScreeningDatasetCatalog.verify(candidate,file)}
    }
    @Test fun badInnerPayloadDigestRejectedEvenWithMatchingOuterPin(){
        val changed=file.toString(Charsets.UTF_8).replace("+15550102030","+15550102031").toByteArray()
        rejected{ScreeningDatasetCatalog.verify(entry.copy(sha256=ScreeningDataset.sha256(changed)),changed)}
    }
    @Test fun noUnreviewedEntriesShipped(){assertTrue(ScreeningDatasetCatalog.approved.isEmpty())}
}
