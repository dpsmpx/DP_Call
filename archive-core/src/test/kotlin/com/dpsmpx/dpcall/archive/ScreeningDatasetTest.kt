// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import com.dpsmpx.dpcall.archive.ScreeningDataset.State
import com.dpsmpx.dpcall.archive.LocalScreeningPolicy.Rules
import com.dpsmpx.dpcall.archive.LocalScreeningPolicy.Action

class ScreeningDatasetTest {
    private val n="+15550102030"
    private val m="+15550102031"
    private fun file(payload:String="$n\n",version:String="1",url:String="https://example.org/data",hash:String=ScreeningDataset.sha256(payload.toByteArray())) =
        "DPCALL-SPAM-1\nsource: Test\nurl: $url\nlicense: CC0-1.0\nversion: $version\ncoverage: Test region\nattribution: Test author\nsha256: $hash\n\n$payload"
    private fun parse(text:String=file())=ScreeningDataset.parse(text.toByteArray())
    private fun invalid(text:String)=assertTrue(runCatching{parse(text)}.isFailure)
    @Test fun exactVerifiedPayload(){assertEquals(setOf(n),parse().numbers)}
    @Test fun tamperedPayloadRejected(){invalid(file().replace(n,m))}
    @Test fun malformedMetadataRejected(){invalid(file().replace("license: CC0-1.0","license: "))}
    @Test fun unsafeSourceRejected(){for(url in listOf("http://example.org","https://u:p@example.org","file:///tmp/x"))invalid(file(url=url))}
    @Test fun duplicateAndNoncanonicalNumbersRejected(){for(payload in listOf("$n\n$n\n","15550102030\n","+1 5550102030\n","112\n","*100#\n",""))invalid(file(payload))}
    @Test fun invalidUtf8Rejected(){assertTrue(runCatching{ScreeningDataset.parse(byteArrayOf(0xc3.toByte(),0x28))}.isFailure)}
    @Test fun sizeBound(){assertTrue(runCatching{ScreeningDataset.parse(ByteArray(ScreeningDataset.MAX_BYTES+1))}.isFailure)}
    @Test fun installInactiveAndRetainsPrevious(){
        val old=parse();val next=parse(file("$m\n","2"))
        val before=State(old,null,true);val after=ScreeningDataset.install(before,before,next)
        assertEquals(old,after.previous);assertEquals(next,after.active);assertFalse(after.enabled)
    }
    @Test fun staleInstallRejected(){val candidate=parse();assertTrue(runCatching{ScreeningDataset.install(State(candidate),State(),candidate)}.isFailure)}
    @Test fun identicalPayloadNotReinstalled(){val candidate=parse();val current=State(candidate);assertTrue(runCatching{ScreeningDataset.install(current,current,candidate)}.isFailure)}
    @Test fun forgedCandidateRejected(){val candidate=parse().copy(numbers=setOf(m));assertTrue(runCatching{ScreeningDataset.install(State(),State(),candidate)}.isFailure)}
    @Test fun rollbackInactive(){val old=parse();val next=parse(file("$m\n","2"));val restored=ScreeningDataset.rollback(State(next,old,true));assertEquals(old,restored.active);assertFalse(restored.enabled)}
    @Test fun requiresInstalledSnapshotToEnable(){assertTrue(runCatching{ScreeningDataset.enable(State(),true)}.isFailure)}
    @Test fun manualAllowOverridesDatasetAndManualBlockWorksWithoutIt(){
        val dataset=State(parse(),null,true)
        assertFalse(ScreeningDataset.blocks(Rules(true,mapOf(n to Action.ALLOW)),dataset,true,true,true,n,false))
        assertTrue(ScreeningDataset.blocks(Rules(true,mapOf(n to Action.BLOCK)),null,true,true,true,n,false))
        assertTrue(ScreeningDataset.blocks(Rules(true),dataset,true,true,true,n,false))
        assertFalse(ScreeningDataset.blocks(Rules(true),dataset,true,true,true,m,false))
    }
    @Test fun preservesAllFailOpenGuards(){
        val dataset=State(parse(),null,true)
        assertFalse(ScreeningDataset.blocks(Rules(false),dataset,true,true,true,n,false))
        assertFalse(ScreeningDataset.blocks(Rules(true),dataset,false,true,true,n,false))
        assertFalse(ScreeningDataset.blocks(Rules(true),dataset,true,false,true,n,false))
        assertFalse(ScreeningDataset.blocks(Rules(true),dataset,true,true,false,n,false))
        assertFalse(ScreeningDataset.blocks(Rules(true),dataset,true,true,true,n,null))
        assertFalse(ScreeningDataset.blocks(Rules(true),dataset,true,true,true,n,true))
        assertFalse(ScreeningDataset.blocks(Rules(true),dataset.copy(enabled=false),true,true,true,n,false))
    }
}
