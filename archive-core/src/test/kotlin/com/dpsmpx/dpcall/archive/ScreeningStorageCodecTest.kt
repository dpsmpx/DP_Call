// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import com.dpsmpx.dpcall.archive.LocalScreeningPolicy.Action
import com.dpsmpx.dpcall.archive.LocalScreeningPolicy.Rules
import com.dpsmpx.dpcall.archive.ScreeningDataset.State

class ScreeningStorageCodecTest{
    private val n="+15550102030"
    private val m="+15550102031"
    private val rules=Rules(true,mapOf(n to Action.ALLOW,m to Action.BLOCK))
    private fun snapshot(number:String,version:String):ScreeningDataset.Snapshot{
        val payload="$number\n"
        val hash=ScreeningDataset.sha256(payload.toByteArray())
        return ScreeningDataset.parse(("DPCALL-SPAM-1\nsource: Test\nurl: https://example.org/data\nlicense: CC0-1.0\nversion: $version\ncoverage: Test\nattribution: Test\nsha256: $hash\n\n"+payload).toByteArray())
    }
    private val state=State(snapshot(n,"2"),snapshot(m,"1"),true)
    private fun rejects(block:()->Unit){assertTrue(runCatching(block).isFailure)}
    private fun rehash(bytes:ByteArray):ByteArray{
        val body=bytes.copyOfRange(0,bytes.size-32)
        return body+MessageDigest.getInstance("SHA-256").digest(body)
    }
    @Test fun rulesRoundTrip(){assertEquals(rules,ScreeningStorageCodec.decodeRules(ScreeningStorageCodec.encodeRules(rules)))}
    @Test fun rulesDeterministic(){assertArrayEquals(ScreeningStorageCodec.encodeRules(rules),ScreeningStorageCodec.encodeRules(rules.copy(entries=linkedMapOf(m to Action.BLOCK,n to Action.ALLOW))))}
    @Test fun datasetBothVersionsRoundTrip(){assertEquals(state,ScreeningStorageCodec.decodeDataset(ScreeningStorageCodec.encodeDataset(state)))}
    @Test fun emptyRemovalRoundTrip(){assertEquals(State(),ScreeningStorageCodec.decodeDataset(ScreeningStorageCodec.encodeDataset(State())))}
    @Test fun typeIsolation(){rejects{ScreeningStorageCodec.decodeRules(ScreeningStorageCodec.encodeDataset(State()))};rejects{ScreeningStorageCodec.decodeDataset(ScreeningStorageCodec.encodeRules(Rules()))}}
    @Test fun tamperedFlagOrMetadataRejected(){val bytes=ScreeningStorageCodec.encodeDataset(state);bytes[5]=0;rejects{ScreeningStorageCodec.decodeDataset(bytes)}}
    @Test fun invalidFlagEvenWithDigestRejected(){val bytes=ScreeningStorageCodec.encodeRules(rules);bytes[5]=2;rejects{ScreeningStorageCodec.decodeRules(rehash(bytes))}}
    @Test fun truncatedAndTrailingRejected(){val bytes=ScreeningStorageCodec.encodeRules(rules);rejects{ScreeningStorageCodec.decodeRules(bytes.copyOf(bytes.size-1))};rejects{ScreeningStorageCodec.decodeRules(bytes+0.toByte())}}
    @Test fun excessiveCountRejected(){val bytes=ScreeningStorageCodec.encodeRules(rules);bytes[6]=0x7f;rejects{ScreeningStorageCodec.decodeRules(rehash(bytes))}}
    @Test fun excessiveDatasetLengthRejected(){val bytes=ScreeningStorageCodec.encodeDataset(state);bytes[6]=0x7f;rejects{ScreeningStorageCodec.decodeDataset(rehash(bytes))}}
    @Test fun invalidStateCannotEncode(){rejects{ScreeningStorageCodec.encodeDataset(State(enabled=true))};rejects{ScreeningStorageCodec.encodeDataset(state.copy(active=state.active!!.copy(numbers=emptySet())))}}
    @Test fun invalidRulesCannotEncode(){rejects{ScreeningStorageCodec.encodeRules(Rules(true,mapOf("*100#" to Action.BLOCK)))}}
    @Test fun boundedReadChecksExactLimit(){val bytes=ByteArray(4097){1};assertArrayEquals(bytes,ScreeningStorageCodec.boundedRead(ByteArrayInputStream(bytes),4097));rejects{ScreeningStorageCodec.boundedRead(ByteArrayInputStream(bytes),4096)}}
    @Test fun oversizedFrameRejected(){rejects{ScreeningStorageCodec.decodeRules(ByteArray(ScreeningStorageCodec.RULES_LIMIT+1))};rejects{ScreeningStorageCodec.decodeDataset(ByteArray(ScreeningStorageCodec.DATASET_LIMIT+1))}}
}
