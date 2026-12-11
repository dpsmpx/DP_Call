// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VerifiedModelCacheTest{
    @get:Rule val folder=TemporaryFolder()
    private val model=AsrModel("fixture","1","test","test","a".repeat(64),1)
    private var opened=0
    private var extracted=0
    private fun open():ByteArrayInputStream{opened++;return ByteArrayInputStream(byteArrayOf(1))}
    private fun extract(dest:Path):Path{
        extracted++
        val path=Files.createDirectory(dest.resolve("model"))
        Files.write(path.resolve("weights"),byteArrayOf(1,2,3))
        return path
    }
    private fun prepare(cache:VerifiedModelCache,slot:VerifiedModelCache.Slot=VerifiedModelCache.Slot.SPEECH,
                        model:AsrModel=this.model):Path=
        cache.prepare(slot,model,openVerified=::open){_,dest->extract(dest)}
    @Test fun warmReuseStillVerifiesSource(){
        val cache=VerifiedModelCache(folder.newFolder().toPath())
        assertEquals(prepare(cache),prepare(cache))
        assertEquals(2,opened);assertEquals(1,extracted);assertEquals(3L,cache.bytes())
    }
    @Test fun corruptedOrExtraFileRebuilds(){
        val cache=VerifiedModelCache(folder.newFolder().toPath())
        val path=prepare(cache)
        Files.write(path.resolve("weights"),byteArrayOf(3,2,1))
        prepare(cache)
        Files.write(path.resolve("extra"),byteArrayOf(4))
        prepare(cache)
        assertEquals(3,extracted);assertFalse(Files.exists(path.resolve("extra")))
    }
    @Test fun coldProcessDoesNotTrustExistingFiles(){
        val root=folder.newFolder().toPath()
        prepare(VerifiedModelCache(root));prepare(VerifiedModelCache(root))
        assertEquals(2,extracted)
    }
    @Test fun digestChangeAndMissingTreeRebuild(){
        val cache=VerifiedModelCache(folder.newFolder().toPath())
        val path=prepare(cache)
        prepare(cache,model=model.copy(sha256="b".repeat(64)))
        Files.delete(path.resolve("weights"))
        prepare(cache,model=model.copy(sha256="b".repeat(64)))
        assertEquals(3,extracted)
    }
    @Test fun sourceFailureCannotReuseCache(){
        val cache=VerifiedModelCache(folder.newFolder().toPath())
        prepare(cache)
        assertThrows(IOException::class.java){
            cache.prepare(VerifiedModelCache.Slot.SPEECH,model,openVerified={throw IOException("bad ZIP")}){_,dest->extract(dest)}
        }
        assertEquals(1,extracted)
    }
    @Test fun cancelledExtractionCleansPartial(){
        val cache=VerifiedModelCache(folder.newFolder().toPath())
        assertThrows(CancellationException::class.java){
            cache.prepare(VerifiedModelCache.Slot.SPEECH,model,openVerified=::open){_,dest->
                extract(dest);throw CancellationException()
            }
        }
        assertEquals(0L,cache.bytes())
        prepare(cache);assertEquals(2,extracted)
    }
    @Test fun slotsAndClearIndependent(){
        val cache=VerifiedModelCache(folder.newFolder().toPath())
        prepare(cache);prepare(cache,VerifiedModelCache.Slot.SPEAKER)
        assertEquals(6L,cache.bytes())
        cache.evict(VerifiedModelCache.Slot.SPEECH)
        assertEquals(3L,cache.bytes())
        prepare(cache,VerifiedModelCache.Slot.SPEAKER)
        assertEquals(2,extracted)
        cache.clear();assertEquals(0L,cache.bytes())
    }
    @Test fun symlinkIsNotFollowedOrTrusted(){
        val cache=VerifiedModelCache(folder.newFolder().toPath())
        val path=prepare(cache)
        val outside=folder.newFile().toPath()
        Files.write(outside,byteArrayOf(9))
        Files.createSymbolicLink(path.resolve("link"),outside)
        prepare(cache)
        assertEquals(2,extracted)
        assertArrayEquals(byteArrayOf(9),Files.readAllBytes(outside))
        assertFalse(Files.exists(path.resolve("link")))
    }
}
